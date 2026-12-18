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

import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.IntegerKind;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BinaryOperator;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares the integer functions with exact arithmetic for every integer type at and around its bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IntegerRowsTest {

    /**
     * Text of a result out of range.
     */
    private static final String OVERFLOW = "XINI3001";

    /**
     * Text of a division by zero.
     */
    private static final String BY_ZERO = "XINI3002";

    @Test
    @DisplayName("methods without arguments agree with exact arithmetic")
    void computesUnaryMethods() {
        unary("integer.abs", OVERFLOW, (kind, value) -> value.abs());
        unary("integer.signum", OVERFLOW, (kind, value) -> BigInteger.valueOf(value.signum()));
        unary("integer.checked_neg", "None", (kind, value) -> value.negate());
        unary("integer.count_ones", OVERFLOW, (kind, value) ->
                BigInteger.valueOf(digits(kind, value).chars().filter(digit -> digit == '1').count()));
        unary("integer.count_zeros", OVERFLOW, (kind, value) ->
                BigInteger.valueOf(digits(kind, value).chars().filter(digit -> digit == '0').count()));
        unary("integer.leading_zeros", OVERFLOW, (kind, value) -> {
            final int first = digits(kind, value).indexOf('1');
            return BigInteger.valueOf(first < 0 ? kind.bits() : first);
        });
        unary("integer.trailing_zeros", OVERFLOW, (kind, value) ->
                BigInteger.valueOf(kind.bits() - 1 - digits(kind, value).lastIndexOf('1')));
        unary("integer.swap_bytes", OVERFLOW, (kind, value) -> {
            final StringBuilder swapped = new StringBuilder();
            final String digits = digits(kind, value);
            for (int end = kind.bits(); end > 0; end -= 8) {
                swapped.append(digits, end - 8, end);
            }
            return fromDigits(kind, swapped.toString());
        });
    }

    @Test
    @DisplayName("methods with one argument of the same type agree with exact arithmetic")
    void computesBinaryMethods() {
        binary("integer.checked_add", "None", BigInteger::add);
        binary("integer.checked_sub", "None", BigInteger::subtract);
        binary("integer.checked_mul", "None", BigInteger::multiply);
        binary("integer.checked_div", "None", BigInteger::divide);
        binary("integer.checked_rem", "None", BigInteger::remainder);
        binary("integer.div_floor", OVERFLOW, IntegerRowsTest::floorDivide);
        binary("integer.rem_floor", OVERFLOW, (left, right) ->
                left.subtract(floorDivide(left, right).multiply(right)));
    }

    @Test
    @DisplayName("powers agree with exact arithmetic up to the first one out of range")
    void computesPowers() {
        for (final IntegerKind kind : IntegerKind.values()) {
            for (final BigInteger base : samples(kind)) {
                for (int exponent = 0; exponent <= 66; exponent++) {
                    final BigInteger power = base.pow(exponent);
                    final List<CheckType> types = List.of(CheckType.of(kind.type()),
                            CheckType.of(IntegerKind.U32.type()));
                    final List<Long> values = List.of(base.longValue(), (long) exponent);
                    final String label = kind + " " + base + " ^ " + exponent;
                    assertThat(run("integer.pow", types, values)).as(label).isEqualTo(
                            fits(kind, power) ? Long.toString(power.longValue()) : OVERFLOW);
                    assertThat(run("integer.checked_pow", types, values)).as(label).isEqualTo(
                            fits(kind, power) ? Long.toString(power.longValue()) : "None");
                }
            }
        }
    }

    @Test
    @DisplayName("shifts and rotations move the digits of the type's width")
    void movesBits() {
        for (final IntegerKind kind : IntegerKind.values()) {
            final int width = kind.bits();
            for (final BigInteger value : samples(kind)) {
                final String digits = digits(kind, value);
                for (int count = 0; count <= 2 * width + 1; count++) {
                    final List<CheckType> types = List.of(CheckType.of(kind.type()),
                            CheckType.of(IntegerKind.U32.type()));
                    final List<Long> values = List.of(value.longValue(), (long) count);
                    final String label = kind + " " + value + " by " + count;
                    final int turn = count % width;
                    assertThat(run("integer.rotate_left", types, values)).as(label).isEqualTo(Long.toString(
                            fromDigits(kind, digits.substring(turn) + digits.substring(0, turn)).longValue()));
                    assertThat(run("integer.rotate_right", types, values)).as(label).isEqualTo(Long.toString(
                            fromDigits(kind, digits.substring(width - turn) + digits.substring(0, width - turn))
                                    .longValue()));
                    assertThat(run("integer.checked_shl", types, values)).as(label).isEqualTo(count >= width ? "None"
                            : Long.toString(fromDigits(kind, digits.substring(count) + "0".repeat(count))
                                    .longValue()));
                    assertThat(run("integer.checked_shr", types, values)).as(label).isEqualTo(count >= width ? "None"
                            : Long.toString(value.shiftRight(count).longValue()));
                }
            }
        }
    }

    @Test
    @DisplayName("every radix writes the digits of the exact number")
    void writesEveryRadix() {
        for (final IntegerKind kind : IntegerKind.values()) {
            for (final BigInteger value : samples(kind)) {
                for (int radix = 2; radix <= 36; radix++) {
                    assertThat(run("integer.to_string_radix", List.of(CheckType.of(kind.type()), CheckType.INT),
                            List.of(value.longValue(), (long) radix))).isEqualTo(value.toString(radix));
                }
            }
        }
    }

    /**
     * Compares a method without arguments for all types.
     *
     * @param name name of the function
     * @param outside result of a value out of range
     * @param exact exact operation
     */
    private static void unary(@NotNull final String name, @NotNull final String outside,
                              @NotNull final Exact exact) {
        for (final IntegerKind kind : IntegerKind.values()) {
            for (final BigInteger value : samples(kind)) {
                final BigInteger result = exact.apply(kind, value);
                // counts are an int, whatever the receiver
                final boolean fits = name.endsWith("ones") || name.endsWith("zeros") || fits(kind, result);
                assertThat(run(name, List.of(CheckType.of(kind.type())), List.of(value.longValue())))
                        .as(name + " " + kind + " " + value)
                        .isEqualTo(fits ? Long.toString(result.longValue()) : outside);
            }
        }
    }

    /**
     * Compares a method with one argument for all types and pairs.
     *
     * @param name name of the function
     * @param outside result of a value out of range
     * @param exact exact operation, which is not used for a divisor of zero
     */
    private static void binary(@NotNull final String name, @NotNull final String outside,
                               @NotNull final BinaryOperator<BigInteger> exact) {
        final boolean divides = name.contains("div") || name.contains("rem");
        for (final IntegerKind kind : IntegerKind.values()) {
            final CheckType type = CheckType.of(kind.type());
            for (final BigInteger left : samples(kind)) {
                for (final BigInteger right : samples(kind)) {
                    final String expected;
                    if (divides && right.signum() == 0) {
                        expected = outside.equals(OVERFLOW) ? BY_ZERO : outside;
                    } else {
                        final BigInteger result = exact.apply(left, right);
                        expected = fits(kind, result) ? Long.toString(result.longValue()) : outside;
                    }
                    assertThat(run(name, List.of(type, type), List.of(left.longValue(), right.longValue())))
                            .as(name + " " + kind + " " + left + " " + right).isEqualTo(expected);
                }
            }
        }
    }

    /**
     * Runs one function.
     *
     * @param name name of the function
     * @param types types of the arguments
     * @param values carriers of the arguments
     * @return the carrier of the result, {@code None} or the code of the trap
     */
    @NotNull
    private static String run(@NotNull final String name, @NotNull final List<CheckType> types,
                              @NotNull final List<Long> values) {
        try {
            final Object result = TestCall.run(name, new TestCall(types, values, null, TestCall.MAX_LENGTH));
            if (result instanceof final XiniVariant optional) {
                return optional.isNone() ? "None" : optional.field(0).toString();
            }
            return result.toString();
        } catch (final XiniTrap trap) {
            return trap.code().id();
        }
    }

    /**
     * Returns the numbers at and around the bounds of a type, zero and a few in between.
     *
     * @param kind integer type
     * @return exact numbers of the type
     */
    @NotNull
    private static List<BigInteger> samples(@NotNull final IntegerKind kind) {
        final BigInteger min = min(kind);
        final BigInteger max = max(kind);
        final List<BigInteger> result = new ArrayList<>();
        for (final BigInteger candidate : List.of(min, min.add(BigInteger.ONE), max.negate(),
                BigInteger.valueOf(-7L), BigInteger.TWO.negate(), BigInteger.ONE.negate(), BigInteger.ZERO,
                BigInteger.ONE, BigInteger.TWO, BigInteger.valueOf(3L), BigInteger.TEN, max.shiftRight(1),
                max.shiftRight(1).add(BigInteger.ONE), max.sqrt(), max.sqrt().add(BigInteger.ONE),
                max.subtract(BigInteger.ONE), max)) {
            if (fits(kind, candidate) && !result.contains(candidate)) {
                result.add(candidate);
            }
        }
        return result;
    }

    /**
     * Returns the least number of a type.
     *
     * @param kind integer type
     * @return exact bound
     */
    @NotNull
    private static BigInteger min(@NotNull final IntegerKind kind) {
        return kind.isSigned() ? BigInteger.ONE.shiftLeft(kind.bits() - 1).negate() : BigInteger.ZERO;
    }

    /**
     * Returns the greatest number of a type.
     *
     * @param kind integer type
     * @return exact bound
     */
    @NotNull
    private static BigInteger max(@NotNull final IntegerKind kind) {
        return BigInteger.ONE.shiftLeft(kind.isSigned() ? kind.bits() - 1 : kind.bits()).subtract(BigInteger.ONE);
    }

    /**
     * Reports whether a type has a number.
     *
     * @param kind integer type
     * @param value exact number
     * @return {@code true} between the bounds
     */
    private static boolean fits(@NotNull final IntegerKind kind, @NotNull final BigInteger value) {
        return value.compareTo(min(kind)) >= 0 && value.compareTo(max(kind)) <= 0;
    }

    /**
     * Writes the two's complement of a number.
     *
     * @param kind integer type
     * @param value exact number of the type
     * @return as many binary digits as the type has bits
     */
    @NotNull
    private static String digits(@NotNull final IntegerKind kind, @NotNull final BigInteger value) {
        final BigInteger modulus = BigInteger.ONE.shiftLeft(kind.bits());
        final String digits = value.mod(modulus).toString(2);
        return "0".repeat(kind.bits() - digits.length()) + digits;
    }

    /**
     * Reads the two's complement of a number.
     *
     * @param kind integer type
     * @param digits as many binary digits as the type has bits
     * @return exact number of the type
     */
    @NotNull
    private static BigInteger fromDigits(@NotNull final IntegerKind kind, @NotNull final String digits) {
        final BigInteger bits = new BigInteger(digits, 2);
        return bits.compareTo(max(kind)) > 0 ? bits.subtract(BigInteger.ONE.shiftLeft(kind.bits())) : bits;
    }

    /**
     * Divides and rounds toward negative infinity.
     *
     * @param left dividend
     * @param right divisor other than zero
     * @return exact quotient
     */
    @NotNull
    private static BigInteger floorDivide(@NotNull final BigInteger left, @NotNull final BigInteger right) {
        final BigInteger[] parts = left.divideAndRemainder(right);
        return parts[1].signum() != 0 && parts[1].signum() != right.signum() ? parts[0].subtract(BigInteger.ONE)
                : parts[0];
    }

    /**
     * Computes an exact result from the type and one number.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Exact {

        /**
         * Computes the exact result.
         *
         * @param kind integer type
         * @param value exact number of the type
         * @return exact result
         */
        @NotNull
        BigInteger apply(@NotNull final IntegerKind kind, @NotNull final BigInteger value);
    }
}
