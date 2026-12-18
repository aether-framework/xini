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
package de.splatgames.aether.xini.isolation;

import de.splatgames.aether.nodes.process.isolation.IsolationResult;
import de.splatgames.aether.nodes.process.isolation.task.TaskContext;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerFailure;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.isolation.internal.IsolatedExecutor;
import de.splatgames.aether.xini.isolation.wire.WorkerRequest;
import de.splatgames.aether.xini.isolation.wire.WorkerResponse;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The deadline of a script bounds its evaluation in the worker, and the wall time bounds the whole run.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(120)
final class IsolatedDeadlineTest {

    /**
     * Deadline of the scripts whose worker loads slowly.
     */
    private static final Duration DEADLINE = Duration.ofSeconds(2L);

    /**
     * Time a slow worker spends before it evaluates, longer than {@link #DEADLINE}.
     */
    private static final long SLOW_MILLIS = 3_000L;

    /**
     * Settings whose wall time no test here reaches on a loaded machine.
     */
    private static final IsolationSettings PATIENT = IsolationSettings.defaults().withWorkers(1)
            .withWallTime(Duration.ofSeconds(60L)).withStartTimeout(Duration.ofSeconds(60L));

    /**
     * Header of a file whose scripts run.
     */
    private static final String ALLOW = "#xini 1\n#scripts allow\n";

    /**
     * A load that takes longer than the deadline of the scripts takes nothing from a script.
     */
    @Test
    void slowLoadTakesNoTimeFromTheScript() {
        try (XiniIsolation isolation = isolation(SlowLoad.class, PATIENT)) {
            assertThat(load(isolation, DEADLINE, "a: int = 1\nb: int = ${ self.a + 1 }\n").getInt("b")).isEqualTo(2);
        }
    }

    /**
     * An endless script ends with the code of its deadline after a load that took longer than the deadline.
     */
    @Test
    void endlessScriptEndsWithTheCodeOfItsDeadline() {
        try (XiniIsolation isolation = isolation(SlowLoad.class, PATIENT)) {
            final XiniConfig config = load(isolation, DEADLINE, "x: int = ${ loop { } }\n");

            assertThat(XiniIsolationTest.failure(() -> config.getInt("x"))).isEqualTo("XINI3015");
        }
    }

    /**
     * Two threads that read at the same time both get their value when the worker takes longer to load than the
     * deadline of the scripts: the wait for the other read takes nothing from a script either.
     *
     * @throws Exception if a read does not end in time
     */
    @Test
    void waitForAnotherReadTakesNoTimeFromTheScript() throws Exception {
        final ExecutorService readers = Executors.newFixedThreadPool(2);
        try (XiniIsolation isolation = isolation(SlowLoad.class, PATIENT)) {
            final XiniConfig config = load(isolation, DEADLINE,
                    "a: int = 1\nb: int = ${ self.a + 1 }\nc: int = ${ self.a + 2 }\n");
            final CyclicBarrier together = new CyclicBarrier(2);
            final List<Callable<Integer>> reads = new ArrayList<>();
            for (final String key : List.of("b", "c")) {
                reads.add(() -> {
                    together.await(60L, TimeUnit.SECONDS);
                    return config.getInt(key);
                });
            }
            final List<Future<Integer>> read = readers.invokeAll(reads, 90L, TimeUnit.SECONDS);

            assertThat(read.get(0).get(60L, TimeUnit.SECONDS)).isEqualTo(2);
            assertThat(read.get(1).get(60L, TimeUnit.SECONDS)).isEqualTo(3);
        } finally {
            readers.shutdownNow();
        }
    }

    /**
     * The round that evaluates every key keeps the answers it finished when slow keys use up its time.
     */
    @Test
    void roundOfAllKeysKeepsWhatItFinished() {
        final StringBuilder keys = new StringBuilder("asked: int = ${ host::call(0) }\n"
                + "quick: int = ${ host::call(0) }\n");
        for (int index = 0; index < 12; index++) {
            keys.append("slow").append(index).append(": int = ${ host::call(1) }\n");
        }
        keys.append("script {\n  extern fn call(wait: int) -> int;\n}\n");
        try (XiniIsolation isolation = XiniIsolation.builder().task(CountedCalls.class)
                .settings(PATIENT.withWallTime(Duration.ofSeconds(8L))).evaluateAllAfterLoad(true).build()) {
            final XiniConfig config = load(isolation, Duration.ofSeconds(60L), keys.toString());

            assertThat(config.getInt("asked")).isEqualTo(1);
            assertThat(config.getInt("quick")).as("the second call, not one made by this read").isEqualTo(2);
        }
    }

    /**
     * A round of all keys that gives no answer holds the read that started it for one wall time, not for as long as a
     * request with the start of its worker may take.
     */
    @Test
    void roundOfAllKeysEndsWithItsWallTime() {
        final AtomicInteger sent = new AtomicInteger();
        final XiniConfig config = Xini.loader().scripts(ScriptPolicy.allow().build())
                .executor(setup -> new IsolatedExecutor(setup.program(), (request, options, sources, cancellation) ->
                        sent.incrementAndGet() > 1 ? new CompletableFuture<>() : CompletableFuture.completedFuture(
                                new IsolationResult.WorkerFailed<>(WorkerFailure.EXITED, "", "")),
                        Duration.ofMillis(500L), Duration.ofSeconds(50L), true))
                .build()
                .load(XiniSource.text("app.xini", ALLOW + "x: int = ${ 1 }\ny: int = ${ 1 }\n"));

        final long begun = System.nanoTime();
        assertThat(XiniIsolationTest.failure(() -> config.getInt("x"))).isEqualTo("XINI6004");
        assertThat(Duration.ofNanos(System.nanoTime() - begun)).isLessThan(Duration.ofSeconds(25L));
        assertThat(sent).hasValue(2);
    }

    /**
     * An evaluation beside the answer that uses all the time it gets does not cost the caller the answer.
     */
    @Test
    void blockedExtraDoesNotLoseTheAnswer() {
        try (XiniIsolation isolation = isolation(BlockedExtra.class,
                PATIENT.withWallTime(Duration.ofSeconds(8L)))) {
            final XiniConfig config = load(isolation, Duration.ofSeconds(60L),
                    "x: int = ${ host::poke() }\ny: int = ${ self.x + 1 }\nscript {\n  extern fn poke() -> int;\n}\n");

            assertThat(config.getInt("y")).isEqualTo(8);
        }
    }

    /**
     * The bound of a run follows from the wall time alone, less the margin that stops the worker, whether the scripts'
     * deadline is shorter or longer.
     */
    @Test
    void wallTimeBoundsTheRunWhateverTheDeadline() {
        assertThat(sentBound(Duration.ofSeconds(10L), Duration.ofMillis(200L))).isEqualTo(Duration.ofMillis(9_900L));
        assertThat(sentBound(Duration.ofSeconds(10L), Duration.ofSeconds(60L))).isEqualTo(Duration.ofMillis(9_900L));
    }

    /**
     * A wall time within the margin is the bound itself.
     */
    @Test
    void wallTimeWithinTheMarginIsTheBound() {
        assertThat(sentBound(Duration.ofMillis(80L), Duration.ofSeconds(5L))).isEqualTo(Duration.ofMillis(80L));
    }

    /**
     * Reads a key through an executor whose runs fail at once, and returns the bound its run was sent with.
     *
     * @param wallTime the wall time of a run
     * @param deadline the deadline of the scripts
     * @return the bound of the one run
     */
    @NotNull
    private static Duration sentBound(@NotNull final Duration wallTime, @NotNull final Duration deadline) {
        final List<Duration> bounds = new ArrayList<>();
        final XiniConfig config = Xini.loader()
                .limits(XiniLimits.defaults().withScript(ScriptLimits.defaults().withDeadline(deadline)))
                .scripts(ScriptPolicy.allow().build())
                .executor(setup -> new IsolatedExecutor(setup.program(), (request, options, sources, cancellation) -> {
                    bounds.add(options.deadline());
                    return CompletableFuture.completedFuture(
                            new IsolationResult.WorkerFailed<>(WorkerFailure.EXITED, "", ""));
                }, wallTime, Duration.ofSeconds(60L), false))
                .build()
                .load(XiniSource.text("app.xini", ALLOW + "x: int = ${ 1 }\n"));

        assertThat(XiniIsolationTest.failure(() -> config.getInt("x"))).isEqualTo("XINI6004");
        assertThat(bounds).hasSize(1);
        return bounds.getFirst();
    }

    /**
     * Creates an isolation.
     *
     * @param task the task class
     * @param settings the settings
     * @return the isolation
     */
    @NotNull
    private static XiniIsolation isolation(@NotNull final Class<? extends XiniWorkerTask> task,
                                           @NotNull final IsolationSettings settings) {
        return XiniIsolation.builder().task(task).settings(settings).build();
    }

    /**
     * Loads keys whose scripts have no step limit and the given deadline.
     *
     * @param isolation the isolation
     * @param deadline the deadline
     * @param keys the keys of the root
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final XiniIsolation isolation, @NotNull final Duration deadline,
                                   @NotNull final String keys) {
        return Xini.loader()
                .limits(XiniLimits.defaults().withScript(
                        ScriptLimits.defaults().withMaxSteps(Long.MAX_VALUE).withDeadline(deadline)))
                .executor(isolation)
                .build()
                .load(XiniSource.text("app.xini", ALLOW + keys));
    }

    /**
     * Waits for a time that no other thread ends early.
     *
     * @param millis the time in milliseconds
     */
    private static void pause(final long millis) {
        try {
            assertThat(new CountDownLatch(1).await(millis, TimeUnit.MILLISECONDS)).isFalse();
        } catch (final InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Spends more time before the evaluation than a script has.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class SlowLoad extends XiniWorkerTask {

        /**
         * Waits, then loads and answers.
         *
         * @param request the request
         * @param context the run's context
         * @return the answer
         */
        @NotNull
        @Override
        public WorkerResponse run(@NotNull final WorkerRequest request, @NotNull final TaskContext context) {
            pause(SLOW_MILLIS);
            return super.run(request, context);
        }
    }

    /**
     * Grants a function that gives the number of its calls at once, or blocks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class CountedCalls extends XiniWorkerTask {

        /**
         * Calls that did not block.
         */
        private static final AtomicInteger CALLS = new AtomicInteger();

        /**
         * Policy with the function; the argument one blocks.
         */
        private static final ScriptPolicy GRANT = ScriptPolicy.allow()
                .function(HostSignature.of("call", FunctionResultType.of(XiniType.INT), XiniType.INT), call -> {
                    if (call.argument(0).equals(XiniValue.of(1))) {
                        pause(60_000L);
                        return HostResult.of(XiniValue.of(0));
                    }
                    return HostResult.of(XiniValue.of(CALLS.incrementAndGet()));
                })
                .build();

        /**
         * Creates the task.
         */
        public CountedCalls() {
            super(GRANT);
        }
    }

    /**
     * Grants a function that answers its first call and blocks in every later one.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class BlockedExtra extends XiniWorkerTask {

        /**
         * Calls so far.
         */
        private static final AtomicInteger CALLS = new AtomicInteger();

        /**
         * Policy with the function; its first answer is seven.
         */
        private static final ScriptPolicy GRANT = ScriptPolicy.allow()
                .function(HostSignature.of("poke", FunctionResultType.of(XiniType.INT)), call -> {
                    if (CALLS.incrementAndGet() > 1) {
                        pause(60_000L);
                    }
                    return HostResult.of(XiniValue.of(7));
                })
                .build();

        /**
         * Creates the task.
         */
        public BlockedExtra() {
            super(GRANT);
        }
    }
}
