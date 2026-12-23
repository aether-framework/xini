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

import com.intellij.codeInsight.CodeInsightSettings;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests the quotes one types.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("Typing a quote")
class XiniQuoteTest extends EditorTest {

    @ParameterizedTest
    @DisplayName("closes it, steps over the closing one, and the third opens a text block")
    @ValueSource(strings = {"\"", "'"})
    void goesOnToATextBlock(final String quote) {
        final String three = quote.repeat(3);
        assertEquals("k = " + quote + "|" + quote + "\n", this.typed("k = |\n", quote));
        this.press(quote);
        assertEquals("k = " + quote + quote + "|\n", this.shown());
        this.press(quote);
        assertEquals("k = " + three + "|\n    " + three + "\n", this.shown());
        this.press("\n");
        assertEquals("k = " + three + "\n    |\n    " + three + "\n", this.shown());
        this.press("a");
        assertEquals("k = " + three + "\n    a|\n    " + three + "\n", this.shown());
    }

    @Test
    @DisplayName("works the same in a script and at the end of the text")
    void worksInAScript() {
        assertEquals("k = ${ \"|\" }\n", this.typed("k = ${ | }\n", "\""));
        assertEquals("k = ${\n  \"\"\"|\n      \"\"\"\n}\n", this.typed("k = ${\n  |\n}\n", "\"\"\""));
        assertEquals("k = '|'", this.typed("k = |", "'"));
        assertEquals("k = \"\"\"|\n    \"\"\"", this.typed("k = |", "\"\"\""));
        assertEquals("k = [\"|\"]\n", this.typed("k = [|]\n", "\""));
    }

    @Test
    @DisplayName("closes a text block although another one follows")
    void seesTheNextBlock() {
        assertEquals("k = \"\"\"|\n    \"\"\"\nj = 1\nm = \"\"\"\n    b\n    \"\"\"\n",
                this.typed("k = |\nj = 1\nm = \"\"\"\n    b\n    \"\"\"\n", "\"\"\""));
        assertEquals("""
                k = ${
                  let a = ""\"|
                      ""\"
                  let b = ""\"
                    \\{a}
                    ""\"
                }
                """, this.typed("""
                k = ${
                  let a = |
                  let b = ""\"
                    \\{a}
                    ""\"
                }
                """, "\"\"\""));
    }

    @Test
    @DisplayName("adds nothing when the text block has its closing quotes")
    void keepsAClosedBlock() {
        assertEquals("k = \"\"\"|\n    a\n    \"\"\"\n", this.typed("k = \"\"|\n    a\n    \"\"\"\n", "\""));
        assertEquals("k = ${ \"\"\"|\n    \\{a}\n    \"\"\" }\n",
                this.typed("k = ${ \"\"|\n    \\{a}\n    \"\"\" }\n", "\""));
    }

    @Test
    @DisplayName("steps over each closing quote of a text block")
    void leavesABlock() {
        assertEquals("k = \"\"\"\n    a\n    \"\"\"|\n", this.typed("k = \"\"\"\n    a\n    |\"\"\"\n", "\"\"\""));
        assertEquals("k = ${ \"\"\"\n    \\{a}\n    \"\"\"| }\n",
                this.typed("k = ${ \"\"\"\n    \\{a}\n    |\"\"\" }\n", "\"\"\""));
        assertEquals("k = ${ \"\\{a}\"| }\n", this.typed("k = ${ \"\\{a}|\" }\n", "\""));
    }

    @Test
    @DisplayName("adds only the quote behind a letter, in a comment, in a text and behind a backslash")
    void addsOnlyTheQuote() {
        assertEquals("k = it'|\n", this.typed("k = it|\n", "'"));
        assertEquals("k = ${ a'| }\n", this.typed("k = ${ a| }\n", "'"));
        assertEquals("; '|\n", this.typed("; |\n", "'"));
        assertEquals("k = \"\"\"\n    a '|\n    \"\"\"\n", this.typed("k = \"\"\"\n    a |\n    \"\"\"\n", "'"));
        assertEquals("k = \"\\\"|\"\n", this.typed("k = \"\\|\"\n", "\""));
    }

    @Test
    @DisplayName("steps over the end of a raw string behind a backslash, which means nothing there")
    void knowsRawStrings() {
        assertEquals("k = 'C:\\'|\n", this.typed("k = 'C:\\|'\n", "'"));
    }

    @Test
    @DisplayName("adds nothing in an INI file")
    void leavesIniAlone() {
        this.open("a.ini", "k = |\n");
        this.asXini("ini");
        this.press("\"");
        assertEquals("k = \"|\n", this.shown());
    }

    @Test
    @DisplayName("is taken back by undo together with what it added")
    void undoes() {
        this.typed("k = |\n", "\"");
        this.undo();
        assertEquals("k = |\n", this.shown());
    }

    @Test
    @DisplayName("closes nothing when the setting for quotes is off")
    void followsTheSetting() {
        final CodeInsightSettings settings = CodeInsightSettings.getInstance();
        settings.AUTOINSERT_PAIR_QUOTE = false;
        try {
            assertEquals("k = \"\"\"|\n", this.typed("k = |\n", "\"\"\""));
        } finally {
            settings.AUTOINSERT_PAIR_QUOTE = true;
        }
    }

    @Test
    @DisplayName("closes a string typed inside the script of a string")
    void closesAStringInAString() {
        assertEquals("k = ${ \"a \\{ \"|\" } b\" }\n", this.typed("k = ${ \"a \\{ | } b\" }\n", "\""));
        assertEquals("k = ${ \"a \\{\"|\"}\" }\n", this.typed("k = ${ \"a \\{|}\" }\n", "\""));
        assertEquals("k = ${ \"a \\{ f(\"|\") }\" }\n", this.typed("k = ${ \"a \\{ f(|) }\" }\n", "\""));
        this.press("x\"");
        assertEquals("k = ${ \"a \\{ f(\"x\"|) }\" }\n", this.shown());
    }
}
