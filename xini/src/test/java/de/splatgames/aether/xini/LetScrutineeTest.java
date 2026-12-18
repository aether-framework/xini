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
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests that {@code &&} and {@code ||} directly after a pattern-binding scrutinee are reserved.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LetScrutineeTest {

    /**
     * Creates the test.
     */
    LetScrutineeTest() {
    }

    /**
     * The bare form is reserved, the parenthesised form is valid.
     */
    @Test
    void bareBooleanOperatorAfterTheScrutineeIsReserved() {
        final String head = "#xini 1\n#scripts allow\nscript {\n    fn f(a: bool, b: bool) -> int { ";
        final String tail = " }\n}\nk = ${ f(true, false) }\n";
        final XiniLoadResult and = load(head + "if let true = a && b { 1 } else { 0 }" + tail);
        final XiniLoadResult or = load(head + "if let true = a || b { 1 } else { 0 }" + tail);
        final XiniLoadResult loop = load(head + "while let true = a && b { 1 } 0" + tail);
        final XiniLoadResult grouped = load(head + "if let true = (a && b) { 1 } else { 0 }" + tail);
        assertAll(
                () -> assertThat(and.codes()).contains("XINI2105"),
                () -> assertThat(or.codes()).contains("XINI2105"),
                () -> assertThat(loop.codes()).contains("XINI2105"),
                () -> assertThat(grouped.codes()).doesNotContain("XINI2105"),
                () -> assertThat(grouped.hasErrors()).isFalse());
    }

    /**
     * Pins the message and help text of the reserved operator report.
     */
    @Test
    @DisplayName("the message names the operator once in code quotes and the help shows it unquoted in the example")
    void messageAndHelpAreExact() {
        final String head = "#xini 1\n#scripts allow\nscript {\n    fn f(a: bool, b: bool) -> int { ";
        final String tail = " }\n}\nk = ${ f(true, false) }\n";
        final XiniDiagnostic and = load(head + "if let true = a && b { 1 } else { 0 }" + tail).diagnostics().stream()
                .filter(d -> d.code().equals("XINI2105")).findFirst().orElseThrow();
        final XiniDiagnostic or = load(head + "if let true = a || b { 1 } else { 0 }" + tail).diagnostics().stream()
                .filter(d -> d.code().equals("XINI2105")).findFirst().orElseThrow();
        assertAll(
                () -> assertThat(and.message()).isEqualTo("`&&` is reserved for a later version of XINI"),
                () -> assertThat(and.help()).isEqualTo("put the value in parentheses: `if let P = (a && b)`"),
                () -> assertThat(or.message()).isEqualTo("`||` is reserved for a later version of XINI"),
                () -> assertThat(or.help()).isEqualTo("put the value in parentheses: `if let P = (a || b)`"));
    }

    /**
     * Checks that parenthesised or unrelated uses of the operators stay valid.
     */
    @Test
    @DisplayName("operators in other positions load without error")
    void validPositionsStayValid() {
        final String head = "#xini 1\n#scripts allow\nscript {\n    fn g(x: bool) -> bool { x }\n"
                + "    fn f(a: bool, b: bool) -> bool { ";
        final String tail = " }\n}\nk = ${ f(true, false) }\n";
        final String[] bodies = {
                "if let true = (a && b) { true } else { false }",
                "while let true = (a || b) { return true; } false",
                "match a && b { true => true, _ => false }",
                "g(a && b)",
                "{ a && b }"};
        for (final String body : bodies) {
            final XiniLoadResult result = load(head + body + tail);
            assertThat(result.codes()).as(body).doesNotContain("XINI2105");
            assertThat(result.hasErrors()).as(body + result.render()).isFalse();
        }
    }

    /**
     * Loads one text with scripts granted.
     *
     * @param text file text
     * @return load result
     */
    @org.jetbrains.annotations.NotNull
    private static XiniLoadResult load(@org.jetbrains.annotations.NotNull final String text) {
        return Xini.loader().scripts(ScriptMode.ALLOW).tryLoad(XiniSource.text("l.xini", text));
    }
}
