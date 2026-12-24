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

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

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
    private static final String NAME = "<span style=\"font-family: 'Editor Font'\">";

    /**
     * End of a tooltip with the code of the problem.
     */
    @NotNull
    private static final String CODE =
            "<div style=\"margin-top: 6px; font-size: small; color: #808080\">%s</div></html>";

    @ParameterizedTest
    @ValueSource(strings = {"XINI0240", "XINI1100", "XINI1112", "XINI1129", "XINI1132", "XINI1300", "XINI1403",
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
        assertEquals("<html>" + NAME + "`".repeat(20_000) + "</span> is a string</html>",
                tooltip(null, "`" + "`\u2060".repeat(20_000) + "` is a string"));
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
        assertEquals("<html>" + NAME + "cuont</span> is not defined" + CODE.formatted("XINI2201"),
                tooltip("XINI2201", "`cuont` is not defined\nhelp: did you mean `count`?"));
    }

    @Test
    @DisplayName("shows names in the font of the editor and the code of the problem at the end")
    void tooltip() {
        assertEquals("<html>Variable" + NAME + " a&lt;b</span> is never used<br>Remove it &amp; go on"
                + CODE.formatted("XINI2801"),
                tooltip("XINI2801", "variable `a<b` is never used\nhelp: remove it & go on"));
        assertEquals("<html>Something is wrong</html>", tooltip(null, "something is wrong"));
    }

    @Test
    @DisplayName("links to its second places and names one that cannot be opened")
    void links() {
        assertEquals("<html>Key" + NAME + " a</span> is set twice<br>First set here: "
                + "<a href=\"#navigation//w/base.xini:12\">base.xini:3</a>" + CODE.formatted("XINI0100"),
                tooltip("XINI0100", "key `a` is set twice\nfile:///w/base.xini:3:1: first set here"));
        assertEquals("<html>Key" + NAME + " a</span> is set twice<br>First set here: base 1.xini:3"
                + CODE.formatted("XINI0100"),
                tooltip("XINI0100", "key `a` is set twice\nuntitled:/w/base%201.xini:3:1: first set here"));
    }

    @Test
    @DisplayName("links to a file on every system, whose path begins with a slash, a drive or a share")
    void linkTargets() {
        assertEquals("<html>One<br>Two: <a href=\"#navigation/C:/w/a.xini:1\">a.xini:1</a></html>",
                XiniProblems.tooltip(null, "one\nfile:///C:/w/a.xini:1:2: two", "#808080", "Editor Font",
                        (address, line, character) -> "C:/w/a.xini:1"));
        assertEquals("<html>One<br>Two: <a href=\"#navigation///wsl.localhost/w/a.xini:1\">a.xini:1</a></html>",
                XiniProblems.tooltip(null, "one\nfile://wsl.localhost/w/a.xini:1:2: two", "#808080", "Editor Font",
                        (address, line, character) -> "//wsl.localhost/w/a.xini:1"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '#', value = {
            "XINI2301 | expected `int`, but this is `string` | @int</span> | @string</span>",
            "XINI2301 | expected `int`, but this has no value | @int</span> | no value",
            "XINI2301 | expected no value, but this is `int` | no value | @int</span>",
            "XINI2313 | expected `boolean`, but this is `int` | @boolean</span> | @int</span>",
            "XINI1102 | `eighty` is a string, but `server.port` needs `int` | @int</span> | @string</span>",
            "XINI1102 | `5` is an integer, but `a` needs `List<int>` | @List&lt;int&gt;</span> | @integer</span>",
            "XINI1102 | `5s` is of type `duration`, but `a` needs `int` | @int</span> | @duration</span>"})
    @DisplayName("is a table of the two types when a value has the wrong one")
    void mismatch(@NotNull final String code, @NotNull final String text, @NotNull final String required,
                  @NotNull final String provided) {
        assertEquals("<html><table><tr><td style=\"padding: 0px 16px 8px 4px; color: #808080\">Required type:</td>"
                + "<td style=\"padding: 0px 4px 8px 0px\">" + required.replace("@", NAME) + "</td></tr>"
                + "<tr><td style=\"padding: 0px 16px 0px 4px; color: #808080\">Provided:</td>"
                + "<td style=\"padding: 0px 4px 0px 0px\">" + provided.replace("@", NAME) + "</td></tr></table>"
                + CODE.formatted(code), tooltip(code, text));
    }

    @Test
    @DisplayName("is the sentence itself for a mismatch in other words")
    void otherMismatch() {
        assertEquals("<html>This is wrong" + CODE.formatted("XINI2301"), tooltip("XINI2301", "this is wrong"));
    }

    /**
     * Returns the tooltip of a problem with a fixed grey, a fixed font and one file that can be opened.
     *
     * @param code code of the problem, or {@code null}
     * @param text message of the problem
     * @return the tooltip
     */
    @NotNull
    private static String tooltip(@Nullable final String code, @NotNull final String text) {
        return XiniProblems.tooltip(code, text, "#808080", "Editor Font", (address, line, character) ->
                address.equals("file:///w/base.xini") && line == 3 && character == 1 ? "/w/base.xini:12" : null);
    }
}
