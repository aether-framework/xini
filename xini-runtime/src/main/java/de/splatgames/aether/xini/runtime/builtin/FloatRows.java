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

import de.splatgames.aether.nodes.runtime.determinism.GuestMath;
import de.splatgames.aether.xini.runtime.value.FloatKind;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.function.DoublePredicate;
import java.util.function.DoubleUnaryOperator;

/**
 * Implements the methods of {@code float} and {@code double}.
 *
 * <p>Every function is computed in {@code double} and rounded to the type once. The results are the same on every
 * machine. {@code NaN}, the infinities and the negative zero are treated as {@link Math} documents it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FloatRows {

    /**
     * Square root of two, rounded to {@code double}.
     */
    private static final double SQRT_2 = 0x1.6a09e667f3bcdp0;

    /**
     * Natural logarithm of two, rounded to {@code double}.
     */
    private static final double LN_2 = 0x1.62e42fefa39efp-1;

    /**
     * Number of bits a subnormal number is shifted by to become a normal one.
     */
    private static final int SUBNORMAL_SHIFT = 54;

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private FloatRows() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the functions on floating-point numbers.
     *
     * @return immutable function rows
     */
    @NotNull
    static List<BuiltinFunction> rows() {
        return List.of(
                unary("float.abs", Math::abs),
                unary("float.signum", Math::signum),
                unary("float.floor", GuestMath::floor),
                unary("float.ceil", GuestMath::ceil),
                unary("float.round", FloatRows::round),
                unary("float.round_even", GuestMath::rint),
                unary("float.trunc", FloatRows::truncate),
                unary("float.sqrt", GuestMath::sqrt),
                unary("float.exp", GuestMath::exp),
                unary("float.ln", GuestMath::log),
                unary("float.log2", FloatRows::log2),
                unary("float.log10", GuestMath::log10),
                unary("float.sin", GuestMath::sin),
                unary("float.cos", GuestMath::cos),
                unary("float.tan", GuestMath::tan),
                unary("float.asin", GuestMath::asin),
                unary("float.acos", GuestMath::acos),
                unary("float.atan", GuestMath::atan),
                new BuiltinFunction("float.pow", Shapes.CONSTANT, (call, cost) -> {
                    final FloatKind kind = kind(call);
                    return Shapes.doublesToDouble(call, cost, (context, base, exponent) ->
                            kind.round(GuestMath.pow(base, exponent)));
                }),
                // the receiver is the y coordinate
                new BuiltinFunction("float.atan2", Shapes.CONSTANT, (call, cost) -> {
                    final FloatKind kind = kind(call);
                    return Shapes.doublesToDouble(call, cost, (context, y, x) ->
                            kind.round(GuestMath.atan2(y, x)));
                }),
                test("float.is_nan", Double::isNaN),
                test("float.is_finite", Double::isFinite),
                test("float.is_infinite", Double::isInfinite));
    }

    /**
     * Rounds to the nearest whole number; a half goes away from zero.
     *
     * <p>Adding a half first would round the largest number below one half up to one.
     *
     * @param value number to round
     * @return whole number with the sign of the value, {@code NaN} or an infinity
     */
    static double round(final double value) {
        final double whole = truncate(value);
        return Math.abs(value - whole) >= 0.5 ? whole + Math.signum(value) : whole;
    }

    /**
     * Computes the logarithm to the base two.
     *
     * <p>The exponent is split off, so a power of two has exactly its exponent as the result. The quotient of two
     * natural logarithms misses that for many of them.
     *
     * @param value number
     * @return logarithm, {@code NaN} below zero and the negative infinity for zero
     */
    static double log2(final double value) {
        if (!(value > 0.0) || Double.isInfinite(value)) {
            return GuestMath.log(value);
        }
        final boolean subnormal = value < Double.MIN_NORMAL;
        final double normal = subnormal ? Math.scalb(value, SUBNORMAL_SHIFT) : value;
        final int exponent = Math.getExponent(normal);
        final double mantissa = Math.scalb(normal, -exponent);
        final int shift = subnormal ? exponent - SUBNORMAL_SHIFT : exponent;
        // the mantissa lies around one, so that the result keeps its precision near zero
        return mantissa >= SQRT_2 ? shift + 1 + GuestMath.log(mantissa / 2.0) / LN_2
                : shift + GuestMath.log(mantissa) / LN_2;
    }

    /**
     * Drops the fraction of a number.
     *
     * @param value number to cut
     * @return whole number with the sign of the value, {@code NaN} or an infinity
     */
    private static double truncate(final double value) {
        return value < 0.0 ? GuestMath.ceil(value) : GuestMath.floor(value);
    }

    /**
     * Returns the type of the receiver.
     *
     * @param call call site
     * @return floating-point type of the receiver
     */
    @NotNull
    private static FloatKind kind(@NotNull final BuiltinCall call) {
        return ConversionRows.real(Shapes.atom(call, 0));
    }

    /**
     * Creates the row of a method without arguments.
     *
     * @param name name of the function
     * @param operation work of the method, whose result is rounded to the type
     * @return function row
     */
    @NotNull
    private static BuiltinFunction unary(@NotNull final String name, @NotNull final DoubleUnaryOperator operation) {
        return new BuiltinFunction(name, Shapes.CONSTANT, (call, cost) -> {
            final FloatKind kind = kind(call);
            return Shapes.doubleToDouble(call, cost, (context, value) ->
                    kind.round(operation.applyAsDouble(value)));
        });
    }

    /**
     * Creates the row of a method that answers a question.
     *
     * @param name name of the function
     * @param test work of the method
     * @return function row
     */
    @NotNull
    private static BuiltinFunction test(@NotNull final String name, @NotNull final DoublePredicate test) {
        return new BuiltinFunction(name, Shapes.CONSTANT, (call, cost) -> {
            final FloatKind _ = kind(call);
            return Shapes.doubleToBoolean(call, cost, (context, value) -> test.test(value));
        });
    }
}
