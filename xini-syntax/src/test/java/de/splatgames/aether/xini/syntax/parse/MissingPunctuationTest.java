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
            script {|const S: int = 1^|type Z = string;|}                       ~ missing `;` at the end of the line
            script {|const S: int = 1^ // one|// two||type Z = string;|}        ~ missing `;` at the end of the line
            script {|const S: int = 1^|const T: int = 2^|type Z = string^|}     ~ missing `;` at the end of the line
            script {|use a.b::C^|const T: int = 2;|}                            ~ missing `;` at the end of the line
            script {|fn f() -> int = 5^|fn g() -> int = 6;|}                    ~ missing `;` at the end of the line
            script {|fn f() -> int {|let a = 1^|let b = 2^|a + b|}|}            ~ missing `;` at the end of the line
            script {|fn f() -> int {|  let mut a = 1;|  a = 2^|  a += 3^|  a|}|}   ~ missing `;` at the end of the line
            script {|fn f(test: int)^||fn g() -> int = 6;|}                     ~ missing `{` after the function header
            script {|fn f(test: int) -> int^|fn g() -> int = 6;|}               ~ missing `{` after the function header
            script {|enum E^|fn g() -> int = 6;|}                               ~ missing `{` at the end of the line
            script {|struct P^|fn g() -> int = 6;|}                             ~ missing `{` at the end of the line
            script {|impl E^|fn g() -> int = 6;|}                               ~ missing `{` at the end of the line
            script {|fn f(x: int) -> int {|match x^|}|}                         ~ missing `{` at the end of the line
            script {|fn f(x: int) -> int {|if x > 1^|x|}|}                      ~ missing `{` at the end of the line
            script {|fn f(x: int) -> int {|for i in 1..3^|x|}|}                 ~ missing `{` at the end of the line
            script {|fn f(x: int) -> int {|while x > 3^|x|}|}                   ~ missing `{` at the end of the line
            fn f(a: int)^|  a|}|k = 1                                           ~ missing `{` after the function header
            script {|  fn f(a: int)^|    a|  }|  fn g() -> int = 6;|}           ~ missing `{` after the function header
            script {|  fn f(a: int)^ // one||    a|  }|  fn g()^|    1|  }|}    ~ missing `{` after the function header
            script {|  fn f()^|    if a {|      1|    }|  }|}                   ~ missing `{` after the function header
            script {|  enum E^|    A, B|  }|  fn g() -> int = 6;|}              ~ missing `{` at the end of the line
            script {|  struct P^|    a: int|  }|  fn g() -> int = 6;|}          ~ missing `{` at the end of the line
            script {|  impl E^|    fn f(self) -> int = 1;|  }|}                 ~ missing `{` at the end of the line
            script {|  fn f() {|    match x^|      1 => 2,|      _ => 3|    }|  }|} ~ missing `{` at the end of the line
            script {|  fn f() {|    if x > 1^|      x|    }|    y|  }|}         ~ missing `{` at the end of the line
            script {|  fn f() {|    if a {|x|    } else^|      y|    }|  }|}   ~ missing `{` at the end of the line
            script {|  fn f() {|    if a {|x|    } else if b^|      y|    }|  }|}  ~ missing `{` at the end of the line
            script {|  fn f() {|    for i in 1..3^|      f(i);|    }|  }|}      ~ missing `{` at the end of the line
            script {|  fn f() {|    while x > 3^|      f(x);|    }|  }|}        ~ missing `{` at the end of the line
            script {|  fn f() {|    if x > 1^|      -5|    } else { 6 }|  }|}   ~ missing `{` at the end of the line
            script {|  fn f() {|   g(|    match x^|     1 => 2|    }|   )|  }|} ~ missing `{` at the end of the line
            script {|  fn f() {|    while x > 1^|      -5;|    }|  }|}          ~ missing `{` at the end of the line
            script^|  fn g() -> int = 6;|}|k = 1                                ~ missing `{` at the end of the line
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
                    .allSatisfy(text -> assertThat(text).isEqualTo(message));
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
        assertThat(parsed.reported().getFirst().message().toPlainString()).isEqualTo("missing `;` before `const`");
    }

    /**
     * Checks that a mark is only called missing where adding it helps, and not where a wrong mark stands instead.
     *
     * @param source source with the error
     * @param message message of the first error
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '~', textBlock = """
            fn f(x: int) -> int { match x { 1 -> 2 } }  ~ expected `=>`, found `->`
            fn f(x: int) -> int { match x { 1: 2 } }    ~ expected `=>`, found `:`
            fn f(x: int) -> int { match x { 1 2 } }     ~ missing `=>` before the integer
            use a.b.C;                                  ~ expected a module path, found a name
            use a::b::C;                                ~ expected `;`, found `::`
            enum D (A, B)                               ~ expected `{`, found `(`
            struct P (a: int)                           ~ expected `{`, found `(`
            struct P { a = int }                        ~ expected `:`, found `=`
            struct P { a int }                          ~ missing `:` before the name
            const M: int == 5;                          ~ expected `=`, found `==`
            const M: int 5;                             ~ missing `=` before the integer
            const M: int = 5,                           ~ expected `;`, found `,`
            const M:: int = 5;                          ~ expected `:`, found `::`
            fn f() { let x == 5; }                      ~ expected `=`, found `==`
            fn f() { let x: int += 5; }                 ~ expected `=`, found `+=`
            fn f() { let x 5; }                         ~ missing `=` before the integer
            type Z == string;                           ~ expected `=`, found `==`
            type Z: string;                             ~ expected `=`, found `:`
            type Z string;                              ~ missing `=` before the name
            extern fn f() -> int = 1;                   ~ expected `;`, found `=`
            fn f[int](x: int) -> int = 1;               ~ expected `(`, found `[`
            const M: int (5);                           ~ missing `=` before `(`
            fn f() { let x -5; }                        ~ missing `=` before `-`
            enum D|(A, B)                               ~ expected `{`, found `(`
            fn f() -> int { g()|5 }                     ~ missing `;` at the end of the line
            use a::b|::C;                               ~ expected `;`, found `::`
            const M: int|== 5;                          ~ expected `=`, found `==`
            fn f(x: int) -> int { match x { 1|-> 2 } }  ~ expected `=>`, found `->`
            fn f(x: (int,)) { }                         ~ expected a second element type, found `)`
            fn f(x: fn(int) -> ) { }                    ~ expected a type, found `)`
            const M: int = 1 +                          ~ expected an expression, found the end of the script
            """)
    @DisplayName("a wrong mark is named and not taken for a missing one")
    void namesTheWrongMark(@NotNull final String source, @NotNull final String message) {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(
                "script { " + source.replace('|', '\n') + " }\n");

        assertThat(parsed.reported()).isNotEmpty();
        assertThat(parsed.reported()).extracting(found -> found.message().toPlainString())
                .noneMatch(text -> text.startsWith("missing") && !text.equals(message));
        assertThat(parsed.reported().getFirst().message().toPlainString()).isEqualTo(message);
    }

    /**
     * Checks the same for the mark between a key and its value.
     *
     * @param source line with the error
     * @param message message of the first error
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '~', textBlock = """
            a,b: int = 5 ~ expected `:` or `=`, found `,`
            a.b c = 1    ~ missing `:` or `=` before the key
            """)
    @DisplayName("a wrong mark behind a key is named")
    void namesTheWrongMarkBehindAKey(@NotNull final String source, @NotNull final String message) {
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse("#xini 1\n" + source + "\n");

        assertThat(parsed.reported()).isNotEmpty();
        assertThat(parsed.reported().getFirst().message().toPlainString()).isEqualTo(message);
    }

    /**
     * Checks that a brace that is missing within a line is reported once, at the first token of the block.
     *
     * @param source source with a mark before the token
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "script {|  enum E ^A, B { h: int }, C(int) }|  fn f() -> int = 1;|}",
            "script {|  enum E { A, B ^h: int }, C(int) }|  fn f() -> int = 1;|}",
            "script {|  struct P ^a: int }|  fn f() -> int = 1;|}",
            "script {|  fn f(w: W) -> int {|    match w {|      W::B ^h } => h,|      _ => 0,|    }|  }|}",
            "script {|  fn f() {|    let a = [|      P ^a: 1, b: 3 },|      P { a: 2, b: 3 },|    ];|  }|}",
            "script {|  fn f(a: bool) -> int {|    if a ^1 } else { 2 }|  }|}",
            "script {|  fn f(a: bool) -> int {|    if a { 1 } else ^2 }|  }|}",
            "script {|  fn f(a: bool) -> int ^2 }|  fn g() -> int { 2 }|}|k = 1"
    })
    @DisplayName("a brace that is missing within a line is one error at the block")
    void marksTheBlockWithinALine(@NotNull final String source) {
        final int place = source.indexOf('^');
        final List<Diagnostic> found = ScriptParseSupport.parse(source.replace("^", "").replace('|', '\n')).reported();

        assertThat(found).extracting(diagnostic -> diagnostic.message().toPlainString())
                .containsExactly("missing `{` before this");
        assertThat(found.getFirst().labels().getFirst().span().start()).isEqualTo(place);
    }

    /**
     * Checks that a round or square bracket that is missing in a statement or a pattern causes no other error.
     *
     * @param source source with the missing piece
     * @param messages message of every diagnostic, separated by {@code ;;}
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '~', textBlock = """
            script {|fn f() -> int {|let a = [1, 2|let b = 3;|b|}|}           ~ missing `]` at the end of the line
            script {|fn f() -> int {|let a = g(1, 2|let b = 3;|b|}|}          ~ missing `)` at the end of the line
            script {|fn f(o: int) -> int {|match o {|Some(v => v,|_ => 0,|}|}|}      ~ expected `)`, found `=>`
            script {|fn f(o: int) -> int {|match o {|Some(P(v) => v,|_ => 0,|}|}|}   ~ expected `)`, found `=>`
            script {|fn f(o: int) -> int {|g(match o {|1 => 2,|_ => 0,|})|}|}        ~ ''
            """)
    @DisplayName("a round or square bracket ends before the next binding and before the arrow of an arm")
    void endsGroupsBeforeStatements(@NotNull final String source, @NotNull final String messages) {
        for (final String terminator : List.of("\n", "\r\n")) {
            assertThat(String.join(";;", ScriptParseSupport.parse(source.replace("|", terminator)).reported().stream()
                    .map(found -> found.message().toPlainString()).toList())).isEqualTo(messages);
        }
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
     * Checks which change is offered for a missing body, and that no change is offered in the middle of a line.
     *
     * @param source source in which one body is missing
     * @param title title of the change
     * @param line changed line
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '~', textBlock = """
            script {|fn f(a: int) // one||fn g() -> int = 6;|}   ~ Add a body           ~ fn f(a: int) { } // one
            script {|fn f() -> int|fn g() -> int = 6;|}          ~ Add a body           ~ fn f() -> int { todo() }
            script {|fn f() -> int|}                             ~ Add a body           ~ fn f() -> int { todo() }
            script {|fn f() -> int|5|}                           ~ Add the missing `{`  ~ fn f() -> int {
            script {|enum E|fn g() -> int = 6;|}                 ~ Add a body           ~ enum E { }
            script {|struct P|a: int|}                           ~ Add the missing `{`  ~ struct P {
            script {|impl E|enum E { A }|}                       ~ Add a body           ~ impl E { }
            script {|impl E|fn f(self) -> int = 1;|}             ~ Add the missing `{`  ~ impl E {
            script {|fn f(x: int) {|if x > 1|}|}                 ~ Add a body           ~ if x > 1 { }
            script {|fn f(x: int) {|while x > 1|f(x);|}|}        ~ Add the missing `{`  ~ while x > 1 {
            script {|fn f(x: int) -> int {|match x|1 => 2|}|}    ~ Add the missing `{`  ~ match x {
            fn f(a: int)|  a|}|k = 1                             ~ Add the missing `{`  ~ fn f(a: int) {
            script|  fn g() -> int = 6;|}                        ~ Add the missing `{`  ~ script {
            """)
    @DisplayName("a missing body is offered as a body or as its opening bracket")
    void suggestsTheBody(@NotNull final String source, @NotNull final String title, @NotNull final String line) {
        final String text = source.replace('|', '\n');
        final List<Suggestion> found = ScriptParseSupport.parse(text).reported().getFirst().suggestions();

        assertThat(found).extracting(change -> change.message().toPlainString()).containsExactly(title);
        assertThat(found).extracting(Suggestion::applicability).containsExactly(Applicability.MAYBE_INCORRECT);
        final TextEdit edit = found.getFirst().edits().getFirst();
        assertThat((text.substring(0, edit.span().start()) + edit.replacement() + text.substring(edit.span().end()))
                .lines()).contains(line);
        assertThat(ScriptParseSupport.parse(text.replace("\n", " ")).reported())
                .allSatisfy(diagnostic -> assertThat(diagnostic.suggestions()).isEmpty());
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
