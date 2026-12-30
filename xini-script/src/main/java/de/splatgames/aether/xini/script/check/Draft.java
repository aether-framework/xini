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
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.hir.MethodRef;
import de.splatgames.aether.xini.script.hir.UnaryOperator;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.CapabilityFunction;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Holds one node of the draft tree that the checking pass builds and the resolving pass turns into the typed tree.
 *
 * <p>A draft node is mutable on purpose. Its type may still be an inference variable, and an adaptable literal gets
 * its value only after the body is finished, so the typed records cannot be created during checking. One class with a
 * kind and a few optional payload fields keeps the conversion in a single place. Children are held in source order:
 * operands for {@link Kind#UNARY} and {@link Kind#BINARY}, arguments for {@link Kind#CALL}, statements followed by an
 * optional tail for {@link Kind#BLOCK} (the flag says whether a tail is present), condition and block pairs followed by
 * an optional {@code else} block for {@link Kind#IF} (the flag says whether the block is present), and the single value
 * of the statements and of {@link Kind#RETURN}.
 *
 * <p>Fields are package-private; the class is an implementation detail of the checker and confined to its thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Draft {

    /**
     * Identifies the node shape.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Kind {
        /**
         * A literal with a value, fixed or waiting for its obligation.
         */
        LITERAL,
        /**
         * The value {@code ()}.
         */
        UNIT,
        /**
         * A read of a local.
         */
        LOCAL,
        /**
         * A read of a {@code const} item.
         */
        CONSTANT,
        /**
         * A read of a preprocessor symbol.
         */
        SYMBOL,
        /**
         * A prefix operation.
         */
        UNARY,
        /**
         * An infix operation.
         */
        BINARY,
        /**
         * A block.
         */
        BLOCK,
        /**
         * A conditional.
         */
        IF,
        /**
         * A call of an item function.
         */
        CALL,
        /**
         * A {@code return}.
         */
        RETURN,
        /**
         * A list literal; the children are the elements.
         */
        LIST,
        /**
         * A map literal; the children are key and value in turn.
         */
        MAP,
        /**
         * A tuple; the children are the elements.
         */
        TUPLE,
        /**
         * {@code Some} with its value as the only child, or {@code None} without one.
         */
        OPTIONAL,
        /**
         * {@code Ok} when the flag is set, otherwise {@code Err}; the only child is the value.
         */
        RESULT,
        /**
         * A struct literal; the children are the field values, followed by the base when the flag is set.
         */
        STRUCT,
        /**
         * An enum variant; the children are the field values.
         */
        VARIANT,
        /**
         * A pattern for a variant of {@code Value}, whose position in {@code ValueVariant} is the index; the only child
         * is the pattern of the value inside.
         */
        DYNAMIC,
        /**
         * A read of a struct field or a tuple element.
         */
        FIELD,
        /**
         * A read of a list element or a map value; the children are receiver and index.
         */
        INDEX,
        /**
         * A {@code ??}; the children are the left and the right side.
         */
        COALESCE,
        /**
         * A string with interpolations; the children are its parts.
         */
        TEMPLATE,
        /**
         * A call of a method or an associated function; the children are the arguments, the receiver first.
         */
        CALL_METHOD,
        /**
         * A call of a built-in function or method; the children are the arguments, the receiver first.
         */
        CALL_BUILTIN,
        /**
         * A call of a built-in method that changes its receiver, a part of a local; the children are the steps to the
         * part, as many as the index says, and the arguments.
         */
        UPDATE_BUILTIN,
        /**
         * An item function as a value.
         */
        FUNCTION,
        /**
         * A call of a value; the children are the callee and the arguments.
         */
        CALL_VALUE,
        /**
         * A closure; the only child is the body.
         */
        CLOSURE,
        /**
         * A {@code ?}; the only child is the operand.
         */
        TRY,
        /**
         * A {@code loop}; the only child is the body.
         */
        LOOP,
        /**
         * A {@code while}; the children are condition and body.
         */
        WHILE,
        /**
         * A {@code for} over a list or a map; the children are iterable and body.
         */
        FOR_EACH,
        /**
         * A {@code for} over a range, inclusive when the flag is set; the children are start, end and body.
         */
        FOR_RANGE,
        /**
         * A {@code break} with its value as the only child, or without one.
         */
        BREAK,
        /**
         * A {@code continue}.
         */
        CONTINUE,
        /**
         * A {@code match}; the children are the tested value and the arms. The flag says that the syntax has errors.
         */
        MATCH,
        /**
         * An arm of a {@code match}; the children are the pattern, the guard when the flag is set, and the body.
         */
        MATCH_ARM,
        /**
         * The condition of an {@code if let} or a {@code while let}; the children are the pattern and the value.
         */
        MATCHES,
        /**
         * Poison.
         */
        ERROR,
        /**
         * A read of a key, or the mention of a function in a section.
         */
        KEY_READ,
        /**
         * A section as a value.
         */
        SECTION_READ,
        /**
         * The pattern {@code _}. Patterns for literals, constants, tuples and the other values that have an expression
         * of the same form use the kind of that expression; only their parents tell that they are patterns.
         */
        WILDCARD,
        /**
         * A pattern that binds a name; the only child is the pattern behind {@code @}, if there is one.
         */
        BINDING,
        /**
         * A range in a pattern, inclusive when the flag is set; the children are its ends.
         */
        RANGE,
        /**
         * The alternatives of a pattern.
         */
        EITHER,
        /**
         * A pattern that tests a value whose type has none; the only child is the pattern.
         */
        NEVER,
        /**
         * A {@code let} statement.
         */
        LET,
        /**
         * A {@code let} statement, or the start of a loop body or closure, that takes a value apart; the children are
         * the pattern and the value.
         */
        DESTRUCTURE,
        /**
         * An assignment statement.
         */
        ASSIGN,
        /**
         * An assignment to a part of a local; the children are the steps, followed by the value.
         */
        UPDATE,
        /**
         * A step of an assignment to a field or a tuple element.
         */
        STEP_FIELD,
        /**
         * A step of an assignment to a list element or a map value; the only child is the index.
         */
        STEP_INDEX,
        /**
         * An expression statement.
         */
        EXPR,
        /**
         * An assignment to a key; the only child is the new value, or the right operand of the operator.
         */
        WRITE_KEY,
        /**
         * A call of a host function; {@link #flag} tells that its result may change.
         */
        CALL_HOST,
        /**
         * A call of a function of a capability.
         */
        CALL_CAPABILITY
    }

    /**
     * Tells how a method call can be written behind the source of a node.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    enum Postfix {
        /**
         * Nothing can be written there, because the node is no expression of its own in the source.
         */
        NONE,
        /**
         * The call follows directly.
         */
        DIRECT,
        /**
         * The call would belong to the last part of the expression only, unless parentheses are put around it.
         */
        PARENTHESES
    }

    /**
     * Node shape.
     */
    @NotNull Kind kind;
    /**
     * How a method call can be written behind the source of the node.
     *
     * @since 0.2.0
     */
    @NotNull Postfix postfix = Postfix.NONE;
    /**
     * Span of the whole expression in the source with the parentheses around it, or {@code null} for a node that is no
     * expression of its own.
     *
     * @since 0.2.0
     */
    @Nullable Span written;
    /**
     * Source span.
     */
    @NotNull final Span span;
    /**
     * Type, possibly holding inference variables until the body is finished.
     */
    @NotNull CheckType type;
    /**
     * Children in source order.
     */
    @NotNull final List<Draft> children = new ArrayList<>();
    /**
     * Value of a fixed literal or of a fixed symbol.
     */
    @Nullable XiniValue value;
    /**
     * Obligation of an adaptable literal or symbol.
     */
    @Nullable LiteralVariables.Obligation obligation;
    /**
     * Local of a read, a {@code let}, an assignment, a {@code for} or a name in a pattern.
     */
    @Nullable LocalId local;
    /**
     * Whether a {@code let} binding is mutable.
     */
    boolean mutable;
    /**
     * Item of a constant, a function, a call, a struct literal or a variant.
     */
    @Nullable XiniSymbol.Item item;
    /**
     * Method of a {@link Kind#CALL_METHOD}.
     */
    @Nullable MethodRef method;
    /**
     * Signature of a {@link Kind#CALL_BUILTIN} or {@link Kind#UPDATE_BUILTIN}.
     */
    @Nullable BuiltinSignature builtin;
    /**
     * Function of a {@link Kind#CALL_CAPABILITY}.
     */
    @Nullable CapabilityFunction capability;
    /**
     * Type that a {@link Kind#CALL_BUILTIN} names, as in {@code x.to<int>()}.
     */
    @Nullable CheckType typeArgument;
    /**
     * Effect of a {@link Kind#TRY} on a missing value.
     */
    @Nullable HirExpr.Try.Mode mode;
    /**
     * Type of the element of a {@link Kind#FOR_EACH}, or of the key of a {@link Kind#WRITE_KEY}.
     */
    @Nullable CheckType element;
    /**
     * Locals of a {@link Kind#CLOSURE}.
     */
    @Nullable LocalScopes.Frame frame;
    /**
     * Key or section of a {@link Kind#KEY_READ}, a {@link Kind#SECTION_READ} or a {@link Kind#WRITE_KEY}.
     */
    @Nullable ConfigurationTarget target;
    /**
     * Symbol of a symbol read.
     */
    @Nullable XiniSymbol.Constant symbol;
    /**
     * Binary operator.
     */
    @Nullable BinaryOperator binary;
    /**
     * Unary operator.
     */
    @Nullable UnaryOperator unary;
    /**
     * Whether a block has a tail, an {@code if} an {@code else} block or a struct literal a base; whether a result is
     * {@code Ok} and a range includes its end; whether an arm has a guard, and whether the syntax of a {@code match}
     * has errors.
     */
    boolean flag;
    /**
     * Closing brace of a written block, or {@code null} if it has none.
     *
     * @since 0.2.0
     */
    @Nullable Span closing;
    /**
     * Whether the value of a written block is the result of a function or a closure.
     *
     * @since 0.2.0
     */
    boolean result;
    /**
     * Whether {@code todo} and {@code None} mean the library where a result is missing.
     *
     * @since 0.2.0
     */
    boolean library;
    /**
     * Declaration index of a variant or of a field, position of a tuple element, or number of steps of an
     * {@link Kind#UPDATE_BUILTIN}.
     */
    int index;
    /**
     * Declaration index of each field value of a struct literal or a variant, in the order of the children.
     */
    @NotNull final List<Integer> fields = new ArrayList<>(0);

    /**
     * Stores the shape, span and type.
     *
     * @param kind node shape
     * @param span source span
     * @param type initial type
     * @throws NullPointerException if an argument is {@code null}
     */
    private Draft(@NotNull final Kind kind, @NotNull final Span span, @NotNull final CheckType type) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.span = Objects.requireNonNull(span, "span");
        this.type = Objects.requireNonNull(type, "type");
    }

    /**
     * Creates a node.
     *
     * @param kind node shape
     * @param span source span
     * @param type initial type
     * @return a new node without children
     */
    @NotNull
    static Draft of(@NotNull final Kind kind, @NotNull final Span span, @NotNull final CheckType type) {
        return new Draft(kind, span, type);
    }

    /**
     * Creates a poison node.
     *
     * @param span source span
     * @return a node of kind {@link Kind#ERROR} and type {@link CheckType#ERROR}
     */
    @NotNull
    static Draft error(@NotNull final Span span) {
        return new Draft(Kind.ERROR, span, CheckType.ERROR);
    }

    /**
     * Creates a statement or expression node with one child.
     *
     * @param kind node shape
     * @param span source span
     * @param type initial type
     * @param child the only child
     * @return a new node
     */
    @NotNull
    static Draft with(@NotNull final Kind kind, @NotNull final Span span, @NotNull final CheckType type,
                      @NotNull final Draft child) {
        final Draft draft = new Draft(kind, span, type);
        draft.children.add(child);
        return draft;
    }

    /**
     * Returns the node whose value a block passes on: the last expression of the innermost block that ends in one.
     *
     * @return that node, or this node if it is no block with a value
     * @since 0.2.0
     */
    @NotNull
    Draft valueSource() {
        Draft value = this;
        while (value.kind == Kind.BLOCK && value.flag) {
            value = value.children.getLast();
        }
        return value;
    }
}
