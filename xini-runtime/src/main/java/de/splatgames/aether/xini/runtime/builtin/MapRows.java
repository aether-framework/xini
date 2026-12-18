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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.Charges;
import de.splatgames.aether.xini.runtime.value.XiniList;
import de.splatgames.aether.xini.runtime.value.XiniMap;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Implements the methods of maps that take no function and change nothing.
 *
 * <p>Each method charges its steps, then its units, and builds its result last. A search for a key charges what
 * {@link Charges#keySteps(Object)} says, whether the key is present or not. Keys, values and entries come in insertion
 * order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MapRows {

    /**
     * Cost of a search for a key that allocates nothing.
     */
    @NotNull
    private static final BuiltinCost SEARCH = new BuiltinCost(BuiltinCost.Steps.WALKED, BuiltinCost.Allocation.NONE);

    /**
     * Cost of a search for a key with an optional result.
     */
    @NotNull
    private static final BuiltinCost LOOKUP = new BuiltinCost(
            BuiltinCost.Steps.WALKED, BuiltinCost.Allocation.COMPOSITE);

    /**
     * Cost of a list of the keys or the values.
     */
    @NotNull
    private static final BuiltinCost COPY = new BuiltinCost(
            BuiltinCost.Steps.RESULT_LENGTH, BuiltinCost.Allocation.LIST);

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private MapRows() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the methods of maps that change nothing.
     *
     * @return immutable function rows
     */
    @NotNull
    static List<BuiltinFunction> rows() {
        return List.of(
                new BuiltinFunction("Map.len", Shapes.CONSTANT, (call, cost) ->
                        ofMap(call, XiniType.INT, (context, maxLength, map) -> {
                            context.step(cost.steps().charge(0L));
                            return (long) map.size();
                        })),
                new BuiltinFunction("Map.is_empty", Shapes.CONSTANT, (call, cost) ->
                        ofMap(call, XiniType.BOOLEAN, (context, maxLength, map) -> {
                            context.step(cost.steps().charge(0L));
                            return map.isEmpty();
                        })),
                new BuiltinFunction("Map.get", LOOKUP, (call, cost) ->
                        ofMapAndKey(call, null, (context, map, key) -> {
                            context.step(cost.steps().charge(Charges.keySteps(key)));
                            final Object value = map.get(key);
                            return value == null ? XiniVariant.none() : XiniVariant.some(context, value);
                        })),
                new BuiltinFunction("Map.contains_key", SEARCH, (call, cost) ->
                        ofMapAndKey(call, XiniType.BOOLEAN, (context, map, key) -> {
                            context.step(cost.steps().charge(Charges.keySteps(key)));
                            return map.containsKey(key);
                        })),
                new BuiltinFunction("Map.keys", COPY, (call, cost) ->
                        ofMap(call, null, (context, maxLength, map) -> {
                            context.step(cost.steps().charge(map.size()));
                            return XiniList.of(context, maxLength, map.keys());
                        })),
                new BuiltinFunction("Map.values", COPY, (call, cost) ->
                        ofMap(call, null, (context, maxLength, map) -> {
                            context.step(cost.steps().charge(map.size()));
                            return XiniList.of(context, maxLength, map.values());
                        })),
                new BuiltinFunction("Map.entries",
                        new BuiltinCost(BuiltinCost.Steps.RESULT_LENGTH, BuiltinCost.Allocation.PAIRS),
                        (call, cost) -> ofMap(call, null, (context, maxLength, map) -> {
                            context.step(cost.steps().charge(map.size()));
                            return XiniList.pairs(context, maxLength, map.keys(), map.values());
                        })),
                new BuiltinFunction("Map.merge",
                        new BuiltinCost(BuiltinCost.Steps.WALKED, BuiltinCost.Allocation.MAP), MapRows::merge));
    }

    /**
     * Compiles {@code merge}: the keys of the receiver in their order, then the new keys of the argument in theirs; the
     * value of a key both maps have is the argument's.
     *
     * <p>The steps are one per entry of both maps and one per unit of every string key of both, which is what one pass
     * over the two ordered key sets reads at most; they are charged before the pass. The units of the result are
     * charged once its size is known, before it is built.
     *
     * @param call call site
     * @param cost cost of the method
     * @return code of the call
     * @throws IllegalArgumentException if the arguments are no maps of one type
     */
    @NotNull
    private static BuiltinCode merge(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        Shapes.requireCount(call, 2);
        final List<CheckType> left = entries(call, 0);
        final List<CheckType> right = entries(call, 1);
        Shapes.requireAlike(left.get(0), right.get(0));
        Shapes.requireAlike(left.get(1), right.get(1));
        final ObjectCode receiver = call.asObject(0);
        final ObjectCode argument = call.asObject(1);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final XiniMap one = (XiniMap) receiver.execute(frame, context);
            final XiniMap two = (XiniMap) argument.execute(frame, context);
            try {
                long walked = (long) one.size() + two.size();
                for (int index = 0; index < one.size(); index++) {
                    ListRows.poll(context, index);
                    walked += Charges.keySteps(one.keyAt(index));
                }
                for (int index = 0; index < two.size(); index++) {
                    ListRows.poll(context, index);
                    walked += Charges.keySteps(two.keyAt(index));
                }
                context.step(cost.steps().charge(walked));
                return one.merged(context, call.maxLength(frame), two);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Returns the key and the value type of a map argument.
     *
     * @param call call site
     * @param argument zero-based argument index
     * @return the two types
     * @throws IllegalArgumentException if the argument is no map
     */
    @NotNull
    static List<CheckType> entries(@NotNull final BuiltinCall call, final int argument) {
        final CheckType type = call.type(argument);
        if (type.form() != CheckType.Form.MAP) {
            throw new IllegalArgumentException("the function takes a map, not " + type.name());
        }
        return type.arguments();
    }

    /**
     * Compiles a method without further arguments.
     *
     * @param call call site
     * @param result scalar type of the result, or {@code null} if the result is another object
     * @param operation work of the method, which charges its steps
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode ofMap(@NotNull final BuiltinCall call, @Nullable final XiniType result,
                                     @NotNull final MapOperation operation) {
        Shapes.requireCount(call, 1);
        entries(call, 0);
        final ObjectCode receiver = call.asObject(0);
        final Span span = call.span();
        return Shapes.unboxed(result, (frame, context) -> {
            final XiniMap map = (XiniMap) receiver.execute(frame, context);
            try {
                return operation.apply(context, call.maxLength(frame), map);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a method with a key.
     *
     * @param call call site
     * @param result scalar type of the result, or {@code null} if the result is another object
     * @param operation work of the method, which charges its steps
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode ofMapAndKey(@NotNull final BuiltinCall call, @Nullable final XiniType result,
                                           @NotNull final KeyOperation operation) {
        Shapes.requireCount(call, 2);
        Shapes.requireAlike(entries(call, 0).getFirst(), call.type(1));
        final ObjectCode receiver = call.asObject(0);
        final ObjectCode argument = call.asValue(1);
        return Shapes.unboxed(result, (frame, context) -> {
            final XiniMap map = (XiniMap) receiver.execute(frame, context);
            final Object key = argument.execute(frame, context);
            return operation.apply(context, map, key);
        });
    }

    /**
     * Work of a method without further arguments.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface MapOperation {

        /**
         * Charges and computes the result.
         *
         * @param context active execution context
         * @param maxLength length limit of strings, lists and maps
         * @param map receiver
         * @return the result as a list holds it
         */
        @NotNull
        Object apply(@NotNull final ExecutionContext context, final int maxLength, @NotNull final XiniMap map);
    }

    /**
     * Work of a method with a key, which cannot fail.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface KeyOperation {

        /**
         * Charges and computes the result.
         *
         * @param context active execution context
         * @param map receiver
         * @param key the key
         * @return the result as a list holds it
         */
        @NotNull
        Object apply(@NotNull final ExecutionContext context, @NotNull final XiniMap map, @NotNull final Object key);
    }
}
