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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Names an infix operator of the typed tree.
 *
 * <p>{@link #AND} and {@link #OR} are short-circuiting: a back end evaluates the right operand only when the left
 * operand does not decide the result. Every other operator evaluates both operands, left to right. The null-coalescing
 * operator {@code ??} is not an operator of this enumeration.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see UnaryOperator
 */
@ApiStatus.Experimental
public enum BinaryOperator {
    /**
     * Addition, written {@code +}; text concatenation is not an operator.
     */
    ADD("+"),
    /**
     * Subtraction, written {@code -}.
     */
    SUBTRACT("-"),
    /**
     * Multiplication, written {@code *}.
     */
    MULTIPLY("*"),
    /**
     * Division, written {@code /}.
     */
    DIVIDE("/"),
    /**
     * Remainder, written {@code %}.
     */
    REMAINDER("%"),
    /**
     * Wrapping addition, written {@code +%}.
     */
    ADD_WRAPPING("+%"),
    /**
     * Wrapping subtraction, written {@code -%}.
     */
    SUBTRACT_WRAPPING("-%"),
    /**
     * Wrapping multiplication, written {@code *%}.
     */
    MULTIPLY_WRAPPING("*%"),
    /**
     * Saturating addition, written {@code +|}.
     */
    ADD_SATURATING("+|"),
    /**
     * Saturating subtraction, written {@code -|}.
     */
    SUBTRACT_SATURATING("-|"),
    /**
     * Saturating multiplication, written {@code *|}.
     */
    MULTIPLY_SATURATING("*|"),
    /**
     * Bitwise and, written {@code &}.
     */
    BIT_AND("&"),
    /**
     * Bitwise or, written {@code |}.
     */
    BIT_OR("|"),
    /**
     * Bitwise exclusive or, written {@code ^}.
     */
    BIT_XOR("^"),
    /**
     * Left shift, written {@code <<}.
     */
    SHIFT_LEFT("<<"),
    /**
     * Right shift, written {@code >>}.
     */
    SHIFT_RIGHT(">>"),
    /**
     * Equality, written {@code ==}.
     */
    EQUAL("=="),
    /**
     * Inequality, written {@code !=}.
     */
    NOT_EQUAL("!="),
    /**
     * Less than, written {@code <}.
     */
    LESS("<"),
    /**
     * Less than or equal, written {@code <=}.
     */
    LESS_EQUAL("<="),
    /**
     * Greater than, written {@code >}.
     */
    GREATER(">"),
    /**
     * Greater than or equal, written {@code >=}.
     */
    GREATER_EQUAL(">="),
    /**
     * Short-circuit conjunction, written {@code &&}.
     */
    AND("&&"),
    /**
     * Short-circuit disjunction, written {@code ||}.
     */
    OR("||");

    /**
     * Source spelling.
     */
    @NotNull private final String symbol;

    /**
     * Stores the spelling.
     *
     * @param symbol source spelling
     */
    BinaryOperator(@NotNull final String symbol) {
        this.symbol = symbol;
    }

    /**
     * Returns the source spelling of the operator.
     *
     * @return the operator token text
     */
    @NotNull
    public String symbol() {
        return this.symbol;
    }

    /**
     * Reports whether the operator compares its operands and yields a {@code boolean}.
     *
     * @return {@code true} for {@code ==}, {@code !=}, {@code <}, {@code <=}, {@code >} and {@code >=}
     */
    public boolean isComparison() {
        return switch (this) {
            case EQUAL, NOT_EQUAL, LESS, LESS_EQUAL, GREATER, GREATER_EQUAL -> true;
            default -> false;
        };
    }

    /**
     * Reports whether the right operand is evaluated only when the left operand does not decide the result.
     *
     * @return {@code true} for {@code &&} and {@code ||}
     */
    public boolean isShortCircuit() {
        return this == AND || this == OR;
    }
}
