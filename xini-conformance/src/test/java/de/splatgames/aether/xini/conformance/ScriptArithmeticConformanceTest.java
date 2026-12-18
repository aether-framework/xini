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
import java.util.Random;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the script groups {@code script/arithmetic} and {@code script/conversions}, and the integer operators on
 * random operands against an exact model.
 *
 * <p>The snapshots of the groups run in {@link ScriptHarnessConformanceTest}; their expectations are written from the
 * operator and conversion tables of the script language, not from the runtime. This runner checks the layout of each
 * group, that none of them skips a case, and one property the fixed boundary values cannot cover: for every integer
 * type, the plain, wrapping and saturating forms of {@code + - *} and the operators {@code /} and {@code %} give, on
 * seeded random operands, exactly what arbitrary-precision arithmetic says, wrapped, clamped or trapped by the rules
 * of the type.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptArithmeticConformanceTest {

    /**
     * Integer types with their display name, width and signedness.
     */
    private static final List<IntegerType> TYPES = List.of(
            new IntegerType("i8", 8, true), new IntegerType("i16", 16, true),
            new IntegerType("int", 32, true), new IntegerType("long", 64, true),
            new IntegerType("u8", 8, false), new IntegerType("u16", 16, false),
            new IntegerType("u32", 32, false), new IntegerType("u64", 64, false));

    /**
     * Operators of the random property, each a key of every operand pair.
     */
    private static final List<String> OPERATORS = List.of("+", "-", "*", "+%", "-%", "*%", "+|", "-|", "*|", "/",
            "%");

    /**
     * Operand pairs per integer type.
     */
    private static final int PAIRS = 24;

    @Test
    @DisplayName("the arithmetic group holds its corpora")
    void arithmeticLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("arithmetic"), 95, 0,
                Set.of(ExecutionSnapshots.RESULTS, ScriptSnapshots.DIAGNOSTICS))).isEmpty();
    }

    @Test
    @DisplayName("the conversion group holds its corpora")
    void conversionsLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("conversions"), 58, 0,
                Set.of(ExecutionSnapshots.RESULTS, ScriptSnapshots.DIAGNOSTICS))).isEmpty();
    }

    @Test
    @DisplayName("the arithmetic and conversion groups have no skipped case")
    void noSkippedCase() {
        assertThat(SkippedCases.below(ScriptGroups.root().resolve("arithmetic"))).isEmpty();
        assertThat(SkippedCases.below(ScriptGroups.root().resolve("conversions"))).isEmpty();
    }

    @Test
    @DisplayName("the exact model wraps, clamps and traps the boundaries of a type")
    void modelBoundaries() {
        final IntegerType i8 = TYPES.getFirst();
        final IntegerType u64 = TYPES.getLast();

        assertThat(expected(i8, "a", BigInteger.valueOf(127), "+", BigInteger.ONE))
                .isEqualTo("a.a ! XINI3001 [a.a]");
        assertThat(expected(i8, "a", BigInteger.valueOf(127), "+%", BigInteger.ONE)).isEqualTo("a.a = i8 -128");
        assertThat(expected(i8, "a", BigInteger.valueOf(-128), "*|", BigInteger.valueOf(-1)))
                .isEqualTo("a.a = i8 127");
        assertThat(expected(i8, "a", BigInteger.valueOf(-7), "/", BigInteger.valueOf(2))).isEqualTo("a.a = i8 -3");
        assertThat(expected(i8, "a", BigInteger.valueOf(-7), "%", BigInteger.valueOf(3))).isEqualTo("a.a = i8 -1");
        assertThat(expected(i8, "a", BigInteger.valueOf(-128), "%", BigInteger.valueOf(-1)))
                .isEqualTo("a.a = i8 0");
        assertThat(expected(i8, "a", BigInteger.ONE, "%", BigInteger.ZERO)).isEqualTo("a.a ! XINI3002 [a.a]");
        assertThat(expected(u64, "a", BigInteger.ZERO, "-%", BigInteger.ONE))
                .isEqualTo("a.a = u64 18446744073709551615");
        assertThat(expected(u64, "a", BigInteger.ZERO, "-|", BigInteger.ONE)).isEqualTo("a.a = u64 0");
    }

    /**
     * Every integer operator gives on seeded random operands what exact arithmetic says.
     *
     * @return one test per integer type
     */
    @TestFactory
    @DisplayName("integer operators on random operands equal exact arithmetic wrapped, clamped or trapped")
    @NotNull
    Stream<DynamicTest> randomOperands() {
        return TYPES.stream().map(type -> DynamicTest.dynamicTest(type.name(), () -> {
            final long seed = 0x5CF8L + type.width() * 31L + (type.signed() ? 1 : 0);
            final SplittableRandom random = new SplittableRandom(seed);
            final StringBuilder file = new StringBuilder("#xini 1\n#scripts allow\n[a]\n");
            final StringBuilder expected = new StringBuilder();
            for (int pair = 0; pair < PAIRS; pair++) {
                final BigInteger left = operand(type, random);
                final BigInteger right = operand(type, random);
                for (int index = 0; index < OPERATORS.size(); index++) {
                    final String operator = OPERATORS.get(index);
                    final String name = "p" + pair + "_" + index;
                    file.append(name).append(" = ${ let x: ").append(type.name()).append(" = ").append(left)
                            .append("; let y: ").append(type.name()).append(" = ").append(right).append("; x ")
                            .append(operator).append(" y }\n");
                    expected.append(expected(type, name, left, operator, right)).append('\n');
                }
            }

            assertThat(ExecutionSnapshots.single(ExecutionSnapshots.RESULTS, file.toString()))
                    .as("random operands of %s", type.name()).isEqualTo(expected.toString());
        }));
    }

    /**
     * Draws an operand: a boundary value, a small value or any value of the type, each a third of the time.
     *
     * @param type integer type
     * @param random seeded source
     * @return value in the range of the type
     */
    @NotNull
    private static BigInteger operand(@NotNull final IntegerType type, @NotNull final SplittableRandom random) {
        final int choice = random.nextInt(3);
        if (choice == 0) {
            final List<BigInteger> edges = List.of(type.min(), type.max(), BigInteger.ZERO, BigInteger.ONE,
                    type.signed() ? BigInteger.ONE.negate() : BigInteger.TWO);
            return edges.get(random.nextInt(edges.size()));
        }
        if (choice == 1) {
            final BigInteger small = BigInteger.valueOf(random.nextInt(-20, 21));
            return type.signed() ? small : small.abs();
        }
        final BigInteger span = type.max().subtract(type.min()).add(BigInteger.ONE);
        return new BigInteger(type.width() + 8, new Random(random.nextLong())).mod(span).add(type.min());
    }

    /**
     * Renders the expected result line of one operator by exact arithmetic and the rules of the type.
     *
     * @param type integer type
     * @param name key name below section {@code a}
     * @param left left operand
     * @param operator operator
     * @param right right operand
     * @return expected result line without its line end
     */
    @NotNull
    private static String expected(@NotNull final IntegerType type,
                                   @NotNull final String name,
                                   @NotNull final BigInteger left,
                                   @NotNull final String operator,
                                   @NotNull final BigInteger right) {
        final String path = "a." + name;
        final BigInteger exact = switch (operator.substring(0, 1)) {
            case "+" -> left.add(right);
            case "-" -> left.subtract(right);
            case "*" -> left.multiply(right);
            case "/", "%" -> right.signum() == 0 ? null
                    : operator.equals("/") ? left.divide(right) : left.remainder(right);
            default -> throw new IllegalArgumentException(operator);
        };
        if (exact == null) {
            return path + " ! XINI3002 [" + path + "]";
        }
        final BigInteger result;
        if (operator.endsWith("%") && operator.length() == 2) {
            result = type.wrap(exact);
        } else if (operator.endsWith("|")) {
            result = exact.max(type.min()).min(type.max());
        } else if (exact.compareTo(type.min()) < 0 || exact.compareTo(type.max()) > 0) {
            return path + " ! XINI3001 [" + path + "]";
        } else {
            result = exact;
        }
        return path + " = " + type.name() + " " + result;
    }

    /**
     * One integer type of the script language.
     *
     * @param name display name
     * @param width width in bits
     * @param signed whether the type is two's complement signed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record IntegerType(@NotNull String name, int width, boolean signed) {

        /**
         * Returns the smallest value of the type.
         *
         * @return minimum
         */
        @NotNull
        BigInteger min() {
            return this.signed ? BigInteger.ONE.shiftLeft(this.width - 1).negate() : BigInteger.ZERO;
        }

        /**
         * Returns the largest value of the type.
         *
         * @return maximum
         */
        @NotNull
        BigInteger max() {
            return (this.signed ? BigInteger.ONE.shiftLeft(this.width - 1) : BigInteger.ONE.shiftLeft(this.width))
                    .subtract(BigInteger.ONE);
        }

        /**
         * Keeps the low bits of a value in the two's complement of the type.
         *
         * @param value exact value
         * @return wrapped value in the range of the type
         */
        @NotNull
        BigInteger wrap(@NotNull final BigInteger value) {
            final BigInteger modulus = BigInteger.ONE.shiftLeft(this.width);
            final BigInteger low = value.mod(modulus);
            return low.compareTo(this.max()) > 0 ? low.subtract(modulus) : low;
        }
    }
}
