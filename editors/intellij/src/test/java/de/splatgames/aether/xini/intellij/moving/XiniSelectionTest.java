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
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.lang.PlatformProject;
import de.splatgames.aether.xini.intellij.lang.SampleFiles;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the steps in which a selection grows.
 *
 * <p>The steps are taken as the platform takes them: the smallest range of the elements around the caret that holds more
 * than the selection. The step to a single word is the platform's own and is missing here.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 2, unit = TimeUnit.MINUTES)
class XiniSelectionTest {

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
    @DisplayName("from a factor over the expression, the statement and the block to the function with its comment")
    void function() {
        final String function = "fn twice(n: int) -> int {\n        let x = n * 2;\n        x\n    }";
        final String text = "#xini 1.1\n\nscript {\n    /// Doubles.\n    " + function + "\n}\n";

        assertEquals(List.of(
                "n",
                "n * 2",
                "let x = n * 2;",
                "let x = n * 2;\n        x",
                "{\n        let x = n * 2;\n        x\n    }",
                function,
                "/// Doubles.\n    " + function,
                "{\n    /// Doubles.\n    " + function + "\n}",
                "script {\n    /// Doubles.\n    " + function + "\n}"),
                steps(text.replace("n * 2", "|n * 2")).subList(0, 9));
    }

    @Test
    @DisplayName("from an item over the items and the list to the key with its comment, the section and the file")
    void list() {
        assertEquals(List.of(
                "80",
                "80, 443",
                "[80, 443]",
                "ports = [80, 443]",
                "; Open ports.\nports = [80, 443]",
                "[net]\n; Open ports.\nports = [80, 443]",
                "; Network.\n[net]\n; Open ports.\nports = [80, 443]",
                "a = 1\n\n; Network.\n[net]\n; Open ports.\nports = [80, 443]\n"),
                steps("a = 1\n\n; Network.\n[net]\n; Open ports.\nports = [|80, 443]\n"));
    }

    @Test
    @DisplayName("from a string without its quotes to the string")
    void strings() {
        assertEquals(List.of("a b", "\"a b\"", "k = \"a b\""), steps("k = \"a |b\"\n").subList(0, 3));
        assertEquals(List.of("a b", "'a b'"), steps("k = 'a |b'\n").subList(0, 2));
        assertEquals("\na\n", steps("k = \"\"\"\n|a\n\"\"\"\n").getFirst());
    }

    @Test
    @DisplayName("a string without its last quote is one step")
    void openString() {
        assertEquals("\"a b", steps("k = \"a |b\n").getFirst());
    }

    @Test
    @DisplayName("from a comment to the comments around it")
    void comments() {
        assertEquals(List.of("; two", "; one\n; two\n; three"),
                steps("a = 1\n\n; one\n; t|wo\n; three\n\nb = 2\n").subList(0, 2));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @DisplayName("text that is not finished has steps up to the file")
    @ValueSource(strings = {"a = [1, |2\n", "[|a\n", "a = \"|", "script {\n fn |f( {\n", "@|nothing a = 1\n",
            "|", "; |only", "\uFEFF|a = 1\n", "a = ${ |if", "|]\n", "a = 1|"})
    void unfinished(final String text) {
        final String whole = text.replace("|", "");
        final List<String> steps = steps(text);

        assertEquals(whole, steps.isEmpty() ? "" : steps.getLast());
    }

    @Test
    @DisplayName("the steps of every element of every sample file hold each other and stay in the file")
    void nested() {
        for (final SampleFiles.Sample sample : SampleFiles.all()) {
            final PsiFile file = platform.file(sample.name(), sample.text());
            final int length = file.getTextLength();
            for (PsiElement element = file; element != null; element = following(element)) {
                TextRange inner = null;
                for (final TextRange range : XiniSelection.of(element)) {
                    final TextRange before = inner;
                    assertTrue(range.getEndOffset() <= length, () -> sample.path() + " " + range);
                    assertTrue(before == null || range.contains(before) && !range.equals(before),
                            () -> sample.path() + " " + before + " " + range);
                    inner = range;
                }
            }
        }
    }

    @Test
    @DisplayName("from inside 5,000 nested brackets each list is a step")
    void deep() {
        final int depth = 5_000;
        final String text = "a = " + "[".repeat(depth) + "1" + "]".repeat(depth) + "\n";
        final PsiFile file = platform.file("a.xini", text);
        TextRange largest = TextRange.EMPTY_RANGE;
        for (PsiElement element = file.findElementAt(text.indexOf('1')); element != null;
                element = element.getParent()) {
            for (final TextRange range : XiniSelection.of(element)) {
                largest = range.getLength() > largest.getLength() ? range : largest;
            }
        }

        assertEquals(new TextRange(0, text.length()), largest);
    }

    /**
     * Returns the element behind another one in the order of the text, parents first.
     *
     * @param element element of a file
     * @return the element, or {@code null} at the end
     */
    private static PsiElement following(@NotNull final PsiElement element) {
        if (element.getFirstChild() != null) {
            return element.getFirstChild();
        }
        PsiElement at = element;
        while (at != null && !(at instanceof PsiFile) && at.getNextSibling() == null) {
            at = at.getParent();
        }
        return at == null || at instanceof PsiFile ? null : at.getNextSibling();
    }

    /**
     * Returns what is selected after each step until nothing more is added.
     *
     * @param marked text of a file with the caret as {@code |}
     * @return the selected texts
     */
    @NotNull
    private static @Unmodifiable List<String> steps(@NotNull final String marked) {
        final int caret = marked.indexOf('|');
        final String text = marked.replace("|", "");
        final PsiFile file = platform.file("a.xini", text);
        final List<TextRange> ranges = new ArrayList<>();
        // Behind the last character the platform takes the element before the caret.
        final int offset = Math.max(0, Math.min(caret, text.length() - 1));
        for (PsiElement element = file.findElementAt(offset); element != null; element = element.getParent()) {
            ranges.addAll(XiniSelection.of(element));
        }
        final List<String> steps = new ArrayList<>();
        TextRange selected = TextRange.from(caret, 0);
        while (true) {
            TextRange smallest = null;
            for (final TextRange range : ranges) {
                if (range.contains(selected) && range.getLength() > selected.getLength()
                        && (smallest == null || range.getLength() < smallest.getLength())) {
                    smallest = range;
                }
            }
            if (smallest == null) {
                return List.copyOf(steps);
            }
            steps.add(smallest.substring(text));
            selected = smallest;
        }
    }
}
