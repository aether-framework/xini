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

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;

/**
 * The doc comment of one declaration, or of one file, split into its description and its tags.
 *
 * <h2>Contract</h2>
 *
 * <p>The reader works on lines and needs no syntax tree. The description ends at the first tag line, which is a line
 * outside a fenced code block that begins with {@code @} and a lower-case word. A tag takes every later line up to the
 * next tag. Tags with an unknown name, {@code @param} and {@code @trap} without a name or a code, and {@code @author}
 * without a name, are left out.
 * When a tag that may stand once is repeated, the first one counts.
 *
 * <p>The summary, the cost and the values of the tags are one line each: lines that were wrapped in the comment are
 * joined by a single space. The description keeps its lines.
 *
 * <p>Every method accepts any text, reports no error and takes time linear in the length of the text. Instances are
 * immutable and thread-safe.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @param markdown the description without the comment marks, examples and the cost paragraph included; empty when there
 *                 is no doc comment
 * @param summary the first paragraph of the description; empty when the description begins with anything else
 * @param cost the text after {@code Cost: } of the cost paragraph without its final period, or {@code null} when the
 *             description states no cost
 * @param parameters the text of each {@code @param} tag by parameter name, in the order written
 * @param returns the text of the {@code @return} tag, or {@code null}
 * @param traps the text of each {@code @trap} tag by diagnostic code, in the order written
 * @param see the text of each {@code @see} tag, in the order written
 * @param since the text of the {@code @since} tag, or {@code null}
 * @param authors the person of each {@code @author} tag, in the order written
 * @param examples the examples of the description, in the order written
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LibraryTexts
 * @see FileDocs
 */
@ApiStatus.Experimental
public record LibraryDoc(@NotNull String markdown,
                         @NotNull String summary,
                         @Nullable String cost,
                         @NotNull @Unmodifiable SequencedMap<String, String> parameters,
                         @Nullable String returns,
                         @NotNull @Unmodifiable SequencedMap<String, String> traps,
                         @NotNull @Unmodifiable List<String> see,
                         @Nullable String since,
                         @NotNull @Unmodifiable List<Author> authors,
                         @NotNull @Unmodifiable List<Example> examples) {

    /**
     * Copies the collections and keeps the order of the maps.
     *
     * @throws NullPointerException if a component other than {@code cost}, {@code returns} and {@code since}, or an
     *                              element, a key or a value of a collection, is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LibraryDoc {
        Objects.requireNonNull(markdown, "markdown");
        Objects.requireNonNull(summary, "summary");
        parameters = copy(Objects.requireNonNull(parameters, "parameters"));
        traps = copy(Objects.requireNonNull(traps, "traps"));
        see = List.copyOf(Objects.requireNonNull(see, "see"));
        authors = List.copyOf(Objects.requireNonNull(authors, "authors"));
        examples = List.copyOf(Objects.requireNonNull(examples, "examples"));
    }

    /**
     * Reads the doc comment of a declaration.
     *
     * <p>The doc comment is made of the {@code ///} lines in the run of doc, comment and attribute lines directly above
     * the declaration. The range may begin at any line of that run or at the declaration itself.
     *
     * @param text text of the library part
     * @param declaration range of the declaration in {@code text}
     * @return the doc comment, with an empty description when the declaration has none
     * @throws NullPointerException if an argument is {@code null}
     * @throws IndexOutOfBoundsException if {@code declaration} ends behind {@code text}
     */
    @NotNull
    @Contract(pure = true)
    public static LibraryDoc of(@NotNull final String text, @NotNull final TextRange declaration) {
        requireInside(text, declaration);
        return LibraryDocReader.read(LibraryDocReader.linesAbove(text, declaration.start()));
    }

    /**
     * Reads the doc comment of a whole file: the {@code //!} lines of its header.
     *
     * <p>The header is the leading run of blank lines, comments and lines that begin with {@code #}.
     *
     * @param text text of the library part
     * @return the doc comment, with an empty description when the file has none
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static LibraryDoc file(@NotNull final String text) {
        return LibraryDocReader.read(LibraryDocReader.headerLines(Objects.requireNonNull(text, "text")));
    }

    /**
     * Returns a declaration as written, without its doc comment, its attributes and its final semicolon.
     *
     * <p>The semicolon of a library declaration only says that there is no body, so it tells a reader nothing. An
     * {@code enum} keeps its body. Later lines lose as much indentation as the first line has.
     *
     * @param text text of the library part
     * @param declaration range of the declaration in {@code text}
     * @return the declaration, or an empty string when the range holds nothing but comments and attributes
     * @throws NullPointerException if an argument is {@code null}
     * @throws IndexOutOfBoundsException if {@code declaration} ends behind {@code text}
     */
    @NotNull
    @Contract(pure = true)
    public static String head(@NotNull final String text, @NotNull final TextRange declaration) {
        requireInside(text, declaration);
        return LibraryDocReader.head(text, declaration);
    }

    /**
     * Describes the doc comment by its summary and the number of its parts.
     *
     * @return the description, without the Markdown text
     */
    @Override
    @NotNull
    public String toString() {
        return "LibraryDoc[\"" + this.summary + "\", " + this.parameters.size() + " parameters, " + this.traps.size()
                + " traps, " + this.examples.size() + " examples]";
    }

    /**
     * Rejects a range that does not fit the text.
     *
     * @param text text of the library part
     * @param declaration range to check
     * @throws NullPointerException if an argument is {@code null}
     * @throws IndexOutOfBoundsException if {@code declaration} ends behind {@code text}
     */
    private static void requireInside(@NotNull final String text, @NotNull final TextRange declaration) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(declaration, "declaration");
        Objects.checkFromToIndex(declaration.start(), declaration.end(), text.length());
    }

    /**
     * Copies a map in its order. {@link Map#copyOf(Map)} would lose the order.
     *
     * @param source map to copy
     * @return unmodifiable copy
     * @throws NullPointerException if a key or a value is {@code null}
     */
    @NotNull
    private static @Unmodifiable SequencedMap<String, String> copy(
            @NotNull final SequencedMap<String, String> source) {
        final SequencedMap<String, String> result = new LinkedHashMap<>();
        for (final Map.Entry<String, String> entry : source.entrySet()) {
            result.put(Objects.requireNonNull(entry.getKey(), "key"),
                    Objects.requireNonNull(entry.getValue(), "value"));
        }
        return Collections.unmodifiableSequencedMap(result);
    }

    /**
     * Finds the tag lines of a doc comment, and the lines that begin like a tag and are none.
     *
     * <p>A tag line begins, after optional blanks, with {@code @} and a lower-case word, outside a fenced code block;
     * the reader of the description uses the same rule. The text of an {@code @author} tag ends at the first blank
     * line or fenced code block below it.
     *
     * @param comment the lines of the comment without their marks, each ended by U+000A
     * @return the tags and near misses in the order written
     * @throws NullPointerException if {@code comment} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static @Unmodifiable List<Tag> tags(@NotNull final String comment) {
        Objects.requireNonNull(comment, "comment");
        final List<LibraryDocReader.Line> lines = new ArrayList<>();
        for (int start = 0; start < comment.length();) {
            final int end = comment.indexOf('\n', start);
            final int stop = end < 0 ? comment.length() : end;
            lines.add(new LibraryDocReader.Line(comment.substring(start, stop), start, stop));
            start = stop + 1;
        }
        return lines.isEmpty() ? List.of() : LibraryDocReader.scan(lines);
    }

    /**
     * One tag line of a doc comment, or one line that begins like a tag and is none.
     *
     * @param name the tag name without {@code @}; for a near miss the word as written, such as {@code Author} or
     *             {@code author:}
     * @param text the words of the tag with its wrapped lines joined by single spaces; empty for a near miss
     * @param range the line from the {@code @} to its last character, in the text of the comment
     * @param stray the first line below an {@code @author} text that follows a blank line or a code block, or
     *              {@code null}
     * @param miss whether the line is a near miss and no tag
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    public record Tag(@NotNull String name, @NotNull String text, @NotNull TextRange range,
                      @Nullable TextRange stray, boolean miss) {

        /**
         * Rejects missing components.
         *
         * @throws NullPointerException if a required component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Tag {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(range, "range");
        }
    }

    /**
     * One person who wrote the documented text, as an {@code @author} tag names them.
     *
     * <p>The tag is written {@code @author name} or {@code @author name <URL>}. The name is free text in any script
     * without angle brackets, and the address begins with {@code http://} or {@code https://}.
     *
     * @param name the name as written, never blank
     * @param url the address of the person, or {@code null} when the tag states none that can be used
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    public record Author(@NotNull String name, @Nullable String url) {

        /**
         * Rejects a missing or blank name.
         *
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is blank
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Author {
            if (isBlankName(Objects.requireNonNull(name, "name"))) {
                throw new IllegalArgumentException("name is blank");
            }
        }

        /**
         * Reads the text of an {@code @author} tag. An address that cannot be used is left out, the name is kept.
         *
         * @param text text behind the tag name
         * @return the person, or {@code null} when the text has no name
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @Nullable
        @Contract(pure = true)
        public static Author of(@NotNull final String text) {
            final int open = Objects.requireNonNull(text, "text").indexOf('<');
            final String name = trim(open < 0 ? text : text.substring(0, open));
            return name.isEmpty() ? null : new Author(name, open < 0 ? null : address(text.substring(open).strip()));
        }

        /**
         * Tells what is wrong with the text of an {@code @author} tag.
         *
         * @param text text behind the tag name
         * @return the problem as a sentence without its period, or {@code null} for a correct text
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @Nullable
        @Contract(pure = true)
        public static String problem(@NotNull final String text) {
            final Author author = of(text);
            if (author == null) {
                return "`@author` has no name";
            }
            final boolean brackets = text.indexOf('<') >= 0 || text.indexOf('>') >= 0;
            return brackets && author.url() == null
                    ? "the address behind the name of an `@author` is written `<https://...>` or `<http://...>`" : null;
        }

        /**
         * Returns what makes two names the name of one person: the name in Unicode normalization form C.
         *
         * @return the name in form C
         */
        @NotNull
        @Contract(pure = true)
        public String identity() {
            return Normalizer.normalize(this.name, Normalizer.Form.NFC);
        }

        /**
         * Tells whether a character shows nothing: a blank of any kind, a no-break space, a control character or an
         * invisible format character such as the zero-width space.
         *
         * @param unit the character
         * @return whether it is invisible
         */
        private static boolean isInvisible(final int unit) {
            return Character.isWhitespace(unit) || Character.isSpaceChar(unit) || Character.isISOControl(unit)
                    || Character.getType(unit) == Character.FORMAT;
        }

        /**
         * Tells whether a name shows nothing.
         *
         * @param name the name
         * @return whether every character is invisible
         */
        private static boolean isBlankName(@NotNull final String name) {
            return name.codePoints().allMatch(Author::isInvisible);
        }

        /**
         * Removes the invisible characters at both ends of a name.
         *
         * @param name the name
         * @return the name without them
         */
        @NotNull
        private static String trim(@NotNull final String name) {
            int start = 0;
            int end = name.length();
            while (start < end && isInvisible(name.codePointAt(start))) {
                start += Character.charCount(name.codePointAt(start));
            }
            while (end > start && isInvisible(name.codePointBefore(end))) {
                end -= Character.charCount(name.codePointBefore(end));
            }
            return name.substring(start, end);
        }

        /**
         * Takes the address out of its angle brackets.
         *
         * @param written text from the first opening bracket on
         * @return the address, or {@code null} when the text is anything else
         */
        @Nullable
        private static String address(@NotNull final String written) {
            if (!written.endsWith(">")) {
                return null;
            }
            final String url = written.substring(1, written.length() - 1);
            final int scheme = url.regionMatches(true, 0, "https://", 0, "https://".length()) ? "https://".length()
                    : url.regionMatches(true, 0, "http://", 0, "http://".length()) ? "http://".length() : url.length();
            return scheme < url.length() && url.chars().noneMatch(unit -> unit <= ' ' || unit == '<' || unit == '>'
                    || Character.isWhitespace(unit) || Character.isISOControl(unit)) ? url : null;
        }
    }

    /**
     * One example: a fenced code block of the description whose info string is empty, {@code xini}, or {@code xini}
     * followed by options.
     *
     * <p>Line {@code n} of the example, counted from zero, stands {@code n + 1} lines below the start of the range.
     * This holds only while every line of the block is a {@code ///} line; a plain {@code //} comment line or an
     * attribute line inside the fence is not part of the doc text and shifts the lines below it. The text is
     * expected with LF line ends; a CR before a line feed is dropped.
     *
     * @param info the info string, such as {@code xini,fails=XINI1100}; may be empty
     * @param text the complete example file without the comment marks, each line ended by U+000A
     * @param range the block in the text of the library part, from the opening to the end of the closing fence
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    public record Example(@NotNull String info, @NotNull String text, @NotNull TextRange range) {

        /**
         * Rejects missing components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Example {
            Objects.requireNonNull(info, "info");
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(range, "range");
        }
    }
}
