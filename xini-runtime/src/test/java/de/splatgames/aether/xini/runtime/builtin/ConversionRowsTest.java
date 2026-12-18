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

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.IntegerKind;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares the conversions between all numeric types and {@code char} with exact arithmetic at the bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConversionRowsTest {

    /**
     * Text of a conversion that traps.
     */
    private static final String FAILED = "XINI3006";

    @Test
    @DisplayName("every integer type converts to every other one at the bounds of both")
    void convertsIntegersToIntegers() {
        for (final IntegerKind from : IntegerKind.values()) {
            for (final IntegerKind to : IntegerKind.values()) {
                for (final BigInteger value : bounds(from)) {
                    final String label = value + " " + from + " to " + to;
                    final String carrier = Long.toString(value.longValue());
                    final boolean fits = fits(to, value);
                    final Object source = value.longValue();
                    assertThat(run("numeric.to", from.type(), to.type(), source)).as(label)
                            .isEqualTo(fits ? carrier : FAILED);
                    assertThat(run("numeric.try_to", from.type(), to.type(), source)).as(label)
                            .isEqualTo(fits ? carrier : "None");
                    assertThat(run("numeric.saturating_to", from.type(), to.type(), source)).as(label)
                            .isEqualTo(Long.toString(value.max(min(to)).min(max(to)).longValue()));
                    final BigInteger modulus = BigInteger.ONE.shiftLeft(to.bits());
                    final BigInteger bits = value.mod(modulus);
                    assertThat(run("integer.wrapping_to", from.type(), to.type(), source)).as(label).isEqualTo(
                            Long.toString((fits(to, bits) ? bits : bits.subtract(modulus)).longValue()));
                }
            }
        }
    }

    @Test
    @DisplayName("every integer type converts to both floating-point types, exactly or to the nearest number")
    void convertsIntegersToFloats() {
        for (final IntegerKind from : IntegerKind.values()) {
            for (final XiniType to : List.of(XiniType.FLOAT, XiniType.DOUBLE)) {
                for (final BigInteger value : bounds(from)) {
                    final String label = value + " " + from + " to " + to.name();
                    final double nearest = to.equals(XiniType.FLOAT) ? value.floatValue() : value.doubleValue();
                    final boolean exact = new BigDecimal(nearest).compareTo(new BigDecimal(value)) == 0;
                    final Object source = value.longValue();
                    assertThat(run("numeric.to", from.type(), to, source)).as(label)
                            .isEqualTo(exact ? Double.toString(nearest) : FAILED);
                    assertThat(run("numeric.try_to", from.type(), to, source)).as(label)
                            .isEqualTo(exact ? Double.toString(nearest) : "None");
                    assertThat(run("numeric.rounding_to", from.type(), to, source)).as(label)
                            .isEqualTo(Double.toString(nearest));
                }
            }
        }
    }

    @Test
    @DisplayName("both floating-point types convert to every integer type around its bounds")
    void convertsFloatsToIntegers() {
        for (final IntegerKind to : IntegerKind.values()) {
            for (final XiniType from : List.of(XiniType.FLOAT, XiniType.DOUBLE)) {
                final boolean single = from.equals(XiniType.FLOAT);
                for (final BigInteger bound : bounds(to)) {
                    final double near = single ? bound.floatValue() : bound.doubleValue();
                    for (final double value : new double[]{near, near + 0.5, near - 0.5,
                            single ? Math.nextUp((float) near) : Math.nextUp(near),
                            single ? Math.nextDown((float) near) : Math.nextDown(near)}) {
                        checkFloatToInteger(from, to, single ? (float) value : value);
                    }
                }
                for (final double value : new double[]{Double.NaN, Double.POSITIVE_INFINITY,
                        Double.NEGATIVE_INFINITY}) {
                    final String label = value + " to " + to;
                    final BigInteger limit = Double.isNaN(value) ? BigInteger.ZERO : value > 0.0 ? max(to) : min(to);
                    assertThat(run("numeric.to", from, to.type(), value)).as(label).isEqualTo(FAILED);
                    assertThat(run("numeric.try_to", from, to.type(), value)).as(label).isEqualTo("None");
                    assertThat(run("numeric.saturating_to", from, to.type(), value)).as(label)
                            .isEqualTo(Long.toString(limit.longValue()));
                }
                assertThat(run("numeric.to", from, to.type(), -0.0)).isEqualTo("0");
            }
        }
    }

    @Test
    @DisplayName("double narrows to float exactly or to the nearest number")
    void convertsBetweenFloats() {
        for (final double value : new double[]{0.0, -0.0, 0.5, 0.1, 16777217.0, Float.MAX_VALUE, 1.0E39,
                Float.MIN_VALUE, Double.MIN_VALUE, Double.POSITIVE_INFINITY, Double.NaN}) {
            final double nearest = (float) value;
            final boolean exact = Double.compare(nearest, value) == 0;
            final String text = Double.toString(nearest);
            assertThat(run("numeric.to", XiniType.DOUBLE, XiniType.FLOAT, value)).isEqualTo(exact ? text : FAILED);
            assertThat(run("numeric.try_to", XiniType.DOUBLE, XiniType.FLOAT, value))
                    .isEqualTo(exact ? text : "None");
            assertThat(run("numeric.rounding_to", XiniType.DOUBLE, XiniType.FLOAT, value)).isEqualTo(text);
            for (final XiniType to : List.of(XiniType.FLOAT, XiniType.DOUBLE)) {
                assertThat(run("numeric.to", XiniType.FLOAT, to, nearest)).isEqualTo(text);
                assertThat(run("numeric.try_to", XiniType.FLOAT, to, nearest)).isEqualTo(text);
                assertThat(run("numeric.rounding_to", XiniType.FLOAT, to, nearest)).isEqualTo(text);
            }
        }
    }

    @Test
    @DisplayName("u32 becomes a character exactly for the Unicode scalar values, and back")
    void convertsCharacters() {
        final XiniType code = IntegerKind.U32.type();
        for (final long point : new long[]{0L, 0x7FL, 0xD7FFL, 0xE000L, 0xFFFFL, 0x10000L, 0x10FFFFL}) {
            assertThat(run("numeric.to", code, XiniType.CHAR, point)).isEqualTo(Long.toString(point));
            assertThat(run("numeric.try_to", code, XiniType.CHAR, point)).isEqualTo(Long.toString(point));
            assertThat(run("char.to", XiniType.CHAR, code, point)).isEqualTo(Long.toString(point));
            assertThat(run("char.try_to", XiniType.CHAR, code, point)).isEqualTo(Long.toString(point));
        }
        for (final long point : new long[]{0xD800L, 0xDFFFL, 0x110000L, 0xFFFFFFFFL}) {
            assertThat(run("numeric.to", code, XiniType.CHAR, point)).isEqualTo(FAILED);
            assertThat(run("numeric.try_to", code, XiniType.CHAR, point)).isEqualTo("None");
        }
    }

    /**
     * Checks the conversions of one finite floating-point number.
     *
     * @param from floating-point type
     * @param to integer type
     * @param value finite number of the type
     */
    private static void checkFloatToInteger(@NotNull final XiniType from, @NotNull final IntegerKind to,
                                            final double value) {
        final String label = value + " " + from.name() + " to " + to;
        final BigDecimal number = new BigDecimal(value);
        final BigInteger whole = number.toBigInteger();
        final boolean exact = number.compareTo(new BigDecimal(whole)) == 0 && fits(to, whole);
        assertThat(run("numeric.to", from, to.type(), value)).as(label)
                .isEqualTo(exact ? Long.toString(whole.longValue()) : FAILED);
        assertThat(run("numeric.try_to", from, to.type(), value)).as(label)
                .isEqualTo(exact ? Long.toString(whole.longValue()) : "None");
        assertThat(run("numeric.saturating_to", from, to.type(), value)).as(label)
                .isEqualTo(Long.toString(whole.max(min(to)).min(max(to)).longValue()));
    }

    /**
     * Runs one conversion.
     *
     * @param name name of the function
     * @param from type of the value
     * @param to type argument
     * @param value value as a composite holds it
     * @return the carrier of the result, {@code None} or the code of the trap
     */
    @NotNull
    private static String run(@NotNull final String name, @NotNull final XiniType from, @NotNull final XiniType to,
                              @NotNull final Object value) {
        try {
            final Object result = TestCall.run(name, new TestCall(List.of(CheckType.of(from)), List.of(value),
                    CheckType.of(to), TestCall.MAX_LENGTH));
            if (result instanceof final XiniVariant optional) {
                return optional.isNone() ? "None" : optional.field(0).toString();
            }
            return result.toString();
        } catch (final XiniTrap trap) {
            return trap.code().id();
        }
    }

    /**
     * Returns the numbers of a type at the bounds of every integer type and where floating-point types get gaps.
     *
     * @param kind integer type
     * @return exact numbers of the type
     */
    @NotNull
    private static List<BigInteger> bounds(@NotNull final IntegerKind kind) {
        final Set<BigInteger> candidates = new TreeSet<>(List.of(BigInteger.ZERO));
        for (final IntegerKind other : IntegerKind.values()) {
            candidates.add(min(other));
            candidates.add(max(other));
        }
        candidates.add(BigInteger.ONE.shiftLeft(24));
        candidates.add(BigInteger.ONE.shiftLeft(53));
        final List<BigInteger> result = new ArrayList<>();
        for (final BigInteger candidate : candidates) {
            for (final BigInteger value : List.of(candidate.subtract(BigInteger.ONE), candidate,
                    candidate.add(BigInteger.ONE))) {
                if (fits(kind, value) && !result.contains(value)) {
                    result.add(value);
                }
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
}
