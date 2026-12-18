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

package de.splatgames.aether.xini.bind;

import de.splatgames.aether.xini.XiniSection;
import org.jetbrains.annotations.NotNull;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Binds and encodes one exact record class through method handles.
 *
 * @param <T> record type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RecordCodec<T extends Record> implements XiniCodec<T> {

    /**
     * Exact record class.
     */
    @NotNull
    private final Class<T> type;

    /**
     * Caller-selected access lookup.
     */
    @NotNull
    private final MethodHandles.Lookup lookup;

    /**
     * Declaration-order record components.
     */
    @NotNull
    private final RecordComponent[] components;

    /**
     * Creates a record codec without requiring encode-side accessor reachability.
     *
     * @param type exact record class
     * @param lookup caller-selected lookup
     */
    RecordCodec(@NotNull final Class<T> type, @NotNull final MethodHandles.Lookup lookup) {
        this.type = type;
        this.lookup = lookup;
        this.components = type.getRecordComponents();
    }

    /**
     * Binds the node section as the exact record class.
     *
     * @param node section node
     * @return bound record
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws XiniDecodeException if the node is foreign
     */
    @NotNull
    @Override
    public T decode(@NotNull final XiniNode node) {
        Objects.requireNonNull(node, "node");
        return this.type.cast(XiniCodecs.access(node).bindRecord(this.type, this.lookup));
    }

    /**
     * Encodes declaration-order components as exact-name child keys.
     *
     * @param value record value
     * @param out destination writer
     * @throws NullPointerException if an argument or record component is {@code null}
     * @throws IllegalArgumentException if an accessor is unreachable, a section component is encountered, or a nested
     *                                  record container is unsupported
     */
    @Override
    public void encode(@NotNull final T value, @NotNull final XiniNodeWriter out) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(out, "out");
        for (int index = 0; index < this.components.length; index++) {
            final RecordComponent component = this.components[index];
            final Object rawValue;
            try {
                rawValue = this.lookup.unreflect(component.getAccessor()).invoke(value);
            } catch (final IllegalAccessException failure) {
                throw new IllegalArgumentException(
                        "record " + this.type.getName() + " is not reachable with the lookup", failure);
            } catch (final RuntimeException failure) {
                throw failure;
            } catch (final Error failure) {
                throw failure;
            } catch (final Throwable failure) {
                throw new IllegalArgumentException("record accessor " + component.getName() + " failed", failure);
            }
            if (rawValue == null) {
                throw new NullPointerException(
                        "component " + component.getName() + " of " + this.type.getName() + " is null");
            }
            Object componentValue = rawValue;
            Type componentType = component.getGenericType();
            Class<?> componentClass = component.getType();
            if (componentClass == Optional.class) {
                final Optional<?> optional = (Optional<?>) componentValue;
                if (optional.isEmpty()) {
                    continue;
                }
                componentValue = optional.orElseThrow();
                final Type argument = typeArgument(componentType, 0);
                componentType = argument;
                componentClass = rawClass(argument, componentValue.getClass());
            }
            this.write(component.getName(), componentValue, componentClass, componentType, out);
        }
    }

    /**
     * Writes one normalized component with explicit nested-record handling.
     *
     * @param name component name
     * @param value non-null normalized value
     * @param componentClass normalized raw class
     * @param componentType normalized generic type
     * @param out destination writer
     * @throws IllegalArgumentException if {@code value} is a section view
     */
    private void write(@NotNull final String name, @NotNull final Object value,
                       @NotNull final Class<?> componentClass, @NotNull final Type componentType,
                       @NotNull final XiniNodeWriter out) {
        if (XiniSection.class.isAssignableFrom(componentClass)) {
            throw new IllegalArgumentException("a section view cannot be encoded");
        }
        if (componentClass.isRecord()) {
            set(out, name, value, recordCodec(componentClass, this.lookup));
            return;
        }
        final Class<?> mapRecord = mapRecord(componentType);
        if (mapRecord != null) {
            set(out, name, value, mapRecordCodec(mapRecord, this.lookup));
            return;
        }
        out.set(name, value);
    }

    /**
     * Invokes a typed writer method after runtime shape analysis.
     *
     * @param out destination writer
     * @param name child key
     * @param value non-null value
     * @param codec matching codec
     */
    @SuppressWarnings("unchecked")
    private static void set(@NotNull final XiniNodeWriter out, @NotNull final String name,
                            @NotNull final Object value, @NotNull final XiniCodec<?> codec) {
        out.set(name, value, (XiniCodec<Object>) codec);
    }

    /**
     * Creates an erased nested-record codec after checking the runtime class.
     *
     * @param type record class
     * @param lookup caller-selected lookup
     * @return erased record codec
     */
    @NotNull
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static XiniCodec<?> recordCodec(@NotNull final Class<?> type, @NotNull final MethodHandles.Lookup lookup) {
        return new RecordCodec(type.asSubclass(Record.class), lookup);
    }

    /**
     * Creates an erased map-of-records codec.
     *
     * @param type record value class
     * @param lookup caller-selected lookup
     * @return erased map codec
     */
    @NotNull
    private static XiniCodec<?> mapRecordCodec(@NotNull final Class<?> type,
                                                @NotNull final MethodHandles.Lookup lookup) {
        return new MapCodec<>(recordCodec(type, lookup));
    }

    /**
     * Finds the record value class of an exact {@code Map<String, R>} shape.
     *
     * @param type generic component type
     * @return record class, or {@code null}
     */
    @org.jetbrains.annotations.Nullable
    private static Class<?> mapRecord(@NotNull final Type type) {
        if (!(type instanceof final ParameterizedType parameterized) || parameterized.getRawType() != Map.class) {
            return null;
        }
        final Type key = typeArgument(parameterized, 0);
        final Type value = typeArgument(parameterized, 1);
        return key == String.class && value instanceof final Class<?> valueClass && valueClass.isRecord()
                ? valueClass : null;
    }

    /**
     * Reads one parameterized type argument.
     *
     * @param type possible parameterized type
     * @param index argument index
     * @return the argument, or {@link Object} when unavailable
     */
    @NotNull
    private static Type typeArgument(@NotNull final Type type, final int index) {
        if (type instanceof final ParameterizedType parameterized
                && index >= 0 && index < parameterized.getActualTypeArguments().length) {
            return parameterized.getActualTypeArguments()[index];
        }
        return Object.class;
    }

    /**
     * Obtains a raw class while retaining a runtime fallback for optional values.
     *
     * @param type generic type
     * @param fallback runtime fallback class
     * @return usable raw class
     */
    @NotNull
    private static Class<?> rawClass(@NotNull final Type type, @NotNull final Class<?> fallback) {
        if (type instanceof final Class<?> raw) {
            return raw;
        }
        if (type instanceof final ParameterizedType parameterized
                && parameterized.getRawType() instanceof final Class<?> raw) {
            return raw;
        }
        return fallback;
    }

    /**
     * Returns a factory-style description containing the binary class name.
     *
     * @return codec description
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniCodecs.recordOf(" + this.type.getName() + ')';
    }
}
