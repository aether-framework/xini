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

import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniNodeWriter;
import de.splatgames.aether.xini.internal.quantity.QuantityRecord;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Collects one codec invocation into an immutable encoded shape.
 *
 * <p>Validation of application collections is iterative. String views expose only state, value classes and key names,
 * so a secret payload never leaves through debugging output.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NodeWriter implements XiniNodeWriter {

    /**
     * Maximum collection and codec-writer nesting.
     */
    private static final int MAX_DEPTH = 64;

    /**
     * Depth of this writer in nested codec output.
     */
    private final int depth;

    /**
     * Encoded node value, or {@code null} before a value call.
     */
    @Nullable
    private Encoded.Value value;

    /**
     * Insertion-ordered child outputs, or {@code null} before a set call.
     */
    @Nullable
    private Map<String, Encoded> keys;

    /**
     * Creates a root writer.
     */
    private NodeWriter() {
        this(0);
    }

    /**
     * Creates a nested writer at a checked depth.
     *
     * @param depth writer nesting depth
     */
    private NodeWriter(final int depth) {
        this.depth = depth;
    }

    /**
     * Encodes one value through a fresh root writer.
     *
     * @param <T> application value type
     * @param codec codec to invoke
     * @param value value to encode
     * @return immutable encoded output
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the codec writes an invalid shape or no output
     */
    @NotNull
    public static <T> Encoded encode(@NotNull final XiniCodec<T> codec, @NotNull final T value) {
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(value, "value");
        final NodeWriter writer = new NodeWriter();
        codec.encode(value, writer);
        return writer.result();
    }

    /**
     * Stores one validated scalar or composite value.
     *
     * @param value encoded value
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the class is unsupported or a value is already stored
     * @throws IllegalStateException if child keys are already stored
     */
    @Override
    public void value(@NotNull final Object value) {
        Objects.requireNonNull(value, "value");
        if (this.keys != null) {
            throw new IllegalStateException("a node is either one value or keys");
        }
        if (this.value != null) {
            throw new IllegalArgumentException("a value was already written");
        }
        validate(value);
        this.value = new Encoded.Value(copy(value));
    }

    /**
     * Stores one validated child value.
     *
     * @param key one path segment
     * @param value child value
     * @return this writer
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the key or value is invalid or the key already exists
     * @throws IllegalStateException if a node value is already stored
     */
    @NotNull
    @Override
    public XiniNodeWriter set(@NotNull final String key, @NotNull final Object value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        final String normalized = key(key);
        this.beforeSet(normalized);
        validate(value);
        this.ensureKeys().put(normalized, new Encoded.Value(copy(value)));
        return this;
    }

    /**
     * Encodes and stores one child through an explicit codec.
     *
     * @param <T> child value type
     * @param key one path segment
     * @param value child value
     * @param codec child codec
     * @return this writer
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the key is invalid, already exists, or nesting exceeds 64 levels
     * @throws IllegalStateException if a node value is already stored
     */
    @NotNull
    @Override
    public <T> XiniNodeWriter set(@NotNull final String key, @NotNull final T value,
                                  @NotNull final XiniCodec<T> codec) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(codec, "codec");
        final String normalized = key(key);
        this.beforeSet(normalized);
        if (this.depth == MAX_DEPTH) {
            throw new IllegalArgumentException("value nests deeper than " + MAX_DEPTH + " levels");
        }
        final NodeWriter child = new NodeWriter(this.depth + 1);
        codec.encode(value, child);
        this.ensureKeys().put(normalized, child.result());
        return this;
    }

    /**
     * Rejects a conflicting output shape or duplicate key.
     *
     * @param key normalized child key
     * @throws IllegalArgumentException if the key was already written
     * @throws IllegalStateException if a node value is already stored
     */
    private void beforeSet(@NotNull final String key) {
        if (this.value != null) {
            throw new IllegalStateException("a node is either one value or keys");
        }
        if (this.keys != null && this.keys.containsKey(key)) {
            throw new IllegalArgumentException("key already written: " + key);
        }
    }

    /**
     * Returns the mutable key accumulator, creating it lazily.
     *
     * @return key accumulator
     */
    @NotNull
    private Map<String, Encoded> ensureKeys() {
        if (this.keys == null) {
            this.keys = new LinkedHashMap<>();
        }
        return this.keys;
    }

    /**
     * Finishes the output after one codec call.
     *
     * @return immutable value or keys output
     * @throws IllegalArgumentException if the codec wrote nothing
     */
    @NotNull
    private Encoded result() {
        if (this.value != null) {
            return this.value;
        }
        if (this.keys != null) {
            return new Encoded.Keys(this.keys);
        }
        throw new IllegalArgumentException("the codec wrote no value or keys");
    }

    /**
     * Validates a key as one normalized dotted-path segment.
     *
     * @param key candidate key
     * @return normalized segment name
     * @throws IllegalArgumentException if the key is empty or does not denote one segment
     */
    @NotNull
    private static String key(@NotNull final String key) {
        if (key.isEmpty() || key.indexOf('.') >= 0) {
            throw new IllegalArgumentException("key is not one path segment");
        }
        return XiniPath.root().child(key).last();
    }

    /**
     * Validates a value tree iteratively before it becomes observable.
     *
     * @param root root application value
     * @throws IllegalArgumentException if a class, map key, null member, or depth is unsupported
     */
    private static void validate(@NotNull final Object root) {
        final ArrayDeque<ValidationNode> pending = new ArrayDeque<>();
        final IdentityHashMap<Object, Integer> checkedDepths = new IdentityHashMap<>();
        pending.push(new ValidationNode(root, 0));
        while (!pending.isEmpty()) {
            final ValidationNode next = pending.pop();
            final Object candidate = next.value();
            final Integer checkedDepth = checkedDepths.get(candidate);
            if (checkedDepth != null && checkedDepth >= next.depth()) {
                continue;
            }
            checkedDepths.put(candidate, next.depth());
            if (scalar(candidate)) {
                continue;
            }
            if (candidate instanceof final List<?> list) {
                final int childDepth = next.depth() + 1;
                if (childDepth > MAX_DEPTH) {
                    throw new IllegalArgumentException("value nests deeper than " + MAX_DEPTH + " levels");
                }
                for (int index = list.size() - 1; index >= 0; index--) {
                    final Object child = list.get(index);
                    if (child == null) {
                        throw new IllegalArgumentException("a list value is null");
                    }
                    pending.push(new ValidationNode(child, childDepth));
                }
                continue;
            }
            if (candidate instanceof final Map<?, ?> map) {
                final int childDepth = next.depth() + 1;
                if (childDepth > MAX_DEPTH) {
                    throw new IllegalArgumentException("value nests deeper than " + MAX_DEPTH + " levels");
                }
                for (final Map.Entry<?, ?> entry : map.entrySet()) {
                    if (!(entry.getKey() instanceof String)) {
                        throw unsupported(entry.getKey());
                    }
                    if (entry.getValue() == null) {
                        throw new IllegalArgumentException("a map value is null");
                    }
                    pending.push(new ValidationNode(entry.getValue(), childDepth));
                }
                continue;
            }
            throw unsupported(candidate);
        }
    }

    /**
     * Copies accepted collections into immutable, detached output values.
     *
     * @param value validated source value
     * @return detached scalar or recursively copied composite value
     */
    @NotNull
    private static Object copy(@NotNull final Object value) {
        return copy(value, new IdentityHashMap<>());
    }

    /**
     * Copies one validated value while preserving repeated collection identities.
     *
     * @param value validated source value
     * @param copied immutable copies indexed by source identity
     * @return detached scalar or recursively copied composite value
     */
    @NotNull
    private static Object copy(@NotNull final Object value, @NotNull final IdentityHashMap<Object, Object> copied) {
        final Object existing = copied.get(value);
        if (existing != null) {
            return existing;
        }
        if (value instanceof final List<?> list) {
            final List<Object> elements = new java.util.ArrayList<>(list.size());
            for (final Object element : list) {
                elements.add(copy(Objects.requireNonNull(element, "list element"), copied));
            }
            final List<Object> result = List.copyOf(elements);
            copied.put(value, result);
            return result;
        }
        if (value instanceof final Map<?, ?> map) {
            final Map<String, Object> entries = new LinkedHashMap<>(map.size());
            for (final Map.Entry<?, ?> entry : map.entrySet()) {
                final String key = (String) Objects.requireNonNull(entry.getKey(), "map key");
                entries.put(key, copy(Objects.requireNonNull(entry.getValue(), "map value"), copied));
            }
            final Map<String, Object> result = Collections.unmodifiableMap(entries);
            copied.put(value, result);
            return result;
        }
        return value;
    }

    /**
     * Tests whether a value belongs to the accepted scalar carrier set.
     *
     * <p>A quantity and the carrier of a quantity record count as scalars; the type of a carrier is resolved when it
     * is written to a key.
     *
     * @param value candidate value
     * @return whether no child traversal is needed
     */
    private static boolean scalar(@NotNull final Object value) {
        return value instanceof String || value instanceof Boolean || value instanceof Integer || value instanceof Long
                || value instanceof Float || value instanceof Double || value instanceof Byte || value instanceof Short
                || value instanceof Character || value instanceof BigInteger || value instanceof BigDecimal
                || value instanceof Duration || value instanceof Period || value instanceof LocalDate
                || value instanceof LocalTime || value instanceof LocalDateTime || value instanceof OffsetDateTime
                || value instanceof Instant || value instanceof Path || value instanceof URI || value instanceof UUID
                || value instanceof Enum<?> || value instanceof XiniValue || value instanceof XiniQuantity
                || value instanceof QuantityRecord.Carrier;
    }

    /**
     * Builds a value-free unsupported-class exception.
     *
     * @param value unsupported non-null value
     * @return new exception naming only the class
     */
    @NotNull
    private static IllegalArgumentException unsupported(@NotNull final Object value) {
        return new IllegalArgumentException("unsupported value class: " + value.getClass().getName());
    }

    /**
     * Returns a value-free writer state summary.
     *
     * @return state and child key names
     */
    @NotNull
    @Override
    public String toString() {
        if (this.value != null) {
            return "NodeWriter[value=" + this.value.value().getClass().getName() + ']';
        }
        return this.keys == null ? "NodeWriter[empty]" : "NodeWriter[keys=" + this.keys.keySet() + ']';
    }

    /**
     * Pairs one pending value with its collection nesting depth.
     *
     * @param value non-null pending value
     * @param depth collection nesting depth
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ValidationNode(@NotNull Object value, int depth) {
    }
}
