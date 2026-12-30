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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.SequencedMap;

/**
 * Splits the lines of one doc comment into description, examples and tags.
 *
 * <p>The comment is read once, line by line. A fenced code block hides tag lines, and a blank line, a fence or the
 * start of another Markdown block ends a paragraph. One reader serves one comment.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class LibraryDocReader {

    /**
     * Start of the paragraph that states the cost.
     */
    @NotNull
    private static final String COST = "Cost: ";

    /**
     * Columns of indentation from which a line outside a paragraph is code.
     */
    private static final int INDENTED_CODE = 4;

    /**
     * Fewest marks of a thematic break.
     */
    private static final int MIN_BREAK = 3;

    /**
     * Most digits of a list number.
     */
    private static final int MAX_NUMBER = 9;

    /**
     * Lines of the description as written.
     */
    @NotNull
    private final List<String> description = new ArrayList<>();

    /**
     * Examples found so far.
     */
    @NotNull
    private final List<LibraryDoc.Example> examples = new ArrayList<>();

    /**
     * Tags found so far.
     */
    @NotNull
    private final List<Tag> tags = new ArrayList<>();

    /**
     * Lines that begin like a tag and are none, with the word as written.
     */
    @NotNull
    private final List<LibraryDoc.Tag> misses = new ArrayList<>();

    /**
     * Lines of the paragraph being read, joined by single spaces; empty between paragraphs.
     */
    @NotNull
    private final StringBuilder paragraph = new StringBuilder();

    /**
     * Whether the description has a block already, so that a later paragraph is not the summary.
     */
    private boolean begun;

    /**
     * First paragraph when the description begins with one.
     */
    @NotNull
    private String summary = "";

    /**
     * Text of the first cost paragraph, or {@code null}.
     */
    @Nullable
    private String cost;

    /**
     * Fenced code block being read, or {@code null} outside one.
     */
    @Nullable
    private Fence fence;

    /**
     * Offsets of the lines that belong to a fenced code block, its fences included.
     */
    @NotNull
    private final Set<Integer> code = new HashSet<>();

    /**
     * Creates a reader for one comment.
     */
    private LibraryDocReader() {
    }

    /**
     * Reads the lines of a doc comment.
     *
     * @param lines lines without their comment marks
     * @return the doc comment
     */
    @NotNull
    static LibraryDoc read(@NotNull final List<Line> lines) {
        final LibraryDocReader reader = new LibraryDocReader();
        for (final Line line : lines) {
            reader.accept(line);
        }
        return reader.finish(lines);
    }

    /**
     * Finds the lines of a doc comment that belong to a fenced code block, its fences included.
     *
     * @param lines lines without their comment marks
     * @return the offsets of those lines
     */
    @NotNull
    static Set<Integer> codeLines(@NotNull final List<Line> lines) {
        final LibraryDocReader reader = new LibraryDocReader();
        for (final Line line : lines) {
            reader.accept(line);
        }
        return reader.code;
    }

    /**
     * Finds the tag lines and the lines that look like one in the lines of a doc comment.
     *
     * @param lines lines without their comment marks
     * @return the tags and the near misses in the order written
     */
    @NotNull
    static List<LibraryDoc.Tag> scan(@NotNull final List<Line> lines) {
        final LibraryDocReader reader = new LibraryDocReader();
        for (final Line line : lines) {
            reader.accept(line);
        }
        final List<LibraryDoc.Tag> result = new ArrayList<>();
        for (final Tag tag : reader.tags) {
            result.add(new LibraryDoc.Tag(tag.name(), tag.text().toString(), TextRange.of(tag.start, tag.end),
                    tag.stray, false));
        }
        result.addAll(reader.misses);
        result.sort((left, right) -> Integer.compare(left.range().start(), right.range().start()));
        return List.copyOf(result);
    }

    /**
     * Collects the doc lines of the run of comment and attribute lines around and above an offset.
     *
     * @param text text of the library part
     * @param offset offset on a line of the run, or on the line of the declaration below it
     * @return the {@code ///} lines in the order written
     */
    @NotNull
    static List<Line> linesAbove(@NotNull final String text, final int offset) {
        int top = lineStart(text, offset);
        while (top > 0 && isLeading(text, lineStart(text, top - 1))) {
            top = lineStart(text, top - 1);
        }
        final List<Line> result = new ArrayList<>();
        for (int start = top; start < text.length() && isLeading(text, start); start = lineEnd(text, start) + 1) {
            final int mark = skipBlanks(text, start);
            if (text.startsWith("///", mark) && !text.startsWith("/", mark + 3)) {
                result.add(docLine(text, mark + 3));
            }
        }
        return result;
    }

    /**
     * Collects the inner doc lines of a file header.
     *
     * @param text text of the library part
     * @return the {@code //!} lines in the order written
     */
    @NotNull
    static List<Line> headerLines(@NotNull final String text) {
        final List<Line> result = new ArrayList<>();
        for (int start = 0; start < text.length(); start = lineEnd(text, start) + 1) {
            final int mark = skipBlanks(text, start);
            if (text.startsWith("//!", mark)) {
                result.add(docLine(text, mark + 3));
            } else if (mark < lineEnd(text, start) && text.charAt(mark) != '#' && !text.startsWith("//", mark)) {
                break;
            }
        }
        return result;
    }

    /**
     * Cuts the declaration out of its range.
     *
     * @param text text of the library part
     * @param declaration range inside {@code text}
     * @return the declaration without comments, attributes, common indentation and final semicolon
     */
    @NotNull
    static String head(@NotNull final String text, @NotNull final TextRange declaration) {
        int first = declaration.start();
        while (first < declaration.end()) {
            final int line = lineStart(text, first);
            if (!isLeading(text, line) && skipBlanks(text, first) < lineEnd(text, first)) {
                break;
            }
            first = lineEnd(text, first) + 1;
        }
        if (first >= declaration.end()) {
            return "";
        }
        final int line = lineStart(text, first);
        final int indentation = skipBlanks(text, line) - line;
        final StringBuilder result = new StringBuilder();
        for (int start = first; start < declaration.end(); start = lineEnd(text, start) + 1) {
            final int end = Math.min(lineEnd(text, start), declaration.end());
            final int limit = start == first ? end : Math.min(end, start + indentation);
            if (start != first) {
                result.append('\n');
            }
            result.append(text, Math.min(skipBlanks(text, start), limit), end);
        }
        final String written = result.toString().stripTrailing();
        return written.endsWith(";") ? written.substring(0, written.length() - 1).stripTrailing() : written;
    }

    /**
     * Adds one line to the block it belongs to.
     *
     * @param line next line
     */
    private void accept(@NotNull final Line line) {
        final Fence open = this.fence;
        if (open != null) {
            this.keep(line, true);
            if (open.isClosedBy(line.text())) {
                this.closeFence(open, line.end());
            } else {
                open.add(line.text());
            }
            return;
        }
        final Fence opened = Fence.openedBy(line);
        if (opened != null) {
            this.endParagraph();
            this.begun = true;
            this.keep(line, true);
            this.fence = opened;
            return;
        }
        final Tag tag = Tag.startedBy(line);
        if (tag != null) {
            this.endParagraph();
            this.tags.add(tag);
            return;
        }
        this.miss(line);
        this.keep(line, false);
        if (this.tags.isEmpty()) {
            this.acceptProse(line.text());
        }
    }

    /**
     * Notes a line that begins with {@code @} and a word that is no tag name, such as {@code @Author} or
     * {@code @author:}.
     *
     * @param line line outside a fenced code block that is no tag line
     */
    private void miss(@NotNull final Line line) {
        final String text = line.text();
        final int mark = skipBlanks(text, 0);
        if (!text.startsWith("@", mark) || mark + 1 >= text.length()
                || !Character.isLetter(text.codePointAt(mark + 1))) {
            return;
        }
        final String word = text.substring(mark + 1, wordEnd(text, mark));
        this.misses.add(new LibraryDoc.Tag(word, "", TextRange.of(line.start() + mark,
                line.start() + mark + 1 + word.length()), null, true));
    }

    /**
     * Adds the written line to the last tag, or to the description before the first tag.
     *
     * @param line line to keep
     * @param code whether the line belongs to a fenced code block
     */
    private void keep(@NotNull final Line line, final boolean code) {
        if (code) {
            this.code.add(line.start());
        }
        if (this.tags.isEmpty()) {
            this.description.add(line.text());
        } else {
            this.tags.getLast().take(line, code);
        }
    }

    /**
     * Follows the paragraphs of the description.
     *
     * @param text line outside a fenced code block
     */
    private void acceptProse(@NotNull final String text) {
        if (text.isBlank()) {
            this.endParagraph();
        } else if (!this.paragraph.isEmpty() && endsHeadingOrHeader(text)) {
            this.paragraph.setLength(0);
            this.begun = true;
        } else if (startsOtherBlock(text, this.paragraph.isEmpty())) {
            this.endParagraph();
            this.begun = true;
        } else {
            appendWords(this.paragraph, text);
        }
    }

    /**
     * Ends the paragraph being read, if there is one, and takes the summary or the cost from it.
     */
    private void endParagraph() {
        if (this.paragraph.isEmpty()) {
            return;
        }
        final String text = this.paragraph.toString();
        this.paragraph.setLength(0);
        if (!this.begun) {
            this.summary = text;
            this.begun = true;
        }
        if (this.cost == null && text.startsWith(COST)) {
            final String stated = text.substring(COST.length());
            this.cost = stated.endsWith(".") ? stated.substring(0, stated.length() - 1) : stated;
        }
    }

    /**
     * Ends a fenced code block and keeps it when it is an example of the description.
     *
     * @param closed block that ends
     * @param end offset behind the block
     */
    private void closeFence(@NotNull final Fence closed, final int end) {
        this.fence = null;
        if (this.tags.isEmpty() && closed.isExample()) {
            this.examples.add(new LibraryDoc.Example(closed.info(), closed.content().toString(),
                    TextRange.of(closed.start(), end)));
        }
    }

    /**
     * Ends the open blocks and builds the result. A fence without an end runs to the end of the comment.
     *
     * @param lines all lines of the comment
     * @return the doc comment
     */
    @NotNull
    private LibraryDoc finish(@NotNull final List<Line> lines) {
        this.endParagraph();
        if (this.fence != null) {
            this.closeFence(this.fence, lines.getLast().end());
        }
        final SequencedMap<String, String> parameters = new LinkedHashMap<>();
        final SequencedMap<String, String> traps = new LinkedHashMap<>();
        final List<String> see = new ArrayList<>();
        final List<LibraryDoc.Author> authors = new ArrayList<>();
        String returns = null;
        String since = null;
        for (final Tag tag : this.tags) {
            final String text = tag.text().toString();
            switch (tag.name()) {
                case "param" -> putNamed(parameters, text);
                case "trap" -> putNamed(traps, text);
                case "see" -> see.add(text);
                case "author" -> {
                    final LibraryDoc.Author author = LibraryDoc.Author.of(text);
                    if (author != null) {
                        authors.add(author);
                    }
                }
                case "return" -> returns = returns == null ? text : returns;
                case "since" -> since = since == null ? text : since;
                default -> {
                    // An unknown tag has no place in the result.
                }
            }
        }
        return new LibraryDoc(this.markdown(), this.summary, this.cost, parameters, returns, traps, see, since,
                authors, this.examples);
    }

    /**
     * Joins the description without the blank lines around it.
     *
     * @return the Markdown text
     */
    @NotNull
    private String markdown() {
        int start = 0;
        int end = this.description.size();
        while (start < end && this.description.get(start).isBlank()) {
            start++;
        }
        while (end > start && this.description.get(end - 1).isBlank()) {
            end--;
        }
        return String.join("\n", this.description.subList(start, end));
    }

    /**
     * Splits a tag text into its first word and the rest, and keeps the first entry of each word.
     *
     * @param target map to add to
     * @param text text of the tag
     */
    private static void putNamed(@NotNull final SequencedMap<String, String> target, @NotNull final String text) {
        if (text.isEmpty()) {
            return;
        }
        final int end = wordEnd(text, 0);
        target.putIfAbsent(text.substring(0, end), text.substring(end).strip());
    }

    /**
     * Appends a wrapped line with one space in between. A blank line adds nothing.
     *
     * @param target text to extend
     * @param line line to append
     */
    private static void appendWords(@NotNull final StringBuilder target, @NotNull final String line) {
        final String words = line.strip();
        if (words.isEmpty()) {
            return;
        }
        if (!target.isEmpty()) {
            target.append(' ');
        }
        target.append(words);
    }

    /**
     * Tells whether a line turns the paragraph above it into a setext heading ({@code ====} or {@code ----}) or into
     * the header of a table ({@code --- | ---}).
     *
     * @param text line that is not blank
     * @return whether the paragraph above is no paragraph
     */
    private static boolean endsHeadingOrHeader(@NotNull final String text) {
        final String line = text.strip();
        if (line.chars().allMatch(unit -> unit == '=' || unit == '-')) {
            return true;
        }
        return line.indexOf('-') >= 0 && line.indexOf('|') >= 0
                && line.chars().allMatch(unit -> "-|: \t".indexOf(unit) >= 0);
    }

    /**
     * Tells whether a line is a thematic break: three or more of one of {@code -}, {@code *} and {@code _}.
     *
     * @param line line without leading blanks
     * @return whether the line is a break
     */
    private static boolean isThematicBreak(@NotNull final String line) {
        final String compact = line.replace(" ", "").replace("\t", "");
        return compact.length() >= MIN_BREAK && (compact.chars().allMatch(unit -> unit == '-')
                || compact.chars().allMatch(unit -> unit == '*') || compact.chars().allMatch(unit -> unit == '_'));
    }

    /**
     * Tells whether a line begins a heading, a quote, a table, a list, a thematic break or an indented code block.
     *
     * @param text line that is not blank
     * @param between whether no paragraph is being read; only then an indented line is code and a number other than
     *         one begins a list
     * @return whether the line is not part of a paragraph
     */
    private static boolean startsOtherBlock(@NotNull final String text, final boolean between) {
        final int start = skipBlanks(text, 0);
        final char first = text.charAt(start);
        if (first == '>' || first == '|' || isThematicBreak(text.substring(start))
                || between && text.substring(0, start).replace("\t", "    ").length() >= INDENTED_CODE) {
            return true;
        }
        int end = start;
        if (first == '#') {
            while (end < text.length() && text.charAt(end) == '#') {
                end++;
            }
        } else if (first == '-' || first == '*' || first == '+') {
            end++;
        } else if (Character.isDigit(first)) {
            while (end < text.length() && end - start < MAX_NUMBER && Character.isDigit(text.charAt(end))) {
                end++;
            }
            if (end >= text.length() || (text.charAt(end) != '.' && text.charAt(end) != ')')
                    || !between && !text.substring(start, end).equals("1")) {
                return false;
            }
            end++;
        } else {
            return false;
        }
        return end == text.length() || isBlank(text.charAt(end));
    }

    /**
     * Tells whether a line may stand between a doc comment and its declaration.
     *
     * @param text text of the library part
     * @param start first offset of the line
     * @return whether the line is a comment, or an attribute that stands alone on its line; an attribute that is
     *         followed by its declaration on the same line belongs to the declaration
     */
    private static boolean isLeading(@NotNull final String text, final int start) {
        final int mark = skipBlanks(text, start);
        if (text.startsWith("#[", mark)) {
            int end = lineEnd(text, mark);
            if (end > mark && text.charAt(end - 1) == '\r') {
                end--;
            }
            return text.substring(mark, end).stripTrailing().endsWith("]");
        }
        return text.startsWith("//", mark);
    }

    /**
     * Cuts a doc line behind its comment mark and one blank.
     *
     * @param text text of the library part
     * @param behindMark offset behind the comment mark
     * @return the line
     */
    @NotNull
    private static Line docLine(@NotNull final String text, final int behindMark) {
        final int end = lineEnd(text, behindMark);
        final int content = end > behindMark && text.charAt(end - 1) == '\r' ? end - 1 : end;
        final int start = behindMark < content && isBlank(text.charAt(behindMark)) ? behindMark + 1 : behindMark;
        return new Line(text.substring(start, content), start, end);
    }

    /**
     * Finds the start of a line.
     *
     * @param text text to search
     * @param offset offset on the line
     * @return offset behind the line feed before {@code offset}, or zero
     */
    private static int lineStart(@NotNull final String text, final int offset) {
        return offset == 0 ? 0 : text.lastIndexOf('\n', offset - 1) + 1;
    }

    /**
     * Finds the end of a line.
     *
     * @param text text to search
     * @param offset offset on the line
     * @return offset of its line feed, or the length of the text
     */
    private static int lineEnd(@NotNull final String text, final int offset) {
        final int end = text.indexOf('\n', offset);
        return end < 0 ? text.length() : end;
    }

    /**
     * Skips spaces and tabs.
     *
     * @param text text to search
     * @param offset offset to begin at
     * @return offset of the next other character, or the length of the text
     */
    private static int skipBlanks(@NotNull final String text, final int offset) {
        int result = offset;
        while (result < text.length() && isBlank(text.charAt(result))) {
            result++;
        }
        return result;
    }

    /**
     * Finds the end of a word.
     *
     * @param text text to search
     * @param offset offset to begin at
     * @return offset of the next space or tab, or the length of the text
     */
    private static int wordEnd(@NotNull final String text, final int offset) {
        int result = offset;
        while (result < text.length() && !isBlank(text.charAt(result))) {
            result++;
        }
        return result;
    }

    /**
     * Recognises the blanks of the language.
     *
     * @param unit character to test
     * @return whether it is a space or a tab
     */
    private static boolean isBlank(final char unit) {
        return unit == ' ' || unit == '\t';
    }

    /**
     * One line of a doc comment.
     *
     * @param text line without its comment mark and without the one blank behind the mark
     * @param start offset of {@code text} in the library part
     * @param end offset of the line end in the library part
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Line(@NotNull String text, int start, int end) {
    }

    /**
     * One tag with the words collected for it.
     *
     * <p>The text of an {@code @author} tag ends at the first blank line or fenced code block below it; what follows
     * is no part of the name and is noted as {@code stray}. Every other tag takes all lines up to the next tag.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Tag {

        /**
         * Tag name without {@code @}.
         */
        @NotNull
        private final String name;

        /**
         * Words of the tag, extended by the lines below it.
         */
        @NotNull
        private final StringBuilder text;

        /**
         * Offset of the {@code @}.
         */
        private final int start;

        /**
         * Offset behind the tag line.
         */
        private final int end;

        /**
         * Whether the text has ended, after a blank line or a code block, for a tag that ends there.
         */
        private boolean closed;

        /**
         * Range of the first line below the end of the text, or {@code null}.
         */
        @Nullable
        private TextRange stray;

        /**
         * Creates a tag.
         *
         * @param name tag name without {@code @}
         * @param text words of the tag line
         * @param start offset of the {@code @}
         * @param end offset behind the tag line
         */
        private Tag(@NotNull final String name, @NotNull final StringBuilder text, final int start, final int end) {
            this.name = name;
            this.text = text;
            this.start = start;
            this.end = end;
        }

        /**
         * Returns the tag name.
         *
         * @return the name without {@code @}
         */
        @NotNull
        private String name() {
            return this.name;
        }

        /**
         * Returns the words of the tag.
         *
         * @return the text collected so far
         */
        @NotNull
        private StringBuilder text() {
            return this.text;
        }

        /**
         * Takes a line below the tag line.
         *
         * @param line the line
         * @param code whether it belongs to a fenced code block
         */
        private void take(@NotNull final Line line, final boolean code) {
            if (!this.name.equals("author")) {
                appendWords(this.text, line.text());
            } else if (line.text().isBlank()) {
                this.closed = true;
            } else if (code || this.closed) {
                this.closed = true;
                if (this.stray == null) {
                    this.stray = TextRange.of(line.start(), line.start() + line.text().stripTrailing().length());
                }
            } else {
                appendWords(this.text, line.text());
            }
        }

        /**
         * Recognises a tag line.
         *
         * @param line line outside a fenced code block
         * @return the tag, or {@code null} when the line is none
         */
        @Nullable
        private static Tag startedBy(@NotNull final Line line) {
            final String text = line.text();
            final int mark = skipBlanks(text, 0);
            if (!text.startsWith("@", mark)) {
                return null;
            }
            final int end = wordEnd(text, mark);
            for (int index = mark + 1; index < end; index++) {
                if (text.charAt(index) < 'a' || text.charAt(index) > 'z') {
                    return null;
                }
            }
            if (end == mark + 1) {
                return null;
            }
            final StringBuilder words = new StringBuilder();
            appendWords(words, text.substring(end));
            return new Tag(text.substring(mark + 1, end), words, line.start() + mark,
                    line.start() + text.stripTrailing().length());
        }
    }

    /**
     * A fenced code block whose end is not read yet.
     *
     * @param mark character of the fence, a backtick or a tilde
     * @param length number of marks; the closing fence has at least as many
     * @param indentation blanks before the fence, which its lines lose as well
     * @param info info string
     * @param start offset of the first mark in the library part
     * @param content lines read so far
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Fence(char mark, int length, int indentation, @NotNull String info, int start,
                         @NotNull StringBuilder content) {

        /**
         * Fewest marks that make a fence, and the first indentation too deep for one.
         */
        private static final int MARKS = 3;

        /**
         * Recognises an opening fence.
         *
         * @param line line outside a fenced code block
         * @return the opened block, or {@code null} when the line opens none
         */
        @Nullable
        private static Fence openedBy(@NotNull final Line line) {
            final String text = line.text();
            final int indentation = skipBlanks(text, 0);
            if (indentation > MARKS || indentation == text.length()) {
                return null;
            }
            final char mark = text.charAt(indentation);
            final int end = marksEnd(text, indentation, mark);
            if ((mark != '`' && mark != '~') || end - indentation < MARKS) {
                return null;
            }
            final String info = text.substring(end).strip();
            if (mark == '`' && info.indexOf('`') >= 0) {
                return null;
            }
            return new Fence(mark, end - indentation, indentation, info, line.start() + indentation,
                    new StringBuilder());
        }

        /**
         * Tells whether a line ends this block.
         *
         * @param text line to test
         * @return whether it is a closing fence
         */
        private boolean isClosedBy(@NotNull final String text) {
            final int start = skipBlanks(text, 0);
            final int end = marksEnd(text, start, this.mark);
            return start <= MARKS && end - start >= this.length && skipBlanks(text, end) == text.length();
        }

        /**
         * Adds one line of the block.
         *
         * @param text line as written
         */
        private void add(@NotNull final String text) {
            this.content.append(text, Math.min(this.indentation, skipBlanks(text, 0)), text.length()).append('\n');
        }

        /**
         * Tells whether the info string marks the block as XINI.
         *
         * @return whether the block is an example
         */
        private boolean isExample() {
            return this.info.isEmpty() || this.info.equals("xini") || this.info.startsWith("xini,");
        }

        /**
         * Finds the end of a run of marks.
         *
         * @param text line to search
         * @param start offset of the first mark
         * @param mark character of the run
         * @return offset behind the run
         */
        private static int marksEnd(@NotNull final String text, final int start, final char mark) {
            int result = start;
            while (result < text.length() && text.charAt(result) == mark) {
                result++;
            }
            return result;
        }
    }
}
