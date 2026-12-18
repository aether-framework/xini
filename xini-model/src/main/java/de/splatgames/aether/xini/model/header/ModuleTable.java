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

package de.splatgames.aether.xini.model.header;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Indexes the optional module name of every file in one load.
 *
 * <p>Files retain the caller's order. Exact duplicate names and names that differ only by ASCII case are recorded as
 * ordered conflicts. An exact duplicated name deliberately resolves to no file, while each spelling involved in a
 * case-only conflict remains resolvable.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=moduleTable :
 * final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.xini", "app.base"));
 * final ModuleName name = ModuleName.of("app.base");
 * final ModuleTable table = ModuleTable.of(List.of(
 *         new ModuleTable.Entry(ResourceId.parse("mem:/app.xini"), name, Span.of(unit.id(), 0, 8)),
 *         new ModuleTable.Entry(ResourceId.parse("mem:/legacy.ini"), null, null)));
 * return table.find(name) + " " + table.unnamed().size();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Performance</h2>
 * Construction makes one linear pass over at most {@link #MAX_FILES} caller-held entries. Lookup by exact name or
 * resource takes constant expected time and does not iterate an unordered collection into an observable result.
 *
 * <h2>Thread safety</h2>
 * Instances and their returned collections are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class ModuleTable {

    /**
     * Maximum files represented by one table, equal to the load-graph ceiling.
     */
    public static final int MAX_FILES = 65_536;

    /**
     * Shared table for a load without documents.
     */
    @NotNull
    private static final ModuleTable EMPTY = new ModuleTable(
            List.of(), List.of(), List.of(), List.of(), Map.of(), Map.of(), Set.of(), Set.of());

    /**
     * Every file in deterministic graph order.
     */
    @NotNull
    private final List<Entry> files;

    /**
     * Named file entries in their relative graph order.
     */
    @NotNull
    private final List<Entry> named;

    /**
     * Unnamed identities in their relative graph order.
     */
    @NotNull
    private final List<ResourceId> unnamed;

    /**
     * Derived conflicts in later-entry order.
     */
    @NotNull
    private final List<Conflict> conflicts;

    /**
     * First exact claimant of each name.
     */
    @NotNull
    private final Map<ModuleName, ResourceId> firstByName;

    /**
     * Declared names by named resource.
     */
    @NotNull
    private final Map<ResourceId, ModuleName> namesByResource;

    /**
     * Every represented resource, including unnamed resources.
     */
    @NotNull
    private final Set<ResourceId> resources;

    /**
     * Exact names with at least two claimants.
     */
    @NotNull
    private final Set<ModuleName> duplicated;

    /**
     * Stores defensive immutable copies and completed indexes.
     *
     * @param files every file
     * @param named named entries
     * @param unnamed unnamed identities
     * @param conflicts derived conflicts
     * @param firstByName first exact claimant index
     * @param namesByResource declared-name index
     * @param resources membership index
     * @param duplicated duplicated exact names
     */
    private ModuleTable(@NotNull final List<Entry> files, @NotNull final List<Entry> named,
                        @NotNull final List<ResourceId> unnamed, @NotNull final List<Conflict> conflicts,
                        @NotNull final Map<ModuleName, ResourceId> firstByName,
                        @NotNull final Map<ResourceId, ModuleName> namesByResource,
                        @NotNull final Set<ResourceId> resources, @NotNull final Set<ModuleName> duplicated) {
        this.files = files;
        this.named = named;
        this.unnamed = unnamed;
        this.conflicts = conflicts;
        this.firstByName = firstByName;
        this.namesByResource = namesByResource;
        this.resources = resources;
        this.duplicated = duplicated;
    }

    /**
     * Returns the shared table for a load without files.
     *
     * @return an immutable empty table
     */
    @NotNull
    @Contract(pure = true)
    public static ModuleTable empty() {
        return EMPTY;
    }

    /**
     * Builds an immutable table and derives conflicts in the given order.
     *
     * <p>A later entry contributes at most one conflict. An exact duplicate takes precedence over a case-only conflict,
     * and the first side is always the earliest entry of that exact spelling or ASCII-folded group.
     *
     * @param files every file of one load in deterministic order
     * @return a new immutable table
     * @throws NullPointerException if {@code files} or an element is {@code null}
     * @throws IllegalArgumentException if more than {@link #MAX_FILES} entries are supplied or a resource occurs twice
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ModuleTable of(@NotNull final List<Entry> files) {
        Objects.requireNonNull(files, "files");
        if (files.size() > MAX_FILES) {
            throw new IllegalArgumentException("more than 65536 files");
        }
        final List<Entry> copied = List.copyOf(files);
        final List<Entry> named = new ArrayList<>();
        final List<ResourceId> unnamed = new ArrayList<>();
        final List<Conflict> conflicts = new ArrayList<>();
        final Map<String, Entry> firstByText = new HashMap<>();
        final Map<String, Entry> firstByFolded = new HashMap<>();
        final Map<ModuleName, ResourceId> firstByName = new HashMap<>();
        final Map<ResourceId, ModuleName> namesByResource = new HashMap<>();
        final Set<ResourceId> resources = new HashSet<>();
        final Set<ModuleName> duplicated = new HashSet<>();
        for (final Entry entry : copied) {
            if (!resources.add(entry.resource())) {
                throw new IllegalArgumentException("resource occurs twice: " + named(entry.resource()));
            }
            final ModuleName name = entry.name();
            if (name == null) {
                unnamed.add(entry.resource());
                continue;
            }
            named.add(entry);
            namesByResource.put(entry.resource(), name);
            firstByName.putIfAbsent(name, entry.resource());
            final Entry exact = firstByText.get(name.text());
            if (exact != null) {
                conflicts.add(new Conflict(ConflictKind.DUPLICATE_NAME, exact, entry));
                duplicated.add(name);
                continue;
            }
            final Entry folded = firstByFolded.get(name.folded());
            if (folded != null) {
                conflicts.add(new Conflict(ConflictKind.CASE_ONLY, folded, entry));
                firstByText.put(name.text(), entry);
                continue;
            }
            firstByText.put(name.text(), entry);
            firstByFolded.put(name.folded(), entry);
        }
        return new ModuleTable(copied, List.copyOf(named), List.copyOf(unnamed), List.copyOf(conflicts),
                Collections.unmodifiableMap(firstByName), Collections.unmodifiableMap(namesByResource),
                Collections.unmodifiableSet(resources), Collections.unmodifiableSet(duplicated));
    }

    /**
     * Returns every file in the order supplied at construction.
     *
     * @return immutable ordered entry list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Entry> files() {
        return this.files;
    }

    /**
     * Returns named entries without changing their relative order.
     *
     * @return immutable ordered named-entry list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Entry> named() {
        return this.named;
    }

    /**
     * Returns unnamed resource identities without changing their relative order.
     *
     * @return immutable ordered identity list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<ResourceId> unnamed() {
        return this.unnamed;
    }

    /**
     * Finds the sole file declaring an exact name.
     *
     * @param name exact module name
     * @return the unique claimant, or {@code null} when absent or exactly duplicated
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public ResourceId find(@NotNull final ModuleName name) {
        Objects.requireNonNull(name, "name");
        return this.duplicated.contains(name) ? null : this.firstByName.get(name);
    }

    /**
     * Returns the name declared by a represented resource even when that name is duplicated.
     *
     * @param file canonical file identity
     * @return declared name, or {@code null} for an unnamed or unknown file
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public ModuleName nameOf(@NotNull final ResourceId file) {
        Objects.requireNonNull(file, "file");
        return this.namesByResource.get(file);
    }

    /**
     * Reports whether a resource has an entry in the table.
     *
     * @param file canonical file identity
     * @return whether the file is represented
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @Contract(pure = true)
    public boolean contains(@NotNull final ResourceId file) {
        Objects.requireNonNull(file, "file");
        return this.resources.contains(file);
    }

    /**
     * Reports whether two or more files declare an exact name.
     *
     * @param name exact module name
     * @return whether the exact spelling is duplicated
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Contract(pure = true)
    public boolean isDuplicated(@NotNull final ModuleName name) {
        Objects.requireNonNull(name, "name");
        return this.duplicated.contains(name);
    }

    /**
     * Returns conflicts in the order of their later entries.
     *
     * @return immutable ordered conflict list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Conflict> conflicts() {
        return this.conflicts;
    }

    /**
     * Returns the number of represented files.
     *
     * @return a value from zero through {@link #MAX_FILES}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = MAX_FILES) int size() {
        return this.files.size();
    }

    /**
     * Compares the ordered entry list; conflicts and indexes are derived from it.
     *
     * @param other value to compare
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ModuleTable that && this.files.equals(that.files));
    }

    /**
     * Hashes the ordered entry list.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        return this.files.hashCode();
    }

    /**
     * Returns bounded counts without listing names or identities.
     *
     * @return table summary
     */
    @NotNull
    @Override
    public String toString() {
        return "ModuleTable[" + this.named.size() + " named, " + this.unnamed.size() + " unnamed, "
                + this.conflicts.size() + " conflicts]";
    }

    /**
     * Names a resource for a message: a file by its last path segment, never by the directories above it, any other
     * resource by its canonical form.
     *
     * @param resource the resource
     * @return bounded display text
     */
    @NotNull
    private static String named(@NotNull final ResourceId resource) {
        final String canonical = resource.canonical();
        if (!"file".equals(resource.scheme())) {
            return bounded(canonical);
        }
        return bounded(canonical.substring(Math.max(canonical.lastIndexOf('/'), canonical.lastIndexOf('\\')) + 1));
    }

    /**
     * Truncates a resource identity from the front without splitting a surrogate pair.
     *
     * @param value resource display text
     * @return at most 63 UTF-16 units including a leading ellipsis
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 60) {
            return value;
        }
        int start = value.length() - 60;
        if (Character.isLowSurrogate(value.charAt(start))) {
            start++;
        }
        return "..." + value.substring(start);
    }

    /**
     * Associates one resource with its optional declared module name and exact name-token span.
     *
     * @param resource canonical file identity
     * @param name declared module name, or {@code null}
     * @param nameSpan exact name-token span, non-null exactly when {@code name} is non-null
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record Entry(@NotNull ResourceId resource, @Nullable ModuleName name, @Nullable Span nameSpan) {

        /**
         * Validates resource and name-to-span correspondence.
         *
         * @throws NullPointerException if {@code resource} is {@code null}
         * @throws IllegalArgumentException if exactly one of {@code name} and {@code nameSpan} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Entry {
            Objects.requireNonNull(resource, "resource");
            if ((name == null) != (nameSpan == null)) {
                throw new IllegalArgumentException("name and nameSpan must be present together");
            }
        }

        /**
         * Returns a bounded resource identity followed by the optional module name.
         *
         * @return bounded entry summary
         */
        @NotNull
        @Override
        public String toString() {
            return named(this.resource) + (this.name == null ? " (unnamed)" : " " + this.name.text());
        }
    }

    /**
     * Describes one later named entry that conflicts with an earlier named entry.
     *
     * @param kind exact duplicate or case-only collision
     * @param first earliest conflicting entry
     * @param second later conflicting entry
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record Conflict(@NotNull ConflictKind kind, @NotNull Entry first, @NotNull Entry second) {

        /**
         * Validates that both entries are named and fit the declared conflict kind.
         *
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if an entry is unnamed or the names do not fit {@code kind}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Conflict {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(first, "first");
            Objects.requireNonNull(second, "second");
            if (first.name() == null || second.name() == null) {
                throw new IllegalArgumentException("both conflict entries must be named");
            }
            final boolean fits = switch (kind) {
                case DUPLICATE_NAME -> first.name().equals(second.name());
                case CASE_ONLY -> first.name().differsOnlyByCase(second.name());
            };
            if (!fits) {
                throw new IllegalArgumentException("entries do not fit conflict kind " + kind.name());
            }
        }
    }

    /**
     * Distinguishes exact duplicate names from collisions caused only by ASCII letter case.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum ConflictKind {

        /**
         * Both entries declare the same exact module name.
         */
        DUPLICATE_NAME,

        /**
         * The entries differ in exact spelling but have the same ASCII-folded spelling.
         */
        CASE_ONLY
    }
}
