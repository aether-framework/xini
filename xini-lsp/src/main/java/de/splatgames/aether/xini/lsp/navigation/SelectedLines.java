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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Takes over only that part of a formatted text that belongs to the selected lines.
 *
 * <p>The formatter always lays out the whole file. Both texts are therefore cut at the line ends up to which they have
 * the same characters. Blanks do not count, and neither does the order in a line, because the formatter sorts
 * modifiers. It also adds a comma behind the last unit of a list, and a comma can move in front of a comment. A cut is
 * therefore only made where no comma of the text before is still missing behind it. Between two cuts the lines belong
 * together: a line that becomes several ones is taken over with all of them, and a line whose break moves to its
 * neighbour changes that one too, as does a comma that moves over a line end. The edits of the formatter do not serve
 * for this, because they may pair a closing bracket with that of another block.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class SelectedLines {

    /**
     * Stands for a place that has other characters in front of it than before.
     */
    private static final int APART = Integer.MIN_VALUE;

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
     * @param after formatted whole text
     * @param text the text before
     * @param ranges the selected parts; a line counts when a part covers a character of it or is an empty one in it
     * @param cancellation token that ends the work
     * @return the text with the changes of the selected lines
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static String of(@NotNull final String after, @NotNull final SourceText text,
                     @NotNull final List<TextRange> ranges, @NotNull final Cancellation cancellation) {
        final List<TextRange> lines = ranges.stream().map(range -> lines(text.lines(), range)).toList();
        final String before = text.asString();
        Characters old = Characters.of(before, 0, 0);
        Characters now = Characters.of(after, 0, 0);
        // Only the version in the '#xini' line gets another length, '1.0' becomes '1'.
        final int longer = now.text().length() - old.text().length();
        final int front = samePrefix(old.text(), now.text());
        if (longer < 0) {
            old = Characters.of(before, front, -longer);
        } else if (longer > 0) {
            now = Characters.of(after, front, longer);
        }
        final int[] added = added(old, now, cancellation);
        final StringBuilder target = new StringBuilder(after.length());
        int oldStart = 0;
        int newStart = 0;
        for (final Map.Entry<Integer, int[]> end : old.lineEnds().entrySet()) {
            cancellation.checkCancelled();
            final int[] same = now.lineEnds().get(end.getKey());
            if (same == null || same[2] - end.getValue()[2] != added[end.getKey()]) {
                continue;
            }
            // Behind the first end stand only empty lines, which are a part of their own, or lines with a comma alone.
            final boolean empty = before.substring(end.getValue()[0], end.getValue()[1]).isBlank()
                    && after.substring(same[0], same[1]).isBlank();
            for (int index = empty ? 0 : 1; index < 2; index++) {
                take(target, before.substring(oldStart, end.getValue()[index]),
                        after.substring(newStart, same[index]), oldStart, lines);
                oldStart = end.getValue()[index];
                newStart = same[index];
            }
        }
        take(target, before.substring(oldStart), after.substring(newStart), oldStart, lines);
        return target.toString();
    }

    /**
     * Counts the commas that the formatter added up to a place without taking them from behind it.
     *
     * @param old characters of the text before
     * @param now as many characters of the formatted text
     * @param cancellation token that ends the work
     * @return the number of added commas for each number of characters, or {@link #APART} where other characters stand
     *         in front of the place than before
     */
    private static int @NotNull [] added(@NotNull final Characters old, @NotNull final Characters now,
                                         @NotNull final Cancellation cancellation) {
        final int length = old.text().length();
        final int[] added = new int[length + 1];
        int fewest = Integer.MAX_VALUE;
        for (int count = length; count >= 0; count--) {
            cancellation.checkCancelled();
            fewest = Math.min(fewest, now.commas()[count] - old.commas()[count]);
            added[count] = fewest;
        }
        final Map<Character, Integer> balance = new HashMap<>();
        for (int count = 1; count <= length; count++) {
            cancellation.checkCancelled();
            balance.merge(old.text().charAt(count - 1), 1, SelectedLines::sum);
            balance.merge(now.text().charAt(count - 1), -1, SelectedLines::sum);
            added[count] = balance.isEmpty() ? added[count] : APART;
        }
        return added;
    }

    /**
     * Adds two numbers and drops the sum when it is zero.
     *
     * @param first the first number
     * @param second the second number
     * @return the sum, or {@code null} for zero
     */
    @Nullable
    private static Integer sum(@NotNull final Integer first, @NotNull final Integer second) {
        return first + second == 0 ? null : Integer.valueOf(first + second);
    }

    /**
     * Counts the characters that two texts share at their start.
     *
     * @param first the first text
     * @param second the second text
     * @return their number
     */
    private static int samePrefix(@NotNull final String first, @NotNull final String second) {
        int count = 0;
        while (count < Math.min(first.length(), second.length()) && first.charAt(count) == second.charAt(count)) {
            count++;
        }
        return count;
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

    /**
     * Counts the blanks at the start of a line.
     *
     * @param text the text
     * @param start start of the line
     * @param end its end
     * @return their number
     */
    private static int blanks(@NotNull final String text, final int start, final int end) {
        int at = start;
        while (at < end && Character.isWhitespace(text.charAt(at))) {
            at++;
        }
        return at - start;
    }

    /**
     * The characters of a text that tell its places apart.
     *
     * @param text all of them but blanks, line ends, commas and the quotes of an include, which the formatter changes
     * @param commas number of commas in front of each character and at the end
     * @param lineEnds offsets of the first and of the last line end behind each number of characters and the number of
     *         commas in front of the last one, in the order of the text
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Characters(@NotNull String text, int @NotNull [] commas, @NotNull Map<Integer, int[]> lineEnds) {

        /**
         * Reads a text.
         *
         * @param all the text
         * @param from number of characters in front of some that do not count
         * @param skipped number of those that do not count
         * @return the other characters
         */
        @NotNull
        static Characters of(@NotNull final String all, final int from, final int skipped) {
            final StringBuilder characters = new StringBuilder(all.length());
            final int[] commas = new int[all.length() + 1];
            final Map<Integer, int[]> ends = new LinkedHashMap<>();
            int seen = 0;
            int left = skipped;
            int start = 0;
            while (start < all.length()) {
                final int end = nextLine(all, start);
                final boolean include = all.startsWith("#include", start + blanks(all, start, end));
                for (int at = start; at < end; at++) {
                    final char character = all.charAt(at);
                    if (character == ',') {
                        seen++;
                    } else if (Character.isWhitespace(character)
                            || include && (character == '"' || character == '\'')) {
                        continue;
                    } else if (characters.length() == from && left > 0) {
                        left--;
                    } else {
                        commas[characters.length()] = seen;
                        characters.append(character);
                    }
                }
                final int[] same = ends.computeIfAbsent(characters.length(), ignored -> new int[] {end, end, 0});
                same[1] = end;
                same[2] = seen;
                start = end;
            }
            commas[characters.length()] = seen;
            return new Characters(characters.toString(), commas, ends);
        }
    }
}
