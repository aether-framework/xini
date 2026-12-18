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
package de.splatgames.aether.xini.runtime.load;

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

/**
 * Tests the functions that keys define, as the program of a load compiles and runs them for calls of the host.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class KeyFunctionTest {

    /**
     * A section with a plain key, a computed key, two functions and a function that reads a secret.
     */
    private static final String FUNCTIONS = LoadFixture.ALLOW + "\n[s]\nbase: long = 10\n"
            + "computed: long = ${ self.base + 1 }\nsecret password: string = \"hunter2\"\n"
            + "fn twice(x: long) -> long = x * 2\nfn plus(x: long, y: long) -> long = x + y + self.base\n"
            + "secret fn hint() -> string = self.password\n";

    @Test
    @DisplayName("a function key compiles with its signature and answers a call of the host")
    void callsAFunctionKey() {
        try (LoadFixture load = LoadFixture.of("app.xini", FUNCTIONS)) {
            assertThat(load.errors()).isEmpty();
            final CompiledFunction twice = load.program.function(XiniPath.parse("s.twice"));

            assertThat(twice).isNotNull();
            assertThat(twice.signature().parameterTypes()).hasSize(1);
            assertThat(show(load.run(ExecutionRequest.call(XiniPath.parse("s.twice"),
                    List.of(XiniValue.of(21L)))))).isEqualTo("42");
        }
    }

    @Test
    @DisplayName("a function reads keys of its section and records the reads")
    void readsKeys() {
        try (LoadFixture load = LoadFixture.of("app.xini", FUNCTIONS)) {
            final ScriptOutcome outcome = load.run(ExecutionRequest.call(XiniPath.parse("s.plus"),
                    List.of(XiniValue.of(1L), XiniValue.of(2L))));

            assertThat(show(outcome)).isEqualTo("13");
            assertThat(outcome.reads()).contains(XiniPath.parse("s.base"));
        }
    }

    @Test
    @DisplayName("only function keys are functions; a function that reads a secret is secret, the others are not")
    void tellsFunctionsApart() {
        try (LoadFixture load = LoadFixture.of("app.xini", FUNCTIONS)) {
            assertThat(load.program.function(XiniPath.parse("s.base"))).isNull();
            assertThat(load.program.function(XiniPath.parse("s.computed"))).isNull();
            assertThat(load.program.function(XiniPath.parse("s.missing"))).isNull();
            assertThat(load.program.isSecretFunction(XiniPath.parse("s.hint"))).isTrue();
            assertThat(load.program.isSecretFunction(XiniPath.parse("s.twice"))).isFalse();
            assertThat(load.program.isVolatileFunction(XiniPath.parse("s.twice"))).isFalse();
            assertThat(load.program.function(XiniPath.parse("s.hint")).signature().result().toKeyType())
                    .isEqualTo(XiniType.STRING);
        }
    }

    @Test
    @DisplayName("the function of a file that runs no scripts is not compiled")
    void deniedFileHasNoFunction() {
        try (LoadFixture load = LoadFixture.of("app.xini", "#xini 1\n#scripts text\n[s]\n"
                + "fn twice(x: long) -> long = x * 2\n")) {
            assertThat(load.program.function(XiniPath.parse("s.twice"))).isNull();
        }
    }

    /**
     * Shows an outcome as text.
     *
     * @param outcome the outcome
     * @return the value, or a description of what else came back
     */
    @NotNull
    private static String show(@NotNull final ScriptOutcome outcome) {
        return switch (outcome) {
            case ScriptOutcome.Value value -> value.value().text();
            case ScriptOutcome.Nothing _ -> "nothing";
            case ScriptOutcome.ReturnedError error -> "error " + error.error().text();
            case ScriptOutcome.Trapped trapped -> trapped.failure().code().id() + " " + trapped.failure().message();
        };
    }
}
