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

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.Objects;

/**
 * Holds a quantity type and an exact count in its base units.
 *
 * <p>The carrier deliberately provides no arithmetic and is not comparable. Counts are range-checked against the
 * quantity's sized integer base type.
 *
 * <p>A quantity remembers the units it was created or read with: {@link #of(XiniType, long, String)},
 * {@link #parse(XiniType, String)} and the value of a unit literal in a file. Its text uses those units while they
 * spell the count with whole amounts, and else one amount with a fraction in the largest of them in which the amount
 * is readable, as {@link #amount()} describes, so {@code 1.5kg} stays {@code 1.5kg}. Otherwise, and for a quantity
 * made from a base-unit count, its text uses the largest unit that represents the count exactly, and the base unit for
 * zero. The units
 * are no part of equality: two equal quantities can have different texts.
 *
 * <p>The count is in the base unit of the type. For a type the file declares, that is the base unit the file names. For
 * a quantity type of the standard library, such as {@code Length}, the base unit is no part of the compatibility
 * promise and can change in a minor release; the value with its unit, as {@link #text()} and {@link #toUnit(String)}
 * give it, is the stable view.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=quantityBasics :
 * final XiniQuantity grace = XiniQuantity.of(ticks(), 1_800);
 * final String text = grace.text();
 * final long seconds = grace.toUnit("sec");
 * final String unit = grace.unit().name();
 * final long payday = XiniQuantity.of(ticks(), 10, "minute").count();
 * return List.of(text, seconds, unit, payday);
 * }
 * <!-- @formatter:on -->
 *
 * <p>A complete quantity literal can be parsed against its declared type.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=quantityParse :
 * final XiniQuantity grace = XiniQuantity.parse(ticks(), "1minute30sec");
 * final XiniQuantity wrongCase = XiniQuantity.tryParse(ticks(), "60T");
 * return List.of(grace.count(), wrongCase == null);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Unit lookup is linear in the number of units; integer operations are
 * proportional to the bit length of the caller-held values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniType#quantity(String, XiniType, java.util.List)
 */
public final class XiniQuantity {

    /**
     * Multiplicative constant used by deterministic hashes.
     */
    private static final int HASH_MULTIPLIER = 0x9E3779B1;

    /**
     * Non-optional quantity type.
     */
    @NotNull
    private final XiniType type;
    /**
     * Exact count in base units.
     */
    @NotNull
    private final BigInteger count;
    /**
     * Units the quantity was written with, empty when it was made from a count. No part of equality.
     *
     * @since 0.2.0
     */
    @NotNull
    private final List<String> written;
    /**
     * How the amounts of the literal the quantity was read from are spelled, whole for a value made from a count. No
     * part of equality.
     *
     * @since 0.2.0
     */
    private final UnitTable.AmountStyle style;
    /**
     * Cached deterministic structural hash.
     */
    private final int hash;

    /**
     * Stores checked quantity state.
     *
     * @param type non-optional quantity type
     * @param count exact in-range base-unit count
     * @param written units the quantity was written with, or empty
     * @param style how the amounts of the written literal are spelled
     */
    private XiniQuantity(@NotNull final XiniType type, @NotNull final BigInteger count,
                         @NotNull final List<String> written,
                         @NotNull final UnitTable.AmountStyle style) {
        this.type = type;
        this.count = count;
        this.written = written;
        this.style = style;
        this.hash = finish(mix(mix(1, type.hashCode()), count.hashCode()));
    }

    /**
     * Parses one complete quantity literal against a declared quantity type.
     *
     * <p>Units are case-sensitive, no surrounding or internal whitespace is accepted, compound units must descend by
     * factor, and only the last amount may contain a fraction. Optionality of {@code type} is removed. The parsed count
     * must be whole and within the quantity's integer base type.
     *
     * @param type the quantity type; optionality is removed
     * @param literal complete quantity literal without surrounding whitespace
     * @return parsed quantity
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code type} is not a quantity type or {@code literal} is not a valid,
     *                                  whole, in-range literal of that type
     * @see #tryParse(XiniType, String)
     */
    @NotNull
    @Contract(pure = true)
    public static XiniQuantity parse(@NotNull final XiniType type, @NotNull final String literal) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(literal, "literal");
        requireQuantityType(type);
        final XiniType normalized = type.nonOptional();
        final UnitLiterals.Evaluation evaluation = UnitLiterals.of(normalized).evaluate(literal);
        if (evaluation.outcome() != UnitLiterals.Outcome.VALUE) {
            throw new IllegalArgumentException(preview(literal) + " is not a unit literal of "
                    + preview(normalized.name()) + ": " + outcomeText(evaluation.outcome()));
        }
        return of(normalized, Objects.requireNonNull(evaluation.count(), "evaluation.count")).writtenAs(literal);
    }

    /**
     * Attempts to parse one complete quantity literal against a declared quantity type.
     *
     * <p>The grammar and range rules are identical to {@link #parse(XiniType, String)}. A malformed, unknown-unit,
     * fractional, or out-of-range literal returns {@code null}; supplying a non-quantity type remains a programming
     * error.
     *
     * @param type the quantity type; optionality is removed
     * @param literal complete quantity literal without surrounding whitespace
     * @return parsed quantity, or {@code null} when the literal is not valid for the type
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code type} is not a quantity type
     * @see #parse(XiniType, String)
     */
    @Nullable
    @Contract(pure = true)
    public static XiniQuantity tryParse(@NotNull final XiniType type, @NotNull final String literal) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(literal, "literal");
        requireQuantityType(type);
        final XiniType normalized = type.nonOptional();
        final UnitLiterals.Evaluation evaluation = UnitLiterals.of(normalized).evaluate(literal);
        return evaluation.outcome() == UnitLiterals.Outcome.VALUE
                ? of(normalized, Objects.requireNonNull(evaluation.count(), "evaluation.count")).writtenAs(literal)
                : null;
    }

    /**
     * Creates a quantity from a primitive base-unit count.
     *
     * @param type the quantity type; optionality is removed
     * @param count the count in base units
     * @return a checked quantity
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if the type is not a quantity or the count is outside its base type
     */
    @NotNull
    @Contract(pure = true)
    public static XiniQuantity of(@NotNull final XiniType type, final long count) {
        return of(type, BigInteger.valueOf(count));
    }

    /**
     * Creates a quantity from an arbitrary-precision base-unit count.
     *
     * @param type the quantity type; optionality is removed
     * @param count the count in base units
     * @return a checked quantity
     * @throws NullPointerException if {@code type} or {@code count} is {@code null}
     * @throws IllegalArgumentException if the type is not a quantity or the count is outside its base type
     */
    @NotNull
    @Contract(pure = true)
    public static XiniQuantity of(@NotNull final XiniType type, @NotNull final BigInteger count) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(count, "count");
        if (type.kind() != XiniValueKind.QUANTITY) {
            throw new IllegalArgumentException(type.name() + " is not a quantity type");
        }
        final XiniType normalized = type.nonOptional();
        final XiniType base = Objects.requireNonNull(normalized.baseType(), "type.baseType");
        final BigInteger minimum = Objects.requireNonNull(base.minValue(), "baseType.minValue");
        final BigInteger maximum = Objects.requireNonNull(base.maxValue(), "baseType.maxValue");
        if (count.compareTo(minimum) < 0 || count.compareTo(maximum) > 0) {
            throw new IllegalArgumentException(preview(count.toString()) + " is out of range for "
                    + preview(normalized.name()) + " over " + preview(base.name()));
        }
        return new XiniQuantity(normalized, count, List.of(), UnitTable.AmountStyle.WHOLE);
    }

    /**
     * Creates a quantity from a primitive amount in a named unit.
     *
     * @param type the quantity type; optionality is removed
     * @param amount the amount in {@code unit}
     * @param unit the case-exact unit name
     * @return a checked quantity
     * @throws NullPointerException if {@code type} or {@code unit} is {@code null}
     * @throws IllegalArgumentException if the type or unit is unknown or the base-unit product is out of range
     */
    @NotNull
    @Contract(pure = true)
    public static XiniQuantity of(@NotNull final XiniType type, final long amount, @NotNull final String unit) {
        return of(type, BigInteger.valueOf(amount), unit);
    }

    /**
     * Creates a quantity from an arbitrary-precision amount in a named unit.
     *
     * <p>The multiplication takes place in arbitrary precision before the base type's range is checked.
     *
     * @param type the quantity type; optionality is removed
     * @param amount the amount in {@code unit}
     * @param unit the case-exact unit name
     * @return a checked quantity
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the type or unit is unknown or the base-unit product is out of range
     */
    @NotNull
    @Contract(pure = true)
    public static XiniQuantity of(@NotNull final XiniType type, @NotNull final BigInteger amount,
                                  @NotNull final String unit) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(amount, "amount");
        Objects.requireNonNull(unit, "unit");
        if (type.kind() != XiniValueKind.QUANTITY) {
            throw new IllegalArgumentException(type.name() + " is not a quantity type");
        }
        final XiniType normalized = type.nonOptional();
        final XiniUnit resolved = normalized.findUnit(unit);
        if (resolved == null) {
            throw unknownUnit(unit, normalized);
        }
        final XiniQuantity quantity = of(normalized, amount.multiply(resolved.factor()));
        return new XiniQuantity(quantity.type, quantity.count, List.of(unit), UnitTable.AmountStyle.WHOLE);
    }

    /**
     * Returns the non-optional quantity type.
     *
     * @return the quantity type
     */
    @NotNull
    @Contract(pure = true)
    public XiniType type() {
        return this.type;
    }

    /**
     * Returns the base-unit count as a primitive.
     *
     * <p>The base unit of a standard library type can change in a minor release; {@link #toUnit(String)} reads the
     * count in a named unit that stays.
     *
     * @return the exact primitive count
     * @throws ArithmeticException if an unsigned 64-bit count exceeds {@link Long#MAX_VALUE}
     */
    @Contract(pure = true)
    public long count() {
        return this.count.longValueExact();
    }

    /**
     * Returns the exact arbitrary-precision base-unit count.
     *
     * @return the immutable exact count
     */
    @NotNull
    @Contract(pure = true)
    public BigInteger toBigInteger() {
        return this.count;
    }

    /**
     * Converts the count to a named unit by truncating toward zero.
     *
     * @param unit the case-exact unit name
     * @return the truncated amount as a primitive
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalArgumentException if the unit does not belong to the quantity type
     * @throws ArithmeticException if the converted amount does not fit in a primitive {@code long}
     */
    @Contract(pure = true)
    public long toUnit(@NotNull final String unit) {
        final XiniUnit resolved = requireUnit(unit);
        return this.count.divide(resolved.factor()).longValueExact();
    }

    /**
     * Reports whether the count is a whole number of a named unit.
     *
     * @param unit the case-exact unit name
     * @return {@code true} when division by the unit factor has no remainder
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalArgumentException if the unit does not belong to the quantity type
     */
    @Contract(pure = true)
    public boolean isWholeIn(@NotNull final String unit) {
        final XiniUnit resolved = requireUnit(unit);
        return this.count.remainder(resolved.factor()).signum() == 0;
    }

    /**
     * Returns the unit the quantity was written with when it was written with one unit that divides the count, and
     * otherwise the largest unit that represents the count exactly, which is the base unit for zero.
     *
     * @return the selected unit
     */
    @NotNull
    @Contract(pure = true)
    public XiniUnit unit() {
        if (this.written.size() == 1) {
            final XiniUnit unit = this.type.findUnit(this.written.getFirst());
            if (unit != null && this.count.remainder(unit.factor()).signum() == 0) {
                return unit;
            }
        }
        final UnitTable table = UnitTable.of(this.type);
        final String name = table.name(table.largestExact(this.count));
        return Objects.requireNonNull(this.type.findUnit(name), "selected unit");
    }

    /**
     * Returns the quantity as one exact amount in one unit.
     *
     * <p>The unit is one of the units {@link #text()} writes. When the written units spell the count with whole
     * amounts, it is the largest of the units with an amount other than zero in which the single amount is at least
     * one and a finite decimal with at most three fraction digits: {@code 254mm} is 254 {@code mm}, {@code
     * 1minute30sec} is 1.5 {@code minute}, and {@code 1kg0g2mg}, whose literal is {@code 1kg2mg}, is 1000002 {@code
     * mg}, since {@code g} has no amount and 1.000002 {@code kg} has too many fraction digits. A count of zero is given
     * in the smallest written unit, as its literal is: {@code 0h0min} is {@code 0min} and 0 {@code min}. When the
     * written units do not spell the count with whole amounts, as in {@code 1.5kg}, the unit is the largest written
     * unit in which the amount is readable: at least one in magnitude, or below one when the literal had such an
     * amount, and a finite decimal with at most three fraction digits, or with as many as the written literal had.
     * Only when no written unit gives such an amount, or the quantity was made from a base-unit count, it is the
     * largest unit that represents the count exactly, the base unit for zero: {@code 1m1inch}, which is 1.0254 {@code
     * m}, has too many fraction digits for {@code m} and is no finite decimal in {@code inch}, so it is given in
     * {@link #unit()}.
     *
     * <p>Because {@link #text()} and the amount follow one rule, the literal read again gives the same amount in the
     * same unit. The amount with its unit does not depend on the base unit of the type, which for a quantity type of
     * the standard library can change in a minor release; it is the stable numeric view, where {@link #count()} is the
     * count in that base unit.
     *
     * <p>Like {@link #text()}, the result depends on the written units, which are no part of equality: the equal
     * quantities {@code 1.5kg} and {@code 1500g} have different amounts.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=quantityAmount :
     * final XiniQuantity.Amount grace = XiniQuantity.parse(ticks(), "1.5minute").amount();
     * return List.of(grace.value().toPlainString(), grace.unit());
     * }
     * <!-- @formatter:on -->
     *
     * @return the exact amount and the name of its unit
     * @since 0.2.0
     * @see Amount
     */
    @NotNull
    @Contract(pure = true)
    public Amount amount() {
        final UnitTable table = UnitTable.of(this.type);
        final int index = table.amountIndex(this.count, this.written, this.style);
        return new Amount(table.amount(this.count, index), table.name(index));
    }

    /**
     * Returns the units the quantity was created or read with.
     *
     * <p>A quantity of {@link #of(XiniType, long, String)} has its one unit, a quantity of
     * {@link #parse(XiniType, String)} or of a file the units of its literal in written order, and a quantity made from
     * a base-unit count none. Saving uses them to tell a quantity that names its unit from one that leaves the unit
     * to the literal it replaces. Like {@link #text()}, they are no part of equality.
     *
     * @return the unit names in written order, empty for a quantity made from a base-unit count
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> writtenUnits() {
        return this.written;
    }

    /**
     * Returns the literal of the quantity: in the units it was written with while they spell the count with whole
     * amounts, else one amount in the unit {@link #amount()} gives, such as {@code 1.5kg}.
     *
     * <p>A written unit whose amount is zero is left out, and zero is written in the smallest written unit: {@code
     * 1kg0g2mg} is {@code 1kg2mg} and {@code 0h0min} is {@code 0min}. {@link #amount()} names one of the units of
     * this literal, and the literal read again has the same literal and the same amount.
     *
     * @return the literal without separators
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return UnitTable.of(this.type).printLike(this.count, this.written, this.style);
    }

    /**
     * Returns this quantity remembering the units of a literal.
     *
     * @param literal literal the quantity was read from
     * @return the quantity with those units, or this one when it has units already or the text is no unit literal
     * @since 0.2.0
     */
    @NotNull
    XiniQuantity writtenAs(@NotNull final String literal) {
        if (!this.written.isEmpty()) {
            return this;
        }
        final List<String> units = UnitTable.writtenUnits(literal);
        return units.isEmpty() ? this
                : new XiniQuantity(this.type, this.count, units, UnitTable.amountStyle(literal));
    }

    /**
     * Returns an equal-type quantity with a primitive base-unit count.
     *
     * @param count the replacement base-unit count
     * @return a checked quantity
     * @throws IllegalArgumentException if the count is outside the base type
     */
    @NotNull
    @Contract(pure = true)
    public XiniQuantity withCount(final long count) {
        return of(this.type, count);
    }

    /**
     * Returns an equal-type quantity with an arbitrary-precision base-unit count.
     *
     * @param count the replacement base-unit count
     * @return a checked quantity
     * @throws NullPointerException if {@code count} is {@code null}
     * @throws IllegalArgumentException if the count is outside the base type
     */
    @NotNull
    @Contract(pure = true)
    public XiniQuantity withCount(@NotNull final BigInteger count) {
        return of(this.type, count);
    }

    /**
     * Compares quantity type shape and exact base-unit count.
     *
     * @param other the value to compare
     * @return {@code true} for the same type shape and count
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof XiniQuantity quantity
                && this.type.equals(quantity.type) && this.count.equals(quantity.count));
    }

    /**
     * Returns the cached deterministic structural hash.
     *
     * @return the structural hash
     */
    @Override
    public int hashCode() {
        return this.hash;
    }

    /**
     * Returns the canonical quantity literal.
     *
     * @return {@link #text()}
     */
    @NotNull
    @Override
    public String toString() {
        return text();
    }

    /**
     * Resolves one unit or raises the public misuse exception.
     *
     * @param unit the case-exact unit name
     * @return the resolved unit
     * @throws NullPointerException if {@code unit} is {@code null}
     */
    @NotNull
    private XiniUnit requireUnit(@NotNull final String unit) {
        Objects.requireNonNull(unit, "unit");
        final XiniUnit resolved = this.type.findUnit(unit);
        if (resolved == null) {
            throw unknownUnit(unit, this.type);
        }
        return resolved;
    }

    /**
     * Rejects a type that cannot carry a quantity count.
     *
     * @param type candidate type
     * @throws IllegalArgumentException if {@code type} is not a quantity type
     */
    private static void requireQuantityType(@NotNull final XiniType type) {
        if (type.kind() != XiniValueKind.QUANTITY) {
            throw new IllegalArgumentException(preview(type.name()) + " is not a quantity type");
        }
    }

    /**
     * Renders one parser outcome as bounded exception guidance.
     *
     * @param outcome failed evaluation outcome
     * @return fixed lower-case description
     * @throws IllegalArgumentException if {@code outcome} represents a value
     */
    @NotNull
    private static String outcomeText(@NotNull final UnitLiterals.Outcome outcome) {
        return switch (outcome) {
            case NOT_UNIT_SHAPED -> "not an amount-and-unit shape";
            case SIGN_NOT_ALLOWED -> "a sign is not allowed";
            case TOO_MANY_PARTS -> "too many amounts";
            case UNKNOWN_UNIT -> "unknown unit";
            case NOT_DESCENDING -> "units do not descend";
            case FRACTION_NOT_LAST -> "only the last amount may have a fraction";
            case NOT_WHOLE -> "not a whole number of base units";
            case OUT_OF_RANGE -> "count is out of range";
            case VALUE -> throw new IllegalArgumentException("a successful outcome has no failure text");
        };
    }

    /**
     * Builds a bounded unknown-unit exception.
     *
     * @param unit the rejected name
     * @param type the quantity type
     * @return the exception
     */
    @NotNull
    private static IllegalArgumentException unknownUnit(@NotNull final String unit, @NotNull final XiniType type) {
        return new IllegalArgumentException(preview(unit) + " is not a unit of " + type.name());
    }

    /**
     * Produces a bounded error rendering without splitting a surrogate pair.
     *
     * @param text the text to abbreviate
     * @return at most 64 UTF-16 units, followed by an ellipsis when abbreviated
     */
    @NotNull
    private static String preview(@NotNull final String text) {
        if (text.length() <= 64) {
            return text;
        }
        int end = 64;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "...";
    }

    /**
     * Adds one field hash to the deterministic fold.
     *
     * @param hash the accumulated hash
     * @param value the field hash
     * @return the mixed value
     */
    private static int mix(final int hash, final int value) {
        return (hash ^ value) * HASH_MULTIPLIER;
    }

    /**
     * Avalanches the deterministic fold.
     *
     * @param hash the accumulated hash
     * @return the final hash
     */
    private static int finish(final int hash) {
        return hash ^ (hash >>> 15);
    }

    /**
     * One exact amount of a quantity and the unit it counts in.
     *
     * <p>The value is exact and never rounded, and it carries no written scale: the constructor strips trailing zeros,
     * so {@code 1.50} becomes 1.5, a whole amount such as {@code 2E+3} becomes 2000 with scale zero, and zero has
     * scale zero. Two amounts are therefore equal exactly when their numbers and their unit names are equal:
     * {@code new Amount(new BigDecimal("1.50"), "kg")} equals {@code new Amount(new BigDecimal("1.5"), "kg")} and has
     * the same hash code. The unit is the case-exact name of a unit of the quantity's type; the type is not part of the
     * amount, so amounts of different types with equal numbers and unit names are equal.
     *
     * @param value the exact amount without trailing zeros and without a negative scale, negative for a negative
     *              count
     * @param unit the name of the unit
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Amount(@NotNull BigDecimal value, @NotNull String unit) {

        /**
         * Rejects missing parts and strips the trailing zeros of the value, so that equality is by number.
         *
         * @throws NullPointerException if {@code value} or {@code unit} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Amount {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(unit, "unit");
            value = value.signum() == 0 ? BigDecimal.ZERO : value.stripTrailingZeros();
            if (value.scale() < 0) {
                value = value.setScale(0);
            }
        }
    }
}
