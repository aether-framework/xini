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
import de.splatgames.aether.nodes.runtime.code.DoubleCode;
import de.splatgames.aether.nodes.runtime.code.LongCode;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.runtime.code.StatementCode;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.builtin.BuiltinCall;
import de.splatgames.aether.xini.runtime.builtin.BuiltinCode;
import de.splatgames.aether.xini.runtime.builtin.BuiltinFunction;
import de.splatgames.aether.xini.runtime.builtin.BuiltinTable;
import de.splatgames.aether.xini.runtime.builtin.ContainerChange;
import de.splatgames.aether.xini.runtime.builtin.FunctionCode;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.Charges;
import de.splatgames.aether.xini.runtime.value.XiniList;
import de.splatgames.aether.xini.runtime.value.XiniMap;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Compiler of assignments to a part of a variable, such as {@code a[i].f = v} and {@code m[k] += v}.
 *
 * <p>Values never change, so an assignment builds every container on the path anew and stores the outermost one in the
 * variable. Other variables, closures and loops that hold the old value keep it. The variable is written last, so
 * whatever ends the statement early leaves it as it was.
 *
 * <p>The indexes of the path are evaluated first, from left to right and once each. An operator then reads the old
 * part, and the value follows. The path is walked through the value that the variable has after that, because a block
 * in the value may assign to the variable as well. Then the statement pays for every container it builds anew, and the
 * new ones are built from the inside out.
 *
 * <p>A built-in method that changes its receiver, such as {@code s.items.push(1)}, takes the same way with a path that
 * may be empty. Its indexes come first, then its arguments, then one step. The variable is read after them, and the
 * method checks and charges what it needs before the containers are paid for.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Updates {

    /**
     * Compiler of the unit.
     */
    @NotNull
    private final Expressions expressions;

    /**
     * Slots of the body.
     */
    @NotNull
    private final Slots slots;

    /**
     * Compiler of the operators.
     */
    @NotNull
    private final Operators operators;

    /**
     * Compiler of composite values, which knows the fields of the structs.
     */
    @NotNull
    private final Composites composites;

    /**
     * Creates the compiler of one body.
     *
     * @param expressions compiler of the unit
     * @param slots slots of the body
     * @param operators compiler of the operators
     * @param composites compiler of composite values
     */
    Updates(@NotNull final Expressions expressions, @NotNull final Slots slots, @NotNull final Operators operators,
            @NotNull final Composites composites) {
        this.expressions = expressions;
        this.slots = slots;
        this.operators = operators;
        this.composites = composites;
    }

    /**
     * Compiles an assignment to a part of a variable.
     *
     * @param update statement
     * @return its code
     * @throws IllegalArgumentException if the path does not fit the type of the variable
     */
    @NotNull
    StatementCode compile(@NotNull final HirStmt.Update update) {
        final Slots.Slot variable = this.slots.find(update.target());
        final CheckType root = this.slots.variableType(update.target());
        this.expressions.enterObject();
        final StatementCode code;
        if (variable.carrier() == null) {
            code = this.unreachable(update.path(), List.of(update.value()));
        } else {
            if (update.path().isEmpty()) {
                throw new IllegalArgumentException("an assignment to a part has no path");
            }
            final Operands keys = new Operands(this.expressions, update.path().size());
            final Path path = this.path(update.path(), root, keys);
            final BinaryOperator operator = update.operator();
            code = operator == null ? this.plain(update, variable.index(), keys, path)
                    : this.combined(update, operator, variable.index(), keys, path);
        }
        this.expressions.leaveObject();
        return code;
    }

    /**
     * Compiles a call of a built-in method that changes its receiver, whose operands all have values.
     *
     * <p>The function is looked up first, so that a function the runtime lacks is refused before anything else. The
     * code yields nothing; the caller gives the call its value {@code ()}.
     *
     * @param call the call
     * @return its code
     * @throws UnsupportedFormException if the runtime has no such function
     * @throws IllegalArgumentException if the path or the arguments do not fit
     */
    @NotNull
    StatementCode compile(@NotNull final HirExpr.UpdateBuiltin call) {
        final BuiltinFunction function = function(call);
        final Slots.Slot variable = this.slots.find(call.target());
        final CheckType root = this.slots.variableType(call.target());
        this.expressions.enterObject();
        final StatementCode code;
        if (variable.carrier() == null) {
            code = this.unreachable(call.path(), call.arguments());
        } else {
            final Operands keys = new Operands(this.expressions, call.path().size());
            final Path path = this.path(call.path(), root, keys);
            final ContainerChange change = link(function, call, path.type());
            final Operands arguments = new Operands(this.expressions, call.arguments().size());
            for (final HirExpr argument : call.arguments()) {
                arguments.add(argument, null);
            }
            final int slot = variable.index();
            final Span span = call.span();
            code = (frame, context) -> {
                final List<Object> indexes = keys.evaluate(frame, context);
                final List<Object> values = arguments.evaluate(frame, context);
                context.step(1L);
                final Object old = frame.get(slot);
                final Object changed = path.changed(frame, context, old, indexes, change, values, span);
                if (changed != old) {
                    frame.set(slot, changed);
                }
                return Completion.NORMAL;
            };
        }
        this.expressions.leaveObject();
        return code;
    }

    /**
     * Finds the function of a call that changes its receiver.
     *
     * @param call the call
     * @return function of the standard table
     * @throws UnsupportedFormException if the runtime has no such function
     * @throws IllegalArgumentException if the call has another number of arguments than the function has parameters
     */
    @NotNull
    static BuiltinFunction function(@NotNull final HirExpr.UpdateBuiltin call) {
        final BuiltinFunction function = BuiltinTable.standard().find(call.function().id());
        if (function == null) {
            throw new UnsupportedFormException("UpdateBuiltin", call.span());
        }
        if (call.arguments().size() != call.function().parameters().size()) {
            throw new IllegalArgumentException("the call has " + call.arguments().size() + " arguments, but "
                    + call.function().id() + " takes " + call.function().parameters().size());
        }
        return function;
    }

    /**
     * Returns the operands of a call that changes its receiver in the order they are evaluated.
     *
     * @param call the call
     * @return the indexes of its path, then its arguments
     */
    @NotNull
    static List<HirExpr> operands(@NotNull final HirExpr.UpdateBuiltin call) {
        final List<HirExpr> operands = new ArrayList<>(call.path().size() + call.arguments().size());
        for (final HirStmt.Update.Step step : call.path()) {
            if (step instanceof final HirStmt.Update.Step.Index index) {
                operands.add(index.index());
            }
        }
        operands.addAll(call.arguments());
        return operands;
    }

    /**
     * Links the function of a call that changes its receiver.
     *
     * @param function the function
     * @param call the call
     * @param receiver type of the container the path leads to
     * @return the change
     * @throws IllegalArgumentException if the function does not accept the call or changes nothing
     */
    @NotNull
    private static ContainerChange link(@NotNull final BuiltinFunction function,
                                        @NotNull final HirExpr.UpdateBuiltin call, @NotNull final CheckType receiver) {
        final BuiltinCode code = function.link(new ChangeCall(call, receiver));
        if (code instanceof BuiltinCode.OfChange(final ContainerChange change)) {
            return change;
        }
        throw new IllegalArgumentException(call.function().id() + " does not change its receiver");
    }

    /**
     * Compiles the parts of a change of a variable that never receives a value.
     *
     * @param steps steps of the path
     * @param values the value or the arguments, evaluated after the indexes
     * @return code that is never reached
     */
    @NotNull
    private StatementCode unreachable(@NotNull final List<HirStmt.Update.Step> steps,
                                      @NotNull final List<HirExpr> values) {
        final Operands parts = new Operands(this.expressions, steps.size() + values.size());
        for (final HirStmt.Update.Step step : steps) {
            if (step instanceof final HirStmt.Update.Step.Index index) {
                parts.add(index.index(), null);
            }
        }
        for (final HirExpr value : values) {
            parts.add(value, null);
        }
        return (_, _) -> {
            throw Expressions.unbound();
        };
    }

    /**
     * Checks the steps of a path and compiles their indexes.
     *
     * @param steps steps from the variable to the part, possibly none
     * @param root type of the variable
     * @param keys receives the indexes
     * @return the path
     * @throws IllegalArgumentException if a step does not fit the value it is taken from
     */
    @NotNull
    private Path path(@NotNull final List<HirStmt.Update.Step> steps, @NotNull final CheckType root,
                      @NotNull final Operands keys) {
        final List<Access> accesses = new ArrayList<>(steps.size());
        CheckType container = root;
        for (final HirStmt.Update.Step step : steps) {
            if (step.type().hasError()) {
                throw Expressions.erroneous();
            }
            accesses.add(switch (step) {
                case final HirStmt.Update.Step.Field field -> {
                    this.composites.requireMember(container, field.index(), field.type());
                    yield new FieldAccess(field.index());
                }
                case final HirStmt.Update.Step.Index index -> element(container, index, keys);
            });
            container = step.type();
        }
        return new Path(accesses, container);
    }

    /**
     * Compiles one step to an element of a list or a map.
     *
     * @param container type of the list or the map
     * @param step step
     * @param keys receives the index
     * @return the access
     * @throws IllegalArgumentException if the step does not fit the container
     */
    @NotNull
    private static Access element(@NotNull final CheckType container,
                                  @NotNull final HirStmt.Update.Step.Index step, @NotNull final Operands keys) {
        final boolean list = container.form() == CheckType.Form.LIST;
        final CheckType part = list ? Composites.argument(container, CheckType.Form.LIST, 0)
                : Composites.argument(container, CheckType.Form.MAP, 1);
        if (!part.equals(step.type())) {
            throw Composites.unfit(container);
        }
        final int key = keys.size();
        keys.add(step.index(), list ? CheckType.INT : container.arguments().getFirst());
        final Span span = step.index().span();
        return list ? new ListAccess(key, span) : new MapAccess(key, Composites.shownKey(container), span);
    }

    /**
     * Compiles an assignment without an operator.
     *
     * @param update statement
     * @param variable slot of the variable
     * @param keys indexes of the path
     * @param path path
     * @return its code
     */
    @NotNull
    private StatementCode plain(@NotNull final HirStmt.Update update, final int variable,
                                @NotNull final Operands keys, @NotNull final Path path) {
        final Operands value = new Operands(this.expressions, 1);
        value.add(update.value(), path.type());
        return (frame, context) -> {
            final List<Object> indexes = keys.evaluate(frame, context);
            final Object part = value.first(frame, context);
            frame.set(variable, path.with(frame, context, frame.get(variable), indexes, part, true));
            return Completion.NORMAL;
        };
    }

    /**
     * Compiles an assignment with an operator.
     *
     * @param update statement
     * @param operator operator that combines the old part and the value
     * @param variable slot of the variable
     * @param keys indexes of the path
     * @param path path
     * @return its code
     * @throws IllegalArgumentException if the operator has no meaning for the type of the part
     */
    @NotNull
    private StatementCode combined(@NotNull final HirStmt.Update update, @NotNull final BinaryOperator operator,
                                   final int variable, @NotNull final Operands keys, @NotNull final Path path) {
        final CheckType type = path.type();
        final Carrier carrier = Carrier.of(type);
        final Slots.Slot old = this.slots.temporary(carrier);
        final int slot = old.index();
        final HirExpr value = update.value();
        final Span span = update.span();
        final Operands result = new Operands(this.expressions, 1);
        this.expressions.enterObject();
        result.add(carrier, switch (carrier) {
            case LONG -> this.operators.binaryLong(operator, type, (frame, _) -> frame.getLong(slot), value, span);
            case DOUBLE -> this.operators.binaryDouble(operator, type, (frame, _) -> frame.getDouble(slot), value);
            case OBJECT -> this.operators.binaryObject(operator, type, (frame, _) -> frame.get(slot), value, span);
            case BOOLEAN -> throw Operators.illTyped(operator.symbol(), type);
        });
        this.expressions.leaveObject();
        return (frame, context) -> {
            final List<Object> indexes = keys.evaluate(frame, context);
            old.store(frame, path.read(context, frame.get(variable), indexes));
            final Object part = result.first(frame, context);
            frame.set(variable, path.with(frame, context, frame.get(variable), indexes, part, false));
            return Completion.NORMAL;
        };
    }

    /**
     * Way from a variable to one of its parts.
     *
     * @param steps steps from the outside to the inside; at least one for an assignment, none for a method that changes
     *              the variable itself
     * @param type type of the part
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Path(@NotNull List<Access> steps, @NotNull CheckType type) {

        /**
         * Reads the part, after charging each key on the way.
         *
         * @param context active execution context
         * @param root value of the variable
         * @param keys evaluated indexes
         * @return the part
         * @throws XiniTrap if a list has no such index or a map no such key
         */
        @NotNull
        Object read(@NotNull final ExecutionContext context, @NotNull final Object root,
                    @NotNull final List<Object> keys) {
            Object value = root;
            for (final Access step : this.steps) {
                step.search(context, keys);
                value = step.read(context, value, keys);
            }
            return value;
        }

        /**
         * Builds the value of the variable with another part.
         *
         * <p>Each key on the way is charged before it is searched, and the change once all containers are found.
         *
         * @param frame frame of the body
         * @param context active execution context
         * @param root value of the variable
         * @param keys evaluated indexes
         * @param part new part
         * @param adding whether the last step may add a key to a map
         * @return the new value of the variable
         * @throws XiniTrap if a list has no such index, a map no such key or a map becomes too long
         */
        @NotNull
        Object with(@NotNull final Frame frame, @NotNull final ExecutionContext context, @NotNull final Object root,
                    @NotNull final List<Object> keys, @NotNull final Object part, final boolean adding) {
            final int last = this.steps.size() - 1;
            final Object[] containers = new Object[last + 1];
            Object inner = root;
            for (int index = 0; index < last; index++) {
                containers[index] = inner;
                this.steps.get(index).search(context, keys);
                inner = this.steps.get(index).read(context, inner, keys);
            }
            containers[last] = inner;
            this.steps.get(last).search(context, keys);
            if (!adding) {
                // the value may have removed the part that the operator read
                final Object _ = this.steps.get(last).read(context, inner, keys);
            }
            Charges.change(context, Arrays.asList(containers));
            final int maxLength = Composites.maxLength(frame);
            Object value = part;
            for (int index = last; index >= 0; index--) {
                value = this.steps.get(index).with(context, maxLength, containers[index], keys, value);
            }
            return value;
        }

        /**
         * Builds the value of the variable with the part changed by a built-in method.
         *
         * <p>Each key on the way is charged before it is searched. The method then charges its steps and makes its
         * checks, the units of all containers are charged at once, and the containers are built from the inside out.
         *
         * @param frame frame of the body
         * @param context active execution context
         * @param root value of the variable
         * @param keys evaluated indexes
         * @param change the method's change of the part
         * @param arguments evaluated arguments of the method
         * @param span location of the call, which a trap of the method reports
         * @return the new value of the variable, or {@code root} itself if the method changes nothing
         * @throws XiniTrap if a list has no such index, a map no such key, or the method fails
         */
        @NotNull
        Object changed(@NotNull final Frame frame, @NotNull final ExecutionContext context, @NotNull final Object root,
                       @NotNull final List<Object> keys, @NotNull final ContainerChange change,
                       @NotNull final List<Object> arguments, @NotNull final Span span) {
            final int count = this.steps.size();
            final Object[] containers = new Object[count];
            Object inner = root;
            for (int index = 0; index < count; index++) {
                containers[index] = inner;
                this.steps.get(index).search(context, keys);
                inner = this.steps.get(index).read(context, inner, keys);
            }
            final int maxLength = Composites.maxLength(frame);
            Object value;
            try {
                if (!change.prepare(context, inner, arguments, maxLength)) {
                    return root;
                }
                Charges.change(context, Arrays.asList(containers), change.units(inner, arguments));
                value = change.apply(context, inner, arguments, maxLength);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
            for (int index = count - 1; index >= 0; index--) {
                value = this.steps.get(index).with(context, maxLength, containers[index], keys, value);
            }
            return value;
        }
    }

    /**
     * One step of a path.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface Access permits FieldAccess, ListAccess, MapAccess {

        /**
         * Charges the search for the part of a container, if it is found by a key.
         *
         * <p>A field and an element are found by their number, which costs nothing.
         *
         * @param context active execution context
         * @param keys evaluated indexes of the path
         * @throws de.splatgames.aether.nodes.runtime.StepLimitExceeded if the steps are exhausted
         */
        default void search(@NotNull final ExecutionContext context, @NotNull final List<Object> keys) {
        }

        /**
         * Reads the part of a container.
         *
         * @param context active execution context
         * @param container container
         * @param keys evaluated indexes of the path
         * @return the part
         * @throws XiniTrap if the container has no such part
         */
        @NotNull
        Object read(@NotNull final ExecutionContext context, @NotNull final Object container,
                    @NotNull final List<Object> keys);

        /**
         * Builds a container with another part.
         *
         * @param context active execution context
         * @param maxLength greatest number of entries
         * @param container old container, which stays as it is
         * @param keys evaluated indexes of the path
         * @param part new part
         * @return the new container
         * @throws XiniTrap if a list has no such index or a map becomes too long
         */
        @NotNull
        Object with(@NotNull final ExecutionContext context, final int maxLength, @NotNull final Object container,
                    @NotNull final List<Object> keys, @NotNull final Object part);
    }

    /**
     * Step to a field of a tuple or a struct.
     *
     * @param index number of the field
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FieldAccess(int index) implements Access {

        /**
         * Reads the part of a container.
         *
         * @param context active execution context
         * @param container container
         * @param keys evaluated indexes of the path
         * @return the part
         */
        @NotNull
        @Override
        public Object read(@NotNull final ExecutionContext context, @NotNull final Object container,
                           @NotNull final List<Object> keys) {
            return ((XiniVariant) container).field(this.index);
        }

        /**
         * Builds a container with another part.
         *
         * @param context active execution context
         * @param maxLength greatest number of entries
         * @param container old container, which stays as it is
         * @param keys evaluated indexes of the path
         * @param part new part
         * @return the new container
         */
        @NotNull
        @Override
        public Object with(@NotNull final ExecutionContext context, final int maxLength,
                           @NotNull final Object container, @NotNull final List<Object> keys,
                           @NotNull final Object part) {
            return ((XiniVariant) container).with(this.index, part);
        }
    }

    /**
     * Step to an element of a list.
     *
     * @param key number of the evaluated index
     * @param span location of the index
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ListAccess(int key, @NotNull Span span) implements Access {

        /**
         * Reads the part of a container.
         *
         * @param context active execution context
         * @param container container
         * @param keys evaluated indexes of the path
         * @return the part
         * @throws XiniTrap if the container has no such part
         */
        @NotNull
        @Override
        public Object read(@NotNull final ExecutionContext context, @NotNull final Object container,
                           @NotNull final List<Object> keys) {
            try {
                return ((XiniList) container).at(context, (Long) keys.get(this.key));
            } catch (final XiniTrap trap) {
                throw trap.at(this.span);
            }
        }

        /**
         * Builds a container with another part.
         *
         * @param context active execution context
         * @param maxLength greatest number of entries
         * @param container old container, which stays as it is
         * @param keys evaluated indexes of the path
         * @param part new part
         * @return the new container
         * @throws XiniTrap if a list has no such index or a map becomes too long
         */
        @NotNull
        @Override
        public Object with(@NotNull final ExecutionContext context, final int maxLength,
                           @NotNull final Object container, @NotNull final List<Object> keys,
                           @NotNull final Object part) {
            try {
                return ((XiniList) container).with(context, (Long) keys.get(this.key), part);
            } catch (final XiniTrap trap) {
                throw trap.at(this.span);
            }
        }
    }

    /**
     * Step to the value of a key in a map.
     *
     * @param key number of the evaluated key
     * @param shown type that says how a missing key is shown
     * @param span location of the key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record MapAccess(int key, @NotNull XiniType shown, @NotNull Span span) implements Access {

        /**
         * Charges the search for the part of a container.
         *
         * @param context active execution context
         * @param keys evaluated indexes of the path
         * @throws de.splatgames.aether.nodes.runtime.StepLimitExceeded if the steps are exhausted
         */
        @Override
        public void search(@NotNull final ExecutionContext context, @NotNull final List<Object> keys) {
            Charges.key(context, keys.get(this.key));
        }

        /**
         * Reads the part of a container.
         *
         * @param context active execution context
         * @param container container
         * @param keys evaluated indexes of the path
         * @return the part
         * @throws XiniTrap if the container has no such part
         */
        @NotNull
        @Override
        public Object read(@NotNull final ExecutionContext context, @NotNull final Object container,
                           @NotNull final List<Object> keys) {
            try {
                return ((XiniMap) container).at(context, keys.get(this.key), this.shown);
            } catch (final XiniTrap trap) {
                throw trap.at(this.span);
            }
        }

        /**
         * Builds a container with another part.
         *
         * @param context active execution context
         * @param maxLength greatest number of entries
         * @param container old container, which stays as it is
         * @param keys evaluated indexes of the path
         * @param part new part
         * @return the new container
         * @throws XiniTrap if a list has no such index or a map becomes too long
         */
        @NotNull
        @Override
        public Object with(@NotNull final ExecutionContext context, final int maxLength,
                           @NotNull final Object container, @NotNull final List<Object> keys,
                           @NotNull final Object part) {
            try {
                return ((XiniMap) container).with(context, maxLength, keys.get(this.key), part);
            } catch (final XiniTrap trap) {
                throw trap.at(this.span);
            }
        }
    }

    /**
     * One call of a built-in method that changes its receiver, as its function sees it while it is linked.
     *
     * <p>The receiver is argument 0 and has the type of the container the path leads to. The compiler evaluates the
     * receiver and the arguments itself, so the function only reads their types; asking for their code is an error.
     *
     * @param node the call
     * @param receiver type of the container
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ChangeCall(@NotNull HirExpr.UpdateBuiltin node, @NotNull CheckType receiver) implements BuiltinCall {

        /**
         * Returns the number of arguments, the receiver included.
         *
         * @return number of arguments
         */
        @Override
        public int count() {
            return this.node.arguments().size() + 1;
        }

        /**
         * Returns the type of one argument.
         *
         * @param argument zero-based index, the receiver first
         * @return type the checker found, or the type of the container for the receiver
         */
        @NotNull
        @Override
        public CheckType type(final int argument) {
            return argument == 0 ? this.receiver : this.node.arguments().get(argument - 1).type();
        }

        /**
         * Returns the type between the angle brackets of the call, which a changing method never has.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        public CheckType typeArgument() {
            return null;
        }

        /**
         * Refuses to compile an argument, because the compiler evaluates the arguments of a change.
         *
         * @param argument zero-based index
         * @return never
         * @throws IllegalStateException always
         */
        @NotNull
        @Override
        public LongCode asLong(final int argument) {
            throw refusedCode();
        }

        /**
         * Refuses to compile an argument, because the compiler evaluates the arguments of a change.
         *
         * @param argument zero-based index
         * @return never
         * @throws IllegalStateException always
         */
        @NotNull
        @Override
        public DoubleCode asDouble(final int argument) {
            throw refusedCode();
        }

        /**
         * Refuses to compile an argument, because the compiler evaluates the arguments of a change.
         *
         * @param argument zero-based index
         * @return never
         * @throws IllegalStateException always
         */
        @NotNull
        @Override
        public BooleanCode asBoolean(final int argument) {
            throw refusedCode();
        }

        /**
         * Refuses to compile an argument, because the compiler evaluates the arguments of a change.
         *
         * @param argument zero-based index
         * @return never
         * @throws IllegalStateException always
         */
        @NotNull
        @Override
        public ObjectCode asObject(final int argument) {
            throw refusedCode();
        }

        /**
         * Refuses to compile an argument, because the compiler evaluates the arguments of a change.
         *
         * @param argument zero-based index
         * @return never
         * @throws IllegalStateException always
         */
        @NotNull
        @Override
        public ObjectCode asValue(final int argument) {
            throw refusedCode();
        }

        /**
         * Refuses to compile an argument, because no function that changes its receiver takes a function.
         *
         * @param argument zero-based index
         * @return never
         * @throws IllegalStateException always
         */
        @NotNull
        @Override
        public FunctionCode asFunction(final int argument) {
            throw refusedCode();
        }

        /**
         * Returns the type of the call.
         *
         * @return {@code ()}
         */
        @NotNull
        @Override
        public CheckType result() {
            return CheckType.UNIT;
        }

        /**
         * Returns the location of the call, which its traps name.
         *
         * @return location of the whole call
         */
        @NotNull
        @Override
        public Span span() {
            return this.node.span();
        }

        /**
         * Returns the length limit of the running evaluation.
         *
         * @param frame frame of the running call
         * @return greatest length
         */
        @Override
        public int maxLength(@NotNull final Frame frame) {
            return Composites.maxLength(frame);
        }

        /**
         * Creates the error of a function that asks for the code of an argument.
         *
         * @return the exception to throw
         */
        @NotNull
        private static IllegalStateException refusedCode() {
            return new IllegalStateException("the compiler evaluates the arguments of a change itself");
        }
    }
}
