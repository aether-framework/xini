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

import de.splatgames.aether.xini.runtime.ScriptExecutor;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.TimeUnit;

import static de.splatgames.aether.xini.runtime.eval.TestProgram.evaluate;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.show;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the seam through which a host supplies the executor of a load: the setup and the default factory.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class ScriptExecutorFactoryTest {

    /**
     * A key that reads the granted clock.
     */
    @NotNull
    private static final String CLOCK = "extern clock; fn t() -> long { clock::unix_millis() }";

    @Test
    @DisplayName("a setup hands out exactly the program and the policy it was made of")
    void setupHoldsProgramAndPolicy() {
        final TestProgram program = new TestProgram();
        final ScriptPolicy policy = ScriptPolicy.allow().random(3L).build();

        final ExecutorSetup setup = ExecutorSetup.of(program, policy);

        assertThat(setup.program()).isSameAs(program);
        assertThat(setup.policy()).isSameAs(policy);
    }

    @Test
    @DisplayName("a setup names the policy summary only, never the program")
    void setupToStringNamesThePolicyOnly() {
        final TestProgram program = new TestProgram();

        final ExecutorSetup setup = ExecutorSetup.of(program, ScriptPolicy.allow().random(3L).build());

        assertThat(setup.toString()).isEqualTo("ExecutorSetup[ScriptPolicy[ALLOW, 0 functions, random, 0 variables]]");
    }

    @Test
    @DisplayName("a setup refuses a missing program or policy")
    void setupRefusesNull() {
        final TestProgram program = new TestProgram();

        assertThatNullPointerException().isThrownBy(() -> ExecutorSetup.of(null, ScriptPolicy.deny()))
                .withMessage("program");
        assertThatNullPointerException().isThrownBy(() -> ExecutorSetup.of(program, null))
                .withMessage("policy");
    }

    @Test
    @DisplayName("the default factory is one shared instance")
    void defaultFactoryIsShared() {
        assertThat(ScriptExecutorFactory.inProcess()).isSameAs(ScriptExecutorFactory.inProcess());
    }

    @Test
    @DisplayName("the default factory makes an in-process executor that holds what the policy grants")
    void defaultFactoryGrantsThePolicy() {
        final TestProgram program = new TestProgram().key("clock", TestProgram.hosted(CLOCK, false));
        final ScriptPolicy granted = ScriptPolicy.allow()
                .clock(Clock.fixed(Instant.parse("2026-12-16T10:15:30Z"), ZoneOffset.UTC)).build();

        try (ScriptExecutor executor = ScriptExecutorFactory.inProcess().create(ExecutorSetup.of(program, granted));
             ScriptExecutor bare = ScriptExecutorFactory.inProcess()
                     .create(ExecutorSetup.of(program, ScriptPolicy.allow().build()))) {
            assertThat(executor).isInstanceOf(InProcessExecutor.class);
            assertThat(show(executor.execute(evaluate("clock")).single())).isEqualTo("1797416130000");
            assertThat(show(bare.execute(evaluate("clock")).single())).isEqualTo("XINI3026");
        }
    }

    @Test
    @DisplayName("the default factory refuses a load with errors and a missing setup")
    void defaultFactoryRefusesInvalidInput() {
        final TestProgram program = new TestProgram().withErrors();

        assertThatIllegalArgumentException().isThrownBy(() -> ScriptExecutorFactory.inProcess()
                .create(ExecutorSetup.of(program, ScriptPolicy.allow().build())));
        assertThatNullPointerException().isThrownBy(() -> ScriptExecutorFactory.inProcess().create(null))
                .withMessage("setup");
    }
}
