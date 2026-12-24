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

package de.splatgames.aether.xini.syntax.parse;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a function keeps its parameters when a bracket of their list is missing, and what the fixes for
 * closing brackets write.
 *
 * <p>In each source {@code |} separates lines, and {@code ^} stands before the token that must be marked.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ParameterListRecoveryTest {

    /**
     * Checks that a missing bracket is one error with one fix, and that the parameters are read.
     *
     * @param source source with a mark
     * @param bracket missing bracket
     * @param fixed line after the fix
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '~', textBlock = """
            script {|fn f(a: int, b: int ^-> int { a }|fn g() -> int = 1;|}     ~ ) ~ fn f(a: int, b: int) -> int { a }
            script {|fn f(a: int, b: int ^-> int {|  a|}|fn g() -> int = 1;|}   ~ ) ~ fn f(a: int, b: int) -> int {
            script {|fn f(|  a: int,|  b: int|^-> int {|  a|}|fn g() -> int = 1;|} ~ ) ~ ) -> int {
            script {|fn f(a: int, b: int ^{|  a|}|fn g() -> int = 1;|}          ~ ) ~ fn f(a: int, b: int) {
            script {|fn f(a: int, b: int ^= (a) + b;|fn g() -> int = 1;|}       ~ ) ~ fn f(a: int, b: int) = (a) + b;
            script {|fn f(a: int, b: fn(int) -> int ^-> int { a }|}   ~ ) ~ fn f(a: int, b: fn(int) -> int) -> int { a }
            script {|impl E {|fn f(self, b: int ^-> int = b;|}|}                ~ ) ~ fn f(self, b: int) -> int = b;
            script {|fn f ^a: int, b: int) -> int { a }|fn g() -> int = 1;|}    ~ ( ~ fn f(a: int, b: int) -> int { a }
            script {|fn f ^a: int, b: fn(int) -> int) { a }|}         ~ ( ~ fn f(a: int, b: fn(int) -> int) { a }
            script {|impl E {|fn f ^self, b: int) -> int = b;|}|}               ~ ( ~ fn f(self, b: int) -> int = b;
            """)
    @DisplayName("a missing bracket of a parameter list is one error and loses no parameter")
    void keepsTheParameters(@NotNull final String source, @NotNull final String bracket,
                            @NotNull final String fixed) {
        final String text = source.replace("^", "").replace('|', '\n');
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.reported()).extracting(found -> found.message().toPlainString())
                .containsExactly("missing `" + bracket + "` before this");
        final Diagnostic report = parsed.reported().getFirst();
        assertThat(report.labels().getFirst().span().start()).isEqualTo(source.indexOf('^'));
        assertThat(parsed.dump().split("PARAM@", -1).length - 1).isEqualTo(source.contains("self") ? 1 : 2);
        assertThat(applied(text, report)).contains(fixed);
        assertThat(ScriptParseSupport.parse(String.join("\n", applied(text, report))).reported()).isEmpty();
    }

    /**
     * Checks a function that stands in the file itself, where its header must end on one line.
     *
     * @param source source with a mark
     * @param fixed source after the fix
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '~', textBlock = """
            fn f(a: int ^-> int {|  a|}|              ~ fn f(a: int) -> int {|  a|}|
            [s]|fn f(a: int ^-> int {|  a|}|b = 5|    ~ [s]|fn f(a: int) -> int {|  a|}|b = 5|
            [s]|fn f(a: int ^{ }|b = 5|               ~ [s]|fn f(a: int) { }|b = 5|
            [s]|fn f(a: int ^= 1|b = 5|               ~ [s]|fn f(a: int) = 1|b = 5|
            fn f(a: int ^-> int {|  a|}|fn g() = 1|   ~ fn f(a: int) -> int {|  a|}|fn g() = 1|
            fn f(|  a: int|^-> int {|  a|}|           ~ fn f(|  a: int|) -> int {|  a|}|
            fn f(|  a: int,|^{|}|                     ~ fn f(|  a: int,|) {|}|
            [s]|fn f(|  a: int|^= 1|b = 5|            ~ [s]|fn f(|  a: int|) = 1|b = 5|
            fn f(a: int // first|^-> int {|  a|}|     ~ fn f(a: int // first|) -> int {|  a|}|
            """)
    @DisplayName("a function of the file without the bracket behind its parameters has one error with one fix")
    void namesOnlyTheBracket(@NotNull final String source, @NotNull final String fixed) {
        for (final ScriptStructure structure : ScriptStructure.values()) {
            for (final String terminator : List.of("\n", "\r\n")) {
                final String marked = "#xini 1|#scripts allow|".concat(source).replace("|", terminator);
                final String text = marked.replace("^", "");
                final List<Diagnostic> found = ScriptParseSupport.parse(text, structure).reported();

                assertThat(found).as("%s", structure).extracting(report -> report.message().toPlainString())
                        .containsExactly("missing `)` before this");
                assertThat(found.getFirst().labels().getFirst().span().start()).isEqualTo(marked.indexOf('^'));
                final String repaired = apply(text, found.getFirst());
                assertThat(repaired)
                        .isEqualTo("#xini 1|#scripts allow|".concat(fixed).replace("|", terminator));
                assertThat(ScriptParseSupport.parse(repaired, structure).reported()).isEmpty();
            }
        }
    }

    /**
     * Checks that the missing end of a body stays an error of its own when the parameter list lacks its end too.
     */
    @Test
    @DisplayName("a body without its end is still named behind parameters without theirs")
    void keepsTheErrorOfTheBody() {
        assertThat(ScriptParseSupport.parse("#xini 1\n#scripts allow\nfn f(a: int -> int {\n  a\n").reported())
                .extracting(report -> report.code().id()).contains("XINI2001");
    }

    /**
     * Checks that a wrong token inside a closed list does not end the list.
     *
     * @param source source without a missing bracket
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "script {|fn f(a: int = 5) -> int { a }|}",
            "script {|fn f(a: int -> int) -> int { a }|}",
            "script {|fn f(a: int { }) -> int { a }|}",
            "script {|fn f(|  a: int = 5,|  b: int|) -> int { a }|}"
    })
    @DisplayName("a list that has its closing bracket is not said to lack it")
    void leavesClosedListsAlone(@NotNull final String source) {
        assertThat(ScriptParseSupport.parse(source.replace('|', '\n')).reported())
                .extracting(found -> found.message().toPlainString())
                .isNotEmpty().noneMatch(text -> text.contains("missing"));
    }

    /**
     * Checks what the fix for a closing bracket at the end of a line writes.
     *
     * @param source source without one closing bracket
     * @param bracket missing bracket
     * @param fixed source after the fix
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '~', textBlock = """
            script {|  fn f() {|    1|  fn g() { }|}  ~ } ~ script {|  fn f() {|    1|  }|  fn g() { }|}
            script {|  enum E { A, B|  fn g() { }|}   ~ } ~ script {|  enum E { A, B }|  fn g() { }|}
            script {|  fn f() {|    let a = [1|;|    a|  }|} ~ ] ~ script {|  fn f() {|    let a = [1]|;|    a|  }|}
            """)
    @DisplayName("the fix writes the closing bracket where its group ends")
    void addsTheClosingBracket(@NotNull final String source, @NotNull final String bracket,
                               @NotNull final String fixed) {
        for (final String terminator : List.of("\n", "\r\n")) {
            final String text = source.replace("|", terminator);
            final List<Diagnostic> found = ScriptParseSupport.parse(text).reported();

            assertThat(found).hasSize(1);
            assertThat(found.getFirst().suggestions()).extracting(change -> change.message().toPlainString())
                    .containsExactly("Add the missing `" + bracket + "`");
            assertThat(apply(text, found.getFirst())).isEqualTo(fixed.replace("|", terminator));
        }
    }

    /**
     * Checks that long and many headers without a bracket are read once.
     */
    @Test
    @Timeout(20)
    @DisplayName("many unfinished parameter lists take linear time")
    void manyLists() {
        for (final String text : List.of("script {\n" + "fn f(a: int -> int { 1 }\n".repeat(30_000) + "}\n",
                "script {\n" + "fn f a: int) -> int { 1 }\n".repeat(30_000) + "}\n",
                "script {\n" + "fn f a ".repeat(30_000) + "\n}\n",
                "script {\n" + "fn f(a { ".repeat(30_000) + "\n}\n",
                "script {\nfn f(" + "a: int = 1, ".repeat(30_000) + "\n}\n")) {
            assertThat(ScriptParseSupport.parse(text).tree().text()).isEqualTo(text);
        }
    }

    /**
     * Applies the only fix of a report.
     *
     * @param text source
     * @param report report with one fix
     * @return lines of the changed source
     */
    @NotNull
    private static List<String> applied(@NotNull final String text, @NotNull final Diagnostic report) {
        return apply(text, report).lines().toList();
    }

    /**
     * Applies the only fix of a report, which nobody applies unasked.
     *
     * @param text source
     * @param report report with one fix
     * @return changed source
     */
    @NotNull
    private static String apply(@NotNull final String text, @NotNull final Diagnostic report) {
        final List<Suggestion> changes = report.suggestions();
        assertThat(changes).extracting(Suggestion::applicability).containsExactly(Applicability.MAYBE_INCORRECT);
        final TextEdit edit = changes.getFirst().edits().getFirst();
        return text.substring(0, edit.span().start()) + edit.replacement() + text.substring(edit.span().end());
    }
}
