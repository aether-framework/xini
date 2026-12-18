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
import de.splatgames.aether.nodes.runtime.code.Completion;
import de.splatgames.aether.nodes.runtime.code.LongCode;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.runtime.code.StatementCode;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.value.IntegerKind;
import de.splatgames.aether.xini.runtime.value.IntegerType;
import de.splatgames.aether.xini.runtime.value.Integers;
import de.splatgames.aether.xini.runtime.value.XiniList;
import de.splatgames.aether.xini.runtime.value.XiniMap;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Compiles the loops of one unit and the jumps that leave them.
 *
 * <p>Every form charges one step per turn that runs: after the condition holds or the next element is known, and before
 * the element is bound and the body runs. A loop therefore never runs without a limit, and one without a turn costs
 * nothing.
 *
 * <p>A loop is a statement that completes normally when it ends. The value of a {@code break} travels in a slot of its
 * own, because any call in between overwrites the return register. The condition of a {@code while}, the iterated value
 * and the ends of a range belong to the loop around, so a jump inside them leaves that one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Loops {

    /**
     * Last code point below the surrogates.
     */
    private static final long BEFORE_SURROGATES = 0xD7FFL;

    /**
     * First code point above the surrogates.
     */
    private static final long AFTER_SURROGATES = 0xE000L;

    /**
     * Compiler of the unit.
     */
    @NotNull
    private final Expressions expressions;

    /**
     * Slots of the unit.
     */
    @NotNull
    private final Slots slots;

    /**
     * Loop whose body is being compiled, or {@code null} outside every loop.
     */
    @Nullable
    private Scope scope;

    /**
     * Creates the part of a compiler that handles loops.
     *
     * @param expressions compiler of the unit
     * @param slots slots of the unit
     */
    Loops(@NotNull final Expressions expressions, @NotNull final Slots slots) {
        this.expressions = expressions;
        this.slots = slots;
    }

    /**
     * Compiles {@code loop}.
     *
     * @param node loop
     * @param result slot that receives the value of a {@code break}, or {@code null} for {@code ()} and {@code never}
     * @return code that completes normally after a {@code break}
     */
    @NotNull
    StatementCode loop(@NotNull final HirExpr.Loop node, @Nullable final Slots.Slot result) {
        final StatementCode body = this.body(node.body(), node.type(), result);
        return (frame, context) -> {
            for (;;) {
                context.step();
                final Completion completion = body.execute(frame, context);
                if (leaves(completion)) {
                    return after(completion);
                }
            }
        };
    }

    /**
     * Takes the slot for the value of a loop.
     *
     * @param node loop
     * @return the slot, or {@code null} for a loop of the type {@code ()} or {@code never}
     */
    @Nullable
    Slots.Slot result(@NotNull final HirExpr.Loop node) {
        final CheckType.Form form = node.type().form();
        return form == CheckType.Form.UNIT || form == CheckType.Form.NEVER ? null
                : this.slots.temporary(Carrier.of(node.type()));
    }

    /**
     * Compiles {@code while}.
     *
     * @param node loop
     * @return code that completes normally when the loop ends
     */
    @NotNull
    StatementCode whileLoop(@NotNull final HirExpr.While node) {
        final BooleanCode condition = this.expressions.asBoolean(node.condition());
        final StatementCode body = this.body(node.body(), CheckType.UNIT, null);
        return (frame, context) -> {
            while (condition.executeBoolean(frame, context)) {
                context.step();
                final Completion completion = body.execute(frame, context);
                if (leaves(completion)) {
                    return after(completion);
                }
            }
            return Completion.NORMAL;
        };
    }

    /**
     * Compiles {@code for} over a list or a map.
     *
     * @param node loop
     * @return code that completes normally when the loop ends
     * @throws IllegalArgumentException if the iterated value is no list or map, or the element has another type
     */
    @NotNull
    StatementCode forEach(@NotNull final HirExpr.ForEach node) {
        if (Expressions.isNever(node.iterable())) {
            final StatementCode leaving = this.expressions.asStatement(node.iterable());
            final Slots.Slot _ = this.element(node.element(), node.elementType());
            final StatementCode _ = this.body(node.body(), CheckType.UNIT, null);
            return leaving;
        }
        final CheckType type = node.iterable().type();
        final ObjectCode iterable = this.expressions.asObject(node.iterable());
        final Slots.Slot element = this.element(node.element(), node.elementType());
        final StatementCode body = this.body(node.body(), CheckType.UNIT, null);
        return switch (type.form()) {
            case LIST -> {
                requireElement(type.arguments().getFirst(), node.elementType());
                yield overList(iterable, element, body);
            }
            case MAP -> {
                requireElement(CheckType.tupleOf(type.arguments()), node.elementType());
                yield overMap(iterable, element, body);
            }
            default -> throw new IllegalArgumentException("a loop cannot visit the type " + type.name());
        };
    }

    /**
     * Compiles {@code for} over a range of integers or characters.
     *
     * @param node loop
     * @return code that completes normally when the loop ends
     * @throws IllegalArgumentException if the ends have different types or a type without ranges
     */
    @NotNull
    StatementCode forRange(@NotNull final HirExpr.ForRange node) {
        final LongCode start = this.expressions.asLong(node.start());
        final LongCode end = this.expressions.asLong(node.end());
        final CheckType type = Expressions.isNever(node.start()) ? node.end().type() : node.start().type();
        if (!Expressions.isNever(node.end()) && !node.end().type().equals(type)) {
            throw new IllegalArgumentException("a range cannot go from " + type.name() + " to "
                    + node.end().type().name());
        }
        final IntegerKind kind = type.form() == CheckType.Form.NEVER ? IntegerKind.I64 : rangeKind(type);
        final boolean chars = type.equals(CheckType.CHAR);
        final boolean inclusive = node.inclusive();
        final Slots.Slot element = this.slots.declareOptional(node.element(),
                type.form() == CheckType.Form.NEVER ? null : Carrier.LONG);
        final int slot = element == null ? -1 : element.index();
        final StatementCode body = this.body(node.body(), CheckType.UNIT, null);
        return (frame, context) -> {
            long current = start.executeLong(frame, context);
            final long last = end.executeLong(frame, context);
            final int order = Integers.compare(kind, current, last);
            if (order > 0 || order == 0 && !inclusive) {
                return Completion.NORMAL;
            }
            for (;;) {
                context.step();
                if (slot >= 0) {
                    frame.setLong(slot, current);
                }
                final Completion completion = body.execute(frame, context);
                if (leaves(completion)) {
                    return after(completion);
                }
                // compared before counting, so the greatest value of a type can be the last one
                if (current == last) {
                    return Completion.NORMAL;
                }
                current = chars && current == BEFORE_SURROGATES ? AFTER_SURROGATES : current + 1L;
                if (current == last && !inclusive) {
                    return Completion.NORMAL;
                }
            }
        };
    }

    /**
     * Compiles {@code break}.
     *
     * @param node jump
     * @return code that stores the value and completes with {@link Completion#BREAK}
     * @throws IllegalArgumentException if no loop is around or its type is another one
     */
    @NotNull
    StatementCode breaking(@NotNull final HirExpr.Break node) {
        final Scope target = this.target();
        final HirExpr value = node.value();
        final CheckType type = value == null ? CheckType.UNIT : value.type();
        if (type.form() != CheckType.Form.NEVER && !type.equals(target.type)) {
            throw new IllegalArgumentException("a loop of the type " + target.type.name() + " ends with "
                    + type.name());
        }
        if (value == null) {
            return (_, _) -> Completion.BREAK;
        }
        final StatementCode code = target.result == null ? this.expressions.asStatement(value)
                : this.expressions.storing(target.result, value);
        return (frame, context) -> {
            final Completion completion = code.execute(frame, context);
            return completion == Completion.NORMAL ? Completion.BREAK : completion;
        };
    }

    /**
     * Compiles {@code continue}.
     *
     * @return code that completes with {@link Completion#CONTINUE}
     * @throws IllegalArgumentException if no loop is around
     */
    @NotNull
    StatementCode continuing() {
        final Scope _ = this.target();
        return (_, _) -> Completion.CONTINUE;
    }

    /**
     * Finds the loop a jump belongs to and records whether the jump crosses a value expression.
     *
     * @return innermost loop
     * @throws IllegalArgumentException if no loop is around
     */
    @NotNull
    private Scope target() {
        if (this.scope == null) {
            throw new IllegalArgumentException("a jump stands outside of every loop");
        }
        if (this.expressions.valueDepth() > this.scope.base) {
            this.scope.jumps = true;
        }
        return this.scope;
    }

    /**
     * Compiles the body of a loop.
     *
     * @param body block
     * @param type type of the loop
     * @param result slot that receives the value of a {@code break}, or {@code null}
     * @return code that completes with {@link Completion#BREAK} or {@link Completion#CONTINUE} however the jump left
     */
    @NotNull
    private StatementCode body(@NotNull final HirExpr.Block body, @NotNull final CheckType type,
                               @Nullable final Slots.Slot result) {
        final Scope outer = this.scope;
        final Scope inner = new Scope(this.expressions.valueDepth(), type, result);
        this.scope = inner;
        final StatementCode code = this.expressions.inner(() -> this.expressions.asStatement(body));
        this.scope = outer;
        return !inner.jumps ? code : (frame, context) -> {
            try {
                return code.execute(frame, context);
            } catch (final LoopJump jump) {
                return jump.completion();
            }
        };
    }

    /**
     * Gives the element of a loop its slot.
     *
     * @param local element, or {@code null} if the loop does not bind one
     * @param type type of the element
     * @return the slot, or {@code null} without an element
     */
    @Nullable
    private Slots.Slot element(@Nullable final LocalId local, @NotNull final CheckType type) {
        return this.slots.declareOptional(local,
                type.form() == CheckType.Form.NEVER ? null : Carrier.of(type));
    }

    /**
     * Requires the element type a loop states.
     *
     * @param visited type of what the loop visits
     * @param stated type the node gives its element
     * @throws IllegalArgumentException if the two differ
     */
    private static void requireElement(@NotNull final CheckType visited, @NotNull final CheckType stated) {
        if (!visited.equals(stated)) {
            throw new IllegalArgumentException("a loop over " + visited.name() + " binds " + stated.name());
        }
    }

    /**
     * Creates the loop over the elements of a list.
     *
     * @param iterable list, evaluated once
     * @param element slot of the element, or {@code null}
     * @param body code of one turn
     * @return the loop
     */
    @NotNull
    private static StatementCode overList(@NotNull final ObjectCode iterable, @Nullable final Slots.Slot element,
                                          @NotNull final StatementCode body) {
        return (frame, context) -> {
            final XiniList list = (XiniList) iterable.execute(frame, context);
            final int size = list.size();
            for (int index = 0; index < size; index++) {
                context.step();
                if (element != null) {
                    element.store(frame, list.get(index));
                }
                final Completion completion = body.execute(frame, context);
                if (leaves(completion)) {
                    return after(completion);
                }
            }
            return Completion.NORMAL;
        };
    }

    /**
     * Creates the loop over the entries of a map.
     *
     * @param iterable map, evaluated once
     * @param element slot of the pair of key and value, or {@code null}, in which case no pair is built
     * @param body code of one turn
     * @return the loop
     */
    @NotNull
    private static StatementCode overMap(@NotNull final ObjectCode iterable, @Nullable final Slots.Slot element,
                                         @NotNull final StatementCode body) {
        return (frame, context) -> {
            final XiniMap map = (XiniMap) iterable.execute(frame, context);
            final int size = map.size();
            for (int index = 0; index < size; index++) {
                context.step();
                if (element != null) {
                    element.store(frame, entry(context, map, index));
                }
                final Completion completion = body.execute(frame, context);
                if (leaves(completion)) {
                    return after(completion);
                }
            }
            return Completion.NORMAL;
        };
    }

    /**
     * Builds the pair of key and value a turn binds.
     *
     * @param context active execution context, charged for the pair
     * @param map visited map
     * @param index number of the entry
     * @return the pair
     */
    @NotNull
    private static XiniVariant entry(@NotNull final ExecutionContext context, @NotNull final XiniMap map,
                                     final int index) {
        return XiniVariant.tuple(context, List.of(map.keyAt(index), map.valueAt(index)));
    }

    /**
     * Finds the ordering of the values of a range.
     *
     * @param type type of the ends
     * @return kind whose ordering applies
     * @throws IllegalArgumentException if the type has no range
     */
    @NotNull
    static IntegerKind rangeKind(@NotNull final CheckType type) {
        if (type.equals(CheckType.CHAR)) {
            // a code point is no integer of the language, but it is ordered like one
            return IntegerKind.I64;
        }
        final XiniType atom = type.atom();
        if (type.form() != CheckType.Form.ATOM || atom == null || Carrier.of(type) != Carrier.LONG) {
            throw new IllegalArgumentException("the type " + type.name() + " has no range");
        }
        return IntegerType.of(atom).kind();
    }

    /**
     * Reports whether a turn was the last one.
     *
     * @param completion how the body completed
     * @return whether the loop ends
     */
    private static boolean leaves(@NotNull final Completion completion) {
        return completion == Completion.BREAK || completion == Completion.RETURN;
    }

    /**
     * Says how a loop completes after its last turn.
     *
     * @param completion how the body completed, {@link Completion#BREAK} or {@link Completion#RETURN}
     * @return completion of the loop
     */
    @NotNull
    private static Completion after(@NotNull final Completion completion) {
        return completion == Completion.BREAK ? Completion.NORMAL : completion;
    }

    /**
     * What a jump has to know about the loop around it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Scope {

        /**
         * Number of value expressions around the body of the loop.
         */
        private final int base;

        /**
         * Type of the loop, which the value of a {@code break} must have.
         */
        @NotNull
        private final CheckType type;

        /**
         * Slot that receives the value of a {@code break}, or {@code null}.
         */
        @Nullable
        private final Slots.Slot result;

        /**
         * Whether a jump stands inside a value expression of the body.
         */
        private boolean jumps;

        /**
         * Creates the scope of one loop.
         *
         * @param base number of value expressions around the body of the loop
         * @param type type of the loop
         * @param result slot that receives the value of a {@code break}, or {@code null}
         */
        private Scope(final int base, @NotNull final CheckType type, @Nullable final Slots.Slot result) {
            this.base = base;
            this.type = type;
            this.result = result;
        }
    }
}
