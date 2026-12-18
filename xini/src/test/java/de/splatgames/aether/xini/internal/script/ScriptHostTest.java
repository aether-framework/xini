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
package de.splatgames.aether.xini.internal.script;

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.internal.session.LoadOutcome;
import de.splatgames.aether.xini.internal.session.LoadRoot;
import de.splatgames.aether.xini.internal.session.LoadSession;
import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.eval.ExecutorSetup;
import de.splatgames.aether.xini.runtime.eval.RunEnvironment;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.type.HostGrants;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Tests the script settings of a loader: the policy, the executor factory and the grants a load supplies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptHostTest {

    @Test
    @DisplayName("the default denies, grants nothing and uses the in-process executor")
    void defaultDenies() {
        assertThat(ScriptHost.DEFAULT.policy()).isSameAs(ScriptPolicy.deny());
        assertThat(ScriptHost.DEFAULT.factory()).isSameAs(ScriptExecutorFactory.inProcess());
        assertThat(ScriptHost.DEFAULT.ceiling()).isEqualTo(ScriptMode.DENY);
        assertThat(ScriptHost.DEFAULT.grants()).isSameAs(HostGrants.NONE);
        assertThat(ScriptHost.DEFAULT.toString()).isEqualTo("DENY");
        assertThat(LoadSettings.defaults().scriptHost()).isSameAs(ScriptHost.DEFAULT);
    }

    @Test
    @DisplayName("a mode is the shared policy of that ceiling without grants")
    void modeIsAPolicyWithoutGrants() {
        assertThat(ScriptHost.DEFAULT.withMode(ScriptMode.DENY).policy()).isSameAs(ScriptPolicy.deny());
        assertThat(ScriptHost.DEFAULT.withMode(ScriptMode.TEXT).policy()).isSameAs(ScriptPolicy.text());
        final ScriptHost allow = ScriptHost.DEFAULT.withMode(ScriptMode.ALLOW);
        assertThat(allow.policy()).isSameAs(ScriptHost.DEFAULT.withMode(ScriptMode.ALLOW).policy());
        assertThat(allow.ceiling()).isEqualTo(ScriptMode.ALLOW);
        assertThat(allow.grants()).isSameAs(HostGrants.NONE);
        assertThat(allow.toString()).isEqualTo("ALLOW");
        assertThat(LoadSettings.defaults().withScriptFallback(ScriptMode.ALLOW))
                .isEqualTo(LoadSettings.defaults().withScriptFallback(ScriptMode.ALLOW))
                .hasSameHashCodeAs(LoadSettings.defaults().withScriptFallback(ScriptMode.ALLOW));
    }

    @Test
    @DisplayName("mode and policy replace each other, the last call wins, and the factory stays")
    void lastCallWins() {
        final ScriptPolicy policy = ScriptPolicy.allow().random(5L).build();
        final ScriptExecutorFactory factory = new RecordingFactory();

        final LoadSettings policyLast = LoadSettings.defaults().withExecutorFactory(factory)
                .withScriptFallback(ScriptMode.TEXT).withScriptPolicy(policy);
        final LoadSettings modeLast = LoadSettings.defaults().withExecutorFactory(factory)
                .withScriptPolicy(policy).withScriptFallback(ScriptMode.TEXT);

        assertThat(policyLast.scriptHost().policy()).isSameAs(policy);
        assertThat(policyLast.scriptFallback()).isEqualTo(ScriptMode.ALLOW);
        assertThat(policyLast.scriptHost().factory()).isSameAs(factory);
        assertThat(modeLast.scriptHost().policy()).isSameAs(ScriptPolicy.text());
        assertThat(modeLast.scriptFallback()).isEqualTo(ScriptMode.TEXT);
        assertThat(modeLast.scriptHost().factory()).isSameAs(factory);
    }

    @Test
    @DisplayName("a policy counts in equality by identity and in the summary by its counts only")
    void policyEqualityAndSummary() {
        final ScriptPolicy policy = ScriptPolicy.allow().random(5L).build();
        final ScriptPolicy other = ScriptPolicy.allow().random(5L).build();

        assertThat(LoadSettings.defaults().withScriptPolicy(policy))
                .isEqualTo(LoadSettings.defaults().withScriptPolicy(policy))
                .isNotEqualTo(LoadSettings.defaults().withScriptPolicy(other))
                .hasSameHashCodeAs(LoadSettings.defaults().withScriptPolicy(other));
        assertThat(ScriptHost.DEFAULT.withPolicy(policy).toString())
                .isEqualTo("ScriptPolicy[ALLOW, 0 functions, random, 0 variables]");
        assertThat(ScriptHost.DEFAULT.withFactory(new RecordingFactory()).toString())
                .isEqualTo("DENY, executor=custom");
        assertThat(LoadSettings.defaults().withExecutorFactory(new RecordingFactory()))
                .isNotEqualTo(LoadSettings.defaults());
    }

    @Test
    @DisplayName("opening calls the factory once with the program and the policy and hands its executor back")
    void openCallsTheFactory() {
        final ScriptPolicy policy = ScriptPolicy.allow().random(5L).build();
        final RecordingFactory factory = new RecordingFactory();
        final ScriptProgram program = new EmptyProgram();

        final ScriptHost host = ScriptHost.DEFAULT.withPolicy(policy).withFactory(factory);
        try (ScriptExecutor executor = host.open(program)) {
            assertThat(executor).isSameAs(factory.made.getFirst());
        }

        assertThat(factory.setups).hasSize(1);
        assertThat(factory.setups.getFirst().program()).isSameAs(program);
        assertThat(factory.setups.getFirst().policy()).isSameAs(policy);
    }

    @Test
    @DisplayName("a factory that returns no executor is a defect of the host")
    void factoryWithoutExecutor() {
        final ScriptHost host = ScriptHost.DEFAULT.withFactory(_ -> null);

        assertThatIllegalStateException().isThrownBy(() -> host.open(new EmptyProgram()))
                .withMessage("the executor factory returned no executor");
        assertThatNullPointerException().isThrownBy(() -> host.open(null)).withMessage("program");
        assertThatNullPointerException().isThrownBy(() -> host.withPolicy(null)).withMessage("policy");
        assertThatNullPointerException().isThrownBy(() -> host.withFactory(null)).withMessage("factory");
        assertThatNullPointerException().isThrownBy(() -> host.withMode(null)).withMessage("mode");
    }

    @Test
    @DisplayName("a load supplies the grants of the policy to the script queries")
    void loadSuppliesTheGrants() {
        final ScriptPolicy policy = ScriptPolicy.allow()
                .clock(Clock.fixed(Instant.parse("2026-12-16T10:15:30Z"), ZoneOffset.UTC)).build();
        final LoadRoot root = LoadRoot.memory("a.xini", _ -> """
                #xini 1
                #scripts allow
                script { extern clock; }
                k = 1
                """.getBytes(StandardCharsets.UTF_8), null);

        final LoadOutcome outcome = LoadSession.load(LoadSettings.defaults().withScriptPolicy(policy), root);

        assertThat(outcome.isLoaded()).isTrue();
        final PublishedState state = outcome.state();
        final HostGrants grants = Objects.requireNonNull(
                state.evaluator().inputOrNull(XiniScriptQueries.HOST_GRANTS, state.snapshot().load()), "grants");
        assertThat(grants.grantsClock()).isTrue();
        assertThat(grants.grantsRandom()).isFalse();
        assertThat(grants.functions().isEmpty()).isTrue();
        assertThat(state.evaluator().accumulated(XiniScriptQueries.EXTERN_BINDINGS, state.snapshot().load(),
                Accumulator.DIAGNOSTICS)).isEmpty();
    }

    @Test
    @DisplayName("a load without a policy supplies no grant")
    void silenceSuppliesNoGrant() {
        final LoadRoot root = LoadRoot.memory("a.xini", _ -> "k = v\n".getBytes(StandardCharsets.UTF_8), null);

        final PublishedState state = LoadSession.load(LoadSettings.defaults(), root).state();

        assertThat(state.evaluator().inputOrNull(XiniScriptQueries.HOST_GRANTS, state.snapshot().load()))
                .isSameAs(HostGrants.NONE);
    }

    @Test
    @DisplayName("a factory that names a policy decides it when the host stated none")
    void factoryPolicyIsAdopted() {
        final ScriptPolicy decided = ScriptPolicy.allow().random(5L).environment(Set.of("HOME")).build();
        final ScriptExecutorFactory factory = new DecidingFactory(decided);

        final LoadSettings settings = LoadSettings.defaults().withExecutorFactory(factory).withAdoptedScriptPolicy();

        assertThat(settings.scriptHost().policy()).isSameAs(decided);
        assertThat(settings.scriptHost().stated()).isFalse();
        assertThat(settings.scriptFallback()).isEqualTo(ScriptMode.ALLOW);
        assertThat(settings.scriptHost().grants().grantsVariable("HOME")).isTrue();
        assertThat(settings.withAdoptedScriptPolicy()).isSameAs(settings);
        final LoadSettings plain = LoadSettings.defaults();
        assertThat(plain.withAdoptedScriptPolicy()).isSameAs(plain);
    }

    @Test
    @DisplayName("a stated policy that grants the same as the factory's gives way to it")
    void equalStatedPolicyGivesWay() {
        final ScriptPolicy decided = ScriptPolicy.allow().random(5L).build();
        final ScriptPolicy stated = ScriptPolicy.allow().random(9L).build();

        final ScriptHost host = ScriptHost.DEFAULT.withPolicy(stated).withFactory(new DecidingFactory(decided)).adopt();

        assertThat(host.policy()).isSameAs(decided);
        assertThat(host.stated()).isTrue();
    }

    @Test
    @DisplayName("a stated policy that differs from the factory's is refused, naming the difference")
    void differentStatedPolicyIsRefused() {
        final ScriptPolicy decided = ScriptPolicy.allow().random(5L).environment(Set.of("HOME", "USER")).build();
        final ScriptPolicy stated = ScriptPolicy.allow()
                .clock(Clock.fixed(Instant.parse("2026-12-16T10:15:30Z"), ZoneOffset.UTC))
                .environment(Set.of("HOME", "PATH")).build();
        final ScriptHost host = ScriptHost.DEFAULT.withPolicy(stated).withFactory(new DecidingFactory(decided));

        assertThatIllegalStateException().isThrownBy(host::adopt)
                .withMessage("the loader's script policy differs from the executor's: clock only in the loader; "
                        + "random only in the executor; variable PATH only in the loader; "
                        + "variable USER only in the executor");
        assertThatIllegalStateException()
                .isThrownBy(() -> ScriptHost.DEFAULT.withMode(ScriptMode.TEXT)
                        .withFactory(new DecidingFactory(ScriptPolicy.allow().build())).adopt())
                .withMessage("the loader's script policy differs from the executor's: "
                        + "ceiling text in the loader, allow in the executor");
    }

    /**
     * Factory that records every setup and makes an executor that does nothing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecordingFactory implements ScriptExecutorFactory {

        /**
         * Setups in call order.
         */
        @NotNull
        private final List<ExecutorSetup> setups = new ArrayList<>();

        /**
         * Executors in call order.
         */
        @NotNull
        private final List<ScriptExecutor> made = new ArrayList<>();

        /**
         * Records the setup and makes an idle executor.
         *
         * @param setup program and policy of the load
         * @return a new idle executor
         */
        @NotNull
        @Override
        public ScriptExecutor create(@NotNull final ExecutorSetup setup) {
            this.setups.add(setup);
            final ScriptExecutor executor = new IdleExecutor();
            this.made.add(executor);
            return executor;
        }

        /**
         * Returns a name that must never reach a summary.
         *
         * @return a fixed marker
         */
        @NotNull
        @Override
        public String toString() {
            return "factory-name-leak";
        }
    }

    /**
     * Executor that refuses every request.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class IdleExecutor implements ScriptExecutor {

        /**
         * Refuses the request; the tests never execute.
         *
         * @param request ignored request
         * @return never
         * @throws UnsupportedOperationException always
         */
        @NotNull
        @Override
        public ExecutionResponse execute(@NotNull final ExecutionRequest request) {
            throw new UnsupportedOperationException("idle");
        }

        /**
         * Does nothing.
         */
        @Override
        public void close() {
            // nothing to release
        }
    }

    /**
     * Program without scripts.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class EmptyProgram implements ScriptProgram {

        /**
         * Reports no errors.
         *
         * @return {@code false}
         */
        @Override
        public boolean hasErrors() {
            return false;
        }

        /**
         * Finds no computed key.
         *
         * @param key path of a key
         * @return {@code null}
         */
        @Nullable
        @Override
        public CompiledScript computed(@NotNull final XiniPath key) {
            return null;
        }

        /**
         * Finds no check.
         *
         * @param check path of a check
         * @return {@code null}
         */
        @Nullable
        @Override
        public CompiledScript check(@NotNull final XiniPath check) {
            return null;
        }

        /**
         * Finds no function.
         *
         * @param function path of a function
         * @return {@code null}
         */
        @Nullable
        @Override
        public CompiledFunction function(@NotNull final XiniPath function) {
            return null;
        }

        /**
         * Reports no secret function.
         *
         * @param function path of a function
         * @return {@code false}
         */
        @Override
        public boolean isSecretFunction(@NotNull final XiniPath function) {
            return false;
        }

        /**
         * Reports no volatile function.
         *
         * @param function path of a function
         * @return {@code false}
         */
        @Override
        public boolean isVolatileFunction(@NotNull final XiniPath function) {
            return false;
        }

        /**
         * Reports no write target.
         *
         * @param function path of a function
         * @return an empty set
         */
        @NotNull
        @Override
        public @Unmodifiable Set<XiniPath> writeTargets(@NotNull final XiniPath function) {
            return Set.of();
        }

        /**
         * Refuses to open; the tests never execute.
         *
         * @param request ignored request
         * @return never
         * @throws UnsupportedOperationException always
         */
        @NotNull
        @Override
        public RunEnvironment open(@NotNull final ExecutionRequest request) {
            throw new UnsupportedOperationException("empty");
        }
    }

    /**
     * Factory that decides the policy of its executors and makes executors that do nothing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DecidingFactory implements ScriptExecutorFactory {

        /**
         * Policy the factory decides.
         */
        @NotNull
        private final ScriptPolicy decided;

        /**
         * Creates the factory.
         *
         * @param decided policy the factory decides
         */
        private DecidingFactory(@NotNull final ScriptPolicy decided) {
            this.decided = decided;
        }

        /**
         * Makes an idle executor.
         *
         * @param setup ignored setup
         * @return a new idle executor
         */
        @NotNull
        @Override
        public ScriptExecutor create(@NotNull final ExecutorSetup setup) {
            return new IdleExecutor();
        }

        /**
         * Returns the decided policy.
         *
         * @return the policy given at construction
         */
        @NotNull
        @Override
        public ScriptPolicy policy() {
            return this.decided;
        }
    }
}
