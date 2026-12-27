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

package de.splatgames.aether.xini.internal.bind;

import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.bind.BindOptions;
import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniCodecs;
import de.splatgames.aether.xini.internal.read.JavaTarget;
import de.splatgames.aether.xini.internal.quantity.QuantityRecord;
import de.splatgames.aether.xini.internal.quantity.QuantityRecords;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Resolves one record component to the first applicable binding strategy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ComponentShape {

    /**
     * Names the closed binding strategies.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Kind {
        /**
         * Explicit registered or composite codec.
         */
        CODEC,
        /**
         * Section facade view.
         */
        SECTION,
        /**
         * Untyped masked model value.
         */
        VALUE,
        /**
         * Nested record section.
         */
        RECORD,
        /**
         * List of supported scalar values.
         */
        LIST,
        /**
         * Map of supported scalar values.
         */
        MAP,
        /**
         * Map of direct child record sections.
         */
        MAP_OF_RECORDS,
        /**
         * One supported scalar.
         */
        SCALAR,
        /**
         * Shape with no binding strategy.
         */
        UNSUPPORTED
    }

    /**
     * Reflected declaration metadata.
     */
    @NotNull
    private final RecordComponent component;

    /**
     * Whether absence maps to an empty optional.
     */
    private final boolean optional;

    /**
     * Resolved strategy.
     */
    @NotNull
    private final Kind kind;

    /**
     * Effective raw class after optional unwrapping.
     */
    @NotNull
    private final Class<?> raw;

    /**
     * Scalar or collection-element conversion target.
     */
    @Nullable
    private final JavaTarget<?> target;

    /**
     * Explicit or composed codec.
     */
    @Nullable
    private final XiniCodec<?> codec;

    /**
     * Nested map record class.
     */
    @Nullable
    private final Class<?> nested;

    /**
     * Creates one resolved immutable component shape.
     *
     * @param component declaration metadata
     * @param optional optionality flag
     * @param kind binding strategy
     * @param raw effective raw class
     * @param target scalar target, or {@code null}
     * @param codec codec, or {@code null}
     * @param nested nested map record class, or {@code null}
     */
    private ComponentShape(@NotNull final RecordComponent component, final boolean optional,
                           @NotNull final Kind kind, @NotNull final Class<?> raw,
                           @Nullable final JavaTarget<?> target, @Nullable final XiniCodec<?> codec,
                           @Nullable final Class<?> nested) {
        this.component = component;
        this.optional = optional;
        this.kind = kind;
        this.raw = raw;
        this.target = target;
        this.codec = codec;
        this.nested = nested;
    }

    /**
     * Resolves a component against exact codec registrations.
     *
     * @param component record component
     * @param options binding options
     * @param records quantity records of the bound state
     * @return resolved shape
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static ComponentShape of(@NotNull final RecordComponent component, @NotNull final BindOptions options,
                             @NotNull final QuantityRecords records) {
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(records, "records");
        Type effectiveType = component.getGenericType();
        Class<?> raw = component.getType();
        boolean optional = false;
        if (raw == Optional.class) {
            optional = true;
            effectiveType = argument(effectiveType, 0);
            raw = raw(effectiveType);
            if (raw == Optional.class) {
                return unsupported(component, true, raw);
            }
        }
        if (raw == null) {
            return unsupported(component, optional, component.getType());
        }
        final XiniCodec<?> exact = codec(options, records, raw);
        if (exact != null) {
            return new ComponentShape(component, optional, Kind.CODEC, raw, null, exact, null);
        }
        if (raw == XiniSection.class) {
            return new ComponentShape(component, optional, Kind.SECTION, raw, null, null, null);
        }
        if (raw == XiniValue.class) {
            return new ComponentShape(component, optional, Kind.VALUE, raw, null, null, null);
        }
        if (raw.isRecord()) {
            return new ComponentShape(component, optional, Kind.RECORD, raw, null, null, null);
        }
        if (raw == List.class) {
            final Type elementType = argument(effectiveType, 0);
            final Class<?> element = raw(elementType);
            if (element != null) {
                final JavaTarget<?> elementTarget = JavaTarget.of(element);
                if (elementTarget != null) {
                    return new ComponentShape(component, optional, Kind.LIST, raw, elementTarget, null, null);
                }
                final XiniCodec<?> elementCodec = element == List.class || element == Map.class
                        ? nestedCodec(elementType, options, records)
                        : codec(options, records, element);
                if (elementCodec != null) {
                    return new ComponentShape(component, optional, Kind.CODEC, raw, null,
                            listCodec(elementCodec), null);
                }
            }
            return unsupported(component, optional, raw);
        }
        if (raw == Map.class) {
            final Type keyType = argument(effectiveType, 0);
            final Type valueType = argument(effectiveType, 1);
            final Class<?> value = raw(valueType);
            if (keyType == String.class && value != null) {
                final XiniCodec<?> valueCodec = codec(options, records, value);
                // A record map value binds child sections even when a codec names its class, unless the codec reads
                // a quantity: such a record is a value, never a section.
                if (value.isRecord() && !(valueCodec instanceof QuantityRecord.Wrapper)) {
                    return new ComponentShape(component, optional, Kind.MAP_OF_RECORDS, raw, null, null, value);
                }
                final JavaTarget<?> valueTarget = JavaTarget.of(value);
                if (valueTarget != null) {
                    return new ComponentShape(component, optional, Kind.MAP, raw, valueTarget, null, null);
                }
                if (value == List.class || value == Map.class) {
                    final XiniCodec<?> nested = nestedCodec(valueType, options, records);
                    return nested == null ? unsupported(component, optional, raw)
                            : new ComponentShape(component, optional, Kind.CODEC, raw, null, mapCodec(nested), null);
                }
                if (valueCodec != null) {
                    return new ComponentShape(component, optional, Kind.CODEC, raw, null,
                            mapCodec(valueCodec), null);
                }
            }
            return unsupported(component, optional, raw);
        }
        final JavaTarget<?> scalar = JavaTarget.of(raw);
        return scalar == null ? unsupported(component, optional, raw)
                : new ComponentShape(component, optional, Kind.SCALAR, raw, scalar, null, null);
    }

    /**
     * Returns the reflected component metadata.
     *
     * @return component metadata
     */
    @NotNull
    RecordComponent component() {
        return this.component;
    }

    /**
     * Returns the declared Java name.
     *
     * @return component name
     */
    @NotNull
    String name() {
        return this.component.getName();
    }

    /**
     * Reports whether an absent candidate maps to {@link Optional#empty()}.
     *
     * @return optionality flag
     */
    boolean optional() {
        return this.optional;
    }

    /**
     * Returns the resolved strategy.
     *
     * @return binding kind
     */
    @NotNull
    Kind kind() {
        return this.kind;
    }

    /**
     * Returns the effective raw class.
     *
     * @return unwrapped raw class
     */
    @NotNull
    Class<?> raw() {
        return this.raw;
    }

    /**
     * Returns the scalar conversion target when applicable.
     *
     * @return target, or {@code null}
     */
    @Nullable
    JavaTarget<?> target() {
        return this.target;
    }

    /**
     * Returns the codec when applicable.
     *
     * @return codec, or {@code null}
     */
    @Nullable
    XiniCodec<?> codec() {
        return this.codec;
    }

    /**
     * Returns the map's record value class when applicable.
     *
     * @return nested record class, or {@code null}
     */
    @Nullable
    Class<?> nested() {
        return this.nested;
    }

    /**
     * Returns the complete declared generic type name for diagnostics.
     *
     * @return component type name
     */
    @NotNull
    String typeName() {
        return this.component.getGenericType().getTypeName();
    }

    /**
     * Creates an unsupported shape.
     *
     * @param component metadata
     * @param optional optionality flag
     * @param raw fallback raw class
     * @return unsupported shape
     */
    @NotNull
    private static ComponentShape unsupported(@NotNull final RecordComponent component, final boolean optional,
                                               @NotNull final Class<?> raw) {
        return new ComponentShape(component, optional, Kind.UNSUPPORTED, raw, null, null, null);
    }

    /**
     * Returns the effective codec of one exact class: that of the options, else that of a quantity registration.
     *
     * @param options binding options
     * @param records quantity records of the bound state
     * @param type exact raw class
     * @return codec, or {@code null}
     */
    @Nullable
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static XiniCodec<?> codec(@NotNull final BindOptions options, @NotNull final QuantityRecords records,
                                      @NotNull final Class<?> type) {
        final XiniCodec<?> given = options.codec((Class) type);
        return given != null ? given : RegisteredQuantityCodec.find(records, type);
    }

    /**
     * Composes a list codec around an erased element codec.
     *
     * @param codec element codec
     * @return list codec
     */
    @NotNull
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static XiniCodec<?> listCodec(@NotNull final XiniCodec<?> codec) {
        return XiniCodecs.listOf((XiniCodec) codec);
    }

    /**
     * Composes the codec of an inner collection type: lists and maps with string keys, nested to
     * {@link TypeCodecs#MAX_DEPTH} levels, whose innermost class is a scalar, an enum or a class with a registered or
     * quantity codec.
     *
     * @param type the inner {@code List<...>} or {@code Map<String, ...>} type
     * @param options binding options
     * @param records quantity records of the bound state
     * @return composed codec, or {@code null} when a part of the type is not supported
     */
    @Nullable
    private static XiniCodec<?> nestedCodec(@NotNull final Type type, @NotNull final BindOptions options,
                                            @NotNull final QuantityRecords records) {
        return TypeCodecs.compose(type, element -> {
            final XiniCodec<?> given = codec(options, records, element);
            return given != null ? given : scalarCodec(element, options.relaxesEnums());
        });
    }

    /**
     * Returns the codec of a class that a single list binds as its element, so that a list of lists binds the same
     * classes.
     *
     * @param type element class
     * @return codec, or {@code null} when the class has no Java target
     */
    @Nullable
    static XiniCodec<?> scalarCodec(@NotNull final Class<?> type) {
        return scalarCodec(type, false);
    }

    /**
     * Returns the codec of a class that a single list binds as its element, matching enum constants with the lenient
     * rule when binding relaxes enums.
     *
     * @param type element class
     * @param relaxedEnums whether an enum spelling may follow the lenient rule
     * @return codec, or {@code null} when the class has no Java target
     */
    @Nullable
    @SuppressWarnings({"rawtypes", "unchecked"})
    static XiniCodec<?> scalarCodec(@NotNull final Class<?> type, final boolean relaxedEnums) {
        if (type.isEnum()) {
            return relaxedEnums ? new TargetCodec<>(type, true) : XiniCodecs.enumOf((Class) type);
        }
        return JavaTarget.of(type) == null ? null : new TargetCodec<>(type);
    }

    /**
     * Composes a map codec around an erased value codec.
     *
     * @param codec value codec
     * @return map codec
     */
    @NotNull
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static XiniCodec<?> mapCodec(@NotNull final XiniCodec<?> codec) {
        return XiniCodecs.mapOf((XiniCodec) codec);
    }

    /**
     * Returns one generic argument or {@link Object} when the shape is not exact.
     *
     * @param type possible parameterized type
     * @param index argument index
     * @return argument type or {@link Object}
     */
    @NotNull
    private static Type argument(@NotNull final Type type, final int index) {
        if (type instanceof final ParameterizedType parameterized
                && index >= 0 && index < parameterized.getActualTypeArguments().length) {
            return parameterized.getActualTypeArguments()[index];
        }
        return Object.class;
    }

    /**
     * Returns an exact raw class from a class or parameterized type.
     *
     * @param type generic type
     * @return raw class, or {@code null} for variables and wildcards
     */
    @Nullable
    private static Class<?> raw(@NotNull final Type type) {
        if (type instanceof final Class<?> typeClass) {
            return typeClass;
        }
        if (type instanceof final ParameterizedType parameterized
                && parameterized.getRawType() instanceof final Class<?> rawClass) {
            return rawClass;
        }
        return null;
    }
}
