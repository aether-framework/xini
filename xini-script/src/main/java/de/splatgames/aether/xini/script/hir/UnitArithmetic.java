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

package de.splatgames.aether.xini.script.hir;

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.Objects;

/**
 * Says which operators a type with units has and what they give.
 *
 * <p>A value of such a type is a count: a {@code duration} counts nanoseconds, a {@code size} counts bytes and a
 * quantity type counts the base unit of its unit declaration. Two values of one type add, subtract, divide and
 * compare, and a value is scaled by a number of the base type, the type of the count. With {@code M} for the type
 * and {@code B} for its base type:
 * <ul>
 *   <li>{@code M + M}, {@code M - M}, {@code M % M} and the saturating {@code M +| M}, {@code M -| M} give
 *       {@code M};</li>
 *   <li>{@code M / M} gives {@code B}, how often the right side fits into the left one;</li>
 *   <li>{@code M * B}, {@code B * M}, {@code M / B} and the saturating {@code *|} in both orders give {@code M};</li>
 *   <li>{@code +%}, {@code -%} between two {@code M} and {@code *%} with a {@code B} give {@code M} when
 *       {@link #wrapping()} holds;</li>
 *   <li>the six comparisons of two {@code M} give {@code boolean};</li>
 *   <li>unary {@code -} gives {@code M} when {@link #negatable()} holds.</li>
 * </ul>
 * Nothing else is defined.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param type the type with units
 * @param base the type of its count
 * @param negatable whether a count can be negative, so that unary {@code -} is defined
 * @param wrapping whether the wrapping operators are defined
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BinaryOperator
 */
@ApiStatus.Experimental
public record UnitArithmetic(@NotNull CheckType type, @NotNull CheckType base, boolean negatable, boolean wrapping) {

    /**
     * Arithmetic of {@code duration}.
     */
    @NotNull private static final UnitArithmetic DURATION =
            new UnitArithmetic(CheckType.DURATION, CheckType.LONG, true, true);
    /**
     * Arithmetic of {@code size}, which is never negative.
     */
    @NotNull private static final UnitArithmetic SIZE =
            new UnitArithmetic(CheckType.SIZE, CheckType.LONG, false, false);

    /**
     * Rejects missing types.
     *
     * @throws NullPointerException if {@code type} or {@code base} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public UnitArithmetic {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(base, "base");
    }

    /**
     * Finds the arithmetic of a type.
     *
     * <p>A quantity type counts in its base type: its arithmetic has that base type, unary {@code -} exactly when the
     * base type is signed, and the wrapping operators always. A new instance is made for each call, since the quantity
     * type is part of it.
     *
     * @param type the resolved type
     * @return its arithmetic, or {@code null} when it is no type with units
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @Nullable
    public static UnitArithmetic of(@NotNull final CheckType type) {
        Objects.requireNonNull(type, "type");
        if (CheckType.DURATION.equals(type)) {
            return DURATION;
        }
        if (CheckType.SIZE.equals(type)) {
            return SIZE;
        }
        final XiniType atom = type.form() == CheckType.Form.ATOM ? type.atom() : null;
        final XiniType base = atom == null || atom.kind() != XiniValueKind.QUANTITY ? null : atom.baseType();
        if (base == null) {
            return null;
        }
        final BigInteger lowest = base.minValue();
        return new UnitArithmetic(type, CheckType.of(base), lowest != null && lowest.signum() < 0, true);
    }

    /**
     * Returns the type of a binary operation.
     *
     * @param operator the operator
     * @param left the resolved type of the left operand
     * @param right the resolved type of the right operand
     * @return the type of the result, or {@code null} when the operator is not defined for this pair; always
     *         {@code null} when neither operand is of {@link #type()}
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public CheckType result(@NotNull final BinaryOperator operator, @NotNull final CheckType left,
                            @NotNull final CheckType right) {
        Objects.requireNonNull(operator, "operator");
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        final boolean unitLeft = this.type.equals(left);
        final boolean unitRight = this.type.equals(right);
        if (unitLeft && unitRight) {
            return switch (operator) {
                case ADD, SUBTRACT, REMAINDER, ADD_SATURATING, SUBTRACT_SATURATING -> this.type;
                case ADD_WRAPPING, SUBTRACT_WRAPPING -> this.wrapping ? this.type : null;
                case DIVIDE -> this.base;
                case EQUAL, NOT_EQUAL, LESS, LESS_EQUAL, GREATER, GREATER_EQUAL -> CheckType.BOOLEAN;
                case MULTIPLY, MULTIPLY_WRAPPING, MULTIPLY_SATURATING, BIT_AND, BIT_OR, BIT_XOR, SHIFT_LEFT,
                        SHIFT_RIGHT, AND, OR -> null;
            };
        }
        final boolean scaled = (unitLeft && this.base.equals(right)) || (unitRight && this.base.equals(left));
        if (!scaled) {
            return null;
        }
        return switch (operator) {
            case MULTIPLY, MULTIPLY_SATURATING -> this.type;
            case MULTIPLY_WRAPPING -> this.wrapping ? this.type : null;
            case DIVIDE -> unitLeft ? this.type : null;
            default -> null;
        };
    }

    /**
     * Reports whether a unary operator is defined.
     *
     * @param operator the operator
     * @return {@code true} for {@link UnaryOperator#NEGATE} on a negatable type
     * @throws NullPointerException if {@code operator} is {@code null}
     */
    public boolean allows(@NotNull final UnaryOperator operator) {
        return Objects.requireNonNull(operator, "operator") == UnaryOperator.NEGATE && this.negatable;
    }
}
