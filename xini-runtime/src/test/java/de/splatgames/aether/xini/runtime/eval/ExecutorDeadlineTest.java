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
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.runtime.Evaluator;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;

import static de.splatgames.aether.xini.runtime.eval.TestProgram.compiled;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.evaluate;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.failure;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.show;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Verifies that every request comes back after a deadline, a cancellation, an interrupt or closing.
 *
 * <p>Waits are bounded by a minute that only a hang reaches. What is measured are states and counts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class ExecutorDeadlineTest {

    /**
     * Bound of a wait that only a hang reaches, in seconds.
     */
    private static final long BOUND = 60L;

    /**
     * Limits that never end an endless loop during a test.
     */
    @NotNull
    private static final ScriptLimits ENDLESS = ScriptLimits.defaults().withMaxSteps(Long.MAX_VALUE)
            .withDeadline(Duration.ofMinutes(10));

    /**
     * Evaluator with a single thread.
     */
    @NotNull
    private final Evaluator evaluator = Evaluator.builder().maxThreads(1).unresponsiveGrace(Duration.ofSeconds(30))
            .build();

    /**
     * Threads that act beside the test.
     */
    @NotNull
    private final ExecutorService others = Executors.newCachedThreadPool();

    /**
     * Latch blocked scripts wait for, opened at the end of each test.
     */
    @NotNull
    private final CountDownLatch release = new CountDownLatch(1);

    @AfterEach
    void releaseThreads() throws InterruptedException {
        this.release.countDown();
        // Whatever a failed test has left behind is told to stop before anything is waited for.
        final boolean _ = Thread.interrupted();
        this.others.shutdownNow();
        this.evaluator.close();
        assertThat(this.others.awaitTermination(BOUND, TimeUnit.SECONDS)).isTrue();
    }

    @ParameterizedTest
    @DisplayName("an endless loop ends by the deadline in both modes, and the next script runs")
    @ValueSource(booleans = {false, true})
    void endsByDeadline(final boolean callerThread) {
        final TestProgram program = new TestProgram()
                .key("loop", compiled("fn t() -> int { loop { } }"));
        try (InProcessExecutor executor = this.executor(program, callerThread)) {
            final ScriptOutcome outcome = executor.execute(evaluate("loop").withLimits(
                    ENDLESS.withDeadline(Duration.ofMillis(1_500)))).single();

            assertThat(show(outcome)).isEqualTo("XINI3015");
            assertThat(failure(outcome).message()).startsWith("deadline of ")
                    .endsWith(" exceeded while evaluating `loop`");
            assertThat(notes(failure(outcome))).anyMatch(note -> note.contains("ScriptLimits.withDeadline"))
                    .anyMatch(note -> note.contains("AN0656"));
            assertThat(outcome.isMemoisable()).isFalse();
        }
        this.requireUsable();
    }

    @ParameterizedTest
    @DisplayName("a cancelled request runs nothing more and compiles nothing more")
    @ValueSource(booleans = {false, true})
    void stopsBeforeTheStart(final boolean callerThread) {
        final CancellationSource source = CancellationSource.create();
        final TestProgram program = new TestProgram()
                .key("a", (_, _) -> {
                    source.cancel();
                    return XiniValue.of(1);
                })
                .key("b", (_, _) -> XiniValue.of(2));
        final ExecutionRequest request = evaluate("a", "b").withCancellation(source.token());
        try (InProcessExecutor executor = this.executor(program, callerThread)) {
            final ExecutionResponse response = executor.execute(request);
            assertThat(show(response.outcome(0))).isIn("1", "XINI3016");
            assertThat(show(response.outcome(1))).isEqualTo("XINI3016");
            assertThat(program.opened()).isEqualTo(1);
            assertThat(program.lookUps()).isEqualTo(2);

            assertThat(executor.execute(request).outcomes()).extracting(TestProgram::show)
                    .containsExactly("XINI3016", "XINI3016");
            assertThat(program.opened()).isEqualTo(1);
            assertThat(program.lookUps()).isEqualTo(2);
        }
        source.close();
    }

    @ParameterizedTest
    @DisplayName("a cancellation ends a running loop in both modes")
    @ValueSource(booleans = {false, true})
    void cancelsWhileRunning(final boolean callerThread) throws Exception {
        final CancellationSource source = CancellationSource.create();
        final CountDownLatch running = new CountDownLatch(1);
        final TestProgram program = loop(running);
        try (InProcessExecutor executor = this.executor(program, callerThread)) {
            final Future<ExecutionResponse> response = this.others.submit(() -> executor.execute(
                    evaluate("loop").withLimits(ENDLESS).withCancellation(source.token())));
            await(running);
            source.cancel();

            assertThat(show(response.get(BOUND, TimeUnit.SECONDS).single())).isEqualTo("XINI3016");
        } finally {
            source.cancel();
        }
        this.requireUsable();
    }

    @Test
    @DisplayName("a cancellation around the end gives the value or a cancellation and never reaches the next script")
    void cancelsAroundTheEnd() throws Exception {
        final int rounds = 200;
        final TestProgram program = new TestProgram()
                .key("short", compiled("fn t() -> int { let mut n = 0; while n < 300 { n += 1; } n }"))
                .key("plain", compiled("fn t() -> int { let mut n = 0; while n < 3000 { n += 1; } n }"));
        final List<String> results = new ArrayList<>();
        try (InProcessExecutor executor = InProcessExecutor.create(program, this.evaluator)) {
            assertThat(show(executor.execute(evaluate("short")).single())).isEqualTo("300");
            for (int round = 0; round < rounds; round++) {
                final CancellationSource source = CancellationSource.create();
                final CountDownLatch start = new CountDownLatch(1);
                final long pause = round * 2_000L;
                final Future<?> canceller = this.others.submit(() -> {
                    await(start);
                    LockSupport.parkNanos(pause);
                    source.cancel();
                });
                start.countDown();
                results.add(show(executor.execute(evaluate("short").withCancellation(source.token())).single()));
                assertThat(show(executor.execute(evaluate("plain").withLimits(ENDLESS)).single()))
                        .as("round %d", round).isEqualTo("3000");
                canceller.get(BOUND, TimeUnit.SECONDS);
            }
        }
        assertThat(results).hasSize(rounds).allMatch(result -> result.equals("300") || result.equals("XINI3016"));
    }

    @Test
    @DisplayName("a request that gets no evaluation thread ends by its own deadline and never runs")
    void boundsTheWaitForAThread() throws Exception {
        final CountDownLatch running = new CountDownLatch(1);
        final AtomicBoolean ran = new AtomicBoolean();
        final TestProgram program = this.blocking(running).key("late", (_, _) -> {
            ran.set(true);
            return null;
        });
        try (InProcessExecutor executor = InProcessExecutor.create(program, this.evaluator)) {
            final Future<ExecutionResponse> blocked = this.others.submit(() -> executor.execute(
                    evaluate("block").withLimits(ENDLESS)));
            await(running);

            final Future<ExecutionResponse> waiting = this.others.submit(() -> executor.execute(evaluate("late")
                    .withLimits(ENDLESS.withDeadline(Duration.ofMillis(50)))));
            final ScriptFailure failure = failure(waiting.get(BOUND, TimeUnit.SECONDS).single());

            assertThat(failure.code().id()).isEqualTo("XINI3015");
            assertThat(failure.message()).isEqualTo("deadline of `50ms` exceeded while evaluating `late`");
            assertThat(notes(failure)).contains("no evaluation thread became free within 50ms");
            assertThat(blocked.isDone()).isFalse();

            this.release.countDown();
            assertThat(show(blocked.get(BOUND, TimeUnit.SECONDS).single())).isEqualTo("1");
        }
        this.requireUsable();
        assertThat(ran).isFalse();
    }

    @Test
    @DisplayName("a request waiting for an evaluation thread can be cancelled, and closing ends it too")
    void stopsWhileWaiting() throws Exception {
        final CountDownLatch running = new CountDownLatch(1);
        final CancellationSource source = CancellationSource.create();
        final TestProgram program = this.blocking(running).key("late", (_, _) -> null);
        final InProcessExecutor closing = InProcessExecutor.create(program, this.evaluator);
        try (InProcessExecutor executor = InProcessExecutor.create(program, this.evaluator)) {
            final Future<ExecutionResponse> blocked = this.others.submit(() -> executor.execute(
                    evaluate("block").withLimits(ENDLESS)));
            await(running);
            final Future<ExecutionResponse> cancelled = this.others.submit(() -> executor.execute(
                    evaluate("late").withLimits(ENDLESS).withCancellation(source.token())));
            final Future<ExecutionResponse> closed = this.others.submit(() -> closing.execute(
                    evaluate("late").withLimits(ENDLESS)));
            awaitOpened(program, 3);
            source.cancel();
            closing.close();

            assertThat(show(cancelled.get(BOUND, TimeUnit.SECONDS).single())).isEqualTo("XINI3016");
            assertThat(show(closed.get(BOUND, TimeUnit.SECONDS).single())).isEqualTo("XINI3016");
            assertThat(blocked.isDone()).isFalse();
        } finally {
            closing.close();
        }
    }

    @ParameterizedTest
    @DisplayName("an interrupted caller gets cancellations and stays interrupted")
    @ValueSource(booleans = {false, true})
    void keepsAnEarlyInterrupt(final boolean callerThread) {
        final TestProgram program = new TestProgram().key("a", (_, _) -> null).key("b", (_, _) -> null);
        try (InProcessExecutor executor = this.executor(program, callerThread)) {
            Thread.currentThread().interrupt();
            final ExecutionResponse response = executor.execute(evaluate("a", "b"));

            assertThat(Thread.interrupted()).isTrue();
            assertThat(response.outcomes()).extracting(TestProgram::show).containsExactly("XINI3016", "XINI3016");
            assertThat(program.opened()).isZero();
        }
    }

    @ParameterizedTest
    @DisplayName("an interrupt ends a running loop in both modes, and the caller stays interrupted")
    @ValueSource(booleans = {false, true})
    void interruptsWhileRunning(final boolean callerThread) throws Exception {
        final CountDownLatch running = new CountDownLatch(1);
        final TestProgram program = loop(running).key("next", (_, _) -> null);
        try (InProcessExecutor executor = this.executor(program, callerThread)) {
            final Future<String> result = this.interrupted(executor, evaluate("loop", "next"), running);
            assertThat(result.get(BOUND, TimeUnit.SECONDS)).isEqualTo("XINI3016 XINI3016 true");
            assertThat(program.opened()).isEqualTo(1);
        }
        this.requireUsable();
    }

    @Test
    @DisplayName("an interrupt ends the wait for an evaluation thread, and the caller stays interrupted")
    void interruptsWhileWaiting() throws Exception {
        final CountDownLatch running = new CountDownLatch(1);
        final TestProgram program = this.blocking(running).key("late", (_, _) -> null);
        try (InProcessExecutor executor = InProcessExecutor.create(program, this.evaluator)) {
            final Future<ExecutionResponse> blocked = this.others.submit(() -> executor.execute(
                    evaluate("block").withLimits(ENDLESS)));
            await(running);
            final CountDownLatch waiting = new CountDownLatch(1);
            final Future<String> result = this.interrupted(executor, evaluate("late"), waiting);
            awaitOpened(program, 2);
            waiting.countDown();

            assertThat(result.get(BOUND, TimeUnit.SECONDS)).isEqualTo("XINI3016 true");
            assertThat(blocked.isDone()).isFalse();
        }
    }

    @Test
    @DisplayName("a script that ignores its stop is given up after the grace, without its reads")
    void givesUpUnresponsiveScripts() {
        final TestProgram program = new TestProgram().key("stuck", (context, environment) -> {
            environment.read(context, TestProgram.path("x"));
            awaitUninterruptibly(this.release);
            return null;
        });
        try (Evaluator impatient = Evaluator.builder().maxThreads(1).unresponsiveGrace(Duration.ofMillis(100)).build();
             InProcessExecutor executor = InProcessExecutor.create(program, impatient)) {
            final ScriptOutcome outcome = executor.execute(evaluate("stuck").withLimits(
                    ENDLESS.withDeadline(Duration.ofSeconds(2)))).single();
            this.release.countDown();

            assertThat(show(outcome)).isEqualTo("XINI3023");
            assertThat(failure(outcome).message()).isEqualTo("evaluation of `stuck` did not respond to cancellation");
            assertThat(notes(failure(outcome)))
                    .containsExactly("the script was still running 100ms after it was told to stop");
            assertThat(outcome.reads()).isEmpty();
            assertThat(outcome.stats().steps()).isZero();
        } finally {
            this.release.countDown();
        }
    }

    @ParameterizedTest
    @DisplayName("closing from another thread ends a running loop and refuses the next request")
    @ValueSource(booleans = {false, true})
    void closesWhileRunning(final boolean callerThread) throws Exception {
        final CountDownLatch running = new CountDownLatch(1);
        try (InProcessExecutor executor = this.executor(loop(running), callerThread)) {
            final Future<ExecutionResponse> response = this.others.submit(() -> executor.execute(
                    evaluate("loop").withLimits(ENDLESS)));
            await(running);
            executor.close();

            assertThat(show(response.get(BOUND, TimeUnit.SECONDS).single())).isEqualTo("XINI3016");
            assertThatIllegalStateException().isThrownBy(() -> executor.execute(evaluate("loop")));
        }
        this.requireUsable();
    }

    /**
     * Creates an executor.
     *
     * @param program scripts
     * @param callerThread whether the scripts run on the calling thread
     * @return the executor
     */
    @NotNull
    private InProcessExecutor executor(@NotNull final TestProgram program, final boolean callerThread) {
        return callerThread ? InProcessExecutor.callerThread(program)
                : InProcessExecutor.create(program, this.evaluator);
    }

    /**
     * Returns a program with a key that loops for ever.
     *
     * @param running latch opened when the loop begins
     * @return the program
     */
    @NotNull
    private static TestProgram loop(@NotNull final CountDownLatch running) {
        return new TestProgram().key("loop", (context, _) -> {
            running.countDown();
            while (true) {
                context.step();
            }
        });
    }

    /**
     * Returns a program with a key that blocks until the test releases it.
     *
     * @param running latch opened when the script begins
     * @return the program
     */
    @NotNull
    private TestProgram blocking(@NotNull final CountDownLatch running) {
        return new TestProgram().key("block", (_, _) -> {
            running.countDown();
            await(this.release);
            return XiniValue.of(1);
        });
    }

    /**
     * Executes a request on another thread that is interrupted at a signal.
     *
     * @param executor executor
     * @param request request
     * @param signal latch before the interrupt
     * @return outcomes, and whether the thread was still interrupted afterwards
     */
    @NotNull
    private Future<String> interrupted(@NotNull final InProcessExecutor executor,
                                       @NotNull final ExecutionRequest request,
                                       @NotNull final CountDownLatch signal) {
        return this.others.submit(() -> {
            final Thread caller = Thread.currentThread();
            final Future<?> interrupter = this.others.submit(() -> {
                await(signal);
                caller.interrupt();
            });
            final StringBuilder text = new StringBuilder();
            for (final ScriptOutcome outcome : executor.execute(request.withLimits(ENDLESS)).outcomes()) {
                text.append(show(outcome)).append(' ');
            }
            text.append(Thread.interrupted());
            interrupter.get(BOUND, TimeUnit.SECONDS);
            return text.toString();
        });
    }

    /**
     * Requires that the single evaluation thread still gives the value of a script.
     */
    private void requireUsable() {
        final TestProgram program = new TestProgram().key("a", compiled("fn t() -> int { 1 }"));
        try (InProcessExecutor executor = InProcessExecutor.create(program, this.evaluator)) {
            assertThat(show(executor.execute(evaluate("a").withLimits(ENDLESS)).single())).isEqualTo("1");
        }
    }

    /**
     * Waits until a program was asked for environments.
     *
     * @param program program
     * @param count number of environments
     */
    private static void awaitOpened(@NotNull final TestProgram program, final int count) {
        final long start = System.nanoTime();
        while (program.opened() < count) {
            assertThat(System.nanoTime() - start).as("wait").isLessThan(TimeUnit.SECONDS.toNanos(BOUND));
            LockSupport.parkNanos(1_000_000L);
        }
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
     * Waits for a latch whatever interrupts the thread.
     *
     * @param latch latch
     */
    private static void awaitUninterruptibly(@NotNull final CountDownLatch latch) {
        final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(BOUND);
        while (System.nanoTime() - end < 0L) {
            try {
                if (latch.await(1L, TimeUnit.SECONDS)) {
                    return;
                }
            } catch (final InterruptedException ignored) {
                // The script under test ignores its stop.
            }
        }
    }

    /**
     * Returns the notes and helps of a failure.
     *
     * @param failure failure
     * @return their texts
     */
    @NotNull
    private static List<String> notes(@NotNull final ScriptFailure failure) {
        final List<String> texts = new ArrayList<>();
        for (final Note note : failure.diagnostic().notes()) {
            texts.add(note.message().toPlainString());
        }
        return texts;
    }
}
