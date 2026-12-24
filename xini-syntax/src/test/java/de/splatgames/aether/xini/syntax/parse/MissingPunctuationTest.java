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

import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that forgotten punctuation is reported behind the last token before it, not at the next line.
 *
 * <p>In each source {@code ^} stands behind the token that must be marked, and {@code |} separates lines.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class MissingPunctuationTest {

    /**
     * Checks the place and the wording of each expectation, with both line terminators.
     *
     * @param source source with the marked places
     * @param message message of every diagnostic
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '~', textBlock = """
            script {|const S: int = 1^|type Z = string;|}                       ~ expected `;`
            script {|const S: int = 1^ // one|// two||type Z = string;|}        ~ expected `;`
            script {|const S: int = 1^|const T: int = 2^|type Z = string^|}     ~ expected `;`
            script {|use a.b::C^|const T: int = 2;|}                            ~ expected `;`
            script {|fn f() -> int = 5^|fn g() -> int = 6;|}                    ~ expected `;`
            script {|fn f() -> int {|let a = 1^|let b = 2^|a + b|}|}            ~ expected `;`
            script {|fn f() -> int {|  let mut a = 1;|  a = 2^|  a += 3^|  a|}|}     ~ expected `;`
            script {|fn f(test: int)^||fn g() -> int = 6;|}                     ~ expected a block or `=`
            script {|fn f(test: int) -> int^|fn g() -> int = 6;|}               ~ expected a block or `=`
            script {|enum E^|fn g() -> int = 6;|}                               ~ expected `{`
            script {|struct P^|fn g() -> int = 6;|}                             ~ expected `{`
            script {|impl E^|fn g() -> int = 6;|}                               ~ expected `{`
            script {|fn f(x: int) -> int {|match x^|}|}                         ~ expected `{`
            script {|fn f(x: int) -> int {|if x > 1^|x|}|}                      ~ expected a block
            script {|fn f(x: int) -> int {|for i in 1..3^|x|}|}                 ~ expected a block
            script {|fn f(x: int) -> int {|while x > 3^|x|}|}                   ~ expected a block
            """)
    @DisplayName("the mark stands on the last character before the missing token")
    void marksTheEndOfTheUnfinishedLine(@NotNull final String source, @NotNull final String message) {
        for (final String terminator : List.of("\n", "\r\n")) {
            final String marked = source.replace("|", terminator);
            final List<String> places = new ArrayList<>();
            int removed = 0;
            for (int index = marked.indexOf('^'); index >= 0; index = marked.indexOf('^', index + 1)) {
                final int behind = index - removed;
                places.add("XINI2100@" + (behind - 1) + ".." + behind);
                removed++;
            }
            final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(marked.replace("^", ""));

            assertThat(parsed.diagnostics()).containsExactlyElementsOf(places);
            assertThat(parsed.reported()).extracting(found -> found.message().toPlainString())
                    .allSatisfy(text -> assertThat(text).isEqualTo(message + ", found the end of the line"));
        }
    }

    /**
     * Checks that a token on the same line is marked itself.
     */
    @Test
    @DisplayName("an unexpected token on the same line keeps the mark")
    void marksTheFoundTokenOnTheSameLine() {
        final ScriptParseSupport.Parsed parsed =
                ScriptParseSupport.parse("script { const S: int = 1 const T: int = 2; }\n");

        assertThat(parsed.diagnostics()).containsExactly("XINI2100@26..31");
        assertThat(parsed.reported().getFirst().message().toPlainString()).isEqualTo("expected `;`, found `const`");
    }

    /**
     * Checks that a missing semicolon is only suggested where something else can be missing instead.
     *
     * @param source source in which the first semicolon is missing
     * @param sure whether the change is certain
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            script {|fn f() -> int {|let a = 1|let b = 2;|a + b|}|}             ~ true
            script {|fn f() -> int {|let a = 1|return a;|}|}                    ~ true
            script {|const S: int = 1|type Z = string;|}                        ~ true
            script {|const S: int = 1|}                                         ~ true
            script {|fn f() -> int {|let a = 1|a + 2|}|}                        ~ false
            script {|fn f() -> string {|let s = "abc;|let t = 1;|s|}|}          ~ false
            script {|const S: string = "abc;|const T: int = 2;|}                ~ false
            long = ${ 1|half(6) }                                               ~ false
            raw = ${ ''|half(6)|''' }                                           ~ false
            """)
    @DisplayName("the change is certain only before a keyword and behind a finished text")
    void suggestsTheSemicolon(@NotNull final String source, final boolean sure) {
        final List<Applicability> found = ScriptParseSupport.parse(source.replace('|', '\n')).reported().stream()
                .flatMap(diagnostic -> diagnostic.suggestions().stream())
                .filter(change -> change.message().toPlainString().equals("Add the missing `;`"))
                .map(Suggestion::applicability).toList();

        assertThat(found).isNotEmpty();
        assertThat(found.getFirst()).isEqualTo(sure ? Applicability.MACHINE_APPLICABLE
                : Applicability.MAYBE_INCORRECT);
    }

    /**
     * Checks that one open bracket does not start a search over the rest of the file for each bracket before it.
     */
    @Test
    @Timeout(60)
    @DisplayName("many unfinished blocks and lists take linear time")
    void manyUnfinishedBrackets() {
        final String blocks = "script {\n" + "fn f() -> int {\n    if true {\n".repeat(20_000) + "}\nk = 1\n";
        final String lists = "a = [1,\n  2\nb = { x = [\n".repeat(20_000) + "k = 1\n";

        assertThat(ScriptParseSupport.parse(blocks).tree().text()).isEqualTo(blocks);
        assertThat(ScriptParseSupport.parse(lists).tree().text()).isEqualTo(lists);
    }

    /**
     * Checks that a long line before a brace is read once, however many arrows, elements or braces follow.
     */
    @Test
    @Timeout(10)
    @DisplayName("a long line before an unfinished brace takes linear time")
    void longLineBeforeUnfinishedBrace() {
        final String head = "script {\nfn a() {\n;" + "a ".repeat(50_000) + "{\n";
        for (final String rest : List.of("=> ", ",a ", ",a(1) ", "{\n", "  {\n }\n")) {
            final String text = head + rest.repeat(50_000);
            assertThat(ScriptParseSupport.parse(text).tree().text()).as(rest).isEqualTo(text);
        }
    }
}
