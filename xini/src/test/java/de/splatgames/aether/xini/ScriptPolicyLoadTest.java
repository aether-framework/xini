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
package de.splatgames.aether.xini;

import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.eval.ExecutorSetup;
import de.splatgames.aether.xini.runtime.eval.ScriptExecutorFactory;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Tests the script policy and the executor factory a host hands to the loader.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptPolicyLoadTest {

    /**
     * A file that requests scripts and claims a module name.
     */
    @NotNull
    private static final XiniSource NAMED = XiniSource.text("app.xini",
            "#xini 1\n#module app.main\n#scripts allow\nvalue = yes\n");

    @Test
    @DisplayName("silence means deny: without a scripts call the ceiling is DENY")
    void silenceMeansDeny() {
        final XiniLoader loader = Xini.loader().build();

        assertThat(loader.load(NAMED).snapshot().files().getFirst().scriptMode()).isEqualTo(ScriptMode.DENY);
        assertThat(loader.toString()).contains("scripts=DENY");
    }

    @Test
    @DisplayName("a policy sets the ceiling, and the mode form is the policy without grants")
    void policySetsTheCeiling() {
        final XiniLoader granted = Xini.loader().scripts(ScriptPolicy.allow().random(1L).build()).build();
        final XiniLoader mode = Xini.loader().scripts(ScriptMode.ALLOW).build();

        assertThat(granted.load(NAMED).snapshot().files().getFirst().scriptMode()).isEqualTo(ScriptMode.ALLOW);
        assertThat(mode.load(NAMED).snapshot().files().getFirst().scriptMode()).isEqualTo(ScriptMode.ALLOW);
        assertThat(mode.toString()).contains("scripts=ALLOW,");
        assertThat(Xini.loader().scripts(ScriptPolicy.text()).load(NAMED).snapshot().files().getFirst()
                .scriptMode()).isEqualTo(ScriptMode.TEXT);
    }

    @Test
    @DisplayName("the mode form and the policy form replace each other, in both orders the last call wins")
    void lastCallWins() {
        final ScriptPolicy policy = ScriptPolicy.allow().random(1L).build();

        final XiniLoader policyLast = Xini.loader().scripts(ScriptMode.TEXT).scripts(policy).build();
        final XiniLoader modeLast = Xini.loader().scripts(policy).scripts(ScriptMode.TEXT).build();

        assertThat(policyLast.load(NAMED).snapshot().files().getFirst().scriptMode()).isEqualTo(ScriptMode.ALLOW);
        assertThat(policyLast.toString()).contains("scripts=ScriptPolicy[ALLOW, 0 functions, random, 0 variables]");
        assertThat(modeLast.load(NAMED).snapshot().files().getFirst().scriptMode()).isEqualTo(ScriptMode.TEXT);
        assertThat(modeLast.toString()).contains("scripts=TEXT,");
    }

    @Test
    @DisplayName("the mode form grants nothing: an extern function and a capability fail the load")
    void modeFormGrantsNothing() {
        final XiniLoader loader = Xini.loader().scripts(ScriptMode.ALLOW).build();

        final XiniLoadResult function = loader.tryLoad(XiniSource.text("app.xini",
                "#xini 1\n#scripts allow\nscript {\n  extern fn f(x: long) -> long;\n}\nv: long = 1\n"));
        final XiniLoadResult clock = loader.tryLoad(XiniSource.text("app.xini",
                "#xini 1\n#scripts allow\nscript {\n  extern clock;\n}\nv: long = 1\n"));

        assertThat(function.codes()).containsExactly("XINI2611");
        assertThat(clock.codes()).containsExactly("XINI2613");
        assertThat(function.configOrNull()).isNull();
        assertThat(clock.configOrNull()).isNull();
    }

    @Test
    @DisplayName("a registration whose parameter differs from the declaration fails the load with XINI2612")
    void differingRegistrationFails() {
        final ScriptPolicy policy = ScriptPolicy.allow()
                .function(HostSignature.of("f", FunctionResultType.of(XiniType.LONG), XiniType.LONG),
                        _ -> HostResult.of(XiniValue.of(1L)))
                .build();

        final XiniLoadResult result = Xini.loader().scripts(policy).build().tryLoad(XiniSource.text("app.xini",
                "#xini 1\n#scripts allow\nscript {\n  extern fn f(x: string) -> long;\n}\nv: long = 1\n"));

        assertThat(result.codes()).containsExactly("XINI2612");
    }

    @Test
    @DisplayName("directory and module grants still lower the ceiling of a policy")
    void grantsApplyOnTop() {
        final XiniLoader loader = Xini.loader().scripts(ScriptPolicy.allow().build())
                .scriptsForModule("app.main", ScriptMode.TEXT).build();

        assertThat(loader.load(NAMED).snapshot().files().getFirst().scriptMode()).isEqualTo(ScriptMode.TEXT);
    }

    @Test
    @DisplayName("the loader summary never names a function, a variable, a value or the factory")
    void summaryNamesNoGrant() {
        final ScriptPolicy policy = ScriptPolicy.allow()
                .function(HostSignature.of("launchCountdown", FunctionResultType.of(XiniType.LONG), XiniType.LONG),
                        _ -> HostResult.of(XiniValue.of(1L)))
                .environment(Map.of("DEPLOY_TOKEN_NAME", "hunter2-value"))
                .clock(Clock.fixed(Instant.parse("2026-12-16T10:15:30Z"), ZoneOffset.UTC))
                .build();
        final ScriptExecutorFactory factory = new NamedFactory();

        final String summary = Xini.loader().scripts(policy).executor(factory).build().toString();

        assertThat(summary).contains("scripts=ScriptPolicy[ALLOW, 1 functions, clock, 1 variables], executor=custom")
                .doesNotContain("launchCountdown").doesNotContain("DEPLOY_TOKEN_NAME")
                .doesNotContain("hunter2").doesNotContain("factory-name-leak");
    }

    @Test
    @DisplayName("a missing policy or factory is refused")
    void refusesNull() {
        final XiniLoader.Builder builder = Xini.loader();

        assertThatNullPointerException().isThrownBy(() -> builder.scripts((ScriptPolicy) null))
                .withMessage("policy");
        assertThatNullPointerException().isThrownBy(() -> builder.executor(null)).withMessage("factory");
    }

    /**
     * Factory with a name that must never reach a summary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NamedFactory implements ScriptExecutorFactory {

        /**
         * Makes the default executor.
         *
         * @param setup program and policy of the load
         * @return the executor of the default factory
         */
        @NotNull
        @Override
        public ScriptExecutor create(@NotNull final ExecutorSetup setup) {
            return ScriptExecutorFactory.inProcess().create(setup);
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
}
