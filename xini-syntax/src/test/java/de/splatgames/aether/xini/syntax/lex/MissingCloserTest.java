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

package de.splatgames.aether.xini.syntax.lex;

import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenStream;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a form ends early only when its closing bracket is missing up to the end of the file.
 *
 * <p>In each source {@code |} separates lines.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class MissingCloserTest {

    /**
     * Checks forms that close and hold lines that look like keys, sections and functions of the file.
     *
     * @param source source whose last bracket closes its first one
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "script {|fn f() -> int {|let mut m = 9;|m -= 3;|m = 2|m|}|}",
            "script {|fn f() -> int {|key = 1|other = 2|[a]|b = 3|}|}",
            "a = [1|b = 2|c = 3|]",
            "a = {|x = 1|[section]|pub fn f(x: int) = x|}",
            "a = ${ 1 +|fn f(x: int) = x|check c = true|}",
            "fn f(x: int) -> int {|key = 1|other = 2|}",
            "unit u: int {|a = 1|[section]|b = 2|}"
    })
    @DisplayName("a form that closes is never cut, whatever its lines look like")
    void leavesClosedFormsAlone(@NotNull final String source) {
        assertThat(cuts(source)).isEmpty();
        assertThat(cuts(source + "|[next]|k = [1, 2]|")).isEmpty();
    }

    /**
     * Checks that the same lines end a form whose bracket is missing, at the terminator before the first of them.
     *
     * @param source source without its last bracket, in which {@code ^} stands before the terminator of the cut
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "a = [1^|b = 2|c = 3|",
            "a = {|  x = 1^|[section]|k = [1, 2]|",
            "a = ${ 1 +^|fn f(x: int) = x|",
            "script {|  fn f() -> int {|    1^|[section]|k = 1|",
            "a = [1^|script {|fn f() -> int { 1 }|}|",
            "a = [1, 2^|name = web|note = all fine :)|[db]|port = 5|",
            "a = {^|name = web|note = b) and c)|[db]|port = 5|"
    })
    @DisplayName("a form that never closes ends before the next line of the file")
    void cutsUnclosedForms(@NotNull final String source) {
        assertThat(cuts(source.replace("^", ""))).containsExactly(source.indexOf('^'));
    }

    /**
     * Checks forms without their closing bracket that stand in a conditional group or hold a conditional directive.
     *
     * @param source source in which the bracket is missing
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "#ifdef Y|script {|fn a() -> int {|#else|k = ${ 41 + 1 }|#endif|",
            "#if 1 == 1|a = [1,|b = 3|c = 4|",
            "a = [1,|#if Y|b = 3|#endif|c = 4|d = 5|",
            "a = [1,|  # note|  #endif|b = 3|c = 4|",
            "script {|fn a() -> int {|#else|[section]|k = 1|",
            "a = ${ [1,|#elifdef Y|fn f(x: int) = x|",
            "a = [1,|2|#ifdef Y|c = 3|[section]|"
    })
    @DisplayName("a form in a conditional group or around a conditional directive is never cut")
    void leavesConditionalGroupsAlone(@NotNull final String source) {
        assertThat(cuts(source)).isEmpty();
    }

    /**
     * Checks that a list or map without its closing bracket does not take the next branch or the end of its group.
     *
     * @param source source in which the bracket is missing and {@code ^} stands before the terminator of the cut
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "#if 1 == 2|a = [1,^|#endif|b = 3|",
            "#ifndef Y|#if Z|k = 1|#endif|a = {|b = 3|c = 4^|#endif|",
            "#ifdef Y|a = [1,^|#else|a = 2|#endif|",
            "#ifdef Y|a = {^|#elif Z|a = 2|#endif|"
    })
    @DisplayName("a list or map in a conditional group that never closes ends before the next branch")
    void cutsBeforeTheNextBranch(@NotNull final String source) {
        assertThat(cuts(source.replace("^", ""))).containsExactly(source.indexOf('^'));
    }

    /**
     * Checks that only the directives that decide which lines are read are reported inside brackets.
     *
     * @param name directive name without its number sign
     * @param reported whether a line with the name is an error
     */
    @ParameterizedTest
    @CsvSource({"if,true", "ifdef,true", "ifndef,true", "elif,true", "elifdef,true", "elifndef,true", "else,true",
            "endif,true", "define,false", "undef,false", "include,false", "warning,false", "error,false",
            "region,false", "xini,false", "scripts,false", "pragma,false"})
    @DisplayName("only conditional directives are reported inside a list, map or unit body")
    void reportsOnlyConditionalDirectives(@NotNull final String name, final boolean reported) {
        for (final String source : List.of("a = [1,\n#" + name + " X\n2]\n", "a = {k = 1,\n#" + name + " X\n}\n",
                "unit Money {\n#" + name + " X\n}\n")) {
            final List<String> codes = XiniLanguage.xini()
                    .parse(SourceUnit.standalone(SourceText.of("test.xini", "#xini 1\n" + source)))
                    .diagnostics().stream().map(diagnostic -> diagnostic.code().id()).toList();

            assertThat(codes.contains("XINI1717")).as(source).isEqualTo(reported);
        }
    }

    /**
     * Checks that a closing bracket further down, although a stray one, keeps a form from ending before a branch.
     */
    @Test
    @DisplayName("a stray closing bracket further down keeps the branch and end lines inside the list")
    void strayCloserKeepsTheBranchInside() {
        assertThat(cuts("#if A|a = [1,|#else|a = 2|#endif|z = x]|")).isEmpty();
    }

    /**
     * Checks that a group that has ended no longer matters.
     */
    @Test
    @DisplayName("a form behind a finished conditional group is cut")
    void cutsBehindGroups() {
        assertThat(cuts("#if Y|a = 1|#endif|b = [1|c = 2|#if Y|d = 3|#endif|")).containsExactly(25);
        assertThat(cuts("#endif|b = [1|c = 2|")).containsExactly(13);
        assertThat(cuts("a = [1|b = 2|#ifdef Y|c = 3|#endif|")).as("a key above the group").containsExactly(6);
    }

    /**
     * Checks that only a bounded number of forms is searched to the end of the file.
     */
    @Test
    @Timeout(60)
    @DisplayName("at most 32 forms of a file end early")
    void boundsTheNumberOfSearches() {
        assertThat(cuts("a = [1|b = 2|".repeat(32))).hasSize(32);
        assertThat(cuts("a = [1|b = 2|".repeat(100_000))).hasSize(32);
    }

    /**
     * Checks that forms with their closing bracket do not count against the bound.
     */
    @Test
    @Timeout(60)
    @DisplayName("forms that close take linear time and leave the bound untouched")
    void closedFormsDoNotCount() {
        assertThat(cuts("a = [1|b = 2|]|".repeat(50_000) + "c = [1|d = 2|")).containsExactly(750_006);
        assertThat(cuts("a = [1|" + "b = 2|".repeat(100_000) + "]|")).isEmpty();
    }

    /**
     * Checks that an editor learns how far the search for the bracket read, so that a bracket typed there counts.
     */
    @Test
    @DisplayName("the terminator of a cut depends on the text up to the end of the file")
    void recordsTheSearch() {
        final String open = "a = [1\nb = 2\nc = 3\n";
        final TokenStream unclosed = stream(open);
        final TokenStream closed = stream(open + "]\nd = 4\n");

        assertThat(unclosed.lookaheadEnd()).as("the end of the file").isEqualTo(20);
        assertThat(closed.lookaheadEnd()).as("the bracket").isBetween(20, 22);
    }

    /**
     * Scans to the first line terminator.
     *
     * @param text whole file
     * @return stream whose current token is that terminator
     */
    @NotNull
    private static TokenStream stream(@NotNull final String text) {
        final TokenStream stream = Tokenizer.stream(LexerSupport.unit(text), XiniKind.VOCABULARY,
                XiniLexer.xini().lexer(), LexerSupport.xiniOptions().withLookahead(true));
        while (stream.advance() && XiniKind.of(stream.kind()) != XiniKind.NEWLINE) {
            assertThat(stream.start()).isLessThan(6);
        }
        return stream;
    }

    /**
     * Lists the line terminators at which a form ends early.
     *
     * @param source source with {@code |} for each line terminator
     * @return offsets in ascending order
     */
    @NotNull
    private static List<Integer> cuts(@NotNull final String source) {
        final TokenBuffer tokens = LexerSupport.xiniTokens(source.replace('|', '\n'));
        final List<Integer> places = new ArrayList<>();
        for (int index = 0; index < tokens.size(); index++) {
            if ((tokens.flags(index) & XiniLexer.REGION_CUT) != 0) {
                places.add(tokens.start(index));
            }
        }
        return places;
    }

    /**
     * Checks that the lines of a map that stand as far left as its key are not read again for each line above them.
     */
    @Test
    @Timeout(10)
    @DisplayName("a long map whose lines are not indented takes linear time")
    void longMapWithoutIndentation() {
        final String map = "m = {\n" + "key_name = 12345,\n".repeat(400_000);

        assertThat(cuts(map + "last = 1\n}\nk = 1\n")).isEmpty();
        assertThat(cuts(map + "last = 1\nk = 1\nj = 2\n")).as("without its bracket").hasSize(1);
    }
}
