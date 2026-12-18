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

package de.splatgames.aether.xini.model.value;

import de.splatgames.aether.nodes.lex.literal.BigIntegerResult;
import de.splatgames.aether.nodes.lex.literal.IntegerLiterals;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;

/**
 * Decodes the bounded text forms used by lenient value conversion.
 *
 * <p>All scans are iterative and use ASCII grammar rules. Arbitrary-precision values are allocated only after their
 * digit count has been checked.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConversionTexts {

    /**
     * Largest absolute decimal exponent accepted by the bounded decoder.
     */
    private static final long MAX_EXPONENT = 999_999_999L;

    /**
     * Prevents construction of the stateless decoder.
     */
    private ConversionTexts() {
    }

    /**
     * Removes ASCII space and tab characters from both ends.
     *
     * @param text the text to trim
     * @return the original instance when unchanged, otherwise the trimmed text
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    static String trimBlanks(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        int start = 0;
        int end = text.length();
        while (start < end && isBlank(text.charAt(start))) {
            start++;
        }
        while (end > start && isBlank(text.charAt(end - 1))) {
            end--;
        }
        return start == 0 && end == text.length() ? text : text.substring(start, end);
    }

    /**
     * Decodes the narrow ASCII boolean vocabulary.
     *
     * @param text the complete untrimmed candidate
     * @return the Boolean value, or {@code null} when the text is not a supported spelling
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Nullable
    static Boolean bool(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (asciiEquals(text, "true") || asciiEquals(text, "yes") || asciiEquals(text, "on")
                || text.equals("1")) {
            return Boolean.TRUE;
        }
        if (asciiEquals(text, "false") || asciiEquals(text, "no") || asciiEquals(text, "off")
                || text.equals("0")) {
            return Boolean.FALSE;
        }
        return null;
    }

    /**
     * Removes decimal leading zeros without uncovering a radix prefix.
     *
     * @param text the complete candidate number
     * @return normalized text, the original instance when unchanged, or {@code null} for an uncovered radix prefix
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Nullable
    static String stripLeadingZeros(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final int signEnd = !text.isEmpty() && (text.charAt(0) == '+' || text.charAt(0) == '-') ? 1 : 0;
        int position = signEnd;
        while (position + 1 < text.length() && text.charAt(position) == '0'
                && isDigit(text.charAt(position + 1))) {
            position++;
        }
        if (position == signEnd) {
            return text;
        }
        final String remainder = text.substring(position);
        if (remainder.length() >= 2 && remainder.charAt(0) == '0'
                && (remainder.charAt(1) == 'x' || remainder.charAt(1) == 'o' || remainder.charAt(1) == 'b')) {
            return null;
        }
        return signEnd == 0 ? remainder : text.substring(0, signEnd) + remainder;
    }

    /**
     * Decodes a validated unsuffixed integer under the conversion digit limit.
     *
     * @param text validated integer text
     * @param radix the validated radix
     * @return the exact signed value, or {@code null} when the limit or decoder rejects it
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Nullable
    static BigInteger bigInteger(@NotNull final String text, final int radix) {
        Objects.requireNonNull(text, "text");
        final boolean negative = !text.isEmpty() && text.charAt(0) == '-';
        int start = !text.isEmpty() && (text.charAt(0) == '+' || negative) ? 1 : 0;
        if (radix != 2 && radix != 8 && radix != 10 && radix != 16) {
            return null;
        }
        if (radix != 10) {
            final char prefix = radix == 2 ? 'b' : radix == 8 ? 'o' : 'x';
            if (start + 2 > text.length() || text.charAt(start) != '0' || text.charAt(start + 1) != prefix) {
                return null;
            }
            start += 2;
        }
        if (start >= text.length()) {
            return null;
        }
        final BigIntegerResult result = IntegerLiterals.parseBig(text, start, text.length(), radix, '_',
                XiniConversion.MAX_NUMBER_DIGITS);
        if (!(result instanceof BigIntegerResult.Value value)) {
            return null;
        }
        return negative ? value.value().negate() : value.value();
    }

    /**
     * Decodes a validated decimal spelling while preserving scale.
     *
     * @param text validated decimal integer or real text without a suffix
     * @return the exact decimal, or {@code null} when malformed or outside a conversion limit
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Nullable
    static BigDecimal decimal(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        int position = 0;
        final boolean negative;
        if (position < text.length() && (text.charAt(position) == '+' || text.charAt(position) == '-')) {
            negative = text.charAt(position) == '-';
            position++;
        } else {
            negative = false;
        }
        if (position >= text.length()) {
            return null;
        }

        final StringBuilder digits = new StringBuilder(Math.min(text.length(), XiniConversion.MAX_NUMBER_DIGITS));
        int digitCount = 0;
        int fractionDigits = 0;
        boolean point = false;
        boolean integerDigit = false;
        boolean fractionDigit = false;
        while (position < text.length()) {
            final char character = text.charAt(position);
            if (isDigit(character)) {
                digitCount++;
                if (digitCount > XiniConversion.MAX_NUMBER_DIGITS) {
                    return null;
                }
                digits.append(character);
                if (point) {
                    fractionDigits++;
                    fractionDigit = true;
                } else {
                    integerDigit = true;
                }
                position++;
            } else if (character == '_') {
                if (position == 0 || !isDigit(text.charAt(position - 1)) || position + 1 >= text.length()
                        || !isDigit(text.charAt(position + 1))) {
                    return null;
                }
                position++;
            } else if (character == '.' && !point) {
                if (!integerDigit || position + 1 >= text.length() || !isDigit(text.charAt(position + 1))) {
                    return null;
                }
                point = true;
                position++;
            } else {
                break;
            }
        }
        if (!integerDigit || (point && !fractionDigit)) {
            return null;
        }

        long exponent = 0;
        boolean exponentNegative = false;
        if (position < text.length() && (text.charAt(position) == 'e' || text.charAt(position) == 'E')) {
            position++;
            if (position < text.length() && (text.charAt(position) == '+' || text.charAt(position) == '-')) {
                exponentNegative = text.charAt(position) == '-';
                position++;
            }
            boolean exponentDigit = false;
            while (position < text.length()) {
                final char character = text.charAt(position);
                if (isDigit(character)) {
                    exponentDigit = true;
                    if (exponent <= MAX_EXPONENT) {
                        exponent = exponent * 10 + character - '0';
                    }
                    if (exponent > MAX_EXPONENT) {
                        return null;
                    }
                    position++;
                } else if (character == '_') {
                    if (position == 0 || !isDigit(text.charAt(position - 1)) || position + 1 >= text.length()
                            || !isDigit(text.charAt(position + 1))) {
                        return null;
                    }
                    position++;
                } else {
                    return null;
                }
            }
            if (!exponentDigit) {
                return null;
            }
        }
        if (position != text.length()) {
            return null;
        }
        final long signedExponent = exponentNegative ? -exponent : exponent;
        final int scale = (int) (fractionDigits - signedExponent);
        BigInteger unscaled = new BigInteger(digits.toString());
        if (negative) {
            unscaled = unscaled.negate();
        }
        return new BigDecimal(unscaled, scale);
    }

    /**
     * Rewrites every unit slice to the table's case-exact spelling.
     *
     * @param literals the target unit table
     * @param shape the split candidate text
     * @return canonicalized text, the original shape text when unchanged, or {@code null} for an unknown unit
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    static String canonicalUnits(@NotNull final UnitLiterals literals, @NotNull final UnitLiteralShape shape) {
        Objects.requireNonNull(literals, "literals");
        Objects.requireNonNull(shape, "shape");
        final String source = shape.text();
        StringBuilder result = null;
        int copied = 0;
        for (int part = 0; part < shape.size(); part++) {
            final int start = shape.unitStart(part);
            final int end = shape.unitEnd(part);
            String canonical = null;
            for (final String unit : literals.units()) {
                if (unit.length() == end - start && asciiEquals(source, start, end, unit)) {
                    canonical = unit;
                    break;
                }
            }
            if (canonical == null) {
                return null;
            }
            if (!source.regionMatches(start, canonical, 0, canonical.length())) {
                if (result == null) {
                    result = new StringBuilder(source.length());
                }
                result.append(source, copied, start).append(canonical);
                copied = end;
            }
        }
        if (result == null) {
            return source;
        }
        return result.append(source, copied, source.length()).toString();
    }

    /**
     * Abbreviates a map key to 64 UTF-16 units without ending on a high surrogate.
     *
     * @param key complete map key
     * @return bounded display key
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    static String displayKey(@NotNull final String key) {
        Objects.requireNonNull(key, "key");
        if (key.length() <= 64) {
            return key;
        }
        int end = 64;
        if (Character.isHighSurrogate(key.charAt(end - 1))) {
            end--;
        }
        return key.substring(0, end) + "...";
    }

    /**
     * Tests the two grammar blank characters.
     *
     * @param character a UTF-16 unit
     * @return whether the character is ASCII space or tab
     */
    private static boolean isBlank(final char character) {
        return character == ' ' || character == '\t';
    }

    /**
     * Tests an ASCII decimal digit.
     *
     * @param character a UTF-16 unit
     * @return whether the character is from zero through nine
     */
    private static boolean isDigit(final char character) {
        return character >= '0' && character <= '9';
    }

    /**
     * Compares complete text with an ASCII word without Unicode folding.
     *
     * @param text candidate text
     * @param expected lower-case ASCII word
     * @return whether the texts differ only by ASCII letter case
     */
    private static boolean asciiEquals(@NotNull final String text, @NotNull final String expected) {
        return text.length() == expected.length() && asciiEquals(text, 0, text.length(), expected);
    }

    /**
     * Compares a source slice with an ASCII word without Unicode folding.
     *
     * @param text source text
     * @param start inclusive slice start
     * @param end exclusive slice end
     * @param expected canonical ASCII word
     * @return whether the slice differs only by ASCII letter case
     */
    private static boolean asciiEquals(@NotNull final String text, final int start, final int end,
                                       @NotNull final String expected) {
        if (end - start != expected.length()) {
            return false;
        }
        for (int index = 0; index < expected.length(); index++) {
            if (foldAscii(text.charAt(start + index)) != foldAscii(expected.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Folds one upper-case ASCII letter and leaves every other character unchanged.
     *
     * @param character a UTF-16 unit
     * @return lower-case ASCII for {@code A-Z}, otherwise the input
     */
    private static char foldAscii(final char character) {
        return character >= 'A' && character <= 'Z' ? (char) (character + ('a' - 'A')) : character;
    }
}
