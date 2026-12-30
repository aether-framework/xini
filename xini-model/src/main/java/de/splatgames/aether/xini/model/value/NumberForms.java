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

import de.splatgames.aether.nodes.lex.literal.FloatLiterals;
import de.splatgames.aether.nodes.lex.literal.FloatResult;
import de.splatgames.aether.nodes.lex.literal.IntegerLiterals;
import de.splatgames.aether.nodes.lex.literal.IntegerResult;
import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.List;

/**
 * Recognizes and decodes the complete integer and binary floating-point grammars.
 *
 * <p>Shape validation precedes framework decoding because the framework accepts a wider numeric grammar. Every scan is
 * iterative and uses ASCII characters only.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("removal") // the deprecated nested types leave the public API in 1.0, not this code
final class NumberForms {

    /**
     * Largest unsigned 64-bit integer.
     */
    @NotNull
    private static final BigInteger U64_MAXIMUM = BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE);

    /**
     * Prevents construction of the stateless scanner.
     */
    private NumberForms() {
    }

    /**
     * Classifies one complete integer spelling.
     *
     * @param text exact candidate text
     * @return the classification, or {@code null} when the integer grammar does not match
     * @throws IllegalStateException if the decoder rejects a syntactically validated integer
     */
    @Nullable
    static ClassifiedLiteral integer(@NotNull final String text) {
        int position = signEnd(text);
        if (position >= text.length()) {
            return null;
        }
        final int signEnd = position;
        int radix = 10;
        if (position + 2 <= text.length() && text.charAt(position) == '0' && position + 1 < text.length()) {
            final char prefix = text.charAt(position + 1);
            if (prefix == 'x') {
                radix = 16;
                position += 2;
            } else if (prefix == 'o') {
                radix = 8;
                position += 2;
            } else if (prefix == 'b') {
                radix = 2;
                position += 2;
            }
        }
        final int digitsStart = position;
        char suffix = LiteralStyle.NO_SUFFIX;
        int digitsEnd = text.length();
        if (digitsEnd > digitsStart) {
            final char last = text.charAt(digitsEnd - 1);
            if (last == 'L' || last == 'l') {
                suffix = last;
                digitsEnd--;
            }
        }
        if (digitsStart == digitsEnd || !validDigits(text, digitsStart, digitsEnd, radix)) {
            return null;
        }
        if (radix == 10 && text.charAt(digitsStart) == '0' && countDigits(text, digitsStart, digitsEnd) != 1) {
            return null;
        }

        final LiteralStyle style = integerStyle(text, digitsStart, digitsEnd, radix, suffix);
        final IntegerResult decoded = IntegerLiterals.parseLong(text, digitsStart, digitsEnd, radix, '_', true);
        if (decoded instanceof IntegerResult.Malformed) {
            throw new IllegalStateException("validated integer was rejected by the decoder");
        }
        final String subject = suffix == LiteralStyle.NO_SUFFIX ? "an integer" : "a long";
        if (decoded instanceof IntegerResult.Overflow) {
            return text(text, style, new LiteralFinding(LiteralFinding.Kind.NUMBER_OUT_OF_RANGE, subject, null));
        }
        final long bits = ((IntegerResult.Value) decoded).bits();
        final BigInteger magnitude = bits >= 0 ? BigInteger.valueOf(bits)
                : new BigInteger(Long.toUnsignedString(bits));
        final boolean negative = signEnd > 0 && text.charAt(0) == '-';
        final BigInteger value;
        if (negative) {
            if (Long.compareUnsigned(bits, Long.MIN_VALUE) > 0) {
                return text(text, style, new LiteralFinding(LiteralFinding.Kind.NUMBER_OUT_OF_RANGE, subject, null));
            }
            value = magnitude.negate();
        } else {
            value = magnitude;
        }
        if (suffix != LiteralStyle.NO_SUFFIX
                && (value.compareTo(BigInteger.valueOf(Long.MIN_VALUE)) < 0
                || value.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0)) {
            return text(text, style, new LiteralFinding(LiteralFinding.Kind.NUMBER_OUT_OF_RANGE, subject, null));
        }
        final XiniType type;
        final boolean adaptable = suffix == LiteralStyle.NO_SUFFIX;
        if (!adaptable) {
            type = XiniType.LONG;
        } else if (value.compareTo(BigInteger.valueOf(Integer.MIN_VALUE)) >= 0
                && value.compareTo(BigInteger.valueOf(Integer.MAX_VALUE)) <= 0) {
            type = XiniType.INT;
        } else if (value.compareTo(BigInteger.valueOf(Long.MIN_VALUE)) >= 0
                && value.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) <= 0) {
            type = XiniType.LONG;
        } else if (value.signum() >= 0 && value.compareTo(U64_MAXIMUM) <= 0) {
            type = XiniType.sized(64, false);
        } else {
            return text(text, style, new LiteralFinding(LiteralFinding.Kind.NUMBER_OUT_OF_RANGE, subject, null));
        }
        final LiteralFinding finding = suffix == 'l'
                ? new LiteralFinding(LiteralFinding.Kind.LOWERCASE_LONG_SUFFIX, null, null) : null;
        return result(text, new XiniValue.Int(value, type, adaptable, text), style, finding);
    }

    /**
     * Classifies one complete binary floating-point spelling.
     *
     * @param text exact candidate text
     * @return the classification, or {@code null} when the floating-point grammar does not match
     * @throws IllegalStateException if the decoder rejects a syntactically validated floating-point literal
     */
    @Nullable
    static ClassifiedLiteral real(@NotNull final String text) {
        final int start = signEnd(text);
        if (start >= text.length()) {
            return null;
        }
        if (text.regionMatches(start, "Infinity", 0, 8) && start + 8 == text.length()) {
            final double value = start == 1 && text.charAt(0) == '-' ? Double.NEGATIVE_INFINITY
                    : Double.POSITIVE_INFINITY;
            final LiteralStyle style = new LiteralStyle.Builder(LiteralStyle.Form.FLOAT).sign(text).build();
            return result(text, new XiniValue.Real(value, XiniType.DOUBLE, true, text), style, null);
        }
        if (start == 0 && text.equals("NaN")) {
            final LiteralStyle style = new LiteralStyle.Builder(LiteralStyle.Form.FLOAT).build();
            return result(text, new XiniValue.Real(Double.NaN, XiniType.DOUBLE, true, text), style, null);
        }

        char suffix = LiteralStyle.NO_SUFFIX;
        int end = text.length();
        final char last = text.charAt(end - 1);
        if (last == 'F' || last == 'f' || last == 'D' || last == 'd') {
            suffix = last;
            end--;
        }
        if (start >= end) {
            return null;
        }
        final int integerEnd = scanDecimalRun(text, start, end);
        if (integerEnd < 0 || integerEnd == start) {
            return null;
        }
        if (text.charAt(start) == '0' && countDigits(text, start, integerEnd) != 1) {
            return null;
        }
        int position = integerEnd;
        boolean fraction = false;
        int fractionDigits = 0;
        if (position < end && text.charAt(position) == '.') {
            fraction = true;
            final int fractionStart = ++position;
            position = scanDecimalRun(text, position, end);
            if (position < 0 || position == fractionStart) {
                return null;
            }
            fractionDigits = countDigits(text, fractionStart, position);
        }
        boolean exponent = false;
        if (position < end && (text.charAt(position) == 'e' || text.charAt(position) == 'E')) {
            exponent = true;
            position++;
            if (position < end && (text.charAt(position) == '+' || text.charAt(position) == '-')) {
                position++;
            }
            final int exponentStart = position;
            position = scanDecimalRun(text, position, end);
            if (position < 0 || position == exponentStart) {
                return null;
            }
        }
        if (position != end || (!fraction && !exponent && suffix == LiteralStyle.NO_SUFFIX)) {
            return null;
        }

        final LiteralStyle style = new LiteralStyle.Builder(LiteralStyle.Form.FLOAT).sign(text)
                .groupSize(groupSize(text, start, integerEnd, 10)).separators(text.indexOf('_') >= 0)
                .suffix(suffix).fraction(fraction).fractionDigits(fractionDigits).exponent(exponent).build();
        final FloatResult decoded = FloatLiterals.parseDouble(text, start, end, '_', false);
        if (decoded instanceof FloatResult.Malformed) {
            throw new IllegalStateException("validated float was rejected by the decoder");
        }
        final String subject = suffix == 'F' || suffix == 'f' ? "a float" : "a double";
        if (decoded instanceof FloatResult.OutOfRange) {
            return text(text, style, new LiteralFinding(LiteralFinding.Kind.NUMBER_OUT_OF_RANGE, subject, null));
        }
        double value = ((FloatResult.Value) decoded).value();
        if (start == 1 && text.charAt(0) == '-') {
            value = -value;
        }
        final XiniType type;
        final boolean adaptable;
        if (suffix == 'F' || suffix == 'f') {
            final String clean = withoutSeparators(text, start, end);
            final float floatValue = Float.parseFloat(clean);
            if (Float.isInfinite(floatValue) || (floatValue == 0.0f && value != 0.0)) {
                return text(text, style, new LiteralFinding(LiteralFinding.Kind.NUMBER_OUT_OF_RANGE, "a float", null));
            }
            value = start == 1 && text.charAt(0) == '-' ? -(double) floatValue : (double) floatValue;
            type = XiniType.FLOAT;
            adaptable = false;
        } else {
            type = XiniType.DOUBLE;
            adaptable = suffix == LiteralStyle.NO_SUFFIX;
        }
        final LiteralFinding finding = (suffix == 'D' || suffix == 'd') && !fraction && !exponent
                ? new LiteralFinding(LiteralFinding.Kind.DOUBLE_SUFFIX_LOOKS_LIKE_UNIT, null,
                Double.toString(value)) : null;
        return result(text, new XiniValue.Real(value, type, adaptable, text), style, finding);
    }

    /**
     * Builds style observations for a validated integer.
     *
     * @param text source text
     * @param start magnitude start
     * @param end magnitude end
     * @param radix radix
     * @param suffix suffix
     * @return the style
     */
    @NotNull
    private static LiteralStyle integerStyle(@NotNull final String text, final int start, final int end,
                                             final int radix, final char suffix) {
        boolean lower = false;
        boolean upper = false;
        if (radix == 16) {
            for (int index = start; index < end; index++) {
                final char character = text.charAt(index);
                lower |= character >= 'a' && character <= 'f';
                upper |= character >= 'A' && character <= 'F';
            }
        }
        final LiteralStyle.LetterCase letterCase;
        if (lower && upper) {
            letterCase = LiteralStyle.LetterCase.MIXED;
        } else if (lower) {
            letterCase = LiteralStyle.LetterCase.LOWER;
        } else if (upper) {
            letterCase = LiteralStyle.LetterCase.UPPER;
        } else {
            letterCase = LiteralStyle.LetterCase.NONE;
        }
        return new LiteralStyle.Builder(LiteralStyle.Form.INTEGER).sign(text).radix(radix)
                .digitCount(countDigits(text, start, end)).digitCase(letterCase)
                .groupSize(groupSize(text, start, end, radix)).separators(text.indexOf('_') >= 0)
                .suffix(suffix).build();
    }

    /**
     * Returns the first character behind an optional sign.
     *
     * @param text source text
     * @return zero or one
     */
    private static int signEnd(@NotNull final String text) {
        return !text.isEmpty() && (text.charAt(0) == '+' || text.charAt(0) == '-') ? 1 : 0;
    }

    /**
     * Validates a complete integer digit run.
     *
     * @param text source text
     * @param start inclusive start
     * @param end exclusive end
     * @param radix radix
     * @return whether digits and separators are valid
     */
    private static boolean validDigits(@NotNull final String text, final int start, final int end, final int radix) {
        final int scanned = scanDigitRun(text, start, end);
        if (scanned != end) {
            return false;
        }
        for (int index = start; index < end; index++) {
            final char character = text.charAt(index);
            if (character == '_') {
                continue;
            }
            final int digit = digit(character);
            if (digit < 0 || digit >= radix) {
                return false;
            }
        }
        return true;
    }

    /**
     * Scans decimal digits separated by single underscores.
     *
     * @param text source text
     * @param start inclusive start
     * @param end exclusive bound
     * @return exclusive run end, or {@code -1} for a misplaced separator
     */
    private static int scanDecimalRun(@NotNull final String text, final int start, final int end) {
        int position = start;
        while (position < end && text.charAt(position) >= '0' && text.charAt(position) <= '9') {
            position++;
            if (position < end && text.charAt(position) == '_') {
                if (position + 1 >= end || text.charAt(position + 1) < '0' || text.charAt(position + 1) > '9') {
                    return -1;
                }
                position++;
            }
        }
        return position;
    }

    /**
     * Scans decimal-or-hex digit characters separated by single underscores.
     *
     * @param text source text
     * @param start inclusive start
     * @param end exclusive bound
     * @return exclusive run end, or {@code -1} for a misplaced separator
     */
    private static int scanDigitRun(@NotNull final String text, final int start, final int end) {
        int position = start;
        while (position < end && digit(text.charAt(position)) >= 0) {
            position++;
            if (position < end && text.charAt(position) == '_') {
                if (position + 1 >= end || digit(text.charAt(position + 1)) < 0) {
                    return -1;
                }
                position++;
            }
        }
        return position;
    }

    /**
     * Returns the ASCII digit value used by numeric scans.
     *
     * @param character candidate character
     * @return 0 through 15, or {@code -1}
     */
    private static int digit(final char character) {
        if (character >= '0' && character <= '9') {
            return character - '0';
        }
        if (character >= 'a' && character <= 'f') {
            return character - 'a' + 10;
        }
        if (character >= 'A' && character <= 'F') {
            return character - 'A' + 10;
        }
        return -1;
    }

    /**
     * Counts digits while excluding separators.
     *
     * @param text source text
     * @param start inclusive start
     * @param end exclusive end
     * @return digit count
     */
    static int countDigits(@NotNull final String text, final int start, final int end) {
        int count = 0;
        for (int index = start; index < end; index++) {
            if (text.charAt(index) != '_') {
                count++;
            }
        }
        return count;
    }

    /**
     * Computes a regular source grouping supported for one radix.
     *
     * @param text source text
     * @param start inclusive digit-run start
     * @param end exclusive digit-run end
     * @param radix radix
     * @return the regular group width, or zero
     */
    static int groupSize(@NotNull final String text, final int start, final int end, final int radix) {
        final int firstSeparator = text.indexOf('_', start, end);
        if (firstSeparator < 0) {
            return 0;
        }
        final int firstLength = firstSeparator - start;
        int position = firstSeparator + 1;
        int next = text.indexOf('_', position, end);
        final int size = (next < 0 ? end : next) - position;
        if (firstLength < 1 || firstLength > size || !regularSize(radix, size)) {
            return 0;
        }
        while (next >= 0) {
            position = next + 1;
            next = text.indexOf('_', position, end);
            if ((next < 0 ? end : next) - position != size) {
                return 0;
            }
        }
        return size;
    }

    /**
     * Tests supported group widths for a radix.
     *
     * @param radix radix
     * @param size group width
     * @return whether the width is regular
     */
    private static boolean regularSize(final int radix, final int size) {
        return switch (radix) {
            case 10 -> size == 3;
            case 16 -> size == 2 || size == 4;
            case 2 -> size == 4 || size == 8;
            default -> false;
        };
    }

    /**
     * Copies a bounded validated float range without separators.
     *
     * @param text source text
     * @param start inclusive start behind a sign
     * @param end exclusive end before a suffix
     * @return separator-free decimal text
     */
    @NotNull
    private static String withoutSeparators(@NotNull final String text, final int start, final int end) {
        if (text.indexOf('_', start, end) < 0) {
            return text.substring(start, end);
        }
        final StringBuilder result = new StringBuilder(end - start);
        for (int index = start; index < end; index++) {
            final char character = text.charAt(index);
            if (character != '_') {
                result.append(character);
            }
        }
        return result.toString();
    }

    /**
     * Creates a text classification with one finding.
     *
     * @param text source text
     * @param style matched style
     * @param finding sole finding
     * @return the classification
     */
    @NotNull
    private static ClassifiedLiteral text(@NotNull final String text, @NotNull final LiteralStyle style,
                                          @NotNull final LiteralFinding finding) {
        return new ClassifiedLiteral(text, null, style, List.of(finding));
    }

    /**
     * Creates a typed classification with an optional finding.
     *
     * @param text source text
     * @param value typed value
     * @param style matched style
     * @param finding sole finding, or {@code null}
     * @return the classification
     */
    @NotNull
    private static ClassifiedLiteral result(@NotNull final String text, @NotNull final XiniValue value,
                                            @NotNull final LiteralStyle style,
                                            @Nullable final LiteralFinding finding) {
        return new ClassifiedLiteral(text, value, style, finding == null ? List.of() : List.of(finding));
    }
}
