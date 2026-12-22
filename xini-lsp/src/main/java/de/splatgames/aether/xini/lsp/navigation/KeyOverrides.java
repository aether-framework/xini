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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * The override relations of one document: which of its keys override another occurrence, and which are overridden.
 *
 * <p>The answer holds names and places only, never a value or a type. A place is the last part of a written key name.
 * Keys without a relation are left out.
 *
 * @param complete whether every relation is listed; {@code false} when a bound was reached, and what is listed is
 *                 correct even then
 * @param keys the keys with a relation, in document order
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public record KeyOverrides(boolean complete, @NotNull @Unmodifiable List<Key> keys) {

    /**
     * The complete answer without a key.
     */
    @NotNull
    public static final KeyOverrides EMPTY = new KeyOverrides(true, List.of());

    /**
     * Largest number of keys in one answer.
     */
    static final int MAX_KEYS = 1_000;

    /**
     * Largest number of occurrences listed for one key in one direction.
     */
    static final int MAX_OCCURRENCES = 100;

    /**
     * Largest number of including files that are loaded.
     */
    static final int MAX_ROOTS = 64;

    /**
     * Keys or occurrences visited between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Copies the keys.
     *
     * @throws NullPointerException if {@code keys} or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public KeyOverrides {
        keys = List.copyOf(Objects.requireNonNull(keys, "keys"));
    }

    /**
     * Computes the override relations of the context's document.
     *
     * <p>The load of the document answers what the document and its includes override in one another. The load of
     * each root adds what overrides the document from above; a root that cannot be loaded or does not include the
     * document adds nothing. Each load is closed before the next one is opened. A document with a syntax error whose
     * text holds a word like {@code secret} gets {@link #EMPTY}, because a name in it can be the rest of a secret
     * value; an occurrence in another file of that kind is left out. A text of the standard library has no relations.
     *
     * @param context active feature context
     * @param roots files that may include the document, in search order; repeated files and the document itself are
     *              ignored, and at most {@value #MAX_ROOTS} others are loaded
     * @param complete whether {@code roots} holds every candidate; {@code false} when the caller's search hit a bound
     * @param spent tells before each root whether the time is over; the remaining roots are then left out and the
     *              answer is not complete
     * @return the relations of the document
     * @throws NullPointerException if an argument or an element of {@code roots} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static KeyOverrides of(@NotNull final FeatureContext context, @NotNull final List<VfsPath> roots,
                                  final boolean complete, @NotNull final BooleanSupplier spent) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(spent, "spent");
        final Set<VfsPath> others = new LinkedHashSet<>(List.copyOf(Objects.requireNonNull(roots, "roots")));
        others.remove(context.path());
        if (LibraryDocuments.isLibraryDocument(context)) {
            return EMPTY;
        }
        final Collector collector;
        final ResourceId document;
        try (NavigationLoad own = NavigationLoad.open(context)) {
            if (own == null || own.hidesNames(own.document())) {
                return EMPTY;
            }
            document = own.document();
            collector = new Collector(ownKeys(own), context.cancellation());
            collector.collect(own, document);
        }
        int searched = 0;
        for (final VfsPath root : others) {
            context.cancellation().checkCancelled();
            if (searched == MAX_ROOTS || spent.getAsBoolean()) {
                return collector.result(false);
            }
            searched++;
            try (NavigationLoad other = NavigationLoad.openOther(context, root)) {
                if (other != null && other.load().graph().find(document) != null) {
                    collector.collect(other, document);
                }
            }
        }
        return collector.result(complete);
    }

    /**
     * Lists the named keys of the document.
     *
     * @param own the load of the document
     * @return the keys in document order
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static List<OwnKey> ownKeys(@NotNull final NavigationLoad own) {
        final List<OwnKey> keys = new ArrayList<>();
        int visited = 0;
        for (final Site site : own.index(own.document()).all()) {
            if (++visited % POLL_INTERVAL == 0) {
                own.cancellation().checkCancelled();
            }
            if (site instanceof Site.KeyName(final Declaration declaration)) {
                final FileRange name = own.lastName(declaration);
                if (name != null) {
                    keys.add(new OwnKey(declaration.path(), declaration.keySpan().start(), name, new Direction(),
                            new Direction()));
                }
            }
        }
        keys.sort(Comparator.comparingInt(OwnKey::start));
        return keys;
    }

    /**
     * One key of the document that overrides another occurrence or is overridden.
     *
     * @param name the full path of the key
     * @param range the last part of its written name
     * @param overrides the lower occurrences, the nearest first
     * @param overriddenBy the higher occurrences, the nearest first
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Internal
    public record Key(@NotNull String name, @NotNull FileRange range,
                      @NotNull @Unmodifiable List<FileRange> overrides,
                      @NotNull @Unmodifiable List<FileRange> overriddenBy) {

        /**
         * Checks the components and copies the lists.
         *
         * @throws NullPointerException if a component or an element of a list is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Key {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(range, "range");
            overrides = List.copyOf(Objects.requireNonNull(overrides, "overrides"));
            overriddenBy = List.copyOf(Objects.requireNonNull(overriddenBy, "overriddenBy"));
        }
    }

    /**
     * Gathers the relations of the document's keys over several loads.
     *
     * <p>The occurrences of a path are read once per load, so the work grows with the number of occurrences and not
     * with their pairs.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Collector {

        /**
         * The keys of the document, in document order.
         */
        @NotNull
        private final List<OwnKey> keys;

        /**
         * The token of the request.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Keys and occurrences visited so far.
         */
        private int visited;

        /**
         * Creates a collector.
         *
         * @param keys the keys of the document, in document order
         * @param cancellation the token of the request
         */
        private Collector(@NotNull final List<OwnKey> keys, @NotNull final Cancellation cancellation) {
            this.keys = keys;
            this.cancellation = cancellation;
        }

        /**
         * Adds the relations that one load knows.
         *
         * <p>A key behind more related keys than the answer holds can never be part of it, so the pass ends there.
         *
         * @param load a load that read the document
         * @param document the document
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        private void collect(@NotNull final NavigationLoad load, @NotNull final ResourceId document) {
            final Map<XiniPath, Chain> chains = new HashMap<>();
            int related = 0;
            for (final OwnKey key : this.keys) {
                this.poll();
                Chain chain = chains.get(key.path());
                if (chain == null) {
                    chain = this.chain(load, document, key.path());
                    chains.put(key.path(), chain);
                }
                final Integer position = chain.positions().get(key.start());
                if (position != null) {
                    key.add(chain.places(), position);
                }
                if (key.isRelated() && ++related > MAX_KEYS) {
                    return;
                }
            }
        }

        /**
         * Reads the occurrences of a path from one load.
         *
         * @param load the load
         * @param document the document
         * @param path the path of a key
         * @return the occurrences that may be shown, and the positions of those in the document
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        @NotNull
        private Chain chain(@NotNull final NavigationLoad load, @NotNull final ResourceId document,
                            @NotNull final XiniPath path) {
            final List<Place> places = new ArrayList<>();
            final Map<Integer, Integer> positions = new HashMap<>();
            int rank = 0;
            for (final Declaration occurrence : load.overriding(path)) {
                this.poll();
                final ResourceId file = occurrence.resource();
                final FileRange name = load.hidesNames(file) ? null : load.lastName(occurrence);
                if (name != null) {
                    if (file.equals(document)) {
                        positions.put(occurrence.keySpan().start(), places.size());
                    }
                    places.add(new Place(name, file.canonical(), rank));
                }
                rank++;
            }
            return new Chain(places, positions);
        }

        /**
         * Builds the answer.
         *
         * @param complete whether every candidate was searched
         * @return the relations, within the bounds of an answer
         */
        @NotNull
        private KeyOverrides result(final boolean complete) {
            final List<Key> found = new ArrayList<>();
            boolean whole = complete;
            for (final OwnKey key : this.keys) {
                if (!key.isRelated()) {
                    continue;
                }
                if (found.size() == MAX_KEYS) {
                    whole = false;
                    break;
                }
                whole &= key.lower().size() <= MAX_OCCURRENCES && key.upper().size() <= MAX_OCCURRENCES;
                found.add(new Key(key.path().toString(), key.name(), key.lower().ranges(), key.upper().ranges()));
            }
            return new KeyOverrides(whole, found);
        }

        /**
         * Polls cancellation once per {@link #POLL_INTERVAL} visits.
         *
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        private void poll() {
            if (++this.visited % POLL_INTERVAL == 0) {
                this.cancellation.checkCancelled();
            }
        }
    }

    /**
     * The occurrences of one path in one load.
     *
     * @param places the occurrences that may be shown, in ascending rank
     * @param positions the indexes in {@code places} of the occurrences in the document, by the start of their name
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Chain(@NotNull List<Place> places, @NotNull Map<Integer, Integer> positions) {
    }

    /**
     * One occurrence in a chain.
     *
     * @param name the last part of the written name
     * @param uri the address of the file
     * @param rank the number of occurrences below it, or, in a {@link Direction}, its distance from the key
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Place(@NotNull FileRange name, @NotNull String uri, int rank) {

        /**
         * The order of an answer: the nearest first, then by address and place.
         */
        @NotNull
        private static final Comparator<Place> ORDER = Comparator.comparingInt(Place::rank)
                .thenComparing(Place::uri)
                .thenComparingInt(place -> place.name().range().start());
    }

    /**
     * One key of the document with the relations found so far.
     *
     * @param path the path of the key
     * @param start the start of its name, which names the same occurrence in every load
     * @param name the last part of its written name
     * @param lower the occurrences it overrides
     * @param upper the occurrences that override it
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record OwnKey(@NotNull XiniPath path, int start, @NotNull FileRange name, @NotNull Direction lower,
                          @NotNull Direction upper) {

        /**
         * Adds the neighbours of the key in one chain.
         *
         * @param places the occurrences in ascending rank
         * @param position the index of the key among them
         */
        private void add(@NotNull final List<Place> places, final int position) {
            final int rank = places.get(position).rank();
            for (int index = Math.max(0, position - Direction.KEPT); index < position; index++) {
                this.lower.add(places.get(index), rank - places.get(index).rank());
            }
            final int end = Math.min(places.size(), position + Direction.KEPT + 1);
            for (int index = position + 1; index < end; index++) {
                this.upper.add(places.get(index), places.get(index).rank() - rank);
            }
            this.lower.trim();
            this.upper.trim();
        }

        /**
         * Reports whether the key has a relation.
         *
         * @return whether an occurrence is below or above it
         */
        private boolean isRelated() {
            return this.lower.size() > 0 || this.upper.size() > 0;
        }
    }

    /**
     * The occurrences on one side of a key, each with its smallest distance over all loads.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Direction {

        /**
         * Number of nearest occurrences kept: one more than an answer lists, so that a cut is noticed.
         */
        private static final int KEPT = MAX_OCCURRENCES + 1;

        /**
         * The occurrences by place; the shared empty map until there is one.
         */
        @NotNull
        private Map<FileRange, Place> places = Map.of();

        /**
         * Creates a side without occurrences.
         */
        private Direction() {
        }

        /**
         * Adds an occurrence unless it is known at a smaller distance.
         *
         * @param place the occurrence
         * @param distance its distance from the key in the current load
         */
        private void add(@NotNull final Place place, @Range(from = 1, to = Integer.MAX_VALUE) final int distance) {
            if (this.places.isEmpty()) {
                this.places = new HashMap<>();
            }
            this.places.merge(place.name(), new Place(place.name(), place.uri(), distance),
                    (known, added) -> added.rank() < known.rank() ? added : known);
        }

        /**
         * Drops what lies behind the nearest {@link #KEPT} occurrences.
         *
         * <p>A dropped occurrence has that many nearer ones, and further loads only bring those nearer.
         */
        private void trim() {
            if (this.places.size() > KEPT) {
                this.sorted().subList(KEPT, this.places.size()).forEach(place -> this.places.remove(place.name()));
            }
        }

        /**
         * Returns the number of occurrences, at most {@link #KEPT} after a trim.
         *
         * @return the number of occurrences
         */
        private int size() {
            return this.places.size();
        }

        /**
         * Returns the places to list.
         *
         * @return at most {@link #MAX_OCCURRENCES} places, the nearest first
         */
        @NotNull
        private List<FileRange> ranges() {
            return this.sorted().stream().limit(MAX_OCCURRENCES).map(Place::name).toList();
        }

        /**
         * Sorts the occurrences.
         *
         * @return the occurrences in the order of an answer
         */
        @NotNull
        private List<Place> sorted() {
            final List<Place> sorted = new ArrayList<>(this.places.values());
            sorted.sort(Place.ORDER);
            return sorted;
        }
    }
}
