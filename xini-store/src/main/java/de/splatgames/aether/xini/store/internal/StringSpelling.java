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

package de.splatgames.aether.xini.store.internal;

import de.splatgames.aether.xini.syntax.profile.LexicalRules;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Writes XINI string literals and the quote convention of INI profiles.
 *
 * <p>Every method is total for caller strings. A {@code null} result means the selected form cannot preserve the text
 * or its required output length cannot be represented. No method logs or describes supplied text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
final class StringSpelling {

    /**
     * Prevents construction of the stateless namespace.
     */
    private StringSpelling() {
        throw new AssertionError("no instances");
    }

    /**
     * Writes a double-quoted string with minimal required escapes.
     *
     * @param text decoded scalar text
     * @return exact quoted literal, or {@code null} for malformed UTF-16 or an excessive result length
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Nullable
    static String quoted(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (!isWritable(text)) {
            return null;
        }
        try {
            int length = 2;
            for (int offset = 0; offset < text.length();) {
                final int codePoint = text.codePointAt(offset);
                length = Math.addExact(length, quotedLength(codePoint, nextIsAsciiDigit(text, offset, codePoint)));
                offset += Character.charCount(codePoint);
            }
            final StringBuilder result = new StringBuilder(length);
            result.append('"');
            for (int offset = 0; offset < text.length();) {
                final int codePoint = text.codePointAt(offset);
                appendQuoted(result, codePoint, nextIsAsciiDigit(text, offset, codePoint));
                offset += Character.charCount(codePoint);
            }
            return result.append('"').toString();
        } catch (final ArithmeticException ignored) {
            return null;
        }
    }

    /**
     * Writes a single-quoted raw one-line string.
     *
     * @param text decoded scalar text
     * @return raw literal, or {@code null} when a quote, line terminator, malformed surrogate or excessive length
     *         occurs
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Nullable
    static String raw(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (!isWritable(text) || text.indexOf('\'') >= 0 || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
            return null;
        }
        try {
            final int length = Math.addExact(text.length(), 2);
            final char[] result = new char[length];
            result[0] = '\'';
            text.getChars(0, text.length(), result, 1);
            result[length - 1] = '\'';
            return new String(result);
        } catch (final ArithmeticException ignored) {
            return null;
        }
    }

    /**
     * Writes an escaped or raw text block using one closing-delimiter indentation.
     *
     * <p>Decoded LF characters become {@code lineEnding}. A closer follows the final content directly unless decoded
     * text ends in LF, in which case it occupies its own indented line.
     *
     * @param text decoded scalar text whose logical line separator is LF
     * @param indentation blanks and tabs used before content and closer lines
     * @param lineEnding exact LF, CRLF or lone CR in the source literal
     * @param raw whether to use triple single quotes without escapes
     * @return text-block literal, or {@code null} when the form cannot preserve text
     * @throws NullPointerException if a string argument is {@code null}
     * @throws IllegalArgumentException if indentation or line ending is invalid
     */
    @Nullable
    static String textBlock(@NotNull final String text, @NotNull final String indentation,
                            @NotNull final String lineEnding, final boolean raw) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(indentation, "indentation");
        Objects.requireNonNull(lineEnding, "lineEnding");
        requireIndentation(indentation);
        LineStyle.requireLineEnding(lineEnding);
        if (!isWritable(text)) {
            return null;
        }
        if (raw && !rawBlockWritable(text)) {
            return null;
        }
        try {
            int length = 6;
            length = Math.addExact(length, lineEnding.length());
            int lineStart = 0;
            while (lineStart <= text.length()) {
                final int lineFeed = text.indexOf('\n', lineStart);
                final int lineEnd = lineFeed < 0 ? text.length() : lineFeed;
                length = Math.addExact(length, indentation.length());
                length = Math.addExact(length,
                        raw ? lineEnd - lineStart : escapedBlockLineLength(text, lineStart, lineEnd,
                                lineFeed < 0 && !text.endsWith("\n")));
                if (lineFeed < 0) {
                    break;
                }
                length = Math.addExact(length, lineEnding.length());
                lineStart = lineFeed + 1;
                if (lineStart == text.length()) {
                    length = Math.addExact(length, indentation.length());
                    break;
                }
            }
            final String delimiter = raw ? "'''" : "\"\"\"";
            final StringBuilder result = new StringBuilder(length);
            result.append(delimiter).append(lineEnding);
            lineStart = 0;
            while (lineStart <= text.length()) {
                final int lineFeed = text.indexOf('\n', lineStart);
                final int lineEnd = lineFeed < 0 ? text.length() : lineFeed;
                result.append(indentation);
                if (raw) {
                    result.append(text, lineStart, lineEnd);
                } else {
                    appendEscapedBlockLine(result, text, lineStart, lineEnd,
                            lineFeed < 0 && !text.endsWith("\n"));
                }
                if (lineFeed < 0) {
                    break;
                }
                result.append(lineEnding);
                lineStart = lineFeed + 1;
                if (lineStart == text.length()) {
                    result.append(indentation);
                    break;
                }
            }
            return result.append(delimiter).toString();
        } catch (final ArithmeticException ignored) {
            return null;
        }
    }

    /**
     * Applies one INI profile's enclosing-quote rule.
     *
     * @param text value text as it must decode
     * @param rules active profile rules
     * @param oldQuote prior enclosing quote character, or NUL without one
     * @return bare or enclosed text, or {@code null} for malformed UTF-16 or excessive output length
     * @throws NullPointerException if {@code text} or {@code rules} is {@code null}
     * @throws IllegalArgumentException if {@code oldQuote} is neither NUL nor a quote
     */
    @Nullable
    static String ini(@NotNull final String text, @NotNull final LexicalRules rules, final char oldQuote) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(rules, "rules");
        if (oldQuote != '\0' && oldQuote != '\'' && oldQuote != '"') {
            throw new IllegalArgumentException("oldQuote must be NUL, single quote, or double quote");
        }
        if (!isWritable(text)) {
            return null;
        }
        boolean quote = oldQuote != '\0';
        char selected = oldQuote;
        if (!quote && !text.isEmpty()) {
            quote = rules.isBlank(text.codePointAt(0)) || rules.isBlank(text.codePointBefore(text.length()));
            if (!quote && text.length() >= 2) {
                final char first = text.charAt(0);
                quote = (first == '\'' || first == '"') && text.charAt(text.length() - 1) == first;
            }
            selected = '"';
        }
        if (!quote) {
            return text;
        }
        try {
            final int length = Math.addExact(text.length(), 2);
            final char[] result = new char[length];
            result[0] = selected;
            text.getChars(0, text.length(), result, 1);
            result[length - 1] = selected;
            return new String(result);
        } catch (final ArithmeticException ignored) {
            return null;
        }
    }

    /**
     * Reports whether text consists only of complete Unicode scalar sequences.
     *
     * @param text candidate UTF-16 sequence
     * @return {@code false} exactly when an unpaired surrogate occurs
     * @throws NullPointerException if {@code text} is {@code null}
     */
    static boolean isWritable(@NotNull final CharSequence text) {
        Objects.requireNonNull(text, "text");
        int offset = 0;
        while (offset < text.length()) {
            final char unit = text.charAt(offset);
            if (Character.isHighSurrogate(unit)) {
                if (offset + 1 >= text.length() || !Character.isLowSurrogate(text.charAt(offset + 1))) {
                    return false;
                }
                offset += 2;
            } else if (Character.isLowSurrogate(unit)) {
                return false;
            } else {
                offset++;
            }
        }
        return true;
    }

    /**
     * Appends one code point with the one-line quoted escape table.
     *
     * @param result destination
     * @param codePoint scalar value
     * @param digitAfter whether an ASCII digit immediately follows U+0000
     */
    private static void appendQuoted(@NotNull final StringBuilder result, final int codePoint,
                                     final boolean digitAfter) {
        switch (codePoint) {
            case '\\' -> result.append("\\\\");
            case '"' -> result.append("\\\"");
            case '\n' -> result.append("\\n");
            case '\r' -> result.append("\\r");
            case '\b' -> result.append("\\b");
            case '\f' -> result.append("\\f");
            case 0 -> result.append(digitAfter ? "\\u{0}" : "\\0");
            default -> {
                if (requiresUnicodeEscape(codePoint)) {
                    appendUnicodeEscape(result, codePoint);
                } else {
                    result.appendCodePoint(codePoint);
                }
            }
        }
    }

    /**
     * Returns the encoded length of one quoted code point.
     *
     * @param codePoint scalar value
     * @param digitAfter whether an ASCII digit follows U+0000
     * @return positive encoded UTF-16 length
     */
    private static int quotedLength(final int codePoint, final boolean digitAfter) {
        return switch (codePoint) {
            case '\\', '"', '\n', '\r', '\b', '\f' -> 2;
            case 0 -> digitAfter ? 5 : 2;
            default -> requiresUnicodeEscape(codePoint)
                    ? 4 + Integer.toHexString(codePoint).length() : Character.charCount(codePoint);
        };
    }

    /**
     * Tests whether the escape table writes a scalar as a braced Unicode escape.
     *
     * @param codePoint scalar value
     * @return whether a Unicode escape is required
     */
    private static boolean requiresUnicodeEscape(final int codePoint) {
        return (codePoint >= 0x0001 && codePoint <= 0x0008)
                || codePoint == 0x000B || codePoint == 0x000C
                || (codePoint >= 0x000E && codePoint <= 0x001F)
                || codePoint == 0x007F || codePoint == 0x0085
                || codePoint == 0x2028 || codePoint == 0x2029 || codePoint == 0xFEFF
                || (codePoint >= 0x202A && codePoint <= 0x202E)
                || (codePoint >= 0x2066 && codePoint <= 0x2069);
    }

    /**
     * Appends an upper-case hexadecimal Unicode escape.
     *
     * @param result destination
     * @param codePoint scalar value
     */
    private static void appendUnicodeEscape(@NotNull final StringBuilder result, final int codePoint) {
        result.append("\\u{").append(Integer.toHexString(codePoint).toUpperCase(java.util.Locale.ROOT)).append('}');
    }

    /**
     * Tests whether an ASCII digit follows one code point.
     *
     * @param text complete text
     * @param offset current UTF-16 offset
     * @param codePoint current scalar value
     * @return whether the next code unit is an ASCII digit
     */
    private static boolean nextIsAsciiDigit(@NotNull final String text, final int offset, final int codePoint) {
        final int next = offset + Character.charCount(codePoint);
        return next < text.length() && text.charAt(next) >= '0' && text.charAt(next) <= '9';
    }

    /**
     * Validates a closing-delimiter indentation.
     *
     * @param indentation candidate indentation
     * @throws IllegalArgumentException if another character occurs
     */
    private static void requireIndentation(@NotNull final String indentation) {
        for (int index = 0; index < indentation.length(); index++) {
            final char character = indentation.charAt(index);
            if (character != ' ' && character != '\t') {
                throw new IllegalArgumentException("indentation must contain only blanks and tabs");
            }
        }
    }

    /**
     * Reports whether a raw block can preserve delimiters and line-end blanks.
     *
     * @param text decoded text
     * @return whether no closer, ambiguous closer prefix or stripped line-end blank occurs
     */
    private static boolean rawBlockWritable(@NotNull final String text) {
        if (text.contains("'''") || (!text.endsWith("\n") && text.endsWith("'"))) {
            return false;
        }
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if ((character == ' ' || character == '\t')
                    && (index + 1 == text.length() || text.charAt(index + 1) == '\n')) {
                return false;
            }
        }
        return true;
    }

    /**
     * Computes one escaped block-line length.
     *
     * @param text complete decoded text
     * @param start inclusive line start
     * @param end exclusive line end
     * @param beforeCloser whether the line is directly followed by the closer
     * @return encoded line length
     */
    private static int escapedBlockLineLength(@NotNull final String text, final int start, final int end,
                                              final boolean beforeCloser) {
        int trailing = end;
        while (trailing > start && (text.charAt(trailing - 1) == ' ' || text.charAt(trailing - 1) == '\t')) {
            trailing--;
        }
        int length = Math.multiplyExact(end - trailing, 2);
        int quoteRun = 0;
        for (int offset = start; offset < trailing;) {
            final int codePoint = text.codePointAt(offset);
            final int encodedLength;
            if (codePoint == '\\' || codePoint == '\r' || codePoint == '\b' || codePoint == '\f') {
                encodedLength = 2;
                quoteRun = 0;
            } else if (codePoint == '"') {
                final boolean completesTriple = quoteRun >= 2;
                final boolean touchesCloser = beforeCloser && offset + 1 == trailing;
                encodedLength = completesTriple || touchesCloser ? 2 : 1;
                quoteRun = encodedLength == 2 ? 0 : quoteRun + 1;
            } else if (codePoint == 0) {
                encodedLength = nextIsAsciiDigit(text, offset, codePoint) ? 5 : 2;
                quoteRun = 0;
            } else if (requiresUnicodeEscape(codePoint)) {
                encodedLength = 4 + Integer.toHexString(codePoint).length();
                quoteRun = 0;
            } else {
                encodedLength = Character.charCount(codePoint);
                quoteRun = 0;
            }
            length = Math.addExact(length, encodedLength);
            offset += Character.charCount(codePoint);
        }
        return length;
    }

    /**
     * Appends one escaped block content line.
     *
     * @param result destination
     * @param text complete decoded text
     * @param start inclusive line start
     * @param end exclusive line end
     * @param beforeCloser whether the line is directly followed by the closer
     */
    private static void appendEscapedBlockLine(@NotNull final StringBuilder result, @NotNull final String text,
                                               final int start, final int end, final boolean beforeCloser) {
        int trailing = end;
        while (trailing > start && (text.charAt(trailing - 1) == ' ' || text.charAt(trailing - 1) == '\t')) {
            trailing--;
        }
        int quoteRun = 0;
        for (int offset = start; offset < trailing;) {
            final int codePoint = text.codePointAt(offset);
            if (codePoint == '\\') {
                result.append("\\\\");
                quoteRun = 0;
            } else if (codePoint == '"') {
                final boolean completesTriple = quoteRun >= 2;
                final boolean touchesCloser = beforeCloser && offset + 1 == trailing;
                if (completesTriple || touchesCloser) {
                    result.append("\\\"");
                    quoteRun = 0;
                } else {
                    result.append('"');
                    quoteRun++;
                }
            } else if (codePoint == '\r') {
                result.append("\\r");
                quoteRun = 0;
            } else if (codePoint == '\b') {
                result.append("\\b");
                quoteRun = 0;
            } else if (codePoint == '\f') {
                result.append("\\f");
                quoteRun = 0;
            } else if (codePoint == 0) {
                result.append(nextIsAsciiDigit(text, offset, codePoint) ? "\\u{0}" : "\\0");
                quoteRun = 0;
            } else if (requiresUnicodeEscape(codePoint)) {
                appendUnicodeEscape(result, codePoint);
                quoteRun = 0;
            } else {
                result.appendCodePoint(codePoint);
                quoteRun = 0;
            }
            offset += Character.charCount(codePoint);
        }
        for (int offset = trailing; offset < end; offset++) {
            result.append(text.charAt(offset) == ' ' ? "\\s" : "\\t");
        }
    }
}
