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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.code.LongCode;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.Charges;
import de.splatgames.aether.xini.runtime.value.FloatKind;
import de.splatgames.aether.xini.runtime.value.Floats;
import de.splatgames.aether.xini.runtime.value.IntegerKind;
import de.splatgames.aether.xini.runtime.value.IntegerType;
import de.splatgames.aether.xini.runtime.value.Integers;
import de.splatgames.aether.xini.runtime.value.Values;
import de.splatgames.aether.xini.runtime.value.XiniList;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.AbstractList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.RandomAccess;

/**
 * Implements the methods of lists that take no function.
 *
 * <p>No method changes its receiver. Each one charges its steps, then its units, and builds its result last.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ListRows {

    /**
     * Cost of a walk over the list that allocates nothing.
     */
    @NotNull
    private static final BuiltinCost WALK = new BuiltinCost(BuiltinCost.Steps.WALKED, BuiltinCost.Allocation.NONE);

    /**
     * Cost of a walk over the list with an optional result.
     */
    @NotNull
    private static final BuiltinCost SEARCH = new BuiltinCost(
            BuiltinCost.Steps.WALKED, BuiltinCost.Allocation.COMPOSITE);

    /**
     * Cost of a list copied from the receiver.
     */
    @NotNull
    private static final BuiltinCost COPY = new BuiltinCost(
            BuiltinCost.Steps.RESULT_LENGTH, BuiltinCost.Allocation.LIST);

    /**
     * Cost of a list of pairs.
     */
    @NotNull
    private static final BuiltinCost PAIRS = new BuiltinCost(
            BuiltinCost.Steps.RESULT_LENGTH, BuiltinCost.Allocation.PAIRS);

    /**
     * Mask of the element index between two cancellation polls.
     */
    private static final int POLL_MASK = 4_096 - 1;

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private ListRows() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the methods of lists.
     *
     * @return immutable function rows
     */
    @NotNull
    static List<BuiltinFunction> rows() {
        return List.of(
                new BuiltinFunction("List.len", Shapes.CONSTANT, (call, cost) ->
                        ofList(call, XiniType.INT, (context, maxLength, list) -> {
                            context.step(cost.steps().charge(0L));
                            return (long) list.size();
                        })),
                new BuiltinFunction("List.is_empty", Shapes.CONSTANT, (call, cost) ->
                        ofList(call, XiniType.BOOLEAN, (context, maxLength, list) -> {
                            context.step(cost.steps().charge(0L));
                            return list.size() == 0;
                        })),
                new BuiltinFunction("List.get", Shapes.OPTIONAL, (call, cost) ->
                        ofListAndInt(call, (context, maxLength, list, index) -> at(context, cost, list, index))),
                new BuiltinFunction("List.first", Shapes.OPTIONAL, (call, cost) ->
                        ofList(call, null, (context, maxLength, list) -> at(context, cost, list, 0L))),
                new BuiltinFunction("List.last", Shapes.OPTIONAL, (call, cost) ->
                        ofList(call, null, (context, maxLength, list) -> at(context, cost, list, list.size() - 1L))),
                new BuiltinFunction("List.contains", WALK, (call, cost) ->
                        ofListAndElement(call, XiniType.BOOLEAN, (context, maxLength, list, value) ->
                                indexOf(context, cost, list, value) >= 0)),
                new BuiltinFunction("List.index_of", SEARCH, (call, cost) ->
                        ofListAndElement(call, null, (context, maxLength, list, value) -> {
                            final int index = indexOf(context, cost, list, value);
                            return index < 0 ? XiniVariant.none() : XiniVariant.some(context, (long) index);
                        })),
                new BuiltinFunction("List.concat", COPY, (call, cost) ->
                        ofLists(call, (context, maxLength, one, two) -> {
                            final long size = (long) one.size() + two.size();
                            context.step(cost.steps().charge(size));
                            Charges.list(context, size, maxLength);
                            return XiniList.ofCharged(context, new Joined(one.asList(), two.asList()));
                        })),
                new BuiltinFunction("List.slice", COPY, ListRows::slice),
                new BuiltinFunction("List.take", COPY, (call, cost) ->
                        ofListAndInt(call, (context, maxLength, list, count) ->
                                part(context, maxLength, cost, list, 0, clamped(context, cost, list, count)))),
                new BuiltinFunction("List.skip", COPY, (call, cost) ->
                        ofListAndInt(call, (context, maxLength, list, count) ->
                                part(context, maxLength, cost, list, clamped(context, cost, list, count),
                                        list.size()))),
                new BuiltinFunction("List.reverse", COPY, (call, cost) ->
                        ofList(call, null, (context, maxLength, list) -> {
                            context.step(cost.steps().charge(list.size()));
                            return XiniList.of(context, maxLength, list.asList().reversed());
                        })),
                new BuiltinFunction("List.zip", PAIRS, (call, cost) ->
                        ofLists(call, (context, maxLength, one, two) -> {
                            final int size = Math.min(one.size(), two.size());
                            context.step(cost.steps().charge(size));
                            return XiniList.pairs(context, maxLength, one.asList().subList(0, size),
                                    two.asList().subList(0, size));
                        })),
                new BuiltinFunction("List.enumerate", PAIRS, (call, cost) ->
                        ofList(call, null, (context, maxLength, list) -> {
                            context.step(cost.steps().charge(list.size()));
                            return XiniList.pairs(context, maxLength, new Indices(list.size()), list.asList());
                        })),
                new BuiltinFunction("List.sum", WALK, (call, cost) -> fold(call, cost, "sum")),
                new BuiltinFunction("List.product", WALK, (call, cost) -> fold(call, cost, "product")),
                new BuiltinFunction("List.min", SEARCH, (call, cost) -> extreme(call, cost, false)),
                new BuiltinFunction("List.max", SEARCH, (call, cost) -> extreme(call, cost, true)),
                new BuiltinFunction("List.sorted",
                        new BuiltinCost(BuiltinCost.Steps.SORT, BuiltinCost.Allocation.LIST),
                        (call, cost) -> sorted(call)),
                new BuiltinFunction("List.join",
                        new BuiltinCost(BuiltinCost.Steps.WALKED, BuiltinCost.Allocation.STRING), ListRows::join));
    }

    /**
     * Returns one element as an optional value.
     *
     * @param context active execution context
     * @param cost cost of the method
     * @param list receiver
     * @param index zero-based index
     * @return the element, or the absent value if the index lies outside
     */
    @NotNull
    private static XiniVariant at(@NotNull final ExecutionContext context, @NotNull final BuiltinCost cost,
                                  @NotNull final XiniList list, final long index) {
        context.step(cost.steps().charge(0L));
        return index < 0L || index >= list.size() ? XiniVariant.none()
                : XiniVariant.some(context, list.get((int) index));
    }

    /**
     * Searches the first element that equals a value.
     *
     * <p>The search charges one step, and for every visited element one step and the comparison.
     *
     * @param context active execution context
     * @param cost cost of the method
     * @param list receiver
     * @param value value to find
     * @return zero-based index, or {@code -1} if there is none
     */
    private static int indexOf(@NotNull final ExecutionContext context, @NotNull final BuiltinCost cost,
                               @NotNull final XiniList list, @NotNull final Object value) {
        context.step(cost.steps().charge(0L));
        for (int index = 0; index < list.size(); index++) {
            poll(context, index);
            context.step(1L);
            if (Values.equal(context, list.get(index), value)) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Compiles {@code slice}, which checks its end against the list and its start against its end.
     *
     * @param call call site
     * @param cost cost of the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode slice(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        Shapes.requireCount(call, 3);
        element(call, 0);
        requireInt(call, 1);
        requireInt(call, 2);
        final ObjectCode receiver = call.asObject(0);
        final LongCode from = call.asLong(1);
        final LongCode to = call.asLong(2);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final XiniList list = (XiniList) receiver.execute(frame, context);
            final long start = from.executeLong(frame, context);
            final long end = to.executeLong(frame, context);
            try {
                requirePosition(context, cost, end, list.size());
                requirePosition(context, cost, start, end);
                return part(context, call.maxLength(frame), cost, list, (int) start, (int) end);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Requires a position between the elements of a list. A failed check charges the step of a call without elements.
     *
     * @param context active execution context
     * @param cost cost of the method
     * @param position number of elements in front of the position
     * @param length largest allowed position
     * @throws XiniTrap with {@code XINI3004} if the position lies outside
     */
    private static void requirePosition(@NotNull final ExecutionContext context, @NotNull final BuiltinCost cost,
                                        final long position, final long length) {
        if (position < 0L || position > length) {
            context.step(cost.steps().charge(0L));
            throw XiniTrap.of(context, XiniRuntimeCodes.INDEX_OUT_OF_RANGE, Arg.number("index", position),
                    Arg.number("length", length));
        }
    }

    /**
     * Limits a number of elements to the length of a list.
     *
     * @param context active execution context
     * @param cost cost of the method
     * @param list receiver
     * @param count requested number of elements
     * @return the number, at most the length
     * @throws XiniTrap with {@code XINI3009} if the number is negative
     */
    private static int clamped(@NotNull final ExecutionContext context, @NotNull final BuiltinCost cost,
                               @NotNull final XiniList list, final long count) {
        if (count < 0L) {
            context.step(cost.steps().charge(0L));
            throw Shapes.failure(context, "the count " + count + " is negative");
        }
        return (int) Math.min(count, list.size());
    }

    /**
     * Copies a range of a list.
     *
     * @param context active execution context
     * @param maxLength length limit of lists
     * @param cost cost of the method
     * @param list receiver
     * @param from index of the first element
     * @param to index behind the last element
     * @return the elements of the range
     */
    @NotNull
    private static XiniList part(@NotNull final ExecutionContext context, final int maxLength,
                                 @NotNull final BuiltinCost cost, @NotNull final XiniList list, final int from,
                                 final int to) {
        context.step(cost.steps().charge(to - from));
        return XiniList.of(context, maxLength, list.asList().subList(from, to));
    }

    /**
     * Compiles {@code sum} or {@code product}.
     *
     * <p>Floating-point elements are combined in their order, and every intermediate result is rounded to the type. A
     * sum starts with {@code 0.0}, so the sum of negative zeros is positive.
     *
     * @param call call site
     * @param cost cost of the method
     * @param operation name of the method, which the trap of an overflow shows
     * @return code of the call
     * @throws IllegalArgumentException if the elements are neither sized integers nor floating-point numbers
     */
    @NotNull
    private static BuiltinCode fold(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                    @NotNull final String operation) {
        final boolean product = "product".equals(operation);
        final XiniType type = scalar(call);
        final FloatKind floating = FloatKind.of(type);
        if (floating != null) {
            return ofList(call, type, (context, maxLength, list) -> {
                context.step(cost.steps().charge(list.size()));
                double result = product ? 1.0D : 0.0D;
                for (int index = 0; index < list.size(); index++) {
                    poll(context, index);
                    final double value = (Double) list.get(index);
                    result = product ? Floats.multiply(floating, result, value) : Floats.add(floating, result, value);
                }
                return result;
            });
        }
        final IntegerKind sized = IntegerKind.of(type);
        if (sized == null) {
            throw Shapes.refused(type);
        }
        final IntegerType integer = IntegerType.of(sized);
        return ofList(call, type, (context, maxLength, list) -> {
            context.step(cost.steps().charge(list.size()));
            long result = product ? 1L : 0L;
            for (int index = 0; index < list.size(); index++) {
                poll(context, index);
                final long value = (Long) list.get(index);
                if (product ? !Integers.multiplyFits(integer, result, value)
                        : !Integers.addFits(integer, result, value)) {
                    throw Integers.overflow(context, integer, operation);
                }
                result = product ? result * value : result + value;
            }
            return result;
        });
    }

    /**
     * Compiles {@code min} or {@code max}; the first of several equal elements is the result.
     *
     * @param call call site
     * @param cost cost of the method
     * @param largest whether the largest element is asked for
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode extreme(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                       final boolean largest) {
        final XiniType type = scalar(call);
        final boolean floating = FloatKind.of(type) != null;
        final Order order = order(type, true);
        return ofList(call, null, (context, maxLength, list) -> {
            context.step(cost.steps().charge(list.size()));
            if (list.size() == 0) {
                return XiniVariant.none();
            }
            Object result = list.get(0);
            for (int index = 1; index < list.size(); index++) {
                poll(context, index);
                final Object value = list.get(index);
                if (floating) {
                    // NaN in any position is the result of both
                    result = largest ? Math.max((Double) result, (Double) value)
                            : Math.min((Double) result, (Double) value);
                } else {
                    final int comparison = order.compare(context, result, value);
                    result = (largest ? comparison < 0 : comparison > 0) ? value : result;
                }
            }
            return XiniVariant.some(context, result);
        });
    }

    /**
     * Compiles {@code sorted}, which charges all comparisons before the first one.
     *
     * @param call call site
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode sorted(@NotNull final BuiltinCall call) {
        final XiniType type = scalar(call);
        final Order order = order(type, false);
        final boolean texts = XiniType.STRING.equals(type);
        return ofList(call, null, (context, maxLength, list) -> {
            context.step(BuiltinCost.sortCharge(list.size(), texts ? units(context, list) : 0L));
            Charges.list(context, list.size(), maxLength);
            final Comparator<Object> comparator = (left, right) -> order.compare(context, left, right);
            return XiniList.ofCharged(context, Arrays.asList(
                    MergeSort.sort(context, list.asList().toArray(), comparator)));
        });
    }

    /**
     * Compiles {@code join}.
     *
     * @param call call site
     * @param cost cost of the method
     * @return code of the call
     * @throws IllegalArgumentException if the elements or the separator are no strings
     */
    @NotNull
    private static BuiltinCode join(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        if (!XiniType.STRING.equals(scalar(call))) {
            throw Shapes.refused(scalar(call));
        }
        return ofListAndElement(call, null, (context, maxLength, list, value) -> {
            final String separator = (String) value;
            final int size = list.size();
            context.step(cost.steps().charge(size));
            final long length = units(context, list) + Math.max(0L, size - 1L) * separator.length();
            Charges.string(context, length, maxLength);
            final StringBuilder text = new StringBuilder((int) length);
            for (int index = 0; index < size; index++) {
                poll(context, index);
                if (index > 0) {
                    text.append(separator);
                }
                text.append((String) list.get(index));
            }
            return text.toString();
        });
    }

    /**
     * Returns the number of UTF-16 units of all strings of a list.
     *
     * @param context active execution context
     * @param list list of strings
     * @return sum of the lengths
     */
    private static long units(@NotNull final ExecutionContext context, @NotNull final XiniList list) {
        long units = 0L;
        for (int index = 0; index < list.size(); index++) {
            poll(context, index);
            units += ((String) list.get(index)).length();
        }
        return units;
    }

    /**
     * Returns the order of the operator {@code <} for the elements of a list.
     *
     * <p>Floating-point numbers have the total order in which {@code -0.0} comes before {@code 0.0} and NaN comes last.
     *
     * @param type type of the elements
     * @param charged whether the comparison of two strings charges the units it walks
     * @return the order
     * @throws IllegalArgumentException if the type has no order
     */
    @NotNull
    static Order order(@NotNull final XiniType type, final boolean charged) {
        final IntegerKind integer = Shapes.integerKind(type);
        if (integer != null) {
            return (context, left, right) -> Integers.compare(integer, (Long) left, (Long) right);
        }
        if (FloatKind.of(type) != null) {
            return (context, left, right) -> Double.compare((Double) left, (Double) right);
        }
        if (!type.equals(XiniType.STRING) && !type.equals(XiniType.BIGINT) && !type.equals(XiniType.DECIMAL)
                && !type.equals(XiniType.DATE) && !type.equals(XiniType.TIME) && !type.equals(XiniType.DATETIME)
                && !type.equals(XiniType.OFFSET_DATETIME)) {
            throw Shapes.refused(type);
        }
        return charged ? (context, left, right) -> Values.compare(context, type, left, right)
                : (context, left, right) -> Values.compareCharged(context, type, left, right);
    }

    /**
     * Returns the element type of a list argument.
     *
     * @param call call site
     * @param argument zero-based argument index
     * @return type of the elements
     * @throws IllegalArgumentException if the argument is no list
     */
    @NotNull
    private static CheckType element(@NotNull final BuiltinCall call, final int argument) {
        final CheckType type = call.type(argument);
        if (type.form() != CheckType.Form.LIST) {
            throw new IllegalArgumentException("the function takes a list, not " + type.name());
        }
        return type.arguments().getFirst();
    }

    /**
     * Returns the scalar or quantity type of the elements of the receiver.
     *
     * @param call call site
     * @return type of the elements
     * @throws IllegalArgumentException if the receiver is no list or its elements have another type
     */
    @NotNull
    private static XiniType scalar(@NotNull final BuiltinCall call) {
        return Shapes.atom(element(call, 0));
    }

    /**
     * Requires an argument of the type {@code int}.
     *
     * @param call call site
     * @param argument zero-based argument index
     * @throws IllegalArgumentException if the argument has another type
     */
    private static void requireInt(@NotNull final BuiltinCall call, final int argument) {
        if (!XiniType.INT.equals(Shapes.atom(call, argument))) {
            throw Shapes.refused(Shapes.atom(call, argument));
        }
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
    private static BuiltinCode ofList(@NotNull final BuiltinCall call, @Nullable final XiniType result,
                                      @NotNull final ListOperation operation) {
        Shapes.requireCount(call, 1);
        element(call, 0);
        final ObjectCode receiver = call.asObject(0);
        final Span span = call.span();
        return Shapes.unboxed(result, (frame, context) -> {
            final XiniList list = (XiniList) receiver.execute(frame, context);
            try {
                return operation.apply(context, call.maxLength(frame), list);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a method with an argument of the type {@code int}.
     *
     * @param call call site
     * @param operation work of the method, which charges its steps
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode ofListAndInt(@NotNull final BuiltinCall call, @NotNull final IntOperation operation) {
        Shapes.requireCount(call, 2);
        element(call, 0);
        requireInt(call, 1);
        final ObjectCode receiver = call.asObject(0);
        final LongCode argument = call.asLong(1);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final XiniList list = (XiniList) receiver.execute(frame, context);
            final long number = argument.executeLong(frame, context);
            try {
                return operation.apply(context, call.maxLength(frame), list, number);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a method with an argument of the element type.
     *
     * @param call call site
     * @param result scalar type of the result, or {@code null} if the result is another object
     * @param operation work of the method, which charges its steps
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode ofListAndElement(@NotNull final BuiltinCall call, @Nullable final XiniType result,
                                                @NotNull final ElementOperation operation) {
        Shapes.requireCount(call, 2);
        Shapes.requireAlike(element(call, 0), call.type(1));
        final ObjectCode receiver = call.asObject(0);
        final ObjectCode argument = call.asValue(1);
        final Span span = call.span();
        return Shapes.unboxed(result, (frame, context) -> {
            final XiniList list = (XiniList) receiver.execute(frame, context);
            final Object value = argument.execute(frame, context);
            try {
                return operation.apply(context, call.maxLength(frame), list, value);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a method with a second list.
     *
     * @param call call site
     * @param operation work of the method, which charges its steps
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode ofLists(@NotNull final BuiltinCall call, @NotNull final PairOperation operation) {
        Shapes.requireCount(call, 2);
        element(call, 0);
        element(call, 1);
        final ObjectCode receiver = call.asObject(0);
        final ObjectCode argument = call.asObject(1);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final XiniList one = (XiniList) receiver.execute(frame, context);
            final XiniList two = (XiniList) argument.execute(frame, context);
            try {
                return operation.apply(context, call.maxLength(frame), one, two);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Polls cancellation at a fixed interval during a walk.
     *
     * @param context active execution context
     * @param index index of the element
     */
    static void poll(@NotNull final ExecutionContext context, final int index) {
        if ((index & POLL_MASK) == 0) {
            context.checkpoint();
        }
    }

    /**
     * Work of a method without further arguments.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface ListOperation {

        /**
         * Charges and computes the result.
         *
         * @param context active execution context
         * @param maxLength length limit of strings and lists
         * @param list receiver
         * @return the result as a list holds it
         */
        @NotNull
        Object apply(@NotNull final ExecutionContext context, final int maxLength, @NotNull final XiniList list);
    }

    /**
     * Work of a method with an integer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface IntOperation {

        /**
         * Charges and computes the result.
         *
         * @param context active execution context
         * @param maxLength length limit of strings and lists
         * @param list receiver
         * @param number argument
         * @return the result as a list holds it
         */
        @NotNull
        Object apply(@NotNull final ExecutionContext context, final int maxLength, @NotNull final XiniList list,
                     final long number);
    }

    /**
     * Work of a method with a value of the element type.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface ElementOperation {

        /**
         * Charges and computes the result.
         *
         * @param context active execution context
         * @param maxLength length limit of strings and lists
         * @param list receiver
         * @param value argument
         * @return the result as a list holds it
         */
        @NotNull
        Object apply(@NotNull final ExecutionContext context, final int maxLength, @NotNull final XiniList list,
                     @NotNull final Object value);
    }

    /**
     * Work of a method with a second list.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface PairOperation {

        /**
         * Charges and computes the result.
         *
         * @param context active execution context
         * @param maxLength length limit of strings and lists
         * @param one receiver
         * @param two argument
         * @return the result as a list holds it
         */
        @NotNull
        Object apply(@NotNull final ExecutionContext context, final int maxLength, @NotNull final XiniList one,
                     @NotNull final XiniList two);
    }

    /**
     * Order of two elements.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Order {

        /**
         * Compares two elements.
         *
         * @param context active execution context
         * @param left left element
         * @param right right element
         * @return negative, zero or positive number
         */
        int compare(@NotNull final ExecutionContext context, @NotNull final Object left, @NotNull final Object right);
    }

    /**
     * View of two lists as one, whose sizes together fit an {@code int}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Joined extends AbstractList<Object> implements RandomAccess {

        /**
         * Elements at the front.
         */
        @NotNull
        private final List<?> one;

        /**
         * Elements behind them.
         */
        @NotNull
        private final List<?> two;

        /**
         * Creates the view.
         *
         * @param one elements at the front
         * @param two elements behind them
         */
        Joined(@NotNull final List<?> one, @NotNull final List<?> two) {
            this.one = one;
            this.two = two;
        }

        /**
         * Returns one element.
         *
         * @param index zero-based index
         * @return the element
         */
        @NotNull
        @Override
        public Object get(final int index) {
            final int size = this.one.size();
            return index < size ? this.one.get(index) : this.two.get(index - size);
        }

        /**
         * Returns the number of elements.
         *
         * @return sum of both sizes
         */
        @Override
        public int size() {
            return this.one.size() + this.two.size();
        }
    }

    /**
     * The numbers from zero up to a size.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Indices extends AbstractList<Object> implements RandomAccess {

        /**
         * Number of indices.
         */
        private final int size;

        /**
         * Creates the numbers.
         *
         * @param size number of indices
         */
        private Indices(final int size) {
            this.size = size;
        }

        /**
         * Returns one number.
         *
         * @param index zero-based index
         * @return the index as a script holds it
         */
        @NotNull
        @Override
        public Object get(final int index) {
            return (long) index;
        }

        /**
         * Returns the number of indices.
         *
         * @return the size
         */
        @Override
        public int size() {
            return this.size;
        }
    }
}
