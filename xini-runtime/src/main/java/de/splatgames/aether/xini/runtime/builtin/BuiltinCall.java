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

import de.splatgames.aether.nodes.runtime.code.BooleanCode;
import de.splatgames.aether.nodes.runtime.code.DoubleCode;
import de.splatgames.aether.nodes.runtime.code.LongCode;
import de.splatgames.aether.nodes.runtime.code.ObjectCode;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.runtime.value.StructuralText;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Describes one call of a built-in function to the function that compiles it.
 *
 * <p>The compiler provides one instance per call site. The receiver of a method is argument 0. A call in
 * which an argument has the type {@code never} does not reach its function, so the compiler never links such a call and
 * every {@linkplain #type(int) argument type} has values.
 *
 * <h2>Arguments</h2>
 * The {@code as} methods compile an argument each time they are called. A function asks for each argument exactly
 * once and in order, with the method that fits the type: {@link #asLong(int)} for sized integers, {@code char},
 * {@code duration}, {@code size} and quantities, {@link #asDouble(int)} for {@code float} and {@code double},
 * {@link #asBoolean(int)} for {@code bool} and {@link #asObject(int)} for everything else. A function that stores or
 * returns an argument of any type uses {@link #asValue(int)} instead, and an argument that is a function
 * {@link #asFunction(int)}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BuiltinBody
 */
@ApiStatus.Experimental
public interface BuiltinCall {

    /**
     * Returns the number of arguments, the receiver included.
     *
     * @return argument count
     */
    int count();

    /**
     * Returns the type of one argument.
     *
     * @param argument zero-based argument index, the receiver first
     * @return resolved type, never {@code never}
     * @throws IndexOutOfBoundsException if there is no such argument
     */
    @NotNull
    CheckType type(final int argument);

    /**
     * Returns the type argument of the call, such as {@code int} in {@code x.to<int>()}.
     *
     * @return resolved type argument, or {@code null} if the function has none
     */
    @Nullable
    CheckType typeArgument();

    /**
     * Compiles an argument whose values are integers.
     *
     * @param argument zero-based argument index
     * @return code that returns the canonical integer carrier
     * @throws IndexOutOfBoundsException if there is no such argument
     * @throws IllegalArgumentException if the type of the argument has another carrier
     */
    @NotNull
    LongCode asLong(final int argument);

    /**
     * Compiles an argument whose values are floating-point numbers.
     *
     * @param argument zero-based argument index
     * @return code that returns the number
     * @throws IndexOutOfBoundsException if there is no such argument
     * @throws IllegalArgumentException if the type of the argument has another carrier
     */
    @NotNull
    DoubleCode asDouble(final int argument);

    /**
     * Compiles an argument of the type {@code bool}.
     *
     * @param argument zero-based argument index
     * @return code that returns the truth value
     * @throws IndexOutOfBoundsException if there is no such argument
     * @throws IllegalArgumentException if the type of the argument has another carrier
     */
    @NotNull
    BooleanCode asBoolean(final int argument);

    /**
     * Compiles an argument whose values are objects.
     *
     * @param argument zero-based argument index
     * @return code that returns the value, never {@code null}
     * @throws IndexOutOfBoundsException if there is no such argument
     * @throws IllegalArgumentException if the type of the argument has another carrier
     */
    @NotNull
    ObjectCode asObject(final int argument);

    /**
     * Compiles an argument of any type and gives its values the form in which a list holds them.
     *
     * @param argument zero-based argument index
     * @return code that returns the value as an object, never {@code null}
     * @throws IndexOutOfBoundsException if there is no such argument
     */
    @NotNull
    ObjectCode asValue(final int argument);

    /**
     * Compiles an argument whose value is a function.
     *
     * <p>The code evaluates the argument once per call of the built-in function. Each call of the function it yields
     * is a call of the script, named {@code <closure>} at the location of this call.
     *
     * @param argument zero-based argument index
     * @return code that yields the callable function
     * @throws IndexOutOfBoundsException if there is no such argument
     * @throws IllegalArgumentException if the type of the argument is no function type
     */
    @NotNull
    FunctionCode asFunction(final int argument);

    /**
     * Returns the type of the call itself.
     *
     * <p>The function returns code of the form that fits this type. The type is {@code never} if no call of this kind
     * returns, as with an element of a list that is always empty.
     *
     * @return type of the result
     */
    @NotNull
    CheckType result();

    /**
     * Returns the location of the call, which a trap of the function reports.
     *
     * @return source location of the call
     */
    @NotNull
    Span span();

    /**
     * Returns the length limit of strings, lists and maps that holds for a running call.
     *
     * @param frame activation frame the code of the call runs in
     * @return largest allowed length
     */
    int maxLength(@NotNull final Frame frame);

    /**
     * Returns the writer of the structural text of the first argument, by its static type.
     *
     * @return writer for the carriers that {@link #asValue} yields
     * @throws UnsupportedOperationException if this kind of call has no such argument
     * @since 0.2.0
     */
    @NotNull
    default StructuralText text() {
        throw new UnsupportedOperationException("the call has no value to write");
    }

    /**
     * Returns the name of the static type of the first argument, with the modules of declared types.
     *
     * @return the name, such as {@code List<shop::Euro>}
     * @throws UnsupportedOperationException if this kind of call has no such argument
     * @since 0.2.0
     */
    @NotNull
    default String typeName() {
        throw new UnsupportedOperationException("the call has no value with a type");
    }
}
