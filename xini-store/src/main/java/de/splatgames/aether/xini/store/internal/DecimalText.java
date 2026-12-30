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

import de.splatgames.aether.xini.model.value.XiniConversion;
import org.jetbrains.annotations.NotNull;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Writes an exact decimal as a literal whose length stays close to the digits the number really has.
 *
 * <p>A number that needs many zeros only to show its place value is written with an exponent: {@code 1E+999999999} is
 * twelve characters, its plain form a billion. The exponent stays within what the reader of number literals accepts. A
 * decimal outside that range has no literal; its text is still short, and whoever reads it back finds that it does not
 * fit.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class DecimalText {

    /**
     * The most zeros in front of a plain fraction.
     */
    private static final int MAX_LEADING_ZEROS = 18;

    /**
     * The smallest whole number that a file without types reads as an integer.
     */
    private static final BigDecimal MIN_INTEGER = BigDecimal.valueOf(Long.MIN_VALUE);

    /**
     * The largest whole number that a file without types reads as an integer, that of {@code u64}.
     */
    private static final BigDecimal MAX_INTEGER = new BigDecimal("18446744073709551615");

    /**
     * The largest exponent, in either direction, that a number literal may have.
     */
    private static final long MAX_EXPONENT = 999_999_999L;

    /**
     * Prevents instances of this utility class.
     */
    private DecimalText() {
    }

    /**
     * Returns the literal that reads back as the same decimal, with the same scale.
     *
     * <p>A decimal with a negative scale always gets an exponent, because {@code 1000} would read back with the scale
     * zero and is not the same decimal as {@code 1E+3}. Every other decimal is plain unless it is a tiny fraction.
     *
     * @param value the decimal
     * @return the literal
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    public static String exact(@NotNull final BigDecimal value) {
        Objects.requireNonNull(value, "value");
        return value.scale() < 0 ? withExponent(value) : readable(value);
    }

    /**
     * Returns the text for a file without types, where other programs read the number as text.
     *
     * <p>A whole number that such a file reads as an integer is plain also when that loses a negative scale:
     * {@code 1E+3} becomes {@code 1000} and {@code 0E+3} becomes {@code 0}. With an exponent it would be a
     * floating-point number, which no integer getter takes. A larger one keeps its exponent, because its plain form
     * would read as text.
     *
     * @param value the decimal
     * @return the plain text, or a form with an exponent if the plain text needs too many zeros
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    public static String readable(@NotNull final BigDecimal value) {
        Objects.requireNonNull(value, "value");
        final long scale = value.scale();
        if (scale < 0 && value.signum() == 0) {
            return "0";
        }
        final boolean plain = scale < 0
                ? value.compareTo(MIN_INTEGER) >= 0 && value.compareTo(MAX_INTEGER) <= 0
                : scale - value.precision() < MAX_LEADING_ZEROS;
        return plain ? value.toPlainString() : withExponent(value);
    }

    /**
     * Writes a decimal with an exponent and keeps its scale.
     *
     * @param value the decimal
     * @return the digits with their point, {@code E} and the signed exponent
     */
    @NotNull
    private static String withExponent(@NotNull final BigDecimal value) {
        final long scale = value.scale();
        final long exponent = Math.clamp(value.precision() - 1 - scale, -MAX_EXPONENT, MAX_EXPONENT);
        final long fraction = scale + exponent;
        if (fraction < 0 || fraction > XiniConversion.MAX_NUMBER_DIGITS) {
            // no literal has this value; the usual text says so in a few characters
            return value.toString();
        }
        return new BigDecimal(value.unscaledValue(), (int) fraction).toPlainString() + 'E'
                + (exponent < 0 ? "" : "+") + exponent;
    }
}
