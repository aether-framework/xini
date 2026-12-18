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
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes one typed pattern.
 *
 * <p>A pattern tests a value and binds locals to it or to parts of it. A test reads the value only; it runs no code of
 * the script. The bound locals hold their values only when the whole pattern matched.
 *
 * <h2>Thread safety</h2>
 * Every permitted record is immutable, so a pattern can be shared between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HirExpr.Match
 * @see HirExpr.Matches
 * @see HirStmt.Destructure
 */
@ApiStatus.Experimental
public sealed interface HirPattern permits HirPattern.Wildcard, HirPattern.Binding, HirPattern.Literal,
        HirPattern.Constant, HirPattern.Range, HirPattern.Tuple, HirPattern.OptionalOf, HirPattern.ResultOf,
        HirPattern.Struct, HirPattern.Variant, HirPattern.DynamicValue, HirPattern.Or, HirPattern.Never,
        HirPattern.Error {

    /**
     * Returns the type of the tested value.
     *
     * @return a resolved checker type, never {@code null}
     */
    @NotNull
    CheckType type();

    /**
     * Returns the source span of the pattern.
     *
     * @return the span, never {@code null}
     */
    @NotNull
    Span span();

    /**
     * Matches every value and binds nothing.
     *
     * @param type the type of the tested value
     * @param span the span of the pattern
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Wildcard(@NotNull CheckType type, @NotNull Span span) implements HirPattern {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Wildcard {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Binds the tested value to a local, when the nested pattern matches.
     *
     * @param local the bound local
     * @param pattern the pattern behind the {@code @}, or {@code null} when every value matches
     * @param type the type of the tested value
     * @param span the span of the pattern
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Binding(@NotNull LocalId local, @Nullable HirPattern pattern, @NotNull CheckType type,
                   @NotNull Span span) implements HirPattern {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component other than {@code pattern} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Binding {
            Objects.requireNonNull(local, "local");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Matches a value that equals a literal.
     *
     * <p>Equality is the one of the operator {@code ==}: {@code 0.0} matches {@code -0.0}, {@code 1.0} matches the
     * decimal {@code 1.00}, and {@code NaN} matches nothing.
     *
     * @param value the conformed value; its type is the atom of {@code type}
     * @param type the type of the tested value
     * @param span the span of the pattern
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Literal(@NotNull XiniValue value, @NotNull CheckType type, @NotNull Span span) implements HirPattern {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if {@code type} is not an atom or {@code value} is not of that atom
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Literal {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            if (type.form() != CheckType.Form.ATOM) {
                throw new IllegalArgumentException("a literal pattern has an atom type");
            }
            if (!value.type().equals(type.atom())) {
                throw new IllegalArgumentException("the literal value is not of its pattern type");
            }
        }

        /**
         * Describes the node without its value, which can belong to a secret script.
         *
         * @return the type and the place
         */
        @NotNull
        @Override
        public String toString() {
            return "Literal[type=" + this.type + ", span=" + this.span + "]";
        }
    }

    /**
     * Matches a value that equals a {@code const} item or a symbol of the host.
     *
     * @param value the {@link HirExpr.Constant} or {@link HirExpr.Symbol} that is read
     * @param type the type of the tested value
     * @param span the span of the pattern
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Constant(@NotNull HirExpr value, @NotNull CheckType type, @NotNull Span span) implements HirPattern {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if {@code value} is neither a constant nor a symbol
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Constant {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            if (!(value instanceof HirExpr.Constant) && !(value instanceof HirExpr.Symbol)) {
                throw new IllegalArgumentException("a constant pattern reads a constant or a symbol");
            }
        }
    }

    /**
     * Matches an integer or a {@code char} between two bounds.
     *
     * @param start the first matched value, a {@link Literal} or a {@link Constant}
     * @param end the upper bound, a {@link Literal} or a {@link Constant}
     * @param inclusive whether the upper bound matches as well
     * @param type the type of the tested value
     * @param span the span of the pattern
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Range(@NotNull HirPattern start, @NotNull HirPattern end, boolean inclusive, @NotNull CheckType type,
                 @NotNull Span span) implements HirPattern {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if a bound is neither a literal nor a constant
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Range {
            Objects.requireNonNull(start, "start");
            Objects.requireNonNull(end, "end");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            if (!isBound(start) || !isBound(end)) {
                throw new IllegalArgumentException("the bound of a range pattern is a literal or a constant");
            }
        }

        /**
         * Reports whether a pattern can be the bound of a range.
         *
         * @param pattern the pattern
         * @return {@code true} for a literal and a constant
         */
        private static boolean isBound(@NotNull final HirPattern pattern) {
            return pattern instanceof Literal || pattern instanceof Constant;
        }
    }

    /**
     * Matches a tuple element by element.
     *
     * @param elements one pattern for each element, copied on construction
     * @param type the type of the tested value
     * @param span the span of the pattern
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Tuple(@NotNull @Unmodifiable List<HirPattern> elements, @NotNull CheckType type,
                 @NotNull Span span) implements HirPattern {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         * @throws IllegalArgumentException if there are fewer than two elements
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Tuple {
            Objects.requireNonNull(elements, "elements");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            elements = List.copyOf(elements);
            if (elements.size() < 2) {
                throw new IllegalArgumentException("a tuple pattern has at least two elements");
            }
        }
    }

    /**
     * Matches an optional value.
     *
     * @param value the pattern of the held value, or {@code null} for {@code None}
     * @param type the type of the tested value
     * @param span the span of the pattern
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record OptionalOf(@Nullable HirPattern value, @NotNull CheckType type, @NotNull Span span) implements HirPattern {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component other than {@code value} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OptionalOf {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Matches one side of a result.
     *
     * @param ok {@code true} for {@code Ok}, {@code false} for {@code Err}
     * @param value the pattern of the held value
     * @param type the type of the tested value
     * @param span the span of the pattern
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record ResultOf(boolean ok, @NotNull HirPattern value, @NotNull CheckType type,
                    @NotNull Span span) implements HirPattern {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ResultOf {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Tests one declared field.
     *
     * @param index the position of the field in its declaration
     * @param pattern the pattern of the field
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record FieldPattern(int index, @NotNull HirPattern pattern) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code pattern} is {@code null}
         * @throws IllegalArgumentException if {@code index} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public FieldPattern {
            Objects.requireNonNull(pattern, "pattern");
            if (index < 0) {
                throw new IllegalArgumentException("negative field index: " + index);
            }
        }
    }

    /**
     * Matches a struct field by field.
     *
     * <p>A declared field that the list leaves out is not tested.
     *
     * @param declaration the struct
     * @param fields the tested fields in source order, copied on construction
     * @param type the type of the tested value
     * @param span the span of the pattern
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Struct(@NotNull XiniSymbol.Item declaration, @NotNull @Unmodifiable List<FieldPattern> fields,
                  @NotNull CheckType type, @NotNull Span span) implements HirPattern {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         * @throws IllegalArgumentException if {@code declaration} is not a struct
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Struct {
            Objects.requireNonNull(declaration, "declaration");
            Objects.requireNonNull(fields, "fields");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            fields = List.copyOf(fields);
            if (declaration.kind() != ItemKind.STRUCT) {
                throw new IllegalArgumentException("a struct pattern names a struct: " + declaration.kind());
            }
        }
    }

    /**
     * Matches one variant of an enum.
     *
     * <p>A declared field that the list leaves out is not tested.
     *
     * @param declaration the enum
     * @param variant the position of the variant in the declaration
     * @param fields the tested fields in source order, copied on construction
     * @param type the type of the tested value
     * @param span the span of the pattern
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Variant(@NotNull XiniSymbol.Item declaration, int variant,
                   @NotNull @Unmodifiable List<FieldPattern> fields, @NotNull CheckType type,
                   @NotNull Span span) implements HirPattern {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         * @throws IllegalArgumentException if {@code declaration} is not an enum or {@code variant} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Variant {
            Objects.requireNonNull(declaration, "declaration");
            Objects.requireNonNull(fields, "fields");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            fields = List.copyOf(fields);
            if (declaration.kind() != ItemKind.ENUM) {
                throw new IllegalArgumentException("a variant pattern names an enum: " + declaration.kind());
            }
            if (variant < 0) {
                throw new IllegalArgumentException("negative variant index: " + variant);
            }
        }
    }

    /**
     * Matches one variant of {@code Value}, the type of a configuration value that is known at run time only.
     *
     * @param variant the variant
     * @param value the pattern for the value inside
     * @param span the span of the pattern
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record DynamicValue(@NotNull ValueVariant variant, @NotNull HirPattern value, @NotNull Span span)
            implements HirPattern {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public DynamicValue {
            Objects.requireNonNull(variant, "variant");
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(span, "span");
        }

        /**
         * Returns the type of the tested value.
         *
         * @return {@link CheckType#VALUE}
         */
        @Override
        @NotNull
        public CheckType type() {
            return CheckType.VALUE;
        }
    }

    /**
     * Matches nothing, because the tested value or part has a type without a value.
     *
     * <p>A pattern for the error of a {@code Result<int, never>} is such a node, whatever it tests: no value of the
     * script ever reaches it. It is no mistake; it covers nothing, and what is bound inside is never read.
     *
     * @param locals the locals that the pattern declares, without repetition in source order, copied on construction
     * @param span the span of the pattern
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Never(@NotNull @Unmodifiable List<LocalId> locals, @NotNull Span span) implements HirPattern {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Never {
            Objects.requireNonNull(locals, "locals");
            Objects.requireNonNull(span, "span");
            locals = List.copyOf(locals);
        }

        /**
         * Returns the type of the tested value.
         *
         * @return {@link CheckType#NEVER}
         */
        @Override
        @NotNull
        public CheckType type() {
            return CheckType.NEVER;
        }
    }

    /**
     * Matches when one of several patterns matches, tried from left to right.
     *
     * <p>Every alternative binds the same locals.
     *
     * @param alternatives the patterns, copied on construction
     * @param type the type of the tested value
     * @param span the span of the pattern
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Or(@NotNull @Unmodifiable List<HirPattern> alternatives, @NotNull CheckType type,
              @NotNull Span span) implements HirPattern {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         * @throws IllegalArgumentException if there are fewer than two alternatives
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Or {
            Objects.requireNonNull(alternatives, "alternatives");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            alternatives = List.copyOf(alternatives);
            if (alternatives.size() < 2) {
                throw new IllegalArgumentException("alternatives are at least two");
            }
        }
    }

    /**
     * Stands for a pattern that could not be typed; it exists only where a diagnostic was reported.
     *
     * @param span the span of the source it replaces
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Error(@NotNull Span span) implements HirPattern {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code span} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Error {
            Objects.requireNonNull(span, "span");
        }

        /**
         * Returns the type of the tested value.
         *
         * @return {@link CheckType#ERROR}
         */
        @NotNull
        @Override
        public CheckType type() {
            return CheckType.ERROR;
        }
    }
}
