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

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.UnaryOperator;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Records a check that has to wait until the literal variables of the body have their types.
 *
 * <p>Whether an operator is defined for an operand that is still an unsolved literal variable depends on the type the
 * variable ends with, which is only known when the body is finished. The same holds for the key type of a map literal,
 * for the type of an interpolated value and for a type parameter of a built-in function. The record keeps the type, the
 * operator or the bound if there is one, and the span to report at; the finishing pass evaluates the checks in the
 * order they were registered.
 *
 * @param kind which check to run
 * @param binary the binary operator for the binary kinds, otherwise {@code null}
 * @param unary the unary operator for {@link Kind#UNARY}, otherwise {@code null}
 * @param type the type to check, possibly a variable at registration time
 * @param span the span of the operation, key or value
 * @param bound the bound for {@link Kind#BOUND}, otherwise {@code null}
 * @param help the help for {@link Kind#DISPLAYABLE}, if the version of the language has one, otherwise {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 */
record Deferred(@NotNull Kind kind, @Nullable BinaryOperator binary, @Nullable UnaryOperator unary,
                @NotNull CheckType type, @NotNull Span span, @Nullable BuiltinSignature.Bound bound,
                @Nullable String help) {

    /**
     * Names the check to run.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Kind {
        /**
         * The binary operator must be defined for the operand type.
         */
        OPERATOR,
        /**
         * The operand type must be an integer, for the count of a shift.
         */
        SHIFT_COUNT,
        /**
         * The unary operator must be defined for the operand type; negation of an unsigned type has its own code.
         */
        UNARY,
        /**
         * An equality test between floating-point values is linted.
         */
        FLOAT_EQUALITY,
        /**
         * The type must be usable as the key of a map.
         */
        MAP_KEY,
        /**
         * The type must have a text form that an interpolation can insert.
         */
        DISPLAYABLE,
        /**
         * The type must be an integer or {@code char}, for the ends of a range.
         */
        RANGE,
        /**
         * The type must be an integer or {@code char}, for a range in a pattern.
         */
        RANGE_PATTERN,
        /**
         * The type must satisfy the bound of a built-in function.
         */
        BOUND
    }

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code kind}, {@code type} or {@code span} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    Deferred {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(span, "span");
    }

    /**
     * Records a check without a bound.
     *
     * @param kind which check to run
     * @param binary the binary operator, or {@code null}
     * @param unary the unary operator, or {@code null}
     * @param type the type to check
     * @param span the span to report at
     */
    Deferred(@NotNull final Kind kind, @Nullable final BinaryOperator binary, @Nullable final UnaryOperator unary,
             @NotNull final CheckType type, @NotNull final Span span) {
        this(kind, binary, unary, type, span, null, null);
    }

    /**
     * Records the check of a bound.
     *
     * @param bound the bound
     * @param type the type to check
     * @param span the span to report at
     * @return the record
     * @throws NullPointerException if {@code bound} is {@code null}
     */
    @NotNull
    static Deferred of(@NotNull final BuiltinSignature.Bound bound, @NotNull final CheckType type,
                       @NotNull final Span span) {
        return new Deferred(Kind.BOUND, null, null, type, span, Objects.requireNonNull(bound, "bound"), null);
    }
}
