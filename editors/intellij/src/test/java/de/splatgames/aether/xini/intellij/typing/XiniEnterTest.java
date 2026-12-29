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

import com.intellij.application.options.CodeStyle;
import com.intellij.codeInsight.CodeInsightSettings;
import com.intellij.psi.codeStyle.CommonCodeStyleSettings;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests the Enter key.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("Enter")
class XiniEnterTest extends EditorTest {

    @ParameterizedTest
    @DisplayName("puts the caret one level deeper between two brackets")
    @CsvSource(quoteCharacter = '\0', textBlock = """
            ${, }
            [ , ]
            { , }
            """)
    void betweenBrackets(final String open, final String close) {
        final String key = open.equals("{") ? "unit u " : "k = ";
        assertEquals(key + open + "\n    |\n" + close + "\n", this.typed(key + open + "|" + close + "\n", "\n"));
        assertEquals("  " + key + open + " \n      |\n  " + close + "\n",
                this.typed("  " + key + open + " | " + close + "\n", "\n"));
    }

    @Test
    @DisplayName("indents nested brackets by their own line")
    void nestedBrackets() {
        assertEquals("k = [\n    [\n        |\n    ]\n]\n", this.typed("k = [\n    [|]\n]\n", "\n"));
        assertEquals("k = ${\n    f(\n        |\n    )\n}\n", this.typed("k = ${\n    f(|)\n}\n", "\n"));
    }

    @Test
    @DisplayName("goes deeper behind an open bracket and adds no closing one")
    void behindAnOpenBracket() {
        assertEquals("k = [\n    |", this.typed("k = [|", "\n"));
        assertEquals("k = [ ; note\n    |\n]\n", this.typed("k = [ ; note|\n]\n", "\n"));
        assertEquals("k = [\n    |1]\n", this.typed("k = [|1]\n", "\n"));
    }

    @Test
    @DisplayName("keeps the indentation of an element")
    void behindAnElement() {
        assertEquals("k = [\n  1,\n  |\n]\n", this.typed("k = [\n  1,|\n]\n", "\n"));
        assertEquals("k = [\n  1,\n  ; a\n  |\n]\n", this.typed("k = [\n  1,\n  ; a|\n]\n", "\n"));
    }

    @Test
    @DisplayName("returns to the first line of a block behind its closing bracket")
    void behindABlock() {
        assertEquals("fn f(a: int) -> int {\n  a\n}\n|", this.typed("fn f(a: int) -> int {\n  a\n}|", "\n"));
        assertEquals("  k = [\n    1]\n  |\n", this.typed("  k = [\n    1]|\n", "\n"));
    }

    @ParameterizedTest
    @DisplayName("adds no indentation behind a value, a section, a directive and an unfinished header")
    @ValueSource(strings = {"k = 1", "[a]", "#if DEV", "[", "k = foo(", "k = ${ 1 }", "k = \"{\""})
    void behindOtherLines(final String line) {
        assertEquals(line + "\n|\n", this.typed(line + "|\n", "\n"));
    }

    @Test
    @DisplayName("keeps the indentation of a continued value, and at the end of an INI value adds none")
    void continuedValue() {
        assertEquals("k = a\n  b\n  |\n", this.typed("k = a\n  b|\n", "\n"));
        this.open("a.ini", "k = {|\n");
        this.asXini("ini");
        this.press("\n");
        assertEquals("k = {\n|\n", this.shown());
    }

    @Test
    @DisplayName("begins a text block one level deeper and keeps the indentation of its lines")
    void inATextBlock() {
        assertEquals("  k = \"\"\"\n      |\n  \"\"\"\n", this.typed("  k = \"\"\"|\n  \"\"\"\n", "\n"));
        assertEquals("k = '''\n   a {\n   |\n  '''\n", this.typed("k = '''\n   a {|\n  '''\n", "\n"));
        assertEquals("k = ${ \"\"\"\n   \\{a}\n   |\n  \"\"\" }\n",
                this.typed("k = ${ \"\"\"\n   \\{a}|\n  \"\"\" }\n", "\n"));
    }

    @ParameterizedTest
    @DisplayName("continues a comment that it splits")
    @CsvSource(quoteCharacter = '\0', commentCharacter = '%', textBlock = """
            ; one | two;three , ; one ^; |two;three
            # one|two         , # one^# |two
            """)
    void splitsAComment(final String before, final String after) {
        assertEquals(after.replace('^', '\n') + "\n", this.typed(before + "\n", "\n"));
    }

    @Test
    @DisplayName("continues a comment in a script with the characters of the script")
    void splitsAScriptComment() {
        assertEquals("k = ${\n  // a;\n  // |b\n  1\n}\n", this.typed("k = ${\n  // a;| b\n  1\n}\n", "\n"));
    }

    @Test
    @DisplayName("is ordinary at the end of a comment and in front of one")
    void aroundAComment() {
        assertEquals("; one\n|\n", this.typed("; one|\n", "\n"));
        assertEquals("; one \n|\n", this.typed("; one |\n", "\n"));
        assertEquals("\n|; one\n", this.typed("|; one\n", "\n"));
        assertEquals("k = 1\n|; one\n", this.typed("k = 1 |; one\n", "\n").replace("1 \n", "1\n"));
    }

    @ParameterizedTest
    @DisplayName("continues documentation, and ends it on an empty line")
    @ValueSource(strings = {"///", "//!"})
    void documentation(final String prefix) {
        assertEquals(prefix + " a\n" + prefix + " |\n", this.typed(prefix + " a|\n", "\n"));
        this.press("\n");
        assertEquals(prefix + " a\n|\n", this.shown());
        assertEquals(prefix + " a\n" + prefix + " |b\n", this.typed(prefix + " a| b\n", "\n"));
    }

    @Test
    @DisplayName("continues a block comment with a star only below a line with a star")
    void blockComment() {
        assertEquals("k = ${\n  /* a\n  |\n  */ 1 }\n", this.typed("k = ${\n  /* a|\n  */ 1 }\n", "\n"));
        assertEquals("k = ${\n  /* a\n   * b\n   * |\n   */ 1 }\n",
                this.typed("k = ${\n  /* a\n   * b|\n   */ 1 }\n", "\n"));
    }

    @Test
    @DisplayName("replaces the selection")
    void replacesTheSelection() {
        assertEquals("k = [\n    |\n]\n", this.typed("k = [<selection>12|</selection>]\n", "\n"));
    }

    @Test
    @DisplayName("gives each of two carets its own result, and one undo takes both back")
    void twoCarets() {
        assertEquals("k = [\n    |\n]\nj = ${ 1 }\n|\n", this.typed("k = [|]\nj = ${ 1 }|\n", "\n"));
        this.undo();
        assertEquals("k = [|]\nj = ${ 1 }|\n", this.shown());
    }

    @Test
    @DisplayName("indents with tabs when the code style asks for them")
    void tabs() {
        this.open("a.xini", "\tk = [|]\n");
        this.run(() -> {
            final CommonCodeStyleSettings.IndentOptions options =
                    CodeStyle.getSettings(this.ide().getProject()).OTHER_INDENT_OPTIONS;
            options.USE_TAB_CHARACTER = true;
            try {
                this.ide().type("\n");
            } finally {
                options.USE_TAB_CHARACTER = false;
            }
        });
        assertEquals("\tk = [\n\t\t|\n\t]\n", this.shown());
    }

    @Test
    @DisplayName("only breaks the line when smart indentation is off")
    void followsTheSetting() {
        final CodeInsightSettings settings = CodeInsightSettings.getInstance();
        settings.SMART_INDENT_ON_ENTER = false;
        try {
            assertEquals("  k = [\n  |]\n", this.typed("  k = [|]\n", "\n"));
        } finally {
            settings.SMART_INDENT_ON_ENTER = true;
        }
    }

    @Test
    @DisplayName("returns to the line of the statement behind the closing quotes of a text block")
    void behindATextBlock() {
        assertEquals("k = \"\"\"\n    a\n    \"\"\"\n|\n",
                this.typed("k = \"\"\"\n    a\n    \"\"\"|\n", "\n"));
        assertEquals("k = ${\n  let a = \"\"\"\n      x\n      \"\"\"\n  |\n}\n",
                this.typed("k = ${\n  let a = \"\"\"\n      x\n      \"\"\"|\n}\n", "\n"));
        assertEquals("k = [\n  \"\"\"\n      a\n      \"\"\",\n  |\n]\n",
                this.typed("k = [\n  \"\"\"\n      a\n      \"\"\",|\n]\n", "\n"));
        assertEquals("k = ${\n  let a = \"\"\"\n      \\{b}\n      \"\"\" + c\n  |\n}\n",
                this.typed("k = ${\n  let a = \"\"\"\n      \\{b}\n      \"\"\" + c|\n}\n", "\n"));
    }
}
