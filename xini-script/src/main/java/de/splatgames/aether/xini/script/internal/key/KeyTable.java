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

package de.splatgames.aether.xini.script.internal.key;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.internal.item.OverrideKinds;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Knows which paths every file of a load defines, what stands there, and which files see each other.
 *
 * <p>The table contains no value, type or position, so it stays equal while values change. Files are numbered by their
 * rank; the definition with the highest rank is the one that the model prefers.
 *
 * <p>Paths are kept in a tree whose nodes carry one bit per file. A lookup walks the segments of a path once and stops
 * at the first segment that no file knows.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable after construction, except for an index that is built when it is first needed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class KeyTable {

    /**
     * Files in rank order.
     */
    @NotNull private final List<FileKeys> files;
    /**
     * Whether an include could not be followed.
     */
    private final boolean incomplete;
    /**
     * Ranks by file.
     */
    @NotNull private final Map<ResourceId, Integer> ranks;
    /**
     * Tree node of the root section.
     */
    @NotNull private final Node root = new Node();
    /**
     * Files that each file sees, by rank.
     */
    @NotNull private final List<BitSet> visible;
    /**
     * Inactive public paths by rank.
     */
    @NotNull private final List<Set<XiniPath>> inactive;
    /**
     * Ranks of the files of each module of several files, by the file that stands for the module.
     *
     * @since 0.2.0
     */
    @NotNull private final Map<ResourceId, BitSet> modules;

    /**
     * Stores the data and builds the lookup tree.
     *
     * @param files files in rank order
     * @param incomplete whether an include could not be followed
     * @param modules files of each module of several files, by the file that stands for the module
     */
    private KeyTable(@NotNull final List<FileKeys> files, final boolean incomplete,
                     @NotNull final Map<ResourceId, List<ResourceId>> modules) {
        this.files = files;
        this.incomplete = incomplete;
        this.ranks = HashMap.newHashMap(files.size());
        this.visible = new ArrayList<>(files.size());
        this.inactive = new ArrayList<>(files.size());
        for (int rank = 0; rank < files.size(); rank++) {
            final FileKeys file = files.get(rank);
            this.ranks.put(file.file(), rank);
            final BitSet seen = new BitSet();
            file.visible().forEach(seen::set);
            seen.set(rank);
            this.visible.add(seen);
            this.inactive.add(new HashSet<>(file.inactive()));
            for (final Section section : file.sections()) {
                this.mark(section.path(), rank, section.local(), null);
            }
            for (final Item item : file.items()) {
                this.mark(item.path(), rank, item.local(), item);
            }
        }
        this.modules = HashMap.newHashMap(modules.size());
        modules.forEach((module, members) -> {
            final BitSet set = new BitSet();
            for (final ResourceId member : members) {
                final Integer rank = this.ranks.get(member);
                if (rank != null) {
                    set.set(rank);
                }
            }
            this.modules.put(module, set);
        });
    }

    /**
     * Creates a table.
     *
     * @param files files in rank order; the visible ranks refer to this order
     * @param incomplete whether an include could not be followed
     * @param modules files of each module of several files, by the file that stands for the module
     * @return the table
     * @throws NullPointerException if an argument or an element is {@code null}
     */
    @NotNull
    static KeyTable of(@NotNull final List<FileKeys> files, final boolean incomplete,
                       @NotNull final Map<ResourceId, List<ResourceId>> modules) {
        return new KeyTable(List.copyOf(files), incomplete, Map.copyOf(modules));
    }

    /**
     * Adds a path to the tree.
     *
     * @param path the path
     * @param rank rank of the file
     * @param local whether only this file sees it
     * @param item the definition, or {@code null} for a section header
     */
    private void mark(@NotNull final XiniPath path, final int rank, final boolean local, @Nullable final Item item) {
        Node node = this.root;
        final List<String> segments = path.segments();
        for (int index = 0; index < segments.size(); index++) {
            (local ? node.localSections : node.sections).set(rank);
            node = node.children.computeIfAbsent(segments.get(index), _ -> new Node());
        }
        if (item == null) {
            (local ? node.localSections : node.sections).set(rank);
        } else {
            (local ? node.localKeys : node.keys).set(rank);
            node.items.add(new Placed(rank, item));
        }
    }

    /**
     * Returns the files in rank order.
     *
     * @return an immutable list
     */
    @NotNull
    @Unmodifiable
    public List<FileKeys> files() {
        return this.files;
    }

    /**
     * Resolves a path greedily.
     *
     * @param viewer the file that contains the path
     * @param only the file that has to define the path, which for the file that stands for a module of several files
     *             means any of its files, or {@code null} for every visible file
     * @param segments the absolute path, whose leading {@code base} segments name a section that exists
     * @param base number of leading segments that the anchor stands for
     * @return the longest prefix of at least {@code base} segments that names a key or a section
     */
    @NotNull
    Hit find(@NotNull final ResourceId viewer, @Nullable final ResourceId only, @NotNull final List<String> segments,
             final int base) {
        final Integer rank = this.ranks.get(viewer);
        final Integer single = only == null ? null : this.ranks.get(only);
        if (rank == null || (only != null && single == null)) {
            return new Hit(base, false, false, Names.NONE);
        }
        final BitSet seen;
        final boolean own;
        if (single == null) {
            seen = this.visible.get(rank);
            own = true;
        } else {
            seen = this.defining(only, single);
            own = seen.get(rank);
        }
        Node node = this.root;
        Hit best = new Hit(base, false, false, Names.NONE);
        Node bestNode = base == 0 ? this.root : null;
        for (int length = 1; length <= segments.size(); length++) {
            node = node.children.get(segments.get(length - 1));
            if (node == null) {
                break;
            }
            final boolean ownKey = own && node.localKeys.get(rank);
            final boolean key = length > 0 && (node.keys.intersects(seen) || ownKey);
            if (length == base) {
                bestNode = node;
            } else if (length > base && (key || node.isSection(seen, own, rank))) {
                best = new Hit(length, key, key && ownKey && !node.keys.get(rank), Names.NONE);
                bestNode = node;
            }
        }
        return bestNode == null ? best
                : new Hit(best.length(), best.key(), best.local(), new Names(bestNode, seen, own, rank));
    }

    /**
     * Returns the ranks of the files that may define what a path through a file names.
     *
     * @param only the file the path names
     * @param rank its rank
     * @return the files of the module that the file stands for, else the file alone; not to be changed
     * @since 0.2.0
     */
    @NotNull
    private BitSet defining(@NotNull final ResourceId only, final int rank) {
        final BitSet members = this.modules.get(only);
        if (members != null) {
            return members;
        }
        final BitSet single = new BitSet();
        single.set(rank);
        return single;
    }

    /**
     * Names the file whose definition a path through a module reads.
     *
     * @param viewer the file that contains the path
     * @param only the file the path names
     * @param path absolute path of a key
     * @return the highest file of the module with a public definition; {@code only} for a module of one file and when
     *         no file has one
     * @since 0.2.0
     */
    @NotNull
    ResourceId definer(@NotNull final ResourceId viewer, @NotNull final ResourceId only,
                       @NotNull final XiniPath path) {
        final BitSet members = this.modules.get(only);
        if (members == null) {
            return only;
        }
        ResourceId result = only;
        for (final Placed placed : this.definitions(path)) {
            final ResourceId file = this.files.get(placed.rank()).file();
            if (members.get(placed.rank()) && (!placed.item().local() || file.equals(viewer))) {
                result = file;
            }
        }
        return result;
    }

    /**
     * Finds the definition that a target selects.
     *
     * @param path absolute path of a key
     * @param file the defining file, or {@code null} for the highest public definition
     * @return the definition with its rank, or {@code null} if there is none
     */
    @Nullable
    Placed definition(@NotNull final XiniPath path, @Nullable final ResourceId file) {
        Placed result = null;
        for (final Placed placed : this.definitions(path)) {
            if (file == null ? !placed.item().local() : this.files.get(placed.rank()).file().equals(file)
                    && (result == null || !placed.item().local())) {
                result = placed;
            }
        }
        return result;
    }

    /**
     * Finds the highest public definition that the override rules did not refuse.
     *
     * <p>Only a refused function or check is passed over: a refused value stays what it is, and the load fails with
     * the refusal.
     *
     * @param path absolute path of a key
     * @param refusals the refused definitions
     * @return the definition with its rank, or {@code null} if there is none
     */
    @Nullable
    Placed standing(@NotNull final XiniPath path, @NotNull final OverrideKinds.Refusals refusals) {
        Placed result = null;
        for (final Placed placed : this.definitions(path)) {
            final Kind kind = placed.item().kind();
            final boolean script = kind != Kind.DATA && kind != Kind.COMPUTED;
            if (!placed.item().local() && !(script && refusals.contains(placed.rank(), path))) {
                result = placed;
            }
        }
        return result;
    }

    /**
     * Lists every definition of a path.
     *
     * @param path absolute path of a key
     * @return the definitions by ascending rank, local ones included
     */
    @NotNull
    @Unmodifiable
    public List<Placed> definitions(@NotNull final XiniPath path) {
        Node node = this.root;
        for (final String segment : path.segments()) {
            node = node.children.get(segment);
            if (node == null) {
                return List.of();
            }
        }
        return List.copyOf(node.items);
    }

    /**
     * Returns the rank of a file.
     *
     * @param file the file
     * @return the rank, or {@code -1} for a file outside the load
     */
    public int rank(@NotNull final ResourceId file) {
        return this.ranks.getOrDefault(file, -1);
    }

    /**
     * Reports whether a visible file defines a path in a branch that is not active.
     *
     * @param viewer the file that contains the path
     * @param only the file that has to define the path, as in
     *             {@link #find(ResourceId, ResourceId, List, int)}, or {@code null} for every visible file
     * @param path the path
     * @return {@code true} if a definition that is not {@code local} exists there
     */
    boolean isInactive(@NotNull final ResourceId viewer, @Nullable final ResourceId only,
                       @NotNull final XiniPath path) {
        final Integer rank = this.ranks.get(only == null ? viewer : only);
        if (rank == null) {
            return false;
        }
        if (only != null) {
            return this.defining(only, rank).stream().anyMatch(index -> this.inactive.get(index).contains(path));
        }
        return this.visible.get(rank).stream().anyMatch(index -> this.inactive.get(index).contains(path));
    }

    /**
     * Reports whether a path can be missing because its file was not read to the end.
     *
     * @param viewer the file that contains the path
     * @return {@code true} if a visible file or the include graph is cut off
     */
    boolean isIncomplete(@NotNull final ResourceId viewer) {
        final Integer rank = this.ranks.get(viewer);
        return this.incomplete || rank == null
                || this.visible.get(rank).stream().anyMatch(index -> this.files.get(index).truncated());
    }

    /**
     * Compares the files and their paths.
     *
     * @param other the other value
     * @return whether both tables answer alike
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final KeyTable that && this.incomplete == that.incomplete
                && this.files.equals(that.files) && this.modules.equals(that.modules));
    }

    /**
     * Hashes the files and their paths.
     *
     * @return the structural hash
     */
    @Override
    public int hashCode() {
        return 31 * (31 * this.files.hashCode() + this.modules.hashCode()) + Boolean.hashCode(this.incomplete);
    }

    /**
     * Describes the table by its size.
     *
     * @return the number of files
     */
    @NotNull
    @Override
    public String toString() {
        return "KeyTable[files=" + this.files.size() + ", incomplete=" + this.incomplete + "]";
    }

    /**
     * Classifies a definition.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {
        /**
         * A written value, or a requirement without one.
         */
        DATA,
        /**
         * A computed value.
         */
        COMPUTED,
        /**
         * A function.
         */
        FUNCTION,
        /**
         * A function that may change keys.
         */
        MUT_FUNCTION,
        /**
         * A check.
         */
        CHECK;

        /**
         * Reports whether the definition is a function of either form.
         *
         * @return {@code true} for a function
         */
        public boolean isFunction() {
            return this == FUNCTION || this == MUT_FUNCTION;
        }
    }

    /**
     * Describes what one file defines at one path.
     *
     * @param path the path
     * @param kind what the definition is
     * @param local whether only the defining file sees it
     * @param secret whether the definition is secret by itself or by a section of any file
     * @param declaredSecret whether the own file says {@code secret}, on the definition or on a header around it
     * @param deprecated deprecation message of a function, empty without a readable one, or {@code null}
     * @param readOnly whether a script cannot write the key
     * @param dependent whether the value of a computed key names another key or item, so that it can depend on one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Item(@NotNull XiniPath path,
            @NotNull Kind kind, boolean local, boolean secret, boolean declaredSecret, @Nullable String deprecated,
            boolean readOnly, boolean dependent) {

        /**
         * Validates the references.
         *
         * @throws NullPointerException if {@code path} or {@code kind} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Item {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(kind, "kind");
        }

        /**
         * Compares the components.
         *
         * @param other the other object
         * @return {@code true} for equal components
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof final Item that && this.path.equals(that.path)
                    && this.kind == that.kind && this.local == that.local && this.secret == that.secret
                    && this.declaredSecret == that.declaredSecret && Objects.equals(this.deprecated, that.deprecated)
                    && this.readOnly == that.readOnly && this.dependent == that.dependent;
        }

        /**
         * Hashes the components without the identity hash of the kind.
         *
         * @return a hash that is stable between runs
         */
        @SuppressWarnings("EnumOrdinal")
        @Override
        public int hashCode() {
            int result = 31 * this.path.hashCode() + this.kind.ordinal();
            result = 31 * result + Boolean.hashCode(this.local);
            result = 31 * result + Boolean.hashCode(this.secret);
            result = 31 * result + Boolean.hashCode(this.declaredSecret);
            result = 31 * result + Boolean.hashCode(this.readOnly);
            result = 31 * result + Boolean.hashCode(this.dependent);
            return 31 * result + Objects.hashCode(this.deprecated);
        }
    }

    /**
     * Names a section that a file writes a header for.
     *
     * @param path the path
     * @param local whether every header of this path in the file is {@code local}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Section(@NotNull XiniPath path, boolean local) {

        /**
         * Validates the path.
         *
         * @throws NullPointerException if {@code path} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Section {
            Objects.requireNonNull(path, "path");
        }
    }

    /**
     * Lists what one file contributes.
     *
     * @param file the file
     * @param items at most one public and one local definition per path, sorted by path
     * @param sections written sections, sorted by path
     * @param inactive public paths that only inactive branches of the file define, sorted
     * @param visible ranks of the files that this file sees, ascending
     * @param truncated whether a limit cut the entries of the file
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record FileKeys(@NotNull ResourceId file, @NotNull @Unmodifiable List<Item> items,
                    @NotNull @Unmodifiable List<Section> sections, @NotNull @Unmodifiable List<XiniPath> inactive,
                    @NotNull @Unmodifiable List<Integer> visible, boolean truncated) {

        /**
         * Copies the lists.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public FileKeys {
            Objects.requireNonNull(file, "file");
            items = List.copyOf(items);
            sections = List.copyOf(sections);
            inactive = List.copyOf(inactive);
            visible = List.copyOf(visible);
        }
    }

    /**
     * Couples a definition with the rank of its file.
     *
     * @param rank rank of the file
     * @param item the definition
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Placed(int rank, @NotNull Item item) {
    }

    /**
     * Describes the longest known prefix of a path.
     *
     * @param length number of segments
     * @param key whether the prefix names a key; otherwise it names a section
     * @param local whether the key exists only as a {@code local} entry of the asking file
     * @param next names that can follow the prefix, as far as the asking file sees them
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Hit(int length, boolean key, boolean local, @NotNull Names next) {
    }

    /**
     * Describes one name behind a path, as far as one file sees it.
     *
     * @param name the next segment
     * @param section whether a section has the longer path
     * @param key whether a key has the longer path
     * @param local whether the key exists only as a {@code local} entry of the asking file
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Seen(@NotNull String name, boolean section, boolean key, boolean local) {
    }

    /**
     * Finds similar names behind one path, as far as one file sees them.
     *
     * <p>A lookup examines a bounded number of names, so a load with many misspelled paths costs the number of paths
     * and not the number of paths times the number of keys.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Names {
        /**
         * Most names examined by one lookup.
         */
        private static final int MAX_EXAMINED = 4_096;
        /**
         * Names behind a path that no file knows.
         */
        @NotNull private static final Names NONE = new Names(new Node(), new BitSet(), false, 0);

        /**
         * Node whose longer paths count.
         */
        @NotNull private final Node node;
        /**
         * Files whose public paths count.
         */
        @NotNull private final BitSet seen;
        /**
         * Whether the local paths of the asking file count.
         */
        private final boolean own;
        /**
         * Rank of the asking file.
         */
        private final int rank;

        /**
         * Stores the place and the view of the asking file.
         *
         * @param node node whose longer paths count
         * @param seen files whose public paths count
         * @param own whether the local paths of the asking file count
         * @param rank rank of the asking file
         */
        private Names(@NotNull final Node node, @NotNull final BitSet seen, final boolean own, final int rank) {
            this.node = node;
            this.seen = seen;
            this.own = own;
            this.rank = rank;
        }

        /**
         * Finds a name that differs from another one in case only.
         *
         * @param name the name that does not exist
         * @param budget budget stepped for every examined name
         * @return the name, or {@code null}
         */
        @Nullable
        String ignoringCase(@NotNull final String name, @NotNull final Budget budget) {
            int examined = 0;
            for (final String candidate : this.node.folded().getOrDefault(fold(name), List.of())) {
                if (examined++ == MAX_EXAMINED) {
                    return null;
                }
                budget.step();
                if (this.isVisible(this.node.children.get(candidate))) {
                    return candidate;
                }
            }
            return null;
        }

        /**
         * Lists the first names.
         *
         * @param limit most names returned
         * @param length longest name returned, in UTF-16 units
         * @param budget budget stepped for every examined name
         * @return the names in the order of the definitions
         */
        @NotNull
        List<String> first(final int limit, final int length, @NotNull final Budget budget) {
            final List<String> result = new ArrayList<>();
            int examined = 0;
            for (final Map.Entry<String, Node> child : this.node.children.entrySet()) {
                if (result.size() == limit || examined++ == MAX_EXAMINED) {
                    break;
                }
                budget.step();
                if (child.getKey().length() <= length && this.isVisible(child.getValue())) {
                    result.add(child.getKey());
                }
            }
            return result;
        }

        /**
         * Lists every name with what the asking file sees there.
         *
         * @param budget budget stepped for every examined name
         * @return the names in the order of the table
         * @since 0.2.0
         */
        @NotNull
        List<Seen> all(@NotNull final Budget budget) {
            final List<Seen> result = new ArrayList<>();
            for (final Map.Entry<String, Node> child : this.node.children.entrySet()) {
                budget.step();
                final Node below = child.getValue();
                if (this.isVisible(below)) {
                    final boolean hidden = this.own && below.localKeys.get(this.rank);
                    result.add(new Seen(child.getKey(), below.isSection(this.seen, this.own, this.rank),
                            hidden || below.keys.intersects(this.seen), hidden && !below.keys.get(this.rank)));
                }
            }
            return result;
        }

        /**
         * Reports whether the asking file sees a longer path.
         *
         * @param child node of the longer path
         * @return whether a key or a section exists there for the file
         */
        private boolean isVisible(@NotNull final Node child) {
            return child.keys.intersects(this.seen) || child.isSection(this.seen, this.own, this.rank)
                    || (this.own && child.localKeys.get(this.rank));
        }

        /**
         * Maps names that differ in case only to one text.
         *
         * @param name the name
         * @return the folded name
         */
        @NotNull
        private static String fold(@NotNull final String name) {
            return name.codePoints().map(Character::toUpperCase).map(Character::toLowerCase)
                    .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
        }
    }

    /**
     * Stands for one path in the tree.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Node {
        /**
         * Longer paths by their next segment, in insertion order.
         */
        @NotNull private final Map<String, Node> children = new LinkedHashMap<>(2);
        /**
         * Files with a public definition here.
         */
        @NotNull private final BitSet keys = new BitSet(0);
        /**
         * Files with a local definition here.
         */
        @NotNull private final BitSet localKeys = new BitSet(0);
        /**
         * Files with a public header or a longer public path here.
         */
        @NotNull private final BitSet sections = new BitSet(0);
        /**
         * Files with a local header or a longer local path here.
         */
        @NotNull private final BitSet localSections = new BitSet(0);
        /**
         * Definitions by ascending rank.
         */
        @NotNull private final List<Placed> items = new ArrayList<>(1);
        /**
         * Next segments by their folded name, or {@code null} until a misspelled path needs them.
         */
        @Nullable private volatile Map<String, List<String>> folded;

        /**
         * Creates an empty node.
         */
        Node() {
        }

        /**
         * Reports whether the path is a section for a file.
         *
         * @param seen files whose public paths count
         * @param own whether the local paths of the asking file count
         * @param rank rank of the asking file
         * @return whether a header or a longer path exists
         */
        private boolean isSection(@NotNull final BitSet seen, final boolean own, final int rank) {
            return this.sections.intersects(seen) || (own && this.localSections.get(rank));
        }

        /**
         * Indexes the next segments without their case.
         *
         * <p>The tree does not change after construction, so two threads that build the index at once build equal ones.
         *
         * @return the segments by folded name, in insertion order
         */
        @NotNull
        private Map<String, List<String>> folded() {
            Map<String, List<String>> index = this.folded;
            if (index == null) {
                index = HashMap.newHashMap(this.children.size());
                for (final String name : this.children.keySet()) {
                    index.computeIfAbsent(Names.fold(name), _ -> new ArrayList<>(1)).add(name);
                }
                this.folded = index;
            }
            return index;
        }
    }
}
