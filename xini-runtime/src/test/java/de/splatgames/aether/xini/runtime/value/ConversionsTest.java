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

package de.splatgames.aether.xini.runtime.value;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact, wrapping, rounding and saturating scalar conversions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConversionsTest {

    @Test
    @DisplayName("integer conversions distinguish exact wrapping and saturating families")
    void convertsIntegers() {
        final ExecutionContext context = ExecutionContext.create();
        final XiniTrap failed = trap(() -> Conversions.toInteger(
                context, IntegerKind.I32, 300L, IntegerKind.U8));

        assertAll(
                () -> assertThat(failed.code()).isSameAs(XiniRuntimeCodes.CONVERSION_FAILED),
                () -> assertThat(failed.trapMessage().toPlainString()).isEqualTo("`300` cannot be converted to `u8`"),
                () -> assertThat(Conversions.fitsInteger(IntegerKind.I32, 300L, IntegerKind.U8)).isFalse(),
                () -> assertThat(Conversions.wrapToInteger(IntegerKind.I32, 300L, IntegerKind.U8)).isEqualTo(44L),
                () -> assertThat(Conversions.saturateToInteger(IntegerKind.I32, 300L, IntegerKind.U8))
                        .isEqualTo(255L),
                () -> assertThat(Conversions.fitsInteger(IntegerKind.I32, -1L, IntegerKind.U64)).isFalse(),
                () -> assertThat(Conversions.wrapToInteger(IntegerKind.I32, -1L, IntegerKind.U64)).isEqualTo(-1L),
                () -> assertThat(Conversions.saturateToInteger(IntegerKind.I32, -1L, IntegerKind.U64)).isZero(),
                () -> assertThat(Conversions.saturateToInteger(IntegerKind.U64, -1L, IntegerKind.I64))
                        .isEqualTo(Long.MAX_VALUE));
    }

    @Test
    @DisplayName("integer to float exactness counts significant bits rather than using a long round trip")
    void convertsIntegersToFloats() {
        final ExecutionContext context = ExecutionContext.create();
        final long doubleGap = 9_007_199_254_740_993L;
        final long floatDoubleRoundingCase = (1L << 62) + (1L << 38) + 1L;

        assertAll(
                () -> assertThat(Conversions.fitsFloat(IntegerKind.I64, doubleGap, FloatKind.F64)).isFalse(),
                () -> assertThat(trap(() -> Conversions.toFloat(
                        context, IntegerKind.I64, doubleGap, FloatKind.F64)).code())
                        .isSameAs(XiniRuntimeCodes.CONVERSION_FAILED),
                () -> assertThat(Conversions.roundToFloat(IntegerKind.I64, doubleGap, FloatKind.F64))
                        .isEqualTo(9.007199254740992E15),
                () -> assertThat(Conversions.fitsFloat(IntegerKind.I64, Long.MAX_VALUE, FloatKind.F64)).isFalse(),
                () -> assertThat(Conversions.fitsFloat(IntegerKind.I64, Long.MIN_VALUE, FloatKind.F64)).isTrue(),
                () -> assertThat(Conversions.fitsFloat(IntegerKind.U64, Long.MIN_VALUE, FloatKind.F64)).isTrue(),
                () -> assertThat(Conversions.fitsFloat(IntegerKind.U64, -1L, FloatKind.F64)).isFalse(),
                () -> assertThat(Conversions.roundToFloat(IntegerKind.U64, -1L, FloatKind.F64))
                        .isEqualTo(1.8446744073709552E19),
                () -> assertThat(Float.floatToIntBits((float) Conversions.roundToFloat(
                        IntegerKind.I64, floatDoubleRoundingCase, FloatKind.F32))).isEqualTo(0x5E80_0001));
    }

    @Test
    @DisplayName("float to integer checks integrality and saturates after truncating toward zero")
    void convertsFloatsToIntegers() {
        final ExecutionContext context = ExecutionContext.create();
        final XiniTrap fractional = trap(() -> Conversions.toInteger(
                context, FloatKind.F64, 2.5d, IntegerKind.I32));

        assertAll(
                () -> assertThat(fractional.trapMessage().toPlainString())
                        .isEqualTo("`2.5` cannot be converted to `int`"),
                () -> assertThat(trap(() -> Conversions.toInteger(
                        context, FloatKind.F64, Double.NaN, IntegerKind.I32)).trapMessage().toPlainString())
                        .isEqualTo("`NaN` cannot be converted to `int`"),
                () -> assertThat(Conversions.saturateToInteger(FloatKind.F64, Double.NaN, IntegerKind.I32)).isZero(),
                () -> assertThat(Conversions.saturateToInteger(
                        FloatKind.F64, Double.POSITIVE_INFINITY, IntegerKind.I32)).isEqualTo(Integer.MAX_VALUE),
                () -> assertThat(Conversions.saturateToInteger(
                        FloatKind.F64, Double.NEGATIVE_INFINITY, IntegerKind.I32)).isEqualTo(Integer.MIN_VALUE),
                () -> assertThat(Conversions.fitsInteger(FloatKind.F64, 0x1p63, IntegerKind.I64)).isFalse(),
                () -> assertThat(Conversions.saturateToInteger(FloatKind.F64, 0x1p63, IntegerKind.I64))
                        .isEqualTo(Long.MAX_VALUE),
                () -> assertThat(Conversions.toInteger(context, FloatKind.F64, 0x1p63, IntegerKind.U64))
                        .isEqualTo(Long.MIN_VALUE),
                () -> assertThat(Conversions.toInteger(
                        context, FloatKind.F64, Math.nextDown(0x1p64), IntegerKind.U64))
                        .isEqualTo(-2_048L),
                () -> assertThat(trap(() -> Conversions.toInteger(
                        context, FloatKind.F64, 0x1p64, IntegerKind.U64)).code())
                        .isSameAs(XiniRuntimeCodes.CONVERSION_FAILED),
                () -> assertThat(Conversions.toInteger(context, FloatKind.F64, -0.0d, IntegerKind.U8)).isZero(),
                () -> assertThat(trap(() -> Conversions.toInteger(
                        context, FloatKind.F64, -0.5d, IntegerKind.U8)).code())
                        .isSameAs(XiniRuntimeCodes.CONVERSION_FAILED),
                () -> assertThat(Conversions.saturateToInteger(FloatKind.F64, -0.5d, IntegerKind.U8)).isZero(),
                () -> assertThat(Conversions.saturateToInteger(FloatKind.F64, 255.9d, IntegerKind.U8))
                        .isEqualTo(255L),
                () -> assertThat(trap(() -> Conversions.toInteger(
                        context, FloatKind.F64, 256.0d, IntegerKind.U8)).code())
                        .isSameAs(XiniRuntimeCodes.CONVERSION_FAILED),
                () -> assertThat(Conversions.saturateToInteger(FloatKind.F64, 256.0d, IntegerKind.U8))
                        .isEqualTo(255L),
                () -> assertThat(Conversions.saturateToInteger(FloatKind.F64, -129.5d, IntegerKind.I8))
                        .isEqualTo(-128L));
    }

    @Test
    @DisplayName("float width conversion accepts special values and checks finite narrowing")
    void convertsFloatWidths() {
        final ExecutionContext context = ExecutionContext.create();

        assertAll(
                () -> assertThat(Conversions.fitsFloat(FloatKind.F64, Double.NaN, FloatKind.F32)).isTrue(),
                () -> assertThat(Conversions.fitsFloat(FloatKind.F64, Double.POSITIVE_INFINITY, FloatKind.F32))
                        .isTrue(),
                () -> assertThat(Conversions.fitsFloat(FloatKind.F64, 0.1d, FloatKind.F32)).isFalse(),
                () -> assertThat(Conversions.roundToFloat(FloatKind.F64, 0.1d, FloatKind.F32))
                        .isEqualTo(0.10000000149011612d),
                () -> assertThat(Conversions.roundToFloat(FloatKind.F64, 1e300d, FloatKind.F32)).isInfinite(),
                () -> assertThat(trap(() -> Conversions.toFloat(
                        context, FloatKind.F64, 1e300d, FloatKind.F32)).code())
                        .isSameAs(XiniRuntimeCodes.CONVERSION_FAILED),
                () -> assertThat(Conversions.fitsFloat(FloatKind.F32, (double) 0.1f, FloatKind.F64)).isTrue());
    }

    @Test
    @DisplayName("seeded integer to float conversions agree with an exact BigDecimal oracle")
    void matchesBigDecimalOracle() {
        final Random random = new Random(0xC0A7_E251L);
        final ExecutionContext context = ExecutionContext.create();
        for (final IntegerKind from : IntegerKind.values()) {
            for (final FloatKind to : FloatKind.values()) {
                for (int sample = 0; sample < 100_000; sample++) {
                    final long carrier = randomCarrier(from, random, sample);
                    final BigDecimal exact = new BigDecimal(from.toBigInteger(carrier));
                    final double rounded = to == FloatKind.F32
                            ? (double) exact.floatValue() : exact.doubleValue();
                    final BigDecimal represented = new BigDecimal(rounded);
                    final boolean fits = exact.compareTo(represented) == 0;
                    assertThat(Conversions.fitsFloat(from, carrier, to))
                            .as(from + " to " + to + " fits sample " + sample)
                            .isEqualTo(fits);
                    if (to == FloatKind.F32) {
                        assertThat(Float.floatToIntBits((float) Conversions.roundToFloat(from, carrier, to)))
                                .as(from + " to " + to + " round sample " + sample)
                                .isEqualTo(Float.floatToIntBits((float) rounded));
                    } else {
                        assertThat(Double.doubleToLongBits(Conversions.roundToFloat(from, carrier, to)))
                                .as(from + " to " + to + " round sample " + sample)
                                .isEqualTo(Double.doubleToLongBits(rounded));
                    }
                    if (fits) {
                        assertThat(Conversions.toFloat(context, from, carrier, to))
                                .as(from + " to " + to + " checked sample " + sample)
                                .isEqualTo(rounded);
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("seeded integer width conversions agree with a BigInteger oracle")
    void matchesIntegerWidthOracle() {
        final Random random = new Random(0x1A73_9E21L);
        final ExecutionContext context = ExecutionContext.create();
        for (final IntegerKind from : IntegerKind.values()) {
            for (final IntegerKind to : IntegerKind.values()) {
                for (int sample = 0; sample < 100_000; sample++) {
                    final long carrier = randomCarrier(from, random, sample);
                    final BigInteger exact = from.toBigInteger(carrier);
                    final boolean fits = inRange(exact, to);
                    final long wrapped = wrappedCarrier(exact, to);
                    final long saturated = saturatedCarrier(exact, to);
                    final String description = from + " to " + to + " sample " + sample;
                    assertThat(Conversions.fitsInteger(from, carrier, to))
                            .as(description + " fits")
                            .isEqualTo(fits);
                    assertThat(Conversions.wrapToInteger(from, carrier, to))
                            .as(description + " wraps")
                            .isEqualTo(wrapped);
                    assertThat(Conversions.saturateToInteger(from, carrier, to))
                            .as(description + " saturates")
                            .isEqualTo(saturated);
                    if (fits) {
                        assertThat(Conversions.toInteger(context, from, carrier, to))
                                .as(description + " converts")
                                .isEqualTo(carrierFor(to, exact));
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("seeded float to integer conversions agree with a BigDecimal oracle")
    void matchesFloatToIntegerBigDecimalOracle() {
        final Random random = new Random(0xF10A_7E21L);
        final ExecutionContext context = ExecutionContext.create();
        for (final FloatKind from : FloatKind.values()) {
            for (final IntegerKind to : IntegerKind.values()) {
                for (int sample = 0; sample < 100_000; sample++) {
                    final double carrier = randomFloatCarrier(from, random, sample);
                    assertFloatToIntegerOracle(context, from, carrier, to, sample);
                }
            }
        }
    }

    @Test
    @DisplayName("seeded float width conversions agree with a BigDecimal oracle")
    void matchesFloatWidthBigDecimalOracle() {
        final Random random = new Random(0xF10A_7E22L);
        final ExecutionContext context = ExecutionContext.create();
        for (final FloatKind from : FloatKind.values()) {
            for (final FloatKind to : FloatKind.values()) {
                for (int sample = 0; sample < 100_000; sample++) {
                    final double carrier = randomFloatCarrier(from, random, sample);
                    final double rounded = to == FloatKind.F32 ? (double) (float) carrier : carrier;
                    final boolean fits = floatFitsExactly(from, carrier, to, rounded);
                    final String description = from + " to " + to + " sample " + sample;
                    assertThat(Conversions.fitsFloat(from, carrier, to))
                            .as(description + " fits")
                            .isEqualTo(fits);
                    assertThat(Double.doubleToLongBits(Conversions.roundToFloat(from, carrier, to)))
                            .as(description + " rounds")
                            .isEqualTo(Double.doubleToLongBits(rounded));
                    if (fits) {
                        assertThat(Double.doubleToLongBits(Conversions.toFloat(context, from, carrier, to)))
                                .as(description + " converts")
                                .isEqualTo(Double.doubleToLongBits(rounded));
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("character conversion accepts exactly Unicode scalar values")
    void convertsCharacters() {
        final ExecutionContext context = ExecutionContext.create();

        assertAll(
                () -> assertThat(Conversions.toChar(context, 65L)).isEqualTo(65L),
                () -> assertThat(Conversions.toChar(context, 0x1F600L)).isEqualTo(0x1F600L),
                () -> assertThat(trap(() -> Conversions.toChar(context, 0xD800L))
                        .trapMessage().toPlainString()).isEqualTo("`55296` cannot be converted to `char`"),
                () -> assertThat(trap(() -> Conversions.toChar(context, 0x110000L)).code())
                        .isSameAs(XiniRuntimeCodes.CONVERSION_FAILED),
                () -> assertThat(Conversions.fromChar(0x1F600L)).isEqualTo(0x1F600L),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Conversions.fromChar(0xD800L)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Conversions.toChar(context, -1L)),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        Conversions.toChar(context, 0x1_0000_0000L)));
    }

    /**
     * Returns a deterministic mixture of width boundaries and random canonical carriers.
     *
     * @param kind source integer kind
     * @param random seeded random source
     * @param sample sample index
     * @return canonical source carrier
     */
    private static long randomCarrier(@NotNull final IntegerKind kind, @NotNull final Random random,
                                      final int sample) {
        if ((sample & 1) != 0) {
            return kind.canonical(random.nextLong());
        }
        return switch (Math.floorMod(sample / 2, 7)) {
            case 0 -> kind.minCarrier();
            case 1 -> kind.minCarrier() + 1L;
            case 2 -> kind.isCanonical(-1L) ? -1L : kind.minCarrier();
            case 3 -> 0L;
            case 4 -> 1L;
            case 5 -> kind.maxCarrier() - 1L;
            default -> kind.maxCarrier();
        };
    }

    /**
     * Returns a deterministic mixture of special, boundary and random float carriers.
     *
     * @param kind source floating-point kind
     * @param random seeded random source
     * @param sample sample index
     * @return canonical source carrier
     */
    private static double randomFloatCarrier(@NotNull final FloatKind kind, @NotNull final Random random,
                                             final int sample) {
        if ((sample & 1) != 0) {
            return kind == FloatKind.F32
                    ? (double) Float.intBitsToFloat(random.nextInt())
                    : Double.longBitsToDouble(random.nextLong());
        }
        final double boundary = switch (Math.floorMod(sample / 2, 12)) {
            case 0 -> Double.NaN;
            case 1 -> Double.POSITIVE_INFINITY;
            case 2 -> Double.NEGATIVE_INFINITY;
            case 3 -> -0.0d;
            case 4 -> -0x1p63;
            case 5 -> Math.nextDown(0x1p63);
            case 6 -> 0x1p63;
            case 7 -> Math.nextDown(0x1p64);
            case 8 -> 0x1p64;
            case 9 -> Double.MIN_VALUE;
            case 10 -> -Double.MIN_VALUE;
            default -> Double.MAX_VALUE;
        };
        return kind.round(boundary);
    }

    /**
     * Verifies one float-to-integer conversion family against exact decimal arithmetic.
     *
     * @param context active checked-conversion context
     * @param from source floating-point kind
     * @param carrier canonical source carrier
     * @param to target integer kind
     * @param sample sample index for failure descriptions
     */
    private static void assertFloatToIntegerOracle(@NotNull final ExecutionContext context,
                                                   @NotNull final FloatKind from, final double carrier,
                                                   @NotNull final IntegerKind to, final int sample) {
        final boolean finite = Double.isFinite(carrier);
        final BigDecimal exact = finite ? new BigDecimal(carrier) : BigDecimal.ZERO;
        final BigInteger truncated = exact.toBigInteger();
        final boolean integral = finite && exact.compareTo(new BigDecimal(truncated)) == 0;
        final boolean fits = integral && inRange(truncated, to);
        final long saturated = saturatedFloatCarrier(carrier, truncated, to);
        final String description = from + " to " + to + " sample " + sample;
        assertThat(Conversions.fitsInteger(from, carrier, to))
                .as(description + " fits")
                .isEqualTo(fits);
        assertThat(Conversions.saturateToInteger(from, carrier, to))
                .as(description + " saturates")
                .isEqualTo(saturated);
        if (fits) {
            assertThat(Conversions.toInteger(context, from, carrier, to))
                    .as(description + " converts")
                    .isEqualTo(carrierFor(to, truncated));
        }
    }

    /**
     * Reports whether one float carrier is exactly representable by its target kind.
     *
     * @param from source floating-point kind
     * @param carrier canonical source carrier
     * @param to target floating-point kind
     * @param rounded target-width rounded carrier
     * @return whether the conversion preserves the exact value
     */
    private static boolean floatFitsExactly(@NotNull final FloatKind from, final double carrier,
                                            @NotNull final FloatKind to, final double rounded) {
        if (from == to || to == FloatKind.F64 || Double.isNaN(carrier) || Double.isInfinite(carrier)) {
            return true;
        }
        return Double.isFinite(rounded)
                && new BigDecimal(carrier).compareTo(new BigDecimal(rounded)) == 0;
    }

    /**
     * Reports whether an exact integer lies within one target kind's mathematical range.
     *
     * @param value exact integer
     * @param kind target kind
     * @return whether the target represents the integer exactly
     */
    private static boolean inRange(@NotNull final BigInteger value, @NotNull final IntegerKind kind) {
        return value.compareTo(kind.toBigInteger(kind.minCarrier())) >= 0
                && value.compareTo(kind.toBigInteger(kind.maxCarrier())) <= 0;
    }

    /**
     * Returns the target carrier for an exact in-range integer.
     *
     * @param kind target kind
     * @param value exact in-range mathematical value
     * @return canonical target carrier
     */
    private static long carrierFor(@NotNull final IntegerKind kind, @NotNull final BigInteger value) {
        return kind.canonical(value.longValue());
    }

    /**
     * Returns a wrapped target carrier using an exact mathematical value.
     *
     * @param value exact source value
     * @param kind target kind
     * @return target-width low-bit representation
     */
    private static long wrappedCarrier(@NotNull final BigInteger value, @NotNull final IntegerKind kind) {
        final BigInteger modulus = BigInteger.ONE.shiftLeft(kind.bits());
        BigInteger wrapped = value.mod(modulus);
        if (kind.isSigned() && wrapped.testBit(kind.bits() - 1)) {
            wrapped = wrapped.subtract(modulus);
        }
        return carrierFor(kind, wrapped);
    }

    /**
     * Returns a saturated target carrier using an exact mathematical value.
     *
     * @param value exact source value
     * @param kind target kind
     * @return nearest in-range target carrier
     */
    private static long saturatedCarrier(@NotNull final BigInteger value, @NotNull final IntegerKind kind) {
        return carrierFor(kind, clamp(value, kind));
    }

    /**
     * Returns the saturated target carrier for a float after truncating toward zero.
     *
     * @param carrier source floating-point carrier
     * @param truncated finite carrier truncated toward zero
     * @param kind target kind
     * @return nearest in-range target carrier
     */
    private static long saturatedFloatCarrier(final double carrier, @NotNull final BigInteger truncated,
                                              @NotNull final IntegerKind kind) {
        if (Double.isNaN(carrier)) {
            return 0L;
        }
        if (carrier == Double.POSITIVE_INFINITY) {
            return kind.maxCarrier();
        }
        if (carrier == Double.NEGATIVE_INFINITY) {
            return kind.minCarrier();
        }
        return carrierFor(kind, clamp(truncated, kind));
    }

    /**
     * Clamps one exact integer to a target kind's mathematical range.
     *
     * @param value exact integer
     * @param kind target kind
     * @return value limited to the target range
     */
    @NotNull
    private static BigInteger clamp(@NotNull final BigInteger value, @NotNull final IntegerKind kind) {
        final BigInteger minimum = kind.toBigInteger(kind.minCarrier());
        final BigInteger maximum = kind.toBigInteger(kind.maxCarrier());
        if (value.compareTo(minimum) < 0) {
            return minimum;
        }
        return value.compareTo(maximum) > 0 ? maximum : value;
    }

    /**
     * Executes an operation expected to raise a conversion trap.
     *
     * @param operation operation to execute
     * @return captured trap
     */
    @NotNull
    private static XiniTrap trap(@NotNull final Runnable operation) {
        return catchThrowableOfType(XiniTrap.class, operation::run);
    }
}
