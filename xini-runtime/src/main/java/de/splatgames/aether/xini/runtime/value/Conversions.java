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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Implements checked, wrapping, rounding and saturating scalar conversions.
 *
 * <p>Checked conversions preserve the exact mathematical value and raise {@code XINI3006} otherwise. Wrapping integer
 * conversions retain low bits. Rounding floating conversions use Java's round-to-nearest, ties-to-even narrowing.
 * Saturating float-to-integer conversions first truncate toward zero and then clamp; NaN becomes zero.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=conversionFamily :
 * final long wrapped = Conversions.wrapToInteger(IntegerKind.I32, 300L, IntegerKind.U8);
 * final long saturated = Conversions.saturateToInteger(IntegerKind.I32, 300L, IntegerKind.U8);
 * final boolean fits = Conversions.fitsInteger(IntegerKind.I32, 300L, IntegerKind.U8);
 * return wrapped + " " + saturated + " " + fits;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Operations are stateless and thread-safe. An execution context is used only to capture a checked-conversion trap.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Conversions {

    /**
     * Exact positive boundary one past {@link Long#MAX_VALUE}.
     */
    private static final double TWO_TO_63 = 0x1p63;

    /**
     * Exact positive boundary one past the unsigned 64-bit range.
     */
    private static final double TWO_TO_64 = 0x1p64;

    /**
     * Prevents construction of the conversion container.
     *
     * @throws AssertionError always
     */
    private Conversions() {
        throw new AssertionError("no instances");
    }

    /**
     * Converts an integer carrier exactly to another integer kind.
     *
     * @param context active context used to capture a failed-conversion trap
     * @param from source kind
     * @param value canonical source carrier
     * @param to target kind
     * @return the exact target carrier
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code value} is not canonical for {@code from}
     * @throws XiniTrap with {@code XINI3006} if the exact value is outside the target range
     */
    public static long toInteger(@NotNull final ExecutionContext context, @NotNull final IntegerKind from,
                                 final long value, @NotNull final IntegerKind to) {
        requireContext(context);
        if (!fitsInteger(from, value, to)) {
            throw failed(context, from.toText(value), to.type().name());
        }
        return value;
    }

    /**
     * Reports whether an integer carrier fits another integer kind exactly.
     *
     * @param from source kind
     * @param value canonical source carrier
     * @param to target kind
     * @return {@code true} when no mathematical value is lost
     * @throws NullPointerException if a kind is {@code null}
     * @throws IllegalArgumentException if {@code value} is not canonical for {@code from}
     */
    public static boolean fitsInteger(@NotNull final IntegerKind from, final long value,
                                      @NotNull final IntegerKind to) {
        requireInteger(from, value);
        Objects.requireNonNull(to, "to");
        if (from == to) {
            return true;
        }
        if (from == IntegerKind.U64 && value < 0L) {
            return false;
        }
        if (to == IntegerKind.U64) {
            return value >= 0L;
        }
        return value >= to.minCarrier() && value <= to.maxCarrier();
    }

    /**
     * Converts an integer carrier by retaining the target width's low bits.
     *
     * @param from source kind
     * @param value canonical source carrier
     * @param to target kind
     * @return the wrapped target carrier
     * @throws NullPointerException if a kind is {@code null}
     * @throws IllegalArgumentException if {@code value} is not canonical for {@code from}
     */
    public static long wrapToInteger(@NotNull final IntegerKind from, final long value,
                                     @NotNull final IntegerKind to) {
        requireInteger(from, value);
        Objects.requireNonNull(to, "to");
        return to.canonical(value);
    }

    /**
     * Converts an integer carrier and clamps an out-of-range value to the nearest target boundary.
     *
     * @param from source kind
     * @param value canonical source carrier
     * @param to target kind
     * @return the identity value or a target boundary
     * @throws NullPointerException if a kind is {@code null}
     * @throws IllegalArgumentException if {@code value} is not canonical for {@code from}
     */
    public static long saturateToInteger(@NotNull final IntegerKind from, final long value,
                                         @NotNull final IntegerKind to) {
        requireInteger(from, value);
        Objects.requireNonNull(to, "to");
        if (from == to || fitsInteger(from, value, to)) {
            return value;
        }
        if (from == IntegerKind.U64 && value < 0L) {
            return to.maxCarrier();
        }
        if (to == IntegerKind.U64) {
            return 0L;
        }
        return value < to.minCarrier() ? to.minCarrier() : to.maxCarrier();
    }

    /**
     * Converts an integer carrier exactly to a floating-point kind.
     *
     * @param context active context used to capture a failed-conversion trap
     * @param from source kind
     * @param value canonical source carrier
     * @param to target kind
     * @return the exact floating-point carrier
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code value} is not canonical for {@code from}
     * @throws XiniTrap with {@code XINI3006} if the target cannot represent the integer exactly
     */
    public static double toFloat(@NotNull final ExecutionContext context, @NotNull final IntegerKind from,
                                 final long value, @NotNull final FloatKind to) {
        requireContext(context);
        if (!fitsFloat(from, value, to)) {
            throw failed(context, from.toText(value), to.type().name());
        }
        return roundToFloat(from, value, to);
    }

    /**
     * Reports whether a floating-point kind represents an integer carrier exactly.
     *
     * @param from source kind
     * @param value canonical source carrier
     * @param to target kind
     * @return {@code true} when the magnitude has no more significant bits than the target
     * @throws NullPointerException if a kind is {@code null}
     * @throws IllegalArgumentException if {@code value} is not canonical for {@code from}
     */
    public static boolean fitsFloat(@NotNull final IntegerKind from, final long value,
                                    @NotNull final FloatKind to) {
        requireInteger(from, value);
        Objects.requireNonNull(to, "to");
        final long magnitude = from == IntegerKind.U64 || value >= 0L ? value : -value;
        final int significantBits = magnitude == 0L ? 0
                : Long.SIZE - Long.numberOfLeadingZeros(magnitude) - Long.numberOfTrailingZeros(magnitude);
        return significantBits <= to.significandBits();
    }

    /**
     * Converts an integer carrier to the nearest floating-point value.
     *
     * @param from source kind
     * @param value canonical source carrier
     * @param to target kind
     * @return the rounded floating-point carrier
     * @throws NullPointerException if a kind is {@code null}
     * @throws IllegalArgumentException if {@code value} is not canonical for {@code from}
     */
    public static double roundToFloat(@NotNull final IntegerKind from, final long value,
                                      @NotNull final FloatKind to) {
        requireInteger(from, value);
        Objects.requireNonNull(to, "to");
        if (from == IntegerKind.U64 && value < 0L) {
            final long halfRounded = (value >>> 1) | (value & 1L);
            return to == FloatKind.F32
                    ? (double) ((float) halfRounded * 2.0f)
                    : (double) halfRounded * 2.0d;
        }
        return to == FloatKind.F32 ? (double) (float) value : (double) value;
    }

    /**
     * Converts a floating-point carrier exactly to an integer kind.
     *
     * @param context active context used to capture a failed-conversion trap
     * @param from source kind
     * @param value canonical source carrier
     * @param to target kind
     * @return the exact integer carrier
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code value} is not canonical for {@code from}
     * @throws XiniTrap with {@code XINI3006} if the value is non-integral, non-finite or outside the target range
     */
    public static long toInteger(@NotNull final ExecutionContext context, @NotNull final FloatKind from,
                                 final double value, @NotNull final IntegerKind to) {
        requireContext(context);
        if (!fitsInteger(from, value, to)) {
            throw failed(context, from.toText(value), to.type().name());
        }
        return floatingToCarrier(value, to);
    }

    /**
     * Reports whether a floating-point carrier is an exactly representable target integer.
     *
     * @param from source kind
     * @param value canonical source carrier
     * @param to target kind
     * @return {@code true} for finite integral values in the target range
     * @throws NullPointerException if a kind is {@code null}
     * @throws IllegalArgumentException if {@code value} is not canonical for {@code from}
     */
    public static boolean fitsInteger(@NotNull final FloatKind from, final double value,
                                      @NotNull final IntegerKind to) {
        requireFloat(from, value);
        Objects.requireNonNull(to, "to");
        if (!Double.isFinite(value) || StrictMath.floor(value) != value) {
            return false;
        }
        if (to == IntegerKind.I64) {
            return value >= -TWO_TO_63 && value < TWO_TO_63;
        }
        if (to == IntegerKind.U64) {
            return value >= 0.0d && value < TWO_TO_64;
        }
        return value >= (double) to.minCarrier() && value <= (double) to.maxCarrier();
    }

    /**
     * Truncates a floating-point carrier toward zero and clamps it to an integer kind.
     *
     * <p>NaN converts to zero, positive infinity to the maximum and negative infinity to the minimum.
     *
     * @param from source kind
     * @param value canonical source carrier
     * @param to target kind
     * @return the truncated and saturated integer carrier
     * @throws NullPointerException if a kind is {@code null}
     * @throws IllegalArgumentException if {@code value} is not canonical for {@code from}
     */
    public static long saturateToInteger(@NotNull final FloatKind from, final double value,
                                         @NotNull final IntegerKind to) {
        requireFloat(from, value);
        Objects.requireNonNull(to, "to");
        if (Double.isNaN(value)) {
            return 0L;
        }
        if (to == IntegerKind.U64) {
            if (value <= 0.0d) {
                return 0L;
            }
            if (value >= TWO_TO_64) {
                return -1L;
            }
            return floatingToCarrier(value, to);
        }
        final double minimum = (double) to.minCarrier();
        final double upperExclusive = to == IntegerKind.I64 ? TWO_TO_63 : (double) to.maxCarrier() + 1.0d;
        if (value <= minimum) {
            return to.minCarrier();
        }
        if (value >= upperExclusive) {
            return to.maxCarrier();
        }
        return (long) value;
    }

    /**
     * Converts a floating-point carrier exactly to another floating-point kind.
     *
     * @param context active context used to capture a failed-conversion trap
     * @param from source kind
     * @param value canonical source carrier
     * @param to target kind
     * @return the exact target carrier
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code value} is not canonical for {@code from}
     * @throws XiniTrap with {@code XINI3006} if narrowing would round a finite value
     */
    public static double toFloat(@NotNull final ExecutionContext context, @NotNull final FloatKind from,
                                 final double value, @NotNull final FloatKind to) {
        requireContext(context);
        if (!fitsFloat(from, value, to)) {
            throw failed(context, from.toText(value), to.type().name());
        }
        return roundToFloat(from, value, to);
    }

    /**
     * Reports whether one floating-point carrier converts exactly to another width.
     *
     * @param from source kind
     * @param value canonical source carrier
     * @param to target kind
     * @return {@code true} for widening, equal widths, NaNs, infinities and exact narrowing
     * @throws NullPointerException if a kind is {@code null}
     * @throws IllegalArgumentException if {@code value} is not canonical for {@code from}
     */
    public static boolean fitsFloat(@NotNull final FloatKind from, final double value,
                                    @NotNull final FloatKind to) {
        requireFloat(from, value);
        Objects.requireNonNull(to, "to");
        return from == to || to == FloatKind.F64 || Double.isNaN(value) || Double.isInfinite(value)
                || (double) (float) value == value;
    }

    /**
     * Narrows or widens a floating-point carrier with Java's width conversion.
     *
     * @param from source kind
     * @param value canonical source carrier
     * @param to target kind
     * @return the rounded target carrier
     * @throws NullPointerException if a kind is {@code null}
     * @throws IllegalArgumentException if {@code value} is not canonical for {@code from}
     */
    public static double roundToFloat(@NotNull final FloatKind from, final double value,
                                      @NotNull final FloatKind to) {
        requireFloat(from, value);
        Objects.requireNonNull(to, "to");
        return to.round(value);
    }

    /**
     * Converts a canonical unsigned 32-bit carrier to a Unicode scalar value.
     *
     * @param context active context used to capture a failed-conversion trap
     * @param u32 canonical unsigned 32-bit carrier
     * @return the unchanged scalar-value carrier
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws IllegalArgumentException if {@code u32} is not a canonical unsigned 32-bit carrier
     * @throws XiniTrap with {@code XINI3006} if {@code u32} is not a Unicode scalar value
     */
    public static long toChar(@NotNull final ExecutionContext context, final long u32) {
        requireContext(context);
        if (!fitsChar(u32)) {
            throw failed(context, IntegerKind.U32.toText(u32), "char");
        }
        return u32;
    }

    /**
     * Reports whether an unsigned 32-bit carrier is a Unicode scalar value.
     *
     * @param u32 canonical unsigned 32-bit carrier
     * @return {@code true} outside the surrogate range and at most {@code U+10FFFF}
     * @throws IllegalArgumentException if {@code u32} is not a canonical unsigned 32-bit carrier
     */
    public static boolean fitsChar(final long u32) {
        requireInteger(IntegerKind.U32, u32);
        return u32 <= Character.MAX_CODE_POINT
                && (u32 < Character.MIN_SURROGATE || u32 > Character.MAX_SURROGATE);
    }

    /**
     * Converts a Unicode scalar value to its unsigned 32-bit carrier.
     *
     * @param codePoint Unicode scalar value
     * @return the unchanged unsigned 32-bit carrier
     * @throws IllegalArgumentException if {@code codePoint} is not a Unicode scalar value
     */
    public static long fromChar(final long codePoint) {
        if (codePoint < 0L || codePoint > Character.MAX_CODE_POINT
                || (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE)) {
            throw new IllegalArgumentException("codePoint is not a Unicode scalar value");
        }
        return codePoint;
    }

    /**
     * Validates an integer source carrier.
     *
     * @param kind source kind
     * @param value source carrier
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if the carrier is not canonical
     */
    private static void requireInteger(@NotNull final IntegerKind kind, final long value) {
        Objects.requireNonNull(kind, "kind");
        if (!kind.isCanonical(value)) {
            throw new IllegalArgumentException("value is not a canonical carrier for " + kind.type().name());
        }
    }

    /**
     * Validates a floating-point source carrier.
     *
     * @param kind source kind
     * @param value source carrier
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if the carrier is not canonical
     */
    private static void requireFloat(@NotNull final FloatKind kind, final double value) {
        Objects.requireNonNull(kind, "kind");
        if (!kind.isCanonical(value)) {
            throw new IllegalArgumentException("value is not a canonical carrier for " + kind.type().name());
        }
    }

    /**
     * Validates an execution context.
     *
     * @param context context to validate
     * @throws NullPointerException if {@code context} is {@code null}
     */
    private static void requireContext(@NotNull final ExecutionContext context) {
        Objects.requireNonNull(context, "context");
    }

    /**
     * Converts an in-range floating-point value to its target carrier.
     *
     * @param value finite or already clamped value
     * @param to target kind
     * @return target carrier
     */
    private static long floatingToCarrier(final double value, @NotNull final IntegerKind to) {
        if (to == IntegerKind.U64 && value >= TWO_TO_63) {
            return ((long) (value - TWO_TO_63)) | Long.MIN_VALUE;
        }
        return (long) value;
    }

    /**
     * Builds a checked-conversion trap.
     *
     * @param context active context
     * @param value canonical source text
     * @param type target type name
     * @return a new conversion trap
     */
    @NotNull
    private static XiniTrap failed(@NotNull final ExecutionContext context, @NotNull final String value,
                                   @NotNull final String type) {
        return XiniTrap.of(context, XiniRuntimeCodes.CONVERSION_FAILED,
                Arg.code("value", value), Arg.type("type", type));
    }
}
