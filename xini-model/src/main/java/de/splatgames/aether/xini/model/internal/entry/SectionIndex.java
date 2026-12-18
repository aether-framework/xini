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

package de.splatgames.aether.xini.model.internal.entry;

import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Indexes explicit paths without materializing their implicit section prefixes.
 *
 * <p>Paths are sorted once, so every descendant of a prefix occupies one contiguous run. The immutable index answers
 * section membership with binary searches and derives children by walking only those runs. Instances are immutable and
 * thread-safe after construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SectionIndex {

    /**
     * Marks the absence of a declaration that proves section membership.
     */
    static final long WITNESS_NONE = -1L;
    /**
     * Marks a section-header reference in an encoded witness.
     */
    static final long HEADER_BIT = Long.MIN_VALUE;
    /**
     * Removes the witness-kind bit from an encoded reference.
     */
    static final long REFERENCE_MASK = Long.MAX_VALUE;

    /**
     * Distinct key paths in natural path order.
     */
    @NotNull
    private final List<Item> keys;
    /**
     * Distinct header paths in natural path order.
     */
    @NotNull
    private final List<Item> headers;

    /**
     * Stores sorted immutable path arrays.
     *
     * @param keys distinct key paths
     * @param headers distinct header paths
     */
    private SectionIndex(@NotNull final List<Item> keys, @NotNull final List<Item> headers) {
        this.keys = List.copyOf(keys);
        this.headers = List.copyOf(headers);
    }

    /**
     * Creates a confined builder sized for the caller's existing paths.
     *
     * @param expectedKeys expected number of distinct key paths
     * @param expectedHeaders expected number of section headers
     * @return a new builder
     * @throws IllegalArgumentException if an expected count is negative
     */
    @NotNull
    public static Builder builder(@Range(from = 0, to = Integer.MAX_VALUE) final int expectedKeys,
                           @Range(from = 0, to = Integer.MAX_VALUE) final int expectedHeaders) {
        if (expectedKeys < 0) {
            throw new IllegalArgumentException("expectedKeys must be nonnegative: " + expectedKeys);
        }
        if (expectedHeaders < 0) {
            throw new IllegalArgumentException("expectedHeaders must be nonnegative: " + expectedHeaders);
        }
        return new Builder(expectedKeys, expectedHeaders);
    }

    /**
     * Reports whether a path denotes a section through a header, descendant header or key below it.
     *
     * @param path path to test
     * @return {@code true} for the root and for prefixes witnessed by the indexed paths
     * @throws NullPointerException if {@code path} is {@code null}
     */
    public boolean isSection(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        if (path.isRoot()) {
            return true;
        }
        return this.headerWitness(path) >= 0 || this.keyWitness(path) >= 0;
    }

    /**
     * Returns one indexed declaration that proves a path is a section.
     *
     * <p>The high bit distinguishes a header reference, so an encoded header reference is negative. A key reference
     * has no marker and is nonnegative. The root and absent sections return {@link #WITNESS_NONE}; callers compare that
     * sentinel before testing {@link #HEADER_BIT} because the sentinel also has its high bit set.
     *
     * @param path path to inspect
     * @return {@link #WITNESS_NONE}, a nonnegative key reference, or a negative header reference
     * @throws NullPointerException if {@code path} is {@code null}
     */
    long witness(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        if (path.isRoot()) {
            return WITNESS_NONE;
        }
        final int header = this.headerWitness(path);
        if (header >= 0) {
            return HEADER_BIT | this.headers.get(header).reference();
        }
        final int key = this.keyWitness(path);
        return key < 0 ? WITNESS_NONE : this.keys.get(key).reference();
    }

    /**
     * Returns distinct existing sections exactly one segment below a parent.
     *
     * <p>Children follow the first source appearance of any header or key that makes them exist. The walk is linear in
     * the indexed paths below {@code parent}; it creates one candidate path per indexed declaration before returning
     * the distinct result paths.
     *
     * @param parent parent section
     * @return immutable child paths in first-appearance order
     * @throws NullPointerException if {@code parent} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<XiniPath> children(@NotNull final XiniPath parent) {
        Objects.requireNonNull(parent, "parent");
        final Map<XiniPath, Child> candidates = new LinkedHashMap<>();
        this.collectChildren(this.headers, parent, false, candidates);
        this.collectChildren(this.keys, parent, true, candidates);
        final List<Child> ordered = new ArrayList<>(candidates.values());
        ordered.sort(Comparator.comparingLong(Child::order).thenComparing(Child::path));
        final List<XiniPath> result = new ArrayList<>(ordered.size());
        for (final Child child : ordered) {
            result.add(child.path());
        }
        return List.copyOf(result);
    }

    /**
     * Finds the first header at or below one path.
     *
     * @param path possible section path
     * @return header index, or {@code -1}
     */
    private int headerWitness(@NotNull final XiniPath path) {
        final int index = lowerBound(this.headers, path);
        return index < this.headers.size() && this.headers.get(index).path().startsWith(path) ? index : -1;
    }

    /**
     * Finds the first key strictly below one path.
     *
     * @param path possible section path
     * @return key index, or {@code -1}
     */
    private int keyWitness(@NotNull final XiniPath path) {
        int index = lowerBound(this.keys, path);
        if (index < this.keys.size() && this.keys.get(index).path().equals(path)) {
            index++;
        }
        return index < this.keys.size() && this.keys.get(index).path().startsWith(path) ? index : -1;
    }

    /**
     * Collects minimum-order evidence for each immediate child in one sorted run.
     *
     * @param items sorted headers or keys
     * @param parent requested parent
     * @param keys whether exact child paths are values rather than sections
     * @param candidates mutable child lookup
     */
    private void collectChildren(@NotNull final List<Item> items, @NotNull final XiniPath parent,
                                 final boolean keys, @NotNull final Map<XiniPath, Child> candidates) {
        int index = lowerBound(items, parent);
        while (index < items.size()) {
            final Item item = items.get(index);
            if (!item.path().startsWith(parent)) {
                break;
            }
            final int minimumLength = parent.length() + (keys ? 2 : 1);
            if (item.path().length() >= minimumLength) {
                final XiniPath child = parent.child(item.path().segments().get(parent.length()));
                final Child old = candidates.get(child);
                if (old == null || item.order() < old.order()) {
                    candidates.put(child, new Child(child, item.order()));
                }
            }
            index++;
        }
    }

    /**
     * Finds the first sorted item whose path is not less than the target.
     *
     * @param items sorted indexed items
     * @param target lower-bound target
     * @return insertion index in {@code [0, items.size()]}
     */
    private static int lowerBound(@NotNull final List<Item> items, @NotNull final XiniPath target) {
        int low = 0;
        int high = items.size();
        while (low < high) {
            final int middle = (low + high) >>> 1;
            if (items.get(middle).path().compareTo(target) < 0) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    /**
     * Accumulates distinct paths before one deterministic sort.
     *
     * <p>The first key call wins. Repeated headers retain their earliest order and corresponding reference. Instances
     * are confined to the constructing thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Keys by structural path; iteration order is never exposed.
         */
        @NotNull
        private final Map<XiniPath, Item> keys;
        /**
         * Headers by structural path; iteration order is never exposed.
         */
        @NotNull
        private final Map<XiniPath, Item> headers;

        /**
         * Creates maps with bounded capacities derived from existing collections.
         *
         * @param expectedKeys expected distinct keys
         * @param expectedHeaders expected distinct headers
         */
        private Builder(final int expectedKeys, final int expectedHeaders) {
            this.keys = new LinkedHashMap<>(capacity(expectedKeys));
            this.headers = new LinkedHashMap<>(capacity(expectedHeaders));
        }

        /**
         * Adds one distinct key path, retaining the first call for repetitions.
         *
         * @param path normalized non-root key path
         * @param order unsigned source appearance rank
         * @param reference nonnegative caller-owned declaration reference
         * @return this builder
         * @throws NullPointerException if {@code path} is {@code null}
         * @throws IllegalArgumentException if {@code path} is root, {@code order} or {@code reference} is negative
         */
        @NotNull
        public Builder key(@NotNull final XiniPath path, final long order,
                    @Range(from = 0, to = Integer.MAX_VALUE) final int reference) {
            validate(path, order, reference);
            this.keys.putIfAbsent(path, new Item(path, order, reference));
            return this;
        }

        /**
         * Adds a section header, retaining the earliest appearance for repetitions.
         *
         * @param path normalized non-root section path
         * @param order unsigned source appearance rank
         * @param reference nonnegative caller-owned declaration reference
         * @return this builder
         * @throws NullPointerException if {@code path} is {@code null}
         * @throws IllegalArgumentException if {@code path} is root, {@code order} or {@code reference} is negative
         */
        @NotNull
        public Builder header(@NotNull final XiniPath path, final long order,
                       @Range(from = 0, to = Integer.MAX_VALUE) final int reference) {
            validate(path, order, reference);
            final Item old = this.headers.get(path);
            if (old == null || order < old.order()) {
                this.headers.put(path, new Item(path, order, reference));
            }
            return this;
        }

        /**
         * Sorts accumulated paths and creates an immutable index.
         *
         * @return a new immutable index
         */
        @NotNull
        public SectionIndex build() {
            final List<Item> sortedKeys = new ArrayList<>(this.keys.values());
            final List<Item> sortedHeaders = new ArrayList<>(this.headers.values());
            sortedKeys.sort(Comparator.comparing(Item::path));
            sortedHeaders.sort(Comparator.comparing(Item::path));
            return new SectionIndex(sortedKeys, sortedHeaders);
        }

        /**
         * Checks one path occurrence before retaining it.
         *
         * @param path normalized path
         * @param order appearance rank
         * @param reference declaration reference
         * @throws NullPointerException if {@code path} is {@code null}
         * @throws IllegalArgumentException if {@code path} is root or either number is negative
         */
        private static void validate(@NotNull final XiniPath path, final long order, final int reference) {
            Objects.requireNonNull(path, "path");
            if (path.isRoot()) {
                throw new IllegalArgumentException("an indexed declaration requires a non-root path");
            }
            if (order < 0) {
                throw new IllegalArgumentException("order must be nonnegative: " + order);
            }
            if (reference < 0) {
                throw new IllegalArgumentException("reference must be nonnegative: " + reference);
            }
        }

        /**
         * Derives a safe initial map capacity without allowing hostile over-allocation.
         *
         * @param expected expected element count
         * @return bounded initial capacity
         */
        private static int capacity(final int expected) {
            return Math.min(expected, 1_048_576);
        }
    }

    /**
     * Stores one explicit path and its caller-owned evidence reference.
     *
     * @param path explicit normalized path
     * @param order appearance rank
     * @param reference declaration reference
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Item(@NotNull XiniPath path, long order,
                        @Range(from = 0, to = Integer.MAX_VALUE) int reference) {
    }

    /**
     * Stores one immediate child and its earliest evidence order.
     *
     * @param path immediate child path
     * @param order earliest appearance rank
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Child(@NotNull XiniPath path, long order) {
    }
}
