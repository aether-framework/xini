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

package de.splatgames.aether.xini.internal.read;

import de.splatgames.aether.xini.internal.quantity.QuantityRecord;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;
import java.util.SortedMap;

/**
 * Converts supported Java carriers to immutable model values without recursive traversal.
 *
 * <p>The conversion accepts scalar carriers, enums, lists, and string-keyed maps. Container identities are tracked
 * while open, so cycles fail before model construction. Composite depth is bounded by {@link XiniValue#MAX_DEPTH}; the
 * caller supplies a positive node budget and every direct child is charged before task storage is allocated. Unordered
 * maps are sorted by key, while sequenced and sorted maps keep their observable order. Failure messages name classes
 * and limits, never values.
 *
 * <p>A record or a {@link QuantityRecord.Carrier} has no model counterpart of its own: its quantity type depends on
 * where it is written. The positioned form hands it, together with the types the key declares and holds at that
 * position, to a {@link Positioned} resolver; the plain form refuses it like any other unsupported class.
 *
 * <p>The scalar carrier mapping deliberately mirrors {@code xini-store}'s internal {@code JavaValues} helper. Changes
 * to either mapping must update both implementations and their tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class JavaValueConversion {

    /**
     * Prevents construction of the static converter.
     *
     * @throws AssertionError always
     */
    private JavaValueConversion() {
        throw new AssertionError("no instances");
    }

    /**
     * Converts one Java carrier within a bounded expanded node count.
     *
     * <p>A {@link XiniValue} is retained unchanged except that {@link XiniValue.Script} is refused. Lists and maps must
     * be homogeneous because their model counterparts have one element or value type. A {@code null} root, element,
     * key, or map value is rejected.
     *
     * @param value supported non-null Java carrier
     * @param maxNodes maximum root, container, and element nodes accepted
     * @return the immutable model value
     * @throws NullPointerException if {@code value} or a container member is {@code null}
     * @throws IllegalArgumentException if a class, map key, script value, cycle, depth, homogeneity, or node bound is
     *                                  invalid
     * @throws IllegalStateException if the live state or a documented bound forbids the operation
     */
    @NotNull
    public static XiniValue convert(@NotNull final Object value, final int maxNodes) {
        return convert(value, maxNodes, null, null, null);
    }

    /**
     * Converts one Java carrier at a known position of a key, resolving records through a callback.
     *
     * <p>Everything behaves as in {@link #convert(Object, int)}, except that a {@link Record} or a
     * {@link QuantityRecord.Carrier} is passed to {@code positioned} with the declared and the current type at its
     * position: the type itself at the root, the element type inside a list and the value type inside a map, each
     * {@code null} where the key's type has no such position. A {@code null} answer refuses the class.
     *
     * @param value supported non-null Java carrier
     * @param maxNodes maximum root, container, and element nodes accepted
     * @param declared type the key declares, or {@code null}
     * @param live type of the key's current value, or {@code null}
     * @param positioned resolver of records, or {@code null} to refuse them
     * @return the immutable model value
     * @throws NullPointerException if {@code value} or a container member is {@code null}
     * @throws IllegalArgumentException if a class, map key, script value, cycle, depth, homogeneity, or node bound is
     *                                  invalid
     * @throws IllegalStateException if the live state or a documented bound forbids the operation
     */
    @NotNull
    public static XiniValue convert(@NotNull final Object value, final int maxNodes, @Nullable final XiniType declared,
                                    @Nullable final XiniType live, @Nullable final Positioned positioned) {
        Objects.requireNonNull(value, "value");
        if (maxNodes < 1) {
            throw new IllegalArgumentException("maxNodes must be at least 1: " + maxNodes);
        }
        final Deque<Object> tasks = new ArrayDeque<>();
        final Deque<XiniValue> values = new ArrayDeque<>();
        final IdentityHashMap<Object, Boolean> open = new IdentityHashMap<>();
        tasks.push(new ValueTask(value, value instanceof List<?> || value instanceof Map<?, ?> ? 1 : 0,
                declared, live));
        int nodes = 1;
        while (!tasks.isEmpty()) {
            final Object task = tasks.pop();
            if (task instanceof final ListFinish finish) {
                final List<XiniValue> elements = new ArrayList<>(Collections.nCopies(finish.size(), null));
                for (int index = finish.size() - 1; index >= 0; index--) {
                    elements.set(index, values.pop());
                }
                open.remove(finish.identity());
                values.push(XiniValue.of(elements));
            } else if (task instanceof final MapFinish finish) {
                final XiniValue[] converted = new XiniValue[finish.keys().size()];
                for (int index = converted.length - 1; index >= 0; index--) {
                    converted[index] = values.pop();
                }
                final LinkedHashMap<String, XiniValue> entries = new LinkedHashMap<>();
                for (int index = 0; index < finish.keys().size(); index++) {
                    entries.put(finish.keys().get(index), converted[index]);
                }
                open.remove(finish.identity());
                values.push(XiniValue.of(entries));
            } else {
                final ValueTask conversion = (ValueTask) task;
                final Object source = conversion.value();
                if (source instanceof final List<?> list) {
                    requireContainer(source, conversion.depth(), open);
                    nodes = charge(nodes, list.size(), maxNodes);
                    final Object[] children = list.toArray();
                    for (int index = 0; index < children.length; index++) {
                        Objects.requireNonNull(children[index], "list element");
                    }
                    tasks.push(new ListFinish(source, children.length));
                    final XiniType declaredElement = element(conversion.declared());
                    final XiniType liveElement = element(conversion.live());
                    for (int index = children.length - 1; index >= 0; index--) {
                        final Object child = children[index];
                        final int depth = child instanceof List<?> || child instanceof Map<?, ?>
                                ? conversion.depth() + 1 : conversion.depth();
                        tasks.push(new ValueTask(child, depth, declaredElement, liveElement));
                    }
                } else if (source instanceof final Map<?, ?> map) {
                    requireContainer(source, conversion.depth(), open);
                    nodes = charge(nodes, map.size(), maxNodes);
                    final List<String> keys = orderedKeys(map);
                    final Object[] children = new Object[keys.size()];
                    for (int index = 0; index < keys.size(); index++) {
                        children[index] = Objects.requireNonNull(map.get(keys.get(index)), "map value");
                    }
                    tasks.push(new MapFinish(source, keys));
                    final XiniType declaredValue = mapValue(conversion.declared());
                    final XiniType liveValue = mapValue(conversion.live());
                    for (int index = children.length - 1; index >= 0; index--) {
                        final Object child = children[index];
                        final int depth = child instanceof List<?> || child instanceof Map<?, ?>
                                ? conversion.depth() + 1 : conversion.depth();
                        tasks.push(new ValueTask(child, depth, declaredValue, liveValue));
                    }
                } else {
                    values.push(positioned(source, conversion, positioned));
                }
            }
        }
        if (values.size() != 1) {
            throw new IllegalStateException("Java value conversion produced an invalid result stack");
        }
        return values.pop();
    }

    /**
     * Validates and marks one open container.
     *
     * @param container container identity
     * @param depth one-based composite depth
     * @param open currently open identities
     * @throws IllegalArgumentException if depth exceeds the model limit or the identity is already open
     */
    private static void requireContainer(@NotNull final Object container, final int depth,
                                         @NotNull final IdentityHashMap<Object, Boolean> open) {
        if (depth > XiniValue.MAX_DEPTH) {
            throw new IllegalArgumentException("a live value nests at most " + XiniValue.MAX_DEPTH + " levels");
        }
        if (open.put(container, Boolean.TRUE) != null) {
            throw new IllegalArgumentException("a live value cannot contain a container cycle");
        }
    }

    /**
     * Charges direct children before their conversion tasks are stored.
     *
     * @param used nodes already charged
     * @param additional direct children to charge
     * @param maximum configured node bound
     * @return updated node count
     * @throws IllegalArgumentException if the bound would be exceeded
     */
    private static int charge(final int used, final int additional, final int maximum) {
        if (additional > maximum - used) {
            throw new IllegalArgumentException("a live value cannot exceed " + maximum
                    + " nodes; use a smaller value or raise maxFileBytes");
        }
        return used + additional;
    }

    /**
     * Returns validated string keys in deterministic conversion order.
     *
     * @param map source map
     * @return copied keys in preserved or lexical order
     * @throws NullPointerException if a key is {@code null}
     * @throws IllegalArgumentException if a key is not a string
     */
    @NotNull
    private static List<String> orderedKeys(@NotNull final Map<?, ?> map) {
        final List<String> keys = new ArrayList<>(map.size());
        for (final Object key : map.keySet()) {
            Objects.requireNonNull(key, "map key");
            if (!(key instanceof final String text)) {
                throw new IllegalArgumentException("unsupported map key class: " + key.getClass().getName());
            }
            requirePaired(text);
            keys.add(text);
        }
        if (!(map instanceof SequencedMap<?, ?>) && !(map instanceof SortedMap<?, ?>)) {
            keys.sort(String::compareTo);
        }
        return List.copyOf(keys);
    }

    /**
     * Converts one non-container carrier, offering a record to the resolver first.
     *
     * @param value non-null scalar carrier
     * @param position task with the types at the carrier's position
     * @param positioned resolver of records, or {@code null}
     * @return immutable model value
     * @throws IllegalArgumentException if the carrier is unsupported or is a script value
     */
    @NotNull
    private static XiniValue positioned(@NotNull final Object value, @NotNull final ValueTask position,
                                        @Nullable final Positioned positioned) {
        if (positioned != null && value instanceof Record && !(value instanceof XiniValue)) {
            final XiniValue resolved = positioned.resolve(value, position.declared(), position.live());
            if (resolved != null) {
                return resolved;
            }
        }
        return scalar(value);
    }

    /**
     * Returns the element type of a list type, ignoring its optional flag.
     *
     * @param type type at the list's position, or {@code null}
     * @return element type, or {@code null} if {@code type} is no list
     */
    @Nullable
    private static XiniType element(@Nullable final XiniType type) {
        return type == null ? null : type.nonOptional().elementType();
    }

    /**
     * Returns the value type of a map type, ignoring its optional flag.
     *
     * @param type type at the map's position, or {@code null}
     * @return value type, or {@code null} if {@code type} is no map
     */
    @Nullable
    private static XiniType mapValue(@Nullable final XiniType type) {
        return type == null ? null : type.nonOptional().valueType();
    }

    /**
     * Converts one carrier of a fixed model counterpart.
     *
     * @param value non-null scalar carrier
     * @return immutable model value
     * @throws IllegalArgumentException if the carrier is unsupported or is a script value
     */
    @NotNull
    private static XiniValue scalar(@NotNull final Object value) {
        if (value instanceof final XiniValue model) {
            if (model instanceof XiniValue.Script) {
                throw new IllegalArgumentException("a script value must be changed with replaceScript");
            }
            return model;
        }
        if (value instanceof final String text) {
            requirePaired(text);
            return XiniValue.of(text);
        }
        if (value instanceof final Boolean flag) {
            return XiniValue.of(flag);
        }
        if (value instanceof final Character character) {
            requirePaired(String.valueOf(character.charValue()));
            return XiniValue.ofChar(character);
        }
        if (value instanceof final Byte number) {
            return XiniValue.of(number.intValue());
        }
        if (value instanceof final Short number) {
            return XiniValue.of(number.intValue());
        }
        if (value instanceof final Integer number) {
            return XiniValue.of(number);
        }
        if (value instanceof final Long number) {
            return XiniValue.of(number);
        }
        if (value instanceof final Float number) {
            return XiniValue.of(number);
        }
        if (value instanceof final Double number) {
            return XiniValue.of(number);
        }
        if (value instanceof final BigInteger number) {
            return XiniValue.of(number);
        }
        if (value instanceof final BigDecimal number) {
            return XiniValue.of(number);
        }
        if (value instanceof final Duration duration) {
            return XiniValue.of(duration);
        }
        if (value instanceof final Period period) {
            return XiniValue.of(period);
        }
        if (value instanceof final XiniQuantity quantity) {
            return XiniValue.of(quantity);
        }
        if (value.getClass() == LocalDate.class || value.getClass() == LocalTime.class
                || value.getClass() == LocalDateTime.class || value.getClass() == OffsetDateTime.class) {
            return XiniValue.of((TemporalAccessor) value);
        }
        if (value instanceof final Enum<?> constant) {
            return XiniValue.of(constant.name());
        }
        throw new IllegalArgumentException("unsupported live value class: " + value.getClass().getName());
    }

    /**
     * Refuses text that holds half of a surrogate pair, which no value can hold.
     *
     * @param text string, character or map key of the application
     * @throws UnpairedText if a surrogate stands alone
     * @since 0.2.0
     */
    private static void requirePaired(@NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            final char unit = text.charAt(index);
            if (Character.isHighSurrogate(unit) && index + 1 < text.length()
                    && Character.isLowSurrogate(text.charAt(index + 1))) {
                index++;
            } else if (Character.isSurrogate(unit)) {
                throw new UnpairedText();
            }
        }
    }

    /**
     * Reports text of the application that holds half of a surrogate pair.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public static final class UnpairedText extends IllegalArgumentException {

        /**
         * Version of the serialized form.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the report.
         */
        private UnpairedText() {
            super("the text holds half of a surrogate pair");
        }
    }

    /**
     * Carries one source value and its prospective composite depth.
     *
     * @param value source value
     * @param depth one-based depth for a container, or its parent's depth for a scalar
     * @param declared type the key declares at this position, or {@code null}
     * @param live type of the key's current value at this position, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ValueTask(@NotNull Object value, int depth, @Nullable XiniType declared, @Nullable XiniType live) {
    }

    /**
     * Resolves a record at one position of a key to a model value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Positioned {

        /**
         * Resolves one record.
         *
         * @param value record or quantity carrier
         * @param declared type the key declares at the position, or {@code null}
         * @param live type of the key's current value at the position, or {@code null}
         * @return model value, or {@code null} if the record is not handled
         */
        @Nullable
        XiniValue resolve(@NotNull final Object value, @Nullable final XiniType declared,
                          @Nullable final XiniType live);
    }

    /**
     * Finishes one list after all child values have been converted.
     *
     * @param identity source container identity
     * @param size child count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ListFinish(@NotNull Object identity, int size) {
    }

    /**
     * Finishes one map after all values have been converted.
     *
     * @param identity source container identity
     * @param keys ordered string keys
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record MapFinish(@NotNull Object identity, @NotNull List<String> keys) {
    }
}
