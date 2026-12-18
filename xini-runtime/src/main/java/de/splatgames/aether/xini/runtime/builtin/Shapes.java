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
import de.splatgames.aether.nodes.runtime.code.DoubleCode;
import de.splatgames.aether.nodes.runtime.code.LongCode;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.Charges;
import de.splatgames.aether.xini.runtime.value.FloatKind;
import de.splatgames.aether.xini.runtime.value.IntegerKind;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Compiles the calls of built-in functions, one method per combination of argument and result carriers.
 *
 * <p>The code of every method runs the arguments from left to right, charges the steps, runs the operation and gives a
 * trap of the operation the location of the call. The arguments run outside the {@code try}, so their traps keep the
 * location they have. They run in the code of the call itself, so a nested call costs one Java frame.
 *
 * <p>An operation gets its arguments after the steps are charged. It checks them, charges its allocation and works.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Shapes {

    /**
     * Cost of a function that takes one step and allocates nothing.
     */
    @NotNull
    static final BuiltinCost CONSTANT = new BuiltinCost(BuiltinCost.Steps.CONSTANT, BuiltinCost.Allocation.NONE);

    /**
     * Cost of a function that takes one step and returns an optional value.
     */
    @NotNull
    static final BuiltinCost OPTIONAL = new BuiltinCost(
            BuiltinCost.Steps.CONSTANT, BuiltinCost.Allocation.COMPOSITE);

    /**
     * Largest number of UTF-16 units of a script's own text that the message of a failure shows.
     */
    static final int MAX_FAILURE_TEXT = 1_024;

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private Shapes() {
        throw new AssertionError("no instances");
    }

    /**
     * Compiles a call that makes an integer of one integer.
     *
     * @param call call site
     * @param cost cost of the function
     * @param operation work of the function
     * @return code of the call
     */
    @NotNull
    static BuiltinCode longToLong(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                  @NotNull final LongOperation operation) {
        requireCount(call, 1);
        final LongCode one = call.asLong(0);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfLong((frame, context) -> {
            final long first = one.executeLong(frame, context);
            context.step(steps);
            try {
                return operation.apply(context, first);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes an integer of two integers.
     *
     * <p>A function whose steps follow the bits of an exponent has the exponent as its second argument.
     *
     * @param call call site
     * @param cost cost of the function
     * @param operation work of the function
     * @return code of the call
     */
    @NotNull
    static BuiltinCode longsToLong(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                   @NotNull final LongPairOperation operation) {
        requireCount(call, 2);
        final LongCode one = call.asLong(0);
        final LongCode two = call.asLong(1);
        final BuiltinCost.Steps steps = cost.steps();
        final boolean power = steps == BuiltinCost.Steps.EXPONENT_BITS;
        final Span span = call.span();
        return new BuiltinCode.OfLong((frame, context) -> {
            final long first = one.executeLong(frame, context);
            final long second = two.executeLong(frame, context);
            context.step(steps.charge(power ? second : 0L));
            try {
                return operation.apply(context, first, second);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes an integer of three integers.
     *
     * @param call call site
     * @param cost cost of the function
     * @param operation work of the function
     * @return code of the call
     */
    @NotNull
    static BuiltinCode longRangeToLong(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                       @NotNull final LongRangeOperation operation) {
        requireCount(call, 3);
        final LongCode one = call.asLong(0);
        final LongCode two = call.asLong(1);
        final LongCode three = call.asLong(2);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfLong((frame, context) -> {
            final long first = one.executeLong(frame, context);
            final long second = two.executeLong(frame, context);
            final long third = three.executeLong(frame, context);
            context.step(steps);
            try {
                return operation.apply(context, first, second, third);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes a number of one integer.
     *
     * @param call call site
     * @param cost cost of the function
     * @param operation work of the function
     * @return code of the call
     */
    @NotNull
    static BuiltinCode longToDouble(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                    @NotNull final LongToDouble operation) {
        requireCount(call, 1);
        final LongCode one = call.asLong(0);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfDouble((frame, context) -> {
            final long first = one.executeLong(frame, context);
            context.step(steps);
            try {
                return operation.apply(context, first);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes a truth value of one integer.
     *
     * @param call call site
     * @param cost cost of the function
     * @param operation work of the function
     * @return code of the call
     */
    @NotNull
    static BuiltinCode longToBoolean(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                     @NotNull final LongTest operation) {
        requireCount(call, 1);
        final LongCode one = call.asLong(0);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfBoolean((frame, context) -> {
            final long first = one.executeLong(frame, context);
            context.step(steps);
            try {
                return operation.apply(context, first);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes an optional result of one integer.
     *
     * @param call call site
     * @param cost cost of the function
     * @param operation work of the function
     * @return code of the call
     */
    @NotNull
    static BuiltinCode longToOptional(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                      @NotNull final LongAttempt operation) {
        requireCount(call, 1);
        final LongCode one = call.asLong(0);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final long first = one.executeLong(frame, context);
            context.step(steps);
            try {
                return optional(context, operation.apply(context, first));
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes an optional result of two integers.
     *
     * <p>A function whose steps follow the bits of an exponent has the exponent as its second argument.
     *
     * @param call call site
     * @param cost cost of the function
     * @param operation work of the function
     * @return code of the call
     */
    @NotNull
    static BuiltinCode longsToOptional(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                       @NotNull final LongPairAttempt operation) {
        requireCount(call, 2);
        final LongCode one = call.asLong(0);
        final LongCode two = call.asLong(1);
        final BuiltinCost.Steps steps = cost.steps();
        final boolean power = steps == BuiltinCost.Steps.EXPONENT_BITS;
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final long first = one.executeLong(frame, context);
            final long second = two.executeLong(frame, context);
            context.step(steps.charge(power ? second : 0L));
            try {
                return optional(context, operation.apply(context, first, second));
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes a number of one number.
     *
     * @param call call site
     * @param cost cost of the function
     * @param operation work of the function
     * @return code of the call
     */
    @NotNull
    static BuiltinCode doubleToDouble(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                      @NotNull final DoubleOperation operation) {
        requireCount(call, 1);
        final DoubleCode one = call.asDouble(0);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfDouble((frame, context) -> {
            final double first = one.executeDouble(frame, context);
            context.step(steps);
            try {
                return operation.apply(context, first);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes a number of two numbers.
     *
     * @param call call site
     * @param cost cost of the function
     * @param operation work of the function
     * @return code of the call
     */
    @NotNull
    static BuiltinCode doublesToDouble(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                       @NotNull final DoublePairOperation operation) {
        requireCount(call, 2);
        final DoubleCode one = call.asDouble(0);
        final DoubleCode two = call.asDouble(1);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfDouble((frame, context) -> {
            final double first = one.executeDouble(frame, context);
            final double second = two.executeDouble(frame, context);
            context.step(steps);
            try {
                return operation.apply(context, first, second);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes a number of three numbers.
     *
     * @param call call site
     * @param cost cost of the function
     * @param operation work of the function
     * @return code of the call
     */
    @NotNull
    static BuiltinCode doubleRangeToDouble(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                           @NotNull final DoubleRangeOperation operation) {
        requireCount(call, 3);
        final DoubleCode one = call.asDouble(0);
        final DoubleCode two = call.asDouble(1);
        final DoubleCode three = call.asDouble(2);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfDouble((frame, context) -> {
            final double first = one.executeDouble(frame, context);
            final double second = two.executeDouble(frame, context);
            final double third = three.executeDouble(frame, context);
            context.step(steps);
            try {
                return operation.apply(context, first, second, third);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes an integer of one number.
     *
     * @param call call site
     * @param cost cost of the function
     * @param operation work of the function
     * @return code of the call
     */
    @NotNull
    static BuiltinCode doubleToLong(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                    @NotNull final DoubleToLong operation) {
        requireCount(call, 1);
        final DoubleCode one = call.asDouble(0);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfLong((frame, context) -> {
            final double first = one.executeDouble(frame, context);
            context.step(steps);
            try {
                return operation.apply(context, first);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes a truth value of one number.
     *
     * @param call call site
     * @param cost cost of the function
     * @param operation work of the function
     * @return code of the call
     */
    @NotNull
    static BuiltinCode doubleToBoolean(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                       @NotNull final DoubleTest operation) {
        requireCount(call, 1);
        final DoubleCode one = call.asDouble(0);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfBoolean((frame, context) -> {
            final double first = one.executeDouble(frame, context);
            context.step(steps);
            try {
                return operation.apply(context, first);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes an optional result of one number.
     *
     * @param call call site
     * @param cost cost of the function
     * @param operation work of the function
     * @return code of the call
     */
    @NotNull
    static BuiltinCode doubleToOptional(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                        @NotNull final DoubleAttempt operation) {
        requireCount(call, 1);
        final DoubleCode one = call.asDouble(0);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final double first = one.executeDouble(frame, context);
            context.step(steps);
            try {
                return optional(context, operation.apply(context, first));
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes an integer of one object.
     *
     * @param call call site
     * @param cost cost of the function
     * @param operation work of the function
     * @return code of the call
     */
    @NotNull
    static BuiltinCode objectToLong(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                    @NotNull final ObjectToLong operation) {
        requireCount(call, 1);
        final ObjectCode one = call.asObject(0);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfLong((frame, context) -> {
            final Object first = one.execute(frame, context);
            context.step(steps);
            try {
                return operation.apply(context, first);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes an object of one object.
     *
     * @param call call site
     * @param cost cost of the function
     * @param operation work of the function
     * @return code of the call
     */
    @NotNull
    static BuiltinCode objectToObject(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                      @NotNull final ObjectOperation operation) {
        requireCount(call, 1);
        final ObjectCode one = call.asObject(0);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final Object first = one.execute(frame, context);
            context.step(steps);
            try {
                return operation.apply(context, first);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes an object of two objects.
     *
     * @param call call site
     * @param cost cost of the function
     * @param operation work of the function
     * @return code of the call
     */
    @NotNull
    static BuiltinCode objectsToObject(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                       @NotNull final ObjectPairOperation operation) {
        requireCount(call, 2);
        final ObjectCode one = call.asObject(0);
        final ObjectCode two = call.asObject(1);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final Object first = one.execute(frame, context);
            final Object second = two.execute(frame, context);
            context.step(steps);
            try {
                return operation.apply(context, first, second);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes an object of three objects.
     *
     * @param call call site
     * @param cost cost of the function
     * @param operation work of the function
     * @return code of the call
     */
    @NotNull
    static BuiltinCode objectRangeToObject(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                           @NotNull final ObjectRangeOperation operation) {
        requireCount(call, 3);
        final ObjectCode one = call.asObject(0);
        final ObjectCode two = call.asObject(1);
        final ObjectCode three = call.asObject(2);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final Object first = one.execute(frame, context);
            final Object second = two.execute(frame, context);
            final Object third = three.execute(frame, context);
            context.step(steps);
            try {
                return operation.apply(context, first, second, third);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes a string of two integers.
     *
     * <p>The length of the string is checked and charged before it is returned. The operation must make a string whose
     * length does not depend on the size of guest data.
     *
     * @param call call site
     * @param cost cost of the function
     * @param operation work of the function
     * @return code of the call
     */
    @NotNull
    static BuiltinCode longsToText(@NotNull final BuiltinCall call, @NotNull final BuiltinCost cost,
                                   @NotNull final LongPairToText operation) {
        requireCount(call, 2);
        final LongCode one = call.asLong(0);
        final LongCode two = call.asLong(1);
        final long steps = cost.steps().charge(0L);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final long first = one.executeLong(frame, context);
            final long second = two.executeLong(frame, context);
            context.step(steps);
            try {
                final String text = operation.apply(context, first, second);
                Charges.string(context, text.length(), call.maxLength(frame));
                return text;
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Returns the scalar or quantity type of an argument.
     *
     * @param call call site
     * @param argument zero-based argument index
     * @return type of the values of the argument
     * @throws IllegalArgumentException if the type of the argument is neither
     */
    @NotNull
    static XiniType atom(@NotNull final BuiltinCall call, final int argument) {
        return atom(call.type(argument));
    }

    /**
     * Requires an argument to have the type another one asks for.
     *
     * <p>Only the outermost part of the types is compared, and {@code never} fits every type. A list that is always
     * empty has elements of this type.
     *
     * @param expected type to have
     * @param actual type of the argument
     * @throws IllegalArgumentException if the types differ
     */
    static void requireAlike(@NotNull final CheckType expected, @NotNull final CheckType actual) {
        if (expected.form() == CheckType.Form.NEVER || actual.form() == CheckType.Form.NEVER) {
            return;
        }
        if (expected.form() != actual.form() || !Objects.equals(expected.atom(), actual.atom())) {
            throw new IllegalArgumentException("the function takes " + expected.name() + ", not " + actual.name());
        }
    }

    /**
     * Returns how the values of a type that is held as an integer are ordered.
     *
     * <p>The types are those the compiler holds as an integer: sized integers, {@code char}, {@code duration},
     * {@code size} and quantities. The compiler's {@code Carrier} makes the same choice, and both change together.
     *
     * @param type type of the values
     * @return kind whose order the type has, or {@code null} if its values are no integers
     */
    @Nullable
    static IntegerKind integerKind(@NotNull final XiniType type) {
        final IntegerKind sized = IntegerKind.of(type);
        if (sized != null) {
            return sized;
        }
        if (type.kind() == XiniValueKind.QUANTITY) {
            return type.baseType() == null ? null : IntegerKind.of(type.baseType());
        }
        return type.equals(XiniType.CHAR) || type.equals(XiniType.DURATION) || type.equals(XiniType.SIZE)
                ? IntegerKind.I64 : null;
    }

    /**
     * Returns the scalar or quantity type a type argument names.
     *
     * @param call call site
     * @return named type
     * @throws IllegalArgumentException if the call has no type argument or the type is neither
     */
    @NotNull
    static XiniType target(@NotNull final BuiltinCall call) {
        final CheckType type = call.typeArgument();
        if (type == null) {
            throw new IllegalArgumentException("the call has no type argument");
        }
        return atom(type);
    }

    /**
     * Requires the number of arguments of a function.
     *
     * @param call call site
     * @param count number of arguments, the receiver included
     * @throws IllegalArgumentException if the call has another number
     */
    static void requireCount(@NotNull final BuiltinCall call, final int count) {
        if (call.count() != count) {
            throw new IllegalArgumentException("the function takes " + count + " arguments, not " + call.count());
        }
    }

    /**
     * Returns the error for a type the function does not accept.
     *
     * @param type offending type
     * @return error to throw
     */
    @NotNull
    static IllegalArgumentException refused(@NotNull final XiniType type) {
        return new IllegalArgumentException("the function does not accept the type " + type.name());
    }

    /**
     * Creates the trap of an explicit failure.
     *
     * <p>The text is cut at {@value #MAX_FAILURE_TEXT} UTF-16 units, or one unit earlier if the limit would split a
     * surrogate pair.
     *
     * @param context active execution context
     * @param message text to show
     * @return trap to throw, without a location
     */
    @NotNull
    static XiniTrap failure(@NotNull final ExecutionContext context, @NotNull final String message) {
        return XiniTrap.of(context, XiniRuntimeCodes.EXPLICIT_FAILURE, Arg.text("message", shown(message)));
    }

    /**
     * Returns the part of a script's own text that a message shows.
     *
     * @param message text of the script
     * @return the text, or its beginning of at most {@value #MAX_FAILURE_TEXT} UTF-16 units without half a character
     */
    @NotNull
    static String shown(@NotNull final String message) {
        final int end = message.length() <= MAX_FAILURE_TEXT ? message.length()
                : Character.isHighSurrogate(message.charAt(MAX_FAILURE_TEXT - 1)) ? MAX_FAILURE_TEXT - 1
                : MAX_FAILURE_TEXT;
        return message.substring(0, end);
    }

    /**
     * Gives code that returns objects the form its type asks for.
     *
     * <p>The types are divided as the compiler's {@code Carrier} divides them, and both change together.
     *
     * @param type scalar or quantity type of the result, or {@code null} for any other type and for a result that
     *        never arrives
     * @param code code that returns the result as a list holds it
     * @return code of the call
     */
    @NotNull
    static BuiltinCode unboxed(@Nullable final XiniType type, @NotNull final ObjectCode code) {
        if (type != null && integerKind(type) != null) {
            return new BuiltinCode.OfLong((frame, context) -> (Long) code.execute(frame, context));
        }
        if (type != null && FloatKind.of(type) != null) {
            return new BuiltinCode.OfDouble((frame, context) -> (Double) code.execute(frame, context));
        }
        if (XiniType.BOOLEAN.equals(type)) {
            return new BuiltinCode.OfBoolean((frame, context) -> (Boolean) code.execute(frame, context));
        }
        return new BuiltinCode.OfObject(code);
    }

    /**
     * Gives code that returns objects the form the type of the call asks for.
     *
     * <p>Integers of every kind, {@code char}, {@code duration}, {@code size} and quantities are held as a
     * {@code long}, floating-point numbers as a {@code double}, {@code bool} as a {@code boolean}; every other type,
     * and {@code never}, as an object.
     *
     * @param call the call, whose {@link BuiltinCall#result()} decides
     * @param code code that returns the result as a list holds it
     * @return code of the call
     */
    @NotNull
    static BuiltinCode resulting(@NotNull final BuiltinCall call, @NotNull final ObjectCode code) {
        return unboxed(call.result().atom(), code);
    }

    /**
     * Wraps an optional result and charges its allocation.
     *
     * @param context active execution context
     * @param value present value, or {@code null} for an absent one
     * @return the optional value
     */
    @NotNull
    private static XiniVariant optional(@NotNull final ExecutionContext context, @Nullable final Object value) {
        return value == null ? XiniVariant.none() : XiniVariant.some(context, value);
    }

    /**
     * Returns the scalar or quantity type behind a script type.
     *
     * @param type resolved script type
     * @return model type
     * @throws IllegalArgumentException if the type is neither a scalar nor a quantity
     */
    @NotNull
    static XiniType atom(@NotNull final CheckType type) {
        final XiniType atom = type.atom();
        if (atom == null) {
            throw new IllegalArgumentException("the function does not accept the type " + type.name());
        }
        return atom;
    }

    /**
     * Makes an integer of one integer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface LongOperation {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param first the argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        long apply(@NotNull final ExecutionContext context, final long first);
    }

    /**
     * Makes an integer of two integers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface LongPairOperation {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param first first argument
         * @param second second argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        long apply(@NotNull final ExecutionContext context, final long first, final long second);
    }

    /**
     * Makes an integer of three integers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface LongRangeOperation {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param first first argument
         * @param second second argument
         * @param third third argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        long apply(@NotNull final ExecutionContext context, final long first, final long second, final long third);
    }

    /**
     * Makes a number of one integer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface LongToDouble {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param first the argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        double apply(@NotNull final ExecutionContext context, final long first);
    }

    /**
     * Makes a truth value of one integer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface LongTest {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param first the argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        boolean apply(@NotNull final ExecutionContext context, final long first);
    }

    /**
     * Makes an optional result of one integer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface LongAttempt {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param first the argument
         * @return result, or {@code null} for an absent one
         * @throws XiniTrap if the arguments have no result
         */
        @Nullable
        Object apply(@NotNull final ExecutionContext context, final long first);
    }

    /**
     * Makes an optional result of two integers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface LongPairAttempt {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param first first argument
         * @param second second argument
         * @return result, or {@code null} for an absent one
         * @throws XiniTrap if the arguments have no result
         */
        @Nullable
        Object apply(@NotNull final ExecutionContext context, final long first, final long second);
    }

    /**
     * Makes a number of one number.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface DoubleOperation {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param first the argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        double apply(@NotNull final ExecutionContext context, final double first);
    }

    /**
     * Makes a number of two numbers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface DoublePairOperation {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param first first argument
         * @param second second argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        double apply(@NotNull final ExecutionContext context, final double first, final double second);
    }

    /**
     * Makes a number of three numbers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface DoubleRangeOperation {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param first first argument
         * @param second second argument
         * @param third third argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        double apply(@NotNull final ExecutionContext context, final double first, final double second,
                     final double third);
    }

    /**
     * Makes an integer of one number.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface DoubleToLong {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param first the argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        long apply(@NotNull final ExecutionContext context, final double first);
    }

    /**
     * Makes a truth value of one number.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface DoubleTest {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param first the argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        boolean apply(@NotNull final ExecutionContext context, final double first);
    }

    /**
     * Makes an optional result of one number.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface DoubleAttempt {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param first the argument
         * @return result, or {@code null} for an absent one
         * @throws XiniTrap if the arguments have no result
         */
        @Nullable
        Object apply(@NotNull final ExecutionContext context, final double first);
    }

    /**
     * Makes an integer of one object.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface ObjectToLong {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param first the argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        long apply(@NotNull final ExecutionContext context, @NotNull final Object first);
    }

    /**
     * Makes an object of one object.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface ObjectOperation {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param first the argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        @NotNull
        Object apply(@NotNull final ExecutionContext context, @NotNull final Object first);
    }

    /**
     * Makes an object of two objects.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface ObjectPairOperation {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param first first argument
         * @param second second argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        @NotNull
        Object apply(@NotNull final ExecutionContext context, @NotNull final Object first,
                     @NotNull final Object second);
    }

    /**
     * Makes an object of three objects.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface ObjectRangeOperation {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param first first argument
         * @param second second argument
         * @param third third argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        @NotNull
        Object apply(@NotNull final ExecutionContext context, @NotNull final Object first, @NotNull final Object second,
                     @NotNull final Object third);
    }

    /**
     * Makes a string of two integers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface LongPairToText {

        /**
         * Computes the result of one call.
         *
         * @param context active execution context
         * @param first first argument
         * @param second second argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        @NotNull
        String apply(@NotNull final ExecutionContext context, final long first, final long second);
    }
}
