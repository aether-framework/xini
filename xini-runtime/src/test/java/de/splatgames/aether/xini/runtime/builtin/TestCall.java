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
import de.splatgames.aether.nodes.runtime.code.BooleanCode;
import de.splatgames.aether.nodes.runtime.code.DoubleCode;
import de.splatgames.aether.nodes.runtime.code.LongCode;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.runtime.frame.SlotScope;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.Charges;
import de.splatgames.aether.xini.runtime.value.StructuralText;
import de.splatgames.aether.xini.runtime.value.StructuralTexts;
import de.splatgames.aether.xini.runtime.value.ValueShapes;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Plays the compiler for one call of a built-in function: every argument is code that returns a given value.
 *
 * <p>An argument whose value is a {@link RuntimeException} throws it. The call records which arguments were compiled
 * and which ones ran. The code of the arguments charges nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TestCall implements BuiltinCall {

    /**
     * Location of every call.
     */
    @NotNull
    static final Span SPAN = Span.of(SourceId.of(1), 10, 20);

    /**
     * Length limit of a call that has no other one.
     */
    static final int MAX_LENGTH = 1_000_000;

    /**
     * Declarations of a program that declares no types.
     */
    @NotNull
    private static final ValueShapes NO_TYPES = new ValueShapes() {
        @NotNull
        @Unmodifiable
        @Override
        public List<TypeTable.Variant> variants(@NotNull final XiniSymbol.Item declaration) {
            throw new IllegalArgumentException(declaration.name().text());
        }

        @Nullable
        @Override
        public String moduleOf(@NotNull final CheckType type) {
            return null;
        }
    };

    /**
     * Types of the arguments.
     */
    @NotNull
    private final List<CheckType> types;

    /**
     * Values of the arguments, as a composite holds them.
     */
    @NotNull
    private final List<Object> values;

    /**
     * Type argument of the call.
     */
    @Nullable
    private final CheckType typeArgument;

    /**
     * Length limit of the call.
     */
    private final int maxLength;

    /**
     * Type of the call, or {@code null} to derive it from the receiver.
     */
    @Nullable
    private final CheckType result;

    /**
     * Arguments in the order they were compiled.
     */
    @NotNull
    private final List<Integer> compiled = new ArrayList<>();

    /**
     * Arguments in the order they ran.
     */
    @NotNull
    private final List<Integer> ran = new ArrayList<>();

    /**
     * Creates a call.
     *
     * @param types types of the arguments
     * @param values values of the arguments
     * @param typeArgument type argument, or {@code null}
     * @param maxLength length limit
     */
    TestCall(@NotNull final List<CheckType> types, @NotNull final List<?> values,
             @Nullable final CheckType typeArgument, final int maxLength) {
        this(types, values, typeArgument, maxLength, null);
    }

    /**
     * Creates a call of a given type.
     *
     * @param types argument types, the receiver first
     * @param values argument values as a composite holds them, or exceptions to throw
     * @param typeArgument type argument, or {@code null}
     * @param maxLength length limit
     * @param result type of the call, or {@code null} to derive it from the receiver
     */
    TestCall(@NotNull final List<CheckType> types, @NotNull final List<?> values,
             @Nullable final CheckType typeArgument, final int maxLength, @Nullable final CheckType result) {
        this.types = List.copyOf(types);
        this.values = List.copyOf(values);
        this.typeArgument = typeArgument;
        this.maxLength = maxLength;
        this.result = result;
    }

    /**
     * Creates a call without a type argument whose arguments have one type.
     *
     * @param type type of every argument
     * @param values values of the arguments
     * @return the call
     */
    @NotNull
    static TestCall of(@NotNull final CheckType type, @NotNull final Object... values) {
        return new TestCall(Collections.nCopies(values.length, type), List.of(values), null, MAX_LENGTH);
    }

    /**
     * Runs the code of a call once.
     *
     * @param code compiled call
     * @param context active execution context
     * @return the result as a composite holds it
     */
    @NotNull
    static Object run(@NotNull final BuiltinCode code, @NotNull final ExecutionContext context) {
        final SlotScope scope = SlotScope.function("test");
        scope.close();
        final Frame frame = new Frame(scope.layout(), null);
        return Objects.requireNonNull(switch (code) {
            case final BuiltinCode.OfLong of -> (Object) of.code().executeLong(frame, context);
            case final BuiltinCode.OfDouble of -> (Object) of.code().executeDouble(frame, context);
            case final BuiltinCode.OfBoolean of -> (Object) of.code().executeBoolean(frame, context);
            case final BuiltinCode.OfObject of -> of.code().execute(frame, context);
            case final BuiltinCode.OfChange _ -> throw new IllegalArgumentException("a change runs with its call");
        }, "result");
    }

    /**
     * Runs the code of this call once, and plays the compiler for a change.
     *
     * <p>A change evaluates the arguments after the receiver, charges one step, reads the receiver, prepares, charges
     * the units of the receiver and builds the changed receiver, which is the result. A change that does nothing gives
     * the receiver.
     *
     * @param code code linked with this call
     * @param context active execution context
     * @return the result as a composite holds it
     */
    @NotNull
    Object execute(@NotNull final BuiltinCode code, @NotNull final ExecutionContext context) {
        if (!(code instanceof BuiltinCode.OfChange(final ContainerChange change))) {
            return run(code, context);
        }
        final List<Object> arguments = new ArrayList<>();
        for (int argument = 1; argument < this.types.size(); argument++) {
            arguments.add(this.value(argument));
        }
        context.step(1L);
        final Object container = this.value(0);
        try {
            if (!change.prepare(context, container, arguments, this.maxLength)) {
                return container;
            }
            Charges.change(context, List.of(), change.units(container, arguments));
            return change.apply(context, container, arguments, this.maxLength);
        } catch (final XiniTrap trap) {
            throw trap.at(SPAN);
        }
    }

    /**
     * Links and runs one function of the standard table with the default limits.
     *
     * @param name name of the function
     * @param call call site
     * @return the result as a composite holds it
     */
    @NotNull
    static Object run(@NotNull final String name, @NotNull final TestCall call) {
        final BuiltinFunction function = Objects.requireNonNull(BuiltinTable.standard().find(name), name);
        return call.execute(function.link(call), ExecutionContext.builder().build());
    }

    /**
     * Returns the arguments in the order they were compiled.
     *
     * @return argument indices
     */
    @NotNull
    List<Integer> compiled() {
        return this.compiled;
    }

    /**
     * Returns the arguments in the order they ran.
     *
     * @return argument indices
     */
    @NotNull
    List<Integer> ran() {
        return this.ran;
    }

    /**
     * Returns the number of arguments.
     *
     * @return argument count
     */
    @Override
    public int count() {
        return this.types.size();
    }

    /**
     * Returns the type of one argument.
     *
     * @param argument argument index
     * @return its type
     */
    @NotNull
    @Override
    public CheckType type(final int argument) {
        return this.types.get(argument);
    }

    /**
     * Returns the type argument.
     *
     * @return type argument, or {@code null}
     */
    @Nullable
    @Override
    public CheckType typeArgument() {
        return this.typeArgument;
    }

    /**
     * Compiles an integer argument.
     *
     * @param argument argument index
     * @return code that returns its value
     */
    @NotNull
    @Override
    public LongCode asLong(final int argument) {
        this.compiled.add(argument);
        return (frame, context) -> (Long) this.value(argument);
    }

    /**
     * Compiles a floating-point argument.
     *
     * @param argument argument index
     * @return code that returns its value
     */
    @NotNull
    @Override
    public DoubleCode asDouble(final int argument) {
        this.compiled.add(argument);
        return (frame, context) -> (Double) this.value(argument);
    }

    /**
     * Compiles a truth value.
     *
     * @param argument argument index
     * @return code that returns its value
     */
    @NotNull
    @Override
    public BooleanCode asBoolean(final int argument) {
        this.compiled.add(argument);
        return (frame, context) -> (Boolean) this.value(argument);
    }

    /**
     * Compiles an argument held as an object.
     *
     * @param argument argument index
     * @return code that returns its value
     */
    @NotNull
    @Override
    public ObjectCode asObject(final int argument) {
        this.compiled.add(argument);
        final CheckType type = this.types.get(argument);
        if (type.equals(CheckType.INT) || type.equals(CheckType.DOUBLE) || type.equals(CheckType.BOOLEAN)) {
            throw new IllegalArgumentException("argument " + argument + " is no object");
        }
        return (frame, context) -> this.value(argument);
    }

    /**
     * Compiles an argument of any type.
     *
     * @param argument argument index
     * @return code that returns its value
     */
    @NotNull
    @Override
    public ObjectCode asValue(final int argument) {
        this.compiled.add(argument);
        return (frame, context) -> this.value(argument);
    }

    /**
     * Returns code that yields the function the value of an argument is.
     *
     * @param argument zero-based index
     * @return code of the argument
     * @throws IllegalArgumentException if the type of the argument is no function type
     */
    @NotNull
    @Override
    public FunctionCode asFunction(final int argument) {
        this.compiled.add(argument);
        if (this.types.get(argument).form() != CheckType.Form.FUNCTION) {
            throw new IllegalArgumentException("argument " + argument + " is no function");
        }
        return (frame, context) -> (GuestFunction) this.value(argument);
    }

    /**
     * Returns the type of the call: the one given, or else the element of the receiver if it has one, or else the type
     * of the receiver.
     *
     * <p>Only functions that return an element or a combination of elements ask for it.
     *
     * @return type of the result
     */
    @NotNull
    @Override
    public CheckType result() {
        if (this.result != null) {
            return this.result;
        }
        final CheckType receiver = this.types.getFirst();
        return receiver.arguments().isEmpty() ? receiver : receiver.arguments().getFirst();
    }

    /**
     * Returns the location of the call.
     *
     * @return {@link #SPAN}
     */
    @NotNull
    @Override
    public Span span() {
        return SPAN;
    }

    /**
     * Returns the length limit.
     *
     * @param frame frame of the running call
     * @return length limit
     */
    @Override
    public int maxLength(@NotNull final Frame frame) {
        Objects.requireNonNull(frame, "frame");
        return this.maxLength;
    }

    /**
     * Records that an argument runs and returns its value.
     *
     * @param argument argument index
     * @return its value
     */
    @NotNull
    private Object value(final int argument) {
        this.ran.add(argument);
        final Object value = this.values.get(argument);
        if (value instanceof final RuntimeException failure) {
            throw failure;
        }
        return value;
    }

    /**
     * Returns the writer of the first argument, whose type uses no declared type.
     *
     * @return the writer
     */
    @NotNull
    @Override
    public StructuralText text() {
        return new StructuralTexts().of(this.types.getFirst(), NO_TYPES);
    }

    /**
     * Returns the name of the type of the first argument.
     *
     * @return the name
     */
    @NotNull
    @Override
    public String typeName() {
        return this.types.getFirst().name();
    }
}
