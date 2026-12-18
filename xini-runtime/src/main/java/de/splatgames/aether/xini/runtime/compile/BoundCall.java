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

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.host.HostCall;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * The arguments of one call of a host function, as the function sees them.
 *
 * <p>A compiled host call converts its arguments to model values before it makes this view, so the view holds nothing
 * of the running script. The typed getters convert with {@link XiniConversion#convert}; {@link #getQuantity(int)}
 * converts nothing. Every failure is an {@link IllegalArgumentException} whose message names the position and the
 * requested type, never the value. The types come from the declared signature, whose quantity types carry their units.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable: the array of arguments is owned and never changed after construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BoundCall implements HostCall {

    /**
     * Declared signature of the function, with resolved types.
     */
    @NotNull
    private final HostSignature signature;

    /**
     * Arguments in parameter order; {@code null} for the {@code None} of an optional parameter. Owned.
     */
    @NotNull
    private final XiniValue[] arguments;

    /**
     * Creates the view of one call.
     *
     * @param signature declared signature of the function, with as many parameters as there are arguments
     * @param arguments arguments in parameter order, {@code null} for {@code None}; owned by the view from now on
     */
    BoundCall(@NotNull final HostSignature signature, @NotNull final XiniValue[] arguments) {
        this.signature = signature;
        this.arguments = arguments;
    }

    /**
     * Returns the declared name of the called function.
     *
     * @return the name, without {@code host::}
     */
    @NotNull
    @Override
    public String functionName() {
        return this.signature.name();
    }

    /**
     * Returns the number of arguments.
     *
     * @return the number of declared parameters
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    @Override
    public int argumentCount() {
        return this.arguments.length;
    }

    /**
     * Returns one argument as a model value.
     *
     * @param index position, from zero
     * @return the argument, or {@code null} for {@code None}
     * @throws IllegalArgumentException if {@code index} is out of range
     */
    @Nullable
    @Override
    public XiniValue argument(final int index) {
        if (index < 0 || index >= this.arguments.length) {
            throw new IllegalArgumentException("the call has " + this.arguments.length + " arguments, there is no "
                    + "argument " + index);
        }
        return this.arguments[index];
    }

    /**
     * Returns one argument as text.
     *
     * @param index position, from zero
     * @return the text
     * @throws IllegalArgumentException if the index is out of range or the argument does not convert
     */
    @NotNull
    @Override
    public String getString(final int index) {
        return (String) this.converted(index, XiniType.STRING);
    }

    /**
     * Returns one argument as a boolean.
     *
     * @param index position, from zero
     * @return the boolean
     * @throws IllegalArgumentException if the index is out of range or the argument does not convert
     */
    @Override
    public boolean getBoolean(final int index) {
        return (Boolean) this.converted(index, XiniType.BOOLEAN);
    }

    /**
     * Returns one argument as an {@code int}.
     *
     * @param index position, from zero
     * @return the integer
     * @throws IllegalArgumentException if the index is out of range or the argument does not convert
     */
    @Override
    public int getInt(final int index) {
        return (Integer) this.converted(index, XiniType.INT);
    }

    /**
     * Returns one argument as a {@code long}.
     *
     * @param index position, from zero
     * @return the integer
     * @throws IllegalArgumentException if the index is out of range or the argument does not convert
     */
    @Override
    public long getLong(final int index) {
        return (Long) this.converted(index, XiniType.LONG);
    }

    /**
     * Returns one argument as a {@code double}.
     *
     * @param index position, from zero
     * @return the number
     * @throws IllegalArgumentException if the index is out of range or the argument does not convert
     */
    @Override
    public double getDouble(final int index) {
        return (Double) this.converted(index, XiniType.DOUBLE);
    }

    /**
     * Returns the declared type of a parameter.
     *
     * @param index position, from zero
     * @return the key type, a quantity type with its units
     * @throws IllegalArgumentException if {@code index} is out of range
     */
    @NotNull
    @Override
    public XiniType parameterType(final int index) {
        final int count = this.signature.parameters().size();
        if (index < 0 || index >= count) {
            throw new IllegalArgumentException("the function has " + count + " parameters, there is no parameter "
                    + index);
        }
        return this.signature.parameters().get(index);
    }

    /**
     * Returns the declared result type.
     *
     * @return the result type of the signature
     */
    @NotNull
    @Override
    public FunctionResultType resultType() {
        return this.signature.result();
    }

    /**
     * Returns one argument as a quantity.
     *
     * @param index position, from zero
     * @return the quantity
     * @throws IllegalArgumentException if the index is out of range, or the argument is {@code null} or no quantity
     */
    @NotNull
    @Override
    public XiniQuantity getQuantity(final int index) {
        final XiniValue argument = this.argument(index);
        if (argument == null) {
            throw new IllegalArgumentException("argument " + index + " is None, not a quantity");
        }
        if (argument instanceof final XiniValue.Quantity quantity) {
            return quantity.value();
        }
        throw new IllegalArgumentException("argument " + index + " of the type " + argument.type().name()
                + " is not a quantity");
    }

    /**
     * Describes the call without its arguments.
     *
     * @return the declared name and the number of arguments
     */
    @NotNull
    @Override
    public String toString() {
        return "HostCall[host::" + this.signature.name() + ", " + this.arguments.length + " arguments]";
    }

    /**
     * Converts one argument.
     *
     * @param index position, from zero
     * @param type requested type
     * @return the Java carrier the conversion gives for {@code type}
     * @throws IllegalArgumentException if the index is out of range, the argument is {@code null} or does not convert
     */
    @NotNull
    private Object converted(final int index, @NotNull final XiniType type) {
        final XiniValue argument = this.argument(index);
        if (argument == null) {
            throw new IllegalArgumentException("argument " + index + " is None, not a value of type " + type.name());
        }
        // a quantity gives its count in the base unit; the conversion then checks the range of the requested type
        final XiniValue source = argument instanceof final XiniValue.Quantity quantity
                && (type.kind() == XiniValueKind.INTEGER || type.equals(XiniType.DOUBLE))
                ? XiniValue.of(quantity.value().toBigInteger()) : argument;
        if (SecretPayloads.convert(source, type) instanceof final XiniConversion.Converted converted) {
            return converted.value();
        }
        throw new IllegalArgumentException("argument " + index + " does not convert to " + type.name());
    }
}
