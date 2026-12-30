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

package de.splatgames.aether.xini.conformance;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.math.BigInteger;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the script groups {@code script/quantity/arithmetic} and {@code script/quantity/postfix}, and two properties
 * of quantity values on seeded random counts.
 *
 * <p>The snapshots of the groups run in {@link ScriptHarnessConformanceTest}; their expectations follow the arithmetic
 * of the types with units and the postfix unit rules of the script language. This runner checks the layout of each
 * group, that none of them skips a case, and two properties the fixed cases cannot cover: the text of a quantity is
 * its count in the largest unit that holds it exactly and reads back to the same value with {@code parse}, and the
 * constructor form {@code M::u(e)} gives exactly what the postfix form {@code e.u} gives, trap included.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QuantityArithmeticConformanceTest {

    /**
     * Quantity types of the properties: declared types of every base width and both built-in types.
     */
    private static final List<QuantityType> TYPES = List.of(
            QuantityType.declared("Tiny", "i8", 8, true, List.of(new Unit("ti", 1), new Unit("big", 10))),
            QuantityType.declared("Health", "int", 32, true, List.of(new Unit("hp", 1), new Unit("heart", 2))),
            QuantityType.declared("Px", "u16", 16, false, List.of(new Unit("px", 1), new Unit("row", 16))),
            QuantityType.declared("Ticks", "long", 64, true,
                    List.of(new Unit("t", 1), new Unit("sec", 20), new Unit("minute", 1_200))),
            QuantityType.declared("Count", "u64", 64, false, List.of(new Unit("one", 1), new Unit("k", 1_000))),
            new QuantityType("duration", "long", "", BigInteger.ONE.shiftLeft(63).negate(),
                    BigInteger.ONE.shiftLeft(63).subtract(BigInteger.ONE),
                    List.of(new Unit("ns", 1), new Unit("us", 1_000L), new Unit("ms", 1_000_000L),
                            new Unit("s", 1_000_000_000L), new Unit("min", 60_000_000_000L),
                            new Unit("h", 3_600_000_000_000L)), false),
            new QuantityType("size", "long", "", BigInteger.ZERO,
                    BigInteger.ONE.shiftLeft(63).subtract(BigInteger.ONE),
                    List.of(new Unit("B", 1), new Unit("kB", 1_000L), new Unit("KB", 1_000L),
                            new Unit("MB", 1_000_000L),
                            new Unit("GB", 1_000_000_000L), new Unit("TB", 1_000_000_000_000L),
                            new Unit("PB", 1_000_000_000_000_000L), new Unit("KiB", 1L << 10),
                            new Unit("MiB", 1L << 20), new Unit("GiB", 1L << 30), new Unit("TiB", 1L << 40),
                            new Unit("PiB", 1L << 50)), false));

    /**
     * Random counts per type of the round trip; with seven types more than two hundred in all.
     */
    private static final int COUNTS = 30;

    /**
     * Random amounts per unit of the constructor property.
     */
    private static final int AMOUNTS = 12;

    @Test
    @DisplayName("the quantity arithmetic group holds its corpora")
    void arithmeticLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("quantity").resolve("arithmetic"), 223, 0,
                Set.of(ExecutionSnapshots.RESULTS, ScriptSnapshots.DIAGNOSTICS))).isEmpty();
    }

    @Test
    @DisplayName("the postfix unit group holds its corpora and case directories")
    void postfixLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("quantity").resolve("postfix"), 96, 2,
                Set.of(ExecutionSnapshots.RESULTS, ScriptSnapshots.DIAGNOSTICS))).isEmpty();
    }

    @Test
    @DisplayName("the quantity groups have no skipped case")
    void noSkippedCase() {
        assertThat(SkippedCases.below(ScriptGroups.root().resolve("quantity").resolve("arithmetic"))).isEmpty();
        assertThat(SkippedCases.below(ScriptGroups.root().resolve("quantity").resolve("postfix"))).isEmpty();
    }

    @Test
    @DisplayName("the display model picks the largest exact unit and the base unit for zero")
    void displayModel() {
        final QuantityType ticks = TYPES.get(3);
        final QuantityType size = TYPES.getLast();

        assertThat(ticks.show(BigInteger.valueOf(1_800))).isEqualTo("90sec");
        assertThat(ticks.show(BigInteger.valueOf(2_400))).isEqualTo("2minute");
        assertThat(ticks.show(BigInteger.valueOf(-1_201))).isEqualTo("-1201t");
        assertThat(ticks.show(BigInteger.ZERO)).isEqualTo("0t");
        assertThat(size.show(BigInteger.valueOf(1_024_000))).isEqualTo("1000KiB");
        assertThat(size.show(BigInteger.valueOf(3_000))).isEqualTo("3kB");
    }

    @TestFactory
    @DisplayName("a quantity shows in its largest exact unit and parses back to the same value")
    @NotNull
    Stream<DynamicTest> roundTrip() {
        return TYPES.stream().map(type -> DynamicTest.dynamicTest(type.name(), () -> {
            final SplittableRandom random = new SplittableRandom(0x0F8AL + type.name().hashCode());
            final StringBuilder file = new StringBuilder("#xini 1\n#scripts allow\n").append(type.header())
                    .append("[a]\n");
            final StringBuilder expected = new StringBuilder();
            for (int index = 0; index < COUNTS; index++) {
                final BigInteger count = type.count(random);
                final String value = "let n: " + type.base() + " = " + count + "; let x: " + type.name() + " = n."
                        + type.units().getFirst().name() + "; ";
                file.append("s").append(index).append(" = ${ ").append(value).append("x.to_string() }\n");
                file.append("r").append(index).append(" = ${ ").append(value).append("x.to_string().parse<")
                        .append(type.name()).append(">().unwrap() == x }\n");
                expected.append("a.s").append(index).append(" = string ").append(type.show(count)).append('\n');
                expected.append("a.r").append(index).append(" = boolean true\n");
            }

            assertThat(ExecutionSnapshots.single(ExecutionSnapshots.RESULTS, file.toString()))
                    .as("round trip of %s", type.name()).isEqualTo(expected.toString());
        }));
    }

    @TestFactory
    @DisplayName("the constructor form of a unit gives what its postfix form gives")
    @NotNull
    Stream<DynamicTest> constructorEqualsPostfix() {
        return TYPES.stream().filter(QuantityType::constructible)
                .map(type -> DynamicTest.dynamicTest(type.name(), () -> {
                    final SplittableRandom random = new SplittableRandom(0xC7F8L + type.name().hashCode());
                    final StringBuilder file = new StringBuilder("#xini 1\n#scripts allow\n").append(type.header())
                            .append("[a]\n");
                    final StringBuilder expected = new StringBuilder();
                    int traps = 0;
                    int values = 0;
                    for (final Unit unit : type.units()) {
                        for (int index = 0; index < AMOUNTS; index++) {
                            final BigInteger amount = type.count(random);
                            final String key = unit.name() + index;
                            final String value = "let n: " + type.base() + " = " + amount + "; ";
                            file.append('c').append(key).append(" = ${ ").append(value).append(type.name())
                                    .append("::").append(unit.name()).append("(n) }\n");
                            file.append('p').append(key).append(" = ${ ").append(value).append("n.")
                                    .append(unit.name()).append(" }\n");
                            final BigInteger product = amount.multiply(BigInteger.valueOf(unit.factor()));
                            final boolean fits = type.contains(product);
                            for (final String form : List.of("c", "p")) {
                                final String path = "a." + form + key;
                                expected.append(fits ? path + " = " + type.name() + ' ' + type.show(product)
                                        : path + " ! XINI3001 [" + path + ']').append('\n');
                            }
                            if (fits) {
                                values++;
                            } else {
                                traps++;
                            }
                        }
                    }

                    assertThat(traps).as("amounts of %s that overflow", type.name()).isPositive();
                    assertThat(values).as("amounts of %s that fit", type.name()).isPositive();
                    assertThat(ExecutionSnapshots.single(ExecutionSnapshots.RESULTS, file.toString()))
                            .as("constructor and postfix forms of %s", type.name()).isEqualTo(expected.toString());
                }));
    }

    /**
     * One unit of a quantity type.
     *
     * @param name unit name
     * @param factor count of base units in one of this unit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Unit(@NotNull String name, long factor) {

        /**
         * Checks the components.
         *
         * @param name unit name
         * @param factor count of base units in one of this unit
         * @throws NullPointerException if {@code name} is {@code null}
         */
        private Unit {
            Objects.requireNonNull(name, "name");
        }
    }

    /**
     * One quantity type of the properties with the range of its count.
     *
     * @param name type name in scripts
     * @param base name of the base type
     * @param header unit declaration of the file, empty for a built-in type
     * @param min smallest count
     * @param max largest count
     * @param units units, the base unit first
     * @param constructible whether the type has the constructor form {@code M::u(e)}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record QuantityType(@NotNull String name,
                                @NotNull String base,
                                @NotNull String header,
                                @NotNull BigInteger min,
                                @NotNull BigInteger max,
                                @NotNull List<Unit> units,
                                boolean constructible) {

        /**
         * Checks the components and copies the units.
         *
         * @param name type name in scripts
         * @param base name of the base type
         * @param header unit declaration of the file, empty for a built-in type
         * @param min smallest count
         * @param max largest count
         * @param units units, the base unit first
         * @param constructible whether the type has the constructor form {@code M::u(e)}
         * @throws NullPointerException if a reference component is {@code null}
         */
        private QuantityType {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(base, "base");
            Objects.requireNonNull(header, "header");
            Objects.requireNonNull(min, "min");
            Objects.requireNonNull(max, "max");
            units = List.copyOf(units);
        }

        /**
         * Creates a type that a unit declaration of the file declares.
         *
         * @param name type name
         * @param base name of the base type
         * @param width width of the base type in bits
         * @param signed whether the base type is signed
         * @param units units, the base unit first
         * @return the type
         */
        @NotNull
        static QuantityType declared(@NotNull final String name,
                                     @NotNull final String base,
                                     final int width,
                                     final boolean signed,
                                     @NotNull final List<Unit> units) {
            final StringBuilder header = new StringBuilder("unit ").append(name).append(": ").append(base)
                    .append(" { ");
            for (int index = 0; index < units.size(); index++) {
                final Unit unit = units.get(index);
                header.append(index == 0 ? "" : ", ").append(unit.name()).append(" = ").append(unit.factor())
                        .append(index == 0 ? "" : units.getFirst().name());
            }
            header.append(" }\n");
            final BigInteger min = signed ? BigInteger.ONE.shiftLeft(width - 1).negate() : BigInteger.ZERO;
            final BigInteger max = (signed ? BigInteger.ONE.shiftLeft(width - 1) : BigInteger.ONE.shiftLeft(width))
                    .subtract(BigInteger.ONE);
            return new QuantityType(name, base, header.toString(), min, max, units, true);
        }

        /**
         * Tells whether a count lies in the range of the type.
         *
         * @param count count of base units
         * @return whether the type holds the count
         */
        boolean contains(@NotNull final BigInteger count) {
            return count.compareTo(this.min) >= 0 && count.compareTo(this.max) <= 0;
        }

        /**
         * Returns the text of a count: the amount in the largest unit that holds it exactly, the base unit for zero.
         *
         * @param count count of base units
         * @return the display text
         */
        @NotNull
        String show(@NotNull final BigInteger count) {
            Unit best = this.units.getFirst();
            if (count.signum() != 0) {
                for (final Unit unit : this.units) {
                    final BigInteger factor = BigInteger.valueOf(unit.factor());
                    if (count.mod(factor).signum() == 0 && unit.factor() > best.factor()) {
                        best = unit;
                    }
                }
            }
            return count.divide(BigInteger.valueOf(best.factor())) + best.name();
        }

        /**
         * Draws a count of the type: a bound, zero, a multiple of a unit or a value of the whole range.
         *
         * @param random source of the draw
         * @return a count in the range of the type
         */
        @NotNull
        BigInteger count(@NotNull final SplittableRandom random) {
            final int choice = random.nextInt(4);
            if (choice == 0) {
                final List<BigInteger> edges = List.of(this.min, this.max, BigInteger.ZERO, BigInteger.ONE);
                return edges.get(random.nextInt(edges.size()));
            }
            if (choice == 1) {
                final Unit unit = this.units.get(random.nextInt(this.units.size()));
                final BigInteger multiple = BigInteger.valueOf(unit.factor())
                        .multiply(BigInteger.valueOf(random.nextInt(-40, 41)));
                return this.contains(multiple) ? multiple : multiple.abs().min(this.max);
            }
            final BigInteger span = this.max.subtract(this.min).add(BigInteger.ONE);
            return new BigInteger(span.bitLength() + 8, new Random(random.nextLong())).mod(span).add(this.min);
        }
    }
}
