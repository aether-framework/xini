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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Objects;

import static de.splatgames.aether.xini.runtime.eval.CellsFixture.read;
import static de.splatgames.aether.xini.runtime.eval.CellsFixture.sum;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.failure;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.path;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.show;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the memo cells keep secret keys away from evaluations that are not secret, and mask what they keep.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CellSecretTest {

    @ParameterizedTest
    @DisplayName("an evaluation that is not secret traps with XINI3020 on a secret key, data or computed")
    @ValueSource(strings = {"pw", "hidden"})
    void refusesSecretReads(@NotNull final String key) {
        try (CellsFixture fixture = fixture(XiniValue.of(1))) {
            final ScriptOutcome outcome = fixture.read(key.equals("pw") ? "plain" : "plainOfHidden");

            assertThat(show(outcome)).isEqualTo("XINI3020");
            assertThat(failure(outcome).message())
                    .isEqualTo("`" + key + "` is secret and cannot be read from a value that is not `secret`");
            assertThat(fixture.evaluations("hidden")).isZero();
            assertThat(fixture.settled(key.equals("pw") ? "plain" : "plainOfHidden"))
                    .as("a value trap is kept").isNotNull();
        }
    }

    @Test
    @DisplayName("a secret evaluation reads the real value, and a check reads freely")
    void readsSecretsWhereAllowed() {
        try (CellsFixture fixture = fixture(XiniValue.of(41))) {
            final ScriptOutcome secret = fixture.read("hidden");
            assertThat(show(secret)).isEqualTo("42");
            assertThat(secret.isSecret()).isTrue();

            final ScriptOutcome check = fixture.run(ExecutionRequest.check(List.of(path("ok"))));
            assertThat(show(check)).isEqualTo("83");
            assertThat(check.isSecret()).as("a check that reads a secret is secret as a whole").isTrue();
        }
    }

    @Test
    @DisplayName("a cell settled by a nested secret read answers the host secret and masked, equal for any secret")
    void masksNestedSettlements() {
        final String[] values = new String[2];
        final String[] failures = new String[2];
        final int[] secrets = {7, 9};
        for (int index = 0; index < 2; index++) {
            try (CellsFixture fixture = fixture(XiniValue.of(secrets[index]))) {
                assertThat(show(fixture.read("outer"))).isEqualTo(String.valueOf(secrets[index] + 1));
                assertThat(show(fixture.read("leaky"))).isEqualTo("XINI3009");

                final ScriptOutcome value = fixture.read("hidden");
                final ScriptOutcome trapped = fixture.read("failing");
                assertThat(fixture.evaluations("hidden")).isEqualTo(1L);
                assertThat(fixture.evaluations("failing")).isEqualTo(1L);
                assertThat(value.isSecret()).isTrue();
                assertThat(trapped.isSecret()).isTrue();
                assertThat(failure(trapped).isRedacted()).isTrue();
                assertThat(failure(trapped).message()).doesNotContain(String.valueOf(secrets[index]));
                values[index] = value.toString();
                failures[index] = trapped.toString() + failure(trapped);
            }
        }
        assertThat(values[0]).isEqualTo(values[1]);
        assertThat(failures[0]).isEqualTo(failures[1]);
    }

    @Test
    @DisplayName("a check that reads a secret and fails is secret as a whole and shows nothing")
    void masksChecksThatReadSecrets() {
        try (CellsFixture fixture = fixture(XiniValue.of("hunter2"))) {
            final ScriptOutcome outcome = fixture.run(ExecutionRequest.check(List.of(path("leak"))));

            assertThat(show(outcome)).isEqualTo("XINI3009");
            assertThat(outcome.isSecret()).isTrue();
            assertThat(failure(outcome).isRedacted()).isTrue();
            assertThat(outcome.toString() + failure(outcome).message()).doesNotContain("hunter2");
        }
    }

    @Test
    @DisplayName("a settled cell of a secret key shows nothing in its description")
    void masksSettledCells() {
        try (CellsFixture fixture = fixture(XiniValue.of(4177))) {
            fixture.read("leaky");
            fixture.read("hidden");

            for (final String key : List.of("leaky", "failing", "hidden")) {
                final ComputedCell cell = Objects.requireNonNull(fixture.settled(key), key);
                assertThat(cell.toString()).as(key).doesNotContain("4177").doesNotContain("4178").contains("secret");
            }
        }
    }

    /**
     * Creates keys around the secret data key {@code pw}: {@code hidden} (secret, {@code pw + 1}), {@code outer}
     * (secret, reads {@code hidden}), {@code failing} (secret, fails with the value of {@code pw} in its message),
     * {@code leaky} (secret, reads {@code failing}), {@code plain} and {@code plainOfHidden} (not secret, read
     * {@code pw} and {@code hidden}), and the check {@code ok} ({@code pw + hidden}).
     *
     * @param secret value of {@code pw}
     * @return the started fixture
     */
    @NotNull
    private static CellsFixture fixture(@NotNull final XiniValue secret) {
        final CellsFixture fixture = new CellsFixture();
        fixture.program
                .key("hidden", new TestProgram.HandWritten((context, environment) -> XiniValue.of(
                        CellsFixture.number(read(context, environment, "pw")) + 1L), true, false))
                .key("outer", new TestProgram.HandWritten(sum("hidden"), true, false))
                .key("failing", new TestProgram.HandWritten((context, environment) -> {
                    throw XiniTrap.of(context, XiniRuntimeCodes.EXPLICIT_FAILURE,
                            Arg.text("message", "the password is "
                                    + Objects.requireNonNull(read(context, environment, "pw")).text()));
                }, true, false))
                .key("leaky", new TestProgram.HandWritten(sum("failing"), true, false))
                .key("plain", sum("pw"))
                .key("plainOfHidden", sum("hidden"))
                .check("ok", new TestProgram.HandWritten(sum("pw", "hidden"), false, false))
                .check("leak", new TestProgram.HandWritten((context, environment) -> {
                    throw XiniTrap.of(context, XiniRuntimeCodes.EXPLICIT_FAILURE,
                            Arg.text("message", "the password is "
                                    + Objects.requireNonNull(read(context, environment, "pw")).text()));
                }, false, false));
        return fixture.start(new MapView().secretData("pw", secret).secretComputed("hidden").secretComputed("outer")
                .secretComputed("failing").secretComputed("leaky").computed("plain").computed("plainOfHidden"));
    }
}
