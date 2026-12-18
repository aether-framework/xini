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

package de.splatgames.aether.xini.model.internal.modifier;

import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Holds the sticky protective modifier contributions of every non-local file layer.
 *
 * <p>Queries walk a segment trie and combine matching contributions in ascending rank, with section headers before
 * definitions at a rank. Instances are immutable and thread-safe after their confined builder returns them. No value
 * text or path is exposed by the summary string.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LoadProtection {

    /**
     * Canonical contribution order used for unions.
     */
    @NotNull
    private static final Comparator<Contribution> ORDER = Comparator.comparingInt(Contribution::rank)
            .thenComparingInt(contribution -> contribution.header() ? 0 : 1)
            .thenComparingInt(Contribution::depth)
            .thenComparingInt(Contribution::order);
    /**
     * Shared empty result.
     */
    @NotNull
    private static final LoadProtection EMPTY = new LoadProtection(new Node(), List.of(), false, true);

    /**
     * Root of the segment trie.
     */
    @NotNull
    private final Node root;
    /**
     * Canonical insertion-order facts for structural equality.
     */
    @NotNull
    private final List<Recorded> recorded;
    /**
     * Whether any contribution carries {@code secret}.
     */
    private final boolean secret;
    /**
     * Whether every XINI document supplied enough syntax to find every secret range.
     */
    private final boolean masksComplete;
    /**
     * Cached structural hash.
     */
    private final int hash;

    /**
     * Stores one completed trie.
     *
     * @param root trie root
     * @param recorded canonical contribution facts
     * @param secret secret-presence flag
     * @param masksComplete whether every XINI document was readable enough for mask coverage
     */
    private LoadProtection(@NotNull final Node root, @NotNull final List<Recorded> recorded, final boolean secret,
                           final boolean masksComplete) {
        this.root = root;
        this.recorded = recorded;
        this.secret = secret;
        this.masksComplete = masksComplete;
        this.hash = 31 * recorded.hashCode() + Boolean.hashCode(masksComplete);
    }

    /**
     * Returns the shared result with no contributions.
     *
     * @return empty protection
     */
    @NotNull
    static LoadProtection empty() {
        return EMPTY;
    }

    /**
     * Reports whether the load contributes no protective modifier.
     *
     * @return whether this result is empty
     */
    boolean isEmpty() {
        return this.recorded.isEmpty();
    }

    /**
     * Reports whether any contribution carries {@code secret}.
     *
     * @return whether secrecy occurs anywhere in the load
     */
    public boolean mentionsSecret() {
        return this.secret;
    }

    /**
     * Reports whether every file can supply complete secret masking ranges.
     *
     * <p>A frontend limit or unsupported XINI version in any layer makes every per-file range list incomplete because
     * the omitted syntax can contribute a secret header to a different file.
     *
     * @return whether the load-wide masking proof is complete
     */
    public boolean masksComplete() {
        return this.masksComplete;
    }

    /**
     * Combines headers at proper prefixes and definitions at the exact path.
     *
     * @param path key path
     * @return effective protective modifiers in canonical contribution order
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    public ModifierSet at(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        final List<Contribution> contributions = new ArrayList<>();
        Node node = this.root;
        if (!path.isRoot()) {
            contributions.addAll(node.headers);
        }
        for (int depth = 0; depth < path.length(); depth++) {
            node = node.children.get(path.segments().get(depth));
            if (node == null) {
                return unite(contributions);
            }
            if (depth + 1 < path.length()) {
                contributions.addAll(node.headers);
            }
        }
        contributions.addAll(node.definitions);
        return unite(contributions);
    }

    /**
     * Combines headers at every prefix of one section, including the section itself.
     *
     * @param section section path
     * @return covering protective headers in canonical contribution order
     * @throws NullPointerException if {@code section} is {@code null}
     */
    @NotNull
    public ModifierSet coveringSection(@NotNull final XiniPath section) {
        Objects.requireNonNull(section, "section");
        final List<Contribution> contributions = new ArrayList<>();
        Node node = this.root;
        contributions.addAll(node.headers);
        for (int depth = 0; depth < section.length(); depth++) {
            node = node.children.get(section.segments().get(depth));
            if (node == null) {
                break;
            }
            contributions.addAll(node.headers);
        }
        return unite(contributions);
    }

    /**
     * Reports whether one file rank alone contributes both named modifiers at a key path.
     *
     * @param path key path
     * @param first first modifier
     * @param second second modifier
     * @return whether one rank's relevant contributions hold both modifiers
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean singleFileHolds(@NotNull final XiniPath path, @NotNull final XiniModifier first,
                            @NotNull final XiniModifier second) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(second, "second");
        final List<Contribution> contributions = this.contributions(path, false);
        final Map<Integer, ModifierSet> byRank = new HashMap<>();
        for (final Contribution contribution : contributions) {
            final ModifierSet previous = byRank.getOrDefault(contribution.rank(), ModifierSet.empty());
            byRank.put(contribution.rank(), previous.union(contribution.set()));
        }
        for (final ModifierSet set : byRank.values()) {
            if (set.contains(first) && set.contains(second)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Collects contributions relevant to one path without exposing trie storage.
     *
     * @param path queried path
     * @param section whether the path itself is a covering section
     * @return mutable contribution list
     */
    @NotNull
    private List<Contribution> contributions(@NotNull final XiniPath path, final boolean section) {
        final List<Contribution> result = new ArrayList<>();
        Node node = this.root;
        if (section || !path.isRoot()) {
            result.addAll(node.headers);
        }
        for (int depth = 0; depth < path.length(); depth++) {
            node = node.children.get(path.segments().get(depth));
            if (node == null) {
                return result;
            }
            if (section || depth + 1 < path.length()) {
                result.addAll(node.headers);
            }
        }
        if (!section) {
            result.addAll(node.definitions);
        }
        return result;
    }

    /**
     * Sorts and unites a bounded collection of relevant contributions.
     *
     * @param contributions mutable contribution collection
     * @return united modifier set
     */
    @NotNull
    private static ModifierSet unite(@NotNull final List<Contribution> contributions) {
        contributions.sort(ORDER);
        ModifierSet result = ModifierSet.empty();
        for (final Contribution contribution : contributions) {
            result = result.union(contribution.set());
        }
        return result;
    }

    /**
     * Compares the canonical contribution sequence.
     *
     * @param other value to compare
     * @return structural equality
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final LoadProtection that && this.masksComplete == that.masksComplete
                && this.recorded.equals(that.recorded));
    }

    /**
     * Returns the cached structural hash of all contribution facts.
     *
     * @return structural hash
     */
    @Override
    public int hashCode() {
        return this.hash;
    }

    /**
     * Returns a bounded summary that contains no path or value.
     *
     * @return contribution-count summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LoadProtection[" + this.recorded.size() + " contributions]";
    }

    /**
     * Builds one confined protection trie in deterministic scan order.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Mutable trie root owned by this builder.
         */
        @NotNull
        private final Node root = new Node();
        /**
         * Canonical insertion-order facts.
         */
        @NotNull
        private final List<Recorded> recorded = new ArrayList<>();
        /**
         * Next insertion ordinal.
         */
        private int order;
        /**
         * Whether any recorded set carries {@code secret}.
         */
        private boolean secret;
        /**
         * Whether every XINI document remains readable enough to prove mask coverage.
         */
        private boolean masksComplete = true;
        /**
         * Whether ownership has transferred to a built result.
         */
        private boolean built;

        /**
         * Creates an empty confined builder.
         */
        Builder() {
        }

        /**
         * Marks every per-file secret range list as incomplete.
         *
         * <p>Once a document is cut or unavailable at its declared XINI version, a later omitted modifier can affect a
         * value in any other layer. The mark is monotone for the builder lifetime.
         *
         * @throws IllegalStateException if this builder has already built a result
         */
        void markMasksIncomplete() {
            this.ensureOpen();
            this.masksComplete = false;
        }

        /**
         * Records one section-header contribution.
         *
         * @param rank defining document rank
         * @param prefix section path
         * @param set written modifiers; only its protective subset is retained
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code rank} is negative
         * @throws IllegalStateException if this builder has already built a result
         */
        public void header(final int rank, @NotNull final XiniPath prefix, @NotNull final ModifierSet set) {
            this.add(rank, prefix, set, true);
        }

        /**
         * Records one key-definition contribution.
         *
         * @param rank defining document rank
         * @param path key path
         * @param set written modifiers; only its protective subset is retained
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code rank} is negative
         * @throws IllegalStateException if this builder has already built a result
         */
        public void definition(final int rank, @NotNull final XiniPath path, @NotNull final ModifierSet set) {
            this.add(rank, path, set, false);
        }

        /**
         * Transfers the completed trie into an immutable result.
         *
         * @return completed protection, or the shared empty result
         * @throws IllegalStateException if this builder has already built a result
         */
        @NotNull
        public LoadProtection build() {
            this.ensureOpen();
            this.built = true;
            if (this.recorded.isEmpty() && this.masksComplete) {
                return LoadProtection.empty();
            }
            final ArrayDeque<Node> pending = new ArrayDeque<>();
            pending.add(this.root);
            while (!pending.isEmpty()) {
                final Node node = pending.removeLast();
                pending.addAll(node.children.values());
                node.freeze();
            }
            return new LoadProtection(this.root, List.copyOf(this.recorded), this.secret, this.masksComplete);
        }

        /**
         * Adds one non-empty protective subset to the trie and canonical sequence.
         *
         * @param rank defining document rank
         * @param path contribution path
         * @param set source modifier set
         * @param header whether this is a section header
         * @throws NullPointerException if {@code path} or {@code set} is {@code null}
         * @throws IllegalArgumentException if {@code rank} is negative
         * @throws IllegalStateException if this builder has already built a result
         */
        private void add(final int rank, @NotNull final XiniPath path, @NotNull final ModifierSet set,
                         final boolean header) {
            this.ensureOpen();
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(set, "set");
            if (rank < 0) {
                throw new IllegalArgumentException("rank must not be negative: " + rank);
            }
            final ModifierSet protective = set.protective();
            if (protective.isEmpty()) {
                return;
            }
            Node node = this.root;
            for (final String segment : path.segments()) {
                node = node.children.computeIfAbsent(segment, ignored -> new Node());
            }
            final Contribution contribution = new Contribution(rank, this.order, header, path.length(), protective);
            if (header) {
                node.headers.add(contribution);
            } else {
                node.definitions.add(contribution);
            }
            this.recorded.add(new Recorded(path, contribution));
            this.order++;
            this.secret |= protective.contains(XiniModifier.SECRET);
        }

        /**
         * Rejects mutation after ownership transfer.
         *
         * @throws IllegalStateException if this builder has already built a result
         */
        private void ensureOpen() {
            if (this.built) {
                throw new IllegalStateException("protection builder already built");
            }
        }
    }

    /**
     * One private trie node frozen before publication.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Node {

        /**
         * Child nodes by exact segment.
         */
        @NotNull
        private Map<String, Node> children = new HashMap<>();
        /**
         * Header contributions at this path.
         */
        @NotNull
        private List<Contribution> headers = new ArrayList<>();
        /**
         * Definition contributions at this exact path.
         */
        @NotNull
        private List<Contribution> definitions = new ArrayList<>();

        /**
         * Creates an empty mutable node for confined construction.
         */
        private Node() {
        }

        /**
         * Replaces mutable construction storage with immutable, rank-coalesced views.
         *
         * <p>Every list belongs to one trie node and one contribution kind, so a rank is the only fact that must agree
         * before its entries can be united. Keeping the first insertion order and modifier sites preserves the
         * canonical union while preventing repeated same-file facts from multiplying lookup work.
         */
        private void freeze() {
            this.children = Map.copyOf(this.children);
            this.headers = coalesce(this.headers);
            this.definitions = coalesce(this.definitions);
        }

        /**
         * Unites contributions of one rank at one trie node and contribution kind.
         *
         * @param contributions mutable contributions from one node list
         * @return immutable rank-coalesced contributions in canonical order
         */
        @NotNull
        private static List<Contribution> coalesce(@NotNull final List<Contribution> contributions) {
            if (contributions.size() < 2) {
                return List.copyOf(contributions);
            }
            final List<Contribution> sorted = new ArrayList<>(contributions);
            sorted.sort(ORDER);
            final List<Contribution> coalesced = new ArrayList<>();
            for (final Contribution contribution : sorted) {
                if (coalesced.isEmpty()) {
                    coalesced.add(contribution);
                    continue;
                }
                final Contribution previous = coalesced.getLast();
                if (previous.rank() == contribution.rank()) {
                    coalesced.set(coalesced.size() - 1, new Contribution(previous.rank(), previous.order(),
                            previous.header(), previous.depth(), previous.set().union(contribution.set())));
                } else {
                    coalesced.add(contribution);
                }
            }
            return List.copyOf(coalesced);
        }
    }

    /**
     * Ordering facts and retained modifiers of one contribution.
     *
     * @param rank document rank
     * @param order insertion ordinal
     * @param header whether the contribution is a header
     * @param depth path depth
     * @param set protective modifier set
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Contribution(int rank, int order, boolean header, int depth, @NotNull ModifierSet set) {

        /**
         * Validates one contribution.
         *
         * @throws NullPointerException if {@code set} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Contribution {
            Objects.requireNonNull(set, "set");
        }
    }

    /**
     * Canonical path and contribution pair used only for equality and hashing.
     *
     * @param path contribution path
     * @param contribution contribution facts
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Recorded(@NotNull XiniPath path, @NotNull Contribution contribution) {

        /**
         * Validates one canonical fact.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Recorded {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(contribution, "contribution");
        }
    }
}
