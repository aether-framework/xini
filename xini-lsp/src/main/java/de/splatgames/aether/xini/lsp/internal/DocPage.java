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

import de.splatgames.aether.nodes.ide.FileRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The parts of a documentation that an editor shows for a name.
 *
 * <p>From the top to the bottom these are where the name is declared, its declaration, its text, one line for each
 * further fact, and the file. An editor that knows the parts lays them out itself; every other one gets
 * {@link #markdown()}. A part without content is left out.
 *
 * @param kind what the name stands for
 * @param place the section, module, type or file that holds the declaration, or {@code null}
 * @param signature the declaration
 * @param deprecated Markdown that says what to use instead, may be empty, or {@code null} for what is not deprecated
 * @param text the documentation as Markdown, may be empty
 * @param summary the first paragraph of the documentation as Markdown on one line, may be empty
 * @param rows further facts by their labels
 * @param foot the file and line of the declaration, or {@code null}
 * @param since version of the language that has the name, or {@code null} for what a user declares
 * @author Erik Pförtner
 * @since 0.2.0
 * @see DocSignature
 */
@ApiStatus.Internal
public record DocPage(@NotNull Kind kind, @Nullable Place place, @NotNull DocSignature signature,
                      @Nullable String deprecated, @NotNull String text, @NotNull String summary,
                      @NotNull @Unmodifiable List<Row> rows, @Nullable Place foot, @Nullable String since) {

    /**
     * Largest number of characters of the Markdown before it is shortened.
     */
    public static final int MAX_MARKDOWN = 4_096;

    /**
     * Largest number of characters with the addresses of the links, which no reader sees.
     */
    private static final int MAX_WITH_ADDRESSES = 8 * MAX_MARKDOWN;

    /**
     * The address of a link behind its text.
     */
    @NotNull
    private static final Pattern ADDRESS = Pattern.compile("]\\(<[^<>\\s]*+>\\)");

    /**
     * Largest number of characters of the facts that stay when the documentation is shortened.
     */
    private static final int MAX_SHORT_ROWS = 1_000;

    /**
     * Largest number of characters of a declaration in a shortened text.
     */
    private static final int MAX_SIGNATURE = 2_048;

    /**
     * Copies the rows.
     *
     * @throws NullPointerException if a required argument is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocPage {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(signature, "signature");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(summary, "summary");
        rows = List.copyOf(Objects.requireNonNull(rows, "rows"));
    }

    /**
     * Creates a documentation without a text.
     *
     * @param kind what the name stands for
     * @param place what holds the declaration, or {@code null}
     * @param signature the declaration
     * @param rows further facts by their labels
     * @param foot the file and line of the declaration, or {@code null}
     * @return the documentation
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static DocPage of(@NotNull final Kind kind, @Nullable final Place place,
                             @NotNull final DocSignature signature, @NotNull final List<Row> rows,
                             @Nullable final Place foot) {
        return new DocPage(kind, place, signature, null, "", "", rows, foot, null);
    }

    /**
     * Replaces the text.
     *
     * @param written the documentation as Markdown
     * @param first the first paragraph of it on one line
     * @return the documentation with the text
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public DocPage withText(@NotNull final String written, @NotNull final String first) {
        return new DocPage(this.kind, this.place, this.signature, this.deprecated, written, first, this.rows,
                this.foot, this.since);
    }

    /**
     * Adds rows below the present ones.
     *
     * @param more the rows
     * @return the documentation with the rows
     * @throws NullPointerException if {@code more} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public DocPage withRows(@NotNull final List<Row> more) {
        final List<Row> all = new ArrayList<>(this.rows);
        all.addAll(Objects.requireNonNull(more, "more"));
        return new DocPage(this.kind, this.place, this.signature, this.deprecated, this.text, this.summary, all,
                this.foot, this.since);
    }

    /**
     * Marks what the documentation describes as deprecated.
     *
     * @param message Markdown that says what to use instead, may be empty
     * @return the documentation with the mark
     * @throws NullPointerException if {@code message} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public DocPage withDeprecated(@NotNull final String message) {
        return new DocPage(this.kind, this.place, this.signature, Objects.requireNonNull(message, "message"),
                this.text, this.summary, this.rows, this.foot, this.since);
    }

    /**
     * Returns the same documentation without the place of the declaration, for a list that says it already.
     *
     * @return the documentation without its place
     */
    @NotNull
    @Contract(pure = true)
    public DocPage withoutPlace() {
        return new DocPage(this.kind, null, this.signature, this.deprecated, this.text, this.summary, this.rows,
                this.foot, this.since);
    }

    /**
     * Writes the documentation as Markdown, for an editor that takes no parts.
     *
     * @return Markdown without a line end at its end, of at most {@link #MAX_MARKDOWN} characters and an ellipsis; the
     *         addresses of links are not counted
     */
    @NotNull
    @Contract(pure = true)
    public String markdown() {
        final List<String> blocks = new ArrayList<>();
        if (this.deprecated != null) {
            blocks.add(("**Deprecated:** " + this.deprecated).strip());
        }
        if (!this.text.isEmpty()) {
            blocks.add(this.text);
        }
        this.rows.forEach(row -> blocks.add(row.markdown()));
        final String full = this.around(this.signature.text(), blocks);
        if (fits(full)) {
            return full;
        }
        final List<String> first = new ArrayList<>();
        if (!this.summary.isEmpty()) {
            first.add(this.summary);
        }
        final int facts = this.rows.stream().mapToInt(row -> shown(row.markdown())).sum();
        if (facts <= MAX_SHORT_ROWS) {
            this.rows.forEach(row -> first.add(row.markdown()));
        }
        int limit = MAX_SIGNATURE;
        String result = this.around(cut(this.signature.text(), limit), first);
        // A text of backticks needs a fence as long as itself, so it is cut until the rest has room.
        while (!fits(result) && limit > 0) {
            limit /= 2;
            result = this.around(cut(this.signature.text(), limit), first);
        }
        return fits(result) ? result : this.around(cut(this.signature.text(), limit), List.of());
    }

    /**
     * Reports whether a text is short enough for an editor.
     *
     * @param markdown the text
     * @return whether it can be shown whole
     */
    private static boolean fits(@NotNull final String markdown) {
        return markdown.length() <= MAX_MARKDOWN
                || markdown.length() <= MAX_WITH_ADDRESSES && shown(markdown) <= MAX_MARKDOWN;
    }

    /**
     * Counts the characters of a text without the addresses of its links.
     *
     * @param markdown the text
     * @return their number
     */
    private static int shown(@NotNull final String markdown) {
        return markdown.length() - ADDRESS.matcher(markdown).results().mapToInt(link -> link.end() - link.start())
                .sum();
    }

    /**
     * Writes the place, the declaration, some blocks and the file.
     *
     * @param declaration the text of the declaration
     * @param blocks the blocks between the declaration and the file
     * @return Markdown
     */
    @NotNull
    private String around(@NotNull final String declaration, @NotNull final List<String> blocks) {
        final List<String> all = new ArrayList<>();
        if (this.place != null) {
            all.add(LibraryMarkdown.plain(this.place.text()));
        }
        final String mark = "`".repeat(Math.max(3, LibraryMarkdown.longestRun(declaration) + 1));
        all.add(mark + "xini\n" + declaration + '\n' + mark);
        if (!blocks.isEmpty()) {
            all.add("---");
            all.addAll(blocks);
        }
        if (this.foot != null) {
            all.add("*" + LibraryMarkdown.plain(this.foot.text()) + "*");
        }
        if (this.since != null) {
            all.add("*Since XINI " + this.since + "*");
        }
        return String.join("\n\n", all);
    }

    /**
     * Shortens a text.
     *
     * @param text the text
     * @param limit largest number of characters in front of the ellipsis
     * @return the text, with an ellipsis if something was cut
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String cut(@NotNull final String text, final int limit) {
        if (text.length() <= limit) {
            return text;
        }
        final int end = limit > 0 && Character.isHighSurrogate(text.charAt(limit - 1)) ? limit - 1 : limit;
        return text.substring(0, end) + "...";
    }

    /**
     * What a name stands for.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public enum Kind {

        /**
         * A function of a script, a section or the library.
         */
        FUNCTION,

        /**
         * A function of a type.
         */
        METHOD,

        /**
         * A constant.
         */
        CONSTANT,

        /**
         * A type of the library or another name for a type.
         */
        TYPE,

        /**
         * A struct.
         */
        STRUCT,

        /**
         * An enum.
         */
        ENUM,

        /**
         * A variant of an enum.
         */
        VARIANT,

        /**
         * A field of a struct or a variant.
         */
        FIELD,

        /**
         * A quantity type.
         */
        QUANTITY,

        /**
         * A unit.
         */
        UNIT,

        /**
         * A key.
         */
        KEY,

        /**
         * A section.
         */
        SECTION,

        /**
         * A check.
         */
        CHECK,

        /**
         * A parameter.
         */
        PARAMETER,

        /**
         * A local variable.
         */
        VARIABLE,

        /**
         * An included file.
         */
        INCLUDE,

        /**
         * A symbol of the preprocessor.
         */
        SYMBOL,

        /**
         * A named file.
         */
        MODULE,

        /**
         * A word of the language.
         */
        WORD;

        /**
         * Returns the name that an editor reads.
         *
         * @return the name in lower case
         */
        @NotNull
        public String id() {
            return this.name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * A text that leads somewhere.
     *
     * @param text the text
     * @param target where it leads, or {@code null}
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Place(@NotNull String text, @Nullable FileRange target) {

        /**
         * Checks the text.
         *
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Place {
            Objects.requireNonNull(text, "text");
        }

        /**
         * Adds a name that the place holds.
         *
         * @param name the name
         * @param inner where the name leads, or {@code null} to keep the present target
         * @return the inner place
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @NotNull
        @Contract(pure = true)
        public Place with(@NotNull final String name, @Nullable final FileRange inner) {
            return new Place(this.text + " › " + Objects.requireNonNull(name, "name"),
                    inner == null ? this.target : inner);
        }
    }

    /**
     * Facts under one label.
     *
     * @param label the label, such as {@code Params}
     * @param entries the facts, at least one
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Row(@NotNull String label, @NotNull @Unmodifiable List<Entry> entries) {

        /**
         * Copies the entries.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Row {
            Objects.requireNonNull(label, "label");
            entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
        }

        /**
         * Creates a row of one fact.
         *
         * @param label the label
         * @param entry the fact
         * @return the row
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract(pure = true)
        public static Row of(@NotNull final String label, @NotNull final Entry entry) {
            return new Row(label, List.of(entry));
        }

        /**
         * Writes the row as Markdown.
         *
         * @return one line for a single fact, otherwise the label and a list
         */
        @NotNull
        private String markdown() {
            if (this.entries.size() == 1) {
                return "**" + this.label + ":** " + this.entries.getFirst().markdown();
            }
            final StringBuilder result = new StringBuilder("**").append(this.label).append(":**\n");
            this.entries.forEach(entry -> result.append("\n- ").append(entry.markdown()));
            return result.toString();
        }
    }

    /**
     * One fact.
     *
     * @param code text that is shown as code, may be empty
     * @param text Markdown behind the code, may be empty
     * @param target where the code leads, or {@code null}
     * @param isMuted whether the fact is less important than others
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Entry(@NotNull String code, @NotNull String text, @Nullable FileRange target, boolean isMuted) {

        /**
         * Checks the texts.
         *
         * @throws NullPointerException if {@code code} or {@code text} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Entry {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(text, "text");
        }

        /**
         * Creates a fact that is code.
         *
         * @param code the code
         * @return the fact
         * @throws NullPointerException if {@code code} is {@code null}
         */
        @NotNull
        @Contract(pure = true)
        public static Entry code(@NotNull final String code) {
            return new Entry(code, "", null, false);
        }

        /**
         * Creates a fact that is a text.
         *
         * @param text the text as Markdown
         * @return the fact
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @NotNull
        @Contract(pure = true)
        public static Entry text(@NotNull final String text) {
            return new Entry("", text, null, false);
        }

        /**
         * Writes the fact as Markdown.
         *
         * @return the code and the text
         */
        @NotNull
        private String markdown() {
            return LibraryMarkdown.code(this.code) + (this.code.isEmpty() || this.text.isEmpty() ? "" : ": ")
                    + this.text;
        }
    }
}
