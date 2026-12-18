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
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Predicate;

/**
 * Implements the methods of optional values and of results that take no function.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OutcomeRows {

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private OutcomeRows() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the methods of both types.
     *
     * @return immutable function rows
     */
    @NotNull
    static List<BuiltinFunction> rows() {
        final CheckType.Form option = CheckType.Form.OPTIONAL;
        final CheckType.Form result = CheckType.Form.RESULT;
        return List.of(
                new BuiltinFunction("Option.is_some", Shapes.CONSTANT,
                        (call, cost) -> test(call, cost, option, XiniVariant::isSome)),
                new BuiltinFunction("Option.is_none", Shapes.CONSTANT,
                        (call, cost) -> test(call, cost, option, XiniVariant::isNone)),
                new BuiltinFunction("Option.unwrap_or", Shapes.CONSTANT,
                        (call, cost) -> unwrapOr(call, cost, option)),
                new BuiltinFunction("Option.ok_or", Shapes.OPTIONAL, OutcomeRows::okOr),
                new BuiltinFunction("Option.unwrap", Shapes.CONSTANT, (call, cost) -> unwrap(call, cost, option)),
                new BuiltinFunction("Option.expect", Shapes.CONSTANT, (call, cost) -> expect(call, cost, option)),
                new BuiltinFunction("Result.is_ok", Shapes.CONSTANT,
                        (call, cost) -> test(call, cost, result, XiniVariant::isOk)),
                new BuiltinFunction("Result.is_err", Shapes.CONSTANT,
                        (call, cost) -> test(call, cost, result, XiniVariant::isErr)),
                new BuiltinFunction("Result.unwrap_or", Shapes.CONSTANT,
                        (call, cost) -> unwrapOr(call, cost, result)),
                new BuiltinFunction("Result.ok", Shapes.OPTIONAL, (call, cost) ->
                        one(call, cost, result, null, (context, outcome) -> outcome.isOk()
                                ? XiniVariant.some(context, outcome.field(0)) : XiniVariant.none())),
                new BuiltinFunction("Result.unwrap", Shapes.CONSTANT, (call, cost) -> unwrap(call, cost, result)),
                new BuiltinFunction("Result.expect", Shapes.CONSTANT, (call, cost) -> expect(call, cost, result)));
    }

    /**
     * Compiles a question about the form of the receiver.
     *
     * @param call call site
     * @param cost cost of the method
     * @param form form of the receiver
     * @param question the question
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode test(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                    @NotNull final CheckType.Form form,
                                    @NotNull final Predicate<XiniVariant> question) {
        return one(call, cost, form, XiniType.BOOLEAN, (context, outcome) -> question.test(outcome));
    }

    /**
     * Compiles {@code unwrap}. The trap does not show the error of a result.
     *
     * @param call call site
     * @param cost cost of the method
     * @param form form of the receiver
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode unwrap(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                      @NotNull final CheckType.Form form) {
        return one(call, cost, form, value(call, form), (context, outcome) -> {
            if (isPresent(outcome)) {
                return outcome.field(0);
            }
            throw absent(context, "unwrap", "");
        });
    }

    /**
     * Compiles {@code expect}, whose trap shows a text of the script.
     *
     * @param call call site
     * @param cost cost of the method
     * @param form form of the receiver
     * @return code of the call
     * @throws IllegalArgumentException if the argument is no string
     */
    @NotNull
    private static BuiltinCode expect(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                      @NotNull final CheckType.Form form) {
        return two(call, cost, form, CheckType.STRING, value(call, form), (context, outcome, message) -> {
            if (isPresent(outcome)) {
                return outcome.field(0);
            }
            throw absent(context, "expect", ": " + Shapes.shown((String) message));
        });
    }

    /**
     * Compiles {@code unwrap_or}, whose argument runs in any case.
     *
     * @param call call site
     * @param cost cost of the method
     * @param form form of the receiver
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode unwrapOr(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                        @NotNull final CheckType.Form form) {
        final XiniType value = value(call, form);
        return two(call, cost, form, call.type(0).arguments().getFirst(), value,
                (context, outcome, fallback) -> isPresent(outcome) ? outcome.field(0) : fallback);
    }

    /**
     * Compiles {@code ok_or}, which turns an optional value into a result.
     *
     * @param call call site
     * @param cost cost of the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode okOr(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost) {
        return two(call, cost, CheckType.Form.OPTIONAL, CheckType.NEVER, null, (context, outcome, error) ->
                outcome.isSome() ? XiniVariant.ok(context, outcome.field(0)) : XiniVariant.err(context, error));
    }

    /**
     * Returns whether a receiver holds the value the script asks for.
     *
     * @param outcome optional value or result
     * @return whether it is {@code Some} or {@code Ok}
     */
    private static boolean isPresent(@NotNull final XiniVariant outcome) {
        return outcome.isSome() || outcome.isOk();
    }

    /**
     * Creates the trap of a value that is not there.
     *
     * @param context active execution context
     * @param method name of the method
     * @param detail empty text, or the text of the script behind a colon
     * @return trap to throw, without a location
     */
    @NotNull
    private static XiniTrap absent(@NotNull final ExecutionContext context, @NotNull final String method,
                                   @NotNull final String detail) {
        return XiniTrap.of(context, XiniRuntimeCodes.ABSENT_VALUE, Arg.text("method", method),
                Arg.text("detail", detail));
    }

    /**
     * Requires the form of the receiver.
     *
     * @param call call site
     * @param form form the method belongs to
     * @throws IllegalArgumentException if the call has no receiver or another one
     */
    private static void requireForm(@NotNull final BuiltinCall call, @NotNull final CheckType.Form form) {
        if (call.count() == 0 || call.type(0).form() != form) {
            throw new IllegalArgumentException("the receiver of the function has another type");
        }
    }

    /**
     * Returns the type of a call that gives the value inside its receiver.
     *
     * @param call call site
     * @param form form of the receiver
     * @return scalar type of the result, or {@code null} if the result is another object
     * @throws IllegalArgumentException if the receiver has another form, or holds values of another type
     */
    @Nullable
    private static XiniType value(@NotNull final BuiltinCall call, @NotNull final CheckType.Form form) {
        requireForm(call, form);
        Shapes.requireAlike(call.type(0).arguments().getFirst(), call.result());
        return call.result().atom();
    }

    /**
     * Compiles a method without further arguments.
     *
     * @param call call site
     * @param cost cost of the method
     * @param form form of the receiver
     * @param result scalar type of the result, or {@code null} if the result is another object
     * @param operation work of the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode one(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                   @NotNull final CheckType.Form form, @Nullable final XiniType result,
                                   @NotNull final Operation operation) {
        Shapes.requireCount(call, 1);
        requireForm(call, form);
        final ObjectCode receiver = call.asObject(0);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return Shapes.unboxed(result, (frame, context) -> {
            final XiniVariant outcome = (XiniVariant) receiver.execute(frame, context);
            context.step(steps);
            try {
                return operation.apply(context, outcome);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a method with one argument.
     *
     * @param call call site
     * @param cost cost of the method
     * @param form form of the receiver
     * @param expected type of the argument, or {@code never} if every type fits
     * @param result scalar type of the result, or {@code null} if the result is another object
     * @param operation work of the method
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode two(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                   @NotNull final CheckType.Form form, @NotNull final CheckType expected,
                                   @Nullable final XiniType result, @NotNull final PairOperation operation) {
        Shapes.requireCount(call, 2);
        requireForm(call, form);
        Shapes.requireAlike(expected, call.type(1));
        final ObjectCode receiver = call.asObject(0);
        final ObjectCode argument = call.asValue(1);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return Shapes.unboxed(result, (frame, context) -> {
            final XiniVariant outcome = (XiniVariant) receiver.execute(frame, context);
            final Object value = argument.execute(frame, context);
            context.step(steps);
            try {
                return operation.apply(context, outcome, value);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Work of a method without further arguments.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Operation {

        /**
         * Computes the result.
         *
         * @param context active execution context
         * @param outcome receiver
         * @return the result as a list holds it
         */
        @NotNull
        Object apply(@NotNull final ExecutionContext context, @NotNull final XiniVariant outcome);
    }

    /**
     * Work of a method with one argument.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface PairOperation {

        /**
         * Computes the result.
         *
         * @param context active execution context
         * @param outcome receiver
         * @param value argument
         * @return the result as a list holds it
         */
        @NotNull
        Object apply(@NotNull final ExecutionContext context, @NotNull final XiniVariant outcome,
                     @NotNull final Object value);
    }
}
