/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.runtime.Evaluator;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static de.splatgames.aether.xini.runtime.eval.TestProgram.path;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.show;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that every way a {@code mut fn} can end other than with a value leaves none of its writes.
 *
 * <p>Each body writes the key {@code pool.current} first and then fails; the outcome must carry no write, and a
 * second call on the same executor must still read the value of the configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class WriteRollbackTest {

    /**
     * Bound of a wait that only a hang reaches, in seconds.
     */
    private static final long BOUND = 60L;

    /**
     * Key the functions write.
     */
    @NotNull
    private static final XiniPath CURRENT = path("pool.current");

    /**
     * Limits that never end an endless loop during a test.
     */
    @NotNull
    private static final ScriptLimits ENDLESS = ScriptLimits.defaults().withMaxSteps(Long.MAX_VALUE)
            .withDeadline(Duration.ofMinutes(10));

    /**
     * Threads that act beside the test.
     */
    @NotNull
    private final ExecutorService others = Executors.newCachedThreadPool();

    /**
     * Latch a stuck body waits for, opened at the end of each test.
     */
    @NotNull
    private final CountDownLatch release = new CountDownLatch(1);

    @AfterEach
    void releaseThreads() throws InterruptedException {
        this.release.countDown();
        this.others.shutdownNow();
        assertThat(this.others.awaitTermination(BOUND, TimeUnit.SECONDS)).isTrue();
    }

    /**
     * Returns a program with the failing {@code mut fn pool.m} and the pure {@code fn pool.peek}, which reads
     * {@code pool.current}.
     *
     * @param body body of {@code pool.m}
     * @return the program
     */
    @NotNull
    private static TestProgram program(@NotNull final MutatingFunction.Body body) {
        return ExecutorWritesTest.program(ExecutorWritesTest.pool(), false, 0, body)
                .function("pool.peek", MutatingFunction.of(0, false, (context, environment, _) ->
                        CallOutcome.value(Objects.requireNonNull(environment.read(context, CURRENT, null), "current"))),
                        false);
    }

    /**
     * Returns a policy that grants every write.
     *
     * @return the policy
     */
    @NotNull
    private static ScriptPolicy writes() {
        return ScriptPolicy.allow().allowWrites().build();
    }

    /**
     * Returns the request that calls {@code pool.m}.
     *
     * @return the request
     */
    @NotNull
    private static ExecutionRequest callM() {
        return ExecutionRequest.call(path("pool.m"), List.of());
    }

    /**
     * Calls {@code pool.m} and then {@code pool.peek} on the same executor.
     *
     * @param executor the executor
     * @param request the call of {@code pool.m}
     * @return the outcome of {@code pool.m}, then what {@code pool.peek} read
     */
    @NotNull
    private static List<Object> callAndPeek(@NotNull final InProcessExecutor executor,
                                            @NotNull final ExecutionRequest request) {
        final ScriptOutcome outcome = executor.execute(request).single();
        final ScriptOutcome peek = executor.execute(ExecutionRequest.call(path("pool.peek"), List.of())).single();
        return List.of(outcome, show(peek));
    }

    /**
     * Requires an outcome of a given code or kind without writes, and an unchanged configuration.
     *
     * @param result the outcome and the read of {@code pool.peek}
     * @param expected what {@link TestProgram#show(ScriptOutcome)} gives for the outcome
     */
    private static void requireRolledBack(@NotNull final List<Object> result, @NotNull final String expected) {
        final ScriptOutcome outcome = (ScriptOutcome) result.getFirst();
        assertAll(
                () -> assertThat(show(outcome)).isEqualTo(expected),
                () -> assertThat(outcome.writes()).isEmpty(),
                () -> assertThat(result.get(1)).isEqualTo("8"));
    }

    /**
     * Writes the key and then runs a compiled function.
     *
     * @param function the function to run after the write
     * @param arguments its arguments
     * @return the body
     */
    @NotNull
    private static MutatingFunction.Body writeThen(@NotNull final CompiledFunction function,
                                                   @NotNull final XiniValue... arguments) {
        return (context, environment, _) -> {
            environment.write(context, CURRENT, XiniValue.of(5));
            environment.write(context, path("pool.other"), XiniValue.of(6));
            return function.call(context, environment, List.of(arguments));
        };
    }

    @Test
    @DisplayName("an Err at the top after two writes leaves no write")
    void errorAtTheTop() {
        final CompiledFunction message = TestProgram.compiledFunction("fn t() -> string { \"n\" + \"o\" }");
        final MutatingFunction.Body body = (context, environment, arguments) -> {
            final CallOutcome text = writeThen(message).run(context, environment, arguments);
            return CallOutcome.error(((CallOutcome.Value) text).value());
        };
        try (InProcessExecutor executor = InProcessExecutor.create(program(body), writes())) {
            requireRolledBack(callAndPeek(executor, callM()), "error no");
        }
    }

    @Test
    @DisplayName("a division by zero after two writes leaves no write")
    void divisionByZero() {
        final CompiledFunction dividing = TestProgram.compiledFunction("fn t(x: int) -> int { 10 / x }");
        try (InProcessExecutor executor = InProcessExecutor.create(program(writeThen(dividing, XiniValue.of(0))),
                writes())) {
            requireRolledBack(callAndPeek(executor, callM()), "XINI3002");
        }
    }

    @Test
    @DisplayName("the allocation limit after a write leaves no write")
    void allocationLimit() {
        final MutatingFunction.Body body = (context, environment, _) -> {
            environment.write(context, CURRENT, XiniValue.of(5));
            context.allocate(1_000L);
            return CallOutcome.nothing();
        };
        try (InProcessExecutor executor = InProcessExecutor.create(program(body), writes())) {
            requireRolledBack(callAndPeek(executor, callM().withLimits(ScriptLimits.defaults()
                    .withMaxAllocationUnits(100L))), "XINI3013");
        }
    }

    @Test
    @DisplayName("the call depth limit after a write leaves no write")
    void callDepthLimit() {
        final CompiledFunction recursive = TestProgram.compiledFunction(
                "fn t(x: int) -> int { if x < 0 { 0 } else { t(x + 1) } }");
        try (InProcessExecutor executor = InProcessExecutor.create(program(writeThen(recursive, XiniValue.of(0))),
                writes())) {
            requireRolledBack(callAndPeek(executor, callM().withLimits(ScriptLimits.defaults()
                    .withMaxCallDepth(16))), "XINI3012");
        }
    }

    @Test
    @DisplayName("a failing host function after a write leaves no write")
    void hostFunctionFailure() {
        final CompiledFunction hosted = TestProgram.hostedFunction("extern fn f() -> int; fn t() -> int { host::f() }");
        final ScriptPolicy policy = ScriptPolicy.allow().allowWrites()
                .function(HostSignature.of("f", FunctionResultType.of(XiniType.INT)), _ -> {
                    throw new IllegalStateException("broken host");
                }).build();
        try (InProcessExecutor executor = InProcessExecutor.create(program(writeThen(hosted)), policy)) {
            requireRolledBack(callAndPeek(executor, callM()), "XINI3018");
        }
    }

    @Test
    @DisplayName("the deadline of a loop after a write leaves no write")
    void deadline() {
        final MutatingFunction.Body body = (context, environment, _) -> {
            environment.write(context, CURRENT, XiniValue.of(5));
            while (true) {
                context.step();
            }
        };
        try (InProcessExecutor executor = InProcessExecutor.create(program(body), writes())) {
            requireRolledBack(callAndPeek(executor, callM().withLimits(ScriptLimits.defaults()
                    .withMaxSteps(Long.MAX_VALUE).withDeadline(Duration.ofMillis(200)))), "XINI3015");
        }
    }

    @Test
    @DisplayName("a cancellation by the request's token from another thread leaves no write")
    void cancellation() throws Exception {
        final CancellationSource source = CancellationSource.create();
        final CountDownLatch running = new CountDownLatch(1);
        try (InProcessExecutor executor = InProcessExecutor.create(program(looping(running)), writes())) {
            final Future<List<Object>> result = this.others.submit(() -> callAndPeek(executor,
                    callM().withLimits(ENDLESS).withCancellation(source.token())));
            await(running);
            source.cancel();

            requireRolledBack(result.get(BOUND, TimeUnit.SECONDS), "XINI3016");
        } finally {
            source.cancel();
            source.close();
        }
    }

    @Test
    @DisplayName("closing the executor from another thread leaves no write")
    void closing() throws Exception {
        final CountDownLatch running = new CountDownLatch(1);
        try (InProcessExecutor executor = InProcessExecutor.create(program(looping(running)), writes())) {
            final Future<ExecutionResponse> result = this.others.submit(() -> executor.execute(
                    callM().withLimits(ENDLESS)));
            await(running);
            executor.close();
            final ScriptOutcome outcome = result.get(BOUND, TimeUnit.SECONDS).single();

            assertAll(
                    () -> assertThat(show(outcome)).isEqualTo("XINI3016"),
                    () -> assertThat(outcome.writes()).isEmpty());
        }
    }

    @Test
    @DisplayName("a body that ignores its stop is given up without its writes")
    void unresponsive() {
        final MutatingFunction.Body body = (context, environment, _) -> {
            environment.write(context, CURRENT, XiniValue.of(5));
            awaitUninterruptibly(this.release);
            environment.write(context, path("pool.other"), XiniValue.of(6));
            return CallOutcome.value(XiniValue.of(1));
        };
        try (Evaluator impatient = Evaluator.builder().maxThreads(1).unresponsiveGrace(Duration.ofMillis(100)).build();
             InProcessExecutor executor = InProcessExecutor.create(program(body), impatient, writes())) {
            final ScriptOutcome outcome = executor.execute(callM().withLimits(ENDLESS
                    .withDeadline(Duration.ofMillis(300)))).single();
            this.release.countDown();

            assertAll(
                    () -> assertThat(show(outcome)).isEqualTo("XINI3023"),
                    () -> assertThat(outcome.writes()).isEmpty());
        } finally {
            this.release.countDown();
        }
    }

    /**
     * Returns a body that writes, opens a latch and loops until it is stopped.
     *
     * @param running latch opened after the write
     * @return the body
     */
    @NotNull
    private static MutatingFunction.Body looping(@NotNull final CountDownLatch running) {
        return (context, environment, _) -> {
            environment.write(context, CURRENT, XiniValue.of(5));
            running.countDown();
            while (true) {
                context.step();
            }
        };
    }

    /**
     * Waits for a latch.
     *
     * @param latch latch
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            if (!latch.await(BOUND, TimeUnit.SECONDS)) {
                throw new AssertionError("the latch was not opened in time");
            }
        } catch (final InterruptedException interrupted) {
            throw new AssertionError("interrupted while waiting", interrupted);
        }
    }

    /**
     * Waits for a latch at most five seconds, whatever interrupts the thread.
     *
     * @param latch latch
     */
    private static void awaitUninterruptibly(@NotNull final CountDownLatch latch) {
        final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(60L);
        while (latch.getCount() > 0L && System.nanoTime() < end) {
            try {
                final boolean _ = latch.await(10L, TimeUnit.MILLISECONDS);
            } catch (final InterruptedException _) {
                // The body ignores its stop.
            }
        }
    }
}
