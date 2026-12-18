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

package de.splatgames.aether.xini.runtime.host;

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Presents the arguments of one call of a host function.
 *
 * <p>The runtime builds one instance per call, with the arguments converted to model values in the order of the
 * declared parameters, and hands it to {@link HostFunction#call(HostCall)}. An argument of an optional parameter is
 * {@code null} when the script passed {@code None}.
 *
 * <p>The typed getters convert the argument with
 * {@link de.splatgames.aether.xini.model.value.XiniConversion#convert} to {@code string}, {@code boolean},
 * {@code int}, {@code long} or {@code double}; an argument of a quantity type gives its count to the integer and
 * number getters. {@link #getQuantity(int)} converts nothing: it returns the quantity the script passed. An index out
 * of range, a {@code null} argument, and a value the conversion reports as a mismatch or out of range throw
 * {@link IllegalArgumentException}. Thrown inside a host function, that exception ends the script with the trap
 * {@code XINI3018} like any other.
 *
 * <p>{@link #parameterType(int)} and {@link #resultType()} give the types of the declaration as the file resolves
 * them. A quantity type is the type with its base type and its units, never a type that only carries the name, so a
 * host that compares types compares structure: two files that declare the same {@code Ticks} declare one type.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=hostQuantity :
 * final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
 *         List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
 * final HostSignature signature = HostSignature.of(
 *         "twice", FunctionResultType.of(ticks), ticks);
 * final HostFunction twice = call -> {
 *     final XiniQuantity wait = call.getQuantity(0);
 *     return HostResult.of(XiniValue.of(wait.withCount(Math.multiplyExact(wait.count(), 2L))));
 * };
 * return ScriptPolicy.allow()
 *         .function(signature, twice)
 *         .build();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and may be read from any thread, also after the call returned. Instances are made by
 * the runtime only; hosts do not implement {@code HostCall}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HostFunction
 */
@ApiStatus.NonExtendable
@ApiStatus.Experimental
public interface HostCall {

    /**
     * Returns the name of the called function as the file declares it, without {@code host::}.
     *
     * @return the declared function name
     */
    @NotNull
    String functionName();

    /**
     * Returns the number of arguments, which equals the number of declared parameters.
     *
     * @return the argument count
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    int argumentCount();

    /**
     * Returns an argument as a model value.
     *
     * @param index position of the argument, from zero
     * @return the argument, or {@code null} when the parameter has an optional type and the script passed
     *     {@code None}
     * @throws IllegalArgumentException if {@code index} is out of range
     */
    @Nullable
    XiniValue argument(final int index);

    /**
     * Returns a text argument.
     *
     * @param index position of the argument, from zero
     * @return the text
     * @throws IllegalArgumentException if {@code index} is out of range, or the argument is {@code null} or does not
     *     convert to {@code string}
     */
    @NotNull
    String getString(final int index);

    /**
     * Returns a boolean argument.
     *
     * @param index position of the argument, from zero
     * @return the boolean
     * @throws IllegalArgumentException if {@code index} is out of range, or the argument is {@code null} or does not
     *     convert to {@code boolean}
     */
    boolean getBoolean(final int index);

    /**
     * Returns an integer argument in the range of {@code int}.
     *
     * @param index position of the argument, from zero
     * @return the integer
     * @throws IllegalArgumentException if {@code index} is out of range, or the argument is {@code null} or does not
     *     convert to {@code int}
     */
    int getInt(final int index);

    /**
     * Returns an integer argument in the range of {@code long}.
     *
     * @param index position of the argument, from zero
     * @return the integer
     * @throws IllegalArgumentException if {@code index} is out of range, or the argument is {@code null} or does not
     *     convert to {@code long}
     */
    long getLong(final int index);

    /**
     * Returns a numeric argument as a {@code double}.
     *
     * @param index position of the argument, from zero
     * @return the number
     * @throws IllegalArgumentException if {@code index} is out of range, or the argument is {@code null} or does not
     *     convert to {@code double}
     */
    double getDouble(final int index);

    /**
     * Returns the declared type of a parameter, as the file resolves it.
     *
     * @param index position of the parameter, from zero
     * @return the key type of the parameter; for a quantity type the type with its base type and its units
     * @throws IllegalArgumentException if {@code index} is out of range
     */
    @NotNull
    XiniType parameterType(final int index);

    /**
     * Returns the declared result type of the called function, as the file resolves it.
     *
     * @return the result type, which equals the result of the signature the function is registered with
     */
    @NotNull
    FunctionResultType resultType();

    /**
     * Returns a quantity argument as the script passed it.
     *
     * <p>Nothing is converted: a parameter of a quantity type always holds a quantity of that type, and a parameter of
     * any other type has no units to convert into.
     *
     * @param index position of the argument, from zero
     * @return the quantity
     * @throws IllegalArgumentException if {@code index} is out of range, or the argument is {@code null} or no quantity
     */
    @NotNull
    XiniQuantity getQuantity(final int index);
}
