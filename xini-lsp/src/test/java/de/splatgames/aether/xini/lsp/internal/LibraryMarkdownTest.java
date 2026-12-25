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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.library.LibraryTexts;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Verifies the Markdown of the hovers and summaries of library declarations.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class LibraryMarkdownTest {

    /**
     * Address of the part the fixtures name as their source.
     */
    private static final ResourceId SOURCE = ResourceId.parse("xini:prelude/collections/list");

    @Test
    @DisplayName("a hover shows source, declaration, description, tags and version in this order")
    void fullHover() {
        final LibraryDoc doc = doc("""
                /// Returns the element at `i`, see [List::len].
                ///
                /// Cost: steps 1; allocation 0.
                ///
                /// ```
                /// first = ${ xs[List] } # [List]
                /// ```
                ///
                /// @param i the position, not `[List]`
                /// @param fallback the value of [Option::None]
                /// @return the element
                /// @trap XINI3004 when there is no such position
                /// @see List::len
                /// @see the list of [methods]
                """);

        assertThat(markdown("fn get(self, i: int) -> T", doc, 1, SOURCE)).isEqualTo("""
                xini:prelude › collections › list

                ```xini
                fn get(self, i: int) -> T
                ```

                ---

                Returns the element at `i`, see `List::len`.

                Cost: steps 1; allocation 0.

                ```xini
                first = ${ xs[List] } # [List]
                ```

                **Params:**

                - `i`: the position, not `[List]`
                - `fallback`: the value of `Option::None`

                **Returns:** the element

                **Traps:** `XINI3004` when there is no such position

                **See also:** `List::len`, `the list of [methods]`

                *Since XINI 1.1*""");
    }

    @Test
    @DisplayName("the names a comment refers to are found outside code")
    void referencesAreFoundOutsideCode() {
        final String text = """
                See [List::push] and `[List]`, \\[List] or [a b] and [List<T>].

                    [List] indented

                ```
                [List]
                @see List
                ```
                @return [min()]
                @see List::len
                @see the list
                """;

        assertThat(LibraryMarkdown.references(text)).extracting(range -> text.substring(range.start(), range.end()))
                .containsExactly("List::push", "List<T>", "min()", "List::len");
    }

    @Test
    @DisplayName("authors stand before the version, linked when they have an address, and their names are no Markdown")
    void authorsAreShown() {
        assertThat(markdown("x", doc("/// A.\n/// @author Ada *L* [List]\n"), 0, SOURCE)).isEqualTo("""
                xini:prelude › collections › list

                ```xini
                x
                ```

                ---

                A.

                **Author:** Ada \\*L\\* \\[List\\]

                *Since XINI 1.0*""");
        assertThat(markdown("x", doc("/// @author Ada\n/// @author 山田 <https://example.org/(a)>\n"), 1,
                SOURCE)).isEqualTo("""
                xini:prelude › collections › list

                ```xini
                x
                ```

                ---

                **Authors:** Ada, [山田](<https://example.org/(a)>)

                *Since XINI 1.1*""");
    }

    @Test
    @DisplayName("a web address or www in a name is not made a link by the viewer")
    void addressInNameIsNotLinked() {
        final String hover = markdown("x", doc("/// @author see https://a.example or www.a.example\n"), 0,
                SOURCE);

        assertThat(hover).contains("**Author:** see https\\://a.example or www\\.a.example");
        assertThat(hover).doesNotContain("https://").doesNotContain("www.");
    }

    @Test
    @DisplayName("tags are found outside code, with the lines below them")
    void tagsAreFound() {
        final String comment = "A @b.\n```\n@param in code\n```\n@author Ada\n  Lovelace\n"
                + "\n @since 1\n@Return no tag\n";

        assertThat(LibraryMarkdown.tags(comment)).extracting(LibraryMarkdown.Tag::name, LibraryMarkdown.Tag::text,
                tag -> comment.substring(tag.range().start(), tag.range().end())).containsExactly(
                tuple("author", "Ada Lovelace", "@author Ada"), tuple("since", "1 @Return no tag", "@since 1"));
    }

    @Test
    @DisplayName("a declaration without a doc comment shows its head, version and source")
    void hoverWithoutDocumentation() {
        assertThat(markdown("pub type Any;", doc(""), 0, SOURCE)).isEqualTo("""
                xini:prelude › collections › list

                ```xini
                pub type Any;
                ```

                *Since XINI 1.0*""");
    }

    @Test
    @DisplayName("the text of a fenced block and the language of a tagged one are kept")
    void fencedTextIsKept() {
        final LibraryDoc doc = doc("""
                /// ````text
                /// ```
                /// [List]
                /// ````
                /// [List] and [link](target) and [List][0] and [two words]
                """);

        assertThat(markdown("x", doc, 0, SOURCE)).isEqualTo("""
                xini:prelude › collections › list

                ```xini
                x
                ```

                ---

                ````text
                ```
                [List]
                ````
                `List` and [link](target) and [List][0] and [two words]

                *Since XINI 1.0*""");
    }

    @Test
    @DisplayName("calls, generic types, spans over lines, escapes and indented code are handled")
    void markdownCodeIsKept() {
        final LibraryDoc doc = doc("""
                /// See [min()], [fail()] and [List<T>].
                /// A ``[List] ` [List]`` and `a
                /// [List] b` and \\[List] stay.
                ///
                ///     [List] indented
                ///     [List]
                ///
                /// @see List<T>
                /// @see a `b` [c]
                """);

        assertThat(markdown("x", doc, 0, SOURCE)).isEqualTo("""
                xini:prelude › collections › list

                ```xini
                x
                ```

                ---

                See `min()`, `fail()` and `List<T>`.
                A ``[List] ` [List]`` and `a
                [List] b` and \\[List] stay.

                    [List] indented
                    [List]

                **See also:** `List<T>`, ``a `b` [c]``

                *Since XINI 1.0*""");
    }

    @Test
    @DisplayName("no text of the library keeps a name in square brackets outside code")
    void libraryTextsHaveNoRawNames() {
        final Pattern raw = Pattern.compile("\\[[A-Za-z_][A-Za-z0-9_]*+(?:::[A-Za-z_][A-Za-z0-9_]*+)*+(?:\\(\\))?]");
        final Pattern code = Pattern.compile("```.*?```|`[^`]*+`", Pattern.DOTALL);
        int checked = 0;
        for (final LibraryPart part : LibraryTexts.parts()) {
            final List<String> comment = new ArrayList<>();
            final List<String> lines = new ArrayList<>(List.of(part.text().split("\n", -1)));
            lines.add("");
            for (final String line : lines) {
                final String trimmed = line.strip();
                if (trimmed.startsWith("///") || trimmed.startsWith("//!")) {
                    comment.add(trimmed.startsWith("///") ? trimmed : "///" + trimmed.substring(3));
                    continue;
                }
                if (!comment.isEmpty()) {
                    final String text = String.join("\n", comment) + "\nfn x();\n";
                    final String markdown = markdown("x", LibraryDoc.of(text,
                            TextRange.of(text.length() - "fn x();\n".length(), text.length() - 1)), 0, SOURCE);
                    final String outside = code.matcher(markdown).replaceAll("");
                    assertThat(raw.matcher(outside).results().map(MatchResult::group))
                            .as(part.resource().canonical()).isEmpty();
                    checked++;
                    comment.clear();
                }
            }
        }
        assertThat(checked).isGreaterThan(100);
    }

    @Test
    @DisplayName("a summary is the first paragraph with its names as code")
    void summaryOfADeclaration() {
        assertThat(LibraryMarkdown.summary(doc("/// Adds to a\n/// [List].\n///\n/// More.\n"), DocLinks.NONE))
                .isEqualTo("Adds to a `List`.");
        assertThat(LibraryMarkdown.summary(doc(""), DocLinks.NONE)).isEmpty();
    }

    @Test
    @DisplayName("null arguments are rejected by name")
    void nullArgumentsAreRejected() {
        final LibraryDoc doc = doc("");

        assertThatNullPointerException().isThrownBy(() -> markdown(null, doc, 0, SOURCE))
                .withMessage("head");
        assertThatNullPointerException().isThrownBy(() -> markdown("x", null, 0, SOURCE))
                .withMessage("doc");
        assertThatNullPointerException().isThrownBy(() -> markdown("x", doc, 0, null))
                .withMessage("source");
        assertThatNullPointerException().isThrownBy(() -> LibraryMarkdown.summary(null, DocLinks.NONE))
                .withMessage("doc");
    }

    /**
     * Writes the page of a function of the fixture source.
     *
     * @param head the declaration
     * @param doc its documentation
     * @param minor the minor version that added it
     * @param source the address of the text
     * @return the page as Markdown
     */
    @NotNull
    private static String markdown(@NotNull final String head, @NotNull final LibraryDoc doc, final int minor,
                                   @NotNull final ResourceId source) {
        return LibraryMarkdown.page(DocPage.Kind.FUNCTION, head, doc, minor, source, null, DocSignature.NO_PLACES,
                DocLinks.NONE)
                .markdown();
    }

    /**
     * Reads the documentation of a declaration below the given comment.
     *
     * @param comment comment lines, each ended by a line feed
     * @return the documentation of the declaration
     */
    @NotNull
    private static LibraryDoc doc(@NotNull final String comment) {
        final String text = comment + "fn x();\n";
        return LibraryDoc.of(text, TextRange.of(comment.length(), text.length() - 1));
    }
}
