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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.AbstractList;
import java.util.Arrays;
import java.util.Objects;
import java.util.RandomAccess;

/**
 * Stores the parts of a composite carrier so that a changed copy shares everything but one path with its original.
 *
 * <p>The parts sit in a tree whose nodes have up to 32 slots. All leaves are equally deep, and every node except the
 * last one of its level is full, so the shape follows from the size alone. Every node caches the weight, the depth and
 * the hash of the parts below it. A change copies the nodes between the root and one leaf and computes these three
 * again from their slots: they are never adjusted by a difference, because a weight that has reached its upper bound
 * and the maximum behind a depth cannot be subtracted from. Because the shape depends on the size only, two storages
 * with equal parts have equal hashes, however they were built.
 *
 * <p>A storage of at most 32 parts is a single node. One of 1,048,576 parts has four levels, so a change copies at most
 * four arrays of 32 references. The recursion below is as deep as the tree, which is at most seven levels.
 *
 * <p>The storage is the unmodifiable list view the carriers hand out.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Elements extends AbstractList<Object> implements RandomAccess {

    /**
     * Number of index bits one level of the tree consumes.
     */
    private static final int BITS = 5;

    /**
     * Largest number of slots of a node.
     */
    private static final int WIDTH = 1 << BITS;

    /**
     * Mask that selects the slot within a node.
     */
    private static final int SLOT_MASK = WIDTH - 1;

    /**
     * Mask of the part index between two cancellation polls.
     */
    private static final int POLL_MASK = 4_096 - 1;

    /**
     * Root of the tree, which is a leaf for at most 32 parts.
     */
    @NotNull
    private final Node root;

    /**
     * Number of parts.
     */
    private final int size;

    /**
     * Number of index bits below the root's slots, zero when the root is a leaf.
     */
    private final int shift;

    /**
     * Creates the view of a tree.
     *
     * @param root root of the tree
     * @param size number of parts
     * @param shift number of index bits below the root's slots
     */
    private Elements(@NotNull final Node root, final int size, final int shift) {
        this.root = root;
        this.size = size;
        this.shift = shift;
    }

    /**
     * Adopts parts and builds the tree bottom-up.
     *
     * @param owned exclusively owned array without {@code null}, which the storage may keep
     * @param context active context for cancellation polling, or {@code null} for trusted boundary data
     * @return the storage
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @NotNull
    static Elements of(@NotNull final Object[] owned, @Nullable final ExecutionContext context) {
        Object[] slots = owned;
        boolean leaf = true;
        int shift = 0;
        while (slots.length > WIDTH) {
            // the unsigned shift keeps the sum correct when it passes the largest int
            final Object[] parents = new Object[(slots.length + WIDTH - 1) >>> BITS];
            for (int parent = 0; parent < parents.length; parent++) {
                final int from = parent << BITS;
                poll(context, from);
                final int count = Math.min(WIDTH, slots.length - from);
                parents[parent] = new Node(Arrays.copyOfRange(slots, from, from + count), leaf);
            }
            slots = parents;
            leaf = false;
            shift += BITS;
        }
        return new Elements(new Node(slots, leaf), owned.length, shift);
    }

    /**
     * Returns a storage in which one part is replaced.
     *
     * @param index zero-based index of the part
     * @param value new part
     * @return the changed copy
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is outside the storage
     */
    @NotNull
    Elements with(final int index, @NotNull final Object value) {
        Objects.requireNonNull(value, "value");
        Objects.checkIndex(index, this.size);
        return new Elements(store(this.root, this.shift, index, value), this.size, this.shift);
    }

    /**
     * Returns a storage with one more part at the end.
     *
     * @param value new last part
     * @return the longer copy
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    Elements plus(@NotNull final Object value) {
        Objects.requireNonNull(value, "value");
        if (this.size == 1L << (this.shift + BITS)) {
            final Node taller = new Node(new Object[]{this.root}, false);
            final int tallerShift = this.shift + BITS;
            return new Elements(store(taller, tallerShift, this.size, value), this.size + 1, tallerShift);
        }
        return new Elements(store(this.root, this.shift, this.size, value), this.size + 1, this.shift);
    }

    /**
     * Returns a storage with one part inserted at an index, or with the part at an index removed.
     *
     * <p>The leaves in front of the leaf that holds the index are shared, and so is every inner node above shared,
     * full leaves only. The parts from the start of that leaf on are copied once, and the nodes above them are built
     * anew. The result has the shape {@link #of(Object[], ExecutionContext)} gives the same parts, so its hash and its
     * equality do not depend on how it was made.
     *
     * @param index zero-based index: of the new part, from zero to the size, or of the removed part
     * @param inserted new part, or {@code null} to remove the part at the index
     * @param context active context for cancellation polling, or {@code null} for trusted data
     * @return the changed copy
     * @throws IndexOutOfBoundsException if {@code index} lies outside the allowed range
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @NotNull
    Elements spliced(final int index, @Nullable final Object inserted, @Nullable final ExecutionContext context) {
        Objects.checkIndex(index, inserted == null ? this.size : this.size + 1);
        final int length = inserted == null ? this.size - 1 : this.size + 1;
        final int start = index & ~SLOT_MASK;
        final Object[] tail = new Object[length - start];
        int target = 0;
        for (int source = start; source < this.size; source++) {
            poll(context, target);
            if (source == index) {
                if (inserted == null) {
                    continue;
                }
                tail[target++] = inserted;
            }
            tail[target++] = this.get(source);
        }
        if (index == this.size) {
            tail[target] = inserted;
        }
        // items of one level: a prefix shared with this tree, followed by the fresh ones
        Object[] fresh = tail;
        int shared = start;
        int level = 0;
        while (shared + fresh.length > WIDTH) {
            final int parentsShared = shared >>> BITS;
            final int first = parentsShared << BITS;
            final int total = shared + fresh.length;
            // the unsigned shift keeps the sum correct when it passes the largest int
            final Object[] parents = new Object[(total - first + WIDTH - 1) >>> BITS];
            for (int parent = 0; parent < parents.length; parent++) {
                final int from = first + (parent << BITS);
                final Object[] slots = new Object[Math.min(WIDTH, total - from)];
                for (int slot = 0; slot < slots.length; slot++) {
                    final int item = from + slot;
                    slots[slot] = item < shared ? this.item(level, item) : fresh[item - shared];
                }
                parents[parent] = new Node(slots, level == 0);
            }
            fresh = parents;
            shared = parentsShared;
            level++;
        }
        final Object[] slots = new Object[shared + fresh.length];
        for (int item = 0; item < shared; item++) {
            slots[item] = this.item(level, item);
        }
        System.arraycopy(fresh, 0, slots, shared, fresh.length);
        return new Elements(new Node(slots, level == 0), length, level * BITS);
    }

    /**
     * Returns one part.
     *
     * @param index zero-based index
     * @return the stored carrier
     * @throws IndexOutOfBoundsException if {@code index} is outside the storage
     */
    @NotNull
    @Override
    public Object get(final int index) {
        Objects.checkIndex(index, this.size);
        Object[] slots = this.root.slots;
        for (int level = this.shift; level > 0; level -= BITS) {
            slots = ((Node) slots[index >>> level & SLOT_MASK]).slots;
        }
        return slots[index & SLOT_MASK];
    }

    /**
     * Returns the number of parts.
     *
     * @return the size
     */
    @Override
    public int size() {
        return this.size;
    }

    /**
     * Returns the weight of a composite that consists of these parts.
     *
     * @return one plus the weights of all parts, saturated at {@link Long#MAX_VALUE}
     */
    long compositeWeight() {
        return Hashes.addWeight(1L, this.root.weight);
    }

    /**
     * Returns the depth of a composite that consists of these parts.
     *
     * @return one plus the depth of the deepest part, saturated at {@link Integer#MAX_VALUE}
     */
    int compositeDepth() {
        return this.root.depth == Integer.MAX_VALUE ? Integer.MAX_VALUE : this.root.depth + 1;
    }

    /**
     * Returns the cached hash over the parts in their order.
     *
     * @return the hash, which does not contain the size and is unrelated to {@link #hashCode()} of the list view
     */
    int structuralHash() {
        return this.root.hash;
    }

    /**
     * Polls cancellation at a fixed interval of a walk over parts.
     *
     * @param context active context, or {@code null} for trusted boundary data
     * @param index current zero-based index
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    static void poll(@Nullable final ExecutionContext context, final int index) {
        if (context != null && (index & POLL_MASK) == 0) {
            context.checkpoint();
        }
    }

    /**
     * Returns an item of one level of the tree: a part at level zero, a leaf at level one, and so on.
     *
     * @param level level of the item, at most the level of the root
     * @param index zero-based index of the item within its level
     * @return the part or the node
     */
    @NotNull
    private Object item(final int level, final int index) {
        Object current = this.root;
        for (int above = this.shift / BITS + 1; above > level; above--) {
            current = ((Node) current).slots[index >>> (BITS * (above - 1 - level)) & SLOT_MASK];
        }
        return current;
    }

    /**
     * Copies the path to one leaf slot and stores a part there.
     *
     * <p>The slot may be the first free one of a node, in which case the copy is one slot longer than the original.
     *
     * @param node node to copy, or {@code null} when the path leaves the existing tree
     * @param level number of index bits below the slots of the node
     * @param index index of the part, at most the number of parts below the node
     * @param value part to store
     * @return the copied node
     */
    @NotNull
    private static Node store(@Nullable final Node node, final int level, final int index,
                              @NotNull final Object value) {
        final int slot = index >>> level & SLOT_MASK;
        final Object[] slots = node == null
                ? new Object[1] : Arrays.copyOf(node.slots, Math.max(node.slots.length, slot + 1));
        slots[slot] = level == 0 ? value : store((Node) slots[slot], level - BITS, index, value);
        return new Node(slots, level == 0);
    }

    /**
     * Holds up to 32 parts or child nodes and what is known about everything below them.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Node {

        /**
         * Parts of a leaf, or child nodes of an inner node.
         */
        @NotNull
        private final Object[] slots;

        /**
         * Saturated sum of the weights of all parts below the node.
         */
        private final long weight;

        /**
         * Largest depth of a part below the node, zero without parts.
         */
        private final int depth;

        /**
         * Hash over the slots in their order.
         */
        private final int hash;

        /**
         * Adopts slots and computes the metadata from them.
         *
         * @param slots exclusively owned slots
         * @param leaf whether the slots hold parts rather than nodes
         */
        private Node(@NotNull final Object[] slots, final boolean leaf) {
            this.slots = slots;
            long accumulatedWeight = 0L;
            int maximumDepth = 0;
            int accumulatedHash = 0x5B1D_94E7;
            for (final Object slot : slots) {
                if (leaf) {
                    accumulatedWeight = Hashes.addWeight(accumulatedWeight, Values.weight(slot));
                    maximumDepth = Math.max(maximumDepth, Values.depth(slot));
                    accumulatedHash = Hashes.mix(accumulatedHash, Hashes.value(slot));
                } else {
                    final Node child = (Node) slot;
                    accumulatedWeight = Hashes.addWeight(accumulatedWeight, child.weight);
                    maximumDepth = Math.max(maximumDepth, child.depth);
                    accumulatedHash = Hashes.mix(accumulatedHash, child.hash);
                }
            }
            this.weight = accumulatedWeight;
            this.depth = maximumDepth;
            this.hash = accumulatedHash;
        }
    }
}
