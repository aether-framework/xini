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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Implements the methods of lists, maps, optional values and results that take a function.
 *
 * <p>The receiver is evaluated first, then the other arguments from left to right, the function last; each runs once
 * per call. The method charges one step, then one step per element right before the call of the function for that
 * element, so a trap or a limit in the middle leaves an exact count. Each call charges its own step, level and body.
 * The units of the result are charged before the first call where its size is known, otherwise after the last call
 * and before the result is built; until then at most one element per step spent is held.
 *
 * <p>A trap of the function leaves the method as it is: it keeps its code, its location and its guest frame. Only the
 * traps of the method itself, those of the length limit, carry the location of the call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FunctionRows {

    /**
     * Cost of a walk that builds a list of a known or a found size.
     */
    @NotNull
    private static final BuiltinCost LISTED = new BuiltinCost(BuiltinCost.Steps.CALLED, BuiltinCost.Allocation.LIST);

    /**
     * Cost of a walk that builds a map.
     */
    @NotNull
    private static final BuiltinCost MAPPED = new BuiltinCost(BuiltinCost.Steps.CALLED, BuiltinCost.Allocation.MAP);

    /**
     * Cost of a walk that builds nothing.
     */
    @NotNull
    private static final BuiltinCost WALKED = new BuiltinCost(BuiltinCost.Steps.CALLED, BuiltinCost.Allocation.NONE);

    /**
     * Cost of one call whose result is wrapped anew.
     */
    @NotNull
    private static final BuiltinCost WRAPPED = new BuiltinCost(BuiltinCost.Steps.CALL,
            BuiltinCost.Allocation.COMPOSITE);

    /**
     * Cost of one call whose result is returned as it is.
     */
    @NotNull
    private static final BuiltinCost CHAINED = new BuiltinCost(BuiltinCost.Steps.CALL, BuiltinCost.Allocation.NONE);

    /**
     * Prevents instances.
     *
     * @throws AssertionError always
     */
    private FunctionRows() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the rows of this group.
     *
     * @return rows in their order of review
     */
    @NotNull
    static List<BuiltinFunction> rows() {
        return List.of(
                new BuiltinFunction("List.map", LISTED, FunctionRows::map),
                new BuiltinFunction("List.flat_map",
                        new BuiltinCost(BuiltinCost.Steps.FLATTENED, BuiltinCost.Allocation.LIST),
                        FunctionRows::flatMap),
                new BuiltinFunction("List.filter", LISTED, FunctionRows::filter),
                new BuiltinFunction("List.fold", WALKED, FunctionRows::fold),
                new BuiltinFunction("List.any", WALKED, (call, cost) -> search(call, Search.ANY)),
                new BuiltinFunction("List.all", WALKED, (call, cost) -> search(call, Search.ALL)),
                new BuiltinFunction("List.find",
                        new BuiltinCost(BuiltinCost.Steps.CALLED, BuiltinCost.Allocation.COMPOSITE),
                        (call, cost) -> search(call, Search.FIND)),
                new BuiltinFunction("List.sorted_by_key",
                        new BuiltinCost(BuiltinCost.Steps.KEYED_SORT, BuiltinCost.Allocation.LIST),
                        FunctionRows::sortedByKey),
                new BuiltinFunction("Map.map_values", MAPPED, FunctionRows::mapValues),
                new BuiltinFunction("Map.filter", MAPPED, FunctionRows::filterMap),
                new BuiltinFunction("Option.map", WRAPPED, (call, cost) -> outcome(call, Outcome.OPTION_MAP)),
                new BuiltinFunction("Option.and_then", CHAINED,
                        (call, cost) -> outcome(call, Outcome.OPTION_AND_THEN)),
                new BuiltinFunction("Result.map", WRAPPED, (call, cost) -> outcome(call, Outcome.RESULT_MAP)),
                new BuiltinFunction("Result.map_err", WRAPPED, (call, cost) -> outcome(call, Outcome.RESULT_MAP_ERR)),
                new BuiltinFunction("Result.and_then", CHAINED,
                        (call, cost) -> outcome(call, Outcome.RESULT_AND_THEN)));
    }

    /**
     * Links {@code List.map}: one call per element, the list charged first.
     *
     * @param call the call
     * @param cost cost of the row
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode map(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        final CheckType element = element(call, CheckType.Form.LIST);
        function(call, 1, List.of(element), null);
        return walk(call, (context, maxLength, span, receiver, function) -> {
            final XiniList list = (XiniList) receiver;
            context.step(1L);
            chargeList(context, list.size(), maxLength, span);
            final Object[] results = new Object[list.size()];
            for (int index = 0; index < results.length; index++) {
                ListRows.poll(context, index);
                context.step(1L);
                results[index] = function.call(context, list.get(index));
            }
            return XiniList.ofCharged(context, Arrays.asList(results));
        });
    }

    /**
     * Links {@code List.flat_map}: the elements of each returned list are charged as steps before they are copied,
     * the list after the last call.
     *
     * @param call the call
     * @param cost cost of the row
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode flatMap(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        final CheckType element = element(call, CheckType.Form.LIST);
        function(call, 1, List.of(element), CheckType.Form.LIST);
        return walk(call, (context, maxLength, span, receiver, function) -> {
            final XiniList list = (XiniList) receiver;
            context.step(1L);
            final List<Object> results = new ArrayList<>();
            for (int index = 0; index < list.size(); index++) {
                ListRows.poll(context, index);
                context.step(1L);
                final XiniList inner = (XiniList) function.call(context, list.get(index));
                requireList(context, (long) results.size() + inner.size(), maxLength, span);
                context.step(inner.size());
                results.addAll(inner.asList());
            }
            chargeList(context, results.size(), maxLength, span);
            return XiniList.ofCharged(context, results);
        });
    }

    /**
     * Links {@code List.filter}: the kept elements are charged after the last call.
     *
     * @param call the call
     * @param cost cost of the row
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode filter(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        final CheckType element = element(call, CheckType.Form.LIST);
        function(call, 1, List.of(element), CheckType.Form.ATOM);
        requireTest(call);
        return walk(call, (context, maxLength, span, receiver, function) -> {
            final XiniList list = (XiniList) receiver;
            context.step(1L);
            final List<Object> kept = new ArrayList<>();
            for (int index = 0; index < list.size(); index++) {
                ListRows.poll(context, index);
                context.step(1L);
                final Object value = list.get(index);
                if ((Boolean) function.call(context, value)) {
                    kept.add(value);
                }
            }
            chargeList(context, kept.size(), maxLength, span);
            return XiniList.ofCharged(context, kept);
        });
    }

    /**
     * Links {@code List.fold}: the start value is evaluated after the receiver and before the function.
     *
     * @param call the call
     * @param cost cost of the row
     * @return code of the call, in the form of the type of the start value
     */
    @NotNull
    private static BuiltinCode fold(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        Shapes.requireCount(call, 3);
        final CheckType element = element(call, CheckType.Form.LIST);
        final CheckType start = call.type(1);
        Shapes.requireAlike(start, call.result());
        function(call, 2, List.of(start, element), null);
        final ObjectCode receiver = call.asObject(0);
        final ObjectCode initial = call.asValue(1);
        final FunctionCode code = call.asFunction(2);
        return Shapes.resulting(call, (frame, context) -> {
            final XiniList list = (XiniList) receiver.execute(frame, context);
            Object accumulator = initial.execute(frame, context);
            final GuestFunction function = code.execute(frame, context);
            context.step(1L);
            for (int index = 0; index < list.size(); index++) {
                ListRows.poll(context, index);
                context.step(1L);
                accumulator = function.call(context, accumulator, list.get(index));
            }
            return accumulator;
        });
    }

    /**
     * Links {@code List.any}, {@code all} and {@code find}, which stop at the first answer.
     *
     * @param call the call
     * @param search the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode search(@NotNull final BuiltinCall call, @NotNull final Search search) {
        final CheckType element = element(call, CheckType.Form.LIST);
        function(call, 1, List.of(element), CheckType.Form.ATOM);
        requireTest(call);
        final XiniType result = search == Search.FIND ? null : XiniType.BOOLEAN;
        return walk(call, result, (context, maxLength, span, receiver, function) -> {
            final XiniList list = (XiniList) receiver;
            context.step(1L);
            for (int index = 0; index < list.size(); index++) {
                ListRows.poll(context, index);
                context.step(1L);
                final Object value = list.get(index);
                final boolean holds = (Boolean) function.call(context, value);
                if (holds != (search == Search.ALL)) {
                    return search == Search.FIND ? XiniVariant.some(context, value) : holds;
                }
            }
            return search == Search.FIND ? XiniVariant.none() : search == Search.ALL;
        });
    }

    /**
     * Links {@code List.sorted_by_key}: one key per element in list order, then a stable sort of the keys, whose
     * steps are charged at once before it starts.
     *
     * @param call the call
     * @param cost cost of the row
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode sortedByKey(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        final CheckType element = element(call, CheckType.Form.LIST);
        final CheckType key = function(call, 1, List.of(element), null);
        // a key of the type never is never computed, so only an empty list reaches the sort
        final ListRows.Order order = key.form() == CheckType.Form.NEVER ? null
                : ListRows.order(Shapes.atom(key), false);
        final boolean texts = XiniType.STRING.equals(key.atom());
        return walk(call, (context, maxLength, span, receiver, function) -> {
            final XiniList list = (XiniList) receiver;
            final int size = list.size();
            context.step(1L);
            chargeList(context, size, maxLength, span);
            final Object[] keys = new Object[size];
            for (int index = 0; index < size; index++) {
                ListRows.poll(context, index);
                context.step(1L);
                keys[index] = function.call(context, list.get(index));
            }
            context.step(BuiltinCost.sortCharge(size, texts ? units(context, keys) : 0L) - 1L);
            if (size < 2 || order == null) {
                return list;
            }
            final Object[] positions = new Object[size];
            for (int index = 0; index < size; index++) {
                positions[index] = index;
            }
            final Object[] sorted = MergeSort.sort(context, positions, (left, right) ->
                    order.compare(context, keys[(Integer) left], keys[(Integer) right]));
            final Object[] elements = new Object[size];
            for (int index = 0; index < size; index++) {
                ListRows.poll(context, index);
                elements[index] = list.get((Integer) sorted[index]);
            }
            return XiniList.ofCharged(context, Arrays.asList(elements));
        });
    }

    /**
     * Links {@code Map.map_values}: the keys and their order stay, the map is charged first.
     *
     * @param call the call
     * @param cost cost of the row
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode mapValues(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        requireForm(call, CheckType.Form.MAP);
        function(call, 1, List.of(call.type(0).arguments().get(1)), null);
        return walk(call, (context, maxLength, span, receiver, function) -> {
            final XiniMap map = (XiniMap) receiver;
            context.step(1L);
            chargeMap(context, map.size(), maxLength, span);
            final Object[] values = new Object[map.size()];
            for (int index = 0; index < values.length; index++) {
                ListRows.poll(context, index);
                context.step(1L);
                values[index] = function.call(context, map.valueAt(index));
            }
            return map.withValues(context, Arrays.asList(values));
        });
    }

    /**
     * Links {@code Map.filter}: the function gets the key and the value, the kept entries are charged after the last
     * call.
     *
     * @param call the call
     * @param cost cost of the row
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode filterMap(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        requireForm(call, CheckType.Form.MAP);
        function(call, 1, call.type(0).arguments(), CheckType.Form.ATOM);
        requireTest(call);
        return walk(call, (context, maxLength, span, receiver, function) -> {
            final XiniMap map = (XiniMap) receiver;
            context.step(1L);
            final List<Object> keys = new ArrayList<>();
            final List<Object> values = new ArrayList<>();
            for (int index = 0; index < map.size(); index++) {
                ListRows.poll(context, index);
                context.step(1L);
                final Object key = map.keyAt(index);
                final Object value = map.valueAt(index);
                if ((Boolean) function.call(context, key, value)) {
                    keys.add(key);
                    values.add(value);
                }
            }
            chargeMap(context, keys.size(), maxLength, span);
            return keys.size() == map.size() ? map : XiniMap.ofCharged(context, keys, values);
        });
    }

    /**
     * Links a method of an optional value or a result: at most one call, the other side passed on as it is.
     *
     * @param call the call
     * @param outcome the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode outcome(@NotNull final BuiltinCall call, @NotNull final Outcome outcome) {
        final CheckType.Form form = outcome.ordinal() < Outcome.RESULT_MAP.ordinal() ? CheckType.Form.OPTIONAL
                : CheckType.Form.RESULT;
        requireForm(call, form);
        final CheckType parameter = call.type(0).arguments().get(outcome == Outcome.RESULT_MAP_ERR ? 1 : 0);
        final boolean chained = outcome == Outcome.OPTION_AND_THEN || outcome == Outcome.RESULT_AND_THEN;
        function(call, 1, List.of(parameter), chained ? form : null);
        return walk(call, (context, maxLength, span, receiver, function) -> {
            final XiniVariant value = (XiniVariant) receiver;
            context.step(1L);
            final boolean called = outcome == Outcome.RESULT_MAP_ERR ? value.isErr() : value.isSome() || value.isOk();
            if (!called) {
                return value;
            }
            final Object result = function.call(context, value.field(0));
            return switch (outcome) {
                case OPTION_MAP -> XiniVariant.some(context, result);
                case RESULT_MAP -> XiniVariant.ok(context, result);
                case RESULT_MAP_ERR -> XiniVariant.err(context, result);
                case OPTION_AND_THEN, RESULT_AND_THEN -> result;
            };
        });
    }

    /**
     * Compiles a call whose receiver is argument 0 and whose function is argument 1, with a result held as an object.
     *
     * @param call the call
     * @param body work of one call
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode walk(@NotNull final BuiltinCall call, @NotNull final Body body) {
        return walk(call, null, body);
    }

    /**
     * Compiles a call whose receiver is argument 0 and whose function is argument 1.
     *
     * @param call the call
     * @param result type of a result held as a scalar, or {@code null} for an object
     * @param body work of one call
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode walk(@NotNull final BuiltinCall call, @Nullable final XiniType result,
                                    @NotNull final Body body) {
        Shapes.requireCount(call, 2);
        final ObjectCode receiver = call.asObject(0);
        final FunctionCode code = call.asFunction(1);
        final Span span = call.span();
        return Shapes.unboxed(result, (frame, context) -> {
            final Object value = receiver.execute(frame, context);
            final GuestFunction function = code.execute(frame, context);
            return body.run(context, call.maxLength(frame), span, value, function);
        });
    }

    /**
     * Requires the receiver to have a form, and returns its first type argument.
     *
     * @param call the call
     * @param form form of the receiver
     * @return the element, the key or the value type of the receiver
     * @throws IllegalArgumentException if the receiver has another form
     */
    @NotNull
    private static CheckType element(@NotNull final BuiltinCall call, @NotNull final CheckType.Form form) {
        requireForm(call, form);
        return call.type(0).arguments().getFirst();
    }

    /**
     * Requires the receiver to have a form.
     *
     * @param call the call
     * @param form form of the receiver
     * @throws IllegalArgumentException if the call has no receiver or one of another form
     */
    private static void requireForm(@NotNull final BuiltinCall call, @NotNull final CheckType.Form form) {
        if (call.count() == 0 || call.type(0).form() != form) {
            throw new IllegalArgumentException("the receiver of the function has another type");
        }
    }

    /**
     * Requires an argument to be a function whose parameters fit, and returns its result type.
     *
     * @param call the call
     * @param argument index of the function argument
     * @param parameters types the function is called with
     * @param result form the result must have, or {@code null} for any
     * @return the result type of the function
     * @throws IllegalArgumentException if the argument is no function, has another number of parameters, a parameter
     *         that does not fit or a result of another form
     */
    @NotNull
    private static CheckType function(@NotNull final BuiltinCall call, final int argument,
                                      @NotNull final List<CheckType> parameters,
                                      @Nullable final CheckType.Form result) {
        if (call.count() <= argument) {
            throw new IllegalArgumentException("the function takes " + (argument + 1) + " arguments, not "
                    + call.count());
        }
        final CheckType type = call.type(argument);
        if (type.form() != CheckType.Form.FUNCTION || type.arguments().size() != parameters.size() + 1) {
            throw new IllegalArgumentException("the function takes a function of " + parameters.size()
                    + " parameters, not " + type.name());
        }
        for (int index = 0; index < parameters.size(); index++) {
            Shapes.requireAlike(parameters.get(index), type.arguments().get(index));
        }
        final CheckType returned = type.arguments().getLast();
        if (result != null && returned.form() != CheckType.Form.NEVER && returned.form() != result) {
            throw new IllegalArgumentException("the function argument returns " + returned.name());
        }
        return returned;
    }

    /**
     * Requires the function argument to return {@code bool}.
     *
     * @param call the call
     * @throws IllegalArgumentException if it returns another type
     */
    private static void requireTest(@NotNull final BuiltinCall call) {
        final CheckType returned = call.type(1).arguments().getLast();
        Shapes.requireAlike(CheckType.BOOLEAN, returned);
    }

    /**
     * Charges a list and attaches the location of the call to its trap.
     *
     * @param context active execution context
     * @param size number of elements
     * @param maxLength length limit
     * @param span location of the call
     * @throws XiniTrap with {@code XINI3013} if the list is longer than the limit
     */
    private static void chargeList(@NotNull final ExecutionContext context, final long size, final int maxLength,
                                   @NotNull final Span span) {
        try {
            Charges.list(context, size, maxLength);
        } catch (final XiniTrap trap) {
            throw trap.at(span);
        }
    }

    /**
     * Checks the length of a list without a charge and attaches the location of the call to its trap.
     *
     * @param context active execution context
     * @param size number of elements
     * @param maxLength length limit
     * @param span location of the call
     * @throws XiniTrap with {@code XINI3013} if the list is longer than the limit
     */
    private static void requireList(@NotNull final ExecutionContext context, final long size, final int maxLength,
                                    @NotNull final Span span) {
        try {
            Charges.requireList(context, size, maxLength);
        } catch (final XiniTrap trap) {
            throw trap.at(span);
        }
    }

    /**
     * Charges a map and attaches the location of the call to its trap.
     *
     * @param context active execution context
     * @param size number of entries
     * @param maxLength length limit
     * @param span location of the call
     * @throws XiniTrap with {@code XINI3013} if the map is longer than the limit
     */
    private static void chargeMap(@NotNull final ExecutionContext context, final long size, final int maxLength,
                                  @NotNull final Span span) {
        try {
            Charges.map(context, size, maxLength);
        } catch (final XiniTrap trap) {
            throw trap.at(span);
        }
    }

    /**
     * Counts the UTF-16 units of string keys, polling as the walk over a list does.
     *
     * @param context active execution context
     * @param keys the keys
     * @return sum of their lengths
     */
    private static long units(@NotNull final ExecutionContext context, @NotNull final Object[] keys) {
        long units = 0L;
        for (int index = 0; index < keys.length; index++) {
            ListRows.poll(context, index);
            units += ((String) keys[index]).length();
        }
        return units;
    }

    /**
     * The methods that stop at the first answer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Search {

        /**
         * {@code any}: stops at the first element that holds.
         */
        ANY,

        /**
         * {@code all}: stops at the first element that does not hold.
         */
        ALL,

        /**
         * {@code find}: stops at the first element that holds and returns it.
         */
        FIND
    }

    /**
     * The methods of optional values and results, those of optional values first.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Outcome {

        /**
         * {@code Option.map}.
         */
        OPTION_MAP,

        /**
         * {@code Option.and_then}.
         */
        OPTION_AND_THEN,

        /**
         * {@code Result.map}.
         */
        RESULT_MAP,

        /**
         * {@code Result.map_err}.
         */
        RESULT_MAP_ERR,

        /**
         * {@code Result.and_then}.
         */
        RESULT_AND_THEN
    }

    /**
     * Work of one call, after the receiver and the function are evaluated.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Body {

        /**
         * Runs the method.
         *
         * @param context active execution context
         * @param maxLength length limit of strings, lists and maps
         * @param span location of the call, for the traps of the method itself
         * @param receiver value of the receiver
         * @param function the function argument
         * @return result, boxed as a list holds it
         */
        @NotNull
        Object run(@NotNull final ExecutionContext context, final int maxLength, @NotNull final Span span,
                   @NotNull final Object receiver, @NotNull final GuestFunction function);
    }
}
