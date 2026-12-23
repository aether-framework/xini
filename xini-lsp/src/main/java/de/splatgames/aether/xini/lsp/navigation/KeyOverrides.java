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
import java.util.HashSet;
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
 * <p>No occurrence is both below and above one key. The load of the document decides for the files that it reads, so
 * an including file that orders them differently, as one in an include cycle does, changes nothing about them. An
 * occurrence in another file that one including file puts below the key and another above it is listed as above.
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
     * each root adds the occurrences in the files that only it reads; a root that cannot be loaded or does not include
     * the document adds nothing. Each load is closed before the next one is opened, and what a root costs here grows
     * with the files that only it reads. A document with a syntax error whose text holds a word like {@code secret}
     * or an unknown modifier gets {@link #EMPTY}, because a name in it can be the rest of a secret value; an
     * occurrence in another file of that kind is left out. A text of the standard library has no relations.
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
            collector = new Collector(document, own.files(), ownKeys(own), context.cancellation());
            collector.collectOwn(own);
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
                    collector.collectRoot(other);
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
     * <p>A load is asked only about the paths it can add to: the one of the document about the paths of its keys, a
     * root about those of them that a file declares which only the root reads. The occurrences of a path are read once
     * per load, so the work grows with the number of occurrences and not with their pairs.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Collector {

        /**
         * The document.
         */
        @NotNull
        private final ResourceId document;

        /**
         * The files that the load of the document reads; that load alone decides how their occurrences stand.
         */
        @NotNull
        private final Set<ResourceId> files;

        /**
         * The keys of the document, in document order.
         */
        @NotNull
        private final List<OwnKey> keys;

        /**
         * The keys of the document by path.
         */
        @NotNull
        private final Map<XiniPath, List<OwnKey>> byPath = new HashMap<>();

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
         * @param document the document
         * @param files the files that the load of the document reads
         * @param keys the keys of the document, in document order
         * @param cancellation the token of the request
         */
        private Collector(@NotNull final ResourceId document, @NotNull final Set<ResourceId> files,
                          @NotNull final List<OwnKey> keys, @NotNull final Cancellation cancellation) {
            this.document = document;
            this.files = files;
            this.keys = keys;
            this.cancellation = cancellation;
            for (final OwnKey key : keys) {
                this.byPath.computeIfAbsent(key.path(), _ -> new ArrayList<>()).add(key);
            }
        }

        /**
         * Adds the relations that the load of the document knows.
         *
         * <p>A key behind more related keys than the answer holds can never be part of it, so the pass ends there.
         *
         * @param load the load of the document
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        private void collectOwn(@NotNull final NavigationLoad load) {
            final Set<XiniPath> read = new HashSet<>();
            int related = 0;
            for (final OwnKey key : this.keys) {
                this.poll();
                if (read.add(key.path())) {
                    this.collect(load, key.path(), Set.of());
                }
                if (key.isRelated() && ++related > MAX_KEYS) {
                    return;
                }
            }
        }

        /**
         * Adds the relations with the files that only a root reads.
         *
         * @param load the load of a root that reads the document
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        private void collectRoot(@NotNull final NavigationLoad load) {
            final Set<XiniPath> added = new LinkedHashSet<>();
            for (final ResourceId file : load.files()) {
                if (this.files.contains(file)) {
                    continue;
                }
                for (final XiniPath path : load.paths(file)) {
                    this.poll();
                    if (this.byPath.containsKey(path)) {
                        added.add(path);
                    }
                }
            }
            for (final XiniPath path : added) {
                this.collect(load, path, this.files);
            }
        }

        /**
         * Reads the occurrences of a path from one load and adds them to the keys of that path.
         *
         * @param load a load that reads the document
         * @param path the path of a key of the document
         * @param decided the files whose occurrences are not added
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        private void collect(@NotNull final NavigationLoad load, @NotNull final XiniPath path,
                             @NotNull final Set<ResourceId> decided) {
            final List<Place> places = new ArrayList<>();
            final Map<Integer, Integer> ranks = new HashMap<>();
            int rank = 0;
            for (final Declaration occurrence : load.overriding(path)) {
                this.poll();
                final ResourceId file = occurrence.resource();
                if (file.equals(this.document)) {
                    ranks.put(occurrence.keySpan().start(), rank);
                }
                if (!decided.contains(file) && !load.hidesNames(file)) {
                    final FileRange name = load.lastName(occurrence);
                    if (name != null) {
                        places.add(new Place(name, file.canonical(), rank));
                    }
                }
                rank++;
            }
            for (final OwnKey key : this.byPath.get(path)) {
                this.poll();
                final Integer own = ranks.get(key.start());
                if (own != null) {
                    key.add(places, own);
                }
            }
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
         * <p>An occurrence that stands above the key in one chain stays there, whatever another chain says.
         *
         * @param places occurrences of the chain in ascending rank
         * @param rank the rank of the key in the chain
         */
        private void add(@NotNull final List<Place> places, final int rank) {
            int found = 0;
            int end = places.size();
            while (found < end) {
                final int middle = (found + end) >>> 1;
                if (places.get(middle).rank() < rank) {
                    found = middle + 1;
                } else {
                    end = middle;
                }
            }
            final int below = found;
            final int above = below < places.size() && places.get(below).rank() == rank ? below + 1 : below;
            for (int index = Math.max(0, below - Direction.KEPT); index < below; index++) {
                if (!this.upper.contains(places.get(index))) {
                    this.lower.add(places.get(index), rank - places.get(index).rank());
                }
            }
            for (int index = above; index < Math.min(places.size(), above + Direction.KEPT); index++) {
                this.lower.remove(places.get(index));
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
         * Reports whether an occurrence is on this side.
         *
         * @param place the occurrence
         * @return whether it is
         */
        private boolean contains(@NotNull final Place place) {
            return this.places.containsKey(place.name());
        }

        /**
         * Removes an occurrence from this side, if it is on it.
         *
         * @param place the occurrence
         */
        private void remove(@NotNull final Place place) {
            if (!this.places.isEmpty()) {
                this.places.remove(place.name());
            }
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
