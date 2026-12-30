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
import com.intellij.codeInsight.editorActions.SmartBackspaceMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests Backspace behind a bracket or a quote that was closed for the writer.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("Backspace")
class XiniBackspaceTest extends EditorTest {

    @ParameterizedTest
    @DisplayName("takes back a key together with what the key added, for every pair in every place")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '%', textBlock = """
            data            # `k = |`                                    # `[`
            data            # `k = |`                                    # `{`
            data            # `k = |`                                    # `${`
            data            # `k = |`                                    # `"`
            data            # `k = |`                                    # `'`
            header          # `|`                                        # `[`
            list            # `k = [| ]`                                 # `[`
            list            # `k = [| ]`                                 # `{`
            list            # `k = [1, |]`                               # `"`
            map             # `k = {a = |}`                              # `{`
            map             # `k = {a = |}`                              # `[`
            map             # `k = {a = |}`                              # `"`
            map             # `k = {a = |}`                              # `${`
            script          # `k = ${ | }`                               # `{`
            script          # `k = ${ | }`                               # `[`
            script          # `k = ${ f| }`                              # `(`
            script          # `k = ${ | }`                               # `"`
            script          # `k = ${ | }`                               # `'`
            script          # `k = ${\n  if a |\n}`                      # `{`
            script          # `fn f() -> int {\n  if a |\n}`             # `{`
            unit            # `unit u |`                                 # `{`
            string script   # `k = "a | b"`                              # `\\{`
            template        # `k = ${ "a \\{ | } b" }`                   # `[`
            template        # `k = ${ "a \\{ | } b" }`                   # `{`
            template        # `k = ${ "a \\{ f| } b" }`                  # `(`
            template        # `k = ${ "a \\{ | } b" }`                   # `"`
            text block      # `k = ${ \"\"\"\n  a |\n  \"\"\" }`         # `\\{`
            text block      # `k = ${ \"\"\"\n  \\{ | }\n  \"\"\" }`     # `[`
            text block      # `k = ${ \"\"\"\n  \\{ f| }\n  \"\"\" }`    # `(`
            text block      # `k = ${ \"\"\"\n  \\{ | }\n  \"\"\" }`     # `{`
            """)
    void takesBackTheKey(final String place, final String before, final String keys) {
        final String text = unescape(before) + "\n";
        this.open("a.xini", text);
        this.press(unescape(keys));
        this.press("\b".repeat(1));
        final String typed = unescape(keys);
        // Of two characters that opened together only the second is taken back.
        final String left = typed.length() > 1 ? text.replace("|", typed.substring(0, 1) + "|") : text;
        assertEquals(left, this.shown(), place);
    }

    @ParameterizedTest
    @DisplayName("removes the closing bracket of an empty pair that stands there already")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '%', textBlock = """
            `k = [|]`               # `k = |`
            `[|]`                   # `|`
            `k = {|}`               # `k = |`
            `k = ${|}`              # `k = $|`
            `k = ${ f(|) }`         # `k = ${ f| }`
            `k = ${ [|] }`          # `k = ${ | }`
            `k = ${ {|} }`          # `k = ${ | }`
            `k = ${ "\\{|}" }`      # `k = ${ "\\|" }`
            `k = [[|]]`             # `k = [|]`
            `k = {a = [|]}`         # `k = {a = |}`
            `k = ${ f((|)) }`       # `k = ${ f(|) }`
            """)
    void removesTheCloser(final String before, final String after) {
        assertEquals(unescape(after) + "\n", this.typed(unescape(before) + "\n", "\b"));
    }

    @ParameterizedTest
    @DisplayName("keeps a closing bracket that another opening one needs, as in Java")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '%', textBlock = """
            `k = [[|]`              # `k = [|]`
            `k = ${ f((|) }`        # `k = ${ f(|) }`
            `k = {a = {|}`          # `k = {a = |}`
            `k = ${ if a {|}`       # `k = ${ if a |}`
            `k = foo(|)`            # `k = foo|)`
            `k = "(|)"`             # `k = "|)"`
            `k = "\\{|}"`           # `k = "\\|}"`
            """)
    void keepsANeededCloser(final String before, final String after) {
        assertEquals(unescape(after) + "\n", this.typed(unescape(before) + "\n", "\b"));
    }

    @Test
    @DisplayName("removes the closing quotes of an empty text block that the third quote opened")
    void removesAnEmptyTextBlock() {
        assertEquals("k = \"\"|\n", this.typed("k = \"\"\"|\n    \"\"\"\n", "\b"));
        assertEquals("k = ''|\n", this.typed("k = '''|\n    '''\n", "\b"));
        assertEquals("k = |\n", this.typed("k = |\n", "\"\"\"\b\b\b"));
        assertEquals("k = ${\n  \"\"|\n}\n", this.typed("k = ${\n  |\n}\n", "\"\"\"\b"));
        assertEquals("k = \"\"|\n    a\n    \"\"\"\n", this.typed("k = \"\"\"|\n    a\n    \"\"\"\n", "\b"));
        assertEquals("k = \"\"|\nm = \"\"\"\n    b\n    \"\"\"\n",
                this.typed("k = \"\"\"|\nm = \"\"\"\n    b\n    \"\"\"\n", "\b"));
    }

    @Test
    @DisplayName("keeps the closing bracket when the setting for brackets is off")
    void followsTheSetting() {
        final CodeInsightSettings settings = CodeInsightSettings.getInstance();
        settings.AUTOINSERT_PAIR_BRACKET = false;
        try {
            assertEquals("k = |]\n", this.typed("k = [|]\n", "\b"));
        } finally {
            settings.AUTOINSERT_PAIR_BRACKET = true;
        }
    }

    @ParameterizedTest
    @DisplayName("joins a line with the one above, or goes back to the indentation of its statement first, as in Java")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '%', textBlock = """
            `script {^    fn f() -> int^    |{^    }^}`       # `script {^    fn f() -> int |{^    }^}`
            `fn f() -> int^|{^}`                              # `fn f() -> int |{^}`
            `fn f() -> int  ^|{^}`                            # `fn f() -> int |{^}`
            `script^    |{^}`                                 # `script^|{^}`
            `unit u^    |{^}`                                 # `unit u^|{^}`
            `fn f() -> int^        |{^}`                      # `fn f() -> int^|{^}`
            `fn f() -> int^    |    {^}`                      # `fn f() -> int^|{^}`
            `fn f(a: int,^     b: int)^        |{^}`          # `fn f(a: int,^     b: int)^|{^}`
            `fn f() {^    if a^        |{^    }^}`            # `fn f() {^    if a^    |{^    }^}`
            `fn f() {^    a;^        |b;^}`                   # `fn f() {^    a;^    |b;^}`
            `fn f() {^    a;^    |b;^}`                       # `fn f() {^    a; |b;^}`
            `fn f() {^  a;^   |b;^}`                          # `fn f() {^  a;^  |b;^}`
            `fn f() {^    a;^        |// b^}`                 # `fn f() {^    a;^    |// b^}`
            `fn f() {^    a;^    |// b^}`                     # `fn f() {^    a; |// b^}`
            `fn f() {^    a;^    |^}`                         # `fn f() {^    a;|^}`
            `fn f() {^    a;^        |^}`                     # `fn f() {^    a;^    |^}`
            `fn f() {^    a;^^    |b;^}`                      # `fn f() {^    a;^    |b;^}`
            `fn f() {^    |a;^}`                              # `fn f() { |a;^}`
            `fn f() {^    a;^    |}`                          # `fn f() {^    a;^|}`
            `fn f() {^    |^}`                                # `fn f() {|^}`
            `k = [^    1^    |]`                              # `k = [^    1^|]`
            `k = [^    |1^]`                                  # `k = [|1^]`
            `k = [^    1,^        |2^]`                       # `k = [^    1,^    |2^]`
            `k = [^    1,^    |2^]`                           # `k = [^    1, |2^]`
            `k = ${^    f(^        |1^    )^}`                # `k = ${^    f(|1^    )^}`
            `k = ${^    a^        |.b()^}`                    # `k = ${^    a|.b()^}`
            `k = ${^    a^    |.b()^}`                        # `k = ${^    a|.b()^}`
            `k = ${^    a^            |.b()^}`                # `k = ${^    a^        |.b()^}`
            """)
    void joinsLines(final String before, final String after) {
        assertEquals(after.replace('^', '\n') + "\n", this.typed(before.replace('^', '\n') + "\n", "\b"));
    }

    @Test
    @DisplayName("brings a brace back to the line of its function with two strokes, and undo takes back each of them")
    void bringsTheBraceBack() {
        final String moved = "script {\n    fn f(test: time) -> int\n        |{\n        1\n    }\n}\n";
        assertEquals("script {\n    fn f(test: time) -> int |{\n        1\n    }\n}\n", this.typed(moved, "\b\b"));
        this.undo();
        assertEquals(moved.replace("|", ""), this.text());
    }

    @Test
    @DisplayName("counts a tab with its width")
    void tabs() {
        assertEquals("\tk = ${\n\t\ta;\n\t\t|b\n\t}\n",
                this.typed("\tk = ${\n\t\ta;\n\t\t\t|b\n\t}\n", "\b"));
        assertEquals("fn f() {\n\ta; |b\n}\n", this.typed("fn f() {\n\ta;\n    |b\n}\n", "\b"));
    }

    @Test
    @DisplayName("joins at each of two carets")
    void twoCarets() {
        assertEquals("fn f() -> int |{\n}\nfn g() -> int |{\n}\n",
                this.typed("fn f() -> int\n|{\n}\nfn g() -> int\n|{\n}\n", "\b"));
        assertEquals("fn f() -> int\n|{\n}\nfn g() -> int\n|{\n}\n",
                this.typed("fn f() -> int\n    |{\n}\nfn g() -> int\n        |{\n}\n", "\b"));
    }

    @ParameterizedTest
    @DisplayName("removes one blank where the indentation is text or continues a value")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '%', textBlock = """
            `k = a^    |b`                           # `k = a^   |b`
            `k = '''^    a^        |b^    '''`       # `k = '''^    a^       |b^    '''`
            `/*^    a^        |b^*/`                 # `/*^    a^       |b^*/`
            `; a^    |; b`                           # `; a^   |; b`
            """)
    void guessesNothing(final String before, final String after) {
        assertEquals(after.replace('^', '\n') + "\n", this.typed(before.replace('^', '\n') + "\n", "\b"));
    }

    @ParameterizedTest
    @DisplayName("never joins a line with a line comment or a text, but removes one character at the indentation")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '%', textBlock = """
            `k = [^    1, ; one^        |2^]`          # `k = [^    1, ; one^    |2^]`
            `k = [^    1, ; one^    |2^]`              # `k = [^    1, ; one^   |2^]`
            `k = [^    1, ; one^|2^]`                  # `k = [^    1, ; one|2^]`
            `k = [ ; one^        |1^]`                 # `k = [ ; one^    |1^]`
            `k = [ ; one^    |1^]`                     # `k = [ ; one^   |1^]`
            `k = [^    1 ; one^    |]`                 # `k = [^    1 ; one^|]`
            `k = [^    1 ; one^|]`                     # `k = [^    1 ; one|]`
            `k = {a = [^    1 ; one^  |]}`             # `k = {a = [^    1 ; one^|]}`
            `fn f() // one^    |{^}`                   # `fn f() // one^|{^}`
            `fn f() // one^|{^}`                       # `fn f() // one|{^}`
            `fn f() {^    a; // b^    |let b = 1;^}`   # `fn f() {^    a; // b^   |let b = 1;^}`
            `unit u {^    base a ; b^    |c = 2 a^}`   # `unit u {^    base a ; b^   |c = 2 a^}`
            `script {^    /// b^    |fn f() { }^}`     # `script {^    /// b^   |fn f() { }^}`
            `script {^    /// b^        |fn f() { }^}` # `script {^    /// b^    |fn f() { }^}`
            `fn f() {^    a; // b^^    |c;^}`          # `fn f() {^    a; // b^    |c;^}`
            `fn f() {^    a; /* b */^    |c;^}`        # `fn f() {^    a; /* b */ |c;^}`
            `k = \"""^        |a^    \"""`             # `k = \"""^    |a^    \"""`
            `k = \"""^    |a^    \"""`                 # `k = \"""^   |a^    \"""`
            `k = \"""^    a^    |\"""`                 # `k = \"""^    a^   |\"""`
            `k = '''^    |a^    '''`                   # `k = '''^   |a^    '''`
            `k = '''^    |'''`                         # `k = '''^   |'''`
            """)
    void joinsNothingWithAComment(final String before, final String after) {
        assertEquals(after.replace('^', '\n') + "\n", this.typed(before.replace('^', '\n') + "\n", "\b"));
    }

    @ParameterizedTest
    @DisplayName("never joins a line with a mistake that reaches to the end of the line above, as # in a script")
    @CsvSource(delimiter = '~', quoteCharacter = '`', commentCharacter = '%', textBlock = """
            `fn f() {^    a; # b^    |c;^}`          ~ `fn f() {^    a; # b^   |c;^}`
            `fn f() {^    a; # b^        |c;^}`      ~ `fn f() {^    a; # b^    |c;^}`
            `fn f() {^    a; # b  ^    |c;^}`        ~ `fn f() {^    a; # b  ^   |c;^}`
            `script {^    # b^    |fn f() { }^}`     ~ `script {^    # b^   |fn f() { }^}`
            """)
    void joinsNothingWithAMistake(final String before, final String after) {
        assertEquals(after.replace('^', '\n') + "\n", this.typed(before.replace('^', '\n') + "\n", "\b"));
    }

    @ParameterizedTest
    @DisplayName("goes to the start of the line where nothing above can go on")
    @CsvSource(delimiter = '#', quoteCharacter = '`', commentCharacter = '%', textBlock = """
            `[a]^    |k = 1`                         # `[a]^|k = 1`
            `[a]^  |  k = 1`                         # `[a]^|k = 1`
            `[a]^    |`                              # `[a]^|`
            `["a b"]^    |k = 1`                     # `["a b"]^|k = 1`
            `[a] ; b^    |k = 1`                     # `[a] ; b^|k = 1`
            `[a]^; b^    |k = 1`                     # `[a]^; b^|k = 1`
            `[a]^|k = 1`                             # `[a]|k = 1`
            `k = 1^^    |l = 1`                      # `k = 1^^|l = 1`
            `k = 1^  ^    |l = 1`                    # `k = 1^  ^|l = 1`
            `k = 1^^    |[a]`                        # `k = 1^^|[a]`
            `k = 1^; b^    |2`                       # `k = 1^; b^   |2`
            """)
    void goesToTheStart(final String before, final String after) {
        assertEquals(after.replace('^', '\n') + "\n", this.typed(before.replace('^', '\n') + "\n", "\b"));
    }

    @Test
    @DisplayName("removes one blank in an INI file and when the smart mode of the key is off")
    void leavesIniAndTheSettingAlone() {
        this.open("a.ini", "k = {\n    |{\n");
        this.asXini("ini");
        this.press("\b");
        assertEquals("k = {\n   |{\n", this.shown());
        final CodeInsightSettings settings = CodeInsightSettings.getInstance();
        final SmartBackspaceMode mode = settings.getBackspaceMode();
        settings.setBackspaceMode(SmartBackspaceMode.OFF);
        try {
            assertEquals("fn f()\n   |{\n}\n", this.typed("fn f()\n    |{\n}\n", "\b"));
        } finally {
            settings.setBackspaceMode(mode);
        }
    }

    /**
     * Turns the line ends written as two characters into line ends.
     *
     * @param text text of a case
     * @return the text of the file
     */
    private static String unescape(final String text) {
        return text.replace("\\n", "\n").replace("\\\"", "\"").replace("\\\\", "\\");
    }
}
