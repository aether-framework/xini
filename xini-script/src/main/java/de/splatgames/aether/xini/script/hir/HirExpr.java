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
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.CapabilityFunction;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Describes one typed expression of a checked script body.
 *
 * <p>A tree handed out by the type checker satisfies these invariants:
 * <ul>
 *   <li>no {@link #type()} contains an inference variable; a type that stayed unsolved is
 *       {@link CheckType#ERROR};</li>
 *   <li>a call, a construction and an access that evaluate an operand of type {@link CheckType#NEVER} have that type
 *       themselves, because they never yield a value;</li>
 *   <li>a node whose type has an error exists only because a diagnostic was reported for the body;</li>
 *   <li>the number of nodes on the longest path from the root, statements included, is bounded by the type checker's
 *       depth limit, so the structural {@code equals}, {@code hashCode} and {@code toString} of the records recurse
 *       only that deep.</li>
 * </ul>
 *
 * <h2>Equality</h2>
 * Nodes compare structurally, spans included. Two independent checks of the same text therefore yield equal trees.
 *
 * <h2>Thread safety</h2>
 * Every permitted record is immutable, so a tree can be shared between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HirStmt
 * @see HirPattern
 */
@ApiStatus.Experimental
public sealed interface HirExpr permits HirExpr.Literal, HirExpr.Unit, HirExpr.Local, HirExpr.Constant,
        HirExpr.Symbol, HirExpr.Unary, HirExpr.Binary, HirExpr.Block, HirExpr.If, HirExpr.Call, HirExpr.Return,
        HirExpr.ListOf, HirExpr.MapOf, HirExpr.TupleOf, HirExpr.OptionalOf, HirExpr.ResultOf, HirExpr.StructOf,
        HirExpr.VariantOf, HirExpr.Field, HirExpr.Index, HirExpr.Coalesce, HirExpr.Interpolation,
        HirExpr.CallMethod, HirExpr.CallBuiltin, HirExpr.UpdateBuiltin, HirExpr.FunctionValue,
        HirExpr.CallValue, HirExpr.Closure, HirExpr.Try, HirExpr.Loop,
        HirExpr.While, HirExpr.ForEach, HirExpr.ForRange, HirExpr.Break, HirExpr.Continue,
        HirExpr.Match, HirExpr.Matches, HirExpr.Error, HirExpr.KeyRead, HirExpr.SectionRead,
        HirExpr.CallHost, HirExpr.CallCapability {

    /**
     * Returns the type of the expression.
     *
     * @return a resolved checker type, never {@code null}
     */
    @NotNull
    CheckType type();

    /**
     * Returns the source span of the expression.
     *
     * @return the span, never {@code null}
     */
    @NotNull
    Span span();

    /**
     * Holds a literal after adaptation to its type.
     *
     * @param value the conformed value; its type is the atom of {@code type}
     * @param type the atom type of the literal
     * @param span the span of the literal, a leading minus sign included
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Literal(@NotNull XiniValue value, @NotNull CheckType type, @NotNull Span span) implements HirExpr {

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
                throw new IllegalArgumentException("a literal has an atom type");
            }
            if (!value.type().equals(type.atom())) {
                throw new IllegalArgumentException("the literal value is not of its node type");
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
     * Holds the value {@code ()}.
     *
     * @param span the span of the expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Unit(@NotNull Span span) implements HirExpr {

        /**
         * Validates the span.
         *
         * @throws NullPointerException if {@code span} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Unit {
            Objects.requireNonNull(span, "span");
        }

        /**
         * Returns the unit type.
         *
         * @return {@link CheckType#UNIT}
         */
        @NotNull
        @Override
        public CheckType type() {
            return CheckType.UNIT;
        }
    }

    /**
     * Reads a local variable or parameter.
     *
     * @param local the read local
     * @param type the type of the local
     * @param span the span of the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Local(@NotNull LocalId local, @NotNull CheckType type, @NotNull Span span) implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Local {
            Objects.requireNonNull(local, "local");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Reads a {@code const} item.
     *
     * @param item the constant's declaration
     * @param type the declared type of the constant
     * @param span the span of the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Constant(@NotNull XiniSymbol.Item item, @NotNull CheckType type, @NotNull Span span)
            implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if {@code item} is not a {@code const} item
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Constant {
            Objects.requireNonNull(item, "item");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            if (item.kind() != ItemKind.CONST) {
                throw new IllegalArgumentException("a constant node names a const item: " + item.kind());
            }
        }
    }

    /**
     * Reads a preprocessor symbol, whose value is fixed for the whole load.
     *
     * @param symbol the symbol; it carries no value
     * @param value the symbol's value; for an integer symbol conformed to the adapted type
     * @param type the type of the value
     * @param span the span of the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Symbol(@NotNull XiniSymbol.Constant symbol, @NotNull XiniValue value, @NotNull CheckType type,
                  @NotNull Span span) implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if {@code type} is not an atom or {@code value} is not of that atom
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Symbol {
            Objects.requireNonNull(symbol, "symbol");
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            if (type.form() != CheckType.Form.ATOM) {
                throw new IllegalArgumentException("a symbol has an atom type");
            }
            if (!value.type().equals(type.atom())) {
                throw new IllegalArgumentException("the symbol value is not of its node type");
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
            return "Symbol[symbol=" + this.symbol + ", type=" + this.type + ", span=" + this.span + "]";
        }
    }

    /**
     * Applies a prefix operator.
     *
     * @param operator the operator
     * @param operand the operand
     * @param type the result type
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Unary(@NotNull UnaryOperator operator, @NotNull HirExpr operand, @NotNull CheckType type,
                 @NotNull Span span) implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Unary {
            Objects.requireNonNull(operator, "operator");
            Objects.requireNonNull(operand, "operand");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Applies an infix operator.
     *
     * <p>The type is the operand type for arithmetic, bitwise operators and shifts (the left operand's type for a
     * shift) and {@code boolean} for comparisons, {@code &&} and {@code ||}.
     *
     * @param operator the operator
     * @param left the left operand
     * @param right the right operand
     * @param type the result type
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Binary(@NotNull BinaryOperator operator, @NotNull HirExpr left, @NotNull HirExpr right,
                  @NotNull CheckType type, @NotNull Span span) implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Binary {
            Objects.requireNonNull(operator, "operator");
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
        }

        /**
         * Compares two operations component by component. A chain of operations is walked in a loop, since it is as
         * deep as it has operators.
         *
         * @param other the object to compare with
         * @return {@code true} if {@code other} is an equal operation
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            HirExpr mine = this;
            Object theirs = other;
            while (mine instanceof final Binary first && theirs instanceof final Binary second) {
                if (first == second) {
                    return true;
                }
                if (first.operator != second.operator || !first.right.equals(second.right)
                        || !first.type.equals(second.type) || !first.span.equals(second.span)) {
                    return false;
                }
                mine = first.left;
                theirs = second.left;
            }
            return !(mine instanceof Binary) && mine.equals(theirs);
        }

        /**
         * Returns a hash over all components, computed in a loop along a chain of operations.
         *
         * @return the hash code
         */
        @Override
        public int hashCode() {
            int hash = 0;
            HirExpr node = this;
            while (node instanceof final Binary link) {
                hash = 31 * hash + Objects.hash(link.operator, link.right, link.type, link.span);
                node = link.left;
            }
            return 31 * hash + node.hashCode();
        }

        /**
         * Returns the form that a record has, written in a loop along a chain of operations.
         *
         * @return the operation with its operands
         */
        @NotNull
        @Override
        public String toString() {
            final StringBuilder text = new StringBuilder();
            final List<Binary> links = new ArrayList<>();
            HirExpr node = this;
            while (node instanceof final Binary link) {
                text.append("Binary[operator=").append(link.operator).append(", left=");
                links.add(link);
                node = link.left;
            }
            text.append(node);
            for (int index = links.size() - 1; index >= 0; index--) {
                final Binary link = links.get(index);
                text.append(", right=").append(link.right).append(", type=").append(link.type)
                        .append(", span=").append(link.span).append(']');
            }
            return text.toString();
        }
    }

    /**
     * Runs statements in order and yields the value of an optional tail expression.
     *
     * @param statements the statements, copied on construction
     * @param tail the value expression, or {@code null} when the block ends in a statement
     * @param type the type of the block: the tail's type, {@code ()}, or {@code never} when the block ends in a
     *             statement that never returns
     * @param span the span of the block, braces included
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Block(@NotNull @Unmodifiable List<HirStmt> statements, @Nullable HirExpr tail, @NotNull CheckType type,
                 @NotNull Span span) implements HirExpr {

        /**
         * Validates the components and copies the statement list.
         *
         * @throws NullPointerException if a component other than {@code tail} or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Block {
            Objects.requireNonNull(statements, "statements");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            statements = List.copyOf(statements);
        }
    }

    /**
     * Selects one of several blocks by condition.
     *
     * <p>The branches are a flat list, so a chain of {@code else if} of any length adds one level to the tree. The
     * conditions are evaluated in order until one holds; the {@code otherwise} block runs when none does. Without an
     * {@code otherwise} block the type is {@code ()}.
     *
     * @param branches the conditional branches in source order, at least one, copied on construction
     * @param otherwise the {@code else} block, or {@code null}
     * @param type the type of the whole expression
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record If(@NotNull @Unmodifiable List<Branch> branches, @Nullable Block otherwise, @NotNull CheckType type,
              @NotNull Span span) implements HirExpr {

        /**
         * Validates the components and copies the branch list.
         *
         * @throws NullPointerException if a component other than {@code otherwise} or an element is {@code null}
         * @throws IllegalArgumentException if {@code branches} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public If {
            Objects.requireNonNull(branches, "branches");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            branches = List.copyOf(branches);
            if (branches.isEmpty()) {
                throw new IllegalArgumentException("an if has at least one branch");
            }
        }

        /**
         * Pairs a condition with the block it guards.
         *
         * @param condition the {@code boolean} condition
         * @param block the guarded block
         * @author Erik Pförtner
         * @since 0.1.0
         */
        @ApiStatus.Experimental
        public record Branch(@NotNull HirExpr condition, @NotNull Block block) {

            /**
             * Validates the components.
             *
             * @throws NullPointerException if a component is {@code null}
             */
            @SuppressWarnings("RequireJavadocComplete")
            public Branch {
                Objects.requireNonNull(condition, "condition");
                Objects.requireNonNull(block, "block");
            }
        }
    }

    /**
     * Calls an item function directly.
     *
     * @param function the called {@code fn} item
     * @param arguments the arguments in parameter order, copied on construction
     * @param type the result type of the function
     * @param span the span of the whole call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Call(@NotNull XiniSymbol.Item function, @NotNull @Unmodifiable List<HirExpr> arguments,
                @NotNull CheckType type, @NotNull Span span) implements HirExpr {

        /**
         * Validates the components and copies the argument list.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         * @throws IllegalArgumentException if {@code function} is not an {@code fn} item
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Call {
            Objects.requireNonNull(function, "function");
            Objects.requireNonNull(arguments, "arguments");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            arguments = List.copyOf(arguments);
            if (function.kind() != ItemKind.FN) {
                throw new IllegalArgumentException("a call names an fn item: " + function.kind());
            }
        }
    }

    /**
     * Leaves the enclosing function.
     *
     * @param value the returned value, or {@code null} for {@code return;}
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Return(@Nullable HirExpr value, @NotNull Span span) implements HirExpr {

        /**
         * Validates the span.
         *
         * @throws NullPointerException if {@code span} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Return {
            Objects.requireNonNull(span, "span");
        }

        /**
         * Returns the type of an expression that never yields a value.
         *
         * @return {@link CheckType#NEVER}
         */
        @NotNull
        @Override
        public CheckType type() {
            return CheckType.NEVER;
        }
    }

    /**
     * Builds a list.
     *
     * @param elements the elements in source order, copied on construction
     * @param type the type of the value, or {@link CheckType#NEVER} when an operand never yields
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record ListOf(@NotNull @Unmodifiable List<HirExpr> elements, @NotNull CheckType type,
                  @NotNull Span span) implements HirExpr {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ListOf {
            Objects.requireNonNull(elements, "elements");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            elements = List.copyOf(elements);
        }
    }

    /**
     * Builds a map.
     *
     * <p>The entries are applied in source order, so a later entry replaces an earlier one with an equal key.
     *
     * @param entries the entries in source order, copied on construction
     * @param type the type of the value, or {@link CheckType#NEVER} when an operand never yields
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record MapOf(@NotNull @Unmodifiable List<Entry> entries, @NotNull CheckType type,
                 @NotNull Span span) implements HirExpr {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component or an entry is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public MapOf {
            Objects.requireNonNull(entries, "entries");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            entries = List.copyOf(entries);
        }

        /**
         * Pairs a key with its value.
         *
         * @param key the key, evaluated first
         * @param value the value
         * @author Erik Pförtner
         * @since 0.1.0
         */
        @ApiStatus.Experimental
        public record Entry(@NotNull HirExpr key, @NotNull HirExpr value) {

            /**
             * Validates the components.
             *
             * @throws NullPointerException if a component is {@code null}
             */
            @SuppressWarnings("RequireJavadocComplete")
            public Entry {
                Objects.requireNonNull(key, "key");
                Objects.requireNonNull(value, "value");
            }
        }
    }

    /**
     * Builds a tuple.
     *
     * @param elements the elements in source order, at least two, copied on construction
     * @param type the type of the value, or {@link CheckType#NEVER} when an operand never yields
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record TupleOf(@NotNull @Unmodifiable List<HirExpr> elements, @NotNull CheckType type,
                   @NotNull Span span) implements HirExpr {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         * @throws IllegalArgumentException if there are fewer than two elements
         */
        @SuppressWarnings("RequireJavadocComplete")
        public TupleOf {
            Objects.requireNonNull(elements, "elements");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            elements = List.copyOf(elements);
            if (elements.size() < 2) {
                throw new IllegalArgumentException("a tuple has at least two elements: " + elements.size());
            }
        }
    }

    /**
     * Builds an optional value.
     *
     * @param value the value of {@code Some}, or {@code null} for {@code None}
     * @param type the type of the value, or {@link CheckType#NEVER} when an operand never yields
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record OptionalOf(@Nullable HirExpr value, @NotNull CheckType type,
                      @NotNull Span span) implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code type} or {@code span} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OptionalOf {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Builds a result.
     *
     * @param ok whether the value is the success of {@code Ok} rather than the error of {@code Err}
     * @param value the success or the error
     * @param type the type of the value, or {@link CheckType#NEVER} when an operand never yields
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record ResultOf(boolean ok, @NotNull HirExpr value, @NotNull CheckType type,
                    @NotNull Span span) implements HirExpr {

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
     * Gives one declared field its value.
     *
     * @param index the position of the field in its declaration
     * @param value the value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record FieldValue(int index, @NotNull HirExpr value) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code index} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public FieldValue {
            Objects.requireNonNull(value, "value");
            if (index < 0) {
                throw new IllegalArgumentException("negative field index: " + index);
            }
        }
    }

    /**
     * Builds a struct value.
     *
     * <p>The field values are evaluated in source order and the base last. Every field that the list leaves out comes
     * from the base, so without a base the list holds every declared field exactly once.
     *
     * @param declaration the struct
     * @param fields the given fields in source order, copied on construction
     * @param base the value that supplies the other fields, or {@code null}
     * @param type the type of the value, or {@link CheckType#NEVER} when an operand never yields
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record StructOf(@NotNull XiniSymbol.Item declaration, @NotNull @Unmodifiable List<FieldValue> fields,
                    @Nullable HirExpr base, @NotNull CheckType type, @NotNull Span span) implements HirExpr {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component other than {@code base} or a field is {@code null}
         * @throws IllegalArgumentException if {@code declaration} is not a struct
         */
        @SuppressWarnings("RequireJavadocComplete")
        public StructOf {
            Objects.requireNonNull(declaration, "declaration");
            Objects.requireNonNull(fields, "fields");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            fields = List.copyOf(fields);
            if (declaration.kind() != ItemKind.STRUCT) {
                throw new IllegalArgumentException("a struct value names a struct: " + declaration.kind());
            }
        }
    }

    /**
     * Builds an enum value.
     *
     * @param declaration the enum
     * @param variant the position of the variant in the declaration
     * @param fields the payload in source order, copied on construction; empty for a variant without a payload
     * @param type the type of the value, or {@link CheckType#NEVER} when an operand never yields
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record VariantOf(@NotNull XiniSymbol.Item declaration, int variant,
                     @NotNull @Unmodifiable List<FieldValue> fields, @NotNull CheckType type,
                     @NotNull Span span) implements HirExpr {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component or a field is {@code null}
         * @throws IllegalArgumentException if {@code declaration} is not an enum or {@code variant} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public VariantOf {
            Objects.requireNonNull(declaration, "declaration");
            Objects.requireNonNull(fields, "fields");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            fields = List.copyOf(fields);
            if (declaration.kind() != ItemKind.ENUM) {
                throw new IllegalArgumentException("a variant value names an enum: " + declaration.kind());
            }
            if (variant < 0) {
                throw new IllegalArgumentException("negative variant index: " + variant);
            }
        }
    }

    /**
     * Reads a field of a struct or a position of a tuple.
     *
     * @param receiver the struct or tuple
     * @param index the position of the field in its declaration, or the position in the tuple
     * @param type the type of the value, or {@link CheckType#NEVER} when an operand never yields
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Field(@NotNull HirExpr receiver, int index, @NotNull CheckType type,
                 @NotNull Span span) implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if {@code index} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Field {
            Objects.requireNonNull(receiver, "receiver");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            if (index < 0) {
                throw new IllegalArgumentException("negative field index: " + index);
            }
        }
    }

    /**
     * Reads an element of a list or the value of a map key.
     *
     * @param receiver the list or map, evaluated first
     * @param index the position, or the key
     * @param type the type of the value, or {@link CheckType#NEVER} when an operand never yields
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Index(@NotNull HirExpr receiver, @NotNull HirExpr index, @NotNull CheckType type,
                 @NotNull Span span) implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Index {
            Objects.requireNonNull(receiver, "receiver");
            Objects.requireNonNull(index, "index");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Takes the value of an optional or a result, or an alternative when there is none.
     *
     * <p>The right side is evaluated only when the left side is {@code None} or {@code Err}. When the right side has
     * the unwrapped type, the node has that type as well. When the right side is of the same form as the left one, the
     * node has the type of the left side and nothing is unwrapped.
     *
     * @param left the optional or result
     * @param right the alternative, evaluated on demand
     * @param type the type of the value, or {@link CheckType#NEVER} when the left side never yields
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Coalesce(@NotNull HirExpr left, @NotNull HirExpr right, @NotNull CheckType type,
                    @NotNull Span span) implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Coalesce {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Joins text and displayed values to one string.
     *
     * @param parts the parts in source order, copied on construction; decoded text is a {@link Literal} of type
     *              {@code string}, and empty text is left out
     * @param span the span of the whole template
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Interpolation(@NotNull @Unmodifiable List<HirExpr> parts, @NotNull Span span) implements HirExpr {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component or a part is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Interpolation {
            Objects.requireNonNull(parts, "parts");
            Objects.requireNonNull(span, "span");
            parts = List.copyOf(parts);
        }

        /**
         * Returns the type of a template.
         *
         * @return {@link CheckType#STRING}
         */
        @NotNull
        @Override
        public CheckType type() {
            return CheckType.STRING;
        }
    }

    /**
     * Calls a method or an associated function of a struct or an enum.
     *
     * @param method the called method
     * @param arguments the arguments in declaration order, copied on construction; the receiver of a method is the
     *                  first one
     * @param type the result type of the method, or {@link CheckType#NEVER} when an argument never yields
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record CallMethod(@NotNull MethodRef method, @NotNull @Unmodifiable List<HirExpr> arguments,
                      @NotNull CheckType type, @NotNull Span span) implements HirExpr {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public CallMethod {
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(arguments, "arguments");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            arguments = List.copyOf(arguments);
        }
    }

    /**
     * Calls a function or a method that the language provides and that changes none of its arguments.
     *
     * @param function the signature of the called function or method
     * @param arguments the arguments in declaration order, copied on construction; the receiver of a method is the
     *                  first one
     * @param typeArgument the type that the call names, as {@code int} in {@code x.to<int>()}; {@code null} for a
     *                     signature without such a type parameter
     * @param type the result type, or {@link CheckType#NEVER} when the function or an argument never yields
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     * @see UpdateBuiltin
     */
    @ApiStatus.Experimental
    record CallBuiltin(@NotNull BuiltinSignature function, @NotNull @Unmodifiable List<HirExpr> arguments,
                       @Nullable CheckType typeArgument, @NotNull CheckType type, @NotNull Span span)
            implements HirExpr {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if {@code function}, {@code arguments}, {@code type} or {@code span} or an
         *         element is {@code null}
         * @throws IllegalArgumentException if {@code function} is a constant or changes its receiver
         */
        @SuppressWarnings("RequireJavadocComplete")
        public CallBuiltin {
            Objects.requireNonNull(function, "function");
            Objects.requireNonNull(arguments, "arguments");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            if (function.isMutating() || function.form() == BuiltinSignature.Form.CONSTANT) {
                throw new IllegalArgumentException("not a call that leaves its arguments alone: " + function.id());
            }
            arguments = List.copyOf(arguments);
        }
    }

    /**
     * Calls a built-in method that changes its receiver, a mutable local or a part of one, as in
     * {@code server.hosts.push("a")}.
     *
     * <p>The indexes of the steps are evaluated from left to right, then the arguments; the part changes last. Other
     * holders of the old value do not see the change.
     *
     * @param function the signature of the called method
     * @param target the local whose value changes
     * @param path the steps from the value of the local to the changed part, copied on construction; empty when the
     *             local itself is the receiver
     * @param arguments the arguments without the receiver in declaration order, copied on construction
     * @param type {@link CheckType#UNIT}, or {@link CheckType#NEVER} when an argument never yields
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     * @see CallBuiltin
     */
    @ApiStatus.Experimental
    record UpdateBuiltin(@NotNull BuiltinSignature function, @NotNull LocalId target,
                         @NotNull @Unmodifiable List<HirStmt.Update.Step> path,
                         @NotNull @Unmodifiable List<HirExpr> arguments, @NotNull CheckType type,
                         @NotNull Span span) implements HirExpr {

        /**
         * Validates the components and copies the lists.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         * @throws IllegalArgumentException if {@code function} does not change its receiver
         */
        @SuppressWarnings("RequireJavadocComplete")
        public UpdateBuiltin {
            Objects.requireNonNull(function, "function");
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(arguments, "arguments");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            if (!function.isMutating()) {
                throw new IllegalArgumentException("the method does not change its receiver: " + function.id());
            }
            path = List.copyOf(path);
            arguments = List.copyOf(arguments);
        }
    }

    /**
     * Takes an item function as a value.
     *
     * @param function the function, an {@code fn} item
     * @param type the function type of its signature
     * @param span the span of the name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record FunctionValue(@NotNull XiniSymbol.Item function, @NotNull CheckType type, @NotNull Span span)
            implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if {@code function} is not an {@code fn} item
         */
        @SuppressWarnings("RequireJavadocComplete")
        public FunctionValue {
            Objects.requireNonNull(function, "function");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            if (function.kind() != ItemKind.FN) {
                throw new IllegalArgumentException("not a function: " + function.kind());
            }
        }
    }

    /**
     * Calls the value of an expression, such as a closure held by a local.
     *
     * <p>The callee is evaluated before the arguments.
     *
     * @param callee the expression that yields the function
     * @param arguments the arguments in source order, copied on construction
     * @param type the result type of the function type, or {@link CheckType#NEVER} when the callee or an argument
     *             never yields
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record CallValue(@NotNull HirExpr callee, @NotNull @Unmodifiable List<HirExpr> arguments, @NotNull CheckType type,
                     @NotNull Span span) implements HirExpr {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public CallValue {
            Objects.requireNonNull(callee, "callee");
            Objects.requireNonNull(arguments, "arguments");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            arguments = List.copyOf(arguments);
        }
    }

    /**
     * Creates a function value from a closure expression.
     *
     * <p>The closure reads the locals of the surrounding bodies that {@code captures} lists, at the moment it is
     * created; it cannot assign them. A nested closure captures through the closure around it, so whatever it reads
     * from further outside is a capture of both.
     *
     * <p>The identities of all locals are unique in the whole body. {@code locals} lists those the closure declares
     * itself, without those of a closure nested in it.
     *
     * @param parameters the parameters in source order, copied on construction; a parameter written {@code _} has an
     *                   identity of that name that nothing reads
     * @param captures the locals of surrounding bodies that the closure reads, in the order of the first read, copied
     *                 on construction
     * @param locals every local the closure declares in index order, parameters first, copied on construction
     * @param body the body
     * @param type the function type of the closure
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Closure(@NotNull @Unmodifiable List<LocalId> parameters, @NotNull @Unmodifiable List<LocalId> captures,
                   @NotNull @Unmodifiable List<LocalId> locals, @NotNull HirExpr body, @NotNull CheckType type,
                   @NotNull Span span) implements HirExpr {

        /**
         * Validates the components and copies the lists.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         * @throws IllegalArgumentException if {@code locals} does not start with {@code parameters}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Closure {
            Objects.requireNonNull(parameters, "parameters");
            Objects.requireNonNull(captures, "captures");
            Objects.requireNonNull(locals, "locals");
            Objects.requireNonNull(body, "body");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            parameters = List.copyOf(parameters);
            captures = List.copyOf(captures);
            locals = List.copyOf(locals);
            if (locals.size() < parameters.size() || !locals.subList(0, parameters.size()).equals(parameters)) {
                throw new IllegalArgumentException("the locals of a closure start with its parameters");
            }
        }
    }

    /**
     * Takes the value of a result or an optional and leaves the body when there is none: {@code operand?}.
     *
     * @param operand the result or optional
     * @param mode what happens on {@code Err} or {@code None}
     * @param type the type of the value, or {@link CheckType#NEVER} when the operand never yields
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Try(@NotNull HirExpr operand, @NotNull Mode mode, @NotNull CheckType type, @NotNull Span span)
            implements HirExpr {

        /**
         * Says what happens when the operand has no value.
         *
         * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
         * {@code default} branch.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        @ApiStatus.Experimental
        public enum Mode {
            /**
             * The enclosing function or closure returns the {@code Err} or {@code None}.
             */
            RETURN,
            /**
             * The computed value is {@code None}.
             */
            YIELD_NONE,
            /**
             * The evaluation of the computed value ends with a run-time error that shows the {@code Err}.
             */
            TRAP,
            /**
             * The check fails with the text of the {@code Err}.
             */
            FAIL_CHECK
        }

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Try {
            Objects.requireNonNull(operand, "operand");
            Objects.requireNonNull(mode, "mode");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Repeats a block until a {@code break} leaves it.
     *
     * @param body the repeated block
     * @param type the type of the values that {@code break} carries, or {@link CheckType#NEVER} when nothing leaves
     *             the loop with a {@code break}
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Loop(@NotNull Block body, @NotNull CheckType type, @NotNull Span span) implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Loop {
            Objects.requireNonNull(body, "body");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Repeats a block as long as a condition holds.
     *
     * <p>The condition is outside the loop although it is evaluated before every round: a {@link Break} or
     * {@link Continue} in it belongs to the loop around this one.
     *
     * @param condition the condition, evaluated before every round
     * @param body the repeated block
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record While(@NotNull HirExpr condition, @NotNull Block body, @NotNull Span span) implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public While {
            Objects.requireNonNull(condition, "condition");
            Objects.requireNonNull(body, "body");
            Objects.requireNonNull(span, "span");
        }

        /**
         * Returns the type of the expression.
         *
         * @return {@link CheckType#UNIT}
         */
        @NotNull
        @Override
        public CheckType type() {
            return CheckType.UNIT;
        }
    }

    /**
     * Runs a block for every element of a list or every entry of a map.
     *
     * <p>A map yields its entries in insertion order, each as the tuple of key and value. The iterable is outside the
     * loop: a {@link Break} or {@link Continue} in it belongs to the loop around this one.
     *
     * @param element the local that holds the element in the body, or {@code null} for the pattern {@code _}
     * @param elementType the type of an element
     * @param iterable the list or map, evaluated once
     * @param body the repeated block
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record ForEach(@Nullable LocalId element, @NotNull CheckType elementType, @NotNull HirExpr iterable,
                   @NotNull Block body, @NotNull Span span) implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code elementType}, {@code iterable}, {@code body} or {@code span} is
         *         {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ForEach {
            Objects.requireNonNull(elementType, "elementType");
            Objects.requireNonNull(iterable, "iterable");
            Objects.requireNonNull(body, "body");
            Objects.requireNonNull(span, "span");
        }

        /**
         * Returns the type of the expression.
         *
         * @return {@link CheckType#UNIT}
         */
        @NotNull
        @Override
        public CheckType type() {
            return CheckType.UNIT;
        }
    }

    /**
     * Runs a block for every value of a range of integers or characters.
     *
     * <p>Both ends are outside the loop: a {@link Break} or {@link Continue} in them belongs to the loop around this
     * one.
     *
     * @param element the local that holds the value in the body, or {@code null} for the pattern {@code _}
     * @param start the first value
     * @param end the end of the range, of the type of the start
     * @param inclusive whether the end belongs to the range
     * @param body the repeated block
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record ForRange(@Nullable LocalId element, @NotNull HirExpr start, @NotNull HirExpr end, boolean inclusive,
                    @NotNull Block body, @NotNull Span span) implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code start}, {@code end}, {@code body} or {@code span} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ForRange {
            Objects.requireNonNull(start, "start");
            Objects.requireNonNull(end, "end");
            Objects.requireNonNull(body, "body");
            Objects.requireNonNull(span, "span");
        }

        /**
         * Returns the type of the expression.
         *
         * @return {@link CheckType#UNIT}
         */
        @NotNull
        @Override
        public CheckType type() {
            return CheckType.UNIT;
        }
    }

    /**
     * Leaves the innermost loop whose body holds the expression.
     *
     * <p>The condition of a {@link While}, the iterable of a {@link ForEach} and the ends of a {@link ForRange} are not
     * part of the body, so a {@code break} there leaves the loop around that one.
     *
     * @param value the value of the loop, or {@code null} for a {@code break} without one
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Break(@Nullable HirExpr value, @NotNull Span span) implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code span} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Break {
            Objects.requireNonNull(span, "span");
        }

        /**
         * Returns the type of the expression.
         *
         * @return {@link CheckType#NEVER}
         */
        @NotNull
        @Override
        public CheckType type() {
            return CheckType.NEVER;
        }
    }

    /**
     * Starts the next round of the innermost loop whose body holds the expression.
     *
     * <p>As for {@link Break}, a condition, an iterable and the ends of a range are not part of the body.
     *
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Continue(@NotNull Span span) implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Continue {
            Objects.requireNonNull(span, "span");
        }

        /**
         * Returns the type of the expression.
         *
         * @return {@link CheckType#NEVER}
         */
        @NotNull
        @Override
        public CheckType type() {
            return CheckType.NEVER;
        }
    }

    /**
     * Chooses the value of the first arm that matches.
     *
     * <p>The scrutinee is evaluated once. An arm is chosen when its pattern matches and its guard, if it has one,
     * holds; the guard and the body see the locals of the pattern. A checked match without an error has an arm for
     * every value.
     *
     * @param scrutinee the tested value
     * @param arms the arms in source order, copied on construction; empty only for a type without values
     * @param type the type of the value, or {@link CheckType#NEVER} when no arm yields
     * @param span the span of the whole expression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Match(@NotNull HirExpr scrutinee, @NotNull @Unmodifiable List<Arm> arms, @NotNull CheckType type,
                 @NotNull Span span) implements HirExpr {

        /**
         * Validates the components and copies the list.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Match {
            Objects.requireNonNull(scrutinee, "scrutinee");
            Objects.requireNonNull(arms, "arms");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            arms = List.copyOf(arms);
        }

        /**
         * Pairs a pattern with the value of the match.
         *
         * @param pattern the tested pattern
         * @param guard the {@code boolean} condition that is evaluated after the pattern matched, or {@code null}
         * @param body the value of the match when the arm is chosen
         * @param span the span of the whole arm
         * @author Erik Pförtner
         * @since 0.1.0
         */
        @ApiStatus.Experimental
        public record Arm(@NotNull HirPattern pattern, @Nullable HirExpr guard, @NotNull HirExpr body,
                          @NotNull Span span) {

            /**
             * Validates the components.
             *
             * @throws NullPointerException if a component other than {@code guard} is {@code null}
             */
            @SuppressWarnings("RequireJavadocComplete")
            public Arm {
                Objects.requireNonNull(pattern, "pattern");
                Objects.requireNonNull(body, "body");
                Objects.requireNonNull(span, "span");
            }
        }
    }

    /**
     * Tests a value against a pattern and binds the locals of the pattern when it matches.
     *
     * <p>The expression is the condition of {@code if let} and {@code while let}. It occurs only as the direct
     * condition of an {@link If.Branch} or a {@link While}, and its locals are visible in the block of that branch or
     * loop only.
     *
     * @param value the tested value
     * @param pattern the pattern
     * @param span the span from {@code let} to the end of the value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Matches(@NotNull HirExpr value, @NotNull HirPattern pattern, @NotNull Span span) implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Matches {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(pattern, "pattern");
            Objects.requireNonNull(span, "span");
        }

        /**
         * Returns the type of the expression.
         *
         * @return {@link CheckType#BOOLEAN}
         */
        @NotNull
        @Override
        public CheckType type() {
            return CheckType.BOOLEAN;
        }
    }

    /**
     * Stands for source that could not be typed.
     *
     * <p>The node exists only where the parser or the checker reported a diagnostic, and it suppresses follow-up
     * findings about the same source.
     *
     * @param span the span of the source it replaces
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Error(@NotNull Span span) implements HirExpr {

        /**
         * Validates the span.
         *
         * @throws NullPointerException if {@code span} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Error {
            Objects.requireNonNull(span, "span");
        }

        /**
         * Returns the poison type.
         *
         * @return {@link CheckType#ERROR}
         */
        @NotNull
        @Override
        public CheckType type() {
            return CheckType.ERROR;
        }
    }

    /**
     * Reads a key of the configuration, or names a function of it.
     *
     * <p>A call of a function key is a {@link CallValue} whose callee is this node.
     *
     * @param target the key
     * @param type the type of the key, a function type for a function
     * @param span the span of the path
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record KeyRead(@NotNull ConfigurationTarget.Key target, @NotNull CheckType type, @NotNull Span span)
            implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public KeyRead {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Refers to a section of the configuration as a value.
     *
     * @param target the section
     * @param span the span of the path
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record SectionRead(@NotNull ConfigurationTarget.Section target, @NotNull Span span) implements HirExpr {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public SectionRead {
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(span, "span");
        }

        /**
         * Returns the type of a section.
         *
         * @return {@link CheckType#SECTION}
         */
        @NotNull
        @Override
        public CheckType type() {
            return CheckType.SECTION;
        }
    }

    /**
     * Calls a function that the host application supplies.
     *
     * <p>The node says what the file declares. Whether the host registers the function, and for this file, is known
     * only to the load, so a tree is the same whatever the host grants.
     *
     * @param function the declared {@code extern fn} item
     * @param arguments the arguments in parameter order, copied on construction
     * @param isVolatile whether the declaration says that equal arguments may give another result
     * @param type the result type of the declaration
     * @param span the span of the whole call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record CallHost(@NotNull XiniSymbol.Item function, @NotNull @Unmodifiable List<HirExpr> arguments,
                    boolean isVolatile, @NotNull CheckType type, @NotNull Span span) implements HirExpr {

        /**
         * Validates the components and copies the argument list.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         * @throws IllegalArgumentException if {@code function} is not an {@code extern fn} item
         */
        @SuppressWarnings("RequireJavadocComplete")
        public CallHost {
            Objects.requireNonNull(function, "function");
            Objects.requireNonNull(arguments, "arguments");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            arguments = List.copyOf(arguments);
            if (function.kind() != ItemKind.EXTERN_FN) {
                throw new IllegalArgumentException("a host call names an extern fn item: " + function.kind());
            }
        }
    }

    /**
     * Calls a function of the clock, of the random source or of the environment.
     *
     * <p>The argument of {@link CapabilityFunction#ENV_GET} is always the name of a declared variable, as one string
     * literal.
     *
     * @param function the called function
     * @param arguments the arguments in parameter order, copied on construction
     * @param type the result type of the function
     * @param span the span of the whole call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record CallCapability(@NotNull CapabilityFunction function, @NotNull @Unmodifiable List<HirExpr> arguments,
                          @NotNull CheckType type, @NotNull Span span) implements HirExpr {

        /**
         * Validates the components and copies the argument list.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         * @throws IllegalArgumentException if {@code function} reads the environment and {@code arguments} is not
         *                                  exactly one string literal
         */
        @SuppressWarnings("RequireJavadocComplete")
        public CallCapability {
            Objects.requireNonNull(function, "function");
            Objects.requireNonNull(arguments, "arguments");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(span, "span");
            arguments = List.copyOf(arguments);
            if (function == CapabilityFunction.ENV_GET && !(arguments.size() == 1
                    && arguments.getFirst() instanceof final Literal name && CheckType.STRING.equals(name.type()))) {
                throw new IllegalArgumentException("a read of the environment names one variable by a literal");
            }
        }
    }
}
