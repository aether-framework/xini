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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Removes whole items and statements from a file so that the text around them looks as if they had never been there.
 *
 * <p>A part goes with its documentation, also when empty lines or other comments stand between them. The lines it had
 * for itself go with it, and so does an empty line that would then stand next to another one or at the edge of a block.
 * Any other comment stays.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class SourceRemoval {

    /**
     * Prevents construction of the static helper.
     *
     * @throws AssertionError always
     */
    private SourceRemoval() {
        throw new AssertionError("no instances");
    }

    /**
     * Makes the edits that remove some parts of a file.
     *
     * @param text the text of the file
     * @param parts the parts, which do not overlap
     * @return the edits, ascending; empty when a part has a preprocessor directive in it, which must stay
     */
    @NotNull
    static List<TextEdit> of(@NotNull final String text, @NotNull final List<Span> parts) {
        final List<Span> sorted = new ArrayList<>(parts);
        sorted.sort(Comparator.comparingInt(Span::start));
        final List<Span> joined = new ArrayList<>();
        for (final Span part : sorted) {
            if (hasDirective(text, part)) {
                return List.of();
            }
            final Span last = joined.isEmpty() ? null : joined.getLast();
            if (last != null && text.substring(last.end(), documented(text, part.start())).isBlank()) {
                joined.set(joined.size() - 1, Span.of(last.unit(), last.start(), part.end()));
            } else {
                joined.add(part);
            }
        }
        final List<TextEdit> edits = new ArrayList<>();
        for (final Span part : joined) {
            detached(text, part, edits);
            edits.add(removal(text, part));
        }
        return edits;
    }

    /**
     * Deletes the documentation of a part that is separated from it by another comment, which stays.
     *
     * @param text the text of the file
     * @param part the part
     * @param edits receives the edits, ascending
     */
    private static void detached(@NotNull final String text, @NotNull final Span part,
                                 @NotNull final List<TextEdit> edits) {
        final int own = documented(text, part.start());
        int line = own;
        if (line > 0 && !isLineEnd(text.charAt(line - 1))) {
            return;
        }
        final int size = edits.size();
        while (line > 0) {
            final int documentation = documented(text, line);
            if (documentation < line) {
                edits.add(size, TextEdit.replace(Span.of(part.unit(), documentation, line), ""));
                line = documentation;
                continue;
            }
            final int above = previousLine(text, line);
            final String content = text.substring(above, line).strip();
            if (content.isEmpty() || content.startsWith("//")) {
                line = above;
            } else if (content.endsWith("*/")) {
                final int open = text.lastIndexOf("/*", line);
                final int first = open < 0 ? 0 : lineOf(text, open);
                final String comment = text.substring(first, line).strip();
                if (!comment.startsWith("/*") || comment.indexOf("*/") != comment.length() - 2) {
                    return;
                }
                line = first;
            } else {
                return;
            }
        }
    }

    /**
     * Reports whether a line within a part begins with a directive.
     *
     * @param text the text of the file
     * @param part the part
     * @return whether one does
     */
    private static boolean hasDirective(@NotNull final String text, @NotNull final Span part) {
        return text.substring(part.start(), part.end()).lines().skip(1).anyMatch(line -> line.strip().startsWith("#"));
    }

    /**
     * Deletes one part.
     *
     * @param text the text of the file
     * @param part the part
     * @return the edit
     */
    @NotNull
    private static TextEdit removal(@NotNull final String text, @NotNull final Span part) {
        int line = part.start();
        while (line > 0 && isBlank(text.charAt(line - 1))) {
            line--;
        }
        int end = part.end();
        while (end < text.length() && isBlank(text.charAt(end))) {
            end++;
        }
        final boolean first = line == 0 || isLineEnd(text.charAt(line - 1));
        final boolean last = end == text.length() || isLineEnd(text.charAt(end));
        if (first && last) {
            return lines(text, part, documented(text, part.start()), nextLine(text, end));
        }
        if (first) {
            final int start = documented(text, part.start());
            return TextEdit.replace(Span.of(part.unit(), start == line ? part.start() : start, end),
                    start == line ? "" : text.substring(line, part.start()));
        }
        return TextEdit.replace(Span.of(part.unit(), last ? line : part.start(), end), "");
    }

    /**
     * Deletes whole lines and the empty lines that would be left over.
     *
     * @param text the text of the file
     * @param part the part that the lines hold
     * @param from the start of the first line
     * @param to the start of the line behind the last one
     * @return the edit
     */
    @NotNull
    private static TextEdit lines(@NotNull final String text, @NotNull final Span part, final int from, final int to) {
        int start = from;
        int end = to;
        final boolean opens = start == 0 || text.substring(0, start).stripTrailing().endsWith("{")
                && !isEmptyLine(text, previousLine(text, start));
        if (opens || isEmptyLine(text, previousLine(text, start))) {
            while (end < text.length() && isEmptyLine(text, end)) {
                end = nextLine(text, end);
            }
        }
        int content = end;
        while (content < text.length() && Character.isWhitespace(text.charAt(content))) {
            content++;
        }
        if (content == text.length() || text.charAt(content) == '}') {
            while (start > 0 && isEmptyLine(text, previousLine(text, start))) {
                start = previousLine(text, start);
            }
        }
        return TextEdit.replace(Span.of(part.unit(), start, end), "");
    }

    /**
     * Finds the documentation directly above the line of an offset.
     *
     * @param text the text of the file
     * @param offset an offset with nothing but blanks in front of it on its line
     * @return the start of the first line of the documentation, or that of the own line without any; the offset itself
     *     when something stands in front of it
     */
    private static int documented(@NotNull final String text, final int offset) {
        int start = offset;
        while (start > 0 && isBlank(text.charAt(start - 1))) {
            start--;
        }
        if (start > 0 && !isLineEnd(text.charAt(start - 1))) {
            return offset;
        }
        while (start > 0) {
            final int above = previousLine(text, start);
            final String content = text.substring(above, start).strip();
            if (content.startsWith("///") && !content.startsWith("////")) {
                start = above;
                continue;
            }
            if (content.endsWith("*/")) {
                final int open = text.lastIndexOf("/*", start);
                final int first = open < 0 ? 0 : lineOf(text, open);
                final String comment = text.substring(first, start).strip();
                if (comment.startsWith("/**") && comment.indexOf("*/") == comment.length() - 2
                        && comment.length() > "/***/".length()) {
                    start = first;
                    continue;
                }
            }
            final int beyond = aboveEmptyLines(text, start);
            if (beyond < start && isDocumentation(text, beyond)) {
                start = beyond;
                continue;
            }
            break;
        }
        return start;
    }

    /**
     * Goes up over empty lines.
     *
     * @param text the text of the file
     * @param line the start of a line
     * @return the start of the highest empty line directly above, or the line itself without one
     */
    private static int aboveEmptyLines(@NotNull final String text, final int line) {
        int start = line;
        while (start > 0 && isEmptyLine(text, previousLine(text, start))) {
            start = previousLine(text, start);
        }
        return start;
    }

    /**
     * Reports whether documentation ends directly above a line.
     *
     * @param text the text of the file
     * @param line the start of the line
     * @return whether the line above belongs to a documentation comment
     */
    private static boolean isDocumentation(@NotNull final String text, final int line) {
        final String above = text.substring(previousLine(text, line), line).strip();
        if (above.startsWith("///") && !above.startsWith("////")) {
            return true;
        }
        final int open = above.endsWith("*/") ? text.lastIndexOf("/*", line) : -1;
        return open >= 0 && text.startsWith("/**", open) && !text.startsWith("/**/", open)
                && text.substring(lineOf(text, open), open).isBlank();
    }

    /**
     * Finds the start of the line of an offset.
     *
     * @param text the text of the file
     * @param offset the offset
     * @return the start of the line
     */
    private static int lineOf(@NotNull final String text, final int offset) {
        int start = offset;
        while (start > 0 && !isLineEnd(text.charAt(start - 1))) {
            start--;
        }
        return start;
    }

    /**
     * Finds the line above another one.
     *
     * @param text the text of the file
     * @param line the start of a line
     * @return the start of the line above, or 0 for the first line
     */
    private static int previousLine(@NotNull final String text, final int line) {
        if (line == 0) {
            return 0;
        }
        final boolean two = line > 1 && text.charAt(line - 1) == '\n' && text.charAt(line - 2) == '\r';
        return lineOf(text, line - (two ? 2 : 1));
    }

    /**
     * Finds the line below the one of an offset.
     *
     * @param text the text of the file
     * @param offset the offset
     * @return the start of the line below, or the end of the text
     */
    private static int nextLine(@NotNull final String text, final int offset) {
        int end = offset;
        while (end < text.length() && !isLineEnd(text.charAt(end))) {
            end++;
        }
        return Math.min(text.length(), end + (text.startsWith("\r\n", end) ? 2 : 1));
    }

    /**
     * Reports whether a line is empty.
     *
     * @param text the text of the file
     * @param line the start of the line
     * @return whether the line has an end and nothing but blanks before it
     */
    private static boolean isEmptyLine(@NotNull final String text, final int line) {
        int end = line;
        while (end < text.length() && isBlank(text.charAt(end))) {
            end++;
        }
        return end < text.length() && isLineEnd(text.charAt(end));
    }

    /**
     * Reports whether a character is a blank within a line.
     *
     * @param character the character
     * @return whether it is a space or a tabulator
     */
    private static boolean isBlank(final char character) {
        return character == ' ' || character == '\t';
    }

    /**
     * Reports whether a character ends a line.
     *
     * @param character the character
     * @return whether it is a line feed or a carriage return
     */
    private static boolean isLineEnd(final char character) {
        return character == '\n' || character == '\r';
    }
}
