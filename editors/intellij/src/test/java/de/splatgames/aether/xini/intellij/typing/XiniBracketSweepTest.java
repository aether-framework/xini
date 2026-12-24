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

package de.splatgames.aether.xini.intellij.typing;

import com.intellij.psi.util.PsiTreeUtil;
import de.splatgames.aether.xini.intellij.lang.SampleFiles;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the brackets and quotes one types while the text around them is not complete.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("Typing a bracket in an unfinished file")
class XiniBracketSweepTest extends EditorTest {

    /**
     * First lines of a file, without and with the request to run scripts.
     */
    private static final List<String> HEADS = List.of("#xini 1.1\n", "#xini 1.1\n#scripts allow\n");

    /**
     * Files with the caret outside of a script, on the line with the {@code @}; the last script ends too early.
     */
    private static final List<String> FILES = List.of(
            "@",
            "@\n",
            "[main]\nport = 1\n\n@\n\n[other]\nport = 2\n",
            "@\n\nfn g() -> int {\n    1\n}\n",
            "@\n@\n",
            "script {\n    fn a() -> int\n        1\n    }\n    @\n}\n");

    /**
     * Files with a script around the line with the caret.
     */
    private static final List<String> SCRIPTS = List.of(
            "script {\n    @\n}\n",
            "script {\n@\n}\n",
            "script {\n    @\n",
            "script {\n    @\n\n    fn g() -> int {\n        1\n    }\n}\n[main]\nport = 1\n",
            "script {\n    @\n    @\n}\n",
            "script {\n    const S: int = 1\n    @\n\n    type Name = string;\n}\n",
            "script {\n    fn a() -> int {\n        1\n\n    @\n\n    fn g() -> int {\n        1\n    }\n}\n",
            "script {\n    fn a(x: int -> int {\n        1\n    }\n    @\n}\n",
            "script {\n    @\n\n    fn g() -> int {\n        1\n}\n",
            "script {\n    @\n\n    fn g(x: int -> int {\n        1\n    }\n}\n",
            "script {\n    @\n\n    fn g() -> int\n        1\n    }\n}\n",
            "script {\n    fn a() -> int {\n        @\n    }\n}\n",
            "script {\n    fn a() -> int {\n        @\n}\n",
            "script {\n    fn a() -> int {\n        @\n        2\n    }\n\n    fn g() -> int {\n    }\n");

    @Test
    @DisplayName("closes the block of a function although values with scripts follow the script")
    void closesTheBlockInFrontOfOtherScripts() {
        final String text = """
            #xini 1
            #scripts allow

            script {
                // Every order from 50 euros ships for free
                fn shipping(total: int) -> int {
                    if total >= 50 { 0 } else { 5 }
                }
    
                fn test(total: int) -> int |
            }

            [example]
            small_order: int = ${ shipping(20) }
            large_order: int = ${ shipping(80) }
            """;
        final String broken = text.replace("|", "{\n        |\n    }");
        assertEquals(text.replace("|", "{|}"), this.typed(text, "{"));
        this.press("\n");
        assertEquals(broken, this.shown());
        assertEquals(broken, this.typed(text.replace("|", "{|"), "\n"));
    }

    @Test
    @DisplayName("closes the block of a function in a long file, complete or without the end of its script")
    void closesTheBlockOfAFunction() throws IOException {
        final String whole;
        try (InputStream file = Objects.requireNonNull(this.getClass().getResourceAsStream("rules.xini"))) {
            whole = new String(file.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
        }
        final String mark = "<caret>";
        final int end = whole.indexOf("\n    }\n", whole.indexOf(mark));
        for (final String text : List.of(whole, whole.substring(0, end) + "\n    }\n")) {
            final String broken = text.replace(mark, "{\n            <caret>\n        }");
            this.expectAfter(text, "{", text.replace(mark, "{<caret>}"));
            this.press("\n");
            this.expectText(broken);
            this.expectAfter(text.replace(mark, "{<caret>"), "\n", broken);
        }
    }

    /**
     * Opens a file, presses keys and checks the text.
     *
     * @param text text with {@code <caret>} at the caret
     * @param keys keys to press
     * @param expected expected text with {@code <caret>} at the caret
     */
    private void expectAfter(@NotNull final String text, @NotNull final String keys, @NotNull final String expected) {
        this.run(() -> this.ide().configureByText("a.xini", text));
        this.press(keys);
        this.expectText(expected);
    }

    /**
     * Checks the text and the caret of the open file.
     *
     * @param expected expected text with {@code <caret>} at the caret
     */
    private void expectText(@NotNull final String expected) {
        final String text = this.text();
        final AtomicInteger caret = new AtomicInteger();
        this.run(() -> caret.set(this.ide().getCaretOffset()));
        assertEquals(expected, text.substring(0, caret.get()) + "<caret>" + text.substring(caret.get()));
    }

    @Test
    @DisplayName("closes a block whatever number of scripts in values and further scripts stand around it")
    void closesBetweenScripts() {
        final String first = "script {\n    fn f() -> int @\n}\n";
        final String second = "\nscript {\n    fn g() -> int @\n}\n";
        for (final String values : List.of("", "\n[a]\nk = ${ 1 }\n", "\n[a]\nk = ${ 1 }\nl = ${\n    2\n}\n")) {
            for (final String[] parts : new String[][] {
                    {"", first, values}, {"", first, values + second.replace("@", "{ 1 }")},
                    {first.replace("@", "{ 1 }") + values, second, ""},
                    {first.replace("@", "{ 1 }") + values, second, values}}) {
                final String text = "#xini 1\n" + parts[0] + parts[1].replace("@", "|") + parts[2];
                assertEquals(text.replace("|", "{|}"), this.typed(text, "{"));
                this.press("\n");
                assertEquals(text.replace("|", "{\n        |\n    }"), this.shown());
                assertEquals(text.replace("|", "{\n        |\n    }"), this.typed(text.replace("|", "{|"), "\n"));
            }
        }
    }

    @ParameterizedTest
    @DisplayName("closes it at once, and the closing one steps over it")
    @CsvSource(quoteCharacter = '\0', delimiter = '~', textBlock = """
            fn respawn_full(test : time) ~ { ~ } ~ everywhere
            fn f() -> int                ~ { ~ } ~ everywhere
            match x                      ~ { ~ } ~ script
            if x                         ~ { ~ } ~ script
            if x { 1 } else              ~ { ~ } ~ script
            for i in 1..3                ~ { ~ } ~ script
            enum E                       ~ { ~ } ~ script
            struct S                     ~ { ~ } ~ script
            impl T                       ~ { ~ } ~ script
            unit Health                  ~ { ~ } ~ everywhere
            script                       ~ { ~ } ~ everywhere
            key =                        ~ { ~ } ~ everywhere
            A =>                         ~ { ~ } ~ script
            key = $+                     ~ { ~ } ~ everywhere
            fn f+                        ~ ( ~ ) ~ everywhere
            key = ${ f+                  ~ ( ~ ) ~ everywhere
            key =                        ~ [ ~ ] ~ everywhere
            key = ${                     ~ [ ~ ] ~ everywhere
            key =                        ~ " ~ " ~ everywhere
            key = ${                     ~ " ~ " ~ everywhere
            key =                        ~ ' ~ ' ~ everywhere
            """)
    void closes(@NotNull final String line, @NotNull final String open, @NotNull final String close,
                @NotNull final String place) {
        final String start = line.endsWith("+") ? line.substring(0, line.length() - 1) : line + " ";
        final List<String> files = new ArrayList<>(SCRIPTS);
        if ("everywhere".equals(place)) {
            files.addAll(FILES);
        }
        final List<String> wrong = new ArrayList<>();
        for (final String head : HEADS) {
            for (final String file : files) {
                final String text = head + file;
                final String opened = this.typed(text.replace("@", start + "|"), open);
                if (!text.replace("@", start + open + "|" + close).equals(opened)) {
                    wrong.add("opened " + opened);
                    continue;
                }
                this.press(close);
                if (!text.replace("@", start + open + close + "|").equals(this.shown())) {
                    wrong.add("closed " + this.shown());
                }
            }
        }
        assertEquals("", String.join("\n----\n", wrong), wrong.size() + " files");
    }

    @Test
    @DisplayName("Enter between the two, or behind one that was never closed, gives an empty line that is indented")
    void breaksTheLine() {
        for (final String[] texts : new String[][] {
                {"script {\n    fn a() -> int {\n        1\n\n    fn f() ", "\n}\n"},
                {"script {\n    fn f() ", "\n"},
                {"script {\n    fn f() ", "\n}\n"},
                {"script {\n    fn f() ", "\n\n    fn g() {\n    }\n"}}) {
            final String broken = texts[0] + "{\n        |\n    }" + texts[1];
            assertEquals(broken, this.typed(texts[0] + "|" + texts[1], "{\n"));
            assertEquals(broken, this.typed(texts[0] + "{|" + texts[1], "\n"));
        }
    }

    @Test
    @DisplayName("adds nothing when the block is there and only its opening bracket is missing")
    void keepsTheClosingBracketOfTheBlock() {
        for (final String[] texts : new String[][] {
                {"fn f() -> int |\n    1\n}\n", "{"},
                {"fn f() -> int |\n}\n", "{"},
                {"script {\n    fn f() -> int |\n        1\n    }\n}\n", "{"},
                {"script {\n    fn f() -> int |\n        let a = 1;\n\n        a\n    }\n", "{"},
                {"script {\n    fn f() -> int |\n        if a {\n            1\n        }\n    }\n}\n", "{"},
                {"script {\n    fn f() -> int |\n// low\n        1\n    }\n}\n", "{"},
                {"script {\n    fn f() -> text |\n        \"\"\"\n  low\n        \"\"\"\n    }\n}\n", "{"},
                {"script {\n    fn f() -> int | 1 }\n}\n", "{"},
                {"script {\n    fn a() {\n\n    fn f() -> int |\n        1\n    }\n}\n", "{"},
                {"k = |\n    1,\n    2\n]\n", "["},
                {"k = ${ f|\n    1,\n    2\n) }\n", "("},
                {"k = ${ f| 1) }\n", "("}}) {
            assertEquals(texts[0].replace("|", texts[1] + "|"), this.typed(texts[0], texts[1]));
        }
    }

    @ParameterizedTest
    @DisplayName("adds nothing to a block whose lines are not indented, neither when typing nor on Enter")
    @CsvSource(quoteCharacter = '\0', delimiter = '~', textBlock = """
            k = |^1,^2^]^                                          ~ [
            k = ${ f|^1,^2^) }^                                    ~ (
            k = [^| 1 ],^[ 2 ]^]^                                  ~ [
            k = [^1, | 2 ],^3^]^                                   ~ [
            k = ${^f(^g| 1 ),^2^) }^                               ~ (
            fn a() -> int {^if b | 1 }^2^}^                        ~ {
            fn a() -> int |^1^}^                                   ~ {
            fn a() -> int |^if b {^    1^} else { 2 }^}^           ~ {
            fn a() -> int |^b^    + 1^}^                           ~ {
            fn a() -> int |^// one^    // two^1^}^                 ~ {
            script {^    fn a() -> int |^    1^    }^}^            ~ {
            script {^    fn a() -> int |^1^}^}^                    ~ {
            script {^fn a() -> int |^1^}^^fn b() -> int {^2^}^}^   ~ {
            """)
    void addsNothingToABlockThatIsNotIndented(@NotNull final String line, @NotNull final String open) {
        final String text = line.replace('^', '\n');
        final String opened = text.replace("|", open + "|");
        assertEquals(opened, this.typed(text, open));
        if ("{".equals(open)) {
            assertEquals(opened.replaceAll("[|\\s]", ""), this.typed(opened, "\n").replaceAll("[|\\s]", ""));
        }
    }

    @Test
    @DisplayName("Enter adds the closing bracket as typing does when the one behind it belongs to another block")
    void addsTheSameOnEnter() {
        for (final String text : List.of(
                "script {\n    fn a() -> int\n        1\n    }\n    fn f() |\n}\n",
                "script {\n    fn f() |\n\n    fn g() -> int\n        1\n    }\n}\n")) {
            assertEquals(text.replace("|", "{|}"), this.typed(text, "{"));
            assertEquals(text.replace("|", "{\n        |\n    }"), this.typed(text.replace("|", "{|"), "\n"));
        }
    }

    @ParameterizedTest
    @DisplayName("Enter closes the block behind blanks and in front of a comment, which stays where it is")
    @CsvSource(quoteCharacter = '\0', delimiter = '~', textBlock = """
            fn a() { |^             ~ fn a() { ^    |^}^
            fn a() {| // note^      ~ fn a() { // note^    |^}^
            fn a() { | // note^     ~ fn a() {  // note^    |^}^
            fn a() {| /* note */^   ~ fn a() { /* note */^    |^}^
            fn a() {| // note^    1^}^   ~ fn a() { // note^    |^    1^}^
            """)
    void closesBehindBlanksAndInFrontOfAComment(@NotNull final String line, @NotNull final String expected) {
        assertEquals(expected.replace('^', '\n').replaceAll("[ ]+\n", "\n"),
                this.typed(line.replace('^', '\n'), "\n").replaceAll("[ ]+\n", "\n"));
    }

    @Test
    @DisplayName("closes a script in a string in front of another one")
    void closesAScriptInFrontOfAnotherOne() {
        for (final String[] texts : new String[][] {
                {"k = ${ \"a \\| \\{b}\" }\n", "}"},
                {"k = ${ \"a \\|\\{b}\" }\n", "}"},
                {"k = ${ \"a \\| \\n \\{b}\" }\n", "}"},
                {"k = ${ \"a \\| b}\" }\n", ""},
                // In a value outside a script this is text.
                {"k = \"a $| ${b}\"\n", ""}}) {
            assertEquals(texts[0].replace("|", "{|" + texts[1]), this.typed(texts[0], "{"));
        }
    }

    @Test
    @DisplayName("closes it when the closing bracket behind it belongs to another one")
    void leavesTheClosingBracketOfAnotherOne() {
        for (final String[] texts : new String[][] {
                {"k = ${\n    if a | }\n", "{", "}"},
                {"k = ${ if a |\n    1\n}\n", "{", "}"},
                {"k = ${ f(a, |\n    b\n) }\n", "(", ")"},
                {"k = ${ f(\n    g|) }\n", "(", ")"},
                {"k = [\n    |]\n", "[", "]"}}) {
            assertEquals(texts[0].replace("|", texts[1] + "|" + texts[2]), this.typed(texts[0], texts[1]));
        }
    }

    @Test
    @DisplayName("takes the closing bracket back with Backspace although an outer block has none")
    void takesItBack() {
        for (final String text : List.of("script {\n    fn f() |\n", "script {\n    fn f() |\n}\n[a]\nk = ${ 1 }\n")) {
            assertEquals(text, this.typed(text, "{\b"));
        }
    }

    @Test
    @DisplayName("indents a typed closing bracket like the line of its own block")
    void indentsInFrontOfOtherScripts() {
        assertEquals("script {\n    fn f() {\n        1\n    }|\n\n[a]\nk = ${ 1 }\n",
                this.typed("script {\n    fn f() {\n        1\n|\n\n[a]\nk = ${ 1 }\n", "}"));
        assertEquals("script {\n    fn f() {\n}\n[a]\nk = ${\n    1\n}|\n",
                this.typed("script {\n    fn f() {\n}\n[a]\nk = ${\n    1\n  |\n", "}"));
    }

    @Test
    @DisplayName("does not step over the closing bracket of an outer block")
    void addsTheMissingClosingBracket() {
        assertEquals("script {\n    fn f() {\n        1\n    }|}\n",
                this.typed("script {\n    fn f() {\n        1\n|}\n", "}"));
    }

    @ParameterizedTest
    @DisplayName("adds no closing bracket on Enter to a file that has all of them")
    @ValueSource(strings = {
            "fn f(a: int,\n         b: int) -> int {|\n    a\n}\n",
            "script {\n    fn f(a: int,\n         b: int) -> int {|\n        a\n    }\n}\n",
            "k = ${\n    if a\n        && b {|\n        1\n    } else { 2 }\n}\n",
            "k = ${\n    if a\n        && b {\n        1\n    } else {|\n        2\n    }\n}\n",
            "k = {|\n  a = 1,\n  b = 2 }\n",
            "k = ${ match x {|\n    _ => 1\n} }\n",
            "script {\n    fn f() {|\n#if a\n        1\n#endif\n    }\n}\n"})
    void addsNothingToACompleteFile(@NotNull final String text) {
        assertEquals(text.replaceAll("[|\\s]", ""), this.typed(text, "\n").replaceAll("[|\\s]", ""));
    }

    @ParameterizedTest
    @DisplayName("adds no closing bracket when only the opening one of a wrapped block is missing")
    @ValueSource(strings = {
            "fn f(a: int,\n         b: int) -> int |\n    a\n}\n",
            "k = ${\n    if a\n        && b |\n        1\n    } else { 2 }\n}\n",
            "k = |\n  a = 1,\n  b = 2 }\n",
            "k = ${ match x |\n    _ => 1\n} }\n",
            "script {\n    fn f() |\n#if a\n        1\n#endif\n    }\n}\n",
            "script {\n    fn a() {\n\n    fn f() |\n#if a\n        1\n#endif\n    }\n}\n"})
    void keepsTheClosingBracketOfAWrappedBlock(@NotNull final String text) {
        assertEquals(text.replace("|", "{|"), this.typed(text, "{"));
    }

    @Test
    @DisplayName("puts the closing bracket of a wrapped block below the line where the block begins")
    void closesAWrappedBlock() {
        for (final String[] texts : new String[][] {
                {"script {\n    fn f(a: int,\n         b: int) -> int {|\n", "\n    }\n"},
                {"script {\n    if a\n        && b {|\n", "\n    }\n"}}) {
            final String typed = this.typed(texts[0], "\n");
            assertEquals(texts[0].replace("|\n", "") + texts[1], typed.replaceAll("\n *\\|", ""), typed);
        }
    }

    @ParameterizedTest
    @DisplayName("closes a bracket once at the end of a file without a final line break")
    @CsvSource(quoteCharacter = '\0', delimiter = '~', textBlock = """
            script {^    fn f() |  ~ { ~ }
            script {^    if a |    ~ { ~ }
            k = ${ f(g|            ~ ( ~ )
            k = ${ [1, |           ~ [ ~ ]
            k = [1, |              ~ [ ~ ]
            k = |                  ~ { ~ }
            k = |                  ~ [ ~ ]
            |                      ~ [ ~ ]
            """)
    void closesOnceAtTheEnd(@NotNull final String line, @NotNull final String open, @NotNull final String close) {
        final String text = line.replace('^', '\n');
        assertEquals(text.replace("|", open + "|" + close), this.typed(text, open));
    }

    @Test
    @DisplayName("finds the closing bracket of every block in the correct files of this repository")
    void findsEveryBlock() {
        final List<String> wrong = new ArrayList<>();
        final AtomicInteger blocks = new AtomicInteger();
        for (final SampleFiles.Sample sample : SampleFiles.all()) {
            final String text = sample.text();
            // In an INI file a brace is a part of the value and needs no other one.
            if (!sample.name().endsWith(".xini") || !text.contains("{\n")) {
                continue;
            }
            this.run(() -> {
                this.ide().configureByText("a.xini", text);
                if (PsiTreeUtil.hasErrorElements(this.ide().getFile())) {
                    return;
                }
                for (int at = text.indexOf("{\n"); at >= 0; at = text.indexOf("{\n", at + 1)) {
                    final XiniKind kind = XiniTypingContext.kindAt(this.editor(), at);
                    if (kind == XiniKind.L_BRACE || kind == XiniKind.SCRIPT_OPEN) {
                        blocks.incrementAndGet();
                        if (!XiniBracketLayout.hasOwnCloser(this.editor(), at)) {
                            wrong.add(sample.path() + ":" + text.substring(0, at + 1).lines().count());
                        }
                    }
                }
            });
        }
        assertEquals("", String.join("\n", wrong));
        assertTrue(blocks.get() > 300, "only " + blocks + " blocks");
    }
}
