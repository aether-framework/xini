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

package de.splatgames.aether.xini.syntax.lex;

import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Scans one unsigned script number without decoding its value.
 *
 * <p>The scanner chooses radix syntax before decimal syntax and a complete unit shape before a decimal exponent, except
 * for an exponent with a floating-point suffix, as in {@code 1e3F}: neither letter can name a declared unit. It
 * consumes an identifier tail into malformed numbers so later phases never reinterpret part of one attempted literal as
 * a name.
 * Work is linear in the supplied range and the source sequence is never copied unless unit classification is needed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptNumbers {

    /**
     * Prevents instantiation of the stateless scanner.
     */
    private ScriptNumbers() {
    }

    /**
     * Scans the token that begins with an ASCII digit in a bounded source range.
     *
     * @param text source sequence containing the range
     * @param start inclusive token start
     * @param end exclusive scan bound
     * @return literal kind, exclusive token end and malformed-number facts
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= start <= end <= text.length()} does not hold
     * @throws IllegalArgumentException if the range is empty or does not begin with an ASCII digit
     */
    @NotNull
    @Contract(pure = true)
    static Scan scan(@NotNull final CharSequence text, final int start, final int end) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, end, text.length());
        if (start == end || !isDecimalDigit(text.charAt(start))) {
            throw new IllegalArgumentException("number must start with an ASCII digit at offset " + start);
        }

        if (start + 2 < end && text.charAt(start) == '0') {
            final char prefix = text.charAt(start + 1);
            final int radix = switch (prefix) {
                case 'x' -> 16;
                case 'o' -> 8;
                case 'b' -> 2;
                default -> 0;
            };
            if (radix != 0 && digit(text.charAt(start + 2), radix)) {
                return radix(text, start, end, radix);
            }
        }
        return decimal(text, start, end);
    }

    /**
     * Scans a recognized lower-case radix form and its identifier tail.
     *
     * @param text source sequence
     * @param start token start
     * @param end scan bound
     * @param radix recognized radix
     * @return integer scan
     */
    @NotNull
    private static Scan radix(@NotNull final CharSequence text, final int start, final int end, final int radix) {
        final Digits digits = digits(text, start + 2, end, radix);
        int position = digits.end();
        boolean malformed = digits.malformed();
        if (position < end && (text.charAt(position) == 'L' || text.charAt(position) == 'l')) {
            position++;
        }
        final int tail = identifierTail(text, position, end);
        malformed |= tail > position;
        return new Scan(XiniKind.INT_LITERAL, tail, malformed, false);
    }

    /**
     * Scans a decimal number, valid exponent, suffix or unit shape.
     *
     * @param text source sequence
     * @param start token start
     * @param end scan bound
     * @return classified decimal scan
     */
    @NotNull
    private static Scan decimal(@NotNull final CharSequence text, final int start, final int end) {
        final Digits whole = digits(text, start, end, 10);
        int position = whole.end();
        boolean malformed = whole.malformed();
        final boolean leadingZero = text.charAt(start) == '0' && whole.digitCount() > 1;
        final int unitLength = UnitLiteralShape.matchLength(text, start, end);
        if (!leadingZero && unitLength == end - start) {
            final UnitLiteralShape shape = UnitLiteralShape.split(text.subSequence(start, end));
            if (shape != null && shape.category() == UnitLiteralShape.Category.OTHER && !isExponentShape(shape)) {
                return new Scan(XiniKind.UNIT_LITERAL, end, false, false);
            }
        }
        boolean fraction = false;
        boolean exponent = false;
        if (position + 1 < end && text.charAt(position) == '.' && isDecimalDigit(text.charAt(position + 1))) {
            fraction = true;
            final Digits part = digits(text, position + 1, end, 10);
            position = part.end();
            malformed |= part.malformed();
        }
        if (position < end && (text.charAt(position) == 'e' || text.charAt(position) == 'E')) {
            int exponentDigits = position + 1;
            if (exponentDigits < end
                    && (text.charAt(exponentDigits) == '+' || text.charAt(exponentDigits) == '-')) {
                exponentDigits++;
            }
            if (exponentDigits < end && isDecimalDigit(text.charAt(exponentDigits))) {
                exponent = true;
                final Digits part = digits(text, exponentDigits, end, 10);
                position = part.end();
                malformed |= part.malformed();
            }
        }

        XiniKind kind = fraction || exponent ? XiniKind.FLOAT_LITERAL : XiniKind.INT_LITERAL;
        if (exponent) {
            if (position < end && isFloatSuffix(text.charAt(position))) {
                position++;
            }
        } else if (!leadingZero && position < end && isAsciiLetter(text.charAt(position))) {
            final int length = UnitLiteralShape.matchLength(text, start, end);
            if (length > 0) {
                position = start + length;
                final UnitLiteralShape shape = UnitLiteralShape.split(text.subSequence(start, position));
                if (shape != null) {
                    kind = switch (shape.category()) {
                        case SUFFIXED_NUMBER -> suffixKind(shape.unit(0));
                        case DURATION -> XiniKind.DURATION_LITERAL;
                        case SIZE -> XiniKind.SIZE_LITERAL;
                        case OTHER -> XiniKind.UNIT_LITERAL;
                    };
                    malformed |= shape.category() == UnitLiteralShape.Category.SUFFIXED_NUMBER
                            && shape.unit(0).equalsIgnoreCase("L") && shape.hasFraction(0);
                }
            }
        }

        final int tail = identifierTail(text, position, end);
        malformed |= tail > position || leadingZero;
        if (malformed) {
            kind = fraction || exponent ? XiniKind.FLOAT_LITERAL : XiniKind.INT_LITERAL;
        }
        return new Scan(kind, tail, malformed, leadingZero);
    }

    /**
     * Scans digits and separators, retaining malformed separator placement in one token.
     *
     * @param text source sequence
     * @param start first digit
     * @param end scan bound
     * @param radix digit radix
     * @return end, malformed state and number of digits
     */
    @NotNull
    private static Digits digits(@NotNull final CharSequence text, final int start, final int end, final int radix) {
        int position = start;
        int count = 0;
        boolean malformed = false;
        boolean previousSeparator = false;
        while (position < end) {
            final char character = text.charAt(position);
            if (digit(character, radix)) {
                count++;
                previousSeparator = false;
                position++;
            } else if (character == '_') {
                malformed |= count == 0 || previousSeparator;
                previousSeparator = true;
                position++;
            } else {
                break;
            }
        }
        malformed |= previousSeparator;
        return new Digits(position, malformed, count);
    }

    /**
     * Extends a malformed candidate over its Unicode identifier-continuation tail.
     *
     * @param text source sequence
     * @param start tail start
     * @param end scan bound
     * @return exclusive tail end
     */
    private static int identifierTail(@NotNull final CharSequence text, final int start, final int end) {
        int position = start;
        while (position < end) {
            final int codePoint = Character.codePointAt(text, position);
            if (!Character.isUnicodeIdentifierPart(codePoint)
                    || Character.isIdentifierIgnorable(codePoint) || codePoint == 0x2E2F) {
                break;
            }
            position += Character.charCount(codePoint);
        }
        return position;
    }

    /**
     * Tests whether a unit shape is a decimal number with an exponent and one letter run behind it. The
     * exponent wins over the unit reading: {@code 1e3F} is a float, {@code 1e3s} a malformed float.
     *
     * @param shape shape that is neither a suffixed number nor a duration nor a size
     * @return whether the shape reads as {@code 1e3} followed by letters
     */
    private static boolean isExponentShape(@NotNull final UnitLiteralShape shape) {
        return shape.size() == 2 && shape.unit(0).equalsIgnoreCase("e") && !shape.hasFraction(1);
    }

    /**
     * Maps one numeric suffix to its literal kind.
     *
     * @param suffix one-letter suffix
     * @return integer for {@code L}, floating point otherwise
     */
    @NotNull
    private static XiniKind suffixKind(@NotNull final String suffix) {
        return suffix.equalsIgnoreCase("L") ? XiniKind.INT_LITERAL : XiniKind.FLOAT_LITERAL;
    }

    /**
     * Tests a floating-point suffix.
     *
     * @param character candidate unit
     * @return whether the unit is {@code F}, {@code f}, {@code D} or {@code d}
     */
    private static boolean isFloatSuffix(final char character) {
        return character == 'F' || character == 'f' || character == 'D' || character == 'd';
    }

    /**
     * Tests an ASCII letter.
     *
     * @param character candidate unit
     * @return whether the unit is an upper-case or lower-case ASCII letter
     */
    private static boolean isAsciiLetter(final char character) {
        return (character >= 'A' && character <= 'Z') || (character >= 'a' && character <= 'z');
    }

    /**
     * Tests an ASCII decimal digit.
     *
     * @param character candidate unit
     * @return whether the unit is between zero and nine
     */
    private static boolean isDecimalDigit(final char character) {
        return character >= '0' && character <= '9';
    }

    /**
     * Tests one ASCII digit for a radix.
     *
     * @param character candidate unit
     * @param radix radix from two through sixteen
     * @return whether the unit is a digit below the radix
     */
    private static boolean digit(final char character, final int radix) {
        final int value;
        if (character >= '0' && character <= '9') {
            value = character - '0';
        } else if (character >= 'a' && character <= 'f') {
            value = character - 'a' + 10;
        } else if (character >= 'A' && character <= 'F') {
            value = character - 'A' + 10;
        } else {
            return false;
        }
        return value < radix;
    }

    /**
     * Holds the lexical result of one script number.
     *
     * @param kind literal kind, with every malformed result reduced to integer or floating point
     * @param end exclusive token end
     * @param malformed whether lexical number syntax is malformed
     * @param leadingZero whether a multi-digit decimal amount begins with zero
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Scan(@NotNull XiniKind kind, int end, boolean malformed, boolean leadingZero) {
    }

    /**
     * Holds one digit-run scan without allocating source text.
     *
     * @param end exclusive run end
     * @param malformed whether separator placement is malformed
     * @param digitCount number of radix digits consumed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Digits(int end, boolean malformed, int digitCount) {
    }
}
