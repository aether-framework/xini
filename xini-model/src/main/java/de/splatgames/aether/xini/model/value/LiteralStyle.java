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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes the source spelling of one classified bare literal.
 *
 * <p>A style is an observation of source text. It does not render or normalize a literal. Properties that do not apply
 * to the {@linkplain #form() form} have their documented defaults: false, zero, radix ten, {@link LetterCase#NONE},
 * {@link #NO_SUFFIX}, or {@code null}. Invalid values that nevertheless match a complete literal grammar retain that
 * grammar's style; text and near-literal suggestions use {@link #TEXT}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class LiteralStyle {

    /**
     * Marks a spelling without a numeric suffix.
     */
    public static final char NO_SUFFIX = '\0';

    /**
     * Shared style for text that matches no bare-literal grammar.
     */
    @NotNull
    public static final LiteralStyle TEXT = new Builder(Form.TEXT).build();

    /**
     * The matched grammar form.
     */
    @NotNull
    private final Form form;
    /**
     * Whether the spelling starts with a minus sign.
     */
    private final boolean negative;
    /**
     * Whether the spelling starts with a plus sign.
     */
    private final boolean plusSign;
    /**
     * Integer radix, or ten outside integer forms.
     */
    private final int radix;
    /**
     * Number of magnitude digits, excluding separators.
     */
    private final int digitCount;
    /**
     * Case of hexadecimal letter digits.
     */
    @NotNull
    private final LetterCase digitCase;
    /**
     * Regular separator group size, or zero.
     */
    private final int groupSize;
    /**
     * Whether the spelling contains digit separators.
     */
    private final boolean separators;
    /**
     * Numeric suffix, or {@link #NO_SUFFIX}.
     */
    private final char suffix;
    /**
     * Whether the spelling contains a fraction.
     */
    private final boolean fraction;
    /**
     * Number of fractional digits, excluding separators.
     */
    private final int fractionDigits;
    /**
     * Whether the spelling contains an exponent.
     */
    private final boolean exponent;
    /**
     * Number of amount, period, or unit parts.
     */
    private final int partCount;
    /**
     * Unit of a one-part unit literal.
     */
    @Nullable
    private final String unit;
    /**
     * Whether a time spelling includes seconds.
     */
    private final boolean seconds;
    /**
     * Whether an offset date-time uses {@code Z}.
     */
    private final boolean zuluOffset;

    /**
     * Copies the validated observations accumulated by a builder.
     *
     * @param builder the source builder
     */
    private LiteralStyle(@NotNull final Builder builder) {
        this.form = builder.form;
        this.negative = builder.negative;
        this.plusSign = builder.plusSign;
        this.radix = builder.radix;
        this.digitCount = builder.digitCount;
        this.digitCase = builder.digitCase;
        this.groupSize = builder.groupSize;
        this.separators = builder.separators;
        this.suffix = builder.suffix;
        this.fraction = builder.fraction;
        this.fractionDigits = builder.fractionDigits;
        this.exponent = builder.exponent;
        this.partCount = builder.partCount;
        this.unit = builder.unit;
        this.seconds = builder.seconds;
        this.zuluOffset = builder.zuluOffset;
    }

    /**
     * Returns the complete grammar matched by the source text.
     *
     * @return the matched form; {@link Form#TEXT} when no grammar matched
     */
    @NotNull
    public Form form() {
        return this.form;
    }

    /**
     * Reports whether the complete spelling starts with {@code -}.
     *
     * @return whether a minus sign is present
     */
    public boolean isNegative() {
        return this.negative;
    }

    /**
     * Reports whether the complete spelling starts with {@code +}.
     *
     * @return whether a plus sign is present
     */
    public boolean hasPlusSign() {
        return this.plusSign;
    }

    /**
     * Returns the radix of an integer magnitude.
     *
     * @return 2, 8, 10 or 16; ten for non-integer forms
     */
    public int radix() {
        return this.radix;
    }

    /**
     * Returns the number of integer magnitude digits, excluding a prefix, separators and suffix.
     *
     * @return the non-negative digit count
     */
    public @Range(from = 0, to = Integer.MAX_VALUE) int digitCount() {
        return this.digitCount;
    }

    /**
     * Returns the observed case of hexadecimal letter digits.
     *
     * @return the letter case, or {@link LetterCase#NONE} when no letter digit occurs
     */
    @NotNull
    public LetterCase digitCase() {
        return this.digitCase;
    }

    /**
     * Returns a regular separator-group width.
     *
     * <p>A leading group may be shorter than the returned width. For example, {@code 0xFF_FFFF} has width four because
     * its trailing group has four digits.
     *
     * @return a supported width when all groups after an optional short leading group have it, otherwise zero
     */
    public @Range(from = 0, to = 8) int groupSize() {
        return this.groupSize;
    }

    /**
     * Reports whether any observed digit run contains an underscore.
     *
     * @return whether a separator occurs
     */
    public boolean hasSeparators() {
        return this.separators;
    }

    /**
     * Returns the exact numeric suffix case.
     *
     * @return {@code L}, {@code l}, {@code F}, {@code f}, {@code D}, {@code d}, or {@link #NO_SUFFIX}
     */
    public char suffix() {
        return this.suffix;
    }

    /**
     * Reports whether the source contains a fraction in the matched form.
     *
     * @return whether a decimal point and fraction are present
     */
    public boolean hasFraction() {
        return this.fraction;
    }

    /**
     * Returns the number of digits behind the decimal point, excluding separators.
     *
     * @return the non-negative fraction digit count
     */
    public @Range(from = 0, to = Integer.MAX_VALUE) int fractionDigits() {
        return this.fractionDigits;
    }

    /**
     * Reports whether a floating-point exponent is present.
     *
     * @return whether an exponent occurs
     */
    public boolean hasExponent() {
        return this.exponent;
    }

    /**
     * Returns the number of parts in a unit or period spelling.
     *
     * @return the non-negative part count
     */
    public @Range(from = 0, to = Integer.MAX_VALUE) int partCount() {
        return this.partCount;
    }

    /**
     * Returns the case-exact unit of a one-part unit literal.
     *
     * @return the unit, or {@code null} for another form or a compound literal
     */
    @Nullable
    public String unit() {
        return this.unit;
    }

    /**
     * Reports whether a time spelling explicitly includes seconds.
     *
     * @return whether seconds occur
     */
    public boolean hasSeconds() {
        return this.seconds;
    }

    /**
     * Reports whether an offset date-time writes the zero offset as {@code Z}.
     *
     * @return whether the spelling uses {@code Z}
     */
    public boolean hasZuluOffset() {
        return this.zuluOffset;
    }

    /**
     * Compares every observed style property.
     *
     * @param other the candidate object
     * @return whether the candidate has the same sixteen properties
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof LiteralStyle style)) {
            return false;
        }
        return this.negative == style.negative && this.plusSign == style.plusSign && this.radix == style.radix
                && this.digitCount == style.digitCount && this.groupSize == style.groupSize
                && this.separators == style.separators && this.suffix == style.suffix
                && this.fraction == style.fraction && this.fractionDigits == style.fractionDigits
                && this.exponent == style.exponent && this.partCount == style.partCount
                && this.seconds == style.seconds && this.zuluOffset == style.zuluOffset && this.form == style.form
                && this.digitCase == style.digitCase && Objects.equals(this.unit, style.unit);
    }

    /**
     * Hashes all observed style properties.
     *
     * @return the deterministic structural hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.form, this.negative, this.plusSign, this.radix, this.digitCount, this.digitCase,
                this.groupSize, this.separators, this.suffix, this.fraction, this.fractionDigits, this.exponent,
                this.partCount, this.unit, this.seconds, this.zuluOffset);
    }

    /**
     * Returns a bounded summary containing only the matched grammar form.
     *
     * <p>Every other style property is derived from source text and is omitted so the result remains safe to render for
     * a literal that may belong to a secret key.
     *
     * @return the source-independent grammar-form summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LiteralStyle[form=" + this.form + "]";
    }

    /**
     * Names the grammar that matched a complete bare value.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Form {
        /**
         * No bare-literal grammar matched.
         */
        TEXT,
        /**
         * The exact boolean grammar matched.
         */
        BOOLEAN,
        /**
         * The integer grammar matched.
         */
        INTEGER,
        /**
         * The binary floating-point grammar matched.
         */
        FLOAT,
        /**
         * The built-in duration grammar matched.
         */
        DURATION,
        /**
         * The calendar period grammar matched.
         */
        PERIOD,
        /**
         * The built-in byte-size grammar matched.
         */
        SIZE,
        /**
         * The local-date grammar matched.
         */
        DATE,
        /**
         * The local-time grammar matched.
         */
        TIME,
        /**
         * The local date-time grammar matched.
         */
        DATETIME,
        /**
         * The offset date-time grammar matched.
         */
        OFFSET_DATETIME
    }

    /**
     * Describes the case of hexadecimal letter digits.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum LetterCase {
        /**
         * No hexadecimal letter digit occurs.
         */
        NONE,
        /**
         * Every hexadecimal letter digit is lower case.
         */
        LOWER,
        /**
         * Every hexadecimal letter digit is upper case.
         */
        UPPER,
        /**
         * Both lower-case and upper-case letter digits occur.
         */
        MIXED
    }

    /**
     * Accumulates style observations without exposing a wide constructor.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public static final class Builder {
        /**
         * Matched form.
         */
        @NotNull
        private final Form form;
        /**
         * Minus-sign observation.
         */
        private boolean negative;
        /**
         * Plus-sign observation.
         */
        private boolean plusSign;
        /**
         * Integer radix.
         */
        private int radix = 10;
        /**
         * Integer magnitude digit count.
         */
        private int digitCount;
        /**
         * Hexadecimal letter case.
         */
        @NotNull
        private LetterCase digitCase = LetterCase.NONE;
        /**
         * Regular group size.
         */
        private int groupSize;
        /**
         * Separator observation.
         */
        private boolean separators;
        /**
         * Numeric suffix.
         */
        private char suffix = NO_SUFFIX;
        /**
         * Fraction observation.
         */
        private boolean fraction;
        /**
         * Fraction digit count.
         */
        private int fractionDigits;
        /**
         * Exponent observation.
         */
        private boolean exponent;
        /**
         * Part count.
         */
        private int partCount;
        /**
         * Single unit name.
         */
        @Nullable
        private String unit;
        /**
         * Seconds observation.
         */
        private boolean seconds;
        /**
         * Zulu-offset observation.
         */
        private boolean zuluOffset;

        /**
         * Starts observations for one matched form.
         *
         * @param form the matched form
         * @throws NullPointerException if {@code form} is {@code null}
         */
        Builder(@NotNull final Form form) {
            this.form = Objects.requireNonNull(form, "form");
        }

        /**
         * Sets both mutually exclusive sign observations from text.
         *
         * @param text complete text
         * @return this builder
         */
        @NotNull
        Builder sign(@NotNull final String text) {
            this.negative = !text.isEmpty() && text.charAt(0) == '-';
            this.plusSign = !text.isEmpty() && text.charAt(0) == '+';
            return this;
        }

        /**
         * Sets the integer radix.
         *
         * @param value radix
         * @return this builder
         */
        @NotNull
        Builder radix(final int value) {
            this.radix = value;
            return this;
        }

        /**
         * Sets the integer digit count.
         *
         * @param value count
         * @return this builder
         */
        @NotNull
        Builder digitCount(final int value) {
            this.digitCount = value;
            return this;
        }

        /**
         * Sets hexadecimal digit case.
         *
         * @param value case
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        Builder digitCase(@NotNull final LetterCase value) {
            this.digitCase = Objects.requireNonNull(value, "value");
            return this;
        }

        /**
         * Sets regular group size.
         *
         * @param value size
         * @return this builder
         */
        @NotNull
        Builder groupSize(final int value) {
            this.groupSize = value;
            return this;
        }

        /**
         * Sets separator presence.
         *
         * @param value presence
         * @return this builder
         */
        @NotNull
        Builder separators(final boolean value) {
            this.separators = value;
            return this;
        }

        /**
         * Sets the numeric suffix.
         *
         * @param value suffix
         * @return this builder
         */
        @NotNull
        Builder suffix(final char value) {
            this.suffix = value;
            return this;
        }

        /**
         * Sets fraction presence.
         *
         * @param value presence
         * @return this builder
         */
        @NotNull
        Builder fraction(final boolean value) {
            this.fraction = value;
            return this;
        }

        /**
         * Sets fraction digit count.
         *
         * @param value count
         * @return this builder
         */
        @NotNull
        Builder fractionDigits(final int value) {
            this.fractionDigits = value;
            return this;
        }

        /**
         * Sets exponent presence.
         *
         * @param value presence
         * @return this builder
         */
        @NotNull
        Builder exponent(final boolean value) {
            this.exponent = value;
            return this;
        }

        /**
         * Sets part count.
         *
         * @param value count
         * @return this builder
         */
        @NotNull
        Builder partCount(final int value) {
            this.partCount = value;
            return this;
        }

        /**
         * Sets a single unit.
         *
         * @param value unit or null
         * @return this builder
         */
        @NotNull
        Builder unit(@Nullable final String value) {
            this.unit = value;
            return this;
        }

        /**
         * Sets seconds presence.
         *
         * @param value presence
         * @return this builder
         */
        @NotNull
        Builder seconds(final boolean value) {
            this.seconds = value;
            return this;
        }

        /**
         * Sets Zulu offset presence.
         *
         * @param value presence
         * @return this builder
         */
        @NotNull
        Builder zuluOffset(final boolean value) {
            this.zuluOffset = value;
            return this;
        }

        /**
         * Freezes the accumulated observations.
         *
         * @return a new immutable style
         */
        @ApiStatus.Internal
        @NotNull
        public LiteralStyle build() {
            return new LiteralStyle(this);
        }
    }
}
