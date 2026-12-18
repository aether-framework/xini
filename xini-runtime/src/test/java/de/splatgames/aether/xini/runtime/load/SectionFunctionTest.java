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

import de.splatgames.aether.xini.runtime.ScriptOutcome;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests calls of a function defined as a key of a section, over the production queries: the call runs like the call
 * of an item function, recursion and overrides reach the right definition, what the function reads is recorded for the
 * caller, and a secret the function reads stays as guarded as a secret the caller reads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class SectionFunctionTest {

    @Test
    @DisplayName("self.helper(2) runs and counts a level and a step like the call of an item function")
    void countsLikeAnItemFunction() {
        try (LoadFixture section = LoadFixture.of("app.xini", LoadFixture.ALLOW + """

                [s]
                fn helper(x: int) -> int = x * 2
                v: int = ${ self.helper(2) }
                w: int = ${ 2 * 2 }
                """);
             LoadFixture item = LoadFixture.of("app.xini", LoadFixture.ALLOW + """
                script {
                    fn helper(x: int) -> int = x * 2;
                }
                [s]
                v: int = ${ helper(2) }
                """)) {
            assertThat(section.errors()).isEmpty();
            assertThat(item.errors()).isEmpty();
            final ScriptOutcome called = section.read("s.v");
            final ScriptOutcome reference = item.read("s.v");
            final ScriptOutcome plain = section.read("s.w");

            assertAll(
                    () -> assertThat(show(called)).isEqualTo("4"),
                    () -> assertThat(called.stats().steps()).isEqualTo(1L),
                    () -> assertThat(called.stats().maxCallDepth()).isEqualTo(1),
                    () -> assertThat(reference.stats().steps()).as("the item function").isEqualTo(1L),
                    () -> assertThat(reference.stats().maxCallDepth()).as("the item function").isEqualTo(1),
                    () -> assertThat(plain.stats().steps()).as("no call").isEqualTo(0L),
                    () -> assertThat(plain.stats().maxCallDepth()).as("no call").isEqualTo(0));
        }
    }

    @Test
    @DisplayName("a section function calls itself and other functions of its section")
    void recurses() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW + """

                [m]
                fn fact(n: long) -> long = if n <= 1 { 1 } else { n * self.fact(n - 1) }
                fn twice(n: long) -> long = self.fact(n) * 2
                v: long = ${ self.twice(5) }
                """)) {
            assertThat(load.errors()).isEmpty();

            assertThat(show(load.read("m.v"))).isEqualTo("240");
        }
    }

    @Test
    @DisplayName("what a section function reads is read by its caller: a change of it evaluates the caller again")
    void recordsReadsForTheCaller() {
        final String before = LoadFixture.ALLOW + "\n[s]\nn: int = 3\nfn plus(x: int) -> int = x + self.n\n"
                + "v: int = ${ self.plus(1) }\n";
        final String after = before.replace("n: int = 3", "n: int = 10");
        try (LoadFixture first = LoadFixture.of("app.xini", before)) {
            final ScriptOutcome read = first.read("s.v");

            assertThat(show(read)).isEqualTo("4");
            assertThat(read.reads()).extracting(Object::toString).contains("s.n");
            try (LoadFixture second = first.next(List.of("s.n"), "app.xini", after)) {
                assertThat(show(second.read("s.v"))).isEqualTo("11");
            }
        }
    }

    @Test
    @DisplayName("the winning definition of an overridden section function is called")
    void callsTheWinner() {
        try (LoadFixture load = LoadFixture.of(
                "root.xini", "#xini 1\n#include 'base.xini'\n#scripts allow\n"
                        + "override fn helper(x: int) -> int = x * 10\n",
                "base.xini", "#xini 1\n#module base\n#scripts allow\nopen fn helper(x: int) -> int = x + 1\n"
                        + "v: int = ${ self.helper(2) }\n")) {
            assertThat(load.errors()).isEmpty();

            assertThat(show(load.read("v"))).isEqualTo("20");
        }
    }

    @Test
    @DisplayName("a section function read as a value is called through that value")
    void callsAsValue() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW
                + "u: int = ${ let g = self.h; g(4) }\nfn h(x: int) -> int = x + 1\n")) {
            assertThat(load.errors()).isEmpty();

            assertThat(show(load.read("u"))).isEqualTo("5");
        }
    }

    @Test
    @DisplayName("the call of a function of a file whose scripts do not run is an error of the load, no run")
    void refusesDeniedFunctions() {
        try (LoadFixture load = LoadFixture.of(
                "root.xini", LoadFixture.ALLOW + "#include 'base.xini'\nv: int = ${ self.f() }\n",
                "base.xini", "#xini 1\nfn f() -> int = 1\n")) {
            assertThat(load.errors()).singleElement().asString().startsWith("XINI2504 ");
            assertThat(load.program.hasErrors()).isTrue();
        }
    }

    @Test
    @DisplayName("a function that looks a secret up traps with XINI3020 in a caller that is not secret, masked")
    void guardsSecrets() {
        final ScriptOutcome first = secretLookup("hunter2");
        final ScriptOutcome second = secretLookup("swordfish");

        assertAll(
                () -> assertThat(show(first))
                        .isEqualTo("XINI3020 `db.pw` is secret and cannot be read from a value that is not `secret`"),
                () -> assertThat(first.toString()).doesNotContain("hunter2"),
                () -> assertThat(second.toString()).doesNotContain("swordfish"),
                () -> assertThat(first.toString()).isEqualTo(second.toString()));
    }

    @Test
    @DisplayName("a secret caller reads the secret through the function and its result is secret and redacted")
    void secretCallerReads() {
        final ScriptOutcome first = secretRead("hunter2");
        final ScriptOutcome second = secretRead("swordfish");

        assertAll(
                () -> assertThat(show(first)).isEqualTo("7"),
                () -> assertThat(first.isSecret()).isTrue(),
                () -> assertThat(first.toString()).doesNotContain("hunter2"),
                () -> assertThat(show(second)).isEqualTo("9"),
                () -> assertThat(second.isSecret()).isTrue(),
                () -> assertThat(second.toString()).doesNotContain("swordfish"));
    }

    /**
     * Reads a key that is not secret and calls a section function that looks a secret up by its path.
     *
     * @param secret the value of the secret
     * @return the outcome
     */
    @NotNull
    private static ScriptOutcome secretLookup(@NotNull final String secret) {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW + "\n[db]\nsecret pw = \"" + secret
                + "\"\nfn size() -> int = match root.get(\"db.pw\") { Some(Value::Text(t)) => t.len(), _ => 0 }\n"
                + "[probe]\nv: int = ${ root.db.size() }\n")) {
            assertThat(load.errors()).isEmpty();
            return load.read("probe.v");
        }
    }

    /**
     * Reads a secret key that calls a secret section function that reads a secret.
     *
     * @param secret the value of the secret
     * @return the outcome
     */
    @NotNull
    private static ScriptOutcome secretRead(@NotNull final String secret) {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW + "\n[db]\nsecret pw = \"" + secret
                + "\"\nsecret fn size() -> int = root.db.pw.len()\n"
                + "[probe]\nsecret real: int = ${ root.db.size() }\n")) {
            assertThat(load.errors()).isEmpty();
            return load.read("probe.real");
        }
    }

    /**
     * Describes an outcome by its value or the id of its code.
     *
     * @param outcome outcome
     * @return the canonical text of the value, {@code nothing} or the code and message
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
