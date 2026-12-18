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

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Implements width-specific IEEE 754 arithmetic over canonical {@code double} carriers.
 *
 * <p>Each binary operation is performed by Java and rounded to binary32 or binary64 before it is returned. Division by
 * zero, NaNs, infinities and signed zeros retain their IEEE 754 behavior. Equality deliberately uses the language's
 * numeric {@code ==} semantics: NaN differs from itself and the two signed zeros are equal.
 *
 * <h2>Thread safety</h2>
 * Operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FloatKind
 */
public final class Floats {

    /**
     * Prevents construction of the operation container.
     *
     * @throws AssertionError always
     */
    private Floats() {
        throw new AssertionError("no instances");
    }

    /**
     * Adds two canonical carriers and rounds to the selected width.
     *
     * @param kind result width
     * @param left left carrier
     * @param right right carrier
     * @return the rounded sum
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     */
    public static double add(@NotNull final FloatKind kind, final double left, final double right) {
        requirePair(kind, left, right);
        return kind.round(left + right);
    }

    /**
     * Subtracts two canonical carriers and rounds to the selected width.
     *
     * @param kind result width
     * @param left left carrier
     * @param right right carrier
     * @return the rounded difference
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     */
    public static double subtract(@NotNull final FloatKind kind, final double left, final double right) {
        requirePair(kind, left, right);
        return kind.round(left - right);
    }

    /**
     * Multiplies two canonical carriers and rounds to the selected width.
     *
     * @param kind result width
     * @param left left carrier
     * @param right right carrier
     * @return the rounded product
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     */
    public static double multiply(@NotNull final FloatKind kind, final double left, final double right) {
        requirePair(kind, left, right);
        return kind.round(left * right);
    }

    /**
     * Divides two canonical carriers and rounds to the selected width.
     *
     * <p>A zero divisor follows IEEE 754 and therefore does not raise a language trap.
     *
     * @param kind result width
     * @param left dividend carrier
     * @param right divisor carrier
     * @return the rounded quotient
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     */
    public static double divide(@NotNull final FloatKind kind, final double left, final double right) {
        requirePair(kind, left, right);
        return kind.round(left / right);
    }

    /**
     * Computes the Java floating-point remainder and rounds to the selected width.
     *
     * @param kind result width
     * @param left dividend carrier
     * @param right divisor carrier
     * @return the rounded remainder, with the dividend's sign
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     */
    public static double remainder(@NotNull final FloatKind kind, final double left, final double right) {
        requirePair(kind, left, right);
        return kind.round(left % right);
    }

    /**
     * Negates a canonical carrier while preserving its width.
     *
     * @param kind operand width
     * @param value carrier to negate
     * @return the exact negated carrier
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code value} is not canonical
     */
    public static double negate(@NotNull final FloatKind kind, final double value) {
        requireCanonical(kind, value, "value");
        return -value;
    }

    /**
     * Applies IEEE numeric equality to two floating-point carriers.
     *
     * <p>This width-independent operation returns {@code false} for every comparison involving NaN and returns
     * {@code true} when comparing negative zero with positive zero.
     *
     * @param left left carrier
     * @param right right carrier
     * @return the result of Java floating-point {@code ==}
     */
    public static boolean equal(final double left, final double right) {
        return left == right;
    }

    /**
     * Validates two canonical carriers.
     *
     * @param kind operand width
     * @param left left carrier
     * @param right right carrier
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if an operand is not canonical
     */
    private static void requirePair(@NotNull final FloatKind kind, final double left, final double right) {
        requireCanonical(kind, left, "left");
        requireCanonical(kind, right, "right");
    }

    /**
     * Rejects a non-canonical carrier without printing its value.
     *
     * @param kind required width
     * @param value candidate carrier
     * @param parameter parameter name
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code value} is not canonical
     */
    private static void requireCanonical(@NotNull final FloatKind kind, final double value,
                                         @NotNull final String parameter) {
        Objects.requireNonNull(kind, "kind");
        if (!kind.isCanonical(value)) {
            throw new IllegalArgumentException(parameter + " is not a canonical carrier for " + kind.type().name());
        }
    }
}
