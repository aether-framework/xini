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

package de.splatgames.aether.xini.runtime.compile;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.code.BooleanCode;
import de.splatgames.aether.nodes.runtime.code.DoubleCode;
import de.splatgames.aether.nodes.runtime.code.LongCode;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.runtime.determinism.OverflowPolicy;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.FloatKind;
import de.splatgames.aether.xini.runtime.value.Floats;
import de.splatgames.aether.xini.runtime.value.IntegerKind;
import de.splatgames.aether.xini.runtime.value.IntegerType;
import de.splatgames.aether.xini.runtime.value.Integers;
import de.splatgames.aether.xini.runtime.value.Values;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.UnaryOperator;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeRules;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Compiles unary and binary nodes.
 *
 * <p>Every operator evaluates its operands first, left before right, and attaches the location of its own node only to
 * a trap of the operation itself. A trap of an operand keeps the location it already has.
 *
 * <p>The methods are called for nodes whose type has values. One operand may still be of the type {@code never}; its
 * code then leaves the expression and the operation is not reached.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Operators {

    /**
     * Compiler of the operands.
     */
    @NotNull
    private final Expressions expressions;

    /**
     * Creates the operator compiler of one body.
     *
     * @param expressions compiler of the operands
     */
    Operators(@NotNull final Expressions expressions) {
        this.expressions = expressions;
    }

    /**
     * Compiles {@code -} and {@code !} on an integer.
     *
     * @param node unary node with an integer type
     * @return code of the result
     */
    @NotNull
    LongCode unaryLong(@NotNull final HirExpr.Unary node) {
        final LongCode operand = this.expressions.asLong(node.operand());
        final IntegerType type = IntegerType.of(atom(node.type()));
        if (node.operator() == UnaryOperator.NOT) {
            final IntegerKind kind = type.kind();
            return (frame, context) -> Integers.not(kind, operand.executeLong(frame, context));
        }
        final Span span = node.span();
        return (frame, context) -> {
            final long value = operand.executeLong(frame, context);
            try {
                return Integers.negate(context, type, OverflowPolicy.TRAP, value);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        };
    }

    /**
     * Compiles {@code -} on a floating-point number.
     *
     * @param node unary node with a floating-point type
     * @return code of the result
     */
    @NotNull
    DoubleCode unaryDouble(@NotNull final HirExpr.Unary node) {
        if (node.operator() != UnaryOperator.NEGATE) {
            throw illTyped(node.operator().symbol(), node.type());
        }
        final DoubleCode operand = this.expressions.asDouble(node.operand());
        final FloatKind kind = floatKind(node.type());
        return (frame, context) -> Floats.negate(kind, operand.executeDouble(frame, context));
    }

    /**
     * Compiles {@code !} on a boolean.
     *
     * @param node unary node with the type {@code bool}
     * @return code of the result
     */
    @NotNull
    BooleanCode unaryBoolean(@NotNull final HirExpr.Unary node) {
        if (node.operator() != UnaryOperator.NOT) {
            throw illTyped(node.operator().symbol(), node.type());
        }
        final BooleanCode operand = this.expressions.asBoolean(node.operand());
        return (frame, context) -> !operand.executeBoolean(frame, context);
    }

    /**
     * Compiles an arithmetic, bitwise or shift operator on integers.
     *
     * @param node binary node with an integer type
     * @return code of the result
     */
    @NotNull
    LongCode binaryLong(@NotNull final HirExpr.Binary node) {
        final Chain<LongCode, LongStep> chain = this.chain(node, this.expressions::asLong, link ->
                this.longStep(link.operator(), link.type(), widened(link), link.span()));
        final LongCode first = chain.first();
        final LongStep[] steps = chain.steps().toArray(LongStep[]::new);
        if (steps.length == 1) {
            return applied(first, steps[0]);
        }
        return (frame, context) -> {
            long value = first.executeLong(frame, context);
            for (final LongStep step : steps) {
                value = step.apply(frame, context, value);
            }
            return value;
        };
    }

    /**
     * Returns the right operand of a product, without the widening a unit applies to its receiver.
     *
     * <p>{@code e.u} and {@code M::u(e)} are the product of the literal {@code 1u} and the receiver, which is converted
     * to the base type with {@code to} when it is narrower. That conversion carries the span of the receiver, which a
     * written call never does, and it is the identity on the carrier when the base type holds every value of the
     * receiver's type. It is then left out, so that applying a unit costs what the product costs. Every other operand
     * is returned unchanged, and a written {@code to} keeps its charge.
     *
     * @param node binary node with an integer type
     * @return the operand to compile on the right
     */
    @NotNull
    private static HirExpr widened(@NotNull final HirExpr.Binary node) {
        final HirExpr right = node.right();
        if (node.operator() != BinaryOperator.MULTIPLY || !(node.left() instanceof final HirExpr.Literal factor)
                || !(right instanceof final HirExpr.CallBuiltin call) || !"numeric.to".equals(call.function().id())
                || call.arguments().size() != 1) {
            return right;
        }
        final XiniType unit = factor.type().atom();
        final HirExpr receiver = call.arguments().getFirst();
        final XiniType target = call.type().atom();
        final XiniType source = receiver.type().atom();
        if (unit == null || target == null || source == null || !receiver.span().equals(call.span())
                || !(unit.kind() == XiniValueKind.QUANTITY || unit.equals(XiniType.DURATION)
                || unit.equals(XiniType.SIZE))) {
            return right;
        }
        final IntegerKind to = IntegerKind.of(target);
        final IntegerKind from = IntegerKind.of(source);
        return to != null && from != null && contains(to, from) ? receiver : right;
    }

    /**
     * Compiles an arithmetic, bitwise or shift operator whose left operand is already compiled.
     *
     * @param operator operator
     * @param result integer type of the left operand and the result
     * @param left code of the left operand
     * @param second right operand
     * @param span location of the operation
     * @return code of the result
     */
    @NotNull
    LongCode binaryLong(@NotNull final BinaryOperator operator, @NotNull final CheckType result,
                        @NotNull final LongCode left, @NotNull final HirExpr second, @NotNull final Span span) {
        return applied(left, this.longStep(operator, result, second, span));
    }

    /**
     * Compiles the right operand and the operator of an operation on integers.
     *
     * @param operator operator
     * @param result integer type of the left operand and the result
     * @param second right operand
     * @param span location of the operation
     * @return the step from the value of the left operand to the result
     * @since 0.2.0
     */
    @NotNull
    private LongStep longStep(@NotNull final BinaryOperator operator, @NotNull final CheckType result,
                              @NotNull final HirExpr second, @NotNull final Span span) {
        final LongCode right = this.expressions.asLong(second);
        final IntegerType type = IntegerType.of(atom(result));
        final IntegerKind kind = type.kind();
        return switch (operator) {
            case ADD -> add(OverflowPolicy.TRAP, type, right, span);
            case ADD_WRAPPING -> add(OverflowPolicy.WRAP, type, right, span);
            case ADD_SATURATING -> add(OverflowPolicy.SATURATE, type, right, span);
            case SUBTRACT -> subtract(OverflowPolicy.TRAP, type, right, span);
            case SUBTRACT_WRAPPING -> subtract(OverflowPolicy.WRAP, type, right, span);
            case SUBTRACT_SATURATING -> subtract(OverflowPolicy.SATURATE, type, right, span);
            case MULTIPLY -> multiply(OverflowPolicy.TRAP, type, right, span);
            case MULTIPLY_WRAPPING -> multiply(OverflowPolicy.WRAP, type, right, span);
            case MULTIPLY_SATURATING -> multiply(OverflowPolicy.SATURATE, type, right, span);
            case DIVIDE -> divide(type, right, span);
            case REMAINDER -> remainder(type, right, span);
            case BIT_AND -> (frame, context, first) -> Integers.and(kind, first, right.executeLong(frame, context));
            case BIT_OR -> (frame, context, first) -> Integers.or(kind, first, right.executeLong(frame, context));
            case BIT_XOR -> (frame, context, first) -> Integers.xor(kind, first, right.executeLong(frame, context));
            case SHIFT_LEFT, SHIFT_RIGHT -> shift(operator, kind, countKind(second), right, span);
            default -> throw illTyped(operator.symbol(), result);
        };
    }

    /**
     * Compiles an arithmetic operator on floating-point numbers.
     *
     * @param node binary node with a floating-point type
     * @return code of the result
     */
    @NotNull
    DoubleCode binaryDouble(@NotNull final HirExpr.Binary node) {
        final Chain<DoubleCode, DoubleStep> chain = this.chain(node, this.expressions::asDouble, link ->
                this.doubleStep(link.operator(), link.type(), link.right()));
        final DoubleCode first = chain.first();
        final DoubleStep[] steps = chain.steps().toArray(DoubleStep[]::new);
        if (steps.length == 1) {
            return applied(first, steps[0]);
        }
        return (frame, context) -> {
            double value = first.executeDouble(frame, context);
            for (final DoubleStep step : steps) {
                value = step.apply(frame, context, value);
            }
            return value;
        };
    }

    /**
     * Compiles an arithmetic operator whose left operand is already compiled.
     *
     * @param operator operator
     * @param result floating-point type of the operands and the result
     * @param left code of the left operand
     * @param second right operand
     * @return code of the result
     */
    @NotNull
    DoubleCode binaryDouble(@NotNull final BinaryOperator operator, @NotNull final CheckType result,
                            @NotNull final DoubleCode left, @NotNull final HirExpr second) {
        return applied(left, this.doubleStep(operator, result, second));
    }

    /**
     * Compiles the right operand and the operator of an operation on floating-point numbers.
     *
     * @param operator operator
     * @param result floating-point type of the operands and the result
     * @param second right operand
     * @return the step from the value of the left operand to the result
     * @since 0.2.0
     */
    @NotNull
    private DoubleStep doubleStep(@NotNull final BinaryOperator operator, @NotNull final CheckType result,
                                  @NotNull final HirExpr second) {
        final DoubleCode right = this.expressions.asDouble(second);
        final FloatKind kind = floatKind(result);
        return switch (operator) {
            case ADD -> (frame, context, first) -> Floats.add(kind, first, right.executeDouble(frame, context));
            case SUBTRACT ->
                    (frame, context, first) -> Floats.subtract(kind, first, right.executeDouble(frame, context));
            case MULTIPLY ->
                    (frame, context, first) -> Floats.multiply(kind, first, right.executeDouble(frame, context));
            case DIVIDE -> (frame, context, first) -> Floats.divide(kind, first, right.executeDouble(frame, context));
            case REMAINDER ->
                    (frame, context, first) -> Floats.remainder(kind, first, right.executeDouble(frame, context));
            default -> throw illTyped(operator.symbol(), result);
        };
    }

    /**
     * Compiles {@code +} on strings, the only operator whose result is an object.
     *
     * @param node binary node with the type {@code string}
     * @return code of the result
     */
    @NotNull
    ObjectCode binaryObject(@NotNull final HirExpr.Binary node) {
        final Chain<ObjectCode, ObjectStep> chain = this.chain(node, this.expressions::asObject, link ->
                this.objectStep(link.operator(), link.type(), link.right(), link.span()));
        final ObjectCode first = chain.first();
        final ObjectStep[] steps = chain.steps().toArray(ObjectStep[]::new);
        if (steps.length == 1) {
            return applied(first, steps[0]);
        }
        return (frame, context) -> {
            Object value = first.execute(frame, context);
            for (final ObjectStep step : steps) {
                value = step.apply(frame, context, value);
            }
            return value;
        };
    }

    /**
     * Compiles {@code +} on strings whose left operand is already compiled.
     *
     * @param operator operator
     * @param result type of the operands and the result
     * @param left code of the left operand
     * @param second right operand
     * @param span location of the operation
     * @return code of the result
     * @throws IllegalArgumentException for any other operator or type
     */
    @NotNull
    ObjectCode binaryObject(@NotNull final BinaryOperator operator, @NotNull final CheckType result,
                            @NotNull final ObjectCode left, @NotNull final HirExpr second,
                            @NotNull final Span span) {
        return applied(left, this.objectStep(operator, result, second, span));
    }

    /**
     * Compiles the right operand of {@code +} on strings.
     *
     * @param operator operator
     * @param result type of the operands and the result
     * @param second right operand
     * @param span location of the operation
     * @return the step from the value of the left operand to the result
     * @throws IllegalArgumentException for any other operator or type
     * @since 0.2.0
     */
    @NotNull
    private ObjectStep objectStep(@NotNull final BinaryOperator operator, @NotNull final CheckType result,
                                  @NotNull final HirExpr second, @NotNull final Span span) {
        if (operator != BinaryOperator.ADD || !result.equals(CheckType.STRING)) {
            throw illTyped(operator.symbol(), result);
        }
        final ObjectCode right = this.expressions.asObject(second);
        return (frame, context, first) -> {
            final String last = (String) right.execute(frame, context);
            try {
                return Values.concat(context, Run.of(frame).environment().maxLength(), (String) first, last);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        };
    }

    /**
     * Compiles the right operand of one {@code &&} or {@code ||}.
     *
     * @param node operation
     * @return the step from the value of the left operand to the result
     * @since 0.2.0
     */
    @NotNull
    private BooleanStep shortCircuit(@NotNull final HirExpr.Binary node) {
        final BooleanCode right = this.expressions.asBoolean(node.right());
        return node.operator() == BinaryOperator.AND
                ? (frame, context, left) -> left && right.executeBoolean(frame, context)
                : (frame, context, left) -> left || right.executeBoolean(frame, context);
    }

    /**
     * Compiles an operation together with the operations that lean to the left of it, by a loop: a chain such as
     * {@code a + b + c} is as long as it is written, so neither compiling nor running it may recurse once per link.
     * The links become steps that the code of the chain applies one after the other, so a chain is one code object
     * and, apart from its operands, needs the same stack as one operation.
     *
     * @param <C> the kind of code
     * @param <S> the kind of step
     * @param outermost outermost operation
     * @param leaf compiles the operand at the far left
     * @param step compiles the right operand and the operator of one operation
     * @return the code of the leftmost operand and the steps in the order in which they are applied
     * @since 0.2.0
     */
    @NotNull
    private <C, S> Chain<C, S> chain(@NotNull final HirExpr.Binary outermost, @NotNull final Function<HirExpr, C> leaf,
                                     @NotNull final Function<HirExpr.Binary, S> step) {
        final List<HirExpr.Binary> links = new ArrayList<>();
        links.add(outermost);
        HirExpr left = outermost.left();
        while (left instanceof final HirExpr.Binary link && continues(outermost, link)) {
            this.expressions.enterLink(link);
            links.add(link);
            left = link.left();
        }
        final C first = leaf.apply(left);
        final List<S> steps = new ArrayList<>(links.size());
        for (int index = links.size() - 1; index >= 0; index--) {
            steps.add(step.apply(links.get(index)));
            if (index > 0) {
                this.expressions.leaveLink();
            }
        }
        return new Chain<>(first, steps);
    }

    /**
     * Joins the code of a left operand and one step.
     *
     * @param left code of the left operand
     * @param step the step
     * @return code of the result
     * @since 0.2.0
     */
    @NotNull
    private static LongCode applied(@NotNull final LongCode left, @NotNull final LongStep step) {
        return (frame, context) -> step.apply(frame, context, left.executeLong(frame, context));
    }

    /**
     * Joins the code of a left operand and one step.
     *
     * @param left code of the left operand
     * @param step the step
     * @return code of the result
     * @since 0.2.0
     */
    @NotNull
    private static DoubleCode applied(@NotNull final DoubleCode left, @NotNull final DoubleStep step) {
        return (frame, context) -> step.apply(frame, context, left.executeDouble(frame, context));
    }

    /**
     * Joins the code of a left operand and one step.
     *
     * @param left code of the left operand
     * @param step the step
     * @return code of the result
     * @since 0.2.0
     */
    @NotNull
    private static ObjectCode applied(@NotNull final ObjectCode left, @NotNull final ObjectStep step) {
        return (frame, context) -> step.apply(frame, context, left.execute(frame, context));
    }

    /**
     * Reports whether the left operand of an operation is a further link of its chain: an operation that is compiled
     * to code of the same kind.
     *
     * @param outermost outermost operation of the chain
     * @param link left operand
     * @return whether the loop compiles it
     * @since 0.2.0
     */
    private static boolean continues(@NotNull final HirExpr.Binary outermost, @NotNull final HirExpr.Binary link) {
        if (Expressions.isNever(link) || Carrier.of(link.type()) != Carrier.of(outermost.type())) {
            return false;
        }
        if (outermost.operator().isShortCircuit()) {
            return link.operator().isShortCircuit();
        }
        return !link.operator().isComparison() && !link.operator().isShortCircuit();
    }

    /**
     * Compiles a comparison or a short-circuit operator.
     *
     * @param node binary node with the type {@code bool}
     * @return code of the result
     */
    @NotNull
    BooleanCode binaryBoolean(@NotNull final HirExpr.Binary node) {
        final BinaryOperator operator = node.operator();
        if (operator.isShortCircuit()) {
            final Chain<BooleanCode, BooleanStep> chain =
                    this.chain(node, this.expressions::asBoolean, this::shortCircuit);
            final BooleanCode first = chain.first();
            final BooleanStep[] steps = chain.steps().toArray(BooleanStep[]::new);
            return (frame, context) -> {
                boolean value = first.executeBoolean(frame, context);
                for (final BooleanStep step : steps) {
                    value = step.apply(frame, context, value);
                }
                return value;
            };
        }
        if (!operator.isComparison()) {
            throw illTyped(operator.symbol(), node.type());
        }
        final CheckType operand = Expressions.isNever(node.left()) ? node.right().type() : node.left().type();
        return switch (Carrier.of(operand)) {
            case LONG -> this.compareLongs(node, operand);
            case DOUBLE -> this.compareDoubles(node);
            case BOOLEAN -> this.compareBooleans(node);
            case OBJECT -> this.compareObjects(node, operand);
        };
    }

    /**
     * Compiles a comparison of integers, characters, durations, sizes or quantities.
     *
     * @param node comparison node
     * @param operand type of the operands
     * @return code of the result
     */
    @NotNull
    private BooleanCode compareLongs(@NotNull final HirExpr.Binary node, @NotNull final CheckType operand) {
        final LongCode left = this.expressions.asLong(node.left());
        final LongCode right = this.expressions.asLong(node.right());
        final XiniType type = atom(operand);
        // a code point is no integer of the language, but it is ordered like one
        final IntegerKind kind = type.equals(XiniType.CHAR) ? IntegerKind.I64 : IntegerType.of(type).kind();
        final BinaryOperator operator = node.operator();
        return (frame, context) -> {
            final long first = left.executeLong(frame, context);
            return holds(operator, Integers.compare(kind, first, right.executeLong(frame, context)));
        };
    }

    /**
     * Compiles a comparison of floating-point numbers, in which no ordering and no equality holds for {@code NaN}.
     *
     * @param node comparison node
     * @return code of the result
     */
    @NotNull
    private BooleanCode compareDoubles(@NotNull final HirExpr.Binary node) {
        final DoubleCode left = this.expressions.asDouble(node.left());
        final DoubleCode right = this.expressions.asDouble(node.right());
        final BinaryOperator operator = node.operator();
        return (frame, context) -> {
            final double first = left.executeDouble(frame, context);
            final double second = right.executeDouble(frame, context);
            return switch (operator) {
                case EQUAL -> Floats.equal(first, second);
                case NOT_EQUAL -> !Floats.equal(first, second);
                case LESS -> first < second;
                case LESS_EQUAL -> first <= second;
                case GREATER -> first > second;
                default -> first >= second;
            };
        };
    }

    /**
     * Compiles {@code ==} and {@code !=} on booleans.
     *
     * @param node comparison node
     * @return code of the result
     */
    @NotNull
    private BooleanCode compareBooleans(@NotNull final HirExpr.Binary node) {
        final boolean equal = isEquality(node, CheckType.BOOLEAN);
        final BooleanCode left = this.expressions.asBoolean(node.left());
        final BooleanCode right = this.expressions.asBoolean(node.right());
        return (frame, context) -> {
            final boolean first = left.executeBoolean(frame, context);
            return (first == right.executeBoolean(frame, context)) == equal;
        };
    }

    /**
     * Compiles an equality of any objects or an order of strings, numbers without bounds, dates and times.
     *
     * @param node comparison node
     * @param operand type of the operands
     * @return code of the result
     */
    @NotNull
    private BooleanCode compareObjects(@NotNull final HirExpr.Binary node, @NotNull final CheckType operand) {
        final BinaryOperator operator = node.operator();
        if (operator != BinaryOperator.EQUAL && operator != BinaryOperator.NOT_EQUAL && TypeRules.isOrdered(operand)) {
            final XiniType type = Objects.requireNonNull(operand.atom(), "atom");
            final ObjectCode left = this.expressions.asObject(node.left());
            final ObjectCode right = this.expressions.asObject(node.right());
            return (frame, context) -> {
                final Object first = left.execute(frame, context);
                return holds(operator, Values.compare(context, type, first, right.execute(frame, context)));
            };
        }
        final boolean equal = isEquality(node, operand);
        final ObjectCode left = this.expressions.asObject(node.left());
        final ObjectCode right = this.expressions.asObject(node.right());
        return (frame, context) -> {
            final Object first = left.execute(frame, context);
            return Values.equal(context, first, right.execute(frame, context)) == equal;
        };
    }

    /**
     * Compiles one form of addition.
     *
     * @param policy what happens on overflow
     * @param type type of the operation
     * @param right right operand
     * @param span location of the operation
     * @return code of the sum
     */
    @NotNull
    private static LongStep add(@NotNull final OverflowPolicy policy, @NotNull final IntegerType type,
                                @NotNull final LongCode right,
                                @NotNull final Span span) {
        return (frame, context, first) -> {
            final long second = right.executeLong(frame, context);
            try {
                return Integers.add(context, type, policy, first, second);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        };
    }

    /**
     * Compiles one form of subtraction.
     *
     * @param policy what happens on overflow
     * @param type type of the operation
     * @param right right operand
     * @param span location of the operation
     * @return code of the difference
     */
    @NotNull
    private static LongStep subtract(@NotNull final OverflowPolicy policy, @NotNull final IntegerType type,
                                     @NotNull final LongCode right,
                                     @NotNull final Span span) {
        return (frame, context, first) -> {
            final long second = right.executeLong(frame, context);
            try {
                return Integers.subtract(context, type, policy, first, second);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        };
    }

    /**
     * Compiles one form of multiplication.
     *
     * @param policy what happens on overflow
     * @param type type of the operation
     * @param right right operand
     * @param span location of the operation
     * @return code of the product
     */
    @NotNull
    private static LongStep multiply(@NotNull final OverflowPolicy policy, @NotNull final IntegerType type,
                                     @NotNull final LongCode right,
                                     @NotNull final Span span) {
        return (frame, context, first) -> {
            final long second = right.executeLong(frame, context);
            try {
                return Integers.multiply(context, type, policy, first, second);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        };
    }

    /**
     * Compiles an integer division.
     *
     * @param type type of the operation
     * @param right right operand
     * @param span location of the operation
     * @return code of the quotient
     */
    @NotNull
    private static LongStep divide(@NotNull final IntegerType type, @NotNull final LongCode right,
                                   @NotNull final Span span) {
        return (frame, context, first) -> {
            final long second = right.executeLong(frame, context);
            try {
                return Integers.divide(context, type, first, second);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        };
    }

    /**
     * Compiles an integer remainder.
     *
     * @param type type of the operation
     * @param right right operand
     * @param span location of the operation
     * @return code of the remainder
     */
    @NotNull
    private static LongStep remainder(@NotNull final IntegerType type, @NotNull final LongCode right,
                                      @NotNull final Span span) {
        return (frame, context, first) -> {
            final long second = right.executeLong(frame, context);
            try {
                return Integers.remainder(context, type, first, second);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        };
    }

    /**
     * Compiles a shift, whose count may have another integer type than the shifted value.
     *
     * @param operator {@code <<} or {@code >>}
     * @param kind kind of the shifted value
     * @param countKind kind of the count
     * @param right count
     * @param span location of the operation
     * @return code of the shifted value
     */
    @NotNull
    private static LongStep shift(@NotNull final BinaryOperator operator, @NotNull final IntegerKind kind,
                                  @NotNull final IntegerKind countKind, @NotNull final LongCode right,
                                  @NotNull final Span span) {
        final boolean toLeft = operator == BinaryOperator.SHIFT_LEFT;
        return (frame, context, value) -> {
            final long count = right.executeLong(frame, context);
            try {
                return toLeft ? Integers.shiftLeft(context, kind, value, countKind, count)
                        : Integers.shiftRight(context, kind, value, countKind, count);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        };
    }

    /**
     * Returns the integer kind of a shift count.
     *
     * @param count right operand of a shift
     * @return kind of the right operand; any kind if that operand never completes
     */
    @NotNull
    private static IntegerKind countKind(@NotNull final HirExpr count) {
        return Expressions.isNever(count) ? IntegerKind.I64 : IntegerType.of(atom(count.type())).kind();
    }

    /**
     * Reports whether every value of one integer kind is a value of another.
     *
     * <p>A carrier of a contained kind is then already the canonical carrier of the same value in the containing kind,
     * so converting it is the identity. An unsigned 64-bit kind is contained only in itself.
     *
     * @param target the kind converted to
     * @param source the kind converted from
     * @return {@code true} if the range of {@code source} lies within the range of {@code target}
     */
    static boolean contains(@NotNull final IntegerKind target, @NotNull final IntegerKind source) {
        return target.toBigInteger(target.minCarrier()).compareTo(source.toBigInteger(source.minCarrier())) <= 0
                && source.toBigInteger(source.maxCarrier()).compareTo(target.toBigInteger(target.maxCarrier())) <= 0;
    }

    /**
     * Applies a comparison operator to the sign of a three-way comparison.
     *
     * @param operator comparison operator
     * @param order negative, zero or positive
     * @return whether the comparison holds
     */
    private static boolean holds(@NotNull final BinaryOperator operator, final int order) {
        return switch (operator) {
            case EQUAL -> order == 0;
            case NOT_EQUAL -> order != 0;
            case LESS -> order < 0;
            case LESS_EQUAL -> order <= 0;
            case GREATER -> order > 0;
            default -> order >= 0;
        };
    }

    /**
     * Tells {@code ==} from {@code !=} and refuses an ordering.
     *
     * @param node comparison node
     * @param operand type of the operands, which has no order
     * @return {@code true} for {@code ==}, {@code false} for {@code !=}
     * @throws IllegalArgumentException for any other operator
     */
    private static boolean isEquality(@NotNull final HirExpr.Binary node, @NotNull final CheckType operand) {
        return switch (node.operator()) {
            case EQUAL -> true;
            case NOT_EQUAL -> false;
            default -> throw illTyped(node.operator().symbol(), operand);
        };
    }

    /**
     * Returns the floating-point kind of a type.
     *
     * @param type {@code float} or {@code double}
     * @return its kind
     * @throws IllegalArgumentException for any other type
     */
    @NotNull
    private static FloatKind floatKind(@NotNull final CheckType type) {
        final FloatKind kind = FloatKind.of(atom(type));
        if (kind == null) {
            throw new IllegalArgumentException("not a floating-point type: " + type.name());
        }
        return kind;
    }

    /**
     * Returns the model type of a scalar type.
     *
     * @param type script type
     * @return its model type
     * @throws IllegalArgumentException if the type is no atom
     */
    @NotNull
    private static XiniType atom(@NotNull final CheckType type) {
        final XiniType atom = type.atom();
        if (atom == null) {
            throw new IllegalArgumentException("not a scalar type: " + type.name());
        }
        return atom;
    }

    /**
     * Reports an operator that the type checker does not allow on a type.
     *
     * @param operator spelling of the operator
     * @param type type it is applied to
     * @return the exception to throw
     */
    @NotNull
    static IllegalArgumentException illTyped(@NotNull final String operator, @NotNull final CheckType type) {
        return new IllegalArgumentException("the operator " + operator + " is not defined for " + type.name());
    }

    /**
     * A chain of operators in compiled form.
     *
     * @param <C> the kind of code
     * @param <S> the kind of step
     * @param first code of the operand at the far left
     * @param steps the operations, in the order in which they are applied
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Chain<C, S>(@NotNull C first, @NotNull List<S> steps) {
    }

    /**
     * One operation of a chain whose right operand is compiled.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @FunctionalInterface
    private interface LongStep {

        /**
         * Applies the operation.
         *
         * @param frame frame of the running body
         * @param context context of the execution
         * @param left value of the left operand
         * @return value of the operation
         */
        long apply(@NotNull final Frame frame, @NotNull final ExecutionContext context, final long left);
    }

    /**
     * One operation of a chain whose right operand is compiled.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @FunctionalInterface
    private interface DoubleStep {

        /**
         * Applies the operation.
         *
         * @param frame frame of the running body
         * @param context context of the execution
         * @param left value of the left operand
         * @return value of the operation
         */
        double apply(@NotNull final Frame frame, @NotNull final ExecutionContext context, final double left);
    }

    /**
     * One operation of a chain whose right operand is compiled.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @FunctionalInterface
    private interface ObjectStep {

        /**
         * Applies the operation.
         *
         * @param frame frame of the running body
         * @param context context of the execution
         * @param left value of the left operand
         * @return value of the operation
         */
        @NotNull Object apply(@NotNull final Frame frame,
                             @NotNull final ExecutionContext context, @NotNull final Object left);
    }

    /**
     * One operation of a chain whose right operand is compiled.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @FunctionalInterface
    private interface BooleanStep {

        /**
         * Applies the operation.
         *
         * @param frame frame of the running body
         * @param context context of the execution
         * @param left value of the left operand
         * @return value of the operation
         */
        boolean apply(@NotNull final Frame frame, @NotNull final ExecutionContext context, final boolean left);
    }
}
