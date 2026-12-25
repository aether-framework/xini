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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.runtime.capability.Capability;
import de.splatgames.aether.nodes.runtime.capability.GuestClock;
import de.splatgames.aether.nodes.runtime.capability.GuestEnvironment;
import de.splatgames.aether.nodes.runtime.capability.GuestRandom;
import de.splatgames.aether.nodes.runtime.code.DoubleCode;
import de.splatgames.aether.nodes.runtime.code.LongCode;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.type.CapabilityFunction;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;

/**
 * One compiled call of a function of the clock, of the random source or of the environment.
 *
 * <p>The capability is found at the moment of the call in the capabilities of the running evaluation, so one compiled
 * body runs under any policy that grants it. A call is charged like a call of a host function: a cancellation poll;
 * the argument, if any; one call level named like the function, such as {@code clock::now}, at the location of the
 * call; one step; the read; a cancellation poll; the weight of the value, which is admitted like a value of a host
 * function. The call level is given back however the call ends.
 *
 * <p>{@code clock::now()} gives the instant of the clock at the offset UTC, {@code clock::unix_millis()} its
 * milliseconds since the epoch. {@code random::next_int(bound)} draws below a positive bound and traps with
 * {@code XINI3009} otherwise. {@code env::get(name)} gives {@code Some} with the text of the variable or {@code None}.
 * A clock that fails, or an instant that has no value of the result type, is the trap {@code XINI3018} named after the
 * function, without any text of the failure. A run that does not hold the capability is a defect of the wiring and
 * fails with an {@link IllegalStateException}, never with a value.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable after compilation and may run on several threads at once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CapabilityCalls {

    /**
     * The called function.
     */
    @NotNull
    private final CapabilityFunction function;

    /**
     * Name of the function as the script calls it.
     */
    @NotNull
    private final String label;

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
     * Code of the bound of {@code random::next_int}, or {@code null} for every other function.
     */
    @Nullable
    private final LongCode bound;

    /**
     * Name of the variable {@code env::get} reads, or {@code null} for every other function.
     */
    @Nullable
    private final String variable;

    /**
     * Declared result type, as the boundary of the host sees it.
     */
    @NotNull
    private final FunctionResultType result;

    /**
     * Layouts of the declared structs and enums.
     */
    @NotNull
    private final HostOutcomes.Layouts variants;

    /**
     * Creates a compiled call.
     *
     * @param node the call
     * @param bound code of the bound of {@code random::next_int}, or {@code null}
     * @param variable name of the variable of {@code env::get}, or {@code null}
     * @param result declared result type
     * @param variants layouts of the declared structs and enums
     */
    private CapabilityCalls(@NotNull final HirExpr.CallCapability node, @Nullable final LongCode bound,
                            @Nullable final String variable, @NotNull final FunctionResultType result,
                            @NotNull final HostOutcomes.Layouts variants) {
        this.function = node.function();
        this.label = node.function().module() + "::" + node.function().functionName();
        this.site = new GuestCallSite(this.label, node.span());
        this.span = node.span();
        this.bound = bound;
        this.variable = variable;
        this.result = result;
        this.variants = variants;
    }

    /**
     * Compiles a call whose value is held as a {@code long}.
     *
     * @param expressions compiler of the arguments
     * @param node the call, without an argument of the type {@code never}
     * @return code of the value
     * @throws IllegalArgumentException if the call does not fit its function or the carrier
     */
    @NotNull
    static LongCode asLong(@NotNull final Expressions expressions, @NotNull final HirExpr.CallCapability node) {
        final CapabilityCalls call = compile(expressions, node, Carrier.LONG);
        return (frame, context) -> (Long) call.run(frame, context);
    }

    /**
     * Compiles a call whose value is held as a {@code double}.
     *
     * @param expressions compiler of the arguments
     * @param node the call, without an argument of the type {@code never}
     * @return code of the value
     * @throws IllegalArgumentException if the call does not fit its function or the carrier
     */
    @NotNull
    static DoubleCode asDouble(@NotNull final Expressions expressions, @NotNull final HirExpr.CallCapability node) {
        final CapabilityCalls call = compile(expressions, node, Carrier.DOUBLE);
        return (frame, context) -> (Double) call.run(frame, context);
    }

    /**
     * Compiles a call whose value is held as an object.
     *
     * @param expressions compiler of the arguments
     * @param node the call, without an argument of the type {@code never}
     * @return code of the value
     * @throws IllegalArgumentException if the call does not fit its function or the carrier
     */
    @NotNull
    static ObjectCode asObject(@NotNull final Expressions expressions, @NotNull final HirExpr.CallCapability node) {
        final CapabilityCalls call = compile(expressions, node, Carrier.OBJECT);
        return call::run;
    }

    /**
     * Compiles a call and checks the carrier its parent computes with.
     *
     * @param expressions compiler of the arguments
     * @param node the call
     * @param wanted carrier of the value
     * @return the compiled call
     * @throws IllegalArgumentException if the call does not fit its function or the carrier
     */
    @NotNull
    private static CapabilityCalls compile(@NotNull final Expressions expressions,
                                           @NotNull final HirExpr.CallCapability node,
                                           @NotNull final Carrier wanted) {
        final CapabilityFunction function = node.function();
        final FunctionResultType result = FunctionResultType.from(function.result());
        if (result == null || !function.result().equals(node.type()) || expressions.carrier(node) != wanted
                || node.arguments().size() != function.parameterTypes().size()) {
            throw unfit(node);
        }
        LongCode bound = null;
        String variable = null;
        if (function == CapabilityFunction.RANDOM_NEXT_INT) {
            final HirExpr argument = node.arguments().getFirst();
            if (expressions.carrier(argument) != Carrier.LONG) {
                throw unfit(node);
            }
            bound = (LongCode) expressions.value(argument, Carrier.LONG);
        } else if (function == CapabilityFunction.ENV_GET) {
            // the constructor of the node guarantees one string literal
            final HirExpr.Literal name = (HirExpr.Literal) node.arguments().getFirst();
            if (!(name.value() instanceof final XiniValue.Text text)) {
                throw unfit(node);
            }
            variable = text.value();
        }
        // A script needs this first in the middle of a run, where the stack may end in its initialiser.
        final boolean _ = HostOutcomes.warm();
        if (function == CapabilityFunction.CLOCK_NOW) {
            final XiniValue _ = XiniValue.of(OffsetDateTime.ofInstant(Instant.EPOCH, ZoneOffset.UTC));
        }
        return new CapabilityCalls(node, bound, variable, result,
                HostOutcomes.Layouts.of(expressions.source(), function.result()));
    }

    /**
     * Runs the call.
     *
     * @param frame frame of the caller
     * @param context active execution context
     * @return the value of the call, in the form of its carrier
     * @throws XiniTrap {@code XINI3018} if the clock fails, {@code XINI3009} for a bound that is not positive,
     *         {@code XINI3013} if the text of a variable is too long
     * @throws IllegalStateException if the run does not hold the capability
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if a limit is exceeded or evaluation is cancelled
     */
    @NotNull
    private Object run(@NotNull final Frame frame, @NotNull final ExecutionContext context) {
        context.checkpoint();
        final long limit = this.bound == null ? 0L : this.bound.executeLong(frame, context);
        context.enterCall(this.site);
        try {
            context.step();
            final HostResult outcome = this.read(context, limit);
            context.checkpoint();
            return HostOutcomes.fit(context, this.label, this.result, this.variants, Composites.maxLength(frame),
                    outcome);
        } catch (final XiniTrap trap) {
            throw trap.at(this.span);
        } finally {
            context.exitCall();
        }
    }

    /**
     * Reads the capability.
     *
     * @param context active execution context, inside the frame of the function
     * @param limit bound of {@code random::next_int}, unused otherwise
     * @return the value read, as an outcome of the host
     * @throws XiniTrap {@code XINI3018} if the clock fails, {@code XINI3009} for a bound that is not positive
     * @throws IllegalStateException if the run does not hold the capability
     */
    @NotNull
    private HostResult read(@NotNull final ExecutionContext context, final long limit) {
        return switch (this.function) {
            case CLOCK_NOW, CLOCK_UNIX_MILLIS -> {
                final GuestClock clock = held(context, GuestClock.class, "clock");
                try {
                    final Instant instant = clock.now();
                    yield HostResult.of(this.function == CapabilityFunction.CLOCK_NOW
                            ? XiniValue.of(OffsetDateTime.ofInstant(instant, ZoneOffset.UTC))
                            : XiniValue.of(instant.toEpochMilli()));
                } catch (final Exception failure) {
                    // a clock that failed because the run was stopped reports the stop, not its own failure
                    context.checkpoint();
                    throw HostOutcomes.thrown(context, this.label, failure);
                }
            }
            case RANDOM_NEXT_LONG -> HostResult.of(XiniValue.of(
                    held(context, GuestRandom.class, "random source").nextLong()));
            case RANDOM_NEXT_INT -> {
                if (limit <= 0L) {
                    throw XiniTrap.of(context, XiniRuntimeCodes.EXPLICIT_FAILURE, Arg.text("message",
                            this.label + " needs a positive bound, not " + limit));
                }
                yield HostResult.of(XiniValue.of(held(context, GuestRandom.class, "random source")
                        .nextInt(Math.toIntExact(limit))));
            }
            case RANDOM_NEXT_DOUBLE -> HostResult.of(XiniValue.of(
                    held(context, GuestRandom.class, "random source").nextDouble()));
            case ENV_GET -> {
                final String text = held(context, GuestEnvironment.class, "environment")
                        .variable(Objects.requireNonNull(this.variable, "variable"));
                yield text == null ? HostResult.none() : HostResult.of(XiniValue.of(text));
            }
        };
    }

    /**
     * Finds a capability in the running evaluation.
     *
     * @param <C> type of the capability
     * @param context active execution context
     * @param kind interface of the capability
     * @param description name of the capability in the message of a defect
     * @return the capability
     * @throws IllegalStateException if the run does not hold it
     */
    @NotNull
    private <C extends Capability> C held(@NotNull final ExecutionContext context, @NotNull final Class<C> kind,
                                          @NotNull final String description) {
        final C capability = context.capabilities().find(kind);
        if (capability == null) {
            throw new IllegalStateException("the evaluation holds no " + description + ", so " + this.label
                    + " cannot run");
        }
        return capability;
    }

    /**
     * Creates the error of a call that does not fit its function.
     *
     * @param node the call
     * @return the exception to throw
     */
    @NotNull
    private static IllegalArgumentException unfit(@NotNull final HirExpr.CallCapability node) {
        return new IllegalArgumentException("the call of the type " + node.type().name() + " does not fit "
                + node.function().module() + "::" + node.function().functionName());
    }
}
