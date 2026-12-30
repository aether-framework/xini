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
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.host.HostBindings;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.value.Values;
import de.splatgames.aether.xini.runtime.value.VariantTypes;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * One compiled call {@code host::name(..)} of a host function.
 *
 * <p>The call is bound by the declared name, a constant of the compiled code; the implementation is found at the moment
 * of the call in the {@link HostBindings} of the running evaluation, so one compiled body runs under any policy that
 * registers the function. A call runs in a fixed order: a cancellation poll; the arguments, left to right; one call
 * level named {@code host::name} at the location of the call; one step; each argument converted to a model value and
 * its weight charged; the function; a cancellation poll; the outcome fitted to the declared result type and admitted.
 * The call level is given back however the call ends.
 *
 * <p>Whatever the function throws becomes the trap {@code XINI3018}, which names the class of the exception and keeps
 * the exception as its cause; an {@link Error} passes. A run that does not hold the function is a defect of the wiring
 * and fails with an {@link IllegalStateException}, never with a value.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable after compilation and may run on several threads at once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HostCalls {

    /**
     * Declared name of the function, without {@code host::}.
     */
    @NotNull
    private final String name;

    /**
     * Name of the function as the script calls it.
     */
    @NotNull
    private final String label;

    /**
     * Declared signature of the function.
     */
    @NotNull
    private final HostSignature signature;

    /**
     * Name and location of the call level.
     */
    @NotNull
    private final GuestCallSite site;

    /**
     * Location of the whole call, where its traps are reported.
     */
    @NotNull
    private final Span span;

    /**
     * Carriers of the arguments.
     */
    @NotNull
    private final Carrier[] carriers;

    /**
     * Code of the arguments, each of the interface its carrier names.
     */
    @NotNull
    private final Object[] arguments;

    /**
     * Key types of the parameters.
     */
    @NotNull
    private final XiniType[] parameters;

    /**
     * Declared result type.
     */
    @NotNull
    private final FunctionResultType result;

    /**
     * Layouts of the declared structs and enums of each parameter.
     *
     * @since 0.2.0
     */
    @NotNull
    private final VariantTypes[] parameterVariants;

    /**
     * Layouts of the declared structs and enums of the result.
     *
     * @since 0.2.0
     */
    @NotNull
    private final HostOutcomes.Layouts resultVariants;

    /**
     * Creates a compiled call.
     *
     * @param signature declared signature of the function
     * @param span location of the call
     * @param carriers carriers of the arguments, not copied
     * @param arguments code of the arguments, not copied
     * @param parameterVariants layouts of the declared structs and enums of each parameter, not copied
     * @param resultVariants layouts of the declared structs and enums of the result
     */
    private HostCalls(@NotNull final HostSignature signature, @NotNull final Span span,
                      @NotNull final Carrier[] carriers, @NotNull final Object[] arguments,
                      @NotNull final VariantTypes[] parameterVariants,
                      @NotNull final HostOutcomes.Layouts resultVariants) {
        this.signature = signature;
        this.name = signature.name();
        this.label = "host::" + signature.name();
        this.site = new GuestCallSite(this.label, span);
        this.span = span;
        this.carriers = carriers;
        this.arguments = arguments;
        this.parameters = signature.parameters().toArray(XiniType[]::new);
        this.result = signature.result();
        this.parameterVariants = parameterVariants;
        this.resultVariants = resultVariants;
    }

    /**
     * Compiles a call whose value is held as a {@code long}.
     *
     * @param expressions compiler of the arguments
     * @param node the call, without an argument of the type {@code never}
     * @return code of the value
     * @throws UnsupportedFormException if the source answers no signature
     * @throws IllegalArgumentException if the call does not fit the signature
     */
    @NotNull
    static LongCode asLong(@NotNull final Expressions expressions, @NotNull final HirExpr.CallHost node) {
        final HostCalls call = compile(expressions, node, Carrier.LONG);
        return (frame, context) -> (Long) call.run(frame, context);
    }

    /**
     * Compiles a call whose value is held as a {@code double}.
     *
     * @param expressions compiler of the arguments
     * @param node the call, without an argument of the type {@code never}
     * @return code of the value
     * @throws UnsupportedFormException if the source answers no signature
     * @throws IllegalArgumentException if the call does not fit the signature
     */
    @NotNull
    static DoubleCode asDouble(@NotNull final Expressions expressions, @NotNull final HirExpr.CallHost node) {
        final HostCalls call = compile(expressions, node, Carrier.DOUBLE);
        return (frame, context) -> (Double) call.run(frame, context);
    }

    /**
     * Compiles a call whose value is a {@code boolean}.
     *
     * @param expressions compiler of the arguments
     * @param node the call, without an argument of the type {@code never}
     * @return code of the value
     * @throws UnsupportedFormException if the source answers no signature
     * @throws IllegalArgumentException if the call does not fit the signature
     */
    @NotNull
    static BooleanCode asBoolean(@NotNull final Expressions expressions, @NotNull final HirExpr.CallHost node) {
        final HostCalls call = compile(expressions, node, Carrier.BOOLEAN);
        return (frame, context) -> (Boolean) call.run(frame, context);
    }

    /**
     * Compiles a call whose value is held as an object.
     *
     * @param expressions compiler of the arguments
     * @param node the call, without an argument of the type {@code never}
     * @return code of the value
     * @throws UnsupportedFormException if the source answers no signature
     * @throws IllegalArgumentException if the call does not fit the signature
     */
    @NotNull
    static ObjectCode asObject(@NotNull final Expressions expressions, @NotNull final HirExpr.CallHost node) {
        final HostCalls call = compile(expressions, node, Carrier.OBJECT);
        return call::run;
    }

    /**
     * Finds and checks the declared signature of a call.
     *
     * <p>A call is refused even where it is never reached, so a call with an argument of the type {@code never} asks
     * for its signature as well.
     *
     * @param source supplier of the signatures
     * @param node the call
     * @return the boundary signature
     * @throws UnsupportedFormException if the source answers no signature
     * @throws IllegalArgumentException if the signature cannot cross the boundary or does not fit the call
     */
    @NotNull
    static HostSignature signature(@NotNull final CompileSource source, @NotNull final HirExpr.CallHost node) {
        final FunctionSignature declared = source.externSignature(node.function());
        if (declared == null) {
            throw new UnsupportedFormException("CallHost", node.span());
        }
        final HostSignature signature = declared.toHostSignature();
        if (signature == null || node.arguments().size() != signature.parameters().size()) {
            throw unfit(node);
        }
        return signature;
    }

    /**
     * Compiles a call and checks the carrier its parent computes with.
     *
     * @param expressions compiler of the arguments
     * @param node the call
     * @param wanted carrier of the value
     * @return the compiled call
     * @throws UnsupportedFormException if the source answers no signature
     * @throws IllegalArgumentException if the call does not fit the signature or the carrier
     */
    @NotNull
    private static HostCalls compile(@NotNull final Expressions expressions, @NotNull final HirExpr.CallHost node,
                                     @NotNull final Carrier wanted) {
        final HostSignature signature = signature(expressions.source(), node);
        final FunctionSignature declared = Objects.requireNonNull(
                expressions.source().externSignature(node.function()), "signature");
        final FunctionResultType expected = FunctionResultType.from(node.type());
        if (!signature.result().equals(expected) || expressions.carrier(node) != wanted) {
            throw unfit(node);
        }
        final int count = node.arguments().size();
        final Carrier[] carriers = new Carrier[count];
        final Object[] arguments = new Object[count];
        final VariantTypes[] variants = new VariantTypes[count];
        for (int index = 0; index < count; index++) {
            final HirExpr argument = node.arguments().get(index);
            carriers[index] = expressions.carrier(argument);
            if (carriers[index] != Carrier.of(declared.parameterTypes().get(index))) {
                throw unfit(node);
            }
            arguments[index] = expressions.value(argument, carriers[index]);
            variants[index] = expressions.source().variants(declared.parameterTypes().get(index));
        }
        // A script needs these first in the middle of a run, where the stack may end in their initialisers.
        Objects.requireNonNull(new BoundCall(signature, new XiniValue[0]).functionName(), "name");
        final boolean _ = HostOutcomes.warm();
        return new HostCalls(signature, node.span(), carriers, arguments, variants,
                HostOutcomes.Layouts.of(expressions.source(), declared.result()));
    }

    /**
     * Runs the call.
     *
     * @param frame frame of the caller
     * @param context active execution context
     * @return the value of the call, in the form of its carrier
     * @throws XiniTrap {@code XINI3018} if the function fails, {@code XINI3013} or {@code XINI3006} if a value is too
     *         long, too heavy or too deep
     * @throws IllegalStateException if the run does not hold the function, or holds one of another signature
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if a limit is exceeded or evaluation is cancelled
     */
    @NotNull
    private Object run(@NotNull final Frame frame, @NotNull final ExecutionContext context) {
        context.checkpoint();
        final Object[] values = new Object[this.arguments.length];
        for (int index = 0; index < values.length; index++) {
            final Object argument = this.arguments[index];
            final Carrier carrier = this.carriers[index];
            // A switch would add a class whose initialiser first runs in a script, where the stack may end in it.
            if (carrier == Carrier.LONG) {
                values[index] = ((LongCode) argument).executeLong(frame, context);
            } else if (carrier == Carrier.DOUBLE) {
                values[index] = ((DoubleCode) argument).executeDouble(frame, context);
            } else if (carrier == Carrier.BOOLEAN) {
                values[index] = ((BooleanCode) argument).executeBoolean(frame, context);
            } else {
                values[index] = ((ObjectCode) argument).execute(frame, context);
            }
        }
        context.enterCall(this.site);
        try {
            context.step();
            final XiniValue[] models = new XiniValue[values.length];
            for (int index = 0; index < values.length; index++) {
                models[index] = Values.toModel(context, values[index], this.parameters[index],
                        this.parameterVariants[index]);
                context.allocate(Values.weight(values[index]));
            }
            final HostBindings.Registration registration = this.registration(context);
            final HostResult outcome = this.invoke(context, registration, models);
            context.checkpoint();
            return HostOutcomes.fit(context, this.label, this.result, this.resultVariants, Composites.maxLength(frame),
                    outcome);
        } catch (final XiniTrap trap) {
            throw trap.at(this.span);
        } finally {
            context.exitCall();
        }
    }

    /**
     * Calls the function and turns what it throws into a trap.
     *
     * @param context active execution context, inside the frame of the function
     * @param registration the registered function
     * @param models converted arguments
     * @return what the function returned, possibly {@code null}
     * @throws XiniTrap {@code XINI3018} if the function throws an exception
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation was stopped while the function ran
     */
    @Nullable
    private HostResult invoke(@NotNull final ExecutionContext context,
                              @NotNull final HostBindings.Registration registration,
                              @NotNull final XiniValue[] models) {
        try {
            return registration.function().call(new BoundCall(this.signature, models));
        } catch (final Exception failure) {
            // a function that failed because the run was stopped reports the stop, not its own failure
            context.checkpoint();
            throw HostOutcomes.thrown(context, this.label, failure);
        }
    }

    /**
     * Finds the registration of the function in the running evaluation.
     *
     * @param context active execution context
     * @return the registration
     * @throws IllegalStateException if the run holds no host functions, not this one, or one whose signature is not
     *         the declared one
     */
    @NotNull
    private HostBindings.Registration registration(@NotNull final ExecutionContext context) {
        final HostBindings bindings = context.capabilities().find(HostBindings.class);
        if (bindings == null) {
            throw new IllegalStateException("the evaluation holds no host functions, so " + this.label
                    + " cannot run");
        }
        final HostBindings.Registration registration = bindings.find(this.name);
        if (registration == null || !this.declares(registration.signature())) {
            throw new IllegalStateException("the evaluation holds no host function " + this.label + " of the"
                    + " declared signature");
        }
        return registration;
    }

    /**
     * Reports whether a registered signature is the one the file declares.
     *
     * <p>The parameter types and the result type have to be equal, not only the number of parameters, so a function
     * registered for other types is never called with values of these. This is the one place that compares them. A
     * quantity type is compared by its structure, its name, base type and units, so two files that declare the same
     * quantity type declare one type for the host.
     *
     * @param registered signature of the registration
     * @return whether it equals the declared signature
     */
    private boolean declares(@NotNull final HostSignature registered) {
        return registered.equals(this.signature);
    }

    /**
     * Creates the error of a call that does not fit its signature.
     *
     * @param node the call
     * @return the exception to throw
     */
    @NotNull
    private static IllegalArgumentException unfit(@NotNull final HirExpr.CallHost node) {
        return new IllegalArgumentException("the call of the type " + node.type().name() + " does not fit the"
                + " declared host function " + node.function().name().text());
    }
}
