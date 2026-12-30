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
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Selects the largest exact unit for quantity, duration and size rendering.
 *
 * <p>Names and factors are stored in descending-factor order, with the unique factor one last. The shared rule lives in
 * one table so every canonical unit literal makes the same choice.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnitTable {

    /**
     * Fraction digits one amount may always have to be printed in a unit other than the canonical one.
     *
     * @since 0.2.0
     */
    static final int READABLE_FRACTION = 3;

    /**
     * Duration units expressed as nanoseconds.
     */
    @NotNull
    static final UnitTable DURATION = new UnitTable(
            new String[]{"h", "min", "s", "ms", "us", "ns"},
            factors(3_600_000_000_000L, 60_000_000_000L, 1_000_000_000L, 1_000_000L, 1_000L, 1L));

    /**
     * Size units expressed as bytes.
     *
     * <p>{@code kB} and {@code KB} share the factor 1000; {@code kB} comes first, so a printed size uses the SI
     * spelling.
     */
    @NotNull
    static final UnitTable SIZE = new UnitTable(
            new String[]{"PiB", "PB", "TiB", "TB", "GiB", "GB", "MiB", "MB", "KiB", "kB", "KB", "B"},
            factors(1_125_899_906_842_624L, 1_000_000_000_000_000L, 1_099_511_627_776L,
                    1_000_000_000_000L, 1_073_741_824L, 1_000_000_000L, 1_048_576L, 1_000_000L, 1_024L, 1_000L,
                    1_000L, 1L));

    /**
     * Unit names in descending-factor order.
     */
    @NotNull
    private final String[] names;
    /**
     * Unit factors in descending order.
     */
    @NotNull
    private final BigInteger[] factors;
    /**
     * Exact factors indexed by unit name for factor evaluation.
     */
    @NotNull
    private final Map<String, BigInteger> factorsByName;
    /**
     * Descending factors maintained while a declaration prefix grows.
     */
    @Nullable
    private final NavigableMap<BigInteger, List<XiniUnit>> incrementalFactors;

    /**
     * Stores parallel, already sorted unit arrays.
     *
     * @param names unit names
     * @param factors positive unit factors
     */
    private UnitTable(@NotNull final String[] names, @NotNull final BigInteger[] factors) {
        this.names = names;
        this.factors = factors;
        this.factorsByName = new HashMap<>(names.length);
        for (int index = 0; index < names.length; index++) {
            this.factorsByName.put(names[index], factors[index]);
        }
        this.incrementalFactors = null;
    }

    /**
     * Starts an empty factor table that admits source-ordered units.
     *
     * <p>The name map gives exact lookup during evaluation, while the descending map preserves the ordered table
     * representation without repeatedly sorting the declaration prefix.
     *
     * @return a mutable, initially empty factor table
     */
    @NotNull
    static UnitTable incremental() {
        return new UnitTable();
    }

    /**
     * Stores an empty incremental table.
     */
    private UnitTable() {
        this.names = new String[0];
        this.factors = new BigInteger[0];
        this.factorsByName = new HashMap<>();
        this.incrementalFactors = new TreeMap<>(Comparator.reverseOrder());
    }

    /**
     * Builds a table from a quantity type's validated units.
     *
     * @param quantity a non-optional quantity type
     * @return a table sorted by descending factor
     * @throws NullPointerException if {@code quantity} is {@code null}
     * @throws IllegalArgumentException if the type is not a quantity
     */
    @NotNull
    static UnitTable of(@NotNull final XiniType quantity) {
        Objects.requireNonNull(quantity, "quantity");
        if (quantity.kind() != XiniValueKind.QUANTITY) {
            throw new IllegalArgumentException(quantity.name() + " is not a quantity type");
        }
        return of(quantity.units());
    }

    /**
     * Builds a table from a possibly incomplete unit-declaration prefix.
     *
     * <p>A factor table need not contain a base unit. Equal factors are accepted because declaration checking diagnoses
     * that relation separately, while a repeated name would make lookup ambiguous and is rejected here.
     *
     * @param source units to copy and sort
     * @return a table sorted by descending factor
     * @throws NullPointerException if {@code source} or one of its elements is {@code null}
     * @throws IllegalArgumentException if two units have the same name
     */
    @NotNull
    static UnitTable of(@NotNull final List<XiniUnit> source) {
        Objects.requireNonNull(source, "source");
        final List<XiniUnit> units = new ArrayList<>(List.copyOf(source));
        final Set<String> namesSeen = new HashSet<>();
        for (final XiniUnit unit : units) {
            if (!namesSeen.add(unit.name())) {
                throw new IllegalArgumentException("unit " + unit.name() + " is listed twice");
            }
        }
        units.sort(Comparator.comparing(XiniUnit::factor).reversed());
        final String[] names = new String[units.size()];
        final BigInteger[] factors = new BigInteger[units.size()];
        for (int index = 0; index < units.size(); index++) {
            names[index] = units.get(index).name();
            factors[index] = units.get(index).factor();
        }
        return new UnitTable(names, factors);
    }

    /**
     * Adds one resolved unit to an incremental declaration prefix.
     *
     * @param unit resolved unit to add
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalArgumentException if the table is not incremental or already has the unit name
     */
    void add(@NotNull final XiniUnit unit) {
        Objects.requireNonNull(unit, "unit");
        if (this.incrementalFactors == null) {
            throw new IllegalArgumentException("unit table is not incremental");
        }
        if (this.factorsByName.putIfAbsent(unit.name(), unit.factor()) != null) {
            throw new IllegalArgumentException("unit " + unit.name() + " is listed twice");
        }
        this.incrementalFactors.computeIfAbsent(unit.factor(), ignored -> new ArrayList<>()).add(unit);
    }

    /**
     * Finds an exact unit factor through the table's name map.
     *
     * @param name case-sensitive unit name
     * @return the positive factor, or {@code null} when absent
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    BigInteger factorOf(@NotNull final String name) {
        return this.factorsByName.get(Objects.requireNonNull(name, "name"));
    }

    /**
     * Returns unit names in descending-factor order.
     *
     * @return immutable names ordered by descending factor
     */
    @NotNull
    List<String> names() {
        if (this.incrementalFactors == null) {
            return List.of(this.names);
        }
        final List<String> result = new ArrayList<>(this.factorsByName.size());
        for (final List<XiniUnit> equalFactors : this.incrementalFactors.values()) {
            for (final XiniUnit unit : equalFactors) {
                result.add(unit.name());
            }
        }
        return List.copyOf(result);
    }

    /**
     * Finds a unit by its case-exact name without copying the candidate.
     *
     * <p>The operation is linear in the number of units.
     *
     * @param name the candidate unit name
     * @return the unit index, or {@code -1} when the name is absent
     * @throws NullPointerException if {@code name} is {@code null}
     */
    int indexOf(@NotNull final CharSequence name) {
        Objects.requireNonNull(name, "name");
        for (int index = 0; index < this.names.length; index++) {
            final String candidate = this.names[index];
            if (candidate.length() == name.length()) {
                boolean equal = true;
                for (int offset = 0; offset < candidate.length(); offset++) {
                    if (candidate.charAt(offset) != name.charAt(offset)) {
                        equal = false;
                        break;
                    }
                }
                if (equal) {
                    return index;
                }
            }
        }
        return -1;
    }

    /**
     * Finds the first and therefore largest factor that divides a count exactly.
     *
     * @param count the count in base units
     * @return an index into the table; zero selects the largest unit
     * @throws NullPointerException if {@code count} is {@code null}
     * @throws IllegalStateException if the table has no base unit
     */
    int largestExact(@NotNull final BigInteger count) {
        Objects.requireNonNull(count, "count");
        if (this.factors.length == 0) {
            throw new IllegalStateException("unit table has no base unit");
        }
        if (count.signum() == 0) {
            return this.factors.length - 1;
        }
        for (int index = 0; index < this.factors.length; index++) {
            if (count.remainder(this.factors[index]).signum() == 0) {
                return index;
            }
        }
        throw new IllegalStateException("unit table has no base unit");
    }

    /**
     * Returns the name at an index.
     *
     * @param index a table index
     * @return the unit name
     * @throws IndexOutOfBoundsException if the index is outside the table
     */
    @NotNull
    String name(final int index) {
        return this.names[index];
    }

    /**
     * Returns the factor at an index.
     *
     * @param index a table index
     * @return the positive unit factor
     * @throws IndexOutOfBoundsException if the index is outside the table
     */
    @NotNull
    BigInteger factor(final int index) {
        return this.factors[index];
    }

    /**
     * Returns the number of units.
     *
     * @return the positive table size
     */
    int size() {
        return this.names.length;
    }

    /**
     * Prints one amount in the largest exact unit.
     *
     * @param count the count in base units
     * @return the canonical amount and unit with no separator
     * @throws NullPointerException if {@code count} is {@code null}
     * @throws IllegalStateException if the table has no factor-one base unit
     */
    @NotNull
    String print(@NotNull final BigInteger count) {
        Objects.requireNonNull(count, "count");
        final int index = largestExact(count);
        return count.divide(this.factors[index]).toString() + this.names[index];
    }

    /**
     * Reads the unit names of a literal.
     *
     * @param literal a unit literal, or {@code null}
     * @return the unit names in written order, empty when the text is no unit literal
     * @since 0.2.0
     */
    @NotNull
    static List<String> writtenUnits(@Nullable final String literal) {
        final UnitLiteralShape shape = literal == null ? null : UnitLiteralShape.split(literal);
        if (shape == null) {
            return List.of();
        }
        final List<String> units = new ArrayList<>(shape.size());
        for (int index = 0; index < shape.size(); index++) {
            units.add(shape.unit(index));
        }
        return List.copyOf(units);
    }

    /**
     * Prints a count in the units a literal was written with, filled from the largest down.
     *
     * <p>A unit whose amount is zero is left out, and a count of zero is written in the smallest of the units. The
     * units of the result are those {@link #spelledUnits(BigInteger, List)} names.
     *
     * @param count the count in base units
     * @param units unit names in descending-factor order, not empty
     * @return the literal, or {@code null} when a unit is unknown here or the units cannot spell the count exactly
     * @throws NullPointerException if {@code count} or {@code units} is {@code null}
     * @since 0.2.0
     */
    @Nullable
    String printIn(@NotNull final BigInteger count, @NotNull final List<String> units) {
        Objects.requireNonNull(count, "count");
        Objects.requireNonNull(units, "units");
        final StringBuilder text = new StringBuilder(count.signum() < 0 ? "-" : "");
        BigInteger remaining = count.abs();
        for (final String unit : units) {
            final int index = indexOf(unit);
            if (index < 0) {
                return null;
            }
            final BigInteger[] parts = remaining.divideAndRemainder(this.factors[index]);
            if (parts[0].signum() != 0) {
                text.append(parts[0]).append(unit);
            }
            remaining = parts[1];
        }
        if (remaining.signum() != 0) {
            return null;
        }
        return count.signum() == 0 ? "0" + units.getLast() : text.toString();
    }

    /**
     * Names the units that spell a count with whole amounts, which are the units {@link #printIn(BigInteger, List)}
     * writes.
     *
     * <p>The written units are filled from the largest down, and a unit whose amount is zero is not named. A count of
     * zero names the smallest written unit alone. This is the one place that decides which of the written units a
     * count is given in when they spell it: the literal and the single amount of a quantity both follow it, so a
     * literal that is printed and read again names the same units as before.
     *
     * @param count the count in base units
     * @param units unit names in descending-factor order, not empty
     * @return the named units in written order, never empty, or {@code null} when a unit is unknown here or the units
     *         cannot spell the count exactly
     * @throws NullPointerException if {@code count} or {@code units} is {@code null}
     * @since 0.2.0
     */
    @Nullable
    List<String> spelledUnits(@NotNull final BigInteger count, @NotNull final List<String> units) {
        Objects.requireNonNull(count, "count");
        Objects.requireNonNull(units, "units");
        final List<String> spelled = new ArrayList<>(units.size());
        BigInteger remaining = count.abs();
        for (final String unit : units) {
            final int index = indexOf(unit);
            if (index < 0) {
                return null;
            }
            final BigInteger[] parts = remaining.divideAndRemainder(this.factors[index]);
            if (parts[0].signum() != 0) {
                spelled.add(unit);
            }
            remaining = parts[1];
        }
        if (remaining.signum() != 0) {
            return null;
        }
        return count.signum() == 0 ? List.of(units.getLast()) : List.copyOf(spelled);
    }

    /**
     * Reads how the amounts of a literal are spelled.
     *
     * @param literal a unit literal, or {@code null}
     * @return the most fraction digits of an amount and whether an amount is below one in magnitude, or
     *         {@link AmountStyle#WHOLE} when the text is no unit literal
     * @since 0.2.0
     */
    @NotNull
    static AmountStyle amountStyle(@Nullable final String literal) {
        final UnitLiteralShape shape = literal == null ? null : UnitLiteralShape.split(literal);
        if (shape == null) {
            return AmountStyle.WHOLE;
        }
        int digits = 0;
        boolean belowOne = false;
        for (int index = 0; index < shape.size(); index++) {
            final String amount = shape.amount(index);
            final int point = amount.indexOf('.');
            if (point >= 0) {
                int fraction = 0;
                for (int at = point + 1; at < amount.length(); at++) {
                    if (amount.charAt(at) != '_') {
                        fraction++;
                    }
                }
                digits = Math.max(digits, fraction);
                belowOne |= amount.substring(0, point).replace("_", "").replace("-", "").replace("+", "")
                        .chars().allMatch(digit -> digit == '0');
            }
        }
        return new AmountStyle(digits, belowOne);
    }

    /**
     * Chooses the unit that one exact amount of a count is given in.
     *
     * <p>When the written units spell the count with whole amounts, the unit is one of those the spelling names, as
     * {@link #spelledUnits(BigInteger, List)} lists them: the largest of them in which the amount is readable with
     * whole-amount style, and for a count of zero the smallest written unit. A written unit with a zero amount is
     * never chosen, and the fraction digits of the written literal do not widen the choice, because the spelling shows
     * neither. Otherwise the unit is the largest written unit in which the amount is readable, as
     * {@link #readableIndex(BigInteger, List, AmountStyle)} decides. Without such a unit it is
     * {@link #largestExact(BigInteger)}.
     *
     * <p>{@link #printLike(BigInteger, List, AmountStyle)} writes exactly the units the choice is made from, so the
     * choice is the same for a literal and for the literal printed and read again.
     *
     * @param count the count in base units
     * @param units the written unit names, possibly empty
     * @param style how the amounts of the written literal are spelled
     * @return the table index of the chosen unit
     * @throws NullPointerException if {@code count} or {@code units} is {@code null}
     * @throws IllegalStateException if the fallback needs a factor-one base unit and the table has none
     * @since 0.2.0
     */
    int amountIndex(@NotNull final BigInteger count, @NotNull final List<String> units,
                    @NotNull final AmountStyle style) {
        final List<String> spelled = units.isEmpty() ? null : spelledUnits(count, units);
        final int chosen = spelled == null ? readableIndex(count, units, style)
                : readableIndex(count, spelled, AmountStyle.WHOLE);
        return chosen >= 0 ? chosen : largestExact(count);
    }

    /**
     * Finds the largest of some units in which one amount of a count is readable.
     *
     * <p>An amount is readable when the count is zero, or when the amount is at least one in magnitude and is a finite
     * decimal with at most {@value #READABLE_FRACTION} fraction digits, or with no more than the literal had, when it
     * had more. An amount below one is readable too when the literal had one, as {@code 0.5inch} has. So 2,500 grams
     * read in {@code kg} are {@code 2.5kg}, but one gram is not {@code 0.001kg} and 1,000 bytes are not {@code
     * 0.9765625KiB}. Unit names unknown here are skipped.
     *
     * @param count the count in base units
     * @param units the unit names, possibly empty
     * @param style how the amounts of the written literal are spelled
     * @return the table index of the unit, or {@code -1} when the amount is readable in none of the units
     * @throws NullPointerException if {@code count} or {@code units} is {@code null}
     * @since 0.2.0
     */
    int readableIndex(@NotNull final BigInteger count, @NotNull final List<String> units,
                    @NotNull final AmountStyle style) {
        Objects.requireNonNull(count, "count");
        Objects.requireNonNull(units, "units");
        Objects.requireNonNull(style, "style");
        final int allowed = Math.max(READABLE_FRACTION, style.fraction());
        int chosen = -1;
        for (final String unit : units) {
            final int index = indexOf(unit);
            if (index >= 0 && (chosen < 0 || this.factors[index].compareTo(this.factors[chosen]) > 0)
                    && readable(count, this.factors[index], allowed, style.belowOne())) {
                chosen = index;
            }
        }
        return chosen;
    }

    /**
     * Divides a count by the factor at an index, exactly.
     *
     * @param count the count in base units
     * @param index a table index whose factor gives a finite decimal for the count
     * @return the amount with trailing zeros stripped and no negative scale
     * @throws NullPointerException if {@code count} is {@code null}
     * @throws ArithmeticException if the amount is no finite decimal
     * @since 0.2.0
     */
    @NotNull
    BigDecimal amount(@NotNull final BigInteger count, final int index) {
        Objects.requireNonNull(count, "count");
        final BigDecimal amount = new BigDecimal(count).divide(new BigDecimal(this.factors[index]))
                .stripTrailingZeros();
        return amount.scale() < 0 ? amount.setScale(0) : amount;
    }

    /**
     * Prints a count like a literal it was written as.
     *
     * <p>The written units spell the count with whole amounts when they can, as {@link #printIn(BigInteger, List)}
     * does; otherwise one amount, with a fraction, in the unit {@link #amountIndex(BigInteger, List, AmountStyle)}
     * chooses, which is the canonical unit when the amount is readable in no written unit.
     *
     * @param count the count in base units
     * @param units the written unit names in written order, possibly empty
     * @param style how the amounts of the written literal are spelled
     * @return the literal without separators
     * @throws NullPointerException if {@code count} or {@code units} is {@code null}
     * @throws IllegalStateException if the result needs a factor-one base unit and the table has none
     * @since 0.2.0
     */
    @NotNull
    String printLike(@NotNull final BigInteger count, @NotNull final List<String> units,
                    @NotNull final AmountStyle style) {
        Objects.requireNonNull(count, "count");
        Objects.requireNonNull(units, "units");
        final String whole = units.isEmpty() ? null : printIn(count, units);
        if (whole != null) {
            return whole;
        }
        final int index = amountIndex(count, units, style);
        return amount(count, index).toPlainString() + this.names[index];
    }

    /**
     * Reports whether one amount of a count in a unit is readable.
     *
     * @param count the count in base units
     * @param factor the positive factor of the unit
     * @param allowed the largest number of fraction digits
     * @param belowOne whether an amount below one in magnitude is allowed
     * @return whether the count is zero, or the amount is at least one in magnitude, or below one where allowed, and
     *         a finite decimal with at most {@code allowed} fraction digits
     * @since 0.2.0
     */
    private static boolean readable(@NotNull final BigInteger count, @NotNull final BigInteger factor,
                                    final int allowed, final boolean belowOne) {
        if (count.signum() == 0) {
            return true;
        }
        if ((!belowOne && count.abs().compareTo(factor) < 0) || !endsAsDecimal(count, factor)) {
            return false;
        }
        return new BigDecimal(count).divide(new BigDecimal(factor)).stripTrailingZeros().scale() <= allowed;
    }

    /**
     * Reports whether a count divided by a factor is a finite decimal.
     *
     * <p>That holds when the factor, reduced by the common divisor, has no prime factor other than two and five.
     *
     * @param count the dividend
     * @param factor the positive divisor
     * @return whether the quotient has a finite decimal expansion
     * @since 0.2.0
     */
    private static boolean endsAsDecimal(@NotNull final BigInteger count, @NotNull final BigInteger factor) {
        BigInteger rest = factor.divide(factor.gcd(count));
        rest = rest.shiftRight(rest.getLowestSetBit());
        final BigInteger five = BigInteger.valueOf(5);
        while (rest.mod(five).signum() == 0) {
            rest = rest.divide(five);
        }
        return rest.equals(BigInteger.ONE);
    }

    /**
     * Converts primitive factors to immutable arbitrary-precision factors.
     *
     * @param values positive primitive factors
     * @return parallel arbitrary-precision factors
     */
    @NotNull
    private static BigInteger[] factors(final long... values) {
        final BigInteger[] result = new BigInteger[values.length];
        for (int index = 0; index < values.length; index++) {
            result[index] = BigInteger.valueOf(values[index]);
        }
        return result;
    }

    /**
     * How the amounts of a written literal are spelled, as far as it widens the readable amounts.
     *
     * @param fraction the most digits after the decimal point an amount had, zero when none had a fraction
     * @param belowOne whether an amount was written below one in magnitude, as {@code 0.5}
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record AmountStyle(int fraction, boolean belowOne) {

        /**
         * The style of whole amounts, and of a value that was not read from a literal.
         */
        static final AmountStyle WHOLE = new AmountStyle(0, false);
    }
}
