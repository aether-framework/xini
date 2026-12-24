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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.format.XiniFormatResult;
import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Takes over only that part of a formatted text that belongs to the selected lines.
 *
 * <p>The formatter always lays out the whole file. Both texts are therefore cut at the end of each line up to which, or
 * from which on, they have the same characters, blanks aside. Between two such places the lines belong together: a line
 * that becomes several ones is taken over with all of them. The edits of the formatter do not serve for this, because
 * they may pair a closing bracket with that of another block.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class SelectedLines {

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private SelectedLines() {
        throw new AssertionError("no instances");
    }

    /**
     * Formats the selected lines.
     *
     * @param result formatted whole text with its edits
     * @param text the text before
     * @param ranges the selected parts; a line counts when a part covers a character of it or is an empty one in it
     * @return the text with the changes of the selected lines
     */
    @NotNull
    static String of(@NotNull final XiniFormatResult result, @NotNull final SourceText text,
                     @NotNull final List<TextRange> ranges) {
        final List<TextRange> lines = ranges.stream().map(range -> lines(text.lines(), range)).toList();
        final String before = text.asString();
        final String after = result.text();
        final String oldCharacters = characters(before);
        final String newCharacters = characters(after);
        final int shortest = Math.min(oldCharacters.length(), newCharacters.length());
        int front = 0;
        while (front < shortest && oldCharacters.charAt(front) == newCharacters.charAt(front)) {
            front++;
        }
        int back = 0;
        while (back < shortest - front && oldCharacters.charAt(oldCharacters.length() - back - 1)
                == newCharacters.charAt(newCharacters.length() - back - 1)) {
            back++;
        }
        final Map<Integer, int[]> newEnds = lineEnds(after);
        final StringBuilder target = new StringBuilder(after.length());
        int oldStart = 0;
        int newStart = 0;
        for (final Map.Entry<Integer, int[]> end : lineEnds(before).entrySet()) {
            final int count = end.getKey();
            final int[] same = count <= front ? newEnds.get(count) : oldCharacters.length() - count <= back
                    ? newEnds.get(newCharacters.length() - oldCharacters.length() + count) : null;
            if (same != null) {
                // Behind the first end stand only empty lines, which are a part of their own.
                for (int index = 0; index < same.length; index++) {
                    take(target, before.substring(oldStart, end.getValue()[index]),
                            after.substring(newStart, same[index]), oldStart, lines);
                    oldStart = end.getValue()[index];
                    newStart = same[index];
                }
            }
        }
        take(target, before.substring(oldStart), after.substring(newStart), oldStart, lines);
        return target.toString();
    }

    /**
     * Returns the whole lines of a selected part.
     *
     * @param lines lines of the text
     * @param range the selected part
     * @return the part from the start of its first line to the end of its last one
     */
    @NotNull
    static TextRange lines(@NotNull final LineMap lines, @NotNull final TextRange range) {
        final int last = range.isEmpty() ? range.start() : range.end() - 1;
        return new TextRange(lines.lineStart(lines.lineOf(range.start())), lines.lineEnd(lines.lineOf(last)));
    }

    /**
     * Reports whether a part of the text belongs to the selected lines.
     *
     * @param start start of the part
     * @param end its end
     * @param selected the selected lines
     * @return whether it shares a character with them; an empty part belongs to them at their ends too
     */
    static boolean touches(final int start, final int end, @NotNull final List<TextRange> selected) {
        return selected.stream().anyMatch(lines -> start < end
                ? start < lines.end() && end > lines.start()
                : start >= lines.start() && start <= lines.end());
    }

    /**
     * Appends one part that cannot be cut further.
     *
     * @param target text to append to
     * @param before the old lines
     * @param after the new lines
     * @param offset start of the old lines in the text
     * @param selected the selected lines
     */
    private static void take(@NotNull final StringBuilder target, @NotNull final String before,
                             @NotNull final String after, final int offset, @NotNull final List<TextRange> selected) {
        target.append(touches(offset, offset + before.length(), selected) ? after : before);
    }

    /**
     * Returns the characters of a text without its blanks and line ends.
     *
     * @param text the text
     * @return the other characters
     */
    @NotNull
    private static String characters(@NotNull final String text) {
        final StringBuilder characters = new StringBuilder(text.length());
        for (int at = 0; at < text.length(); at++) {
            if (!Character.isWhitespace(text.charAt(at))) {
                characters.append(text.charAt(at));
            }
        }
        return characters.toString();
    }

    /**
     * Returns the ends of the lines by the number of characters in front of them, blanks aside.
     *
     * @param text the text
     * @return the offsets of the first and of the last line end behind each number of characters, in the order of the
     *         text
     */
    @NotNull
    private static Map<Integer, int[]> lineEnds(@NotNull final String text) {
        final Map<Integer, int[]> ends = new LinkedHashMap<>();
        int count = 0;
        int start = 0;
        while (start < text.length()) {
            final int end = nextLine(text, start);
            for (int at = start; at < end; at++) {
                if (!Character.isWhitespace(text.charAt(at))) {
                    count++;
                }
            }
            ends.computeIfAbsent(count, ignored -> new int[] {end, end})[1] = end;
            start = end;
        }
        return ends;
    }

    /**
     * Returns where the line at an offset ends.
     *
     * @param text the text
     * @param offset an offset
     * @return the offset behind its terminator, which is a line feed, a carriage return or both, or the end of the text
     */
    private static int nextLine(@NotNull final String text, final int offset) {
        for (int at = offset; at < text.length(); at++) {
            final char character = text.charAt(at);
            if (character == '\n' || character == '\r' && (at + 1 == text.length() || text.charAt(at + 1) != '\n')) {
                return at + 1;
            }
        }
        return text.length();
    }
}
