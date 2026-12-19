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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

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
    @DisplayName("a hover shows declaration, description, tags, version and source in this order")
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

        assertThat(LibraryMarkdown.hover("fn get(self, i: int) -> T", doc, 1, SOURCE)).isEqualTo("""
                ```xini
                fn get(self, i: int) -> T
                ```

                Returns the element at `i`, see `List::len`.

                Cost: steps 1; allocation 0.

                ```xini
                first = ${ xs[List] } # [List]
                ```

                **Parameters**

                - `i`: the position, not `[List]`
                - `fallback`: the value of `Option::None`

                **Returns** the element

                **Traps**

                - `XINI3004` when there is no such position

                **See also** `List::len`, the list of `methods`

                Since XINI 1.1, declared in `xini:prelude/collections/list`""");
    }

    @Test
    @DisplayName("a declaration without a doc comment shows its head, version and source")
    void hoverWithoutDocumentation() {
        assertThat(LibraryMarkdown.hover("pub type Any;", doc(""), 0, SOURCE)).isEqualTo("""
                ```xini
                pub type Any;
                ```

                Since XINI 1.0, declared in `xini:prelude/collections/list`""");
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

        assertThat(LibraryMarkdown.hover("x", doc, 0, SOURCE)).isEqualTo("""
                ```xini
                x
                ```

                ````text
                ```
                [List]
                ````
                `List` and [link](target) and [List][0] and [two words]

                Since XINI 1.0, declared in `xini:prelude/collections/list`""");
    }

    @Test
    @DisplayName("a summary is the first paragraph with its names as code")
    void summaryOfADeclaration() {
        assertThat(LibraryMarkdown.summary(doc("/// Adds to a\n/// [List].\n///\n/// More.\n")))
                .isEqualTo("Adds to a `List`.");
        assertThat(LibraryMarkdown.summary(doc(""))).isEmpty();
    }

    @Test
    @DisplayName("null arguments are rejected by name")
    void nullArgumentsAreRejected() {
        final LibraryDoc doc = doc("");

        assertThatNullPointerException().isThrownBy(() -> LibraryMarkdown.hover(null, doc, 0, SOURCE))
                .withMessage("head");
        assertThatNullPointerException().isThrownBy(() -> LibraryMarkdown.hover("x", null, 0, SOURCE))
                .withMessage("doc");
        assertThatNullPointerException().isThrownBy(() -> LibraryMarkdown.hover("x", doc, 0, null))
                .withMessage("source");
        assertThatNullPointerException().isThrownBy(() -> LibraryMarkdown.summary(null)).withMessage("doc");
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
