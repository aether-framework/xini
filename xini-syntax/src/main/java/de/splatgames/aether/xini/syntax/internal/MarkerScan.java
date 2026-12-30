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

package de.splatgames.aether.xini.syntax.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Recognizes the version marker at the beginning of decoded source text.
 *
 * <p>The scan reads at most the first two physical lines. Lines end at LF, CRLF, lone CR or the end of text. Only ASCII
 * space and tab are blanks in a marker, and only ASCII digits form a version. The type performs no input or output.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class MarkerScan {

    /**
     * Describes one marker candidate and its parsed version.
     *
     * @param start inclusive UTF-16 offset of the marker line
     * @param end exclusive UTF-16 offset before its terminator
     * @param major parsed major version, or {@code -1} for malformed text
     * @param minor parsed minor version, or {@code -1} for malformed text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Marker(int start, int end, int major, int minor) {
    }

    /**
     * Tells what is wrong with a malformed marker.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public enum Fault {
        /**
         * Nothing stands behind the word of the marker.
         */
        NO_VERSION,
        /**
         * What stands behind the word of the marker is no version.
         */
        NOT_A_VERSION,
        /**
         * Something stands behind a correct version.
         */
        TEXT_BEHIND_VERSION
    }

    /**
     * Prevents instantiation of the stateless scanner.
     */
    private MarkerScan() {
    }

    /**
     * Finds the marker candidate in its only permitted position.
     *
     * <p>A candidate whose version is malformed is returned with both version components set to {@code -1}. The scan is
     * linear in the first line and, behind a shebang, the second line.
     *
     * @param text decoded source text
     * @param skipMark whether one leading U+FEFF is a decoder-retained byte-order mark
     * @return the candidate, or {@code null} when the marker position contains no marker-like line
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static Marker find(@NotNull final CharSequence text, final boolean skipMark) {
        Objects.requireNonNull(text, "text");
        final int start = position(text, skipMark);
        if (start < 0) {
            return null;
        }
        final int end = lineEnd(text, start);
        if (!isMarkerLine(text, start, end)) {
            return null;
        }
        final int[] version = parseVersion(text, start + 5, end);
        return new Marker(start, end, version[0], version[1]);
    }

    /**
     * Tells what is wrong with a malformed marker.
     *
     * @param text decoded source text
     * @param marker a marker that {@link #find} returned for the text, with a malformed version
     * @return what is wrong with it
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Contract(pure = true)
    public static Fault fault(@NotNull final CharSequence text, @NotNull final Marker marker) {
        Objects.requireNonNull(text, "text");
        final int suffix = marker.start() + 5;
        int cursor = suffix;
        while (cursor < marker.end() && isBlank(text.charAt(cursor))) {
            cursor++;
        }
        if (cursor == marker.end()) {
            return Fault.NO_VERSION;
        }
        while (cursor < marker.end() && !isBlank(text.charAt(cursor)) && text.charAt(cursor) != ';'
                && text.charAt(cursor) != '#') {
            cursor++;
        }
        return parseVersion(text, suffix, cursor)[0] < 0 ? Fault.NOT_A_VERSION : Fault.TEXT_BEHIND_VERSION;
    }

    /**
     * Tells whether a marker gives a version at all, well-formed or not.
     *
     * <p>A line that has a digit as the first thing behind {@code #xini} and its blanks is meant as a marker, so a
     * mistake in it is an error rather than a comment.
     *
     * @param text decoded source text
     * @param marker a marker that {@link #find} returned for the text
     * @return {@code true} when blanks and then an ASCII digit follow the word of the marker
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @Contract(pure = true)
    public static boolean claimsVersion(@NotNull final CharSequence text, @NotNull final Marker marker) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(marker, "marker");
        final int suffix = marker.start() + 5;
        int cursor = suffix;
        while (cursor < marker.end() && isBlank(text.charAt(cursor))) {
            cursor++;
        }
        return cursor > suffix && cursor < marker.end() && text.charAt(cursor) >= '0' && text.charAt(cursor) <= '9';
    }

    /**
     * Returns the only offset at which a marker may begin.
     *
     * <p>The result is zero, one after a skipped U+FEFF, the beginning of line two after a terminated {@code #!} line,
     * or {@code -1} when a shebang has no line terminator.
     *
     * @param text decoded source text
     * @param skipMark whether one leading U+FEFF is a decoder-retained byte-order mark
     * @return the UTF-16 marker position, or {@code -1}
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(pure = true)
    public static int position(@NotNull final CharSequence text, final boolean skipMark) {
        Objects.requireNonNull(text, "text");
        int start = skipMark && text.length() != 0 && text.charAt(0) == 0xFEFF ? 1 : 0;
        if (start + 1 >= text.length() || text.charAt(start) != '#' || text.charAt(start + 1) != '!') {
            return start;
        }
        final int end = lineEnd(text, start);
        if (end == text.length()) {
            return -1;
        }
        start = end + 1;
        if (text.charAt(end) == '\r' && start < text.length() && text.charAt(start) == '\n') {
            start++;
        }
        return start;
    }

    /**
     * Tests whether one line has the spelling of a marker directive.
     *
     * <p>The range must start with {@code #xini}. A following unit is either a blank or {@code (}; after blanks, an
     * equals sign or colon makes the line an ordinary comment rather than a marker candidate. {@link DirectiveNames}
     * applies the same boundary rule when the lexer recognizes the directive keyword.
     *
     * @param text decoded source text
     * @param start inclusive start of the line range
     * @param end exclusive end of the line range
     * @return {@code true} when the line is marker-like
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if the range is outside {@code text}
     */
    @Contract(pure = true)
    public static boolean isMarkerLine(@NotNull final CharSequence text, final int start, final int end) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, end, text.length());
        if (end - start < 5 || text.charAt(start) != '#' || text.charAt(start + 1) != 'x'
                || text.charAt(start + 2) != 'i' || text.charAt(start + 3) != 'n'
                || text.charAt(start + 4) != 'i') {
            return false;
        }
        if (start + 5 == end) {
            return true;
        }
        final char following = text.charAt(start + 5);
        if (!isBlank(following) && following != '(') {
            return false;
        }
        int cursor = start + 5;
        while (cursor < end && isBlank(text.charAt(cursor))) {
            cursor++;
        }
        return cursor == end || (text.charAt(cursor) != '=' && text.charAt(cursor) != ':');
    }

    /**
     * Finds the end of one physical line.
     *
     * @param text complete text
     * @param start beginning of the line
     * @return the offset of CR or LF, or the text length
     */
    private static int lineEnd(@NotNull final CharSequence text, final int start) {
        int cursor = start;
        while (cursor < text.length() && text.charAt(cursor) != '\n' && text.charAt(cursor) != '\r') {
            cursor++;
        }
        return cursor;
    }

    /**
     * Parses the exact version suffix behind {@code #xini}.
     *
     * @param text complete text
     * @param start suffix start
     * @param end line end
     * @return a two-element version array, containing {@code -1} twice when malformed
     */
    @NotNull
    private static int[] parseVersion(@NotNull final CharSequence text, final int start, final int end) {
        int cursor = start;
        if (cursor == end || !isBlank(text.charAt(cursor))) {
            return malformed();
        }
        while (cursor < end && isBlank(text.charAt(cursor))) {
            cursor++;
        }
        final int majorStart = cursor;
        cursor = digits(text, cursor, end);
        if (!validNumber(text, majorStart, cursor)) {
            return malformed();
        }
        final int major = number(text, majorStart, cursor);
        if (major == 0) {
            return malformed();
        }
        int minor = 0;
        if (cursor < end && text.charAt(cursor) == '.') {
            cursor++;
            final int minorStart = cursor;
            cursor = digits(text, cursor, end);
            if (!validNumber(text, minorStart, cursor)) {
                return malformed();
            }
            minor = number(text, minorStart, cursor);
        }
        while (cursor < end && isBlank(text.charAt(cursor))) {
            cursor++;
        }
        return cursor == end ? new int[]{major, minor} : malformed();
    }

    /**
     * Advances over ASCII decimal digits.
     *
     * @param text complete text
     * @param start first possible digit
     * @param end range end
     * @return the first non-digit offset
     */
    private static int digits(@NotNull final CharSequence text, final int start, final int end) {
        int cursor = start;
        while (cursor < end && text.charAt(cursor) >= '0' && text.charAt(cursor) <= '9') {
            cursor++;
        }
        return cursor;
    }

    /**
     * Tests the bounded canonical spelling of one version number.
     *
     * @param text complete text
     * @param start inclusive number start
     * @param end exclusive number end
     * @return {@code true} for one to four digits with no non-zero number's leading zero
     */
    private static boolean validNumber(@NotNull final CharSequence text, final int start, final int end) {
        final int length = end - start;
        return length >= 1 && length <= 4 && (length == 1 || text.charAt(start) != '0');
    }

    /**
     * Decodes one already validated decimal component.
     *
     * @param text complete text
     * @param start inclusive component start
     * @param end exclusive component end
     * @return the component value
     */
    private static int number(@NotNull final CharSequence text, final int start, final int end) {
        int value = 0;
        for (int cursor = start; cursor < end; cursor++) {
            value = value * 10 + text.charAt(cursor) - '0';
        }
        return value;
    }

    /**
     * Creates the malformed-version sentinel.
     *
     * @return a fresh two-element sentinel
     */
    @NotNull
    private static int[] malformed() {
        return new int[]{-1, -1};
    }

    /**
     * Tests the two blank units recognized in marker syntax.
     *
     * @param unit one UTF-16 unit
     * @return {@code true} for ASCII space or tab
     */
    private static boolean isBlank(final char unit) {
        return unit == ' ' || unit == '\t';
    }
}
