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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.eval.ExecutorSetup;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.eval.StateImage;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Runs loads whose scripts run in real worker processes.
 *
 * <p>Every isolation is closed in the test that opened it, which stops its workers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniIsolationTest {

    /**
     * A plain key and computed keys that read it.
     */
    private static final String APP = "#xini 1\n#scripts allow\n[s]\na: int = 1\nb: int = ${ self.a + 1 }\n"
            + "c: int = ${ self.b * 2 }\nd: int = ${ self.a + 10 }\n";

    /**
     * Settings with one worker.
     */
    private static final IsolationSettings ONE = IsolationSettings.defaults().withWorkers(1);

    /**
     * A computed key evaluates in a worker and the pool starts once.
     */
    @Test
    void evaluatesInAWorker() {
        try (XiniIsolation isolation = XiniIsolation.builder().settings(ONE).build()) {
            final XiniConfig config = load(isolation, APP);

            assertThat(config.getInt("s.c")).isEqualTo(4);
            assertThat(config.getInt("s.b")).isEqualTo(2);
            assertThat(isolation.starts()).isEqualTo(1);
        }
    }

    /**
     * A load without scripts starts no worker.
     */
    @Test
    void scriptFreeLoadStartsNoWorker() {
        try (XiniIsolation isolation = XiniIsolation.builder().settings(ONE).build()) {
            final XiniConfig config = load(isolation, "#xini 1\n[s]\na: int = 1\n");

            assertThat(config.getInt("s.a")).isEqualTo(1);
            assertThat(isolation.starts()).isZero();
        }
    }

    /**
     * A live value set on the host reaches the worker as an overlay.
     */
    @Test
    void liveValueReachesTheWorker() {
        try (XiniIsolation isolation = XiniIsolation.builder().settings(ONE).build()) {
            final XiniConfig config = load(isolation, APP);

            config.set("s.a", 5);

            assertThat(config.getInt("s.b")).isEqualTo(6);
            assertThat(config.getInt("s.c")).isEqualTo(12);
        }
    }

    /**
     * Two loads share one pool; after the isolation is closed a request answers {@code XINI6004}.
     */
    @Test
    void sharesOnePoolAndRefusesAfterClose() {
        final XiniIsolation isolation = XiniIsolation.builder().settings(ONE).build();
        try {
            final XiniConfig first = load(isolation, APP);
            final XiniConfig second = load(isolation, APP);

            assertThat(first.getInt("s.b")).isEqualTo(2);
            assertThat(second.getInt("s.d")).isEqualTo(11);
            assertThat(isolation.starts()).isEqualTo(1);

            isolation.close();
            isolation.close();

            assertThat(failure(() -> first.getInt("s.c"))).isEqualTo("XINI6004");
            assertThat(isolation.starts()).isEqualTo(1);
        } finally {
            isolation.close();
        }
    }

    /**
     * Outcomes come back in request order.
     */
    @Test
    void answersInRequestOrder() {
        final Tap tap;
        try (XiniIsolation isolation = XiniIsolation.builder().settings(ONE).build()) {
            tap = new Tap(isolation);
            load(tap, APP);

            final ExecutionResponse response = tap.executor().execute(ExecutionRequest.evaluate(List.of(
                    XiniPath.parse("s.d"), XiniPath.parse("s.b"), XiniPath.parse("s.c"))));

            assertThat(response.outcomes()).extracting(XiniIsolationTest::value)
                    .containsExactly(XiniValue.of(11), XiniValue.of(2), XiniValue.of(4));
        }
    }

    /**
     * A cancelled request answers with the runtime's cancellation.
     */
    @Test
    void cancelledRequestIsCancelled() {
        try (XiniIsolation isolation = XiniIsolation.builder().settings(ONE).build()) {
            final Tap tap = new Tap(isolation);
            load(tap, APP);
            final CancellationSource source = CancellationSource.create();
            source.cancel();

            final ScriptOutcome outcome = tap.executor().execute(ExecutionRequest.evaluate(XiniPath.parse("s.b"))
                    .withCancellation(source.token())).single();

            assertThat(code(outcome)).isEqualTo("XINI3016");
        }
    }

    /**
     * The step limit of the load applies in the worker.
     */
    @Test
    void stepLimitApplies() {
        try (XiniIsolation isolation = XiniIsolation.builder().settings(ONE).build()) {
            final XiniConfig config = Xini.loader()
                    .limits(XiniLimits.defaults().withScript(ScriptLimits.defaults().withMaxSteps(200L)))
                    .executor(isolation)
                    .build()
                    .load(XiniSource.text("app.xini", "#xini 1\n#scripts allow\n[s]\nx: int = ${ loop { } }\n"));

            assertThat(failure(() -> config.getInt("s.x"))).isEqualTo("XINI3011");
        }
    }

    /**
     * A worker that runs past its wall time answers {@code XINI6005}, and the next request runs in a fresh worker.
     */
    @Test
    void wallTimeEndsTheWorkerAndTheNextRequestSucceeds() {
        try (XiniIsolation isolation = XiniIsolation.builder()
                .settings(ONE.withWallTime(Duration.ofSeconds(8L)))
                .build()) {
            final XiniConfig config = Xini.loader()
                    .limits(XiniLimits.defaults().withScript(ScriptLimits.defaults()
                            .withMaxSteps(Long.MAX_VALUE).withDeadline(Duration.ofMinutes(1L))))
                    .executor(isolation)
                    .build()
                    .load(XiniSource.text("app.xini", APP + "x: int = ${ loop { } }\n"));

            assertThat(failure(() -> config.getInt("s.x"))).isEqualTo("XINI6005");
            assertThat(config.getInt("s.b")).isEqualTo(2);
        }
    }

    /**
     * Eight threads read eight keys of one load at once, and each gets its own answer.
     *
     * @throws Exception if a thread fails or the wait ends
     */
    @Test
    void concurrentRequestsGetTheirOwnAnswers() throws Exception {
        final StringBuilder text = new StringBuilder("#xini 1\n#scripts allow\n[s]\na: int = 1\n");
        for (int index = 0; index < 8; index++) {
            text.append('k').append(index).append(": int = ${ self.a + ").append(index).append(" }\n");
        }
        final ExecutorService threads = Executors.newFixedThreadPool(8);
        try (XiniIsolation isolation = XiniIsolation.builder().settings(ONE.withWorkers(2)).build()) {
            final XiniConfig config = load(isolation, text.toString());
            final CountDownLatch start = new CountDownLatch(1);
            final List<Future<Integer>> answers = new ArrayList<>();
            for (int index = 0; index < 8; index++) {
                final String key = "s.k" + index;
                answers.add(threads.submit(() -> {
                    assertThat(start.await(60L, TimeUnit.SECONDS)).isTrue();
                    return config.getInt(key);
                }));
            }
            start.countDown();
            for (int index = 0; index < 8; index++) {
                assertThat(answers.get(index).get(120L, TimeUnit.SECONDS)).isEqualTo(1 + index);
            }
        } finally {
            threads.shutdownNow();
            assertThat(threads.awaitTermination(60L, TimeUnit.SECONDS)).isTrue();
        }
    }

    /**
     * A list nested 512 levels deep comes back from a worker.
     */
    @Test
    void deepListReturns() {
        final StringBuilder script = new StringBuilder("let v0 = 1; ");
        for (int step = 1; step <= 8; step++) {
            script.append("let v").append(step).append(" = ").append("[".repeat(64)).append('v').append(step - 1)
                    .append("]".repeat(64)).append("; ");
        }
        try (XiniIsolation isolation = XiniIsolation.builder().settings(ONE).build()) {
            final Tap tap = new Tap(isolation);
            load(tap, "#xini 1\n#scripts allow\n[s]\ny = ${ " + script + "v8 }\n");

            XiniValue value = value(tap.executor().execute(ExecutionRequest.evaluate(XiniPath.parse("s.y")))
                    .single());
            int depth = 0;
            while (value instanceof final XiniValue.ListValue list) {
                depth++;
                value = list.elements().getFirst();
            }
            assertThat(depth).isEqualTo(512);
        }
    }

    /**
     * A loader whose policy grants what the task does not refuses to build.
     */
    @Test
    void policyMismatchRefuses() {
        try (XiniIsolation isolation = XiniIsolation.builder().settings(ONE).build()) {
            assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> Xini.loader()
                    .scripts(ScriptPolicy.allow().clock(Clock.systemUTC()).build())
                    .executor(isolation)
                    .build());
            assertThat(XiniIsolation.samePolicy(ScriptPolicy.allow().build(), ScriptPolicy.allow().build()))
                    .isTrue();
            assertThat(XiniIsolation.samePolicy(ScriptPolicy.allow().build(),
                    ScriptPolicy.allow().clock(Clock.systemUTC()).build())).isFalse();
            assertThat(isolation.starts()).isZero();
        }
    }

    /**
     * {@code create} refuses a setup whose policy differs from the task's.
     */
    @Test
    void createRefusesAnotherPolicy() {
        try (XiniIsolation isolation = XiniIsolation.builder().settings(ONE).build()) {
            final Tap tap = new Tap(isolation);
            load(tap, APP);
            final ExecutorSetup other = ExecutorSetup.of(tap.setup().program(),
                    ScriptPolicy.allow().clock(Clock.systemUTC()).build());

            assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> isolation.create(other))
                    .withMessage("the worker task grants differ from the loader's script policy");
        }
    }

    /**
     * Every argument is checked for {@code null}.
     */
    @Test
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> XiniIsolation.builder().task(null));
        assertThatNullPointerException().isThrownBy(() -> XiniIsolation.builder().settings(null));
        try (XiniIsolation isolation = XiniIsolation.builder().build()) {
            assertThatNullPointerException().isThrownBy(() -> isolation.create(null));
        }
    }

    /**
     * A task class the worker could not create is refused when the isolation is built.
     */
    @Test
    void refusesUnusableTasks() {
        assertThatExceptionOfType(IllegalArgumentException.class)
                .isThrownBy(() -> XiniIsolation.builder().task(AbstractTask.class).build());
        assertThatExceptionOfType(IllegalArgumentException.class)
                .isThrownBy(() -> XiniIsolation.builder().task(HiddenTask.class).build());
        assertThatExceptionOfType(IllegalArgumentException.class)
                .isThrownBy(() -> XiniIsolation.builder().task(ArgumentTask.class).build());
    }

    /**
     * A secret computed key reaches its typed getter, and no string form of the run shows it.
     */
    @Test
    void secretShowsInNoStringForm() {
        try (XiniIsolation isolation = XiniIsolation.builder().settings(ONE).build()) {
            final Tap tap = new Tap(isolation);
            final XiniConfig config = load(tap, "#xini 1\n#scripts allow\n[s]\n"
                    + "secret t: string = ${ \"hunter2\" }\nsecret u: int = ${ 1 / 0 }\n");

            assertThat(config.getString("s.t")).isEqualTo("hunter2");
            final ScriptOutcome outcome = tap.executor().execute(ExecutionRequest.evaluate(XiniPath.parse("s.t")))
                    .single();
            final XiniScriptFailedException trap = assertThatExceptionOfType(XiniScriptFailedException.class)
                    .isThrownBy(() -> config.getInt("s.u")).actual();
            final StateImage image = tap.setup().program().image();
            assertThat(image).isNotNull();

            assertThat(outcome.isSecret()).isTrue();
            assertThat(List.of(outcome.toString(), isolation.toString(), tap.executor().toString(), image.toString(),
                    image.files().toString(), config.toString(), trap.getMessage(),
                    trap.failure().diagnostic().toString()))
                    .allSatisfy(text -> assertThat(text).doesNotContain("hunter2"));
        }
    }

    /**
     * The string form names the task and the settings, never a path.
     */
    @Test
    void toStringNamesNoPath() {
        try (XiniIsolation isolation = XiniIsolation.builder().build()) {
            assertThat(isolation.toString())
                    .isEqualTo("XiniIsolation[task=XiniWorkerTask, workers=1, wallTime=PT10S, evaluateAll=false]");
        }
    }

    /**
     * A computed key that reads a computed key without a value gets its answer, and the worker's answer for the
     * key it read is accepted.
     */
    @Test
    void absentComputedValueReadByAnotherIsAccepted() {
        try (XiniIsolation isolation = XiniIsolation.builder().settings(ONE).build()) {
            final XiniConfig config = load(isolation,
                    "#xini 1\n#scripts allow\na: int? = ${ None }\nb: int = ${ self.a ?? 1 }\n");

            assertThat(config.getInt("b")).isEqualTo(1);
        }
    }

    /**
     * A state in which a key was removed is shipped, and the worker answers for it.
     */
    @Test
    void removedKeyStateIsShipped() {
        try (XiniIsolation isolation = XiniIsolation.builder().settings(ONE).build()) {
            final XiniConfig hosted = load(isolation,
                    "#xini 1\n#scripts allow\np = 3\na: int = 1\nb: int = ${ self.a + 1 }\n");
            hosted.remove("p");

            assertThat(hosted.getInt("b")).isEqualTo(2);
        }
    }

    /**
     * Loading a file that includes another through an isolation evaluates keys of both.
     */
    @Test
    void multiFileLoadEvaluates() {
        try (XiniIsolation isolation = XiniIsolation.builder().settings(ONE).build()) {
            final XiniConfig config = Xini.loader().executor(isolation).build().load(XiniSource.memory(
                    XiniMemoryFiles.of(Map.of(
                            "app.xini", "#xini 1\n#scripts allow\n#include 'part.xini'\n"
                                    + "b: int = ${ self.a + 1 }\n",
                            "part.xini", "#xini 1\n#scripts allow\na: int = 1\nc: int = ${ self.a + 5 }\n")),
                    "app.xini"));

            assertThat(config.getInt("b")).isEqualTo(2);
            assertThat(config.getInt("c")).isEqualTo(6);
        }
    }

    /**
     * With every key evaluated after the load, one key that never ends does not turn the answer of a cheap key into
     * a failure.
     */
    @Test
    void slowKeyDoesNotSpoilTheCheapOne() {
        try (XiniIsolation isolation = XiniIsolation.builder()
                .settings(ONE.withWallTime(Duration.ofSeconds(4L)))
                .evaluateAllAfterLoad(true)
                .build()) {
            final XiniConfig config = Xini.loader()
                    .limits(XiniLimits.defaults().withScript(ScriptLimits.defaults().withMaxSteps(Long.MAX_VALUE)))
                    .executor(isolation)
                    .build()
                    .load(XiniSource.text("app.xini", APP + "x: int = ${ loop { } }\n"));

            assertThat(config.getInt("s.b")).isEqualTo(2);
            assertThat(config.getInt("s.c")).isEqualTo(4);
            assertThat(failure(() -> config.getInt("s.x"))).isEqualTo("XINI6005");
        }
    }

    /**
     * Loads a text with an isolation or another factory.
     *
     * @param factory the factory
     * @param text the root text
     * @return the configuration
     */
    @NotNull
    static XiniConfig load(@NotNull final ScriptExecutorFactory factory, @NotNull final String text) {
        return Xini.loader().executor(factory).build().load(XiniSource.text("app.xini", text));
    }

    /**
     * Runs a read that must fail and returns its code.
     *
     * @param read the read
     * @return the failure's code
     */
    @NotNull
    static String failure(@NotNull final Runnable read) {
        return assertThatExceptionOfType(XiniScriptFailedException.class).isThrownBy(read::run).actual()
                .failure().code().id();
    }

    /**
     * Returns the value of an outcome that must be a value.
     *
     * @param outcome the outcome
     * @return its value
     */
    @NotNull
    static XiniValue value(@NotNull final ScriptOutcome outcome) {
        assertThat(outcome).as(() -> outcome instanceof final ScriptOutcome.Trapped trapped
                ? trapped.failure().diagnostic().toString() : "").isInstanceOf(ScriptOutcome.Value.class);
        return ((ScriptOutcome.Value) outcome).value();
    }

    /**
     * Returns the code of an outcome that must be trapped.
     *
     * @param outcome the outcome
     * @return its code
     */
    @NotNull
    static String code(@NotNull final ScriptOutcome outcome) {
        assertThat(outcome).isInstanceOf(ScriptOutcome.Trapped.class);
        return ((ScriptOutcome.Trapped) outcome).failure().code().id();
    }

    /**
     * Passes a load to an isolation and keeps the setup and the executor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Tap implements ScriptExecutorFactory {

        /**
         * The isolation.
         */
        @NotNull
        private final XiniIsolation isolation;

        /**
         * The load's setup, once it asked.
         */
        @Nullable
        private ExecutorSetup setup;

        /**
         * The executor, once the load asked.
         */
        @Nullable
        private ScriptExecutor executor;

        /**
         * Creates a tap.
         *
         * @param isolation the isolation
         */
        Tap(@NotNull final XiniIsolation isolation) {
            this.isolation = isolation;
        }

        /**
         * Returns the isolation's policy.
         *
         * @return the policy
         */
        @NotNull
        @Override
        public ScriptPolicy policy() {
            return this.isolation.policy();
        }

        /**
         * Creates the isolation's executor and keeps it.
         *
         * @param created the setup
         * @return the executor
         */
        @NotNull
        @Override
        public synchronized ScriptExecutor create(@NotNull final ExecutorSetup created) {
            this.setup = created;
            this.executor = this.isolation.create(created);
            return this.executor;
        }

        /**
         * Returns the kept setup.
         *
         * @return the setup
         */
        @NotNull
        synchronized ExecutorSetup setup() {
            assertThat(this.setup).isNotNull();
            return this.setup;
        }

        /**
         * Returns the kept executor.
         *
         * @return the executor
         */
        @NotNull
        synchronized ScriptExecutor executor() {
            assertThat(this.executor).isNotNull();
            return this.executor;
        }
    }

    /**
     * A task that cannot be created because it is abstract.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public abstract static class AbstractTask extends XiniWorkerTask {
    }

    /**
     * A task that cannot be created because it is not public.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class HiddenTask extends XiniWorkerTask {
    }

    /**
     * A task that cannot be created because its constructor takes an argument.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class ArgumentTask extends XiniWorkerTask {

        /**
         * Creates the task.
         *
         * @param policy the policy
         */
        public ArgumentTask(@NotNull final ScriptPolicy policy) {
            super(policy);
        }
    }
}
