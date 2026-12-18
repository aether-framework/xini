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

import de.splatgames.aether.nodes.process.isolation.task.TaskContext;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.isolation.wire.QuantityCatalog;
import de.splatgames.aether.xini.isolation.wire.WireExtra;
import de.splatgames.aether.xini.isolation.wire.WireOutcome;
import de.splatgames.aether.xini.isolation.wire.WorkerRequest;
import de.splatgames.aether.xini.isolation.wire.WorkerResponse;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.KeyWrite;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Runs workers that answer wrongly, and checks that the host refuses every such answer with {@code XINI6006}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TamperedWorkerTest {

    /**
     * A computed key, a plain key and a secret computed key.
     */
    private static final String APP = "#xini 1\n#scripts allow\n[s]\na: int = 1\nb: int = ${ self.a + 1 }\n"
            + "secret t: string = ${ \"hunter2\" }\n";

    /**
     * Catalog of a load without quantity types.
     */
    private static final QuantityCatalog NONE = QuantityCatalog.of(List.of());

    /**
     * An honest worker answers.
     */
    @Test
    void honestWorkerIsTrusted() {
        assertThat(read(XiniWorkerTask.class, "s.b")).isEqualTo(2);
    }

    /**
     * An answer with one outcome too many is refused.
     */
    @Test
    void tooManyOutcomes() {
        assertThat(refused(ExtraOutcome.class, "s.b")).isEqualTo("XINI6006");
    }

    /**
     * An answer of another type than the key declares is refused.
     */
    @Test
    void otherType() {
        assertThat(refused(OtherType.class, "s.b")).isEqualTo("XINI6006");
    }

    /**
     * An evaluation that claims to have written a key is refused.
     */
    @Test
    void writeOnEvaluate() {
        assertThat(refused(WriteOnEvaluate.class, "s.b")).isEqualTo("XINI6006");
    }

    /**
     * An extra answer for a key that is not computed is refused.
     */
    @Test
    void extraForPlainKey() {
        assertThat(refused(ExtraForPlainKey.class, "s.b")).isEqualTo("XINI6006");
    }

    /**
     * A secret key answered as an open value is refused, and the refusal shows no secret.
     */
    @Test
    void openAnswerForSecretKey() {
        final XiniScriptFailedException failure = failure(OpenSecret.class, "s.t");

        assertThat(failure.failure().code().id()).isEqualTo("XINI6006");
        assertThat(failure.getMessage()).doesNotContain("hunter2");
        assertThat(failure.failure().diagnostic().toString()).doesNotContain("hunter2");
    }

    /**
     * A worker whose load settings differ from the host's answers {@code XINI6006}; the host's diagnostic does not
     * repeat the worker's text.
     */
    @Test
    void settingMismatchNamesTheSetting() {
        final XiniScriptFailedException failure = failure(OtherSettings.class, "s.b");

        assertThat(failure.failure().code().id()).isEqualTo("XINI6006");
        assertThat(failure.failure().diagnostic().notes()).extracting(note -> note.message().toPlainString())
                .noneSatisfy(text -> assertThat(text).contains("builtin.zz"));
    }

    /**
     * Loads {@link #APP} with an isolation of the given task and reads an integer.
     *
     * @param task the task class
     * @param key the key
     * @return the value
     */
    static int read(@NotNull final Class<? extends XiniWorkerTask> task, @NotNull final String key) {
        try (XiniIsolation isolation = isolation(task)) {
            return XiniIsolationTest.load(isolation, APP).getInt(key);
        }
    }

    /**
     * Loads {@link #APP} with an isolation of the given task and returns the code of a read that must fail.
     *
     * @param task the task class
     * @param key the key
     * @return the code
     */
    @NotNull
    static String refused(@NotNull final Class<? extends XiniWorkerTask> task, @NotNull final String key) {
        return failure(task, key).failure().code().id();
    }

    /**
     * Loads {@link #APP} with an isolation of the given task and returns the failure of a read.
     *
     * @param task the task class
     * @param key the key
     * @return the failure
     */
    @NotNull
    static XiniScriptFailedException failure(@NotNull final Class<? extends XiniWorkerTask> task,
                                             @NotNull final String key) {
        try (XiniIsolation isolation = isolation(task)) {
            final XiniConfig config = XiniIsolationTest.load(isolation, APP);
            return assertThatExceptionOfType(XiniScriptFailedException.class)
                    .isThrownBy(() -> config.getString(key)).actual();
        }
    }

    /**
     * Creates an isolation with one worker running a task.
     *
     * @param task the task class
     * @return the isolation
     */
    @NotNull
    static XiniIsolation isolation(@NotNull final Class<? extends XiniWorkerTask> task) {
        return XiniIsolation.builder().task(task).settings(IsolationSettings.defaults().withWorkers(1)).build();
    }

    /**
     * Rewrites every outcome of an answer.
     *
     * @param response the honest answer
     * @param change the rewrite of one outcome
     * @return the rewritten answer
     */
    @NotNull
    static WorkerResponse rewrite(@NotNull final WorkerResponse response,
                                  @NotNull final UnaryOperator<ScriptOutcome> change) {
        final List<WireOutcome> outcomes = new ArrayList<>();
        for (final WireOutcome outcome : response.outcomes()) {
            outcomes.add(WireOutcome.of(change.apply(outcome.toScriptOutcome(NONE, List.of())), NONE, -1));
        }
        return WorkerResponse.of(outcomes, response.extras());
    }

    /**
     * Answers one outcome too many.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class ExtraOutcome extends XiniWorkerTask {

        /**
         * Answers twice.
         *
         * @param request the request
         * @param context the context
         * @return the tampered answer
         */
        @NotNull
        @Override
        public WorkerResponse run(@NotNull final WorkerRequest request, @NotNull final TaskContext context) {
            final WorkerResponse honest = super.run(request, context);
            final List<WireOutcome> twice = new ArrayList<>(honest.outcomes());
            twice.addAll(honest.outcomes());
            return WorkerResponse.of(twice, honest.extras());
        }
    }

    /**
     * Answers a text where an integer is declared.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class OtherType extends XiniWorkerTask {

        /**
         * Answers a text.
         *
         * @param request the request
         * @param context the context
         * @return the tampered answer
         */
        @NotNull
        @Override
        public WorkerResponse run(@NotNull final WorkerRequest request, @NotNull final TaskContext context) {
            return rewrite(super.run(request, context),
                    outcome -> ScriptOutcome.value(XiniValue.of("two"), ScriptStats.none()));
        }
    }

    /**
     * Claims a write while evaluating.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class WriteOnEvaluate extends XiniWorkerTask {

        /**
         * Adds a write.
         *
         * @param request the request
         * @param context the context
         * @return the tampered answer
         */
        @NotNull
        @Override
        public WorkerResponse run(@NotNull final WorkerRequest request, @NotNull final TaskContext context) {
            return rewrite(super.run(request, context), outcome -> outcome.withWrites(List.of(
                    new KeyWrite(XiniPath.parse("s.a"), XiniValue.of(5), false))));
        }
    }

    /**
     * Adds an extra answer for a plain key.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class ExtraForPlainKey extends XiniWorkerTask {

        /**
         * Adds the extra.
         *
         * @param request the request
         * @param context the context
         * @return the tampered answer
         */
        @NotNull
        @Override
        public WorkerResponse run(@NotNull final WorkerRequest request, @NotNull final TaskContext context) {
            final WorkerResponse honest = super.run(request, context);
            final List<WireExtra> extras = new ArrayList<>(honest.extras());
            extras.add(new WireExtra(XiniPath.parse("s.a"),
                    WireOutcome.of(ScriptOutcome.value(XiniValue.of(1), ScriptStats.none()), NONE, -1)));
            return WorkerResponse.of(honest.outcomes(), extras);
        }
    }

    /**
     * Answers a secret key with an open value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class OpenSecret extends XiniWorkerTask {

        /**
         * Drops the secret mark.
         *
         * @param request the request
         * @param context the context
         * @return the tampered answer
         */
        @NotNull
        @Override
        public WorkerResponse run(@NotNull final WorkerRequest request, @NotNull final TaskContext context) {
            return rewrite(super.run(request, context),
                    outcome -> ScriptOutcome.value(XiniValue.of("hunter2"), ScriptStats.none()));
        }
    }

    /**
     * Loads with a built-in symbol the host did not have.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class OtherSettings extends XiniWorkerTask {

        /**
         * Adds a built-in symbol to the settings before the worker loads.
         *
         * @param request the request
         * @param context the context
         * @return the answer
         */
        @NotNull
        @Override
        public WorkerResponse run(@NotNull final WorkerRequest request, @NotNull final TaskContext context) {
            final Map<String, String> settings = new LinkedHashMap<>(request.settings());
            settings.put("builtin.zz", "1");
            return super.run(request.withSettings(settings), context);
        }
    }
}
