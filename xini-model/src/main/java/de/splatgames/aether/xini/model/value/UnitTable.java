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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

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
 * <p>The units are split into families so that printing never trades one system of measurement for another. Going
 * through the units from the smallest factor up, a unit joins the first family whose largest member so far divides its
 * factor, and otherwise starts a family of its own. A length with metric and imperial units thereby has one family of
 * each, and a size has a decimal and a binary one, which share the base unit. A quantity whose written unit is unknown
 * is printed in the family of the base unit; a size in that case may use either of its two.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnitTable {

    /**
     * Duration units expressed as nanoseconds.
     */
    @NotNull
    static final UnitTable DURATION = new UnitTable(
            new String[]{"h", "min", "s", "ms", "us", "ns"},
            factors(3_600_000_000_000L, 60_000_000_000L, 1_000_000_000L, 1_000_000L, 1_000L, 1L));

    /**
     * Size units expressed as bytes.
     */
    @NotNull
    static final UnitTable SIZE = new UnitTable(
            new String[]{"PiB", "PB", "TiB", "TB", "GiB", "GB", "MiB", "MB", "KiB", "KB", "B"},
            factors(1_125_899_906_842_624L, 1_000_000_000_000_000L, 1_099_511_627_776L,
                    1_000_000_000_000L, 1_073_741_824L, 1_000_000_000L, 1_048_576L, 1_000_000L, 1_024L, 1_000L,
                    1L),
            true);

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
     * The family of each unit, indexed like the names; family zero holds the smallest unit.
     */
    @NotNull
    private final int[] families;
    /**
     * Whether the two families of this table share the base unit and a count of unknown origin may use either, which
     * holds for sizes.
     */
    private final boolean sharedBase;

    /**
     * Stores parallel, already sorted unit arrays.
     *
     * @param names unit names
     * @param factors positive unit factors
     */
    private UnitTable(@NotNull final String[] names, @NotNull final BigInteger[] factors) {
        this(names, factors, false);
    }

    /**
     * Stores parallel, already sorted unit arrays and whether the families share the base unit.
     *
     * @param names unit names
     * @param factors positive unit factors
     * @param sharedBase whether the base unit belongs to every family
     */
    private UnitTable(@NotNull final String[] names, @NotNull final BigInteger[] factors, final boolean sharedBase) {
        this.families = families(factors);
        this.sharedBase = sharedBase;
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
        this.families = new int[0];
        this.sharedBase = false;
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
     * Finds the first and therefore largest factor that divides a count exactly, within the family of the base unit
     * unless the families share it.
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
        // Without a factor-one unit there is no base family to stay in.
        final boolean anyFamily = this.sharedBase
                || !BigInteger.ONE.equals(this.factors[this.factors.length - 1]);
        for (int index = 0; index < this.factors.length; index++) {
            if ((anyFamily || this.families[index] == 0) && count.remainder(this.factors[index]).signum() == 0) {
                return index;
            }
        }
        throw new IllegalStateException("unit table has no base unit");
    }

    /**
     * Prints one amount in the largest exact unit of the family a given unit belongs to.
     *
     * @param count the count in base units
     * @param unit index of the unit whose family is kept
     * @return the amount and unit, the result of {@link #print(BigInteger)} when the unit says nothing about a family,
     *         or {@code null} when no unit of its family divides the count
     * @throws NullPointerException if {@code count} is {@code null}
     */
    @Nullable
    String printInFamilyOf(@NotNull final BigInteger count, final int unit) {
        Objects.requireNonNull(count, "count");
        final boolean base = BigInteger.ONE.equals(this.factors[unit]);
        final int family = this.families[unit];
        if ((base && this.sharedBase) || (family == 0 && count.signum() == 0)) {
            return this.print(count);
        }
        if (count.signum() == 0) {
            return count + this.names[unit];
        }
        for (int index = 0; index < this.factors.length; index++) {
            final boolean member = this.families[index] == family
                    || (this.sharedBase && BigInteger.ONE.equals(this.factors[index]));
            if (member && count.remainder(this.factors[index]).signum() == 0) {
                return count.divide(this.factors[index]) + this.names[index];
            }
        }
        return null;
    }

    /**
     * Assigns each unit of a descending factor array to its family.
     *
     * @param factors positive unit factors in descending order
     * @return the family of each unit, numbered in the order the families start from the smallest factor
     */
    @NotNull
    private static int[] families(@NotNull final BigInteger[] factors) {
        final int[] result = new int[factors.length];
        final List<BigInteger> largest = new ArrayList<>();
        for (int index = factors.length - 1; index >= 0; index--) {
            int family = 0;
            while (family < largest.size() && factors[index].remainder(largest.get(family)).signum() != 0) {
                family++;
            }
            if (family == largest.size()) {
                largest.add(factors[index]);
            } else {
                largest.set(family, factors[index]);
            }
            result[index] = family;
        }
        return result;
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
     * Prints one amount in the largest exact unit that {@link #largestExact(BigInteger)} allows.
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
}
