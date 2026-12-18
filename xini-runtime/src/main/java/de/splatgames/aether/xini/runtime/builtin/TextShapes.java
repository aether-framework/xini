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
import de.splatgames.aether.nodes.runtime.code.LongCode;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;

/**
 * Compiles the calls of the methods of {@code string}, one method per combination of argument and result carriers.
 *
 * <p>The arguments run from left to right and outside the {@code try}, so their traps keep the location they have. The
 * operation charges its steps itself, because they follow the lengths of its arguments and, for a few methods, the
 * length of the result. Its traps get the location of the call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TextShapes {

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private TextShapes() {
        throw new AssertionError("no instances");
    }

    /**
     * Compiles a call that makes an integer of a text.
     *
     * @param call call site
     * @param operation work of the method
     * @return code of the call
     * @throws IllegalArgumentException if the arguments have other types
     */
    @NotNull
    static BuiltinCode textToLong(@NotNull final BuiltinCall call, @NotNull final LongOfText operation) {
        requireTypes(call, XiniType.STRING);
        final ObjectCode one = call.asObject(0);
        final Span span = call.span();
        return new BuiltinCode.OfLong((frame, context) -> {
            final String first = (String) one.execute(frame, context);
            try {
                return operation.apply(context, call.maxLength(frame), first);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes an answer about a text.
     *
     * @param call call site
     * @param operation work of the method
     * @return code of the call
     * @throws IllegalArgumentException if the arguments have other types
     */
    @NotNull
    static BuiltinCode textToBoolean(@NotNull final BuiltinCall call, @NotNull final TestOfText operation) {
        requireTypes(call, XiniType.STRING);
        final ObjectCode one = call.asObject(0);
        final Span span = call.span();
        return new BuiltinCode.OfBoolean((frame, context) -> {
            final String first = (String) one.execute(frame, context);
            try {
                return operation.apply(context, call.maxLength(frame), first);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes an object of a text.
     *
     * @param call call site
     * @param operation work of the method
     * @return code of the call
     * @throws IllegalArgumentException if the arguments have other types
     */
    @NotNull
    static BuiltinCode textToObject(@NotNull final BuiltinCall call, @NotNull final ObjectOfText operation) {
        requireTypes(call, XiniType.STRING);
        final ObjectCode one = call.asObject(0);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final String first = (String) one.execute(frame, context);
            try {
                return operation.apply(context, call.maxLength(frame), first);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes an answer about two texts.
     *
     * @param call call site
     * @param operation work of the method
     * @return code of the call
     * @throws IllegalArgumentException if the arguments have other types
     */
    @NotNull
    static BuiltinCode textsToBoolean(@NotNull final BuiltinCall call, @NotNull final TestOfTexts operation) {
        requireTypes(call, XiniType.STRING, XiniType.STRING);
        final ObjectCode one = call.asObject(0);
        final ObjectCode two = call.asObject(1);
        final Span span = call.span();
        return new BuiltinCode.OfBoolean((frame, context) -> {
            final String first = (String) one.execute(frame, context);
            final String second = (String) two.execute(frame, context);
            try {
                return operation.apply(context, call.maxLength(frame), first, second);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes an object of two texts.
     *
     * @param call call site
     * @param operation work of the method
     * @return code of the call
     * @throws IllegalArgumentException if the arguments have other types
     */
    @NotNull
    static BuiltinCode textsToObject(@NotNull final BuiltinCall call, @NotNull final ObjectOfTexts operation) {
        requireTypes(call, XiniType.STRING, XiniType.STRING);
        final ObjectCode one = call.asObject(0);
        final ObjectCode two = call.asObject(1);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final String first = (String) one.execute(frame, context);
            final String second = (String) two.execute(frame, context);
            try {
                return operation.apply(context, call.maxLength(frame), first, second);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes an object of three texts.
     *
     * @param call call site
     * @param operation work of the method
     * @return code of the call
     * @throws IllegalArgumentException if the arguments have other types
     */
    @NotNull
    static BuiltinCode textRangeToObject(@NotNull final BuiltinCall call, @NotNull final ObjectOfThreeTexts operation) {
        requireTypes(call, XiniType.STRING, XiniType.STRING, XiniType.STRING);
        final ObjectCode one = call.asObject(0);
        final ObjectCode two = call.asObject(1);
        final ObjectCode three = call.asObject(2);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final String first = (String) one.execute(frame, context);
            final String second = (String) two.execute(frame, context);
            final String third = (String) three.execute(frame, context);
            try {
                return operation.apply(context, call.maxLength(frame), first, second, third);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes an object of a text and an integer.
     *
     * @param call call site
     * @param operation work of the method
     * @return code of the call
     * @throws IllegalArgumentException if the arguments have other types
     */
    @NotNull
    static BuiltinCode textAndIntToObject(@NotNull final BuiltinCall call,
                                          @NotNull final ObjectOfTextAndInt operation) {
        requireTypes(call, XiniType.STRING, XiniType.INT);
        final ObjectCode one = call.asObject(0);
        final LongCode two = call.asLong(1);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final String first = (String) one.execute(frame, context);
            final long second = two.executeLong(frame, context);
            try {
                return operation.apply(context, call.maxLength(frame), first, second);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Compiles a call that makes an object of a text and two integers or an integer and a character.
     *
     * @param call call site
     * @param last type of the last argument, carried as an integer
     * @param operation work of the method
     * @return code of the call
     * @throws IllegalArgumentException if the arguments have other types
     */
    @NotNull
    static BuiltinCode textAndLongsToObject(@NotNull final BuiltinCall call,
                                            @NotNull final XiniType last,
                                            @NotNull final ObjectOfTextAndLongs operation) {
        requireTypes(call, XiniType.STRING, XiniType.INT, last);
        final ObjectCode one = call.asObject(0);
        final LongCode two = call.asLong(1);
        final LongCode three = call.asLong(2);
        final Span span = call.span();
        return new BuiltinCode.OfObject((frame, context) -> {
            final String first = (String) one.execute(frame, context);
            final long second = two.executeLong(frame, context);
            final long third = three.executeLong(frame, context);
            try {
                return operation.apply(context, call.maxLength(frame), first, second, third);
            } catch (final XiniTrap trap) {
                throw trap.at(span);
            }
        });
    }

    /**
     * Requires the types of all arguments.
     *
     * @param call call site
     * @param types expected types
     * @throws IllegalArgumentException if the call has other arguments
     */
    private static void requireTypes(@NotNull final BuiltinCall call, @NotNull final XiniType... types) {
        Shapes.requireCount(call, types.length);
        for (int argument = 0; argument < types.length; argument++) {
            final XiniType type = Shapes.atom(call, argument);
            if (!type.equals(types[argument])) {
                throw Shapes.refused(type);
            }
        }
    }

    /**
     * Makes an integer of a text.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface LongOfText {

        /**
         * Charges and computes the result of one call.
         *
         * @param context active execution context
         * @param maxLength largest length of a string or a list
         * @param first first argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        long apply(@NotNull final ExecutionContext context, final int maxLength, @NotNull final String first);
    }

    /**
     * Makes an answer about a text.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface TestOfText {

        /**
         * Charges and computes the result of one call.
         *
         * @param context active execution context
         * @param maxLength largest length of a string or a list
         * @param first first argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        boolean apply(@NotNull final ExecutionContext context, final int maxLength, @NotNull final String first);
    }

    /**
     * Makes an object of a text.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface ObjectOfText {

        /**
         * Charges and computes the result of one call.
         *
         * @param context active execution context
         * @param maxLength largest length of a string or a list
         * @param first first argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        @NotNull
        Object apply(@NotNull final ExecutionContext context, final int maxLength, @NotNull final String first);
    }

    /**
     * Makes an answer about two texts.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface TestOfTexts {

        /**
         * Charges and computes the result of one call.
         *
         * @param context active execution context
         * @param maxLength largest length of a string or a list
         * @param first first argument
         * @param second second argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        boolean apply(@NotNull final ExecutionContext context, final int maxLength, @NotNull final String first,
                      @NotNull final String second);
    }

    /**
     * Makes an object of two texts.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface ObjectOfTexts {

        /**
         * Charges and computes the result of one call.
         *
         * @param context active execution context
         * @param maxLength largest length of a string or a list
         * @param first first argument
         * @param second second argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        @NotNull
        Object apply(@NotNull final ExecutionContext context, final int maxLength, @NotNull final String first,
                     @NotNull final String second);
    }

    /**
     * Makes an object of three texts.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface ObjectOfThreeTexts {

        /**
         * Charges and computes the result of one call.
         *
         * @param context active execution context
         * @param maxLength largest length of a string or a list
         * @param first first argument
         * @param second second argument
         * @param third third argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        @NotNull
        Object apply(@NotNull final ExecutionContext context, final int maxLength, @NotNull final String first,
                     @NotNull final String second, @NotNull final String third);
    }

    /**
     * Makes an object of a text and an integer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface ObjectOfTextAndInt {

        /**
         * Charges and computes the result of one call.
         *
         * @param context active execution context
         * @param maxLength largest length of a string or a list
         * @param first first argument
         * @param second second argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        @NotNull
        Object apply(@NotNull final ExecutionContext context, final int maxLength, @NotNull final String first,
                     final long second);
    }

    /**
     * Makes an object of a text and two integers or an integer and a character.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface ObjectOfTextAndLongs {

        /**
         * Charges and computes the result of one call.
         *
         * @param context active execution context
         * @param maxLength largest length of a string or a list
         * @param first first argument
         * @param second second argument
         * @param third third argument
         * @return result
         * @throws XiniTrap if the arguments have no result
         */
        @NotNull
        Object apply(@NotNull final ExecutionContext context, final int maxLength, @NotNull final String first,
                     final long second, final long third);
    }
}
