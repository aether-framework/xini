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
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.runtime.code.BooleanCode;
import de.splatgames.aether.nodes.runtime.code.DoubleCode;
import de.splatgames.aether.nodes.runtime.code.LongCode;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.runtime.builtin.BuiltinCall;
import de.splatgames.aether.xini.runtime.builtin.BuiltinCode;
import de.splatgames.aether.xini.runtime.builtin.BuiltinFunction;
import de.splatgames.aether.xini.runtime.builtin.BuiltinTable;
import de.splatgames.aether.xini.runtime.builtin.FunctionCode;
import de.splatgames.aether.xini.runtime.builtin.GuestFunction;
import de.splatgames.aether.xini.runtime.value.StructuralText;
import de.splatgames.aether.xini.runtime.value.StructuralTexts;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * One call of a built-in function, as the function sees it while its code is made.
 *
 * <p>The function asks for the code of each argument in the form it computes with, and the arguments are compiled at
 * that moment. The code it returns is taken out of its wrapper here, once, so a running call costs no more than any
 * other node of the tree.
 *
 * <p>An argument of the type {@code never} has no such form. A call with one is never linked: it ends with that
 * argument, and the function is only looked up.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BuiltinCalls implements BuiltinCall {

    /**
     * Compiler of the arguments.
     */
    @NotNull
    private final Expressions expressions;

    /**
     * The call.
     */
    @NotNull
    private final HirExpr.CallBuiltin node;

    /**
     * Creates the view of one call.
     *
     * @param expressions compiler of the arguments
     * @param node the call
     */
    private BuiltinCalls(@NotNull final Expressions expressions, @NotNull final HirExpr.CallBuiltin node) {
        this.expressions = expressions;
        this.node = node;
    }

    /**
     * Compiles a call whose value is held as a {@code long}.
     *
     * @param expressions compiler of the arguments
     * @param node the call, without an argument of the type {@code never}
     * @return code of the value
     * @throws UnsupportedFormException if the runtime has no such function
     * @throws IllegalArgumentException if the function does not accept the call or yields another kind of value
     */
    @NotNull
    static LongCode asLong(@NotNull final Expressions expressions, @NotNull final HirExpr.CallBuiltin node) {
        if (link(expressions, node) instanceof BuiltinCode.OfLong(final LongCode code)) {
            return code;
        }
        throw unfit(node);
    }

    /**
     * Compiles a call whose value is held as a {@code double}.
     *
     * @param expressions compiler of the arguments
     * @param node the call, without an argument of the type {@code never}
     * @return code of the value
     * @throws UnsupportedFormException if the runtime has no such function
     * @throws IllegalArgumentException if the function does not accept the call or yields another kind of value
     */
    @NotNull
    static DoubleCode asDouble(@NotNull final Expressions expressions, @NotNull final HirExpr.CallBuiltin node) {
        if (link(expressions, node) instanceof BuiltinCode.OfDouble(final DoubleCode code)) {
            return code;
        }
        throw unfit(node);
    }

    /**
     * Compiles a call whose value is a {@code boolean}.
     *
     * @param expressions compiler of the arguments
     * @param node the call, without an argument of the type {@code never}
     * @return code of the value
     * @throws UnsupportedFormException if the runtime has no such function
     * @throws IllegalArgumentException if the function does not accept the call or yields another kind of value
     */
    @NotNull
    static BooleanCode asBoolean(@NotNull final Expressions expressions, @NotNull final HirExpr.CallBuiltin node) {
        if (link(expressions, node) instanceof BuiltinCode.OfBoolean(final BooleanCode code)) {
            return code;
        }
        throw unfit(node);
    }

    /**
     * Compiles a call whose value is held as an object, or one of a function that never returns.
     *
     * @param expressions compiler of the arguments
     * @param node the call, without an argument of the type {@code never}
     * @return code of the value
     * @throws UnsupportedFormException if the runtime has no such function
     * @throws IllegalArgumentException if the function does not accept the call or yields another kind of value
     */
    @NotNull
    static ObjectCode asObject(@NotNull final Expressions expressions, @NotNull final HirExpr.CallBuiltin node) {
        if (link(expressions, node) instanceof BuiltinCode.OfObject(final ObjectCode code)) {
            return code;
        }
        throw unfit(node);
    }

    /**
     * Finds the function of a call.
     *
     * @param node the call
     * @return function of the standard table
     * @throws UnsupportedFormException if the runtime has no such function
     * @throws IllegalArgumentException if the call has another number of arguments than the function has parameters
     */
    @NotNull
    static BuiltinFunction function(@NotNull final HirExpr.CallBuiltin node) {
        final BuiltinSignature signature = node.function();
        final BuiltinFunction function = BuiltinTable.standard().find(signature.id());
        if (function == null) {
            throw new UnsupportedFormException("CallBuiltin", node.span());
        }
        final int receiver = signature.form() == BuiltinSignature.Form.METHOD ? 1 : 0;
        if (node.arguments().size() != signature.parameters().size() + receiver) {
            throw unfit(node);
        }
        return function;
    }

    /**
     * Makes the code of a call.
     *
     * @param expressions compiler of the arguments
     * @param node the call
     * @return code in the form the function has chosen
     */
    @NotNull
    private static BuiltinCode link(@NotNull final Expressions expressions, @NotNull final HirExpr.CallBuiltin node) {
        return function(node).link(new BuiltinCalls(expressions, node));
    }

    /**
     * Creates the error of a call that does not fit its function.
     *
     * @param node the call
     * @return the exception to throw
     */
    @NotNull
    private static IllegalArgumentException unfit(@NotNull final HirExpr.CallBuiltin node) {
        return new IllegalArgumentException("the call of the type " + node.type().name() + " does not fit "
                + node.function().id());
    }

    /**
     * Returns the number of arguments, the receiver included.
     *
     * @return number of arguments
     */
    @Override
    public int count() {
        return this.node.arguments().size();
    }

    /**
     * Returns the type of one argument.
     *
     * @param argument zero-based index, the receiver first
     * @return type the checker found
     */
    @Override
    @NotNull
    public CheckType type(final int argument) {
        return this.argument(argument).type();
    }

    /**
     * Returns the type between the angle brackets of the call.
     *
     * @return type argument, or {@code null} if the function has none
     */
    @Override
    @Nullable
    public CheckType typeArgument() {
        return this.node.typeArgument();
    }

    /**
     * Compiles one argument that is held as a {@code long}.
     *
     * @param argument zero-based index, the receiver first
     * @return code of the argument
     * @throws UnsupportedFormException if the argument uses a form that cannot be compiled
     */
    @Override
    @NotNull
    public LongCode asLong(final int argument) {
        return this.expressions.asLong(this.argument(argument));
    }

    /**
     * Compiles one argument that is held as a {@code double}.
     *
     * @param argument zero-based index, the receiver first
     * @return code of the argument
     * @throws UnsupportedFormException if the argument uses a form that cannot be compiled
     */
    @Override
    @NotNull
    public DoubleCode asDouble(final int argument) {
        return this.expressions.asDouble(this.argument(argument));
    }

    /**
     * Compiles one argument that is a {@code boolean}.
     *
     * @param argument zero-based index, the receiver first
     * @return code of the argument
     * @throws UnsupportedFormException if the argument uses a form that cannot be compiled
     */
    @Override
    @NotNull
    public BooleanCode asBoolean(final int argument) {
        return this.expressions.asBoolean(this.argument(argument));
    }

    /**
     * Compiles one argument that is held as an object.
     *
     * @param argument zero-based index, the receiver first
     * @return code of the argument
     * @throws UnsupportedFormException if the argument uses a form that cannot be compiled
     */
    @Override
    @NotNull
    public ObjectCode asObject(final int argument) {
        return this.expressions.asObject(this.argument(argument));
    }

    /**
     * Compiles one argument of any type, whose values are boxed as a list holds them.
     *
     * @param argument zero-based index, the receiver first
     * @return code of the argument
     * @throws UnsupportedFormException if the argument uses a form that cannot be compiled
     */
    @Override
    @NotNull
    public ObjectCode asValue(final int argument) {
        final Operands operand = new Operands(this.expressions, 1);
        operand.add(this.argument(argument), null);
        return operand::first;
    }

    /**
     * Compiles one argument whose value is a function.
     *
     * <p>The parameters are stored with the carriers of the argument's own type. A parameter of the type {@code never}
     * has none; no call can pass it a value.
     *
     * @param argument zero-based index, the receiver first
     * @return code that yields the callable function
     * @throws IllegalArgumentException if the argument is no function
     * @throws UnsupportedFormException if the argument uses a form that cannot be compiled
     */
    @Override
    @NotNull
    public FunctionCode asFunction(final int argument) {
        final HirExpr expression = this.argument(argument);
        final CheckType type = expression.type();
        if (type.form() != CheckType.Form.FUNCTION) {
            throw new IllegalArgumentException("argument " + argument + " of the type " + type.name()
                    + " is no function");
        }
        final List<CheckType> types = type.arguments();
        final Carrier[] carriers = new Carrier[types.size() - 1];
        for (int index = 0; index < carriers.length; index++) {
            final CheckType parameter = types.get(index);
            carriers[index] = parameter.form() == CheckType.Form.NEVER ? null : Carrier.of(parameter);
        }
        final ObjectCode callee = this.expressions.asObject(expression);
        final GuestCallSite site = new GuestCallSite(Expressions.CLOSURE_NAME, this.node.span());
        return (frame, context) -> new Guest((Callee) callee.execute(frame, context), Run.of(frame), site, carriers);
    }

    /**
     * Returns the type of the call.
     *
     * @return type the checker found
     */
    @Override
    @NotNull
    public CheckType result() {
        return this.node.type();
    }

    /**
     * Returns the location of the call, which its traps name.
     *
     * @return location of the whole call
     */
    @Override
    @NotNull
    public Span span() {
        return this.node.span();
    }

    /**
     * Returns the greatest length of a string in the running evaluation.
     *
     * @param frame frame of the running call
     * @return greatest number of UTF-16 units
     */
    @Override
    public int maxLength(@NotNull final Frame frame) {
        return Composites.maxLength(frame);
    }

    /**
     * Returns the writer of the structural text of the first argument.
     *
     * @return writer by the static type of the argument
     * @since 0.2.0
     */
    @Override
    @NotNull
    public StructuralText text() {
        final Linker linker = this.expressions.linker();
        return linker.texts().of(this.type(0), linker.source().shapes());
    }

    /**
     * Returns the name of the static type of the first argument.
     *
     * @return the name, with the modules of declared types
     * @since 0.2.0
     */
    @Override
    @NotNull
    public String typeName() {
        return StructuralTexts.typeName(this.type(0), this.expressions.linker().source().shapes());
    }

    /**
     * Returns one argument.
     *
     * @param argument zero-based index, the receiver first
     * @return the expression
     */
    @NotNull
    private HirExpr argument(final int argument) {
        return this.node.arguments().get(argument);
    }

    /**
     * A function value of the script, called by a built-in function.
     *
     * <p>A call opens a frame of the function, stores the arguments in its parameters, binds what a closure captured
     * and runs the body as {@link Invocation} does: one more level of the call depth and of the active levels, one
     * step, then the body. Nothing catches a trap of the body, so it keeps its own code, place and guest frame.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Guest implements GuestFunction {

        /**
         * The function or closure.
         */
        @NotNull
        private final Callee target;

        /**
         * State of the evaluation the call of the built-in function belongs to.
         */
        @NotNull
        private final Run run;

        /**
         * Guest frame of each call.
         */
        @NotNull
        private final GuestCallSite site;

        /**
         * Carrier of each parameter, {@code null} for one of the type {@code never}.
         */
        @Nullable
        private final Carrier @NotNull [] carriers;

        /**
         * Creates the callable function of one call of a built-in function.
         *
         * @param target the function or closure
         * @param run state of the evaluation
         * @param site guest frame of each call
         * @param carriers carrier of each parameter, not copied
         */
        private Guest(@NotNull final Callee target, @NotNull final Run run, @NotNull final GuestCallSite site,
                      @Nullable final Carrier @NotNull [] carriers) {
            this.target = target;
            this.run = run;
            this.site = site;
            this.carriers = carriers;
        }

        /**
         * Calls the function once in a fresh frame.
         *
         * @param context active execution context
         * @param arguments one boxed value per parameter
         * @return the boxed result
         * @throws IllegalArgumentException if the number of arguments differs from the number of parameters
         * @throws IllegalStateException if a parameter of the type {@code never} gets a value or a function of the
         *         type {@code never} returns
         */
        @NotNull
        @Override
        public Object call(@NotNull final ExecutionContext context, @NotNull final Object... arguments) {
            if (arguments.length != this.carriers.length) {
                throw new IllegalArgumentException("the function takes " + this.carriers.length + " arguments, not "
                        + arguments.length);
            }
            final Unit unit = this.target.unit();
            final Frame inner = unit.open(this.run);
            for (int index = 0; index < arguments.length; index++) {
                final Carrier carrier = this.carriers[index];
                if (carrier == null) {
                    throw new IllegalStateException("a parameter of the type never got a value");
                }
                carrier.store(inner, unit.parameter(index), arguments[index]);
            }
            this.target.bind(inner);
            unit.call(this.run, inner, this.site, context);
            final Carrier result = unit.carrier();
            if (result == null) {
                throw new IllegalStateException("a function of the type never returned");
            }
            return result.returned(inner);
        }
    }
}
