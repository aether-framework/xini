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

package de.splatgames.aether.xini.intellij.moving;

import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.lang.PlatformProject;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies what moves, what it passes and where it stops.
 *
 * <p>Texts show the caret as {@code |}, and a selection between two of them. The results {@code STAY} and {@code LINES}
 * mean that nothing happens and that the platform moves the line.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 2, unit = TimeUnit.MINUTES)
class XiniMoveTest {

    /**
     * Start of a file with a script block.
     */
    private static final String SCRIPT = "#xini 1.1\n\nscript {\n";

    /**
     * The platform with the parser of XINI.
     */
    private static PlatformProject platform;

    @BeforeAll
    static void start() {
        platform = new PlatformProject();
    }

    @AfterAll
    static void stop() {
        platform.close();
    }

    @Test
    @DisplayName("a key never leaves its section")
    void sectionEnds() {
        assertEquals("STAY", up("[a]\nx = 1\n\n[db]\n|port = 1\nhost = 2\n"));
        assertEquals("STAY", down("[db]\nhost = 2\n|port = 1\n\n[web]\ny = 1\n"));
        assertEquals("STAY", down("a = 1\n|b = 2\n\n[web]\ny = 1\n"));
        assertEquals("STAY", up("|a = 1\nb = 2\n"));
    }

    @Test
    @DisplayName("a key passes a list as a whole, and a list moves as a whole from each of its lines")
    void list() {
        assertEquals("b = 2\na = [\n  1,\n  2\n]\nc = 3\n", up("a = [\n  1,\n  2\n]\n|b = 2\nc = 3\n"));
        assertEquals("b = 2\na = [\n  1,\n  2\n]\n", down("a = [\n  1,\n  |2\n]\nb = 2\n"));
        assertEquals("b = 2\na = [\n  1,\n  2\n]\n", down("a = [\n  1,\n  2\n|]\nb = 2\n"));
        assertEquals("b = 2\na = [\n  ; one\n  1\n]\n", down("a = [\n  ; |one\n  1\n]\nb = 2\n"));
    }

    @Test
    @DisplayName("a text block moves as a whole, also from a blank line in it")
    void textBlock() {
        assertEquals("b = 2\na = \"\"\"\n  x\n\n  y\n  \"\"\"\n", down("a = \"\"\"\n  x\n|\n  y\n  \"\"\"\nb = 2\n"));
    }

    @Test
    @DisplayName("a function takes its documentation along and passes that of the other")
    void function() {
        final String one = "    /// One.\n    fn one() -> int { 1 }\n";
        final String two = "    /// Two.\n    fn two() -> int {\n        2\n    }\n";

        assertEquals(SCRIPT + two + "\n" + one + "}\n",
                down(SCRIPT + one.replace("fn", "|fn") + "\n" + two + "}\n"));
        assertEquals(SCRIPT + two + "\n" + one + "}\n",
                down(SCRIPT + one.replace("One.", "O|ne.") + "\n" + two + "}\n"));
        assertEquals(SCRIPT + two + "\n" + one + "}\n",
                up(SCRIPT + one + "\n" + two.replace("    }", "    |}") + "}\n"));
        assertEquals("STAY", up(SCRIPT + one.replace("fn", "|fn") + "\n" + two + "}\n"));
    }

    @Test
    @DisplayName("blank lines between two keys stay between them")
    void blankLines() {
        assertEquals("b = 2\n\n\na = 1\n", down("|a = 1\n\n\nb = 2\n"));
    }

    @Test
    @DisplayName("comments travel with the key they touch, whatever they begin with")
    void comments() {
        assertEquals("b = 2\n; one\n# two\na = 1 ; behind\n", down("; one\n# two\n|a = 1 ; behind\nb = 2\n"));
        assertEquals("b = 2\n; one\n# two\na = 1\n", down("; o|ne\n# two\na = 1\nb = 2\n"));
        assertEquals("; note\nb = 2\na = 1\n", up("a = 1\n; note\n|b = 2\n"));
    }

    @Test
    @DisplayName("a comment that belongs to nothing is passed alone and moves alone")
    void freeComment() {
        assertEquals("b = 2\n\n; note\n; more\n", up("; note\n; more\n\n|b = 2\n"));
        assertEquals("a = 1\n\nb = 2\n\n; note\n", up("a = 1\n\n; note\n\n|b = 2\n"));
        assertEquals("a = 1\n\nb = 2\n\n; note\n", down("a = 1\n\n; n|ote\n\nb = 2\n"));
        assertEquals("[s]\n; note\n\na = 1\n", up("[s]\na = 1\n\n; |note\n\n[t]\n").replace("\n\n[t]\n", "\n"));
    }

    @Test
    @DisplayName("sections swap with their comments and script blocks")
    void sections() {
        final String a = "; A.\n[a]\nx = 1\nscript {\n    fn f() -> int { 1 }\n}\n\n; end of a\n";
        final String b = "; B.\n[b]\ny = 2\n";

        assertEquals(b + "\n" + a, up(a + "\n" + b.replace("[b]", "|[b]")));
        assertEquals(b + "\n" + a, up(a + "\n" + b.replace("B.", "|B.")));
        assertEquals(b + "\n" + a, down(a.replace("[a]", "[|a]") + "\n" + b));
        assertEquals("STAY", down(a + "\n" + b.replace("[b]", "|[b]")));
        assertEquals("STAY", down("|[a]\nx = 1\n"));
        assertEquals("STAY", up("k = 1\n\n|[a]\nx = 1\n"));
    }

    @Test
    @DisplayName("a comment above a header with modifiers belongs to that section")
    void sectionsWithModifiers() {
        final String head = "#xini 1.1\n\n";
        final String a = "[a]\nx = 1\n";
        final String b = "[b]\nz = 1\n";
        final String d = "/// About d.\nopen [d]\ny = 2\n";

        assertEquals(head + b + "\n" + a + "\n" + d, up(head + a + "\n" + b.replace("[b]", "|[b]") + "\n" + d));
        assertEquals(head + d + "\n" + b, down(head + b.replace("[b]", "|[b]") + "\n" + d));
        assertEquals(head + d + "\n" + b, up(head + b + "\n" + d.replace("[d]", "|[d]")));
    }

    @Test
    @DisplayName("a blank line jumps over the whole unit beside it")
    void blankJumps() {
        final String block = "t = \"\"\"\n  x\n  \"\"\"\n";
        final String port = "; doc\nport = 8080\n";

        assertEquals("a = 1\n" + block + "\n", down("a = 1\n|\n" + block));
        assertEquals("\n" + port + "b = 1\n", up(port + "|\nb = 1\n"));
        assertEquals("a = 1\nb = 2\n\n\n", down("a = 1\n|\n\nb = 2\n"));
        assertEquals("[s]\na = 1\n\nb = 2\n", down("[s]\n|\na = 1\nb = 2\n"));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @DisplayName("a blank line stays where a move would join a comment, leave its unit or enter a value")
    @ValueSource(strings = {"; note\n|\na = 1\n", "a = [\n  1,\n|\n  2\n]\n", "a = 1\n|", "a = 1\n\n|\n",
            "#xini 1.1\n\nscript {\n    fn f() -> int {\n        1\n|\n    }\n}\n", "", "|\n",
            "a = [1,\n|\nb = 2\n", "a = {\n  x = [1]\n|\nb = 2\n", "#xini 1.1\na = ${ f(1\n|\nb = 2\n"})
    void blankStays(final String text) {
        final String marked = text.contains("|") ? text : "|" + text;

        assertEquals("STAY", down(marked));
    }

    @Test
    @DisplayName("a blank line does not go above the version line, nor join a comment from below")
    void blankStaysUp() {
        assertEquals("STAY", up("#xini 1\n|\na = 1\n"));
        assertEquals("STAY", up("; note\n|\na = 1\n"));
    }

    @Test
    @DisplayName("behind a list without its closing bracket whole keys move, and no blank line comes below the list")
    void behindAnUnclosedList() {
        assertEquals("STAY", up("a = [1,\nb = 2\n|\nc = 3\n"));
        assertEquals("a = [1,\nc = 3\nb = [\n  2\n]\n", down("a = [1,\n|b = [\n  2\n]\nc = 3\n"));
        assertEquals("a = [1,\nb = 2\nc = 3\n\n", down("a = [1,\nb = 2\n|\nc = 3\n"));
    }

    @Test
    @DisplayName("nothing that a list without its closing bracket would take in comes below it")
    void unclosedListTakesNothingIn() {
        final String group = "#if DEV\nc = 3\n#endif\n";
        assertEquals("STAY", up("#xini 1.1\na = [1,\nb = 2\n|" + group));
        assertEquals("STAY", down("#xini 1.1\na = [1,\n|b = 2\n" + group));
        assertEquals("STAY", up("a = [1,\nb = 2\n  |c = 3\n"));
        assertEquals("STAY", down("a = [1,\n|b = 2\n  c = 3\n"));
        assertEquals("a = [1,\nc = 3\nb = [\n  2\n]\n", down("a = [1,\n|b = [\n  2\n]\nc = 3\n"));
    }

    @Test
    @DisplayName("a comment behind a list without its closing bracket changes nothing about it")
    void unclosedListWithComment() {
        assertEquals("STAY", up("a = [1, ; note\nb = 2\n|\nc = 3\n"));
        assertEquals("STAY", down("a = [1, ; note\n|\nb = 2\n"));
        assertEquals("STAY", up("a = [1, ; note\nb = 2\n  |c = 3\n"));
    }

    @Test
    @DisplayName("a section header without its closing bracket takes nothing in, as it ends with its line")
    void unclosedSectionHeader() {
        final String group = "#if DEV\nc = 3\n#endif\n";
        assertEquals("#xini 1\n[s\n" + group + "k = 1\n", up("#xini 1\n[s\nk = 1\n|" + group));
        assertEquals("#xini 1\n[s\n" + group + "k = 1\n", down("#xini 1\n[s\n|k = 1\n" + group));
    }

    @Test
    @DisplayName("no key is taken into a value without its closing bracket by a change of the lines that follow it")
    void unclosedValueKeepsItsEnd() {
        // The value ends before the key only while another key follows that key.
        final String head = "#xini 1\ns = ${ L\nt = 2\n";
        final String function = "fn f() -> int = 1\n";
        assertEquals("STAY", down(head + "|v = 3\n" + function));
        assertEquals("STAY", up(head + "v = 3\n|" + function));
    }

    @Test
    @DisplayName("the last line passes the one above it without a line break")
    void lastLine() {
        assertEquals("b = 2\na = 1", up("a = 1\n|b = 2"));
        assertEquals("b = 2\na = 1", up("a = 1\nb = 2|"));
    }

    @Test
    @DisplayName("a statement moves in its block, and the value of the block stays at its end")
    void statements() {
        final String head = SCRIPT + "    fn f(n: int) -> int {\n";
        final String tail = "    }\n}\n";

        assertEquals("STAY", down(head + "        |let x = n;\n        x\n" + tail));
        assertEquals("STAY", up(head + "        let x = n;\n        |x\n" + tail));
        assertEquals(head + "        let y = 2;\n        let x = n;\n        x\n" + tail,
                down(head + "        |let x = n;\n        let y = 2;\n        x\n" + tail));
        assertEquals(head + "        let y = 2;\n        if n > 1 {\n            log(n);\n        }\n        y\n"
                + tail,
                down(head + "        |if n > 1 {\n            log(n);\n        }\n        let y = 2;\n"
                        + "        y\n" + tail));
        assertEquals("STAY", down(head + "        if n > 1 {\n            |log(n);\n        }\n        n\n" + tail));
    }

    @Test
    @DisplayName("a loop at the end of a block moves, and a statement with a value does not become the last")
    void blockEnds() {
        final String head = SCRIPT + "    fn f(n: int) {\n";
        final String loop = "        for i in 0..n {\n            log(i);\n        }\n";
        final String choice = "        if n > 1 {\n            1\n        } else {\n            2\n        }\n";
        final String call = "        log(n);\n";
        final String tail = "    }\n}\n";

        assertEquals(head + loop + call + tail, up(head + call + loop.replace("for", "|for") + tail));
        assertEquals(head + call + loop + tail, down(head + loop.replace("for", "|for") + call + tail));
        assertEquals("STAY", down(head + choice.replace("if", "|if") + call + tail));
        assertEquals("STAY", up(head + choice + call.replace("log", "|log") + tail));
    }

    @Test
    @DisplayName("two statements on one line stand for what is around them")
    void sharedLine() {
        final String one = "    fn one() {\n        let a = 1; let b = 2;\n        log(a);\n    }\n";
        final String two = "    fn two() { 2 }\n";

        assertEquals(SCRIPT + two + one + "}\n", down(SCRIPT + one.replace("let a", "|let a") + two + "}\n"));
        assertEquals("STAY", up(SCRIPT + one.replace("log", "|log") + two + "}\n"));
    }

    @Test
    @DisplayName("a selection moves all it touches, comments included")
    void selection() {
        assertEquals("c = 3\n; note\na = 1\nb = 2\n", down("; note\na =| 1\nb |= 2\nc = 3\n"));
        assertEquals("b = 2\na = 1\nc = 3\n", down("|a = 1\n|b = 2\nc = 3\n"));
        assertEquals("[b]\ny = 1\n\n[c]\nz = 1\n\n[a]\nx = 1\n",
                up("[a]\nx = 1\n\n[b]\ny |= 1\n\n[c]\nz| = 1\n"));
        assertEquals("STAY", up("[a]\nx = 1\n|y = 2\nz| = 3\n[b]\n").replace("[a]\ny = 2\nz = 3\nx = 1\n[b]\n",
                "STAY"));
    }

    @Test
    @DisplayName("a condition moves as a whole, and a key stays in its branch")
    void conditions() {
        final String group = "#if DEV\nb = 2\nc = 3\n#else\nd = 4\n#endif\n";

        for (final String line : new String[]{"#if", "#else", "#endif"}) {
            assertEquals("#xini 1\n\ne = 5\n" + group,
                    down("#xini 1\n\n" + group.replace(line, "|" + line) + "e = 5\n"), line);
        }
        assertEquals("STAY", down("#xini 1\n\n" + group.replace("c =", "|c =") + "e = 5\n"));
        assertEquals("STAY", up("#xini 1\n\n" + group.replace("d =", "|d =") + "e = 5\n"));
    }

    @Test
    @DisplayName("a key does not pass a condition that holds a section")
    void sectionInCondition() {
        assertEquals("STAY", down("#xini 1\n\n|a = 1\n#if DEV\n[b]\nc = 3\n#endif\n"));
    }

    @Test
    @DisplayName("the header stays, and nothing passes it")
    void header() {
        assertEquals("STAY", down("|#xini 1\n#include \"a.xini\"\n#include \"b.xini\"\n\na = 1\n"));
        assertEquals("STAY", down("#xini 1\n|#include \"a.xini\"\n#include \"b.xini\"\n\na = 1\n"));
        assertEquals("STAY", down("; |note\n#xini 1\n\na = 1\n"));
        assertEquals("STAY", up("#xini 1\n\n|a = 1\n"));
        assertEquals("STAY", down("#xini 1.1\n//! Ab|out.\n\na = 1\nb = 2\n"));
    }

    @Test
    @DisplayName("two values of the same key keep their order, however the key is written")
    void sameKey() {
        assertEquals("STAY", down("|a = 1\na = 2\n"));
        assertEquals("STAY", down("|a.b = 1\n\"a\".b = 2\n"));
        assertEquals("STAY", down("#xini 1\n\n|a = 1\n#if DEV\na = 2\n#endif\n"));
        assertEquals("STAY", down("|[a]\nx = 1\n\n[a]\ny = 2\n"));
        assertEquals("STAY", down("|[a]\nb.c = 1\n\n[a.b]\nc = 2\n"));
        assertEquals("A = 2\na = 1\n", down("|a = 1\nA = 2\n"));
    }

    @Test
    @DisplayName("a definition stays, and nothing with one in it moves")
    void definitions() {
        assertEquals("STAY", down("#xini 1\n\na = 1\n|#define DEV\nb = 2\n"));
        assertEquals("STAY", down("#xini 1\n\n|a = 1\n#define DEV\nb = 2\n"));
        assertEquals("STAY", down("#xini 1\n\n|[a]\nx = 1\n#define DEV\ny = 1\n\n[b]\nz = 2\n"));
    }

    @Test
    @DisplayName("a region line passes keys, and nothing takes half a region along")
    void regions() {
        assertEquals("z = 0\na = 1\n#region r\nb = 2\n#endregion\n",
                down("z = 0\n|#region r\na = 1\nb = 2\n#endregion\n"));
        assertEquals("STAY", down("z = 0\n|#region r\n#endregion\n"));
        assertEquals("STAY", down("#xini 1\n\n[a]\n|#region r\nx = |1\ny = 1\n#endregion\n"));
        assertEquals("STAY", down("#xini 1\n\n|[a]\n#region r\nx = 1\n\n[b]\ny = 1\n#endregion\n"));
    }

    @Test
    @DisplayName("a directive does not become the last line of the header, which it could not leave again")
    void joinsHeader() {
        assertEquals("STAY", down("#xini 1\n\n|a = 1\n#error \"x\"\n"));
        assertEquals("STAY", up("#xini 1\n\na = 1\n|#warning \"x\"\n"));
        assertEquals("STAY", down("#xini 1\n\n|a = 1\n#if DEV\n#error \"x\"\n#endif\n"));
        assertEquals("STAY", up("#xini 1\n\na = 1\n|#if DEV\n#endif\n"));
        assertEquals("#xini 1\n\n#if DEV\nb = 2\n#endif\na = 1\n",
                down("#xini 1\n\n|a = 1\n#if DEV\nb = 2\n#endif\n"));
        assertEquals("#xini 1\n\na = 1\n#error \"x\"\nb = 2\n",
                down("#xini 1\n\na = 1\n|b = 2\n#error \"x\"\n"));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @DisplayName("beside errors the platform moves the line")
    @ValueSource(strings = {"|a = [1,\nb = 2\n", "a = 1\n|b = [2\n",
            "|a = \"x\nb = 2\n", "#xini 1.1\n\nscript {\n    |fn f() {\n        let x = 1;\n",
            "|a = 1\n]\nb = 2\n",
            "|a = \"\"\"\nb = 2\n", "#xini 1.1\n\nscript {\n    |let a = 1; /* x\n}\n"})
    void lines(final String text) {
        assertEquals("LINES", down(text));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @DisplayName("text that is not finished never throws")
    @ValueSource(strings = {"; only|", "\uFEFF|a = 1\nb = 2\n", "@noth|ing a = 1\nb = 2\n", "[|a\nx = 1\n", "|]\n",
            "a = ${ |if", "#xini 1\n\n#if |A\na = 1\n", "script {|", "|\"\"\"", "a = 1\n#endif|\n"})
    void unfinished(final String text) {
        assertNotNull(down(text));
        assertNotNull(up(text));
    }

    @Test
    @DisplayName("behind a byte order mark a key moves as anywhere else")
    void byteOrderMark() {
        assertEquals("STAY", up("\uFEFF|a = 1\nb = 2\n"));
    }

    @Test
    @DisplayName("a key with 100 nested brackets moves, and one with more than the parser reads is an error")
    void deep() {
        final String list = "a = " + "[".repeat(100) + "1" + "]".repeat(100) + "\n";

        assertEquals("b = 2\n" + list, down("|" + list + "b = 2\n"));
        assertEquals("LINES", down("|a = " + "[".repeat(5_000) + "1" + "]".repeat(5_000) + "\nb = 2\n"));
    }

    @Test
    @DisplayName("twice as many keys take less than four times as long")
    void time() {
        this.nanos(5_000);
        this.nanos(10_000);
        long small = Long.MAX_VALUE;
        long large = Long.MAX_VALUE;
        for (int round = 0; round < 5; round++) {
            small = Math.min(small, this.nanos(5_000));
            large = Math.min(large, this.nanos(10_000));
        }

        final String times = small + " ns, then " + large + " ns";
        assertTrue(large < 4 * small, times);
    }

    /**
     * Measures 200 moves in the middle of a file.
     *
     * @param keys number of keys in the file
     * @return the time without the parser
     */
    private long nanos(final int keys) {
        final StringBuilder text = new StringBuilder();
        for (int key = 0; key < keys; key++) {
            text.append("key").append(key).append(" = ").append(key).append('\n');
        }
        final PsiFile file = platform.file("a.xini", text.toString());
        final int caret = text.indexOf("key" + keys / 2 + " ");
        assertNotNull(file.findElementAt(caret));
        final long start = System.nanoTime();
        for (int move = 0; move < 200; move++) {
            XiniMove.plan(file, text, List.of(TextRange.from(caret, 0)), true);
        }
        return System.nanoTime() - start;
    }

    /**
     * Moves up.
     *
     * @param marked text with the caret or the selection
     * @return the text after the move, {@code STAY} or {@code LINES}
     */
    @NotNull
    private static String up(@NotNull final String marked) {
        return move(marked, false);
    }

    /**
     * Moves down.
     *
     * @param marked text with the caret or the selection
     * @return the text after the move, {@code STAY} or {@code LINES}
     */
    @NotNull
    private static String down(@NotNull final String marked) {
        return move(marked, true);
    }

    /**
     * Moves what is at the caret or in the selection.
     *
     * @param marked text with the caret or the selection
     * @param down whether to move down
     * @return the text after the move, {@code STAY} or {@code LINES}
     */
    @NotNull
    private static String move(@NotNull final String marked, final boolean down) {
        final String text = marked.replace("|", "");
        final int start = marked.indexOf('|');
        final int last = marked.lastIndexOf('|');
        final PsiFile file = platform.file("a.xini", text);
        final TextRange selection = new TextRange(start, last == start ? start : last - 1);
        return switch (XiniMove.plan(file, text, List.of(selection), down)) {
            case XiniMove.Swap swap -> Moves.apply(text, swap);
            case XiniMove.Stay _ -> "STAY";
            case XiniMove.Lines _ -> "LINES";
        };
    }
}
