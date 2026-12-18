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
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.Charges;
import de.splatgames.aether.xini.runtime.value.XiniList;
import de.splatgames.aether.xini.runtime.value.XiniMap;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Implements the methods that change the list or the map they are called on.
 *
 * <p>Each row gives a {@link ContainerChange}; the compiler evaluates the arguments, charges the first step and stores
 * the result. A change charges the rest of its steps and makes every check that can fail before the compiler charges
 * the units, and builds nothing before that charge. Its {@link BuiltinCall} names the types of the receiver and the
 * arguments; their code is the compiler's.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ChangeRows {

    /**
     * Cost of a change that moves elements.
     */
    @NotNull
    private static final BuiltinCost SHIFT = new BuiltinCost(BuiltinCost.Steps.WALKED, BuiltinCost.Allocation.SHIFTED);

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private ChangeRows() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the methods that change their receiver.
     *
     * @return immutable function rows
     */
    @NotNull
    static List<BuiltinFunction> rows() {
        return List.of(
                new BuiltinFunction("List.push",
                        new BuiltinCost(BuiltinCost.Steps.CONSTANT, BuiltinCost.Allocation.CHANGE), (call, cost) -> {
                    Shapes.requireCount(call, 2);
                    Shapes.requireAlike(element(call), call.type(1));
                    return new BuiltinCode.OfChange(new Push(cost));
                }),
                new BuiltinFunction("List.insert", SHIFT, (call, cost) -> {
                    Shapes.requireCount(call, 3);
                    requireInt(call);
                    Shapes.requireAlike(element(call), call.type(2));
                    return new BuiltinCode.OfChange(new Insert(cost));
                }),
                new BuiltinFunction("List.remove", SHIFT, (call, cost) -> {
                    Shapes.requireCount(call, 2);
                    element(call);
                    requireInt(call);
                    return new BuiltinCode.OfChange(new Remove(cost));
                }),
                new BuiltinFunction("Map.insert",
                        new BuiltinCost(BuiltinCost.Steps.WALKED, BuiltinCost.Allocation.CHANGE), (call, cost) -> {
                    Shapes.requireCount(call, 3);
                    final List<CheckType> entries = MapRows.entries(call, 0);
                    Shapes.requireAlike(entries.get(0), call.type(1));
                    Shapes.requireAlike(entries.get(1), call.type(2));
                    return new BuiltinCode.OfChange(new Put(cost));
                }),
                new BuiltinFunction("Map.remove",
                        new BuiltinCost(BuiltinCost.Steps.WALKED, BuiltinCost.Allocation.DROPPED), (call, cost) -> {
                    Shapes.requireCount(call, 2);
                    Shapes.requireAlike(MapRows.entries(call, 0).getFirst(), call.type(1));
                    return new BuiltinCode.OfChange(new Drop(cost));
                }));
    }

    /**
     * Returns the element type of the receiver.
     *
     * @param call call site
     * @return type of the elements
     * @throws IllegalArgumentException if the receiver is no list
     */
    @NotNull
    private static CheckType element(@NotNull final BuiltinCall call) {
        final CheckType type = call.type(0);
        if (type.form() != CheckType.Form.LIST) {
            throw new IllegalArgumentException("the function takes a list, not " + type.name());
        }
        return type.arguments().getFirst();
    }

    /**
     * Requires an index of the type {@code int} as the first argument after the receiver.
     *
     * @param call call site
     * @throws IllegalArgumentException if the argument has another type
     */
    private static void requireInt(@NotNull final BuiltinCall call) {
        if (!XiniType.INT.equals(Shapes.atom(call, 1))) {
            throw Shapes.refused(Shapes.atom(call, 1));
        }
    }

    /**
     * Creates the trap of an index outside the allowed range.
     *
     * @param context active execution context
     * @param index the index
     * @param length length of the list
     * @return trap to throw, without a location
     */
    @NotNull
    private static XiniTrap outside(@NotNull final ExecutionContext context, final long index, final int length) {
        return XiniTrap.of(context, XiniRuntimeCodes.INDEX_OUT_OF_RANGE, Arg.number("index", index),
                Arg.number("length", length));
    }

    /**
     * Appends an element: {@code List.push(x)}.
     *
     * @param cost cost of the method
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Push(@NotNull BuiltinCost cost) implements ContainerChange {

        /**
         * Checks the length limit.
         *
         * @param context active execution context
         * @param container the list
         * @param arguments the new element
         * @param maxLength length limit of lists
         * @return always {@code true}
         * @throws XiniTrap with {@code XINI3013} if the list is as long as the limit
         */
        @Override
        public boolean prepare(@NotNull final ExecutionContext context, @NotNull final Object container,
                               @NotNull final List<Object> arguments, final int maxLength) {
            Charges.requireList(context, ((XiniList) container).size() + 1L, maxLength);
            return true;
        }

        /**
         * Returns the units of the changed list.
         *
         * @param container the list
         * @param arguments the new element
         * @return units of one change
         */
        @Override
        public long units(@NotNull final Object container, @NotNull final List<Object> arguments) {
            return this.cost.allocation().charge(((XiniList) container).size());
        }

        /**
         * Builds the longer list.
         *
         * @param context active execution context
         * @param container the list
         * @param arguments the new element
         * @param maxLength length limit of lists
         * @return the new list
         */
        @NotNull
        @Override
        public Object apply(@NotNull final ExecutionContext context, @NotNull final Object container,
                            @NotNull final List<Object> arguments, final int maxLength) {
            return ((XiniList) container).plus(context, maxLength, arguments.getFirst());
        }
    }

    /**
     * Inserts an element at a position: {@code List.insert(i, x)}, which moves the elements behind it.
     *
     * @param cost cost of the method
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Insert(@NotNull BuiltinCost cost) implements ContainerChange {

        /**
         * Checks the position, charges one step per moved element and checks the length limit.
         *
         * @param context active execution context
         * @param container the list
         * @param arguments the position and the new element
         * @param maxLength length limit of lists
         * @return always {@code true}
         * @throws XiniTrap with {@code XINI3004} if the position is negative or greater than the length, or with
         *         {@code XINI3013} if the list is as long as the limit
         */
        @Override
        public boolean prepare(@NotNull final ExecutionContext context, @NotNull final Object container,
                               @NotNull final List<Object> arguments, final int maxLength) {
            final int length = ((XiniList) container).size();
            final long index = (Long) arguments.getFirst();
            if (index < 0L || index > length) {
                throw outside(context, index, length);
            }
            context.step(length - index);
            Charges.requireList(context, length + 1L, maxLength);
            return true;
        }

        /**
         * Returns the units of the changed list and of the moved elements.
         *
         * @param container the list
         * @param arguments the position and the new element
         * @return units of the change
         */
        @Override
        public long units(@NotNull final Object container, @NotNull final List<Object> arguments) {
            final int length = ((XiniList) container).size();
            return this.cost.allocation().charge(length) + length - (Long) arguments.getFirst();
        }

        /**
         * Builds the longer list.
         *
         * @param context active execution context
         * @param container the list
         * @param arguments the position and the new element
         * @param maxLength length limit of lists
         * @return the new list
         */
        @NotNull
        @Override
        public Object apply(@NotNull final ExecutionContext context, @NotNull final Object container,
                            @NotNull final List<Object> arguments, final int maxLength) {
            return ((XiniList) container).inserted(context, maxLength, (Long) arguments.get(0), arguments.get(1));
        }
    }

    /**
     * Removes the element at a position: {@code List.remove(i)}, which moves the elements behind it.
     *
     * @param cost cost of the method
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Remove(@NotNull BuiltinCost cost) implements ContainerChange {

        /**
         * Checks the position and charges one step per moved element.
         *
         * @param context active execution context
         * @param container the list
         * @param arguments the position
         * @param maxLength length limit of lists
         * @return always {@code true}
         * @throws XiniTrap with {@code XINI3004} if the list has no element at the position
         */
        @Override
        public boolean prepare(@NotNull final ExecutionContext context, @NotNull final Object container,
                               @NotNull final List<Object> arguments, final int maxLength) {
            final int length = ((XiniList) container).size();
            final long index = (Long) arguments.getFirst();
            if (index < 0L || index >= length) {
                throw outside(context, index, length);
            }
            context.step(length - index - 1L);
            return true;
        }

        /**
         * Returns the units of the changed list and of the moved elements.
         *
         * @param container the list
         * @param arguments the position
         * @return units of the change
         */
        @Override
        public long units(@NotNull final Object container, @NotNull final List<Object> arguments) {
            final int length = ((XiniList) container).size();
            return this.cost.allocation().charge(length) + length - (Long) arguments.getFirst() - 1L;
        }

        /**
         * Builds the shorter list.
         *
         * @param context active execution context
         * @param container the list
         * @param arguments the position
         * @param maxLength length limit of lists
         * @return the new list
         */
        @NotNull
        @Override
        public Object apply(@NotNull final ExecutionContext context, @NotNull final Object container,
                            @NotNull final List<Object> arguments, final int maxLength) {
            return ((XiniList) container).removed(context, (Long) arguments.getFirst());
        }
    }

    /**
     * Gives a key a value: {@code Map.insert(k, v)}. A present key keeps its position, a new one goes to the end.
     *
     * @param cost cost of the method
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Put(@NotNull BuiltinCost cost) implements ContainerChange {

        /**
         * Charges the search for the key and checks the length limit for a new one.
         *
         * @param context active execution context
         * @param container the map
         * @param arguments the key and the value
         * @param maxLength length limit of maps
         * @return always {@code true}
         * @throws XiniTrap with {@code XINI3013} if the key is new and the map as long as the limit
         */
        @Override
        public boolean prepare(@NotNull final ExecutionContext context, @NotNull final Object container,
                               @NotNull final List<Object> arguments, final int maxLength) {
            final XiniMap map = (XiniMap) container;
            final Object key = arguments.getFirst();
            Charges.key(context, key);
            if (!map.containsKey(key)) {
                Charges.requireMap(context, map.size() + 1L, maxLength);
            }
            return true;
        }

        /**
         * Returns the units of the changed map.
         *
         * @param container the map
         * @param arguments the key and the value
         * @return units of one change
         */
        @Override
        public long units(@NotNull final Object container, @NotNull final List<Object> arguments) {
            return this.cost.allocation().charge(((XiniMap) container).size());
        }

        /**
         * Builds the changed map.
         *
         * @param context active execution context
         * @param container the map
         * @param arguments the key and the value
         * @param maxLength length limit of maps
         * @return the new map
         */
        @NotNull
        @Override
        public Object apply(@NotNull final ExecutionContext context, @NotNull final Object container,
                            @NotNull final List<Object> arguments, final int maxLength) {
            return ((XiniMap) container).with(context, maxLength, arguments.get(0), arguments.get(1));
        }
    }

    /**
     * Removes a key: {@code Map.remove(k)}. An absent key changes nothing; the other keys keep their order.
     *
     * @param cost cost of the method
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Drop(@NotNull BuiltinCost cost) implements ContainerChange {

        /**
         * Charges the search for the key and, if it is present, one step per entry.
         *
         * @param context active execution context
         * @param container the map
         * @param arguments the key
         * @param maxLength length limit of maps
         * @return whether the key is present
         */
        @Override
        public boolean prepare(@NotNull final ExecutionContext context, @NotNull final Object container,
                               @NotNull final List<Object> arguments, final int maxLength) {
            final XiniMap map = (XiniMap) container;
            final Object key = arguments.getFirst();
            Charges.key(context, key);
            if (!map.containsKey(key)) {
                return false;
            }
            context.step(map.size());
            return true;
        }

        /**
         * Returns the units of the smaller map.
         *
         * @param container the map
         * @param arguments the key
         * @return units of the map without the key
         */
        @Override
        public long units(@NotNull final Object container, @NotNull final List<Object> arguments) {
            return this.cost.allocation().charge(((XiniMap) container).size());
        }

        /**
         * Builds the smaller map.
         *
         * @param context active execution context
         * @param container the map
         * @param arguments the key
         * @param maxLength length limit of maps
         * @return the new map
         */
        @NotNull
        @Override
        public Object apply(@NotNull final ExecutionContext context, @NotNull final Object container,
                            @NotNull final List<Object> arguments, final int maxLength) {
            return ((XiniMap) container).without(context, arguments.getFirst());
        }
    }
}
