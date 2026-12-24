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

import com.intellij.lang.ASTNode;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.lang.PlatformProject;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Verifies which comments belong together, and which belong to a declaration.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class XiniCommentsTest {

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

    @ParameterizedTest(name = "[{index}] {0}")
    @DisplayName("comments that touch a key belong to it, whatever they begin with")
    @ValueSource(strings = {"; one\n; two\n", "# one\n; two\n", "/// one\n", "; one\n  # two\n", "; one\r\n; two\r\n"})
    void touching(final String comments) {
        assertEquals(comments + "a = 1", declaration("#xini 1.1\n\nb = 2\n\n" + comments + "a = 1\n", "a = 1"));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @DisplayName("comments behind a blank line, behind code and for the whole file do not belong to the key below")
    @ValueSource(strings = {"; one\n\n", "; one\n \t\n", "b = 2 ; one\n", "//! one\n", "; one\r\n\r\n", ""})
    void apart(final String above) {
        assertEquals("a = 1", declaration("#xini 1.1\n\n" + above + "a = 1\n", "a = 1"));
    }

    @Test
    @DisplayName("a blank line ends the group of a key")
    void blankLine() {
        assertEquals("; two\na = 1", declaration("; one\n\n; two\na = 1\n", "a = 1"));
    }

    @Test
    @DisplayName("a comment above the first key of a file belongs to it, also behind a byte order mark")
    void firstKey() {
        assertEquals("; one\na = 1", declaration("; one\na = 1\n", "a = 1"));
        assertEquals("; one\na = 1", declaration("\uFEFF; one\na = 1\n", "a = 1"));
    }

    @Test
    @DisplayName("a comment between two sections belongs to the one below")
    void section() {
        assertEquals("; note\n[b]", declaration("[a]\nx = 1\n\n; note\n[b]\n", "[b]"));
    }

    @Test
    @DisplayName("a function takes its documentation, also as the first item of a script block")
    void function() {
        assertEquals("/// Doubles.\n    fn d(n: int) -> int { n * 2 }",
                declaration("#xini 1.1\n\nscript {\n    /// Doubles.\n    fn d(n: int) -> int { n * 2 }\n}\n",
                        "fn d(n: int) -> int { n * 2 }"));
    }

    @Test
    @DisplayName("a group is the same from each of its comments")
    void group() {
        final String text = "a = 1 ; behind\n; one\n; two\n\n; three\n";

        assertEquals("; one\n; two", group(text, "; one"));
        assertEquals("; one\n; two", group(text, "; two"));
        assertEquals("; three", group(text, "; three"));
        assertEquals("; behind", group(text, "; behind"));
    }

    @Test
    @DisplayName("the comments that document the file are a group of their own")
    void fileDocumentation() {
        final String text = "#xini 1.1\n//! one\n//! two\n; three\na = 1\n";

        assertEquals("//! one\n//! two", group(text, "//! two"));
        assertEquals("; three", group(text, "; three"));
    }

    /**
     * Returns a declaration with the comments that belong to it.
     *
     * @param text text of a file
     * @param start text the declaration starts with
     * @return the text from the first comment to the end of what was searched for
     */
    @NotNull
    private static String declaration(@NotNull final String text, @NotNull final String start) {
        final int offset = text.lastIndexOf(start);
        PsiElement element = leaf(text, offset);
        while (!XiniNodes.DECLARATIONS.contains(XiniNodes.kindOf(element.getNode()))
                || XiniNodes.kindOf(element.getNode()) == XiniKind.SCRIPT_BLOCK) {
            element = element.getParent();
        }
        return text.substring(XiniComments.startWithComments(element), offset + start.length());
    }

    /**
     * Returns the comments that belong together with one of them.
     *
     * @param text text of a file
     * @param comment text of the comment
     * @return the text of the group
     */
    @NotNull
    private static String group(@NotNull final String text, @NotNull final String comment) {
        final XiniComments.Run run = XiniComments.around(leaf(text, text.indexOf(comment)).getNode());
        final ASTNode last = run.last();
        return text.substring(run.first().getStartOffset(), last.getStartOffset() + last.getTextLength());
    }

    /**
     * Returns the leaf at an offset.
     *
     * @param text text of a file
     * @param offset offset in the text
     * @return the leaf
     */
    @NotNull
    private static PsiElement leaf(@NotNull final String text, final int offset) {
        final PsiFile file = platform.file("a.xini", text);
        final PsiElement leaf = file.findElementAt(offset);
        assertNotNull(leaf, "no leaf at " + offset);
        return leaf;
    }
}
