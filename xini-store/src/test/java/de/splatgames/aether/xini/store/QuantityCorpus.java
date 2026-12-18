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

package de.splatgames.aether.xini.store;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Generates files with one quantity key from bounded bytes, together with everything an oracle needs to judge an edit.
 *
 * <p>The generator counts with {@link BigInteger} and knows nothing of the unit classes under test.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QuantityCorpus {

    /**
     * Maximum number of input bytes the generator reads.
     */
    static final int MAX_INPUT = 128;

    /**
     * Base types with their least and greatest value.
     */
    @NotNull
    private static final List<Base> BASES = List.of(
            new Base("i8", BigInteger.valueOf(Byte.MIN_VALUE), BigInteger.valueOf(Byte.MAX_VALUE)),
            new Base("u8", BigInteger.ZERO, BigInteger.valueOf(255)),
            new Base("int", BigInteger.valueOf(Integer.MIN_VALUE), BigInteger.valueOf(Integer.MAX_VALUE)),
            new Base("long", BigInteger.valueOf(Long.MIN_VALUE), BigInteger.valueOf(Long.MAX_VALUE)),
            new Base("u64", BigInteger.ZERO, new BigInteger("18446744073709551615")));

    /**
     * Prevents instances of the generator holder.
     */
    private QuantityCorpus() {
    }

    /**
     * Generates one sample.
     *
     * <p>The first eight bytes choose base type, number of units, form of the old literal, place of the key, line
     * ending, comment, sign and the way the new count is chosen; the numbers follow. Missing bytes are zero.
     *
     * @param input arbitrary bytes, of which at most {@link #MAX_INPUT} are read
     * @return generated files and their expectation
     */
    @NotNull
    static Sample from(@NotNull final byte[] input) {
        final Reader reader = new Reader(input);
        final Base base = BASES.get(reader.choice(BASES.size()));
        final int unitCount = 1 + reader.choice(4);
        final int form = reader.choice(4);
        final boolean override = reader.choice(2) == 1;
        final String ending = reader.choice(2) == 1 ? "\r\n" : "\n";
        final String comment = reader.choice(2) == 1 ? " ; note" : "";
        final boolean negative = reader.choice(2) == 1 && base.minimum().signum() < 0;
        final int countMode = reader.choice(4);

        final Map<String, BigInteger> factors = new LinkedHashMap<>();
        factors.put("ua", BigInteger.ONE);
        for (int index = 1; index < unitCount; index++) {
            BigInteger factor = BigInteger.TWO.add(reader.number().mod(base.maximum().subtract(BigInteger.ONE)));
            while (factors.containsValue(factor)) {
                factor = factor.equals(base.maximum()) ? BigInteger.TWO : factor.add(BigInteger.ONE);
            }
            factors.put("u" + (char) ('a' + index), factor);
        }

        final Old old = old(reader, factors, base.maximum(), form);
        final String sign = negative ? "-" : "";
        final BigInteger oldCount = negative ? old.count().negate() : old.count();
        final BigInteger newCount = count(reader, base, factors, countMode);

        final StringBuilder unit = new StringBuilder("unit Quant: ").append(base.name()).append(" { ");
        factors.forEach((name, factor) -> unit.append(unit.charAt(unit.length() - 2) == '{' ? "" : ", ").append(name)
                .append(" = ").append(factor));
        unit.append(" }").append(ending);
        final Map<String, String> files = new LinkedHashMap<>();
        final String prefix;
        if (override) {
            files.put("base.xini", "#xini 1" + ending + unit + "k: Quant = 1ua" + ending);
            prefix = "#xini 1" + ending + "#include 'base.xini'" + ending + "before = 1" + ending + "k = ";
        } else {
            prefix = "#xini 1" + ending + unit + "before = 1" + ending + "k: Quant = ";
        }
        final String suffix = comment + ending + "after = 2" + ending;
        files.put("app.xini", prefix + sign + old.text() + suffix);
        return new Sample(files, prefix, sign + old.text(), suffix, factors, old.unit(), oldCount, newCount);
    }

    /**
     * Generates an unsigned old literal.
     *
     * <p>A compound or fractional form that the generated units do not allow becomes a single amount.
     *
     * @param reader byte choices
     * @param factors unit factors by name
     * @param maximum greatest count
     * @param form zero for a plain amount, one for a grouped one, two for a compound literal, three for a fraction
     * @return old literal with its count
     */
    @NotNull
    private static Old old(@NotNull final Reader reader, @NotNull final Map<String, BigInteger> factors,
                           @NotNull final BigInteger maximum, final int form) {
        final List<String> names = new ArrayList<>(factors.keySet());
        final String name = names.get(reader.choice(names.size()));
        final BigInteger factor = factors.get(name);
        if (form == 2 && !name.equals("ua")) {
            final BigInteger half = maximum.shiftRight(1);
            final BigInteger high = reader.number().mod(half.divide(factor).add(BigInteger.ONE));
            final BigInteger low = reader.number().mod(half.add(BigInteger.ONE));
            return new Old(high + name + low + "ua", null, high.multiply(factor).add(low));
        }
        if (form == 3 && !factor.testBit(0)) {
            final BigInteger half = factor.shiftRight(1);
            final BigInteger whole = reader.number().mod(maximum.subtract(half).divide(factor).add(BigInteger.ONE));
            return new Old(whole + ".5" + name, name, whole.multiply(factor).add(half));
        }
        final BigInteger amount = reader.number().mod(maximum.divide(factor).add(BigInteger.ONE));
        final String digits = form == 1 ? grouped(amount.toString()) : amount.toString();
        return new Old(digits + name, name, amount.multiply(factor));
    }

    /**
     * Chooses the new count.
     *
     * @param reader byte choices
     * @param base base type
     * @param factors unit factors by name
     * @param mode zero for a non-negative count, one for any count, two for a multiple of a unit, three for a limit
     * @return count within the base type
     */
    @NotNull
    private static BigInteger count(@NotNull final Reader reader, @NotNull final Base base,
                                    @NotNull final Map<String, BigInteger> factors, final int mode) {
        return switch (mode) {
            case 0 -> reader.number().mod(base.maximum().add(BigInteger.ONE));
            case 1 -> base.minimum().add(reader.number()
                    .mod(base.maximum().subtract(base.minimum()).add(BigInteger.ONE)));
            case 2 -> {
                final BigInteger factor = List.copyOf(factors.values()).get(reader.choice(factors.size()));
                yield reader.number().mod(base.maximum().divide(factor).add(BigInteger.ONE)).multiply(factor);
            }
            default -> reader.choice(2) == 0 ? base.minimum() : base.maximum();
        };
    }

    /**
     * Separates digits into groups of three from the right.
     *
     * @param digits decimal digits
     * @return grouped digits
     */
    @NotNull
    static String grouped(@NotNull final String digits) {
        final StringBuilder result = new StringBuilder(digits);
        for (int index = digits.length() - 3; index > 0; index -= 3) {
            result.insert(index, '_');
        }
        return result.toString();
    }

    /**
     * Describes a base type.
     *
     * @param name type name
     * @param minimum least value
     * @param maximum greatest value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Base(@NotNull String name, @NotNull BigInteger minimum, @NotNull BigInteger maximum) {
    }

    /**
     * Describes an unsigned old literal.
     *
     * @param text literal
     * @param unit unit of a literal with one amount, or {@code null} for a compound one
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Old(@NotNull String text, @Nullable String unit, @NotNull BigInteger count) {
    }

    /**
     * Describes one generated edit of the key {@code k} in {@code app.xini}.
     *
     * @param files source texts by file name
     * @param prefix text of the edited file before the value
     * @param literal old value
     * @param suffix text of the edited file after the value
     * @param factors unit factors by name
     * @param unit unit of an old literal with one amount, or {@code null} for a compound one
     * @param oldCount loaded count
     * @param newCount requested count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Sample(@NotNull Map<String, String> files, @NotNull String prefix, @NotNull String literal,
                  @NotNull String suffix, @NotNull Map<String, BigInteger> factors, @Nullable String unit,
                  @NotNull BigInteger oldCount, @NotNull BigInteger newCount) {
    }

    /**
     * Reads choices from a bounded byte array.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Reader {

        /**
         * Input bytes.
         */
        private final byte @NotNull [] bytes;

        /**
         * Next input index.
         */
        private int index;

        /**
         * Copies the readable part of the input.
         *
         * @param bytes arbitrary bytes
         */
        private Reader(@NotNull final byte[] bytes) {
            Objects.requireNonNull(bytes, "bytes");
            this.bytes = Arrays.copyOf(bytes, Math.min(bytes.length, MAX_INPUT));
        }

        /**
         * Reads one unsigned byte.
         *
         * @return next byte, or zero after the end
         */
        private int next() {
            return this.index < this.bytes.length ? this.bytes[this.index++] & 0xFF : 0;
        }

        /**
         * Reads a choice.
         *
         * @param bound positive exclusive bound
         * @return value below the bound
         */
        private int choice(final int bound) {
            return this.next() % bound;
        }

        /**
         * Reads a number: one byte after an even byte, eight bytes after an odd one.
         *
         * @return non-negative number
         */
        @NotNull
        private BigInteger number() {
            final int length = this.choice(2) == 0 ? 1 : 8;
            BigInteger result = BigInteger.ZERO;
            for (int count = 0; count < length; count++) {
                result = result.shiftLeft(8).or(BigInteger.valueOf(this.next()));
            }
            return result;
        }
    }
}
