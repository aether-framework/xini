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
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static de.splatgames.aether.xini.runtime.eval.CellsFixture.read;
import static de.splatgames.aether.xini.runtime.eval.CellsFixture.sum;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.failure;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.show;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Verifies the memo cells under concurrent readers, cancellation, a held lock and a change during a run.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConcurrentCellsTest {

    /**
     * Bound of every wait, in seconds.
     */
    private static final long BOUND = 30L;

    /**
     * Limits that let a loop run until something else ends it.
     */
    @NotNull
    private static final ScriptLimits ENDLESS = ScriptLimits.defaults().withMaxSteps(Long.MAX_VALUE)
            .withDeadline(Duration.ofSeconds(60));

    /**
     * Evaluator of the scripts, with room for two runs at once.
     */
    @NotNull
    private final Evaluator evaluator = Evaluator.builder().maxThreads(2).unresponsiveGrace(Duration.ofSeconds(30))
            .build();

    /**
     * Threads of the readers.
     */
    @NotNull
    private final ExecutorService readers = Executors.newFixedThreadPool(3);

    /**
     * Released at the end of every test, so that no body stays blocked.
     */
    @NotNull
    private final CountDownLatch release = new CountDownLatch(1);

    @AfterEach
    void close() throws InterruptedException {
        this.release.countDown();
        this.readers.shutdownNow();
        assertThat(this.readers.awaitTermination(BOUND, TimeUnit.SECONDS)).isTrue();
        this.evaluator.close();
    }

    @Test
    @DisplayName("a reader cancelled in the middle keeps its finished nested cell, and the waiting one then succeeds")
    void cancelInTheMiddle() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final AtomicBoolean looping = new AtomicBoolean(true);
        final AtomicReference<String> seenBySecond = new AtomicReference<>();
        try (CellsFixture fixture = new CellsFixture()) {
            fixture.program.key("b", sum("x")).key("a", (context, environment) -> {
                final XiniValue b = read(context, environment, "b");
                if (looping.get()) {
                    entered.countDown();
                    while (true) {
                        context.step();
                    }
                }
                seenBySecond.set(fixture.settled("a") + " " + (fixture.settled("b") != null));
                return b;
            });
            fixture.start(new MapView().data("x", XiniValue.of(1)).computed("a").computed("b"),
                    InProcessExecutor.create(fixture.program, this.evaluator));
            final CancellationSource first = CancellationSource.create();
            final Future<ScriptOutcome> cancelled = this.submit(() -> fixture.run(TestProgram.evaluate("a")
                    .withLimits(ENDLESS).withCancellation(first.token())));
            await(entered);
            final AtomicReference<Thread> waiter = new AtomicReference<>();
            final Future<ScriptOutcome> second = this.submit(() -> {
                waiter.set(Thread.currentThread());
                return fixture.run(TestProgram.evaluate("a").withLimits(ENDLESS)
                        .withCancellation(CancellationSource.create().token()));
            });
            awaitWaiting(waiter);
            looping.set(false);
            first.cancel();

            assertThat(show(cancelled.get(BOUND, TimeUnit.SECONDS))).isEqualTo("XINI3016");
            assertThat(show(second.get(BOUND, TimeUnit.SECONDS))).isEqualTo("1");
            assertThat(seenBySecond.get()).isEqualTo("null true");
            assertThat(fixture.evaluations("b")).isEqualTo(1L);
            assertThat(fixture.hits("b")).isEqualTo(1L);
            fixture.read("b");
            assertThat(fixture.hits("b")).isEqualTo(2L);
            assertThat(fixture.evaluations("a")).isEqualTo(2L);
        }
    }

    @Test
    @DisplayName("a wait for the lock ends with the deadline or the cancellation, and neither is kept")
    void boundsTheWait() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        try (CellsFixture fixture = new CellsFixture()) {
            fixture.program.key("hold", (_, _) -> {
                entered.countDown();
                awaitUninterruptibly(this.release);
                return XiniValue.of(1);
            }).key("c", sum("x"));
            fixture.start(new MapView().data("x", XiniValue.of(1)).computed("hold").computed("c"),
                    InProcessExecutor.create(fixture.program, this.evaluator));
            final Future<ScriptOutcome> holder = this.submit(() -> fixture.run(TestProgram.evaluate("hold")
                    .withLimits(ENDLESS)));
            await(entered);

            final ScriptOutcome late = fixture.run(TestProgram.evaluate("c").withLimits(ScriptLimits.defaults()
                    .withDeadline(Duration.ofMillis(100))));
            assertThat(show(late)).isEqualTo("XINI3015");
            assertThat(notes(failure(late))).contains("another evaluation of this configuration held the lock");
            final CancellationSource stop = CancellationSource.create();
            final AtomicReference<Thread> waiter = new AtomicReference<>();
            final Future<ScriptOutcome> cancelled = this.submit(() -> {
                waiter.set(Thread.currentThread());
                return fixture.run(TestProgram.evaluate("c").withLimits(ENDLESS).withCancellation(stop.token()));
            });
            awaitWaiting(waiter);
            stop.cancel();
            assertThat(show(cancelled.get(BOUND, TimeUnit.SECONDS))).isEqualTo("XINI3016");
            assertThat(fixture.settled("c")).isNull();
            assertThat(fixture.evaluations("c")).isZero();

            this.release.countDown();
            assertThat(show(holder.get(BOUND, TimeUnit.SECONDS))).isEqualTo("1");
            assertThat(show(fixture.read("c"))).isEqualTo("1");
        }
    }

    @Test
    @DisplayName("under an executor that bounds its requests itself a wait outlasts the deadline of the script")
    void waitsAsLongAsARequestTakes() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        try (CellsFixture fixture = new CellsFixture()) {
            fixture.program.key("hold", (_, _) -> {
                entered.countDown();
                awaitUninterruptibly(this.release);
                return XiniValue.of(1);
            }).key("c", sum("x"));
            final AtomicReference<Duration> bound = new AtomicReference<>(Duration.ofMillis(100L));
            fixture.start(new MapView().data("x", XiniValue.of(1)).computed("hold").computed("c"),
                    new OwnBound(InProcessExecutor.create(fixture.program, this.evaluator), bound));
            final Future<ScriptOutcome> holder = this.submit(() -> fixture.run(TestProgram.evaluate("hold")
                    .withLimits(ENDLESS)));
            await(entered);

            final ScriptOutcome heldUp = fixture.run(TestProgram.evaluate("c").withLimits(ENDLESS));
            assertThat(show(heldUp)).isEqualTo("XINI3027");
            assertThat(failure(heldUp).kind()).isEqualTo(ScriptFailure.Kind.EXECUTOR);
            assertThat(failure(heldUp).diagnostic().message().toPlainString()).isEqualTo("`c` did not run: another"
                    + " evaluation or change of the configuration did not end within `100ms`");
            assertThat(fixture.settled("c")).isNull();

            bound.set(Duration.ofSeconds(BOUND));
            final AtomicReference<Thread> waiter = new AtomicReference<>();
            final Duration deadline = Duration.ofSeconds(2L);
            final long begun = System.nanoTime();
            final Future<ScriptOutcome> patient = this.submit(() -> {
                waiter.set(Thread.currentThread());
                return fixture.run(TestProgram.evaluate("c").withLimits(ScriptLimits.defaults()
                        .withDeadline(deadline)));
            });
            awaitWaiting(waiter);
            while (System.nanoTime() - begun < deadline.toNanos() + 100_000_000L) {
                Thread.sleep(50L);
            }
            this.release.countDown();
            assertThat(show(patient.get(BOUND, TimeUnit.SECONDS))).isEqualTo("1");
            assertThat(show(holder.get(BOUND, TimeUnit.SECONDS))).isEqualTo("1");
        }
    }

    @Test
    @DisplayName("a refused wait reports the secrecy of the key's script, as an evaluation of the key would")
    void masksRefusedWaitsOfSecretScripts() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        try (CellsFixture fixture = new CellsFixture()) {
            fixture.program.key("hold", (_, _) -> {
                entered.countDown();
                awaitUninterruptibly(this.release);
                return XiniValue.of(1);
            }).key("c", new TestProgram.HandWritten(sum("x"), true, false)).key("d", sum("x"));
            fixture.start(new MapView().data("x", XiniValue.of(1)).computed("hold").computed("c").computed("d"),
                    InProcessExecutor.create(fixture.program, this.evaluator));
            final Future<ScriptOutcome> holder = this.submit(() -> fixture.run(TestProgram.evaluate("hold")
                    .withLimits(ENDLESS)));
            await(entered);
            final ScriptLimits quick = ScriptLimits.defaults().withDeadline(Duration.ofMillis(100));

            final ScriptOutcome secret = fixture.run(TestProgram.evaluate("c").withLimits(quick));
            final ScriptOutcome open = fixture.run(TestProgram.evaluate("d").withLimits(quick));

            assertThat(show(secret)).isEqualTo("XINI3015");
            assertThat(secret.isSecret()).isTrue();
            assertThat(failure(secret).isRedacted()).isTrue();
            assertThat(show(open)).isEqualTo("XINI3015");
            assertThat(open.isSecret()).isFalse();
            this.release.countDown();
            assertThat(show(holder.get(BOUND, TimeUnit.SECONDS))).isEqualTo("1");
        }
    }

    @Test
    @DisplayName("a read of the same configuration from inside a run on the thread holding the lock is refused")
    void refusesReentry() throws Exception {
        final AtomicReference<Throwable> refused = new AtomicReference<>();
        try (CellsFixture fixture = new CellsFixture()) {
            fixture.program.key("b", sum("x")).key("a", (_, _) -> {
                try {
                    fixture.read("b");
                } catch (final IllegalStateException expected) {
                    refused.set(expected);
                }
                return XiniValue.of(1);
            });
            fixture.start(new MapView().data("x", XiniValue.of(1)).computed("a").computed("b"));

            assertThat(show(this.submit(() -> fixture.read("a")).get(BOUND, TimeUnit.SECONDS))).isEqualTo("1");
            assertThat(refused.get()).isInstanceOf(IllegalStateException.class);
            assertThatIllegalStateException().isThrownBy(() -> {
                throw refused.get();
            }).withMessage("an evaluation of this configuration is already running on this thread");
        }
    }

    @Test
    @DisplayName("two configurations share only the evaluator: a cancel in one does not touch the other")
    void twoLoads() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        try (CellsFixture one = new CellsFixture(); CellsFixture two = new CellsFixture()) {
            one.program.key("a", (context, _) -> {
                entered.countDown();
                while (true) {
                    context.step();
                }
            });
            two.program.key("a", sum("x"));
            one.start(new MapView().computed("a"), InProcessExecutor.create(one.program, this.evaluator));
            two.start(new MapView().data("x", XiniValue.of(2)).computed("a"),
                    InProcessExecutor.create(two.program, this.evaluator));
            final CancellationSource stop = CancellationSource.create();
            final Future<ScriptOutcome> running = this.submit(() -> one.run(TestProgram.evaluate("a")
                    .withLimits(ENDLESS).withCancellation(stop.token())));
            await(entered);

            assertThat(show(this.submit(() -> two.read("a")).get(BOUND, TimeUnit.SECONDS))).isEqualTo("2");
            stop.cancel();
            assertThat(show(running.get(BOUND, TimeUnit.SECONDS))).isEqualTo("XINI3016");
            assertThat(two.settled("a")).isNotNull();
            assertThat(one.settled("a")).isNull();
        }
    }

    @Test
    @DisplayName("a change during a run: the old run commits into the old state, the new state evaluates again")
    void deriveDuringRun() throws Exception {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch proceed = new CountDownLatch(1);
        try (CellsFixture fixture = new CellsFixture()) {
            fixture.program.key("b", sum("x")).key("a", (context, environment) -> {
                final XiniValue b = read(context, environment, "b");
                entered.countDown();
                awaitUninterruptibly(proceed);
                return b;
            });
            final MapView view = new MapView().data("x", XiniValue.of(1)).computed("a").computed("b");
            fixture.start(view, InProcessExecutor.create(fixture.program, this.evaluator));
            final ComputedCells old = fixture.cells();
            final Future<ScriptOutcome> running = this.submit(() -> old.run(fixture.executor(),
                    TestProgram.evaluate("a").withLimits(ENDLESS)).single());
            await(entered);

            fixture.change(view.data("x", XiniValue.of(2)), "x");
            proceed.countDown();

            assertThat(show(running.get(BOUND, TimeUnit.SECONDS))).isEqualTo("1");
            assertThat(old.settled(XiniPath.parse("a"))).isNotNull();
            assertThat(old.settled(XiniPath.parse("b"))).isNotNull();
            assertThat(fixture.settled("a")).isNull();
            assertThat(fixture.settled("b")).isNull();
            assertThat(show(fixture.read("a"))).isEqualTo("2");
        }
    }

    /**
     * Runs a task on a reader thread.
     *
     * @param <T> result type
     * @param task task
     * @return its future
     */
    @NotNull
    private <T> Future<T> submit(@NotNull final Callable<T> task) {
        return this.readers.submit(task);
    }

    /**
     * Waits for a latch, at most {@link #BOUND} seconds.
     *
     * @param latch latch
     * @throws InterruptedException if interrupted
     */
    private static void await(@NotNull final CountDownLatch latch) throws InterruptedException {
        assertThat(latch.await(BOUND, TimeUnit.SECONDS)).as("waited for the latch").isTrue();
    }

    /**
     * Waits for a latch on a script thread, which keeps waiting through interrupts, at most {@link #BOUND} seconds.
     *
     * @param latch latch
     */
    private static void awaitUninterruptibly(@NotNull final CountDownLatch latch) {
        final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(BOUND);
        while (latch.getCount() > 0L && System.nanoTime() < end) {
            try {
                latch.await(10L, TimeUnit.MILLISECONDS);
            } catch (final InterruptedException _) {
                // A script that ignores its stop keeps waiting.
            }
        }
    }

    /**
     * Waits until a reader thread is parked, as it is while it waits for the lock, at most {@link #BOUND} seconds.
     *
     * @param thread reference that the reader fills with its thread
     * @throws InterruptedException if interrupted
     */
    private static void awaitWaiting(@NotNull final AtomicReference<Thread> thread) throws InterruptedException {
        final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(BOUND);
        while (System.nanoTime() < end) {
            final Thread current = thread.get();
            if (current != null && current.getState() == Thread.State.TIMED_WAITING) {
                return;
            }
            Thread.sleep(5L);
        }
        throw new AssertionError("the reader never waited for the lock");
    }

    /**
     * Returns the notes of a failure.
     *
     * @param failure failure
     * @return the plain texts of its notes
     */
    @NotNull
    private static List<String> notes(@NotNull final ScriptFailure failure) {
        final List<String> texts = new ArrayList<>();
        for (final Note note : failure.diagnostic().notes()) {
            texts.add(note.message().toPlainString());
        }
        return texts;
    }

    /**
     * An executor that bounds its requests itself.
     *
     * @param executor the executor that runs the scripts
     * @param bound the bound it names
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record OwnBound(@NotNull ScriptExecutor executor, @NotNull AtomicReference<Duration> bound)
            implements ScriptExecutor {

        /**
         * Passes a request on.
         *
         * @param request the request
         * @return the response
         */
        @NotNull
        @Override
        public ExecutionResponse execute(@NotNull final ExecutionRequest request) {
            return this.executor.execute(request);
        }

        /**
         * Returns the bound.
         *
         * @return the bound
         */
        @NotNull
        @Override
        public Duration requestBoundOrNull() {
            return this.bound.get();
        }

        /**
         * Closes the executor that runs the scripts.
         */
        @Override
        public void close() {
            this.executor.close();
        }
    }
}
