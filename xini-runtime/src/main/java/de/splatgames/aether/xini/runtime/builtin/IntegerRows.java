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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.runtime.value.Conversions;
import de.splatgames.aether.xini.runtime.value.IntegerKind;
import de.splatgames.aether.xini.runtime.value.IntegerType;
import de.splatgames.aether.xini.runtime.value.Integers;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Implements the methods of the eight sized integer types.
 *
 * <p>Values are canonical carriers: signed and short unsigned types hold the number itself, {@code u64} holds its 64
 * bits. The bit methods work on the width of the type, never on the width of the carrier.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IntegerRows {

    /**
     * Cost of a power that traps.
     */
    @NotNull
    private static final BuiltinCost POWER = new BuiltinCost(
            BuiltinCost.Steps.EXPONENT_BITS, BuiltinCost.Allocation.NONE);

    /**
     * Cost of a power that returns an optional value.
     */
    @NotNull
    private static final BuiltinCost CHECKED_POWER = new BuiltinCost(
            BuiltinCost.Steps.EXPONENT_BITS, BuiltinCost.Allocation.COMPOSITE);

    /**
     * Cost of a conversion to a string.
     */
    @NotNull
    private static final BuiltinCost TEXT = new BuiltinCost(
            BuiltinCost.Steps.CONSTANT, BuiltinCost.Allocation.STRING);

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private IntegerRows() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the functions on integers.
     *
     * @return immutable function rows
     */
    @NotNull
    static List<BuiltinFunction> rows() {
        return List.of(
                unary("integer.abs", (context, type, value) -> {
                    if (!type.isSigned() || value >= 0L) {
                        return value;
                    }
                    if (!Integers.negateFits(type, value)) {
                        throw Integers.overflow(context, type, "abs");
                    }
                    return -value;
                }),
                unary("integer.signum", (context, type, value) ->
                        type.isSigned() ? Long.signum(value) : value == 0L ? 0L : 1L),
                unary("integer.swap_bytes", (context, type, value) ->
                        type.kind().canonical(Long.reverseBytes(value) >>> Long.SIZE - type.kind().bits())),
                new BuiltinFunction("integer.pow", POWER, (call, cost) -> {
                    final IntegerType type = type(call);
                    return Shapes.longsToLong(call, cost, (context, base, exponent) -> {
                        if (!powerFits(type, base, exponent)) {
                            throw Integers.overflow(context, type, "pow");
                        }
                        return power(type, base, exponent);
                    });
                }),
                binary("integer.div_floor", (context, type, left, right) -> {
                    if (right == 0L) {
                        throw Integers.divisionByZero(context);
                    }
                    if (!Integers.divideFits(type, left, right)) {
                        throw Integers.overflow(context, type, "div_floor");
                    }
                    return type.isSigned() ? Math.floorDiv(left, right) : Long.divideUnsigned(left, right);
                }),
                binary("integer.rem_floor", (context, type, left, right) -> {
                    if (right == 0L) {
                        throw Integers.divisionByZero(context);
                    }
                    return type.isSigned() ? Math.floorMod(left, right) : Long.remainderUnsigned(left, right);
                }),
                checked("integer.checked_add", (context, type, left, right) ->
                        Integers.addFits(type, left, right) ? type.kind().canonical(left + right) : null),
                checked("integer.checked_sub", (context, type, left, right) ->
                        Integers.subtractFits(type, left, right) ? type.kind().canonical(left - right) : null),
                checked("integer.checked_mul", (context, type, left, right) ->
                        Integers.multiplyFits(type, left, right) ? type.kind().canonical(left * right) : null),
                checked("integer.checked_div", (context, type, left, right) ->
                        Integers.divideFits(type, left, right) ? Integers.divide(context, type, left, right) : null),
                checked("integer.checked_rem", (context, type, left, right) ->
                        Integers.remainderFits(type, left, right)
                                ? Integers.remainder(context, type, left, right) : null),
                new BuiltinFunction("integer.checked_neg", Shapes.OPTIONAL, (call, cost) -> {
                    final IntegerType type = type(call);
                    // the negative of an unsigned number is in range for 0 only
                    return Shapes.longToOptional(call, cost, (context, value) -> {
                        final boolean fits = type.isSigned() ? Integers.negateFits(type, value) : value == 0L;
                        return fits ? -value : null;
                    });
                }),
                checked("integer.checked_shl", (context, type, value, count) ->
                        Integers.shiftFits(type.kind(), IntegerKind.U32, count)
                                ? Integers.shiftLeft(context, type.kind(), value, IntegerKind.U32, count) : null),
                checked("integer.checked_shr", (context, type, value, count) ->
                        Integers.shiftFits(type.kind(), IntegerKind.U32, count)
                                ? Integers.shiftRight(context, type.kind(), value, IntegerKind.U32, count) : null),
                new BuiltinFunction("integer.checked_pow", CHECKED_POWER, (call, cost) -> {
                    final IntegerType type = type(call);
                    return Shapes.longsToOptional(call, cost, (context, base, exponent) ->
                            powerFits(type, base, exponent) ? power(type, base, exponent) : null);
                }),
                unary("integer.count_ones", (context, type, value) -> Long.bitCount(bits(type, value))),
                unary("integer.count_zeros", (context, type, value) ->
                        type.kind().bits() - Long.bitCount(bits(type, value))),
                unary("integer.leading_zeros", (context, type, value) ->
                        Long.numberOfLeadingZeros(bits(type, value)) - (Long.SIZE - type.kind().bits())),
                unary("integer.trailing_zeros", (context, type, value) ->
                        Math.min(type.kind().bits(), Long.numberOfTrailingZeros(value))),
                binary("integer.rotate_left", (context, type, value, count) ->
                        rotateLeft(type, value, (int) (count % type.kind().bits()))),
                binary("integer.rotate_right", (context, type, value, count) ->
                        rotateLeft(type, value, type.kind().bits() - (int) (count % type.kind().bits()))),
                new BuiltinFunction("integer.to_string_radix", TEXT, (call, cost) -> {
                    final IntegerType type = type(call);
                    return Shapes.longsToText(call, cost, (context, value, radix) -> {
                        if (radix < Character.MIN_RADIX || radix > Character.MAX_RADIX) {
                            throw Shapes.failure(context, "the radix " + radix + " is not in 2 ..= 36");
                        }
                        // at most 64 digits and a sign, whatever the value
                        return type.isSigned() ? Long.toString(value, (int) radix)
                                : Long.toUnsignedString(value, (int) radix);
                    });
                }),
                new BuiltinFunction("integer.wrapping_to", Shapes.CONSTANT, (call, cost) -> {
                    final IntegerKind from = type(call).kind();
                    final IntegerKind to = ConversionRows.integer(Shapes.target(call));
                    return Shapes.longToLong(call, cost, (context, value) ->
                            Conversions.wrapToInteger(from, value, to));
                }));
    }

    /**
     * Returns the type of the receiver.
     *
     * @param call call site
     * @return arithmetic domain of the receiver
     */
    @NotNull
    private static IntegerType type(@NotNull final BuiltinCall call) {
        return IntegerType.of(ConversionRows.integer(Shapes.atom(call, 0)));
    }

    /**
     * Creates the row of a method without arguments.
     *
     * @param name name of the function
     * @param operation work of the method
     * @return function row
     */
    @NotNull
    private static BuiltinFunction unary(@NotNull final String name, @NotNull final Unary operation) {
        return new BuiltinFunction(name, Shapes.CONSTANT, (call, cost) -> {
            final IntegerType type = type(call);
            return Shapes.longToLong(call, cost, (context, value) -> operation.apply(context, type, value));
        });
    }

    /**
     * Creates the row of a method with one argument.
     *
     * @param name name of the function
     * @param operation work of the method
     * @return function row
     */
    @NotNull
    private static BuiltinFunction binary(@NotNull final String name, @NotNull final Binary operation) {
        return new BuiltinFunction(name, Shapes.CONSTANT, (call, cost) -> {
            final IntegerType type = type(call);
            return Shapes.longsToLong(call, cost, (context, left, right) ->
                    operation.apply(context, type, left, right));
        });
    }

    /**
     * Creates the row of a method with one argument and an optional result.
     *
     * @param name name of the function
     * @param operation work of the method
     * @return function row
     */
    @NotNull
    private static BuiltinFunction checked(@NotNull final String name, @NotNull final Checked operation) {
        return new BuiltinFunction(name, Shapes.OPTIONAL, (call, cost) -> {
            final IntegerType type = type(call);
            return Shapes.longsToOptional(call, cost, (context, left, right) ->
                    operation.apply(context, type, left, right));
        });
    }

    /**
     * Returns the bits of a value without its sign extension.
     *
     * @param type type of the value
     * @param value canonical carrier
     * @return the bits of the type, with zeros above
     */
    private static long bits(@NotNull final IntegerType type, final long value) {
        return value & -1L >>> Long.SIZE - type.kind().bits();
    }

    /**
     * Rotates the bits of a value to the left.
     *
     * @param type type of the value
     * @param value canonical carrier
     * @param count distance from 0 to the width of the type
     * @return rotated canonical carrier
     */
    private static long rotateLeft(@NotNull final IntegerType type, final long value, final int count) {
        final int width = type.kind().bits();
        final long bits = bits(type, value);
        // a shift of a long by 64 is a shift by 0, which gives the value twice and is right as well
        return type.kind().canonical(bits << count | bits >>> width - count);
    }

    /**
     * Computes a power that is known to fit.
     *
     * @param type type of the base and the result
     * @param base canonical base
     * @param exponent exponent of at most 32 bits
     * @return canonical power
     */
    private static long power(@NotNull final IntegerType type, final long base, final long exponent) {
        long result = 1L;
        long square = base;
        for (long rest = exponent; rest != 0L; rest >>>= 1) {
            if ((rest & 1L) != 0L) {
                result *= square;
            }
            square *= square;
        }
        return type.kind().canonical(result);
    }

    /**
     * Reports whether a power is in range.
     *
     * <p>The square behind the last used bit is never computed, because it may be out of range when the power is not.
     * A square that is used is a factor of the power, so the power is out of range when the square is.
     *
     * @param type type of the base and the result
     * @param base canonical base
     * @param exponent exponent of at most 32 bits
     * @return {@code true} if the power is a value of the type
     */
    private static boolean powerFits(@NotNull final IntegerType type, final long base, final long exponent) {
        long result = 1L;
        long square = base;
        long rest = exponent;
        while (rest != 0L) {
            if ((rest & 1L) != 0L) {
                if (!Integers.multiplyFits(type, result, square)) {
                    return false;
                }
                result = type.kind().canonical(result * square);
            }
            rest >>>= 1;
            if (rest != 0L) {
                if (!Integers.multiplyFits(type, square, square)) {
                    return false;
                }
                square = type.kind().canonical(square * square);
            }
        }
        return true;
    }

    /**
     * Works on one integer of a known type.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Unary {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param type type of the receiver
         * @param value receiver
         * @return canonical result
         * @throws de.splatgames.aether.xini.runtime.diagnostic.XiniTrap if the values have no result
         */
        long apply(@NotNull final ExecutionContext context, @NotNull final IntegerType type, final long value);
    }

    /**
     * Works on two integers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Binary {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param type type of the receiver
         * @param left receiver
         * @param right argument
         * @return canonical result
         * @throws de.splatgames.aether.xini.runtime.diagnostic.XiniTrap if the values have no result
         */
        long apply(@NotNull final ExecutionContext context, @NotNull final IntegerType type, final long left,
                   final long right);
    }

    /**
     * Works on two integers and may have no result.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Checked {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param type type of the receiver
         * @param left receiver
         * @param right argument
         * @return canonical result, or {@code null} for an absent one
         * @throws de.splatgames.aether.xini.runtime.diagnostic.XiniTrap if the values have no result
         */
        @Nullable
        Long apply(@NotNull final ExecutionContext context, @NotNull final IntegerType type, final long left,
                   final long right);
    }
}
