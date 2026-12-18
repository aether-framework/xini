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

package de.splatgames.aether.xini.runtime.builtin;

import de.splatgames.aether.nodes.runtime.code.BooleanCode;
import de.splatgames.aether.nodes.runtime.code.DoubleCode;
import de.splatgames.aether.nodes.runtime.code.LongCode;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.value.FloatKind;
import de.splatgames.aether.xini.runtime.value.IntegerKind;
import de.splatgames.aether.xini.runtime.value.Integers;
import de.splatgames.aether.xini.runtime.value.Values;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Implements the free functions: the smallest and largest of two values, limits, and explicit failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PreludeRows {

    /**
     * Cost of a comparison, which walks the common beginning of two strings and is one step for other types.
     */
    @NotNull
    private static final BuiltinCost COMPARISON = new BuiltinCost(
            BuiltinCost.Steps.WALKED, BuiltinCost.Allocation.NONE);

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private PreludeRows() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the functions without a receiver.
     *
     * @return immutable function rows
     */
    @NotNull
    static List<BuiltinFunction> rows() {
        return List.of(
                new BuiltinFunction("prelude.min", COMPARISON, PreludeRows::min),
                new BuiltinFunction("prelude.max", COMPARISON, PreludeRows::max),
                new BuiltinFunction("prelude.clamp", COMPARISON, PreludeRows::clamp),
                new BuiltinFunction("prelude.fail", Shapes.CONSTANT, PreludeRows::fail),
                new BuiltinFunction("prelude.todo", Shapes.CONSTANT,
                        (call, cost) -> failing(call, cost, "not yet implemented")),
                new BuiltinFunction("prelude.unreachable", Shapes.CONSTANT,
                        (call, cost) -> failing(call, cost, "unreachable code was reached")),
                new BuiltinFunction("prelude.assert", Shapes.CONSTANT, PreludeRows::assertion),
                new BuiltinFunction("prelude.debug", Shapes.CONSTANT, PreludeRows::debug));
    }

    /**
     * Compiles the smaller of two values; equal values give the first.
     *
     * @param call call site
     * @param cost cost of the function
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode min(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        final XiniType type = Shapes.atom(call, 0);
        final IntegerKind integer = Shapes.integerKind(type);
        if (integer != null) {
            return Shapes.longsToLong(call, cost, (context, first, second) ->
                    Integers.compare(integer, second, first) < 0 ? second : first);
        }
        if (FloatKind.of(type) != null) {
            return Shapes.doublesToDouble(call, cost, (context, first, second) -> Math.min(first, second));
        }
        return Shapes.objectsToObject(call, cost, (context, first, second) ->
                Values.compare(context, type, first, second) > 0 ? second : first);
    }

    /**
     * Compiles the larger of two values; equal values give the first.
     *
     * @param call call site
     * @param cost cost of the function
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode max(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        final XiniType type = Shapes.atom(call, 0);
        final IntegerKind integer = Shapes.integerKind(type);
        if (integer != null) {
            return Shapes.longsToLong(call, cost, (context, first, second) ->
                    Integers.compare(integer, second, first) > 0 ? second : first);
        }
        if (FloatKind.of(type) != null) {
            return Shapes.doublesToDouble(call, cost, (context, first, second) -> Math.max(first, second));
        }
        return Shapes.objectsToObject(call, cost, (context, first, second) ->
                Values.compare(context, type, first, second) < 0 ? second : first);
    }

    /**
     * Compiles the value that is limited to a range.
     *
     * @param call call site with the value, the lower and the upper bound
     * @param cost cost of the function
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode clamp(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        final String message = "the lower bound is greater than the upper bound";
        final XiniType type = Shapes.atom(call, 0);
        final IntegerKind integer = Shapes.integerKind(type);
        if (integer != null) {
            return Shapes.longRangeToLong(call, cost, (context, value, low, high) -> {
                if (Integers.compare(integer, low, high) > 0) {
                    throw Shapes.failure(context, message);
                }
                if (Integers.compare(integer, value, low) < 0) {
                    return low;
                }
                return Integers.compare(integer, value, high) > 0 ? high : value;
            });
        }
        if (FloatKind.of(type) != null) {
            return Shapes.doubleRangeToDouble(call, cost, (context, value, low, high) -> {
                if (low > high) {
                    throw Shapes.failure(context, message);
                }
                // NaN in any position is the result of both
                return Math.min(Math.max(value, low), high);
            });
        }
        return Shapes.objectRangeToObject(call, cost, (context, value, low, high) -> {
            if (Values.compare(context, type, low, high) > 0) {
                throw Shapes.failure(context, message);
            }
            if (Values.compare(context, type, value, low) < 0) {
                return low;
            }
            return Values.compare(context, type, value, high) > 0 ? high : value;
        });
    }

    /**
     * Compiles a failure with a text of the script.
     *
     * @param call call site with the text
     * @param cost cost of the function
     * @return code that always traps
     */
    @NotNull
    private static BuiltinCode fail(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        return Shapes.objectToObject(call, cost, (context, message) -> {
            throw Shapes.failure(context, (String) message);
        });
    }

    /**
     * Compiles a failure with a fixed text.
     *
     * @param call call site without arguments
     * @param cost cost of the function
     * @param message text of the failure
     * @return code that always traps
     */
    @NotNull
    private static BuiltinCode failing(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                       @NotNull final String message) {
        Shapes.requireCount(call, 0);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            context.step(steps);
            throw Shapes.failure(context, message).at(span);
        });
    }

    /**
     * Compiles a check that fails with a text of the script.
     *
     * @param call call site with the condition and the text
     * @param cost cost of the function
     * @return code that traps unless the condition holds
     */
    @NotNull
    private static BuiltinCode assertion(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        Shapes.requireCount(call, 2);
        final BooleanCode condition = call.asBoolean(0);
        final ObjectCode message = call.asObject(1);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final boolean holds = condition.executeBoolean(frame, context);
            final String text = (String) message.execute(frame, context);
            context.step(steps);
            if (!holds) {
                throw Shapes.failure(context, text).at(span);
            }
            return XiniVariant.unit();
        });
    }

    /**
     * Compiles a call that evaluates its argument and shows it to nobody.
     *
     * @param call call site with the value
     * @param cost cost of the function
     * @return code that returns {@code ()}
     */
    @NotNull
    private static BuiltinCode debug(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        Shapes.requireCount(call, 1);
        final long steps = cost.steps().charge(0L);
        final XiniType type = call.type(0).atom();
        if (type != null && Shapes.integerKind(type) != null) {
            final LongCode value = call.asLong(0);
            return new BuiltinCode.OfObject((frame, context) -> {
                final long _ = value.executeLong(frame, context);
                context.step(steps);
                return XiniVariant.unit();
            });
        }
        if (type != null && FloatKind.of(type) != null) {
            final DoubleCode value = call.asDouble(0);
            return new BuiltinCode.OfObject((frame, context) -> {
                final double _ = value.executeDouble(frame, context);
                context.step(steps);
                return XiniVariant.unit();
            });
        }
        if (XiniType.BOOLEAN.equals(type)) {
            final BooleanCode value = call.asBoolean(0);
            return new BuiltinCode.OfObject((frame, context) -> {
                final boolean _ = value.executeBoolean(frame, context);
                context.step(steps);
                return XiniVariant.unit();
            });
        }
        final ObjectCode value = call.asObject(0);
        return new BuiltinCode.OfObject((frame, context) -> {
            final Object _ = value.execute(frame, context);
            context.step(steps);
            return XiniVariant.unit();
        });
    }
}
