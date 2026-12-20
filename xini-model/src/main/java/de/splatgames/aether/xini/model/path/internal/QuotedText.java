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

package de.splatgames.aether.xini.model.path.internal;

import de.splatgames.aether.nodes.lex.literal.EscapeSyntax;
import de.splatgames.aether.nodes.lex.literal.Escapes;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Defines and applies the escape syntax shared by quoted XINI text forms.
 *
 * <p>Decoding is transactional: malformed text leaves the destination unchanged. Every operation scans only the
 * supplied text and is linear in its UTF-16 length.
 *
 * <h2>Thread safety</h2>
 * The type is stateless and thread-safe. A destination builder remains confined to its caller.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class QuotedText {

    /**
     * The escape table accepted by one-line quoted XINI forms.
     *
     * <p>The attributes of the library files decode their strings with a copy of this table in the syntax module's
     * {@code LibraryAttributeView}; a change here is made there as well.
     */
    @NotNull
    public static final EscapeSyntax ESCAPES = EscapeSyntax.none()
            .withSimple('b', '\b')
            .withSimple('t', '\t')
            .withSimple('n', '\n')
            .withSimple('f', '\f')
            .withSimple('r', '\r')
            .withSimple('s', ' ')
            .withSimple('0', '\0')
            .withSimple('"', '"')
            .withSimple('\'', '\'')
            .withSimple('\\', '\\')
            .withUnicode4()
            .withUnicodeBraced();

    /**
     * Prevents construction of the stateless text codec.
     */
    private QuotedText() {
    }

    /**
     * Finds a null escape followed immediately by an ASCII digit.
     *
     * <p>An escaped backslash is skipped together with the unit behind it. The operation is linear in the selected
     * range.
     *
     * @param text the complete source text
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @return the absolute offset of the first forbidden escape, or {@code -1}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if the range is outside {@code text}
     */
    public static int indexOfNulBeforeDigit(@NotNull final String text, final int start, final int end) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, end, text.length());
        int index = start;
        while (index < end) {
            if (text.charAt(index) != '\\') {
                index++;
                continue;
            }
            if (index + 2 < end && text.charAt(index + 1) == '0') {
                final char follower = text.charAt(index + 2);
                if (follower >= '0' && follower <= '9') {
                    return index;
                }
            }
            index += Math.min(2, end - index);
        }
        return -1;
    }

    /**
     * Decodes one quoted body without partially changing the destination on failure.
     *
     * @param text the complete source text
     * @param start the inclusive body start
     * @param end the exclusive body end
     * @param out the destination for successfully decoded text
     * @return {@code -1} on success, otherwise the absolute offset of the first malformed escape
     * @throws NullPointerException if {@code text} or {@code out} is {@code null}
     * @throws IndexOutOfBoundsException if the range is outside {@code text}
     */
    public static int decode(@NotNull final String text, final int start, final int end,
                             @NotNull final StringBuilder out) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(out, "out");
        Objects.checkFromToIndex(start, end, text.length());
        final int forbidden = indexOfNulBeforeDigit(text, start, end);
        final int[] malformed = {-1};
        final String decoded = Escapes.decode(text, start, end, ESCAPES, (problemStart, problemEnd, problem) -> {
            if (malformed[0] < 0) {
                malformed[0] = problemStart;
            }
        });
        final int problem;
        if (forbidden < 0) {
            problem = malformed[0];
        } else if (malformed[0] < 0) {
            problem = forbidden;
        } else {
            problem = Math.min(forbidden, malformed[0]);
        }
        if (problem >= 0) {
            return problem;
        }
        out.append(decoded);
        return -1;
    }

    /**
     * Reports whether a code point must be escaped inside a generated double-quoted segment.
     *
     * @param codePoint the code point to classify
     * @return {@code true} for quote, backslash or a display-altering Unicode category
     */
    public static boolean isEscapedInQuotes(final int codePoint) {
        if (codePoint == '"' || codePoint == '\\') {
            return true;
        }
        final int type = Character.getType(codePoint);
        return type == Character.CONTROL || type == Character.FORMAT || type == Character.LINE_SEPARATOR
                || type == Character.PARAGRAPH_SEPARATOR
                || (type == Character.SPACE_SEPARATOR && codePoint != ' ');
    }

    /**
     * Appends the canonical double-quoted source form of a well-formed name.
     *
     * <p>The operation is linear in the name length. Unicode escapes use upper-case hexadecimal without leading zeroes.
     *
     * @param out the destination builder
     * @param name the well-formed name to quote
     * @throws NullPointerException if {@code out} or {@code name} is {@code null}
     */
    public static void appendQuoted(@NotNull final StringBuilder out, @NotNull final String name) {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(name, "name");
        out.append('"');
        int index = 0;
        while (index < name.length()) {
            final int codePoint = name.codePointAt(index);
            switch (codePoint) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\t' -> out.append("\\t");
                case '\n' -> out.append("\\n");
                case '\f' -> out.append("\\f");
                case '\r' -> out.append("\\r");
                default -> {
                    if (isEscapedInQuotes(codePoint)) {
                        out.append("\\u{").append(Integer.toHexString(codePoint).toUpperCase(java.util.Locale.ROOT))
                                .append('}');
                    } else {
                        out.appendCodePoint(codePoint);
                    }
                }
            }
            index += Character.charCount(codePoint);
        }
        out.append('"');
    }
}
