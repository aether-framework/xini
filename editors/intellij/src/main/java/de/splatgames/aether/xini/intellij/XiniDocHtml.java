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

package de.splatgames.aether.xini.intellij;

import com.intellij.lang.documentation.DocumentationMarkup;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Writes a documentation comment as the HTML that the IDE shows in place of it.
 *
 * <p>The comment may come from a file nobody has checked. So every character of it is written as text: HTML in a comment
 * is shown and not run, and an image is never loaded. Only links to {@code http} and {@code https} pages lead out of the
 * IDE, and only when somebody clicks them.
 *
 * <p>Understood are paragraphs, lists, headings, code blocks, code, bold and italic text, links, and the tags of XINI.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniDocHtml {

    /**
     * Number of characters of the mark before each line, {@code ///} or {@code //!}.
     */
    private static final int MARK = 3;

    /**
     * Greatest depth of lists inside lists; what is nested deeper is shown as text.
     */
    private static final int MAX_DEPTH = 8;

    /**
     * Greatest length of a name in square brackets.
     */
    private static final int MAX_NAME = 200;

    /**
     * Greatest length of the address of a page.
     */
    private static final int MAX_ADDRESS = 2000;

    /**
     * Characters a backslash may precede to take their meaning away.
     */
    @NotNull
    private static final String PUNCTUATION = "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~";

    /**
     * Text of the file.
     */
    @NotNull
    private final CharSequence text;

    /**
     * Source of the addresses of names.
     */
    @NotNull
    private final Links links;

    /**
     * HTML written so far.
     */
    @NotNull
    private final StringBuilder html = new StringBuilder();

    /**
     * Called once per block; what it throws ends the work.
     */
    @NotNull
    private Runnable checkpoint = () -> { };

    /**
     * Creates a writer for one comment.
     *
     * @param text text of the file
     * @param links source of the addresses of names
     */
    private XiniDocHtml(@NotNull final CharSequence text, @NotNull final Links links) {
        this.text = text;
        this.links = links;
    }

    /**
     * Knows where a name in a comment leads.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @FunctionalInterface
    interface Links {

        /**
         * Returns the address for a name.
         *
         * @param start offset of the name in the file
         * @param end end of the name
         * @return the address, or {@code null} when the name leads nowhere
         */
        @Nullable
        String address(int start, int end);
    }

    /**
     * Writes one comment.
     *
     * @param text text of the file
     * @param comment place of the comment in it
     * @param links source of the addresses of names
     * @return the HTML, empty for a comment without text
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static String render(@NotNull final CharSequence text, @NotNull final XiniDocComments.Comment comment,
                         @NotNull final Links links) {
        return render(text, comment, links, () -> { });
    }

    /**
     * Writes one comment and looks for cancellation once per block.
     *
     * @param text text of the file
     * @param comment place of the comment in it
     * @param links source of the addresses of names
     * @param checkpoint called once per block; what it throws ends the work
     * @return the HTML, empty for a comment without text
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static String render(@NotNull final CharSequence text, @NotNull final XiniDocComments.Comment comment,
                         @NotNull final Links links, @NotNull final Runnable checkpoint) {
        final XiniDocHtml writer =
                new XiniDocHtml(Objects.requireNonNull(text, "text"), Objects.requireNonNull(links, "links"));
        writer.checkpoint = Objects.requireNonNull(checkpoint, "checkpoint");
        writer.write(writer.lines(comment.start(), comment.end()), comment.since());
        return writer.html.toString();
    }

    /**
     * Takes the marks away.
     *
     * @param start offset of the first mark
     * @param end end of the last line
     * @return the content of each line, without one space behind the mark and without blanks at its end
     */
    @NotNull
    private List<Line> lines(final int start, final int end) {
        final List<Line> lines = new ArrayList<>();
        int at = start;
        while (at < end) {
            int stop = at;
            while (stop < end && this.text.charAt(stop) != '\n' && this.text.charAt(stop) != '\r') {
                stop++;
            }
            int from = Math.min(this.skipBlanks(at, stop) + MARK, stop);
            if (from < stop && this.text.charAt(from) == ' ') {
                from++;
            }
            int to = stop;
            while (to > from && isBlank(this.text.charAt(to - 1))) {
                to--;
            }
            lines.add(new Line(from, to));
            final boolean pair = stop + 1 < end && this.text.charAt(stop) == '\r' && this.text.charAt(stop + 1) == '\n';
            at = stop + (pair ? 2 : 1);
        }
        return lines;
    }

    /**
     * Writes the description and the sections of the tags.
     *
     * @param lines content of the comment
     * @param since version of XINI from the attributes, or {@code null}
     */
    private void write(@NotNull final List<Line> lines, @Nullable final String since) {
        final List<Line> description = new ArrayList<>();
        final Map<Tag, List<List<Line>>> sections = new EnumMap<>(Tag.class);
        List<Line> current = description;
        Line fence = null;
        for (final Line line : lines) {
            final Tag tag = fence == null ? this.tag(line) : null;
            if (tag != null) {
                current = new ArrayList<>();
                sections.computeIfAbsent(tag, key -> new ArrayList<>()).add(current);
                final int from = this.skipBlanks(line.start, line.end) + tag.word.length();
                current.add(new Line(this.skipBlanks(from, line.end), line.end));
                continue;
            }
            fence = this.fenceAfter(fence, line);
            // The text of a tag is one paragraph, as the language server reads it; only code keeps its empty lines.
            if (current == description || fence != null || line.start < line.end
                    || current.stream().anyMatch(kept -> this.item(kept) != null)) {
                current.add(line);
            }
        }
        sections.values().forEach(entries ->
                entries.removeIf(entry -> entry.stream().allMatch(line -> line.start >= line.end)));
        sections.values().removeIf(List::isEmpty);
        if (since != null) {
            sections.computeIfAbsent(Tag.SINCE, key -> new ArrayList<>());
        }
        this.writeContent(description);
        if (!sections.isEmpty()) {
            this.html.append(DocumentationMarkup.SECTIONS_START);
            sections.forEach((tag, entries) -> this.writeSection(tag, entries, since));
            this.html.append(DocumentationMarkup.SECTIONS_END);
        }
    }

    /**
     * Writes the description, unless it is empty.
     *
     * @param lines lines before the first tag
     */
    private void writeContent(@NotNull final List<Line> lines) {
        this.html.append(DocumentationMarkup.CONTENT_START);
        final int before = this.html.length();
        this.writeBlocks(lines, 0);
        if (this.html.length() == before) {
            this.html.setLength(0);
        } else {
            this.html.append(DocumentationMarkup.CONTENT_END);
        }
    }

    /**
     * Writes all texts of one tag.
     *
     * @param tag the tag
     * @param entries its texts in the order of the comment
     * @param since version of XINI from the attributes, or {@code null}
     */
    private void writeSection(@NotNull final Tag tag, @NotNull final List<List<Line>> entries,
                              @Nullable final String since) {
        this.html.append(DocumentationMarkup.SECTION_HEADER_START).append(entries.size() > 1 ? tag.titles : tag.title)
                .append(DocumentationMarkup.SECTION_SEPARATOR);
        if (tag == Tag.SINCE && since != null) {
            this.html.append("<p>XINI ");
            escape(this.html, since);
            this.html.append("</p>");
        }
        for (final List<Line> entry : entries) {
            this.html.append("<p>");
            switch (tag) {
                case AUTHOR -> this.writeAuthor(entry);
                case RETURN, SINCE -> this.writeBlocks(entry, 0);
                case PARAM, THROWS, TRAP, SEE -> this.writeNamed(tag, entry);
            }
            this.html.append("</p>");
        }
        this.html.append(DocumentationMarkup.SECTION_END).append("</tr>");
    }

    /**
     * Writes the name of an author, with a link when a page follows it in angle brackets.
     *
     * @param lines text of the tag
     */
    private void writeAuthor(@NotNull final List<Line> lines) {
        final StringBuilder joined = new StringBuilder();
        for (final Line line : lines) {
            final int start = this.skipBlanks(line.start, line.end);
            if (start < line.end) {
                joined.append(joined.isEmpty() ? "" : " ").append(this.text, start, line.end);
            }
        }
        final String author = joined.toString();
        final int bracket = author.lastIndexOf('<');
        final String name = bracket > 0 ? author.substring(0, bracket).strip() : "";
        final String address = !name.isEmpty() && author.endsWith(">")
                ? author.substring(bracket + 1, author.length() - 1) : "";
        if (isPage(address)) {
            writePage(this.html, address, name);
        } else {
            escape(this.html, author);
        }
    }

    /**
     * Writes the text of a tag that begins with a name.
     *
     * @param tag the tag
     * @param lines its text, the first line from behind the tag
     */
    private void writeNamed(@NotNull final Tag tag, @NotNull final List<Line> lines) {
        final Line first = lines.getFirst();
        int end = first.start;
        while (end < first.end && !isBlank(this.text.charAt(end))) {
            end++;
        }
        if (tag == Tag.SEE && !(this.isName(first.start, end) && (end == first.end && lines.size() == 1
                || this.text.subSequence(first.start, end).toString().contains("::")))) {
            this.writeBlocks(lines, 0);
            return;
        }
        this.writeName(first.start, end, tag == Tag.SEE || tag == Tag.THROWS);
        final List<Line> rest = new ArrayList<>(lines);
        rest.set(0, new Line(this.skipBlanks(end, first.end), first.end));
        if (rest.stream().anyMatch(line -> line.start < line.end)) {
            this.html.append(" \u2013 ");
            this.writeBlocks(rest, 0);
        }
    }

    /**
     * Returns the tag a line begins with.
     *
     * @param line line outside a code block
     * @return the tag, or {@code null} for other text and for a tag without text, which is text itself
     */
    @Nullable
    private Tag tag(@NotNull final Line line) {
        final int start = this.skipBlanks(line.start, line.end);
        if (start == line.end || this.text.charAt(start) != '@') {
            return null;
        }
        for (final Tag tag : Tag.values()) {
            final int end = start + tag.word.length();
            if (end <= line.end && tag.word.contentEquals(this.text.subSequence(start, end))
                    && end < line.end && isBlank(this.text.charAt(end))) {
                return tag;
            }
        }
        return null;
    }

    /**
     * Writes paragraphs, lists, headings and code blocks. The first paragraph has no element of its own.
     *
     * @param lines lines to write
     * @param depth number of lists around them
     */
    private void writeBlocks(@NotNull final List<Line> lines, final int depth) {
        final int before = this.html.length();
        final List<Line> paragraph = new ArrayList<>();
        int index = 0;
        while (index < lines.size()) {
            this.checkpoint.run();
            final Line line = lines.get(index);
            final int level = this.headingLevel(line);
            final Item item = depth < MAX_DEPTH ? this.item(line) : null;
            if (line.start >= line.end) {
                this.writeParagraph(paragraph, before);
                index++;
            } else if (this.fenceAfter(null, line) != null) {
                this.writeParagraph(paragraph, before);
                index = this.writeCode(lines, index);
            } else if (level > 0) {
                this.writeParagraph(paragraph, before);
                this.html.append("<p><b>");
                this.writeInline(List.of(new Line(this.skipBlanks(line.start, line.end) + level + 1, line.end)));
                this.html.append("</b></p>");
                index++;
            } else if (item != null && (paragraph.isEmpty() || !item.ordered || item.number == 1)) {
                this.writeParagraph(paragraph, before);
                index = this.writeList(lines, index, item, depth);
            } else {
                paragraph.add(line);
                index++;
            }
        }
        this.writeParagraph(paragraph, before);
    }

    /**
     * Writes the lines of a paragraph and forgets them.
     *
     * @param lines lines of the paragraph, none when there is no paragraph
     * @param before length of the HTML before the first block
     */
    private void writeParagraph(@NotNull final List<Line> lines, final int before) {
        if (lines.isEmpty()) {
            return;
        }
        final boolean first = this.html.length() == before;
        this.html.append(first ? "" : "<p>");
        this.writeInline(lines);
        this.html.append(first ? "" : "</p>");
        lines.clear();
    }

    /**
     * Writes a code block.
     *
     * @param lines all lines
     * @param index index of the line that opens the block
     * @return index of the first line behind the block
     */
    private int writeCode(@NotNull final List<Line> lines, final int index) {
        final Line opening = lines.get(index);
        final int indent = this.skipBlanks(opening.start, opening.end) - opening.start;
        this.html.append("<pre><code>");
        int next = index + 1;
        while (next < lines.size() && this.fenceAfter(opening, lines.get(next)) != null) {
            final Line line = lines.get(next);
            this.html.append(next == index + 1 ? "" : "\n");
            final int from = Math.min(this.skipBlanks(line.start, line.end), line.start + indent);
            this.escape(from, line.end);
            next++;
        }
        this.html.append("</code></pre>");
        return Math.min(next + 1, lines.size());
    }

    /**
     * Writes a list.
     *
     * @param lines all lines
     * @param index index of the line of the first item
     * @param first the first item
     * @param depth number of lists around this one
     * @return index of the first line behind the list
     */
    private int writeList(@NotNull final List<Line> lines, final int index, @NotNull final Item first,
                          final int depth) {
        this.html.append(first.ordered ? first.number == 1 ? "<ol>" : "<ol start=\"" + first.number + "\">" : "<ul>");
        int next = index;
        Item item = first;
        while (item != null) {
            final List<Line> content = new ArrayList<>();
            content.add(new Line(item.content, lines.get(next).end));
            next = this.collectItem(lines, next, item.content - lines.get(next).start, content);
            this.html.append("<li>");
            this.writeBlocks(content, depth + 1);
            this.html.append("</li>");
            final Item following = next < lines.size() ? this.item(lines.get(next)) : null;
            item = following != null && following.ordered == first.ordered ? following : null;
        }
        this.html.append(first.ordered ? "</ol>" : "</ul>");
        return next;
    }

    /**
     * Collects the lines that belong to an item of a list.
     *
     * @param lines all lines
     * @param index index of the line of the item
     * @param indent number of characters before the text of the item
     * @param content receives the lines, without the indent
     * @return index of the first line that is not empty and does not belong to the item
     */
    private int collectItem(@NotNull final List<Line> lines, final int index, final int indent,
                            @NotNull final List<Line> content) {
        boolean blank = false;
        int next = index + 1;
        for (; next < lines.size(); next++) {
            final Line line = lines.get(next);
            if (line.start >= line.end) {
                blank = true;
                continue;
            }
            final int blanks = this.skipBlanks(line.start, line.end) - line.start;
            final boolean plain = this.item(line) == null && this.headingLevel(line) == 0
                    && this.fenceAfter(null, line) == null;
            if (blanks < indent && (blank || !plain)) {
                break;
            }
            if (blank) {
                content.add(new Line(line.start, line.start));
                blank = false;
            }
            content.add(new Line(line.start + Math.min(blanks, indent), line.end));
        }
        return next;
    }

    /**
     * Returns the item of a list a line begins.
     *
     * @param line line outside a code block
     * @return the item, or {@code null}
     */
    @Nullable
    private Item item(@NotNull final Line line) {
        final int start = this.skipBlanks(line.start, line.end);
        int at = start;
        while (at < line.end && at - start < 9 && this.text.charAt(at) >= '0' && this.text.charAt(at) <= '9') {
            at++;
        }
        if (at + 1 >= line.end || !isBlank(this.text.charAt(at + 1))
                || (at == start ? "-*+" : ".)").indexOf(this.text.charAt(at)) < 0) {
            return null;
        }
        final boolean ordered = at > start;
        return new Item(this.skipBlanks(at + 1, line.end), ordered,
                ordered ? Integer.parseInt(this.text.subSequence(start, at).toString()) : 0);
    }

    /**
     * Returns the level of the heading a line contains.
     *
     * @param line line outside a code block
     * @return a number from one to six, or zero for other text
     */
    private int headingLevel(@NotNull final Line line) {
        final int start = this.skipBlanks(line.start, line.end);
        final int level = this.run(start, line.end, '#');
        return level <= 6 && level > 0 && start + level < line.end && this.text.charAt(start + level) == ' ' ? level : 0;
    }

    /**
     * Returns the fence of the code block that is open behind a line.
     *
     * @param fence line that opened the present code block, or {@code null} outside one
     * @param line the line
     * @return the line that opened the block, or {@code null} when none is open
     */
    @Nullable
    private Line fenceAfter(@Nullable final Line fence, @NotNull final Line line) {
        final int start = this.skipBlanks(line.start, line.end);
        final char sign = start < line.end ? this.text.charAt(start) : ' ';
        final int length = sign == '`' || sign == '~' ? this.run(start, line.end, sign) : 0;
        if (fence != null) {
            final int opening = this.skipBlanks(fence.start, fence.end);
            final boolean closes = length >= 3 && sign == this.text.charAt(opening)
                    && length >= this.run(opening, fence.end, sign) && start + length == line.end;
            return closes ? null : fence;
        }
        if (length < 3) {
            return null;
        }
        for (int at = start + length; at < line.end; at++) {
            if (this.text.charAt(at) == '`') {
                return null;
            }
        }
        return line;
    }

    /**
     * Writes text with its formatting.
     *
     * @param lines lines of one paragraph
     */
    private void writeInline(@NotNull final List<Line> lines) {
        new Inline(lines).write();
    }

    /**
     * Writes a name as code, with a link when it leads somewhere.
     *
     * @param start offset of the name
     * @param end end of the name
     * @param linked whether to ask for an address
     */
    private void writeName(final int start, final int end, final boolean linked) {
        final String address = linked && start < end ? this.links.address(start, end) : null;
        if (address != null) {
            this.html.append("<a href=\"");
            escape(this.html, address);
            this.html.append("\">");
        }
        this.html.append("<code>");
        this.escape(start, end);
        this.html.append(address == null ? "</code>" : "</code></a>");
    }

    /**
     * Tests whether a part of the text is a name, like {@code min()}, {@code Value} or {@code List::push}.
     *
     * @param start offset of the part
     * @param end end of the part
     * @return whether it is a name
     */
    private boolean isName(final int start, final int end) {
        int stop = end;
        if (end - start > 2 && this.text.charAt(end - 2) == '(' && this.text.charAt(end - 1) == ')') {
            stop = end - 2;
        }
        boolean first = true;
        for (int at = start; at < stop; at++) {
            final char current = this.text.charAt(at);
            if (!first && current == ':' && at + 2 < stop && this.text.charAt(at + 1) == ':') {
                at++;
                first = true;
            } else if (first ? !Character.isLetter(current) && current != '_' : !isWord(current)) {
                return false;
            } else {
                first = false;
            }
        }
        return !first;
    }

    /**
     * Writes a part of the file as text.
     *
     * @param start offset of the part
     * @param end end of the part
     */
    private void escape(final int start, final int end) {
        if (start < end) {
            escape(this.html, this.text.subSequence(start, end));
        }
    }

    /**
     * Writes characters so that none of them has a meaning in HTML.
     *
     * @param html receives the text
     * @param text characters to write
     */
    private static void escape(@NotNull final StringBuilder html, @NotNull final CharSequence text) {
        for (int index = 0; index < text.length(); index++) {
            final char current = text.charAt(index);
            switch (current) {
                case '&' -> html.append("&amp;");
                case '<' -> html.append("&lt;");
                case '>' -> html.append("&gt;");
                case '"' -> html.append("&quot;");
                default -> html.append(current);
            }
        }
    }

    /**
     * Writes a link to a page.
     *
     * @param html receives the link
     * @param address address of the page
     * @param title text of the link
     */
    private static void writePage(@NotNull final StringBuilder html, @NotNull final String address,
                                  @NotNull final String title) {
        html.append("<a href=\"");
        escape(html, address);
        html.append("\">");
        escape(html, title);
        html.append("</a>");
    }

    /**
     * Tests whether an address belongs to a page that a browser may open.
     *
     * @param address address from the comment
     * @return whether it is a valid address with {@code http} or {@code https} and a host
     */
    private static boolean isPage(@NotNull final String address) {
        if (address.length() > MAX_ADDRESS || !address.toLowerCase(Locale.ROOT).startsWith("http")) {
            return false;
        }
        try {
            final URI uri = new URI(address);
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null;
        } catch (final URISyntaxException noAddress) {
            return false;
        }
    }

    /**
     * Returns the number of equal characters in a row.
     *
     * @param start offset of the first one
     * @param end end of the part to look at
     * @param sign the character
     * @return the number, zero when the part begins with another character
     */
    private int run(final int start, final int end, final char sign) {
        int at = start;
        while (at < end && this.text.charAt(at) == sign) {
            at++;
        }
        return at - start;
    }

    /**
     * Returns the first place that is not blank.
     *
     * @param start offset to begin at
     * @param end end of the part to look at
     * @return the place, at most the end
     */
    private int skipBlanks(final int start, final int end) {
        int at = start;
        while (at < end && isBlank(this.text.charAt(at))) {
            at++;
        }
        return at;
    }

    /**
     * Tests whether a character is a space or a tab.
     *
     * @param character character to test
     * @return whether it is blank
     */
    private static boolean isBlank(final char character) {
        return character == ' ' || character == '\t';
    }

    /**
     * Tests whether a character belongs to a word.
     *
     * @param character character to test
     * @return whether it is a letter, a digit or an underscore
     */
    private static boolean isWord(final char character) {
        return Character.isLetterOrDigit(character) || character == '_';
    }

    /**
     * The tags with a section of their own, in the order of the sections.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private enum Tag {

        /**
         * A parameter.
         */
        PARAM("@param", "Params:", "Params:"),

        /**
         * The result.
         */
        RETURN("@return", "Returns:", "Returns:"),

        /**
         * An error the caller may see.
         */
        THROWS("@throws", "Throws:", "Throws:"),

        /**
         * A condition that ends the script.
         */
        TRAP("@trap", "Traps:", "Traps:"),

        /**
         * A person who has written the file or the declaration.
         */
        AUTHOR("@author", "Author:", "Authors:"),

        /**
         * The version that has brought the declaration.
         */
        SINCE("@since", "Since:", "Since:"),

        /**
         * Something to read next.
         */
        SEE("@see", "See also:", "See also:");

        /**
         * The tag as it is written.
         */
        @NotNull
        private final String word;

        /**
         * Title of the section with one text.
         */
        @NotNull
        private final String title;

        /**
         * Title of the section with several texts.
         */
        @NotNull
        private final String titles;

        /**
         * Creates a tag.
         *
         * @param word the tag as it is written
         * @param title title of the section with one text
         * @param titles title of the section with several texts
         */
        Tag(@NotNull final String word, @NotNull final String title, @NotNull final String titles) {
            this.word = word;
            this.title = title;
            this.titles = titles;
        }
    }

    /**
     * A part of a line in the file.
     *
     * @param start offset of its first character
     * @param end end of its last character; an empty line has none
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Line(int start, int end) {
    }

    /**
     * The beginning of an item of a list.
     *
     * @param content offset of its text
     * @param ordered whether it has a number
     * @param number the number of an ordered item, zero for the others
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Item(int content, boolean ordered, int number) {
    }

    /**
     * Writes the text of one paragraph with its formatting.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private final class Inline {

        /**
         * The lines, joined by one space each.
         */
        @NotNull
        private final StringBuilder line = new StringBuilder();

        /**
         * Offset in the file for each character.
         */
        private final int @NotNull [] offsets;

        /**
         * Parts of the HTML; the sign that may open bold or italic text is a part of its own.
         */
        @NotNull
        private final List<String> parts = new ArrayList<>();

        /**
         * Text since the last part.
         */
        @NotNull
        private final StringBuilder plain = new StringBuilder();

        /**
         * Index of the part that may open italic text with a star, bold text with stars, and the same with underscores;
         * {@code -1} for none.
         */
        private final int @NotNull [] openers = {-1, -1, -1, -1};

        /**
         * Lengths of rows of backticks that do not occur again.
         */
        @NotNull
        private final Set<Integer> unclosed = new HashSet<>();

        /**
         * Index of the next character.
         */
        private int position;

        /**
         * Joins the lines.
         *
         * @param lines lines of one paragraph
         */
        private Inline(@NotNull final List<Line> lines) {
            int length = 0;
            for (final Line part : lines) {
                length += Math.max(part.end - part.start, 0) + 1;
            }
            this.offsets = new int[length + 1];
            for (final Line part : lines) {
                final int start = XiniDocHtml.this.skipBlanks(part.start, part.end);
                if (start >= part.end) {
                    continue;
                }
                if (!this.line.isEmpty()) {
                    this.offsets[this.line.length()] = start;
                    this.line.append(' ');
                }
                for (int at = start; at < part.end; at++) {
                    this.offsets[this.line.length()] = at;
                    this.line.append(XiniDocHtml.this.text.charAt(at));
                }
            }
        }

        /**
         * Writes the paragraph.
         */
        private void write() {
            while (this.position < this.line.length()) {
                final char current = this.line.charAt(this.position);
                if (current == '`') {
                    this.writeCode();
                } else if (current == '*' || current == '_') {
                    this.writeEmphasis(current);
                } else if (current != '[' || !this.writeLink()) {
                    if (current == '\\' && PUNCTUATION.indexOf(this.at(this.position + 1)) >= 0) {
                        this.position++;
                    }
                    this.plain.append(this.line.charAt(this.position));
                    this.position++;
                }
            }
            this.flush();
            for (final String part : this.parts) {
                XiniDocHtml.this.html.append(part);
            }
        }

        /**
         * Writes code in backticks, or the backticks when their counterpart is missing.
         */
        private void writeCode() {
            final int length = this.run(this.position);
            final int start = this.position + length;
            int end = this.unclosed.contains(length) ? this.line.length() : start;
            while (end < this.line.length()) {
                final int other = this.line.charAt(end) == '`' ? this.run(end) : 0;
                if (other == length) {
                    break;
                }
                end += Math.max(other, 1);
            }
            if (end >= this.line.length()) {
                this.unclosed.add(length);
                this.plain.append(this.line, this.position, start);
                this.position = start;
                return;
            }
            this.position = end + length;
            String code = this.line.substring(start, end);
            if (code.length() > 2 && code.startsWith(" ") && code.endsWith(" ") && !code.isBlank()) {
                code = code.substring(1, code.length() - 1);
            }
            this.flush();
            final StringBuilder shown = new StringBuilder("<code>");
            escape(shown, code);
            this.parts.add(shown.append("</code>").toString());
        }

        /**
         * Reads a row of stars or underscores, which opens or closes bold and italic text or is text itself.
         *
         * @param sign the star or the underscore
         */
        private void writeEmphasis(final char sign) {
            int length = this.run(this.position);
            final char before = this.at(this.position - 1);
            final char after = this.at(this.position + length);
            final boolean star = sign == '*';
            final boolean opens = after != '\0' && !isBlank(after) && (star || !isWord(before));
            final boolean closes = before != '\0' && !isBlank(before) && (star || !isWord(after));
            final int italic = star ? 0 : 2;
            final int bold = italic + 1;
            this.position += length;
            this.flush();
            while (length > 0) {
                if (closes && (length != 2 || this.openers[bold] < 0)
                        && this.openers[italic] > this.openers[bold] && this.close(italic, "i")) {
                    length--;
                } else if (closes && length > 1 && this.close(bold, "b")) {
                    length -= 2;
                } else if (closes && this.close(italic, "i")) {
                    length--;
                } else {
                    final int size = Math.min(length, 2);
                    if (opens) {
                        this.openers[size == 2 ? bold : italic] = this.parts.size();
                    }
                    this.parts.add(String.valueOf(sign).repeat(size));
                    length -= size;
                }
            }
        }

        /**
         * Closes bold or italic text.
         *
         * @param kind index of its opening sign
         * @param element name of its element
         * @return whether there was an opening sign with text behind it
         */
        private boolean close(final int kind, @NotNull final String element) {
            final int opener = this.openers[kind];
            if (opener < 0 || opener == this.parts.size() - 1) {
                return false;
            }
            this.parts.set(opener, "<" + element + ">");
            this.parts.add("</" + element + ">");
            for (int other = 0; other < this.openers.length; other++) {
                // A sign inside the closed text can no longer open anything.
                if (this.openers[other] >= opener) {
                    this.openers[other] = -1;
                }
            }
            return true;
        }

        /**
         * Writes a name in square brackets or a link to a page.
         *
         * @return whether there was one; otherwise the bracket is text
         */
        private boolean writeLink() {
            final char before = this.at(this.position - 1);
            if (isWord(before) || before == ']' || before == '!') {
                return false;
            }
            int end = this.position + 1;
            final int limit = Math.min(this.line.length(), end + MAX_NAME);
            while (end < limit && this.line.charAt(end) != ']' && this.line.charAt(end) != '[') {
                end++;
            }
            if (end >= limit || this.line.charAt(end) != ']' || end == this.position + 1) {
                return false;
            }
            if (this.at(end + 1) == '(') {
                return this.writePageLink(end);
            }
            final int quote = this.at(this.position + 1) == '`' && this.line.charAt(end - 1) == '`'
                    && end - this.position > 3 ? 1 : 0;
            final int first = this.position + 1 + quote;
            final int last = end - 1 - quote;
            final int from = this.offsets[first];
            final int to = this.offsets[last] + 1;
            // A name does not go over two lines.
            if (to - from != last - first + 1 || !XiniDocHtml.this.isName(from, to)) {
                return false;
            }
            this.flush();
            final int length = XiniDocHtml.this.html.length();
            XiniDocHtml.this.writeName(from, to, true);
            this.parts.add(XiniDocHtml.this.html.substring(length));
            XiniDocHtml.this.html.setLength(length);
            this.position = end + 1;
            return true;
        }

        /**
         * Writes a link to a page.
         *
         * @param bracket index of the bracket behind the text of the link
         * @return whether the address is one of a page
         */
        private boolean writePageLink(final int bracket) {
            final int start = bracket + 2;
            int end = start;
            final int limit = Math.min(this.line.length(), start + MAX_ADDRESS);
            while (end < limit && this.line.charAt(end) != ')' && !isBlank(this.line.charAt(end))) {
                end++;
            }
            if (this.at(end) != ')' || !isPage(this.line.substring(start, end))) {
                return false;
            }
            this.flush();
            final StringBuilder shown = new StringBuilder();
            writePage(shown, this.line.substring(start, end), this.line.substring(this.position + 1, bracket));
            this.parts.add(shown.toString());
            this.position = end + 1;
            return true;
        }

        /**
         * Makes a part of the text read so far.
         */
        private void flush() {
            if (!this.plain.isEmpty()) {
                final StringBuilder shown = new StringBuilder();
                escape(shown, this.plain);
                this.parts.add(shown.toString());
                this.plain.setLength(0);
            }
        }

        /**
         * Returns the number of equal characters in a row.
         *
         * @param start index of the first one
         * @return the number, at least one
         */
        private int run(final int start) {
            final char sign = this.line.charAt(start);
            int end = start + 1;
            while (end < this.line.length() && this.line.charAt(end) == sign) {
                end++;
            }
            return end - start;
        }

        /**
         * Returns one character.
         *
         * @param index index of the character
         * @return the character, or the null character outside the text
         */
        private char at(final int index) {
            return index >= 0 && index < this.line.length() ? this.line.charAt(index) : '\0';
        }
    }
}
