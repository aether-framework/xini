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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Verifies the reading of library doc comments.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class LibraryDocTest {

    /**
     * A part with every element a doc comment can have.
     */
    @NotNull
    private static final String PART = """
            #xini 1.1
            #module xini.prelude
            #![stable(version = "1.0")]
            //! Methods of
            //! numbers.

            // not part of the file doc
            //!
            //! Second paragraph.
            script {
                //! not a header line
                /// Returns the larger
                /// of two values.
                ///
                /// More text.
                ///
                /// Cost: steps 1 + n; allocation 1 +
                /// fields.
                ///
                /// ```xini
                /// #xini 1
                ///   @param inside an example
                ///
                /// a = 1
                /// ```
                ///
                /// @param a the first
                /// value
                /// @param b the second value
                // a plain comment
                /// @return the larger value
                /// @trap XINI3001 when it
                ///
                /// overflows
                /// @trap XINI3002 never
                /// @see min
                /// @see List::max
                #[stable(version = "1.1")]
                #[intrinsic]
                pub fn max<T: ord>(a: T, b: T) -> T;

                /// Either.
                #[intrinsic]
                pub enum Either<T> {
                    Left(T),
                    Right(T),
                }

                fn bare();
            }
            """;

    @Test
    @DisplayName("a doc comment splits into description, cost, tags and examples")
    void readsEveryElement() {
        final LibraryDoc doc = LibraryDoc.of(PART, rangeOf("    /// Returns", "-> T;"));

        assertThat(doc.summary()).isEqualTo("Returns the larger of two values.");
        assertThat(doc.cost()).isEqualTo("steps 1 + n; allocation 1 + fields");
        assertThat(doc.parameters()).containsExactly(entry("a", "the first value"), entry("b", "the second value"));
        assertThat(doc.returns()).isEqualTo("the larger value");
        assertThat(doc.traps()).containsExactly(entry("XINI3001", "when it overflows"), entry("XINI3002", "never"));
        assertThat(doc.see()).containsExactly("min", "List::max");
        assertThat(doc.markdown()).isEqualTo("""
                Returns the larger
                of two values.

                More text.

                Cost: steps 1 + n; allocation 1 +
                fields.

                ```xini
                #xini 1
                  @param inside an example

                a = 1
                ```""");
    }

    @Test
    @DisplayName("an example is a complete file whose range covers both fences")
    void readsExamples() {
        final LibraryDoc doc = LibraryDoc.of(PART, rangeOf("    /// Returns", "-> T;"));

        assertThat(doc.examples()).singleElement().satisfies(example -> {
            assertThat(example.info()).isEqualTo("xini");
            assertThat(example.text()).isEqualTo("#xini 1\n  @param inside an example\n\na = 1\n");
            assertThat(PART.substring(example.range().start(), example.range().end()))
                    .startsWith("```xini\n    /// #xini 1\n").endsWith("/// a = 1\n    /// ```");
        });
    }

    @Test
    @DisplayName("ranges count UTF-16 code units of the part")
    void rangesCountCodeUnits() {
        final String text = "/// \uD83D\uDC4D\n/// ```\n/// a\n/// ```\nfn f();\n";

        assertThat(LibraryDoc.of(text, TextRange.of(0, text.length() - 1)).examples())
                .containsExactly(new LibraryDoc.Example("", "a\n", TextRange.of(11, 28)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"    /// Returns", "    /// More", "    // a plain", "    #[stable(",
            "    #[intrinsic]\n    pub fn",
            "    pub fn", "pub fn", "max<"})
    @DisplayName("the range may begin anywhere in the leading lines or at the declaration")
    void acceptsAnyStart(@NotNull final String start) {
        final TextRange range = rangeOf(start, "-> T;");

        assertThat(LibraryDoc.of(PART, range)).isEqualTo(LibraryDoc.of(PART, rangeOf("    /// Returns", "-> T;")));
    }

    @Test
    @DisplayName("the file doc is made of the inner doc lines of the header")
    void readsTheFileDoc() {
        final LibraryDoc doc = LibraryDoc.file(PART);

        assertThat(doc.markdown()).isEqualTo("Methods of\nnumbers.\n\nSecond paragraph.");
        assertThat(doc.summary()).isEqualTo("Methods of numbers.");
        assertThat(doc.cost()).isNull();
        assertThat(doc.returns()).isNull();
    }

    @Test
    @DisplayName("the first since tag counts and its wrapped lines are joined")
    void readsSince() {
        assertThat(LibraryDoc.file("//! A.\n//! @since 1.2,\n//! in spring\n//! @since 3\n").since())
                .isEqualTo("1.2, in spring");
        assertThat(LibraryDoc.file("//! A.\n").since()).isNull();
    }

    @Test
    @DisplayName("a declaration or a file without a doc comment gives an empty doc")
    void readsNothing() {
        final LibraryDoc empty = new LibraryDoc("", "", null, Collections.emptyNavigableMap(), null,
                Collections.emptyNavigableMap(), List.of(), null, List.of(), List.of());

        assertThat(LibraryDoc.of(PART, rangeOf("fn bare", ";"))).isEqualTo(empty);
        assertThat(LibraryDoc.of("", TextRange.empty(0))).isEqualTo(empty);
        assertThat(LibraryDoc.file("")).isEqualTo(empty);
        assertThat(LibraryDoc.file("[a]\n//! late\n")).isEqualTo(empty);
        assertThat(LibraryDoc.of("/// far\n\nfn f();", TextRange.of(9, 16))).isEqualTo(empty);
        assertThat(LibraryDoc.of("//// four\nfn f();", TextRange.of(10, 17))).isEqualTo(empty);
    }

    @ParameterizedTest
    @ValueSource(strings = {"# Title", "- item", "* item", "+ item", "1. item", "> quote", "| a | b |",
            "```\n/// x\n/// ```", "    code here", "2. item", "---", "a | b\n/// --- | ---", "Title\n/// =====",
            "Title\n/// ---"})
    @DisplayName("a description that begins with another block has no summary")
    void summaryNeedsAParagraph(@NotNull final String first) {
        final String text = "/// " + first + "\n///\n/// Text.\nfn f();";

        final LibraryDoc doc = LibraryDoc.of(text, TextRange.empty(0));

        assertThat(doc.summary()).isEmpty();
        assertThat(doc.markdown()).endsWith("\n\nText.");
    }

    @Test
    @DisplayName("an attribute on the line of its declaration belongs to that declaration")
    void attributeOnTheDeclarationLine() {
        final String text = "/// A.\n#[intrinsic] pub fn a();\n/// B.\n#[intrinsic]\npub fn b();";

        assertThat(LibraryDoc.of(text, TextRange.of(7, 31)).summary()).isEqualTo("A.");
        assertThat(LibraryDoc.of(text, TextRange.of(52, 63)).summary()).isEqualTo("B.");
        assertThat(LibraryDocReader.head(text, TextRange.of(7, 31))).isEqualTo("#[intrinsic] pub fn a()");
    }

    @Test
    @DisplayName("a CR before a line feed is no part of a doc line")
    void dropsCarriageReturns() {
        final String text = "/// A text\r\n/// ```\r\n/// #xini 1\r\n/// ```\r\n/// More.\r\nfn f();";

        final LibraryDoc doc = LibraryDoc.of(text, TextRange.of(text.length() - 6, text.length()));

        assertThat(doc.summary()).isEqualTo("A text");
        assertThat(doc.examples()).singleElement().satisfies(example -> assertThat(example.text())
                .isEqualTo("#xini 1\n"));
        assertThat(doc.markdown()).doesNotContain("\r").endsWith("More.");
    }

    @Test
    @DisplayName("a list, a heading or a fence ends the summary without a blank line")
    void otherBlocksEndTheSummary() {
        assertThat(LibraryDoc.of("/// Text:\n/// - item\nfn f();", TextRange.empty(0)).summary()).isEqualTo("Text:");
        assertThat(LibraryDoc.of("/// Text:\n/// ```\n/// ```\nfn f();", TextRange.empty(0)).summary())
                .isEqualTo("Text:");
        assertThat(LibraryDoc.of("/// A #[mark] and\n/// #[other].\nfn f();", TextRange.empty(0)).summary())
                .isEqualTo("A #[mark] and #[other].");
    }

    @Test
    @DisplayName("only blocks marked as XINI or not marked are examples")
    void selectsExamplesByInfo() {
        final String text = """
                /// ```text
                /// no
                /// ```
                /// ~~~ xini,fails=XINI1143
                /// ```
                /// ~~~
                /// ````
                /// b
                /// ```
                /// ````
                ///  ```xinix
                ///  ```
                ///   ```
                ///   indented
                ///     more
                ///  less
                ///   ```
                fn f();
                """;

        assertThat(LibraryDoc.of(text, TextRange.empty(0)).examples())
                .extracting(LibraryDoc.Example::info, LibraryDoc.Example::text)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("xini,fails=XINI1143", "```\n"),
                        org.assertj.core.groups.Tuple.tuple("", "b\n```\n"),
                        org.assertj.core.groups.Tuple.tuple("", "indented\n  more\nless\n"));
    }

    @Test
    @DisplayName("an example without a closing fence runs to the end of the comment")
    void readsAnOpenExample() {
        final LibraryDoc doc = LibraryDoc.of("/// ```\n/// a\n/// @return x\nfn f();", TextRange.empty(0));

        assertThat(doc.returns()).isNull();
        assertThat(doc.examples())
                .containsExactly(new LibraryDoc.Example("", "a\n@return x\n", TextRange.of(4, 27)));
    }

    @Test
    @DisplayName("repeated, unknown and incomplete tags do not disturb the others")
    void toleratesOddTags() {
        final LibraryDoc doc = LibraryDoc.of("""
                /// Mail a@b.
                /// @Return no tag
                /// @ no tag
                /// @param
                /// @since 1
                /// later
                /// @param x first
                /// @param x second
                /// @param y
                /// @return one
                /// @return two
                /// @trap XINI3001
                fn f();
                """, TextRange.empty(0));

        assertThat(doc.summary()).isEqualTo("Mail a@b. @Return no tag @ no tag");
        assertThat(doc.parameters()).containsExactly(entry("x", "first"), entry("y", ""));
        assertThat(doc.returns()).isEqualTo("one");
        assertThat(doc.traps()).containsExactly(entry("XINI3001", ""));
    }

    @Test
    @DisplayName("every author is read in order, with an address or without one, in a file doc and at a declaration")
    void readsAuthors() {
        final String tags = "@author Erik Pförtner\n@author 山田 太郎 <https://example.org/t>\n@author\n"
                + "@author Ada\n  Lovelace\n";
        final LibraryDoc.Author[] expected = {new LibraryDoc.Author("Erik Pförtner", null),
                new LibraryDoc.Author("山田 太郎", "https://example.org/t"),
                new LibraryDoc.Author("Ada Lovelace", null)};

        final LibraryDoc file = LibraryDoc.file("//! Text.\n" + tags.indent(0).replaceAll("(?m)^", "//! ")
                .replaceAll("//! $", "") + "[a]\n");
        final LibraryDoc declaration = LibraryDoc.of(tags.replaceAll("(?m)^(?=.)", "/// ") + "fn f();",
                TextRange.empty(0));

        assertThat(file.summary()).isEqualTo("Text.");
        assertThat(file.authors()).containsExactly(expected);
        assertThat(declaration.authors()).containsExactly(expected);
        assertThat(LibraryDoc.file(PART).authors()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "-", value = {
            "Ada                            | Ada | -                  | -",
            "Ada <https://example.org/a?b>  | Ada | https://example.org/a?b | -",
            "Ada <http://example.org>       | Ada | http://example.org | -",
            "''                             | -   | -                  | has no name",
            "<https://example.org>          | -   | -                  | has no name",
            "Ada <ada@example.org>          | Ada | -                  | the address",
            "Ada <https://>                 | Ada | -                  | the address",
            "Ada <https://a b>              | Ada | -                  | the address",
            "Ada <https://a> x              | Ada | -                  | the address",
            "Ada <https://a                 | Ada | -                  | the address",
            "Ada >                          | Ada > | -                | the address",
            "Ada <javascript:x>             | Ada | -                  | the address"})
    @DisplayName("an author needs a name, and an address is an http or https URL in angle brackets")
    void checksAuthors(@NotNull final String text, @Nullable final String name, @Nullable final String url,
                       @Nullable final String problem) {
        assertThat(LibraryDoc.Author.of(text)).isEqualTo(name == null ? null : new LibraryDoc.Author(name, url));
        if (problem == null) {
            assertThat(LibraryDoc.Author.problem(text)).isNull();
        } else {
            assertThat(LibraryDoc.Author.problem(text)).contains(problem);
        }
    }

    @Test
    @DisplayName("an author without a name is rejected")
    void rejectsNamelessAuthors() {
        assertThatThrownBy(() -> new LibraryDoc.Author(" ", null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("name is blank");
        assertThatThrownBy(() -> new LibraryDoc.Author(null, null)).isInstanceOf(NullPointerException.class)
                .hasMessage("name");
    }

    @Test
    @DisplayName("the text of an author ends at an empty line or a fence, and a wrapped line below it stays")
    void authorTextEnds() {
        final String comment = "A.\n@author Ada\n<https://example.org/a>\n\nmore text\n@author Bob\n```\ncode\n```\n"
                + "@author Cy\n  Lee\n";
        final List<LibraryDoc.Tag> tags = LibraryDoc.tags(comment);

        assertThat(tags).extracting(LibraryDoc.Tag::name, LibraryDoc.Tag::text).containsExactly(
                tuple("author", "Ada <https://example.org/a>"), tuple("author", "Bob"), tuple("author", "Cy Lee"));
        assertThat(tags.get(0).stray()).isNotNull();
        assertThat(comment.substring(tags.get(0).stray().start(), tags.get(0).stray().end())).isEqualTo("more text");
        assertThat(tags.get(1).stray()).isNotNull();
        assertThat(comment.substring(tags.get(1).stray().start(), tags.get(1).stray().end())).isEqualTo("```");
        assertThat(tags.get(2).stray()).isNull();
        assertThat(LibraryDoc.of("/// @author Ada\n///\n/// more text\nfn f();", TextRange.empty(0)).authors())
                .containsExactly(new LibraryDoc.Author("Ada", null));
        assertThat(LibraryDoc.of("/// @author Ada\n/// <https://example.org/a>\nfn f();", TextRange.empty(0))
                .authors()).containsExactly(new LibraryDoc.Author("Ada", "https://example.org/a"));
    }

    @Test
    @DisplayName("a tag line begins after any blanks, and a line that only looks like one is a near miss")
    void nearMissesAreFound() {
        final String comment = "@Author Ada\n    @author Bob\n@author: Cy\n```\n@Author in code\n```\n"
                + "@authors x\n @param p\n";
        final List<LibraryDoc.Tag> tags = LibraryDoc.tags(comment);

        assertThat(tags).extracting(LibraryDoc.Tag::name, LibraryDoc.Tag::miss).containsExactly(
                tuple("Author", true), tuple("author", false), tuple("author:", true), tuple("authors", false),
                tuple("param", false));
        assertThat(comment.substring(tags.get(2).range().start(), tags.get(2).range().end())).isEqualTo("@author:");
        assertThat(LibraryDoc.of("/// @Author Ada\n///     @author Bob\nfn f();", TextRange.empty(0)).authors())
                .containsExactly(new LibraryDoc.Author("Bob", null));
    }

    @ParameterizedTest
    @ValueSource(strings = {" ", "\u00a0", "\u200b", "\u2060\ufeff", " \u00a0\u200b\t", "\u3000\u202f"})
    @DisplayName("a name of blanks, no-break and zero-width characters is no name")
    void invisibleNameIsNoName(@NotNull final String name) {
        assertThat(LibraryDoc.Author.of(name)).isNull();
        assertThat(LibraryDoc.Author.of(name + " <https://example.org>")).isNull();
        assertThat(LibraryDoc.Author.problem(name)).contains("has no name");
        assertThatThrownBy(() -> new LibraryDoc.Author(name, null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(LibraryDoc.Author.of("\u200bAda\u00a0")).isEqualTo(new LibraryDoc.Author("Ada", null));
    }

    @Test
    @DisplayName("two spellings of one name have one identity, and the scheme of an address may be in any case")
    void identityAndScheme() {
        assertThat(new LibraryDoc.Author("Ren\u00e9", null).identity())
                .isEqualTo(new LibraryDoc.Author("Rene\u0301", "https://a.example").identity());
        assertThat(new LibraryDoc.Author("Ada", null).identity())
                .isNotEqualTo(new LibraryDoc.Author("ada", null).identity());
        assertThat(LibraryDoc.Author.of("Ada <HTTPS://Example.org/a>").url()).isEqualTo("HTTPS://Example.org/a");
        assertThat(LibraryDoc.Author.of("Ada <Http://example.org>").url()).isEqualTo("Http://example.org");
        assertThat(LibraryDoc.Author.problem("Ada <HTTPS://Example.org/a>")).isNull();
    }

    @Test
    @DisplayName("the head is the declaration without comments, attributes and final semicolon")
    void cutsTheHead() {
        assertThat(LibraryDoc.head(PART, rangeOf("    /// Returns", "-> T;")))
                .isEqualTo("pub fn max<T: ord>(a: T, b: T) -> T");
        assertThat(LibraryDoc.head(PART, rangeOf("pub fn", "-> T;"))).isEqualTo("pub fn max<T: ord>(a: T, b: T) -> T");
        assertThat(LibraryDoc.head(PART, rangeOf("/// Either", "\n    }")))
                .isEqualTo("pub enum Either<T> {\n    Left(T),\n    Right(T),\n}");
        assertThat(LibraryDoc.head(PART, rangeOf("/// Either", "#[intrinsic]"))).isEmpty();
        assertThat(LibraryDoc.head("", TextRange.empty(0))).isEmpty();
        assertThat(LibraryDoc.head("fn f()", TextRange.of(0, 6))).isEqualTo("fn f()");
    }

    @Test
    @DisplayName("null and ranges behind the text are rejected")
    void rejectsBadArguments() {
        assertThatThrownBy(() -> LibraryDoc.of(null, TextRange.empty(0))).isInstanceOf(NullPointerException.class)
                .hasMessage("text");
        assertThatThrownBy(() -> LibraryDoc.of("", null)).isInstanceOf(NullPointerException.class)
                .hasMessage("declaration");
        assertThatThrownBy(() -> LibraryDoc.file(null)).isInstanceOf(NullPointerException.class).hasMessage("text");
        assertThatThrownBy(() -> LibraryDoc.head(null, TextRange.empty(0))).isInstanceOf(NullPointerException.class)
                .hasMessage("text");
        assertThatThrownBy(() -> LibraryDoc.head("", null)).isInstanceOf(NullPointerException.class)
                .hasMessage("declaration");
        assertThatThrownBy(() -> LibraryDoc.of("abc", TextRange.of(0, 4)))
                .isInstanceOf(IndexOutOfBoundsException.class);
        assertThatThrownBy(() -> LibraryDoc.head("abc", TextRange.of(4, 4)))
                .isInstanceOf(IndexOutOfBoundsException.class);
        assertThatThrownBy(() -> new LibraryDoc.Example(null, "", TextRange.empty(0)))
                .isInstanceOf(NullPointerException.class).hasMessage("info");
    }

    @Test
    @DisplayName("the collections are copies that keep their order and cannot be changed")
    void copiesCollections() {
        final SequencedMap<String, String> parameters = new LinkedHashMap<>(Map.of("z", "1"));
        parameters.put("a", "2");
        final LibraryDoc doc = new LibraryDoc("", "Text.", null, parameters, null, new LinkedHashMap<>(), List.of(),
                null, List.of(), List.of());
        parameters.clear();

        assertThat(doc.parameters()).containsExactly(entry("z", "1"), entry("a", "2"));
        assertThatThrownBy(() -> doc.parameters().pollFirstEntry()).isInstanceOf(UnsupportedOperationException.class);
        assertThat(doc).hasToString("LibraryDoc[\"Text.\", 2 parameters, 0 traps, 0 examples]");
    }

    @Test
    @DisplayName("a declaration without a stated cost has none")
    void costIsOptional() {
        final LibraryPart clock = LibraryTexts.find(ResourceId.parse("xini:clock"));

        assertThat(clock).isNotNull();
        final LibraryDoc doc = LibraryDoc.of(clock.text(), TextRange.empty(clock.text().indexOf("pub fn now")));
        assertThat(doc.cost()).isNull();
        assertThat(doc.summary())
                .isEqualTo("Returns the current date and time in UTC, from the clock that the host grants.");
        assertThat(doc.traps()).containsExactly(entry("XINI3018", "when the clock of the host fails"));
        assertThat(doc.examples()).singleElement().extracting(LibraryDoc.Example::info).isEqualTo("");
    }

    /**
     * Finds a range of the shared part by its first and its last characters.
     *
     * @param first text the range begins with
     * @param last text the range ends with, at or behind the beginning
     * @return the range
     */
    @NotNull
    private static TextRange rangeOf(@NotNull final String first, @NotNull final String last) {
        final int start = PART.indexOf(first);
        return TextRange.of(start, PART.indexOf(last, start) + last.length());
    }
}
