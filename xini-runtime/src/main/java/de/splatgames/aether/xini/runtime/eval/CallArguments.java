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
package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Adapts the arguments a host passes to a function to the types of its parameters.
 *
 * <p>An argument of exactly the parameter's type passes unchanged. An integer, binary or decimal number of another
 * numeric type passes when strict conversion gives a value of the parameter's type, and is rebuilt in that type; lists
 * and maps follow the same rule element by element. Nothing else passes: no text is read as a number or a quantity, no
 * quantity, size or duration gives up its unit to become a number, and no lenient grammar applies. A parameter of an
 * optional type takes a value of the type inside it.
 *
 * <p>The walk follows the nesting of the value, which the model bounds to {@link XiniValue#MAX_DEPTH} levels, and
 * remembers each list and map it has adapted by identity, so a value that shares its parts is walked once per part.
 *
 * <h2>Thread safety</h2>
 * The class is stateless.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CallArguments {

    /**
     * Prevents construction of the helper.
     *
     * @throws AssertionError always
     */
    private CallArguments() {
        throw new AssertionError("no instances");
    }

    /**
     * Adapts every argument of a call.
     *
     * @param function path of the called function, for the message of a refusal
     * @param parameters types of the parameters in order
     * @param arguments arguments in parameter order, as many as there are parameters; {@code null} is the absent value
     *        of an optional parameter
     * @return the adapted arguments, {@code null} where the argument was absent
     * @throws IllegalArgumentException if an argument does not fit its parameter; the message names the position and
     *         the types, never the value
     */
    @NotNull
    static List<XiniValue> adapt(@NotNull final XiniPath function, @NotNull final List<CheckType> parameters,
                                 @NotNull final List<XiniValue> arguments) {
        final List<XiniValue> adapted = new ArrayList<>(arguments.size());
        for (int index = 0; index < arguments.size(); index++) {
            final XiniValue argument = arguments.get(index);
            final XiniType type = parameters.get(index).toKeyType();
            if (argument == null) {
                if (type == null || !type.isOptional()) {
                    throw new IllegalArgumentException("argument " + (index + 1) + " is absent, but the parameter of"
                            + " the type " + parameters.get(index).name() + " of the function " + function
                            + " is not optional");
                }
                adapted.add(null);
                continue;
            }
            final XiniValue fitted = type == null ? null : adapt(argument, type, new IdentityHashMap<>());
            if (fitted == null) {
                throw new IllegalArgumentException("argument " + (index + 1) + " of the type " + argument.type().name()
                        + " does not fit the parameter of the type " + parameters.get(index).name()
                        + " of the function " + function);
            }
            adapted.add(fitted);
        }
        // an absent optional value stays null, which List.copyOf refuses
        return Collections.unmodifiableList(adapted);
    }

    /**
     * Adapts one value to a type.
     *
     * @param value value of the host
     * @param type wanted type; an optional one takes a value of the type inside it
     * @param done lists and maps already adapted to their place, by identity
     * @return the value of the wanted type, or {@code null} if the value does not fit
     */
    @Nullable
    private static XiniValue adapt(@NotNull final XiniValue value, @NotNull final XiniType type,
                                   @NotNull final Map<XiniValue, XiniValue> done) {
        final XiniType target = type.nonOptional();
        if (value.type().equals(target)) {
            return value;
        }
        if (isNumber(value.kind()) && isNumber(target.kind())) {
            return SecretPayloads.convert(value, target) instanceof XiniConversion.Converted(final Object carrier)
                    ? number(carrier, target) : null;
        }
        final XiniValue known = done.get(value);
        if (known != null) {
            return known;
        }
        final XiniValue fitted;
        if (value instanceof final XiniValue.ListValue list && target.kind() == XiniValueKind.LIST) {
            fitted = list(list, target, done);
        } else if (value instanceof final XiniValue.MapValue map && target.kind() == XiniValueKind.MAP) {
            fitted = map(map, target, done);
        } else {
            return null;
        }
        if (fitted != null) {
            done.put(value, fitted);
        }
        return fitted;
    }

    /**
     * Adapts the elements of a list.
     *
     * @param list list of the host
     * @param target wanted list type
     * @param done lists and maps already adapted to their place, by identity
     * @return the list of the wanted type, or {@code null} if an element does not fit
     */
    @Nullable
    private static XiniValue list(@NotNull final XiniValue.ListValue list, @NotNull final XiniType target,
                                  @NotNull final Map<XiniValue, XiniValue> done) {
        final XiniType element = Objects.requireNonNull(target.elementType(), "element type");
        final List<XiniValue> elements = new ArrayList<>(list.elements().size());
        for (final XiniValue value : list.elements()) {
            final XiniValue fitted = adapt(value, element, done);
            if (fitted == null) {
                return null;
            }
            elements.add(fitted);
        }
        return new XiniValue.ListValue(elements, target, null);
    }

    /**
     * Adapts the values of a map.
     *
     * @param map map of the host
     * @param target wanted map type
     * @param done lists and maps already adapted to their place, by identity
     * @return the map of the wanted type, or {@code null} if a value does not fit
     */
    @Nullable
    private static XiniValue map(@NotNull final XiniValue.MapValue map, @NotNull final XiniType target,
                                 @NotNull final Map<XiniValue, XiniValue> done) {
        final XiniType element = Objects.requireNonNull(target.valueType(), "value type");
        final Map<String, XiniValue> entries = new LinkedHashMap<>();
        for (final Map.Entry<String, XiniValue> entry : map.entries().entrySet()) {
            final XiniValue fitted = adapt(entry.getValue(), element, done);
            if (fitted == null) {
                return null;
            }
            entries.put(entry.getKey(), fitted);
        }
        return new XiniValue.MapValue(entries, target, null);
    }

    /**
     * Rebuilds a converted number in the wanted type.
     *
     * @param carrier Java carrier strict conversion gave
     * @param target wanted numeric type
     * @return the number of the wanted type, or {@code null} if the carrier is of no numeric kind
     */
    @Nullable
    private static XiniValue number(@NotNull final Object carrier, @NotNull final XiniType target) {
        return switch (target.kind()) {
            case INTEGER -> switch (carrier) {
                case final BigInteger exact -> new XiniValue.Int(exact, target, false, null);
                case final Integer small -> new XiniValue.Int(BigInteger.valueOf(small), target, false, null);
                case final Long wide -> new XiniValue.Int(BigInteger.valueOf(wide), target, false, null);
                default -> null;
            };
            case FLOAT -> carrier instanceof final Number real
                    ? new XiniValue.Real(real.doubleValue(), target, false, null) : null;
            case DECIMAL -> carrier instanceof final BigDecimal exact ? new XiniValue.Decimal(exact, null) : null;
            default -> null;
        };
    }

    /**
     * Reports whether a kind is a number without a unit.
     *
     * @param kind value kind
     * @return {@code true} for integers, binary and decimal numbers
     */
    private static boolean isNumber(@NotNull final XiniValueKind kind) {
        return kind == XiniValueKind.INTEGER || kind == XiniValueKind.FLOAT || kind == XiniValueKind.DECIMAL;
    }
}
