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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.UnaryOperator;
import de.splatgames.aether.xini.script.hir.UnitArithmetic;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeMembers;
import de.splatgames.aether.xini.script.type.TypeRules;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Holds the one table that says which operator is defined for which concrete type.
 *
 * <p>Every operator check of the type checker asks this table. The rules are:
 * <ul>
 *   <li>integers (bounded integer types, signed and unsigned): every arithmetic, wrapping, saturating, bitwise and
 *       shift operator; the unary {@code !}; the unary {@code -} for signed ones;</li>
 *   <li>{@code float} and {@code double}: {@code + - * / %}; unary {@code -};</li>
 *   <li>{@code string}: {@code +};</li>
 *   <li>{@code boolean}: {@code &&}, {@code ||} and unary {@code !};</li>
 *   <li>types with units: what {@link UnitArithmetic} says;</li>
 *   <li>{@code <} and its relatives: what {@link TypeRules#isOrdered} says;</li>
 *   <li>{@code ==} and {@code !=}: what {@link TypeRules#equatable} says.</li>
 * </ul>
 * Nothing else is defined.
 *
 * <p>The class has no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OperatorRules {

    /**
     * Prevents construction of the static table.
     */
    private OperatorRules() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports whether a type is a bounded integer type.
     *
     * @param type resolved type
     * @return whether the type is one of {@code u8}, {@code u16}, {@code u32}, {@code u64}, {@code i8},
     *         {@code i16}, {@code int} or {@code long}
     * @throws NullPointerException if {@code type} is {@code null}
     */
    static boolean isInteger(@NotNull final CheckType type) {
        return TypeRules.isInteger(type);
    }

    /**
     * Reports whether a type is an unsigned bounded integer type.
     *
     * @param type resolved type
     * @return whether the type is one of {@code u8}, {@code u16}, {@code u32} or {@code u64}
     */
    static boolean isUnsigned(@NotNull final CheckType type) {
        if (!isInteger(type)) {
            return false;
        }
        return Objects.requireNonNull(type.atom(), "atom").minValue().signum() == 0;
    }

    /**
     * Reports whether a type is {@code float} or {@code double}.
     *
     * @param type resolved type
     * @return whether the type is a floating-point type
     * @throws NullPointerException if {@code type} is {@code null}
     */
    static boolean isFloat(@NotNull final CheckType type) {
        return TypeRules.isFloat(type);
    }

    /**
     * Reports whether unary {@code -} fails on a type because its values are never negative.
     *
     * @param type resolved type
     * @return whether the type is an unsigned integer type or a type with units whose count has no sign
     * @throws NullPointerException if {@code type} is {@code null}
     */
    static boolean isNeverNegative(@NotNull final CheckType type) {
        final UnitArithmetic units = UnitArithmetic.of(type);
        return units == null ? isUnsigned(type) : !units.negatable();
    }

    /**
     * Tells whether a binary operator is defined for two operands of one concrete type and gives that type, or a
     * boolean for a comparison.
     *
     * <p>The operators of a type with units that take or give a number are not among them: {@link UnitOperators}
     * types these.
     *
     * @param operator the operator
     * @param type resolved operand type; for a shift the type of the left operand
     * @param members members of the declared types, which decide whether a declared type has an equality
     * @return whether the operator is defined; {@code true} for the equality of a type whose declaration is
     *         incomplete, because that was reported
     * @throws NullPointerException if an argument is {@code null}
     */
    static boolean definedFor(@NotNull final BinaryOperator operator, @NotNull final CheckType type,
                              @NotNull final TypeMembers members) {
        Objects.requireNonNull(operator, "operator");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(members, "members");
        final UnitArithmetic units = UnitArithmetic.of(type);
        if (units != null && !operator.isComparison()) {
            return type.equals(units.result(operator, type, type));
        }
        final boolean integer = isInteger(type);
        final boolean floating = isFloat(type);
        final boolean string = CheckType.STRING.equals(type);
        return switch (operator) {
            case ADD -> integer || floating || string;
            case SUBTRACT, MULTIPLY, DIVIDE, REMAINDER -> integer || floating;
            case ADD_WRAPPING, SUBTRACT_WRAPPING, MULTIPLY_WRAPPING, ADD_SATURATING, SUBTRACT_SATURATING,
                    MULTIPLY_SATURATING, BIT_AND, BIT_OR, BIT_XOR, SHIFT_LEFT, SHIFT_RIGHT -> integer;
            case LESS, LESS_EQUAL, GREATER, GREATER_EQUAL -> TypeRules.isOrdered(type);
            case AND, OR -> CheckType.BOOLEAN.equals(type);
            case EQUAL, NOT_EQUAL -> !type.hasError() && !TypeRules.equatable(type, members).isReportable();
        };
    }

    /**
     * Tells whether a unary operator is defined for an operand of one concrete type.
     *
     * <p>Negation of a type that is {@linkplain #isNeverNegative(CheckType) never negative} is reported as not defined
     * here; the checker gives it its own code.
     *
     * @param operator the operator
     * @param type resolved operand type
     * @return whether the operator is defined
     * @throws NullPointerException if an argument is {@code null}
     */
    static boolean definedFor(@NotNull final UnaryOperator operator, @NotNull final CheckType type) {
        Objects.requireNonNull(operator, "operator");
        Objects.requireNonNull(type, "type");
        final UnitArithmetic units = UnitArithmetic.of(type);
        if (units != null) {
            return units.allows(operator);
        }
        return switch (operator) {
            case NEGATE -> (isInteger(type) && !isUnsigned(type)) || isFloat(type);
            case NOT -> isInteger(type) || CheckType.BOOLEAN.equals(type);
        };
    }
}
