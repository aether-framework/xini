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

package de.splatgames.aether.xini.runtime.value;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Stores an immutable insertion-ordered map of runtime carriers with logarithmic lookup.
 *
 * <p>Keys are integers, booleans, strings or fieldless enum variants. When the charged factory receives a repeated key,
 * its last value replaces the value at the key's first position. Java equality is intentionally order-sensitive, as is
 * the cached structural hash. String forms never reveal keys or values.
 *
 * <p>{@link #with(ExecutionContext, int, Object, Object)} returns a changed copy, which shares with the original what
 * is equal in both. Keys are found through a balanced tree rather than a hash table, so a lookup and a change stay
 * logarithmic for keys that were chosen to have equal hashes.
 *
 * <h2>Thread safety</h2>
 * Instances own their storage, are immutable and are safe to share between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniMap {

    /**
     * Shared uncharged empty map carrier.
     */
    @NotNull
    private static final XiniMap EMPTY = build(new Object[0], new Object[0], null);

    /**
     * Keys in insertion order.
     */
    @NotNull
    private final Elements keys;

    /**
     * Values aligned with {@link #keys}.
     */
    @NotNull
    private final Elements values;

    /**
     * Positions of the keys, {@code null} for an empty map.
     */
    @Nullable
    private final KeyIndex index;

    /**
     * Creates the carrier of stored entries.
     *
     * @param keys distinct keys in insertion order
     * @param values values aligned with {@code keys}
     * @param index positions of the keys, {@code null} without keys
     */
    private XiniMap(@NotNull final Elements keys, @NotNull final Elements values, @Nullable final KeyIndex index) {
        this.keys = keys;
        this.values = values;
        this.index = index;
    }

    /**
     * Returns the shared uncharged empty map carrier.
     *
     * @return the shared empty map
     */
    @NotNull
    @Contract(pure = true)
    public static XiniMap empty() {
        return EMPTY;
    }

    /**
     * Validates, charges and copies aligned key-value pairs.
     *
     * <p>The charged entry count is the number of input pairs, including pairs whose key repeats. The search for each
     * key is not charged: the caller does that with {@link Charges#key(ExecutionContext, Object)}.
     *
     * @param context active execution context
     * @param maxLength configured map-length limit
     * @param keys keys in insertion order
     * @param values values aligned with {@code keys}
     * @return an immutable map carrier, the shared one for no pairs
     * @throws NullPointerException if an argument, key or value is {@code null}
     * @throws IllegalArgumentException if sizes differ, a key is invalid or a source changes while copied
     * @throws XiniTrap with {@code XINI3013} when the input pair count exceeds {@code maxLength}
     * @throws de.splatgames.aether.nodes.runtime.AllocationLimitExceeded if allocation units are exhausted
     */
    @NotNull
    public static XiniMap of(@NotNull final ExecutionContext context, final int maxLength,
                             @NotNull final List<?> keys, @NotNull final List<?> values) {
        Objects.requireNonNull(keys, "keys");
        Objects.requireNonNull(values, "values");
        final int pairCount = keys.size();
        if (pairCount != values.size()) {
            throw new IllegalArgumentException("keys and values must have the same size");
        }
        Charges.map(context, pairCount, maxLength);
        context.checkpoint();
        if (pairCount == 0) {
            return EMPTY;
        }
        return build(XiniList.copy(keys, pairCount, "keys", context),
                XiniList.copy(values, pairCount, "values", context), context);
    }

    /**
     * Copies aligned key-value pairs whose map the caller has already charged.
     *
     * <p>Nothing is charged here. A repeated key is handled as {@link #of(ExecutionContext, int, List, List)} handles
     * it: its last value replaces the value at its first position. The factory exists for functions that must find the
     * distinct keys before they charge the map, which they do with {@link Charges#map(ExecutionContext, long, int)}.
     *
     * @param context active execution context, polled for cancellation
     * @param keys keys in insertion order
     * @param values values aligned with {@code keys}
     * @return an immutable map carrier
     * @throws NullPointerException if an argument, key or value is {@code null}
     * @throws IllegalArgumentException if sizes differ, a key is invalid or a source changes while copied
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @NotNull
    public static XiniMap ofCharged(@NotNull final ExecutionContext context, @NotNull final List<?> keys,
                                    @NotNull final List<?> values) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(keys, "keys");
        Objects.requireNonNull(values, "values");
        final int pairCount = keys.size();
        if (pairCount != values.size()) {
            throw new IllegalArgumentException("keys and values must have the same size");
        }
        context.checkpoint();
        return build(XiniList.copy(keys, pairCount, "keys", context),
                XiniList.copy(values, pairCount, "values", context), context);
    }

    /**
     * Adopts aligned unique storage produced by the model boundary without charging or copying.
     *
     * @param ownedKeys exclusively owned key storage
     * @param ownedValues exclusively owned aligned value storage
     * @return an immutable map carrier
     * @throws NullPointerException if an array or element is {@code null}
     * @throws IllegalArgumentException if lengths differ or a key is invalid
     */
    @NotNull
    static XiniMap adopt(@NotNull final Object[] ownedKeys, @NotNull final Object[] ownedValues) {
        Objects.requireNonNull(ownedKeys, "ownedKeys");
        Objects.requireNonNull(ownedValues, "ownedValues");
        if (ownedKeys.length != ownedValues.length) {
            throw new IllegalArgumentException("ownedKeys and ownedValues must have the same length");
        }
        for (int index = 0; index < ownedKeys.length; index++) {
            Objects.requireNonNull(ownedKeys[index], "ownedKeys[" + index + "]");
            Objects.requireNonNull(ownedValues[index], "ownedValues[" + index + "]");
        }
        return ownedKeys.length == 0 ? EMPTY : build(ownedKeys, ownedValues, null);
    }

    /**
     * Returns the number of unique keys.
     *
     * @return map size
     */
    @Contract(pure = true)
    public int size() {
        return this.keys.size();
    }

    /**
     * Reports whether the map has no entries.
     *
     * @return {@code true} exactly for an empty map
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.keys.isEmpty();
    }

    /**
     * Returns a value by key for trusted Java-side lookup.
     *
     * <p>Nothing is charged.
     *
     * @param key valid map key carrier
     * @return mapped value, or {@code null} when absent
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if {@code key} is not a supported key carrier
     */
    @Nullable
    @Contract(pure = true)
    public Object get(@NotNull final Object key) {
        requireKey(Objects.requireNonNull(key, "key"));
        final int position = KeyIndex.find(this.index, key);
        return position < 0 ? null : this.values.get(position);
    }

    /**
     * Returns a value by key for script lookup or raises a language trap.
     *
     * <p>The search reads the whole key if the map has an equal one. Nothing is charged: the caller charges the search
     * with {@link Charges#key(ExecutionContext, Object)} first.
     *
     * @param context active context used to capture a missing-key trap
     * @param key valid map key carrier
     * @param keyType static key type used for bounded display
     * @return mapped value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is not a supported key carrier
     * @throws XiniTrap with {@code XINI3005} if the key is absent
     */
    @NotNull
    public Object at(@NotNull final ExecutionContext context, @NotNull final Object key,
                     @NotNull final XiniType keyType) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(keyType, "keyType");
        final Object found = this.get(key);
        if (found == null) {
            throw XiniTrap.of(context, XiniRuntimeCodes.KEY_NOT_IN_MAP,
                    Arg.code("key", Display.key(key, keyType)));
        }
        return found;
    }

    /**
     * Returns a map in which a key has a new value.
     *
     * <p>This map does not change. A present key keeps its position, an absent one is appended. The copy shares its
     * storage with this map except for one path of each storage tree, so the cost grows with the logarithm of the size,
     * also when the hashes of all keys are equal. Nothing is charged: the caller charges the search for the key with
     * {@link Charges#key(ExecutionContext, Object)} and the change with
     * {@link Charges#change(ExecutionContext, List)} first.
     *
     * @param context active context used to capture a length trap
     * @param maxLength configured map-length limit, which does not matter for a present key
     * @param key valid map key carrier
     * @param value new value of the key
     * @return the changed copy
     * @throws NullPointerException if {@code context}, {@code key} or {@code value} is {@code null}
     * @throws IllegalArgumentException if the limit is invalid or {@code key} is not a supported key carrier
     * @throws XiniTrap with {@code XINI3013} if {@code key} is absent and the copy would exceed {@code maxLength}
     */
    @NotNull
    public XiniMap with(@NotNull final ExecutionContext context, final int maxLength, @NotNull final Object key,
                        @NotNull final Object value) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(value, "value");
        requireKey(Objects.requireNonNull(key, "key"));
        final int position = KeyIndex.find(this.index, key);
        // a present key adds no entry, so only the limit itself is validated for it
        Charges.requireMap(context, position < 0 ? this.keys.size() + 1L : 0L, maxLength);
        if (position >= 0) {
            return new XiniMap(this.keys, this.values.with(position, value), this.index);
        }
        return new XiniMap(this.keys.plus(key), this.values.plus(value),
                KeyIndex.plus(this.index, key, this.keys.size()));
    }

    /**
     * Returns a map without a key.
     *
     * <p>This map does not change. The other keys keep their order. The copy shares the entries in front of the key's
     * position with this map, except for at most 31 of them, and builds the positions of the remaining keys anew, so
     * the cost grows with the size. Nothing is charged: the caller charges the search for the key with
     * {@link Charges#key(ExecutionContext, Object)}, and the change with
     * {@link Charges#change(ExecutionContext, List, long)} if the key is present.
     *
     * @param context active context, polled for cancellation
     * @param key valid map key carrier
     * @return the smaller copy, or this map if the key is absent
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is not a supported key carrier
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @NotNull
    public XiniMap without(@NotNull final ExecutionContext context, @NotNull final Object key) {
        Objects.requireNonNull(context, "context");
        requireKey(Objects.requireNonNull(key, "key"));
        final int position = KeyIndex.find(this.index, key);
        if (position < 0) {
            return this;
        }
        if (this.keys.size() == 1) {
            return EMPTY;
        }
        return new XiniMap(this.keys.spliced(position, null, context), this.values.spliced(position, null, context),
                KeyIndex.without(this.index, position, this.keys.size(), context));
    }

    /**
     * Returns a map with the same keys in the same order and other values.
     *
     * <p>Nothing is charged here; the caller charges the new map as one of its size. The keys and their index are
     * shared, so no key is compared.
     *
     * @param context active context, polled for cancellation
     * @param values one value per entry, in the order of the keys
     * @return the new map, or the shared empty map if this one is empty
     * @throws NullPointerException if an argument or a value is {@code null}
     * @throws IllegalArgumentException if the number of values differs from the number of entries
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @NotNull
    public XiniMap withValues(@NotNull final ExecutionContext context, @NotNull final List<?> values) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(values, "values");
        final int size = this.keys.size();
        if (values.size() != size) {
            throw new IllegalArgumentException("a map of " + size + " entries cannot take " + values.size()
                    + " values");
        }
        if (size == 0) {
            return EMPTY;
        }
        context.checkpoint();
        return new XiniMap(this.keys, Elements.of(XiniList.copy(values, size, "values", context), context),
                this.index);
    }

    /**
     * Returns the map of this one and another: the keys of this map in their order, then the keys only the other has in
     * theirs; a key both have takes the value of the other.
     *
     * <p>The keys of both maps are ordered already, so one pass over them finds the keys they share, and the cost is
     * linear in the sizes of the two maps; it does not depend on how the hashes of the keys are distributed. The caller
     * charges that pass first, one step for each entry of both maps and each unit of a string key. The call charges
     * the entries of the result with {@link Charges#map(ExecutionContext, long, int)} once their number is known, and
     * builds nothing before that.
     *
     * @param context active context
     * @param maxLength configured map-length limit
     * @param other map whose values win
     * @return the merged map, this map if the other adds and changes nothing
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code maxLength} is invalid
     * @throws XiniTrap with {@code XINI3013} when the result would exceed {@code maxLength}
     * @throws de.splatgames.aether.nodes.runtime.AllocationLimitExceeded if allocation units are exhausted
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @NotNull
    public XiniMap merged(@NotNull final ExecutionContext context, final int maxLength, @NotNull final XiniMap other) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(other, "other");
        final int size = this.keys.size();
        final KeyIndex.Merge merge = KeyIndex.merge(KeyIndex.inOrder(this.index, size, context),
                KeyIndex.inOrder(other.index, other.keys.size(), context), context);
        final int total = size + merge.additions();
        Charges.map(context, total, maxLength);
        context.checkpoint();
        if (other.keys.isEmpty()) {
            return this;
        }
        final Object[] keyStore = Arrays.copyOf(this.keys.toArray(), total);
        final Object[] valueStore = Arrays.copyOf(this.values.toArray(), total);
        final int[] target = new int[merge.match().length];
        int next = size;
        for (int position = 0; position < target.length; position++) {
            Elements.poll(context, position);
            final int source = merge.match()[position];
            target[position] = source >= 0 ? source : next++;
            if (source < 0) {
                keyStore[target[position]] = other.keys.get(position);
            }
            valueStore[target[position]] = other.values.get(position);
        }
        final KeyIndex[] nodes = new KeyIndex[merge.sequence().length];
        for (int slot = 0; slot < nodes.length; slot++) {
            Elements.poll(context, slot);
            final KeyIndex node = merge.sequence()[slot];
            nodes[slot] = merge.added()[slot] ? node.at(target[node.position()]) : node;
        }
        return new XiniMap(Elements.of(keyStore, context), Elements.of(valueStore, context), KeyIndex.of(nodes));
    }

    /**
     * Reports whether a valid key is present.
     *
     * @param key valid key carrier
     * @return {@code true} when the map contains the key
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if {@code key} is not a supported key carrier
     */
    @Contract(pure = true)
    public boolean containsKey(@NotNull final Object key) {
        requireKey(Objects.requireNonNull(key, "key"));
        return KeyIndex.find(this.index, key) >= 0;
    }

    /**
     * Returns an insertion-ordered key by trusted Java-side index.
     *
     * @param index zero-based entry index
     * @return key carrier
     * @throws IndexOutOfBoundsException if {@code index} is outside the map
     */
    @NotNull
    @Contract(pure = true)
    public Object keyAt(final int index) {
        return this.keys.get(index);
    }

    /**
     * Returns an insertion-ordered value by trusted Java-side index.
     *
     * @param index zero-based entry index
     * @return value carrier
     * @throws IndexOutOfBoundsException if {@code index} is outside the map
     */
    @NotNull
    @Contract(pure = true)
    public Object valueAt(final int index) {
        return this.values.get(index);
    }

    /**
     * Returns a constant-time unmodifiable key view.
     *
     * @return keys in insertion order
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<Object> keys() {
        return this.keys;
    }

    /**
     * Returns a constant-time unmodifiable value view.
     *
     * @return values in insertion order
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<Object> values() {
        return this.values;
    }

    /**
     * Returns the saturated expanded node count.
     *
     * @return one plus key and value weights
     */
    @Contract(pure = true)
    public long weight() {
        // both sums count the composite itself, which is one node
        return Hashes.addWeight(this.keys.compositeWeight(), this.values.compositeWeight() - 1L);
    }

    /**
     * Returns the maximum carrier nesting depth.
     *
     * @return one plus the deepest key or value, or one for an empty map
     */
    @Contract(pure = true)
    public int depth() {
        return Math.max(this.keys.compositeDepth(), this.values.compositeDepth());
    }

    /**
     * Compares ordered entries without recursion.
     *
     * @param other value to compare
     * @return {@code true} for equal entries in equal insertion order
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final XiniMap that && this.hashCode() == that.hashCode()
                && this.keys.size() == that.keys.size() && Walk.javaEqual(this, that));
    }

    /**
     * Returns the order-sensitive structural hash in constant time.
     *
     * @return map hash
     */
    @Override
    public int hashCode() {
        final int ofKeys = Hashes.mix(0x2F96_B8D5, this.keys.structuralHash());
        return Hashes.finish(Hashes.mix(ofKeys, this.values.structuralHash()), this.keys.size());
    }

    /**
     * Returns a payload-free structural summary.
     *
     * @return the exact form {@code XiniMap[size=n]}
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniMap[size=" + this.keys.size() + ']';
    }

    /**
     * Validates a supported key carrier.
     *
     * @param key candidate key
     * @throws IllegalArgumentException if the key class or enum shape is unsupported
     */
    private static void requireKey(@NotNull final Object key) {
        if (key instanceof Long || key instanceof Boolean || key instanceof String) {
            return;
        }
        if (key instanceof final XiniVariant variant
                && variant.family() == XiniVariant.Family.ENUM && variant.arity() == 0) {
            return;
        }
        throw new IllegalArgumentException("unsupported map key carrier: " + key.getClass().getName());
    }

    /**
     * Builds a map from pairs whose keys may repeat.
     *
     * <p>Ordering the keys finds the repetitions as well. Its cost does not depend on how the hashes of the keys are
     * distributed, which a script can choose.
     *
     * @param keys exclusively owned keys in the order they were written
     * @param values exclusively owned values aligned with {@code keys}
     * @param context active context for cancellation polling, or {@code null} for trusted boundary data
     * @return the map
     * @throws IllegalArgumentException if a key is invalid
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @NotNull
    private static XiniMap build(@NotNull final Object[] keys, @NotNull final Object[] values,
                                 @Nullable final ExecutionContext context) {
        for (int position = 0; position < keys.length; position++) {
            Elements.poll(context, position);
            requireKey(keys[position]);
        }
        final KeyIndex[] sorted = KeyIndex.sorted(keys);
        int distinct = sorted.length;
        int first = 0;
        for (int next = 1; next < sorted.length; next++) {
            Elements.poll(context, next);
            if (sorted[first].hasKeyOf(sorted[next])) {
                // equal keys are ordered by position: the last value ends up at the position of the first key
                values[sorted[first].position()] = values[sorted[next].position()];
                keys[sorted[next].position()] = null;
                distinct--;
            } else {
                first = next;
            }
        }
        if (distinct == sorted.length) {
            return new XiniMap(Elements.of(keys, context), Elements.of(values, context), KeyIndex.of(sorted));
        }
        final Object[] distinctKeys = new Object[distinct];
        final Object[] firstValues = new Object[distinct];
        int target = 0;
        for (int position = 0; position < keys.length; position++) {
            Elements.poll(context, position);
            if (keys[position] != null) {
                distinctKeys[target] = keys[position];
                firstValues[target] = values[position];
                target++;
            }
        }
        return new XiniMap(Elements.of(distinctKeys, context), Elements.of(firstValues, context),
                KeyIndex.of(KeyIndex.sorted(distinctKeys)));
    }
}
