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

import java.util.Arrays;
import java.util.Objects;

/**
 * Finds the position of a key in a map, as a node of an immutable height-balanced search tree.
 *
 * <p>The tree is ordered by the hash of the keys and, between keys of equal hash, by the keys themselves. The order is
 * total, so keys a script chose for their equal hashes cost what other keys cost: a tree of {@code n} keys is at most
 * {@code 1.45 * log2(n + 2)} nodes high, 29 for 1,048,576 keys, whatever the keys are and in whatever order they
 * arrive. A lookup compares one key per level. Two long strings of equal hash are compared unit by unit; the units of
 * all keys have been charged when the strings were built, so the work of a lookup stays below that charge times the
 * height.
 *
 * <p>An empty tree is {@code null}. A new key copies the nodes on its path and shares the others; the recursion is as
 * deep as the tree is high.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class KeyIndex {

    /**
     * Key of this node.
     */
    @NotNull
    private final Object key;

    /**
     * Position of the key in insertion order.
     */
    private final int position;

    /**
     * Tree of the smaller keys.
     */
    @Nullable
    private final KeyIndex left;

    /**
     * Tree of the larger keys.
     */
    @Nullable
    private final KeyIndex right;

    /**
     * Number of nodes on the longest path from this node down.
     */
    private final int height;

    /**
     * Creates a node over two trees.
     *
     * @param key key of the node
     * @param position position of the key in insertion order
     * @param left tree of the smaller keys
     * @param right tree of the larger keys
     */
    private KeyIndex(@NotNull final Object key, final int position, @Nullable final KeyIndex left,
                     @Nullable final KeyIndex right) {
        this.key = key;
        this.position = position;
        this.left = left;
        this.right = right;
        this.height = Math.max(height(left), height(right)) + 1;
    }

    /**
     * Orders keys without building a tree yet.
     *
     * @param keys valid keys, whose indexes become their positions
     * @return one childless node per key, in tree order; equal keys are neighbours in the order of their positions
     */
    @NotNull
    static KeyIndex[] sorted(@NotNull final Object[] keys) {
        final KeyIndex[] nodes = new KeyIndex[keys.length];
        for (int position = 0; position < keys.length; position++) {
            nodes[position] = new KeyIndex(keys[position], position, null, null);
        }
        // the sort is stable, which keeps equal keys in the order of their positions
        Arrays.sort(nodes, (first, second) -> compare(first.key, second.key));
        return nodes;
    }

    /**
     * Builds the tree of ordered, distinct keys.
     *
     * @param sorted result of {@link #sorted(Object[])} without equal keys
     * @return the root, or {@code null} without keys
     */
    @Nullable
    static KeyIndex of(@NotNull final KeyIndex[] sorted) {
        return of(sorted, 0, sorted.length);
    }

    /**
     * Returns the position of a key.
     *
     * @param root root of the tree
     * @param key valid key
     * @return the position, or {@code -1} if the key is absent
     */
    static int find(@Nullable final KeyIndex root, @NotNull final Object key) {
        KeyIndex node = root;
        while (node != null) {
            final int order = compare(key, node.key);
            if (order == 0) {
                return node.position;
            }
            node = order < 0 ? node.left : node.right;
        }
        return -1;
    }

    /**
     * Returns a tree with one more key.
     *
     * @param root root of the tree
     * @param key valid key the tree does not contain
     * @param position position of the key in insertion order
     * @return the root of the larger tree
     */
    @NotNull
    static KeyIndex plus(@Nullable final KeyIndex root, @NotNull final Object key, final int position) {
        if (root == null) {
            return new KeyIndex(key, position, null, null);
        }
        return compare(key, root.key) < 0
                ? balanced(root, plus(root.left, key, position), root.right)
                : balanced(root, root.left, plus(root.right, key, position));
    }

    /**
     * Returns a tree without the key at one position, whose later keys move one position forward.
     *
     * <p>The nodes are visited in key order without comparing keys, and the remaining ones are rebuilt balanced around
     * the middle, so the work is linear in the size of the tree.
     *
     * @param root root of the tree, which holds the position
     * @param position position of the key to drop
     * @param size number of keys in the tree
     * @param context active context for cancellation polling, or {@code null} for trusted data
     * @return the root of the smaller tree, or {@code null} if no key remains
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @Nullable
    static KeyIndex without(@Nullable final KeyIndex root, final int position, final int size,
                            @Nullable final ExecutionContext context) {
        final KeyIndex[] remaining = new KeyIndex[size - 1];
        final KeyIndex[] path = new KeyIndex[height(root)];
        int depth = 0;
        int target = 0;
        int visited = 0;
        KeyIndex node = root;
        while (node != null || depth > 0) {
            while (node != null) {
                path[depth++] = node;
                node = node.left;
            }
            final KeyIndex next = path[--depth];
            Elements.poll(context, visited++);
            if (next.position != position) {
                remaining[target++] = new KeyIndex(next.key,
                        next.position > position ? next.position - 1 : next.position, null, null);
            }
            node = next.right;
        }
        return of(remaining);
    }

    /**
     * Lists the keys of a tree in key order without comparing any.
     *
     * @param root root of the tree
     * @param size number of keys in the tree
     * @param context active context for cancellation polling, or {@code null} for trusted data
     * @return one childless node per key, in tree order
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @NotNull
    static KeyIndex[] inOrder(@Nullable final KeyIndex root, final int size, @Nullable final ExecutionContext context) {
        final KeyIndex[] nodes = new KeyIndex[size];
        final KeyIndex[] path = new KeyIndex[height(root)];
        int depth = 0;
        int target = 0;
        KeyIndex node = root;
        while (node != null || depth > 0) {
            while (node != null) {
                path[depth++] = node;
                node = node.left;
            }
            final KeyIndex next = path[--depth];
            Elements.poll(context, target);
            nodes[target++] = new KeyIndex(next.key, next.position, null, null);
            node = next.right;
        }
        return nodes;
    }

    /**
     * Merges the ordered keys of two maps in one pass.
     *
     * <p>Every key is compared at most once for each key of the other list that it passes, so the work is linear in
     * the number of keys, and the comparison of two keys of equal hash reads at most the shorter of them.
     *
     * @param ones ordered nodes of the first map, from {@link #inOrder(KeyIndex, int, ExecutionContext)}
     * @param twos ordered nodes of the second map
     * @param context active context for cancellation polling, or {@code null} for trusted data
     * @return the keys of both in key order, the first map's node for a key both have
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @NotNull
    static Merge merge(@NotNull final KeyIndex[] ones, @NotNull final KeyIndex[] twos,
                       @Nullable final ExecutionContext context) {
        final KeyIndex[] sequence = new KeyIndex[ones.length + twos.length];
        final boolean[] added = new boolean[sequence.length];
        final int[] match = new int[twos.length];
        int first = 0;
        int second = 0;
        int count = 0;
        while (first < ones.length || second < twos.length) {
            Elements.poll(context, count);
            final int order = first == ones.length ? 1 : second == twos.length ? -1
                    : compare(ones[first].key, twos[second].key);
            if (order < 0) {
                sequence[count++] = ones[first++];
            } else if (order == 0) {
                match[twos[second].position] = ones[first].position;
                sequence[count++] = ones[first++];
                second++;
            } else {
                match[twos[second].position] = -1;
                added[count] = true;
                sequence[count++] = twos[second++];
            }
        }
        return new Merge(Arrays.copyOf(sequence, count), Arrays.copyOf(added, count), match);
    }

    /**
     * Creates a childless node with another position.
     *
     * @param newPosition position of the key in insertion order
     * @return the node
     */
    @NotNull
    KeyIndex at(final int newPosition) {
        return new KeyIndex(this.key, newPosition, null, null);
    }

    /**
     * Keys of two maps in one order.
     *
     * @param sequence the keys in key order, the node of the first map for a key both have
     * @param added whether the node at the same index of {@code sequence} belongs to the second map alone
     * @param match for each position of the second map the position of its key in the first, or {@code -1}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Merge(@NotNull KeyIndex[] sequence, @NotNull boolean[] added, @NotNull int[] match) {

        /**
         * Counts the keys only the second map has.
         *
         * @return number of keys that are new
         */
        int additions() {
            int count = 0;
            for (final int source : this.match) {
                count += source < 0 ? 1 : 0;
            }
            return count;
        }
    }

    /**
     * Returns the height of a tree.
     *
     * @param root root of the tree
     * @return number of nodes on the longest path, zero for an empty tree
     */
    static int height(@Nullable final KeyIndex root) {
        return root == null ? 0 : root.height;
    }

    /**
     * Reports whether two nodes hold equal keys.
     *
     * @param other node to compare with
     * @return whether the keys are equal
     */
    boolean hasKeyOf(@NotNull final KeyIndex other) {
        return compare(this.key, other.key) == 0;
    }

    /**
     * Returns the position of the key of this node.
     *
     * @return position in insertion order
     */
    int position() {
        return this.position;
    }

    /**
     * Builds the tree of a range of ordered keys around its middle.
     *
     * @param sorted ordered childless nodes
     * @param from first index of the range
     * @param to index after the range
     * @return the root, or {@code null} for an empty range
     */
    @Nullable
    private static KeyIndex of(@NotNull final KeyIndex[] sorted, final int from, final int to) {
        if (from == to) {
            return null;
        }
        final int middle = (from + to) >>> 1;
        final KeyIndex node = sorted[middle];
        return to - from == 1 ? node : node.over(of(sorted, from, middle), of(sorted, middle + 1, to));
    }

    /**
     * Puts the key of a node over two trees whose heights differ by at most two and restores the balance.
     *
     * @param node node whose key lies between the two trees
     * @param left tree of the smaller keys
     * @param right tree of the larger keys
     * @return a tree whose subtrees differ in height by at most one
     */
    @NotNull
    private static KeyIndex balanced(@NotNull final KeyIndex node, @Nullable final KeyIndex left,
                                     @Nullable final KeyIndex right) {
        if (left != null && left.height > height(right) + 1) {
            final KeyIndex inner = left.right;
            if (inner == null || height(left.left) >= inner.height) {
                return left.over(left.left, node.over(inner, right));
            }
            return inner.over(left.over(left.left, inner.left), node.over(inner.right, right));
        }
        if (right != null && right.height > height(left) + 1) {
            final KeyIndex inner = right.left;
            if (inner == null || height(right.right) >= inner.height) {
                return right.over(node.over(left, inner), right.right);
            }
            return inner.over(node.over(left, inner.left), right.over(inner.right, right.right));
        }
        return node.over(left, right);
    }

    /**
     * Returns a node with the key of this one over two other trees.
     *
     * @param smaller tree of the smaller keys
     * @param larger tree of the larger keys
     * @return the new node
     */
    @NotNull
    private KeyIndex over(@Nullable final KeyIndex smaller, @Nullable final KeyIndex larger) {
        return new KeyIndex(this.key, this.position, smaller, larger);
    }

    /**
     * Orders two valid keys by hash, then by content.
     *
     * @param first first key
     * @param second second key
     * @return a negative number, zero or a positive number; zero exactly for equal keys
     */
    @SuppressWarnings("ReferenceEquality")
    private static int compare(@NotNull final Object first, @NotNull final Object second) {
        if (first == second) {
            return 0;
        }
        final int byHash = Integer.compare(first.hashCode(), second.hashCode());
        if (byHash != 0) {
            return byHash;
        }
        if (first instanceof final String left && second instanceof final String right) {
            return left.compareTo(right);
        }
        if (first instanceof final Long left && second instanceof final Long right) {
            return left.compareTo(right);
        }
        if (first instanceof final Boolean left && second instanceof final Boolean right) {
            return left.compareTo(right);
        }
        if (first instanceof final XiniVariant left && second instanceof final XiniVariant right) {
            return compareVariants(left, right);
        }
        // keys of one map have one type in a script; only Java callers can mix them
        return first.getClass().getName().compareTo(second.getClass().getName());
    }

    /**
     * Orders two fieldless enum variants of equal hash.
     *
     * <p>Declared types are equal exactly when their names are.
     *
     * @param first first variant
     * @param second second variant
     * @return a negative number, zero or a positive number; zero exactly for equal variants
     */
    private static int compareVariants(@NotNull final XiniVariant first, @NotNull final XiniVariant second) {
        final int byTag = Integer.compare(first.tag(), second.tag());
        if (byTag != 0) {
            return byTag;
        }
        final int byName = first.name().compareTo(second.name());
        return byName != 0 ? byName : declaredName(first).compareTo(declaredName(second));
    }

    /**
     * Returns the name of the declared type of an enum variant.
     *
     * @param variant enum variant
     * @return the type name
     */
    @NotNull
    private static String declaredName(@NotNull final XiniVariant variant) {
        return Objects.requireNonNull(variant.type(), "variant.type").name();
    }
}
