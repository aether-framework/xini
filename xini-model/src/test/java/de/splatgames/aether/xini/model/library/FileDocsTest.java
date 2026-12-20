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

package de.splatgames.aether.xini.model.library;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

/**
 * Verifies how documentation comments are read from the tree of a file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class FileDocsTest {

    @Test
    @DisplayName("the file doc names the purpose, the people and the version")
    void readsTheFileDoc() {
        final LibraryDoc doc = FileDocs.file(parse("""
                #xini 1.1
                //! Settings of
                //! the shop.
                //!
                //! @author Ada <https://example.org>
                ; plain
                #module shop

                //! @author Bob
                //! @since 1.2
                /// Port.
                port = 1
                //! late
                """));

        assertThat(doc).isNotNull();
        assertThat(doc.markdown()).isEqualTo("Settings of\nthe shop.");
        assertThat(doc.summary()).isEqualTo("Settings of the shop.");
        assertThat(doc.since()).isEqualTo("1.2");
        assertThat(doc.authors()).containsExactly(new LibraryDoc.Author("Ada", "https://example.org"),
                new LibraryDoc.Author("Bob", null));
    }

    @Test
    @DisplayName("a declaration has the doc lines above it up to the last blank line")
    void readsDeclarations() {
        final LibraryDoc doc = of("a = 1\n/// far\n\n/// Port.\n; plain\n//! file\n  ///  two\n/// @see a\nb = 2\n",
                XiniKind.ENTRY, 1);

        assertThat(doc).isNotNull();
        assertThat(doc.markdown()).isEqualTo("Port.\n two");
        assertThat(doc.see()).containsExactly("a");
        assertThat(of("a = 1\n/// far\n \t\nb = 2\n", XiniKind.ENTRY, 1)).isNull();
        assertThat(of("/// A\na = 1\nb = 2\n", XiniKind.ENTRY, 1)).isNull();
        assertThat(of("//// A\na = 1\n", XiniKind.ENTRY, 0)).isNull();
    }

    @Test
    @DisplayName("sections, units, definitions and functions are read like keys")
    void readsOtherDeclarations() {
        assertThat(of("/// S.\nsecret [s]\n", XiniKind.SECTION, 0)).isNotNull()
                .extracting(LibraryDoc::summary).isEqualTo("S.");
        assertThat(of("unit T: long {\n /// t.\n t = 1,\n /// s.\n s = 2t\n}\n", XiniKind.UNIT_ENTRY, 1)).isNotNull()
                .extracting(LibraryDoc::summary).isEqualTo("s.");
        final LibraryDoc function = of("/// F.\n/// @param x number\n/// @return it\nfn f(x) = x\n",
                XiniKind.FN_ITEM, 0);
        assertThat(function).isNotNull();
        assertThat(function.parameters()).containsExactly(entry("x", "number"));
        assertThat(function.returns()).isEqualTo("it");
    }

    @Test
    @DisplayName("a function in a script has the doc lines above it")
    void readsScriptItems() {
        final LibraryDoc function = of("#scripts allow\nscript {\n    /// G.\n    /// @return it\n"
                + "    fn g() -> long { 1 }\n}\n", XiniKind.FN_DECL, 0);
        assertThat(function).isNotNull();
        assertThat(function.summary()).isEqualTo("G.");
        assertThat(function.returns()).isEqualTo("it");
    }

    @ParameterizedTest
    @ValueSource(strings = {"\n", "\r\n", "\r"})
    @DisplayName("every line end separates doc lines")
    void readsEveryLineEnd(@NotNull final String end) {
        final String text = "\uFEFF#xini 1.1" + end + "//! One" + end + "//!" + end + "//! Two" + end
                + "/// K" + end + "k = 1" + end;

        assertThat(FileDocs.file(parse(text))).isNotNull().extracting(LibraryDoc::markdown)
                .isEqualTo("One\n\nTwo");
        assertThat(of(text, XiniKind.ENTRY, 0)).isNotNull().extracting(LibraryDoc::markdown).isEqualTo("K");
    }

    @Test
    @DisplayName("an empty doc line is a doc without text, and no doc line is no doc")
    void distinguishesEmptyFromNone() {
        assertThat(FileDocs.file(parse("//!"))).isNotNull().extracting(LibraryDoc::markdown).isEqualTo("");
        assertThat(of("///\na = 1", XiniKind.ENTRY, 0)).isNotNull().extracting(LibraryDoc::markdown)
                .isEqualTo("");
        assertThat(FileDocs.file(parse(""))).isNull();
        assertThat(FileDocs.file(parse("a = 1\n//! late\n"))).isNull();
        assertThat(FileDocs.file(XiniLanguage.xini().parse(unit("//! x\na = 1\n")).tree()))
                .isNull();
    }

    @Test
    @DisplayName("the ranges of examples are positions in the file")
    void keepsPositions() {
        final String text = "//! A.\n//!\n//! ```xini\n//! a = 1\n//! ```\na = 1\n";
        final LibraryDoc doc = FileDocs.file(parse(text));

        assertThat(doc).isNotNull();
        assertThat(doc.examples()).singleElement().satisfies(example -> {
            assertThat(example.text()).isEqualTo("a = 1\n");
            assertThat(text.substring(example.range().start(), example.range().end()))
                    .isEqualTo("```xini\n//! a = 1\n//! ```");
        });
    }

    @ParameterizedTest
    @DisplayName("a file doc that the parser refuses is no file doc")
    @ValueSource(strings = {"/// K.\n//! File.\n#module m\n", "#if X\n//! File.\n#endif\n",
            "#ifdef X\n#module m\n//! File.\n#else\n#endif\n", "/// K.\n#if X\n//! File.\n#endif\n"})
    void refusedFileDoc(@NotNull final String header) {
        final String text = "#xini 1.1\n" + header + "a = 1\n";
        final SyntaxTree tree = parse(text);

        assertThat(FileDocs.file(tree)).isNull();
        assertThat(FileDocs.file(parse("#xini 1.1\n#if X\n#endif\n//! File.\na = 1\n"))).isNotNull();
    }

    @Test
    @DisplayName("the time to read a long run of doc lines grows in proportion to its length")
    void growsLinearly() {
        final long small = readTime(5_000);
        final long large = readTime(20_000);

        assertThat(large).as("%d ns for 5000 lines, %d ns for 20000", small, large).isLessThan(small * 10);
    }

    /**
     * Measures the reading of the doc comment of a declaration and of a file.
     *
     * @param lines number of doc lines above each
     * @return the best time of three runs in nanoseconds
     */
    private static long readTime(final int lines) {
        final String text = "#xini 1.1\n" + "//! x\n".repeat(lines) + "#module m\n" + "/// y\n".repeat(lines)
                + "a = 1\n";
        final SyntaxTree tree = parse(text);
        final SyntaxNode entry = StreamSupport.stream(tree.root().descendants().spliterator(), false)
                .filter(candidate -> XiniKind.of(candidate.kind()) == XiniKind.ENTRY).findFirst().orElseThrow();
        long best = Long.MAX_VALUE;
        for (int run = 0; run < 4; run++) {
            final long start = System.nanoTime();
            assertThat(FileDocs.file(tree)).isNotNull();
            assertThat(FileDocs.of(entry)).isNotNull();
            best = Math.min(best, System.nanoTime() - start);
        }
        return best;
    }

    @Test
    @DisplayName("the arguments are required")
    void requiresArguments() {
        assertThatThrownBy(() -> FileDocs.of(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("declaration");
        assertThatThrownBy(() -> FileDocs.file(null)).isInstanceOf(NullPointerException.class).hasMessage("tree");
    }

    /**
     * Reads the doc comment of one node.
     *
     * @param text complete source text
     * @param kind kind of the node
     * @param index position among the nodes of that kind
     * @return the doc comment, or {@code null}
     */
    @Nullable
    private static LibraryDoc of(@NotNull final String text, @NotNull final XiniKind kind, final int index) {
        final SyntaxNode node = StreamSupport.stream(parse(text).root().descendants().spliterator(), false)
                .filter(candidate -> XiniKind.of(candidate.kind()) == kind).skip(index).findFirst().orElseThrow();
        return FileDocs.of(node);
    }

    /**
     * Parses a text with documentation comments.
     *
     * @param text complete source text
     * @return the tree
     */
    @NotNull
    private static SyntaxTree parse(@NotNull final String text) {
        return XiniLanguage.xini(XiniParseOptions.defaults().withDocComments(true)
                .withScriptStructure(ScriptStructure.STRUCTURED))
                .parse(unit(text)).tree();
    }

    /**
     * Creates the source unit of one text.
     *
     * @param text complete source text
     * @return the unit
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("a.xini", text));
    }
}
