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

package de.splatgames.aether.xini.intellij.overrides;

import com.intellij.codeInspection.ProblemHighlightType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import javax.swing.JEditorPane;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies which problems get the look of an unknown symbol and how the texts of problems are shown.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The look of a problem")
class XiniProblemsTest {

    /**
     * Start of a name in a tooltip.
     */
    @NotNull
    private static final String NAME = "<tt>";

    /**
     * Start of a line below the sentence about the marked place.
     */
    @NotNull
    private static final String LINE = "<div style=\"margin-top: 6px; color: #808080\">";

    /**
     * End of a tooltip with the code of the problem.
     */
    @NotNull
    private static final String CODE =
            "<div style=\"margin-top: 6px; font-size: small; color: #808080\">%s</div></html>";

    @ParameterizedTest
    @ValueSource(strings = {"XINI0240", "XINI1100", "XINI1112", "XINI1129", "XINI1132", "XINI1133",
            "XINI1300", "XINI1403",
            "XINI1721", "XINI2116", "XINI2201", "XINI2202", "XINI2204", "XINI2209", "XINI2210", "XINI2211", "XINI2212",
            "XINI2501", "XINI2513", "XINI2611", "XINI2614", "XINI2616", "XINI2619"})
    @DisplayName("is that of an unknown symbol for a name that leads nowhere")
    void unknownNames(@NotNull final String code) {
        assertEquals(ProblemHighlightType.LIKE_UNKNOWN_SYMBOL, XiniProblems.look(code, "cannot find it"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"XINI0100", "XINI1200", "XINI1605", "XINI1727", "XINI2208", "XINI2301", "XINI2801",
            "XINI7202", "XINI7204"})
    @DisplayName("is the usual one of the severity for every other problem")
    void otherProblems(@NotNull final String code) {
        assertNull(XiniProblems.look(code, "struct `P` has no field `z`"));
    }

    @Test
    @DisplayName("is the usual one for a problem without a code")
    void withoutCode() {
        assertNull(XiniProblems.look(null, "cannot find it"));
    }

    @Test
    @DisplayName("tells a field that does not exist from one that is missing or written twice")
    void fields() {
        assertEquals(ProblemHighlightType.LIKE_UNKNOWN_SYMBOL,
                XiniProblems.look("XINI2310", "struct `P` has no field `z`"));
        assertNull(XiniProblems.look("XINI2310", "struct `P` needs field `x`"));
        assertNull(XiniProblems.look("XINI2310", "struct `P` repeats field `x`"));
    }

    @Test
    @DisplayName("needs nothing of a problem that newer versions of the IDE changed")
    void readsWhatEveryVersionHas() throws IOException {
        final Set<String> used = new TreeSet<>();
        final String name = "XiniOverridesServer$Problems.class";
        try (InputStream file = Objects.requireNonNull(XiniOverridesServer.class.getResourceAsStream(name), name)) {
            ClassFile.of().parse(file.readAllBytes()).constantPool().forEach(entry -> {
                if (entry instanceof MemberRefEntry member
                        && member.owner().asInternalName().equals("org/eclipse/lsp4j/Diagnostic")) {
                    used.add(member.name().stringValue() + member.type().stringValue());
                }
            });
        }
        // since LSP4J 1.0 getMessage() returns a text or marked-up content, and a call of the old method fails
        assertEquals(Set.of("getCode()Lorg/eclipse/lsp4j/jsonrpc/messages/Either;"), used);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '#', value = {
            "`x` is not defined | 'x' is not defined",
            "expected `int`, but this is `string` | Expected 'int', but this is 'string'",
            "`=` or `:` is missing after `port` | '=' or ':' is missing after 'port'",
            "one ` alone stays | One ` alone stays",
            "`8080 ` is a string, but `k` needs `int` | '8080 ' is a string, but 'k' needs 'int'",
            "`a`\u2060b` is a string, but `k` needs `int` | 'a`b' is a string, but 'k' needs 'int'",
            "`a `\u2060 b` is a string, but `k` needs `int` | 'a ` b' is a string, but 'k' needs 'int'",
            "``\u2060` is a string, but `k` needs `int` | '`' is a string, but 'k' needs 'int'",
            "a < b & c | A < b & c"})
    @DisplayName("starts with a capital and has its names in single quotes where only text is possible")
    void message(@NotNull final String text, @NotNull final String shown) {
        assertEquals(shown, XiniProblems.message(null, text));
    }

    @Test
    @DisplayName("shows a value of many backquotes")
    void manyBackquotes() {
        assertEquals("'" + "`".repeat(20_000) + "' is a string",
                XiniProblems.message(null, "`" + "`\u2060".repeat(20_000) + "` is a string"));
        assertEquals("<html>" + NAME + "`".repeat(20_000) + "</tt> is a string</html>",
                tooltip(null, "`" + "`\u2060".repeat(20_000) + "` is a string"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"a  b", "a   b", "a    b", " a", "a ", "a   ", "  a  ", "   a    ", " ", "  ", "a b"})
    @DisplayName("shows every blank of a value")
    void blanks(@NotNull final String value) throws Exception {
        final JEditorPane pane = pane(tooltip(null, "`" + value + "` is a string"));
        final String shown = pane.getDocument().getText(0, pane.getDocument().getLength());
        assertEquals(value + " is a string", shown.substring(shown.indexOf('\n') + 1).replace('\u00A0', ' '));
    }

    @Test
    @DisplayName("breaks the line inside a long row of blanks")
    void longRowOfBlanks() throws Exception {
        final JEditorPane pane = pane(tooltip(null, "`a" + " ".repeat(200) + "b` is a string"));
        pane.setSize(500, 10_000);
        final int length = pane.getDocument().getLength();
        for (int index = 0; index < length; index++) {
            final Rectangle2D place = pane.modelToView2D(index);
            assertTrue(place.getMaxX() <= 500, () -> "outside: " + place);
        }
    }

    @Test
    @DisplayName("keeps the signs behind a name from right to left at their place")
    void rightToLeft() throws Exception {
        final JEditorPane pane = pane(tooltip(null, "`\u05D0\u05D1`, `\u05D2\u05D3`"));
        final String shown = pane.getDocument().getText(0, pane.getDocument().getLength());
        final double first = pane.modelToView2D(shown.indexOf('\u05D1')).getX();
        final double comma = pane.modelToView2D(shown.indexOf(',')).getX();
        final double second = pane.modelToView2D(shown.indexOf('\u05D3')).getX();
        assertTrue(first < comma && comma < second, () -> first + " " + comma + " " + second);
    }

    @Test
    @DisplayName("keeps no mark of the server in any line")
    void marks() {
        final String text = """
                key `a`\u2060b` is set twice
                help: write `x`\u2060` in front of it
                note: a value ends at `\u2060
                file:///w/base.xini:3:1: `a`\u2060b` is set here""";
        assertEquals("""
                Key 'a`b' is set twice
                Write 'x`' in front of it
                A value ends at `
                'a`b' is set here: base.xini:3""", XiniProblems.message("XINI0100", text));
        assertFalse(tooltip("XINI0100", text).contains("\u2060"));
    }

    @Test
    @DisplayName("has its help and its second places as sentences of their own")
    void messageWithLines() {
        assertEquals("""
                Key 'a' is set twice
                Write 'override' in front of it
                The last one counts
                First set here: base.xini:3""", XiniProblems.message("XINI0100", """
                key `a` is set twice
                help: write `override` in front of it
                note: the last one counts
                file:///w/base.xini:3:1: first set here"""));
    }

    @Test
    @DisplayName("leaves a suggestion out only where a quick fix always offers it")
    void suggestion() {
        assertEquals("'cuont' is not defined",
                XiniProblems.message("XINI2201", "`cuont` is not defined\nhelp: did you mean `count`?"));
        assertEquals("'fsat' is a string\nDid you mean 'Fast'?",
                XiniProblems.message("XINI1112", "`fsat` is a string\nhelp: did you mean `Fast`?"));
        assertEquals("<html>" + NAME + "cuont</tt> is not defined" + CODE.formatted("XINI2201"),
                tooltip("XINI2201", "`cuont` is not defined\nhelp: did you mean `count`?"));
    }

    @Test
    @DisplayName("shows names in the font of the editor and the code of the problem at the end")
    void tooltip() {
        assertEquals("<html>Variable " + NAME + "a&lt;b</tt> is never used" + LINE + "Remove it &amp; go on</div>"
                + CODE.formatted("XINI2801"),
                tooltip("XINI2801", "variable `a<b` is never used\nhelp: remove it & go on"));
        assertEquals("<html>Something is wrong</html>", tooltip(null, "something is wrong"));
    }

    @Test
    @DisplayName("links to its second places and names one that cannot be opened")
    void links() {
        assertEquals("<html>Key " + NAME + "a</tt> is set twice" + LINE + "First set here: "
                + "<a href=\"#navigation//w/base.xini:12\">base.xini:3</a></div>" + CODE.formatted("XINI0100"),
                tooltip("XINI0100", "key `a` is set twice\nfile:///w/base.xini:3:1: first set here"));
        assertEquals("<html>Key " + NAME + "a</tt> is set twice" + LINE
                + "First set here: base 1.xini:3</div>"
                + CODE.formatted("XINI0100"),
                tooltip("XINI0100", "key `a` is set twice\nuntitled:/w/base%201.xini:3:1: first set here"));
    }

    @Test
    @DisplayName("links to a file on every system, whose path begins with a slash, a drive or a share")
    void linkTargets() {
        assertEquals("<html>One" + LINE + "Two: <a href=\"#navigation/C:/w/a.xini:1\">a.xini:1</a></div></html>",
                XiniProblems.tooltip(null, "one\nfile:///C:/w/a.xini:1:2: two", "#808080",
                        (address, line, character) -> "C:/w/a.xini:1"));
        assertEquals("<html>One" + LINE + "Two: "
                + "<a href=\"#navigation///wsl.localhost/w/a.xini:1\">a.xini:1</a></div></html>",
                XiniProblems.tooltip(null, "one\nfile://wsl.localhost/w/a.xini:1:2: two", "#808080",
                        (address, line, character) -> "//wsl.localhost/w/a.xini:1"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '#', value = {
            "XINI2301 | expected `int`, but this is `string` | @int</tt> | @string</tt>",
            "XINI2301 | expected `int`, but this has no value | @int</tt> | no value",
            "XINI2301 | expected no value, but this is `int` | no value | @int</tt>",
            "XINI2313 | expected `boolean`, but this is `int` | @boolean</tt> | @int</tt>",
            "XINI1102 | `eighty` is a string, but `server.port` needs `int` | @int</tt> | @string</tt>",
            "XINI1102 | `5` is an integer, but `a` needs `List<int>` | @List&lt;int&gt;</tt> | @integer</tt>",
            "XINI1102 | `5s` is of type `duration`, but `a` needs `int` | @int</tt> | @duration</tt>"})
    @DisplayName("is a table of the two types when a value has the wrong one")
    void mismatch(@NotNull final String code, @NotNull final String text, @NotNull final String required,
                  @NotNull final String provided) {
        assertEquals("<html><table cellspacing=\"0\" cellpadding=\"0\"><tr>"
                + "<td style=\"padding: 0px 16px 8px 0px; color: #808080\">Required type:</td>"
                + "<td style=\"padding: 0px 0px 8px 0px\">" + required.replace("@", NAME) + "</td></tr>"
                + "<tr><td style=\"padding: 0px 16px 0px 0px; color: #808080\">Provided:</td>"
                + "<td style=\"padding: 0px 0px 0px 0px\">" + provided.replace("@", NAME) + "</td></tr></table>"
                + CODE.formatted(code), tooltip(code, text));
    }

    @Test
    @DisplayName("is the sentence itself for a mismatch in other words")
    void otherMismatch() {
        assertEquals("<html>This is wrong" + CODE.formatted("XINI2301"), tooltip("XINI2301", "this is wrong"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '#', value = {
            "XINI1102 | `ja` is a string, but `open` needs `bool` | Required;Provided;XINI1102 | 8;6",
            "XINI1102 | `ja` is a string, but `open` needs `bool`~help: write `true` or `false` "
                    + "| Required;Provided;Write;XINI1102 | 8;6;6",
            "XINI2801 | variable `a` is never used | Variable;XINI2801 | 6",
            "XINI2801 | variable `a` is never used~help: remove it | Variable;Remove;XINI2801 | 6;6",
            "XINI0100 | key `a` is set twice~note: the last one counts~file:///w/base.xini:3:1: first set here "
                    + "| Key;The last;First;XINI0100 | 6;6;6",
            "XINI0100 | `a` is set twice~note: one two three four five six seven eight nine ten eleven twelve "
                    + "thirteen fourteen fifteen sixteen seventeen eighteen nineteen~help: remove it "
                    + "| a is;One;Remove;XINI0100 | 6;6;6",
            " | one~help: two | One;Two | 6"})
    @DisplayName("begins every line at the same left edge and has the same gap above each further line")
    void layout(@Nullable final String code, @NotNull final String text, @NotNull final String starts,
                @NotNull final String gaps) throws Exception {
        final JEditorPane pane = pane(tooltip(code, text.replace('~', '\n')));
        final String shown = pane.getDocument().getText(0, pane.getDocument().getLength());
        final List<Integer> edges = new ArrayList<>();
        final StringJoiner between = new StringJoiner(";");
        double bottom = -1;
        for (final String start : starts.split(";")) {
            final int offset = shown.indexOf(start);
            final Rectangle2D line = pane.modelToView2D(offset);
            edges.add((int) line.getX());
            if (bottom >= 0) {
                between.add(String.valueOf((int) (line.getY() - bottom)));
            }
            final int next = shown.indexOf('\n', offset);
            bottom = pane.modelToView2D(next < 0 ? shown.length() - 1 : next - 1).getMaxY();
        }
        assertEquals(1, Set.copyOf(edges).size(), () -> "left edges " + edges);
        assertEquals(gaps, between.toString());
    }

    /**
     * Lays out a tooltip as Swing does.
     *
     * @param html the tooltip
     * @return the pane that shows it
     */
    @NotNull
    private static JEditorPane pane(@NotNull final String html) {
        final JEditorPane pane = new JEditorPane();
        // Without this, Swing makes each px of a style 1.3 pixels.
        pane.putClientProperty(JEditorPane.W3C_LENGTH_UNITS, true);
        pane.setContentType("text/html");
        pane.setText(html);
        pane.setSize(300, 1_000);
        return pane;
    }

    /**
     * Returns the tooltip of a problem with a fixed grey and one file that can be opened.
     *
     * @param code code of the problem, or {@code null}
     * @param text message of the problem
     * @return the tooltip
     */
    @NotNull
    private static String tooltip(@Nullable final String code, @NotNull final String text) {
        return XiniProblems.tooltip(code, text, "#808080", (address, line, character) ->
                address.equals("file:///w/base.xini") && line == 3 && character == 1 ? "/w/base.xini:12" : null);
    }
}
