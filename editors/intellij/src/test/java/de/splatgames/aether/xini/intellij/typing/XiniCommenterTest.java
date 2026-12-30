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

import com.intellij.openapi.actionSystem.IdeActions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests the actions that comment lines and selections.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("Commenting")
class XiniCommenterTest extends EditorTest {

    /**
     * A file with a script that has a function with parameters on lines of their own.
     */
    private static final String FUNCTION = """
            fn f(
              a: int
            ) -> int {
              a
            }
            """;

    @ParameterizedTest
    @DisplayName("a line writes the characters its place needs, and a second time takes them away")
    @CsvSource(quoteCharacter = '\0', commentCharacter = '%', textBlock = """
            port = 80^                       , 0, ; port = 80^
            ^  port = 80^                    , 1, ^;   port = 80^
            k = ${^  1^}^                    , 1, k = ${^//   1^}^
            k = ${^  1^}^                    , 2, k = ${^  1^// }^
            k = ${^  1^}^                    , 0, ; k = ${^  1^}^
            script {^  let a = 1^}^          , 1, script {^//   let a = 1^}^
            check a = (^  self.b^)^          , 1, check a = (^//   self.b^)^
            k = [^  1^]^                     , 1, k = [^;   1^]^
            k = [^  ${ 1 }^]^                , 1, k = [^;   ${ 1 }^]^
            unit u {^  a = 1^}^              , 1, unit u {^;   a = 1^}^
            #if DEV^k = 1^#end^              , 0, ; #if DEV^k = 1^#end^
            /// text^k = 1^                  , 0, ; /// text^k = 1^
            k = ${^/// text^1^}^             , 1, k = ${^// /// text^1^}^
            k = 1^^j = 2^                    , 1, k = 1^; ^j = 2^
            k = ${^^1}^                      , 1, k = ${^// ^1}^
            """)
    void aLine(final String before, final int line, final String after) {
        final String text = before.replace('^', '\n');
        this.open("a.xini", text);
        this.commentLines(line, line);
        assertEquals(after.replace('^', '\n'), this.text());
        this.commentLines(line, line);
        assertEquals(text, this.text());
    }

    @Test
    @DisplayName("a line of a parameter list and the end of a function belong to the script")
    void linesOfAFunction() {
        this.open("a.xini", FUNCTION);
        this.commentLines(1, 4);
        assertEquals("fn f(\n//   a: int\n// ) -> int {\n//   a\n// }\n", this.text());
    }

    @Test
    @DisplayName("a whole function gets the characters for data on every line")
    void aWholeFunction() {
        this.open("a.xini", FUNCTION);
        this.commentLines(0, 4);
        assertEquals("; fn f(\n;   a: int\n; ) -> int {\n;   a\n; }\n", this.text());
        this.commentLines(0, 4);
        assertEquals(FUNCTION, this.text());
    }

    @Test
    @DisplayName("a selection from a script into data goes by its first line")
    void fromAScriptIntoData() {
        this.open("a.xini", "k = ${\n  1\n}\nj = 2\n");
        this.commentLines(1, 3);
        assertEquals("k = ${\n//   1\n// }\n// j = 2\n", this.text());
    }

    @ParameterizedTest
    @DisplayName("takes away each kind of line comment, with and without a blank")
    @ValueSource(strings = {"; k = 1\n", ";k = 1\n", "# k = 1\n", "#k = 1\n"})
    void uncomments(final String before) {
        this.open("a.xini", before);
        this.commentLines(0, 0);
        assertEquals("k = 1\n", this.text());
    }

    @ParameterizedTest
    @DisplayName("leaves the lines of a text block alone")
    @CsvSource(quoteCharacter = '\0', textBlock = """
            k = ""\"^    a^^    ""\"^j = 1^            , 1, 3, k = ""\"^    a^^    ""\"^j = 1^
            k = ""\"^    a^    ""\"^j = 1^             , 1, 3, k = ""\"^    a^    ""\"^; j = 1^
            k = ""\"^    ; a^    ""\"^                 , 1, 1, k = ""\"^    ; a^    ""\"^
            k = '''^a^'''^                             , 1, 2, k = '''^a^'''^
            k = ${ ""\"^\\\\{a}^""\" }^                , 1, 2, k = ${ ""\"^\\\\{a}^""\" }^
            """)
    void aTextBlock(final String before, final int first, final int last, final String after) {
        final String text = before.replace('^', '\n').replace("\\\\", "\\");
        this.open("a.xini", text);
        this.commentLines(first, last);
        assertEquals(after.replace('^', '\n').replace("\\\\", "\\"), this.text());
        this.commentLines(first, last);
        assertEquals(text, this.text());
    }

    @Test
    @DisplayName("two carets each get what their place needs, and one undo takes both back")
    void twoCarets() {
        this.open("a.xini", "k = 1|\nj = ${\n  1|\n}\n");
        this.perform(IdeActions.ACTION_COMMENT_LINE);
        assertEquals("; k = 1\nj = ${\n//   1\n}\n", this.text());
        this.undo();
        assertEquals("k = 1\nj = ${\n  1\n}\n", this.text());
    }

    @Test
    @DisplayName("the last line of a script without its end belongs to the script, and an empty file stays empty")
    void anUnfinishedScript() {
        this.open("a.xini", "k = ${\n  1\n");
        this.commentLines(2, 2);
        assertEquals("k = ${\n  1\n// ", this.text());
        this.open("b.xini", "");
        this.commentLines(0, 0);
        assertEquals("", this.text());
    }

    @Test
    @DisplayName("a selection in a script becomes a block comment, and a second time it does not")
    void aBlockComment() {
        this.open("a.xini", "k = ${ <selection>a + b</selection> }\n");
        this.perform(IdeActions.ACTION_COMMENT_BLOCK);
        assertEquals("k = ${ /*a + b*/ }\n", this.text());
        this.perform(IdeActions.ACTION_COMMENT_BLOCK);
        assertEquals("k = ${ a + b }\n", this.text());
    }

    @Test
    @DisplayName("a block comment around the caret goes, and around another one it nests")
    void nestedBlockComments() {
        this.open("a.xini", "k = ${ /* a| */ 1 }\n");
        this.perform(IdeActions.ACTION_COMMENT_BLOCK);
        assertEquals("k = ${  a  1 }\n", this.text());
        this.open("b.xini", "k = ${ <selection>/*a*/ + /*b*/</selection> 1 }\n");
        this.perform(IdeActions.ACTION_COMMENT_BLOCK);
        assertEquals("k = ${ /*/*a*/ + /*b*/*/ 1 }\n", this.text());
    }

    @ParameterizedTest
    @DisplayName("no block comment in data, in a string and across the end of a script")
    @ValueSource(strings = {"k = <selection>a</selection>\n", "|k = 1\n", "k = ${ \"a<selection>b</selection>\" }\n",
            "k = ${ <selection>1 }\nj = 2</selection>\n", "k = [<selection>1, ${ 2 }</selection>]\n"})
    void noBlockComment(final String text) {
        this.open("a.xini", text);
        final String before = this.text();
        this.perform(IdeActions.ACTION_COMMENT_BLOCK);
        assertEquals(before, this.text());
    }

    @Test
    @DisplayName("lines inside a block comment get their slashes and lose them again")
    void insideABlockComment() {
        final String text = "k = ${\n  /* a\n  b\n  */ 1\n}\n";
        this.open("a.xini", text);
        this.commentLines(2, 2);
        assertEquals("k = ${\n  /* a\n//   b\n  */ 1\n}\n", this.text());
        this.commentLines(2, 2);
        assertEquals(text, this.text());
        this.commentLines(1, 3);
        this.commentLines(1, 3);
        assertEquals(text, this.text());
    }

    /**
     * Comments some lines, or takes their comments away.
     *
     * @param first number of the first line
     * @param last number of the last line
     */
    private void commentLines(final int first, final int last) {
        this.run(() -> {
            final int start = this.editor().getDocument().getLineStartOffset(first);
            this.editor().getCaretModel().moveToOffset(start);
            this.editor().getSelectionModel().setSelection(start, first == last ? start
                    : this.editor().getDocument().getLineEndOffset(last));
        });
        this.perform(IdeActions.ACTION_COMMENT_LINE);
    }
}
