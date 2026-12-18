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

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes one statement of a typed block.
 *
 * <p>A statement is executed for its effect on locals and keys; its value, when it has one, is discarded. A compound
 * assignment to a local, {@code x op= e}, is lowered to {@link Assign} of {@code x op e}. Only an {@link Update} of a
 * part carries its operator, because the indexes on the way to the part are evaluated once.
 *
 * <h2>Thread safety</h2>
 * Every permitted record is immutable, so a statement can be shared between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HirExpr
 */
@ApiStatus.Experimental
public sealed interface HirStmt permits HirStmt.Let, HirStmt.Destructure, HirStmt.Assign, HirStmt.Update,
        HirStmt.Expr, HirStmt.WriteKey {

    /**
     * Returns the source span of the statement.
     *
     * @return the span, never {@code null}
     */
    @NotNull
    Span span();

    /**
     * Binds the value of an initialiser to a new local.
     *
     * @param local the new local, or {@code null} for the wildcard form {@code let _ = e}, which binds nothing
     * @param mutable whether the binding was declared {@code let mut}; always {@code false} when {@code local} is
     *                {@code null}
     * @param value the initialiser
     * @param span the span of the whole statement
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Let(@Nullable LocalId local, boolean mutable, @NotNull HirExpr value, @NotNull Span span)
            implements HirStmt {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code value} or {@code span} is {@code null}
         * @throws IllegalArgumentException if {@code local} is {@code null} and {@code mutable} is {@code true}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Let {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(span, "span");
            if (local == null && mutable) {
                throw new IllegalArgumentException("a wildcard binding cannot be mutable");
            }
        }
    }

    /**
     * Binds the parts of a value to the locals of a pattern.
     *
     * <p>The pattern matches every value of its type.
     *
     * @param pattern the pattern
     * @param value the value that is taken apart
     * @param span the span of the whole statement
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Destructure(@NotNull HirPattern pattern, @NotNull HirExpr value, @NotNull Span span) implements HirStmt {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Destructure {
            Objects.requireNonNull(pattern, "pattern");
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Assigns the value of an expression to a mutable local.
     *
     * @param target the assigned local
     * @param value the new value; for a compound assignment the operation applied to the old value
     * @param span the span of the whole statement
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Assign(@NotNull LocalId target, @NotNull HirExpr value, @NotNull Span span) implements HirStmt {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Assign {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Assigns a part of the value of a mutable local, such as {@code a.b[0] = v} or {@code xs[i] += 1}.
     *
     * <p>The indexes of the steps are evaluated from left to right, then, with an operator, the old value of the part
     * is read, and the value is evaluated last. Other holders of the old value do not see the change.
     *
     * @param target the local whose value changes
     * @param path the steps from the value of the local to the part, at least one, copied on construction
     * @param operator the operator of a compound assignment, applied to the old value and {@code value};
     *                 {@code null} for a plain assignment
     * @param value the new value, or the right operand of {@code operator}
     * @param span the span of the whole statement
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Update(@NotNull LocalId target, @NotNull @Unmodifiable List<Step> path, @Nullable BinaryOperator operator,
                  @NotNull HirExpr value, @NotNull Span span) implements HirStmt {

        /**
         * Describes one step from a value to a part of it.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        @ApiStatus.Experimental
        public sealed interface Step permits Step.Field, Step.Index {

            /**
             * Returns the type of the part the step leads to.
             *
             * @return a resolved checker type, never {@code null}
             */
            @NotNull
            CheckType type();

            /**
             * Goes to a field of a struct or an element of a tuple.
             *
             * @param index the declaration index of the field, or the position in the tuple
             * @param type the type of the part
             * @author Erik Pförtner
             * @since 0.1.0
             */
            @ApiStatus.Experimental
            record Field(int index, @NotNull CheckType type) implements Step {

                /**
                 * Validates the components.
                 *
                 * @throws NullPointerException if {@code type} is {@code null}
                 * @throws IllegalArgumentException if {@code index} is negative
                 */
                @SuppressWarnings("RequireJavadocComplete")
                public Field {
                    Objects.requireNonNull(type, "type");
                    if (index < 0) {
                        throw new IllegalArgumentException("the index is negative: " + index);
                    }
                }
            }

            /**
             * Goes to an element of a list or the value of a key of a map.
             *
             * @param index the position in the list, or the key
             * @param type the type of the part
             * @author Erik Pförtner
             * @since 0.1.0
             */
            @ApiStatus.Experimental
            record Index(@NotNull HirExpr index, @NotNull CheckType type) implements Step {

                /**
                 * Validates the components.
                 *
                 * @throws NullPointerException if a component is {@code null}
                 */
                @SuppressWarnings("RequireJavadocComplete")
                public Index {
                    Objects.requireNonNull(index, "index");
                    Objects.requireNonNull(type, "type");
                }
            }
        }

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if {@code target}, {@code path}, {@code value} or {@code span} or an element is
         *         {@code null}
         * @throws IllegalArgumentException if {@code path} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Update {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(span, "span");
            path = List.copyOf(path);
            if (path.isEmpty()) {
                throw new IllegalArgumentException("an update has at least one step");
            }
        }
    }

    /**
     * Evaluates an expression and discards its value.
     *
     * @param expression the evaluated expression
     * @param span the span of the whole statement
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Expr(@NotNull HirExpr expression, @NotNull Span span) implements HirStmt {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Expr {
            Objects.requireNonNull(expression, "expression");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Assigns a data key of the configuration, such as {@code self.count = 0} or {@code self.count += 1}.
     *
     * <p>With an operator the old value of the key is read first, then the value is evaluated. Only the body of a
     * {@code mut fn} contains such a statement, and no closure does.
     *
     * @param target the key
     * @param type the type of the key
     * @param operator the operator of a compound assignment, applied to the old value and {@code value};
     *                 {@code null} for a plain assignment
     * @param value the new value, or the right operand of {@code operator}
     * @param span the span of the whole statement
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record WriteKey(@NotNull ConfigurationTarget.Key target, @NotNull CheckType type,
                    @Nullable BinaryOperator operator, @NotNull HirExpr value, @NotNull Span span)
            implements HirStmt {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component other than {@code operator} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public WriteKey {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(span, "span");
        }
    }
}
