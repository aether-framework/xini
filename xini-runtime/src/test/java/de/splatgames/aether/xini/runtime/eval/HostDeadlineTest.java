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
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.host.HostFunction;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static de.splatgames.aether.xini.runtime.eval.TestProgram.evaluate;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.show;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a host function that blocks ends with the deadline, the cancellation or as unresponsive.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class HostDeadlineTest {

    /**
     * Bound of every wait of the test, in seconds.
     */
    private static final long BOUND = 60L;

    /**
     * Longest time a host function of the test blocks, in milliseconds.
     */
    private static final long BLOCK = 10_000L;

    /**
     * Evaluator with one thread and a short grace for runs that ignore their stop.
     */
    @NotNull
    private final Evaluator evaluator = Evaluator.builder().maxThreads(1).unresponsiveGrace(Duration.ofMillis(100))
            .build();

    /**
     * Threads that cancel requests.
     */
    @NotNull
    private final ExecutorService others = Executors.newCachedThreadPool();

    /**
     * Opened when the host function has begun.
     */
    @NotNull
    private final CountDownLatch entered = new CountDownLatch(1);

    /**
     * Opened when a host function that ignores interrupts may return.
     */
    @NotNull
    private final CountDownLatch release = new CountDownLatch(1);

    /**
     * Releases every blocked thread and closes the evaluator.
     *
     * @throws InterruptedException if the wait for the cancelling threads is interrupted
     */
    @AfterEach
    void releaseThreads() throws InterruptedException {
        this.release.countDown();
        final boolean _ = Thread.interrupted();
        this.others.shutdownNow();
        this.evaluator.close();
        assertThat(this.others.awaitTermination(BOUND, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    @DisplayName("a host function that sleeps ends with the deadline as XINI3015, long before it would wake up")
    void endsByDeadline() {
        final long start = System.nanoTime();

        final ScriptOutcome outcome = this.run(this.sleeping(), ScriptLimits.defaults()
                .withDeadline(Duration.ofMillis(200)), null);

        assertThat(show(outcome)).isEqualTo("XINI3015");
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(BLOCK / 2));
    }

    @Test
    @DisplayName("a host function that sleeps ends with the cancellation of the request as XINI3016")
    void endsByCancellation() throws Exception {
        final CancellationSource source = CancellationSource.create();
        final Future<?> canceller = this.others.submit(() -> {
            if (this.entered.await(BOUND, TimeUnit.SECONDS)) {
                source.cancel();
            }
            return null;
        });

        final ScriptOutcome outcome = this.run(this.sleeping(), ScriptLimits.defaults()
                .withDeadline(Duration.ofMinutes(10)), source);

        canceller.get(BOUND, TimeUnit.SECONDS);
        assertThat(show(outcome)).isEqualTo("XINI3016");
    }

    @Test
    @DisplayName("a host function that ignores the stop is XINI3023 after the grace of the evaluator")
    void endsAsUnresponsive() {
        final HostFunction stubborn = _ -> {
            this.entered.countDown();
            final long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(BLOCK / 2);
            while (this.release.getCount() > 0 && System.nanoTime() < end) {
                Thread.onSpinWait();
            }
            return HostResult.of(XiniValue.of(1));
        };

        final ScriptOutcome outcome = this.run(stubborn, ScriptLimits.defaults()
                .withDeadline(Duration.ofMillis(200)), null);

        this.release.countDown();
        assertThat(show(outcome)).isEqualTo("XINI3023");
    }

    /**
     * Returns a host function that sleeps, and gives up when it is interrupted.
     *
     * @return the function
     */
    @NotNull
    private HostFunction sleeping() {
        return _ -> {
            this.entered.countDown();
            try {
                Thread.sleep(BLOCK);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted while sleeping", interrupted);
            }
            return HostResult.of(XiniValue.of(1));
        };
    }

    /**
     * Runs a key that calls the host function {@code f} once.
     *
     * @param function implementation of {@code f}
     * @param limits limits of the run
     * @param source cancellation of the request, or {@code null} for none
     * @return the outcome
     */
    @NotNull
    private ScriptOutcome run(@NotNull final HostFunction function, @NotNull final ScriptLimits limits,
                              @Nullable final CancellationSource source) {
        final TestProgram program = new TestProgram()
                .key("wait", TestProgram.hosted("extern fn f() -> int; fn t() -> int { host::f() }", false));
        final ScriptPolicy policy = ScriptPolicy.allow()
                .function(HostSignature.of("f", FunctionResultType.of(XiniType.INT)), function).build();
        try (InProcessExecutor executor = InProcessExecutor.create(program, this.evaluator, policy)) {
            return executor.execute(source == null ? evaluate("wait").withLimits(limits)
                    : evaluate("wait").withLimits(limits).withCancellation(source.token())).single();
        }
    }

    @Test
    @DisplayName("a run abandoned as XINI3023 draws nothing more from the random source of the executor")
    void abandonedRunLeavesTheRandomSourceAlone() throws Exception {
        final String items = "extern random; extern fn f() -> int; extern fn g() -> int;";
        final CountDownLatch drew = new CountDownLatch(1);
        final HostFunction stubborn = _ -> {
            this.entered.countDown();
            final long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(BLOCK / 2);
            while (this.release.getCount() > 0 && System.nanoTime() < end) {
                Thread.onSpinWait();
            }
            return HostResult.of(XiniValue.of(1));
        };
        final HostFunction probe = _ -> {
            drew.countDown();
            return HostResult.of(XiniValue.of(1));
        };
        final TestProgram program = new TestProgram()
                .key("late", TestProgram.hosted(items + " fn t() -> long { let _ = host::f();"
                        + " let v = random::next_long(); let _ = host::g(); v }", false))
                .key("next", TestProgram.hosted(items + " fn t() -> long { random::next_long() }", false));
        final ScriptPolicy policy = ScriptPolicy.allow().random(7L)
                .function(HostSignature.of("f", FunctionResultType.of(XiniType.INT)), stubborn)
                .function(HostSignature.of("g", FunctionResultType.of(XiniType.INT)), probe).build();
        final String expected;
        try (InProcessExecutor reference = InProcessExecutor.create(program, policy)) {
            expected = show(reference.execute(evaluate("next")).single());
        }
        final Evaluator two = Evaluator.builder().maxThreads(2).unresponsiveGrace(Duration.ofMillis(100)).build();
        try (InProcessExecutor executor = InProcessExecutor.create(program, two, policy)) {
            final ScriptOutcome lost = executor.execute(evaluate("late")
                    .withLimits(ScriptLimits.defaults().withDeadline(Duration.ofMillis(200)))).single();
            this.release.countDown();

            assertThat(show(lost)).isEqualTo("XINI3023");
            assertThat(drew.await(500, TimeUnit.MILLISECONDS)).as("the abandoned run went on drawing").isFalse();
            assertThat(show(executor.execute(evaluate("next")).single())).isEqualTo(expected);
        } finally {
            two.close();
        }
    }
}
