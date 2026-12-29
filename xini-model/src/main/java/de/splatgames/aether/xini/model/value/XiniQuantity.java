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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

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
 * spell the count exactly. Otherwise, and for a quantity made from a base-unit count, its text uses the largest unit
 * that represents the count exactly, and the base unit for zero. The units are no part of equality: two equal
 * quantities can have different texts.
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
     */
    @NotNull
    private final List<String> written;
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
     */
    private XiniQuantity(@NotNull final XiniType type, @NotNull final BigInteger count,
                         @NotNull final List<String> written) {
        this.type = type;
        this.count = count;
        this.written = written;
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
        return new XiniQuantity(normalized, count, List.of());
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
        return new XiniQuantity(quantity.type, quantity.count, List.of(unit));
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
     * Returns the unit that {@link #amount()} counts in.
     *
     * <p>That is the unit the quantity was written with, the smallest one when it was written with several, as long as
     * the count is a finite decimal in it; otherwise it is {@link #unit()}, the largest unit that represents the count
     * exactly. A quantity made from a base-unit count therefore uses the unit its {@link #text()} shows.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=quantityAmount :
     * final XiniQuantity grace = XiniQuantity.parse(ticks(), "1.5minute");
     * final BigDecimal amount = grace.amount();
     * final String unit = grace.amountUnit().name();
     * return List.of(amount.toPlainString(), unit);
     * }
     * <!-- @formatter:on -->
     *
     * @return the unit of the amount
     * @since 0.2.0
     * @see #amount()
     */
    @NotNull
    @Contract(pure = true)
    public XiniUnit amountUnit() {
        if (!this.written.isEmpty()) {
            final XiniUnit unit = this.type.findUnit(this.written.getLast());
            if (unit != null && endsAsDecimal(this.count, unit.factor())) {
                return unit;
            }
        }
        return unit();
    }

    /**
     * Returns the exact amount of the quantity in {@link #amountUnit()}, never rounded.
     *
     * <p>The amount with its unit is the stable view of a quantity: {@code 254mm} is 254 in {@code mm},
     * {@code 1.5kg} is 1.5 in {@code kg} and {@code 1minute30sec} is 90 in {@code sec}, whatever the base unit of
     * the type is. A whole amount has no fraction digits.
     *
     * @return the exact amount, negative for a negative count
     * @since 0.2.0
     * @see #amountUnit()
     */
    @NotNull
    @Contract(pure = true)
    public BigDecimal amount() {
        final BigDecimal amount = new BigDecimal(this.count)
                .divide(new BigDecimal(amountUnit().factor()))
                .stripTrailingZeros();
        return amount.scale() < 0 ? amount.setScale(0) : amount;
    }

    /**
     * Returns the literal of the quantity: in the units it was written with while they spell the count exactly, and
     * otherwise one amount in the largest exact unit.
     *
     * @return the literal without separators
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        final UnitTable table = UnitTable.of(this.type);
        final String inUnits = this.written.isEmpty() ? null : table.printIn(this.count, this.written);
        return inUnits != null ? inUnits : table.print(this.count);
    }

    /**
     * Returns this quantity remembering the units of a literal.
     *
     * @param literal literal the quantity was read from
     * @return the quantity with those units, or this one when it has units already or the text is no unit literal
     */
    @NotNull
    XiniQuantity writtenAs(@NotNull final String literal) {
        if (!this.written.isEmpty()) {
            return this;
        }
        final List<String> units = UnitTable.writtenUnits(literal);
        return units.isEmpty() ? this : new XiniQuantity(this.type, this.count, units);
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
     * Reports whether a count divided by a factor is a finite decimal.
     *
     * <p>The quotient ends when the factor, reduced by what it shares with the count, has no prime factor but 2 and 5.
     *
     * @param count the count in base units
     * @param factor the positive unit factor
     * @return {@code true} when the quotient has finitely many digits
     */
    private static boolean endsAsDecimal(@NotNull final BigInteger count, @NotNull final BigInteger factor) {
        BigInteger rest = factor.divide(factor.gcd(count));
        final int twos = rest.getLowestSetBit();
        rest = rest.shiftRight(twos);
        final BigInteger five = BigInteger.valueOf(5);
        while (rest.mod(five).signum() == 0) {
            rest = rest.divide(five);
        }
        return rest.equals(BigInteger.ONE);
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
}
