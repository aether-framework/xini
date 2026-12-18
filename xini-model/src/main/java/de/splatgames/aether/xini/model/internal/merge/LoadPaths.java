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

package de.splatgames.aether.xini.model.internal.merge;

import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Indexes admitted load paths, defining ranks, public prefix facts, section seals, and file visibility.
 *
 * <p>Rank arrays are stored ascending and returned by defensive copy. A compact segment trie answers proper-prefix and
 * subtree questions without materializing every {@link XiniPath} prefix. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LoadPaths {

    /**
     * Maximum sibling names retained for spelling help.
     */
    private static final int MAX_SIBLINGS = 64;

    /**
     * Distinct paths in snapshot order.
     */
    @NotNull
    private final List<XiniPath> paths;
    /**
     * Ascending defining ranks by path.
     */
    @NotNull
    private final Map<XiniPath, int[]> ranks;
    /**
     * Whether the union key limit omitted a path.
     */
    private final boolean truncated;
    /**
     * Number of ranked documents represented by this index.
     */
    private final int rankCount;
    /**
     * Stable seal facts used for structural identity.
     */
    @NotNull
    private final List<SealFact> seals;
    /**
     * Stable public definition facts used for structural identity.
     */
    @NotNull
    private final List<DefinitionFact> definitions;
    /**
     * Sparse visibility bit sets indexed by viewer rank; a missing row sees no other file.
     */
    @NotNull
    private final long[][] visibility;
    /**
     * Prefix and sibling search trie derived from stable facts.
     */
    @NotNull
    private final Node root;
    /**
     * Cached structural hash.
     */
    private final int hash;

    /**
     * Copies one path index without load-wide prefix metadata.
     *
     * @param paths paths in snapshot order
     * @param ranks ascending defining ranks by path
     * @param truncated union-limit flag
     * @throws NullPointerException if a reference or contained value is {@code null}
     * @throws IllegalArgumentException if a rank is negative or rank arrays are not strictly ascending
     */
    public LoadPaths(@NotNull final List<XiniPath> paths, @NotNull final Map<XiniPath, int[]> ranks,
              final boolean truncated) {
        this(paths, ranks, truncated, inferredRankCount(paths, ranks), List.of(), List.of(), null);
    }

    /**
     * Copies and validates one complete load-wide index.
     *
     * @param paths paths in snapshot order
     * @param ranks ascending defining ranks by path
     * @param truncated union-limit flag
     * @param rankCount document rank count
     * @param seals section seal facts
     * @param definitions public definition facts
     * @param visibility visibility bit sets, or {@code null} for identity-only visibility
     * @throws NullPointerException if a required argument, element or visibility row is {@code null}
     * @throws IllegalArgumentException if a rank, rank array or visibility shape is invalid
     */
    private LoadPaths(@NotNull final List<XiniPath> paths, @NotNull final Map<XiniPath, int[]> ranks,
                      final boolean truncated, final int rankCount, @NotNull final List<SealFact> seals,
                      @NotNull final List<DefinitionFact> definitions,
                      @Nullable final long[][] visibility) {
        if (rankCount < 0) {
            throw new IllegalArgumentException("rankCount must be non-negative: " + rankCount);
        }
        this.paths = List.copyOf(Objects.requireNonNull(paths, "paths"));
        Objects.requireNonNull(ranks, "ranks");
        final Map<XiniPath, int[]> copied = new HashMap<>();
        for (final XiniPath path : this.paths) {
            final XiniPath checkedPath = Objects.requireNonNull(path, "paths element");
            final int[] values = Objects.requireNonNull(ranks.get(checkedPath), "ranks for admitted path");
            int previous = -1;
            for (final int rank : values) {
                if (rank < 0 || rank <= previous || rank >= rankCount) {
                    throw new IllegalArgumentException("ranks must be ascending and inside the document range");
                }
                previous = rank;
            }
            copied.put(checkedPath, Arrays.copyOf(values, values.length));
        }
        this.ranks = Map.copyOf(copied);
        this.truncated = truncated;
        this.rankCount = rankCount;
        this.seals = List.copyOf(Objects.requireNonNull(seals, "seals"));
        this.definitions = List.copyOf(Objects.requireNonNull(definitions, "definitions"));
        this.visibility = copyVisibility(visibility, rankCount);
        this.root = new Node();
        for (final SealFact fact : this.seals) {
            this.checkRank(fact.rank());
            node(this.root, fact.path()).seals.add(fact);
        }
        for (final DefinitionFact fact : this.definitions) {
            this.checkRank(fact.rank());
            Node current = this.root;
            current.record(fact.rank(), fact.value());
            for (final String segment : fact.path().segments()) {
                current = current.children.computeIfAbsent(segment, ignored -> new Node());
                current.record(fact.rank(), fact.value());
            }
        }
        int computed = Boolean.hashCode(this.truncated);
        computed = 31 * computed + this.rankCount;
        for (final XiniPath path : this.paths) {
            computed = 31 * computed + path.hashCode();
            computed = 31 * computed + Arrays.hashCode(this.ranks.get(path));
        }
        computed = 31 * computed + this.seals.hashCode();
        computed = 31 * computed + this.definitions.hashCode();
        computed = 31 * computed + Arrays.deepHashCode(this.visibility);
        this.hash = computed;
    }

    /**
     * Creates a builder for load-wide metadata over an already collected path index.
     *
     * @param paths paths in snapshot order
     * @param ranks ascending defining ranks by path
     * @param truncated union-limit flag
     * @param rankCount document count
     * @return mutable package-private builder
     */
    @NotNull
    static Builder builder(@NotNull final List<XiniPath> paths, @NotNull final Map<XiniPath, int[]> ranks,
                           final boolean truncated, final int rankCount) {
        return new Builder(paths, ranks, truncated, rankCount);
    }

    /**
     * Returns distinct paths in snapshot order.
     *
     * @return immutable ordered paths
     */
    @NotNull
    @Unmodifiable
    List<XiniPath> paths() {
        return this.paths;
    }

    /**
     * Returns ascending ranks of documents that define one admitted path.
     *
     * @param path queried path
     * @return fresh rank array, empty when the path was not admitted
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    int[] ranks(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        final int[] values = this.ranks.get(path);
        return values == null ? new int[0] : Arrays.copyOf(values, values.length);
    }

    /**
     * Returns the shortest proper prefix sealed by a lower-ranked file.
     *
     * @param path queried path
     * @param rank defining file rank
     * @return the lowest-rank declaration at the shortest sealed prefix, or {@code null}
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code rank} is outside the document range
     */
    @Nullable
    public SectionDeclaration sealAbove(@NotNull final XiniPath path, final int rank) {
        Objects.requireNonNull(path, "path");
        this.checkRank(rank);
        Node current = this.root;
        SectionDeclaration found = lowerSeal(current.seals, rank);
        final List<String> segments = path.segments();
        for (int index = 0; found == null && index + 1 < segments.size(); index++) {
            current = current.children.get(segments.get(index));
            if (current == null) {
                break;
            }
            found = lowerSeal(current.seals, rank);
        }
        return found;
    }

    /**
     * Reports whether a lower-ranked public occurrence exists at or below a prefix.
     *
     * @param prefix path prefix
     * @param rank current file rank
     * @return whether a lower public occurrence exists in the subtree
     * @throws NullPointerException if {@code prefix} is {@code null}
     * @throws IllegalArgumentException if {@code rank} is outside the document range
     */
    boolean definedBelow(@NotNull final XiniPath prefix, final int rank) {
        Objects.requireNonNull(prefix, "prefix");
        this.checkRank(rank);
        final Node current = find(this.root, prefix);
        return current != null && current.minimumRank < rank;
    }

    /**
     * Reports whether a higher-ranked public value exists at or below a prefix.
     *
     * @param prefix path prefix
     * @param rank current file rank
     * @return whether a higher value occurrence exists in the subtree
     * @throws NullPointerException if {@code prefix} is {@code null}
     * @throws IllegalArgumentException if {@code rank} is outside the document range
     */
    boolean valueAbove(@NotNull final XiniPath prefix, final int rank) {
        Objects.requireNonNull(prefix, "prefix");
        this.checkRank(rank);
        final Node current = find(this.root, prefix);
        return current != null && current.maximumValueRank > rank;
    }

    /**
     * Returns at most 64 first-seen public child names below a parent.
     *
     * @param parent parent path
     * @return immutable candidate list
     * @throws NullPointerException if {@code parent} is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<String> siblingNames(@NotNull final XiniPath parent) {
        return this.siblingNamesBelow(parent, this.rankCount);
    }

    /**
     * Returns at most 64 first-seen public child names having a definition below a rank.
     *
     * @param parent parent path
     * @param rank exclusive rank bound
     * @return immutable candidate list
     * @throws NullPointerException if {@code parent} is {@code null}
     * @throws IllegalArgumentException if {@code rank} is outside the document range
     */
    @NotNull
    @Unmodifiable
    public List<String> siblingNamesBelow(@NotNull final XiniPath parent, final int rank) {
        Objects.requireNonNull(parent, "parent");
        if (rank < 0 || rank > this.rankCount) {
            throw new IllegalArgumentException("exclusive rank must be in [0, " + this.rankCount + "]: " + rank);
        }
        final Node current = find(this.root, parent);
        if (current == null) {
            return List.of();
        }
        final List<String> names = new ArrayList<>();
        for (final Map.Entry<String, Node> child : current.children.entrySet()) {
            if (child.getValue().minimumRank < rank && child.getKey().length() <= 64) {
                names.add(child.getKey());
                if (names.size() == MAX_SIBLINGS) {
                    break;
                }
            }
        }
        return List.copyOf(names);
    }

    /**
     * Reports whether one ranked file sees another through its include closure.
     *
     * @param viewer viewing file rank
     * @param target target file rank
     * @return whether the target identity is visible from the viewer
     * @throws IllegalArgumentException if a rank is outside the document range
     */
    public boolean sees(final int viewer, final int target) {
        this.checkRank(viewer);
        this.checkRank(target);
        final long[] row = this.visibility[viewer];
        if (row == null) {
            return false;
        }
        final int word = target >>> 6;
        final long bit = 1L << (target & 63);
        return (row[word] & bit) != 0L;
    }

    /**
     * Reports whether the load-wide key limit omitted at least one path.
     *
     * @return truncation flag
     */
    boolean isTruncated() {
        return this.truncated;
    }

    /**
     * Compares ordered paths, ranks, prefix facts, visibility, and truncation.
     *
     * @param other value to compare
     * @return structural equality
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof final LoadPaths that) || this.truncated != that.truncated
                || this.rankCount != that.rankCount || !this.paths.equals(that.paths)
                || !this.seals.equals(that.seals) || !this.definitions.equals(that.definitions)
                || !Arrays.deepEquals(this.visibility, that.visibility)) {
            return false;
        }
        for (final XiniPath path : this.paths) {
            if (!Arrays.equals(this.ranks.get(path), that.ranks.get(path))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the cached structural hash.
     *
     * @return structural hash
     */
    @Override
    public int hashCode() {
        return this.hash;
    }

    /**
     * Returns a bounded summary without source or value text.
     *
     * @return path-count summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LoadPaths[" + this.paths.size() + " paths, truncated=" + this.truncated + ']';
    }

    /**
     * Finds or creates a trie node for one path.
     *
     * @param start trie root
     * @param path traversed path
     * @return exact node
     */
    @NotNull
    private static Node node(@NotNull final Node start, @NotNull final XiniPath path) {
        Node current = start;
        for (final String segment : path.segments()) {
            current = current.children.computeIfAbsent(segment, ignored -> new Node());
        }
        return current;
    }

    /**
     * Finds a trie node without mutating the trie.
     *
     * @param start trie root
     * @param path traversed path
     * @return exact node, or {@code null}
     */
    @Nullable
    private static Node find(@NotNull final Node start, @NotNull final XiniPath path) {
        Node current = start;
        for (final String segment : path.segments()) {
            current = current.children.get(segment);
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    /**
     * Chooses the lowest-ranked applicable seal at one exact prefix.
     *
     * @param seals seal facts in rank order
     * @param rank exclusive rank bound
     * @return applicable section declaration, or {@code null}
     */
    @Nullable
    private static SectionDeclaration lowerSeal(@NotNull final List<SealFact> seals, final int rank) {
        for (final SealFact fact : seals) {
            if (fact.rank() < rank) {
                return fact.section();
            }
        }
        return null;
    }

    /**
     * Determines the smallest rank count accepted by the compatibility constructor.
     *
     * @param paths admitted paths
     * @param ranks rank arrays
     * @return one more than the largest rank, or zero
     * @throws NullPointerException if an argument or required rank array is {@code null}
     */
    private static int inferredRankCount(@NotNull final List<XiniPath> paths,
                                         @NotNull final Map<XiniPath, int[]> ranks) {
        Objects.requireNonNull(paths, "paths");
        Objects.requireNonNull(ranks, "ranks");
        int maximum = -1;
        for (final XiniPath path : paths) {
            final int[] values = Objects.requireNonNull(ranks.get(path), "ranks for admitted path");
            for (final int rank : values) {
                maximum = Math.max(maximum, rank);
            }
        }
        return maximum + 1;
    }

    /**
     * Copies populated visibility rows while retaining absent rows as absent.
     *
     * <p>Only files that declare {@code local} or a directly written {@code override} need visibility. Keeping other
     * rows absent prevents a semantically irrelevant square allocation for ordinary multi-file loads.
     *
     * @param source source rows, or {@code null} when no visibility rule needs a row
     * @param rankCount document count
     * @return validated independent sparse rows
     * @throws IllegalArgumentException if the row count or a populated row width is invalid
     */
    @NotNull
    private static long[][] copyVisibility(@Nullable final long[][] source, final int rankCount) {
        final int words = (rankCount + 63) >>> 6;
        final long[][] copy = new long[rankCount][];
        if (source == null) {
            return copy;
        }
        if (source.length != rankCount) {
            throw new IllegalArgumentException("visibility row count must equal rankCount");
        }
        for (int rank = 0; rank < rankCount; rank++) {
            final long[] row = source[rank];
            if (row == null) {
                continue;
            }
            if (row.length != words) {
                throw new IllegalArgumentException("visibility row has the wrong word count");
            }
            copy[rank] = Arrays.copyOf(row, words);
        }
        return copy;
    }

    /**
     * Rejects a rank outside this index's document range.
     *
     * @param rank rank to validate
     * @throws IllegalArgumentException if the rank is invalid
     */
    private void checkRank(final int rank) {
        if (rank < 0 || rank >= this.rankCount) {
            throw new IllegalArgumentException("rank must be in [0, " + (this.rankCount - 1) + "]: " + rank);
        }
    }

    /**
     * Accumulates complete metadata before one immutable index is constructed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Base path order.
         */
        @NotNull
        private final List<XiniPath> paths;
        /**
         * Base rank arrays.
         */
        @NotNull
        private final Map<XiniPath, int[]> ranks;
        /**
         * Base truncation flag.
         */
        private final boolean truncated;
        /**
         * Document count.
         */
        private final int rankCount;
        /**
         * Collected section seals.
         */
        @NotNull
        private final List<SealFact> seals = new ArrayList<>();
        /**
         * Collected public occurrences.
         */
        @NotNull
        private final List<DefinitionFact> definitions = new ArrayList<>();
        /**
         * Mutable visibility rows.
         */
        @NotNull
        private final long[][] visibility;

        /**
         * Creates one empty metadata builder.
         *
         * @param paths base paths
         * @param ranks base rank arrays
         * @param truncated base truncation flag
         * @param rankCount document count
         * @throws NullPointerException if {@code paths} or {@code ranks} is {@code null}
         * @throws IllegalArgumentException if {@code rankCount} is negative
         */
        private Builder(@NotNull final List<XiniPath> paths, @NotNull final Map<XiniPath, int[]> ranks,
                        final boolean truncated, final int rankCount) {
            if (rankCount < 0) {
                throw new IllegalArgumentException("rankCount must be non-negative: " + rankCount);
            }
            this.paths = Objects.requireNonNull(paths, "paths");
            this.ranks = Objects.requireNonNull(ranks, "ranks");
            this.truncated = truncated;
            this.rankCount = rankCount;
            this.visibility = new long[rankCount][];
        }

        /**
         * Adds one final section declaration.
         *
         * @param path section path
         * @param rank declaring file rank
         * @param section declaration site
         * @return this builder
         */
        @NotNull
        Builder seal(@NotNull final XiniPath path, final int rank,
                     @NotNull final SectionDeclaration section) {
            this.seals.add(new SealFact(path, rank, section));
            return this;
        }

        /**
         * Adds one public key occurrence.
         *
         * @param path key path
         * @param rank defining file rank
         * @param value whether the occurrence carries data or a script
         * @return this builder
         */
        @NotNull
        public Builder definition(@NotNull final XiniPath path, final int rank, final boolean value) {
            this.definitions.add(new DefinitionFact(path, rank, value));
            return this;
        }

        /**
         * Adds one visibility relation.
         *
         * @param viewer viewing file rank
         * @param target visible target file rank
         * @return this builder
         * @throws IllegalArgumentException if either rank is outside the document range
         */
        @NotNull
        Builder visible(final int viewer, final int target) {
            if (viewer < 0 || viewer >= this.rankCount || target < 0 || target >= this.rankCount) {
                throw new IllegalArgumentException("visibility rank is outside the document range");
            }
            final int words = (this.rankCount + 63) >>> 6;
            long[] row = this.visibility[viewer];
            if (row == null) {
                row = new long[words];
                this.visibility[viewer] = row;
            }
            row[target >>> 6] |= 1L << (target & 63);
            return this;
        }

        /**
         * Freezes the accumulated metadata.
         *
         * @return immutable load path index
         */
        @NotNull
        public LoadPaths build() {
            return new LoadPaths(this.paths, this.ranks, this.truncated, this.rankCount, this.seals,
                    this.definitions, this.visibility);
        }
    }

    /**
     * Records one section seal without materializing path prefixes.
     *
     * @param path sealed section path
     * @param rank declaring file rank
     * @param section declaration site
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SealFact(@NotNull XiniPath path, int rank, @NotNull SectionDeclaration section) {

        /**
         * Validates record components.
         *
         * @throws NullPointerException if a reference component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private SealFact {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(section, "section");
        }
    }

    /**
     * Records one public definition without materializing path prefixes.
     *
     * @param path definition path
     * @param rank defining file rank
     * @param value whether it has a value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DefinitionFact(@NotNull XiniPath path, int rank, boolean value) {

        /**
         * Validates record components.
         *
         * @throws NullPointerException if {@code path} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private DefinitionFact {
            Objects.requireNonNull(path, "path");
        }
    }

    /**
     * Holds derived trie state for one exact path prefix.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Node {

        /**
         * Children in first-occurrence order.
         */
        @NotNull
        private final Map<String, Node> children = new LinkedHashMap<>();
        /**
         * Seals written at this exact prefix in scan order.
         */
        @NotNull
        private final List<SealFact> seals = new ArrayList<>();
        /**
         * Lowest public definition rank in this subtree.
         */
        private int minimumRank = Integer.MAX_VALUE;
        /**
         * Highest public value rank in this subtree.
         */
        private int maximumValueRank = -1;

        /**
         * Records one subtree occurrence.
         *
         * @param rank definition rank
         * @param value whether the definition carries a value
         */
        private void record(final int rank, final boolean value) {
            this.minimumRank = Math.min(this.minimumRank, rank);
            if (value) {
                this.maximumValueRank = Math.max(this.maximumValueRank, rank);
            }
        }
    }
}
