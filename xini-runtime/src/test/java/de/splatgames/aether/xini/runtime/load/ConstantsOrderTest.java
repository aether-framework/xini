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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that the constants of a load are evaluated in the order of their dependencies before any key compiles, and
 * that a constant that cannot be evaluated is reported with {@code XINI3024}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConstantsOrderTest {

    @Test
    @DisplayName("a constant that names a later one is evaluated after it")
    void evaluatesInDependencyOrder() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW
                + "\nscript {\n const PAIR: (int, int) = (BASE, 3);\n const BASE: int = TWO * 10;\n"
                + " const TWO: int = 2;\n}\n[s]\nx: int = ${ PAIR.0 + PAIR.1 }\n")) {
            assertThat(load.errors()).isEmpty();
            assertThat(load.scripts.constantFailures()).isEmpty();
            assertThat(load.program.hasErrors()).isFalse();
            assertThat(value(load.read("s.x"))).isEqualTo("23");
        }
    }

    @Test
    @DisplayName("a constant that names an earlier one is evaluated as well")
    void evaluatesInTextOrder() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW
                + "\nscript {\n const TWO: int = 2;\n const BASE: int = TWO * 10;\n}\n[s]\nx: int = ${ BASE + 1 }\n")) {
            assertThat(load.errors()).isEmpty();
            assertThat(value(load.read("s.x"))).isEqualTo("21");
        }
    }

    @Test
    @DisplayName("a function that a key calls reads the value of a constant")
    void servesFunctions() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW
                + "\nscript {\n fn twice() -> int { B * 2 }\n const B: int = 4;\n}\n"
                + "[s]\nx: int = ${ twice() }\n")) {
            assertThat(load.errors()).isEmpty();
            assertThat(value(load.read("s.x"))).isEqualTo("8");
        }
    }

    @Test
    @DisplayName("a trapping constant gives XINI3024 with the trap and makes the load fail")
    void reportsTrappingConstants() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW
                + "\nscript {\n const D: int = 0;\n const Z: int = 10 / D;\n"
                + " const W: int = Z + 1;\n}\n[s]\nx: int = ${ 1 }\n")) {
            assertThat(load.errors()).isEmpty();

            assertThat(load.scripts.constantFailures()).hasSize(2).first()
                    .satisfies(failure -> assertThat(failure.code().id()).isEqualTo("XINI3024"))
                    .satisfies(failure -> assertThat(failure.message().toPlainString())
                            .isEqualTo("constant `Z` could not be evaluated: XINI3002 division by zero"))
                    .satisfies(failure -> assertThat(failure.anchorSpan()).isNotNull())
                    .satisfies(failure -> assertThat(failure.trace()).isNotEmpty());
            assertThat(load.scripts.constantFailures().get(1).message().toPlainString())
                    .isEqualTo("constant `W` could not be evaluated: it needs the constant `Z`, which failed");
            assertThat(load.program.hasErrors()).isTrue();
        }
    }

    @Test
    @DisplayName("a constant that exceeds the limits of the load gives XINI3024")
    void reportsLimits() {
        try (LoadFixture load = LoadFixture.withLimits(ScriptLimits.defaults().withMaxLength(4), "app.xini",
                LoadFixture.ALLOW + "\nscript {\n const S: string = \"abcd\" + \"efgh\";\n}\n")) {
            assertThat(load.errors()).isEmpty();

            assertThat(load.scripts.constantFailures()).singleElement()
                    .satisfies(failure -> assertThat(failure.code().id()).isEqualTo("XINI3024"))
                    .satisfies(failure -> assertThat(failure.message().toPlainString())
                            .startsWith("constant `S` could not be evaluated: XINI3013"));
            assertThat(load.program.hasErrors()).isTrue();
        }
    }

    @Test
    @DisplayName("a load with check errors evaluates no constant")
    void skipsLoadsWithErrors() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW
                + "\nscript {\n const D: int = 0;\n const Z: int = 10 / D;\n}\n"
                + "[s]\nx: int = ${ \"text\" + 1 }\n")) {
            assertThat(load.errors()).isNotEmpty();
            assertThat(load.scripts.constantFailures()).isEmpty();
            assertThat(load.program.hasErrors()).isTrue();
            assertThat(load.program.computed(XiniPath.parse("s.x"))).isNull();
        }
    }

    @Test
    @DisplayName("a host that lowers the errors of the check names what still blocks: the constants run")
    void runsConstantsUnlessBlocked() {
        try (LoadFixture load = LoadFixture.blockedBy(_ -> false, "app.xini", LoadFixture.ALLOW
                + "\nscript {\n const D: int = 0;\n const Z: int = 10 / D;\n}\n"
                + "[s]\nx: int = ${ \"text\" + 1 }\n")) {
            assertThat(load.errors()).isNotEmpty();

            assertThat(load.scripts.constantFailures()).singleElement()
                    .satisfies(failure -> assertThat(failure.message().toPlainString())
                            .isEqualTo("constant `Z` could not be evaluated: XINI3002 division by zero"));
        }
    }

    /**
     * Returns the text of a value outcome, or the code and message of a failure.
     *
     * @param outcome outcome
     * @return the text
     */
    @NotNull
    private static String value(@NotNull final ScriptOutcome outcome) {
        if (outcome instanceof final ScriptOutcome.Trapped trapped) {
            final Diagnostic diagnostic = trapped.failure().diagnostic();
            return LoadFixture.describe(diagnostic);
        }
        return outcome instanceof final ScriptOutcome.Value value ? value.value().text() : outcome.toString();
    }
}
