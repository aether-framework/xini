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

package de.splatgames.aether.xini.runtime.builtin;

import de.splatgames.aether.xini.runtime.value.Charges;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes the reviewed deterministic work and allocation formula of one built-in function.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=builtinCostRow :
 * final BuiltinCost cost = new BuiltinCost(
 *         BuiltinCost.Steps.CONSTANT, BuiltinCost.Allocation.NONE);
 * return cost.text();
 * }
 * <!-- @formatter:on -->
 *
 * @param steps work-step formula
 * @param allocation allocation-unit formula
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record BuiltinCost(@NotNull Steps steps, @NotNull Allocation allocation) {

    /**
     * Validates a built-in cost row.
     *
     * @throws NullPointerException if an argument is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public BuiltinCost {
        Objects.requireNonNull(steps, "steps");
        Objects.requireNonNull(allocation, "allocation");
    }

    /**
     * Returns the human-readable reviewed cost row.
     *
     * @return step and allocation formulas separated by a semicolon
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return "steps: " + this.steps.formula() + "; allocation: " + this.allocation.formula();
    }

    /**
     * Defines the closed work-step formulas used by reviewed built-ins.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Steps {
        /**
         * One step independent of input size.
         */
        CONSTANT("1"),
        /**
         * One step plus elements or UTF-16 units walked.
         */
        WALKED("1 + elements or UTF-16 units walked"),
        /**
         * One step plus the significant bit length of an exponent.
         */
        EXPONENT_BITS("1 + bits of the exponent"),
        /**
         * One step plus the result length.
         */
        RESULT_LENGTH("1 + result length"),
        /**
         * One step plus {@code (n + u) * ceil(log2 n)} for {@code n} elements.
         *
         * <p>For strings {@code u} is the number of UTF-16 units of all elements, for other types it is zero.
         */
        SORT("1 + (n + UTF-16 units of strings) * ceil(log2 n)"),
        /**
         * The product of the lengths of a text and of a pattern, each increased by one.
         *
         * <p>With {@code t} and {@code p} units the charged number is {@code t * p + t + p}.
         */
        PRODUCT("(1 + units of the text) * (1 + units of the pattern)"),
        /**
         * One step plus one per element walked, plus what each call of the function argument costs.
         *
         * <p>{@link #charge(long)} gives the steps of the function itself for {@code n} elements; every call charges
         * its own step and body.
         */
        CALLED("1 + elements walked + function calls"),
        /**
         * {@link #CALLED} plus the elements of the lists the function returns, each charged before it is copied.
         *
         * <p>{@link #charge(long)} gives the steps for {@code n} elements before the inner lists.
         */
        FLATTENED("1 + elements walked + function calls + elements of the returned lists"),
        /**
         * One key per element by a call of the function argument, then the sort of the keys.
         *
         * <p>For {@code n} elements and string keys with {@code u} UTF-16 units together the function charges
         * {@code 1 + n + (n + u) * ceil(log2 n)}, for other keys {@code u} is zero. {@link #charge(long)} gives that
         * number for keys that are no strings.
         */
        KEYED_SORT("1 + n + function calls + (n + UTF-16 units of string keys) * ceil(log2 n)"),
        /**
         * One step plus at most one call of the function argument.
         */
        CALL("1 + function call"),
        /**
         * One step plus one for the value and one for every value inside it, each as often as it is reached.
         *
         * @since 0.2.0
         */
        VALUES("1 + values walked");

        /**
         * Human-readable formula.
         */
        @NotNull
        private final String formula;

        /**
         * Stores one formula string.
         *
         * @param formula formula text
         */
        Steps(@NotNull final String formula) {
            this.formula = formula;
        }

        /**
         * Computes a saturated work-step charge.
         *
         * @param n non-negative size or exponent
         * @return formula result saturated at {@link Long#MAX_VALUE}
         * @throws IllegalArgumentException if {@code n} is negative
         */
        public long charge(@Range(from = 0, to = Long.MAX_VALUE) final long n) {
            requireNonNegative(n);
            return switch (this) {
                case CONSTANT -> 1L;
                case WALKED, RESULT_LENGTH, PRODUCT, VALUES -> addOne(n);
                case EXPONENT_BITS -> 1L + (n == 0L ? 0L : Long.SIZE - Long.numberOfLeadingZeros(n));
                case SORT -> sortCharge(n, 0L);
                case CALLED, FLATTENED -> addOne(n);
                case KEYED_SORT -> keyedSortCharge(n, 0L);
                case CALL -> 1L;
            };
        }

        /**
         * Returns the reviewed formula text.
         *
         * @return stable human-readable formula
         */
        @NotNull
        @Contract(pure = true)
        public String formula() {
            return this.formula;
        }
    }

    /**
     * Defines the closed allocation-unit formulas used by reviewed built-ins.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Allocation {
        /**
         * No guest allocation.
         */
        NONE("0"),
        /**
         * UTF-16 length of a result string.
         */
        STRING("UTF-16 length of the result"),
        /**
         * One unit plus result elements.
         */
        LIST("1 + elements of the result"),
        /**
         * One unit plus twice the result entries.
         */
        MAP("1 + 2 per entry of the result"),
        /**
         * One unit plus result fields.
         *
         * <p>An optional result has one field if it is present. An absent one is a shared value and costs nothing.
         */
        COMPOSITE("1 + fields"),
        /**
         * One unit plus four per result element, for a list of new pairs.
         */
        PAIRS("1 + 4 per element of the result"),
        /**
         * One unit plus result elements and their UTF-16 lengths, for a list of strings.
         */
        TEXTS("1 + elements + UTF-16 length of the elements"),
        /**
         * Two units plus the UTF-16 length of an error, for the result of a conversion from text.
         */
        PARSED("2 + UTF-16 length of an error"),
        /**
         * The change of one container a variable holds: every container from the variable down costs
         * {@code min(16, 1 + size)}, a tuple, struct or variant {@code 1 + fields}.
         *
         * <p>{@link #charge(long)} gives the units of the innermost container of {@code n} elements or entries.
         */
        CHANGE("min(16, 1 + size) per container on the path"),
        /**
         * The change of one container a variable holds, which moves elements: {@link #CHANGE} plus one per moved
         * element.
         *
         * <p>{@link #charge(long)} gives the units of the innermost container of {@code n} elements when nothing
         * moves.
         */
        SHIFTED("min(16, 1 + size) per container on the path + elements moved"),
        /**
         * The removal of a present key from a map a variable holds: {@link #CHANGE} for the containers outside the map,
         * and for the map one unit plus two per remaining entry. An absent key costs nothing.
         *
         * <p>{@link #charge(long)} gives the units of the map of {@code n} entries before the removal.
         */
        DROPPED("min(16, 1 + size) per outer container + 1 + 2 per remaining entry; 0 for an absent key"),
        /**
         * A present value of the built-in enum {@code Value}: two units for the {@code Some}, two per {@code Value} at
         * every depth, one plus the elements per list, one plus two per entry per map and the UTF-16 length of every
         * text of an {@code Other}. An absent one is a shared value and costs nothing.
         *
         * <p>{@link #charge(long)} gives the units of a present {@code Value} that is a list of {@code n} values
         * without text.
         */
        VALUE("2 for Some + 2 per Value + 1 + elements per list + 1 + 2 per entry per map"
                + " + UTF-16 length of each Other");

        /**
         * Human-readable formula.
         */
        @NotNull
        private final String formula;

        /**
         * Stores one formula string.
         *
         * @param formula formula text
         */
        Allocation(@NotNull final String formula) {
            this.formula = formula;
        }

        /**
         * Computes a saturated allocation-unit charge.
         *
         * @param n non-negative result size
         * @return formula result saturated at {@link Long#MAX_VALUE}
         * @throws IllegalArgumentException if {@code n} is negative
         */
        public long charge(@Range(from = 0, to = Long.MAX_VALUE) final long n) {
            requireNonNegative(n);
            return switch (this) {
                case NONE -> 0L;
                case STRING -> Charges.stringUnits(n);
                case LIST -> Charges.listUnits(n);
                case MAP -> Charges.mapUnits(n);
                case COMPOSITE -> Charges.compositeUnits(n);
                case PAIRS -> n > (Long.MAX_VALUE - 1L) / 4L ? Long.MAX_VALUE : 1L + 4L * n;
                case TEXTS -> addOne(n);
                case PARSED -> addOne(addOne(n));
                case CHANGE, SHIFTED -> Math.min(Charges.MAX_CHANGE_UNITS, addOne(n));
                case DROPPED -> n == 0L ? 0L : Charges.mapUnits(n - 1L);
                case VALUE -> n > (Long.MAX_VALUE - 5L) / 3L ? Long.MAX_VALUE : 5L + 3L * n;
            };
        }

        /**
         * Returns the reviewed formula text.
         *
         * @return stable human-readable formula
         */
        @NotNull
        @Contract(pure = true)
        public String formula() {
            return this.formula;
        }
    }

    /**
     * Computes the sort formula without signed overflow.
     *
     * @param n number of elements
     * @param units number of UTF-16 units of all elements, or zero if they are no strings
     * @return saturated sort charge
     */
    static long sortCharge(final long n, final long units) {
        if (n <= 1L) {
            return 1L;
        }
        final long logarithm = Long.SIZE - Long.numberOfLeadingZeros(n - 1L);
        final long size = n + units;
        final long product = size * logarithm;
        if (size < 0L || Math.multiplyHigh(size, logarithm) != 0L || product < 0L || product == Long.MAX_VALUE) {
            return Long.MAX_VALUE;
        }
        return product + 1L;
    }

    /**
     * Computes the steps of a sort by key without the calls of the key function.
     *
     * @param n number of elements
     * @param units number of UTF-16 units of all keys, or zero if they are no strings
     * @return saturated charge: the walk over the elements and the sort of the keys
     */
    static long keyedSortCharge(final long n, final long units) {
        final long sort = sortCharge(n, units);
        return sort > Long.MAX_VALUE - n ? Long.MAX_VALUE : sort + n;
    }

    /**
     * Adds one with saturation.
     *
     * @param value non-negative value
     * @return saturated successor
     */
    private static long addOne(final long value) {
        return value == Long.MAX_VALUE ? Long.MAX_VALUE : value + 1L;
    }

    /**
     * Validates a non-negative formula input.
     *
     * @param value formula input
     * @throws IllegalArgumentException if {@code value} is negative
     */
    private static void requireNonNegative(final long value) {
        if (value < 0L) {
            throw new IllegalArgumentException("n must be non-negative");
        }
    }
}
