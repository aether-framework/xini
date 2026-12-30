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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Indexes the optional module name of every file in one load.
 *
 * <p>Files retain the caller's order. A module is a single file, or a {@link #MODULE_FILE} together with the files it
 * includes itself from its folder or below and that declare the same name. Any other file with a name that is already
 * taken, and names that differ only by ASCII case, are recorded as ordered conflicts. An exact duplicated name
 * deliberately resolves to no file, not even to those that would be a module without the additional one, while each
 * spelling involved in a case-only conflict remains resolvable.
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
 * Construction takes time linear in the caller-held entries, at most {@link #MAX_FILES}, and their includes. Lookup by
 * exact name or resource takes constant expected time and does not iterate an unordered collection into an observable
 * result.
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
     * Exact file name that lets a file unite the files of its folder into one module.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final String MODULE_FILE = "module.xini";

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
     * Derived conflicts in the order of their second entries.
     */
    @NotNull
    private final List<Conflict> conflicts;

    /**
     * Files of each name that is not duplicated, the one that stands for the module first.
     *
     * @since 0.2.0
     */
    @NotNull
    private final Map<ModuleName, List<ResourceId>> filesByName;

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
     * Exact names with claimants that are not one module.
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
     * @param filesByName files of each accepted name
     * @param namesByResource declared-name index
     * @param resources membership index
     * @param duplicated duplicated exact names
     */
    private ModuleTable(@NotNull final List<Entry> files, @NotNull final List<Entry> named,
                        @NotNull final List<ResourceId> unnamed, @NotNull final List<Conflict> conflicts,
                        @NotNull final Map<ModuleName, List<ResourceId>> filesByName,
                        @NotNull final Map<ResourceId, ModuleName> namesByResource,
                        @NotNull final Set<ResourceId> resources, @NotNull final Set<ModuleName> duplicated) {
        this.files = files;
        this.named = named;
        this.unnamed = unnamed;
        this.conflicts = conflicts;
        this.filesByName = filesByName;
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
     * Builds an immutable table of files that include nothing, so that every module is a single file.
     *
     * @param files every file of one load in deterministic order
     * @return a new immutable table
     * @throws NullPointerException if {@code files} or an element is {@code null}
     * @throws IllegalArgumentException if more than {@link #MAX_FILES} entries are supplied or a resource occurs twice
     * @see #of(List, Map)
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ModuleTable of(@NotNull final List<Entry> files) {
        return of(files, Map.of());
    }

    /**
     * Builds an immutable table, unites the files of each module and derives the conflicts.
     *
     * <p>A name with one claimant is a module of one file. A name with several claimants is a module of several files
     * when exactly one of them is named {@link #MODULE_FILE}, and every other one is directly included by it and lies
     * in its folder or below. Otherwise the name is duplicated and belongs to no file at all.
     *
     * <p>An entry contributes at most one conflict as its second side. For a duplicated name the first side is the
     * first claimant named {@link #MODULE_FILE}, or the first claimant when none has this file name. The files that a
     * {@link #MODULE_FILE} takes into its module are not reported.
     *
     * @param files every file of one load in deterministic order
     * @param includes the files each file includes directly, in written order; files without an entry include nothing,
     *         and files that are not in {@code files} are ignored
     * @return a new immutable table
     * @throws NullPointerException if an argument or an element of {@code files} is {@code null}
     * @throws IllegalArgumentException if more than {@link #MAX_FILES} entries are supplied or a resource occurs twice
     * @since 0.2.0
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static ModuleTable of(@NotNull final List<Entry> files,
                                 @NotNull final Map<ResourceId, List<ResourceId>> includes) {
        Objects.requireNonNull(files, "files");
        Objects.requireNonNull(includes, "includes");
        if (files.size() > MAX_FILES) {
            throw new IllegalArgumentException("more than 65536 files");
        }
        final List<Entry> copied = List.copyOf(files);
        final List<Entry> named = new ArrayList<>();
        final List<ResourceId> unnamed = new ArrayList<>();
        final Map<ModuleName, List<Entry>> claimants = new LinkedHashMap<>();
        final Map<ResourceId, ModuleName> namesByResource = new HashMap<>();
        final Set<ResourceId> resources = new HashSet<>();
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
            claimants.computeIfAbsent(name, _ -> new ArrayList<>(1)).add(entry);
        }
        final Map<ModuleName, List<ResourceId>> filesByName = new HashMap<>();
        final Set<ModuleName> duplicated = new HashSet<>();
        final Map<ResourceId, Conflict> reported = new HashMap<>();
        final Map<String, Entry> firstByFolded = new HashMap<>();
        for (final Map.Entry<ModuleName, List<Entry>> claim : claimants.entrySet()) {
            final ModuleName name = claim.getKey();
            final Entry first = unite(claim.getValue(), includes, filesByName, duplicated, reported);
            final Entry folded = firstByFolded.putIfAbsent(name.folded(), first);
            if (folded != null) {
                reported.put(first.resource(), new Conflict(ConflictKind.CASE_ONLY, folded, first));
            }
        }
        final List<Conflict> conflicts = new ArrayList<>(reported.size());
        for (final Entry entry : named) {
            final Conflict conflict = reported.get(entry.resource());
            if (conflict != null) {
                conflicts.add(conflict);
            }
        }
        return new ModuleTable(copied, List.copyOf(named), List.copyOf(unnamed), List.copyOf(conflicts),
                Collections.unmodifiableMap(filesByName), Collections.unmodifiableMap(namesByResource),
                Collections.unmodifiableSet(resources), Collections.unmodifiableSet(duplicated));
    }

    /**
     * Decides which claimants of one exact name are one module.
     *
     * @param claimants every entry with the name in table order, at least one
     * @param includes direct includes by including file
     * @param filesByName receives the files of an accepted module
     * @param duplicated receives a refused name
     * @param reported receives one conflict for each claimant that does not belong to the first one
     * @return the entry that stands for the name, which never has a conflict of its own here
     * @since 0.2.0
     */
    @NotNull
    private static Entry unite(@NotNull final List<Entry> claimants,
                               @NotNull final Map<ResourceId, List<ResourceId>> includes,
                               @NotNull final Map<ModuleName, List<ResourceId>> filesByName,
                               @NotNull final Set<ModuleName> duplicated,
                               @NotNull final Map<ResourceId, Conflict> reported) {
        final ModuleName name = Objects.requireNonNull(claimants.getFirst().name(), "name");
        if (claimants.size() == 1) {
            filesByName.put(name, List.of(claimants.getFirst().resource()));
            return claimants.getFirst();
        }
        final Set<ResourceId> claiming = new HashSet<>();
        final List<Entry> moduleFiles = new ArrayList<>();
        for (final Entry claimant : claimants) {
            claiming.add(claimant.resource());
            if (isModuleFile(claimant.resource())) {
                moduleFiles.add(claimant);
            }
        }
        final Set<ResourceId> members = new LinkedHashSet<>();
        for (final Entry moduleFile : moduleFiles) {
            members.add(moduleFile.resource());
            for (final ResourceId included : includes.getOrDefault(moduleFile.resource(), List.of())) {
                if (claiming.contains(included) && !isModuleFile(included)
                        && pathFromModuleFile(moduleFile.resource(), included) != null) {
                    members.add(included);
                }
            }
        }
        final Entry first = moduleFiles.isEmpty() ? claimants.getFirst() : moduleFiles.getFirst();
        if (moduleFiles.size() == 1 && members.size() == claimants.size()) {
            filesByName.put(name, List.copyOf(members));
            return first;
        }
        duplicated.add(name);
        for (final Entry claimant : claimants) {
            final boolean listed = members.contains(claimant.resource()) && !isModuleFile(claimant.resource());
            if (!listed && !claimant.equals(first)) {
                reported.put(claimant.resource(), new Conflict(ConflictKind.DUPLICATE_NAME, first, claimant));
            }
        }
        return first;
    }

    /**
     * Reports whether a file may include the other files of its module, which only its file name decides.
     *
     * @param file canonical file identity
     * @return whether the last path segment is exactly {@link #MODULE_FILE}
     * @throws NullPointerException if {@code file} is {@code null}
     * @since 0.2.0
     */
    @Contract(pure = true)
    public static boolean isModuleFile(@NotNull final ResourceId file) {
        Objects.requireNonNull(file, "file");
        return file.isHierarchical() && file.canonical().endsWith('/' + MODULE_FILE);
    }

    /**
     * Returns the path that leads from the folder of a {@link #MODULE_FILE} down to another file.
     *
     * @param moduleFile the file whose folder is the folder of the module
     * @param file canonical identity of the other file
     * @return path with {@code /} between its segments, or {@code null} when the file lies neither in the folder nor
     *         below it, or when a {@code .} or {@code ..} segment in its identity leaves that open
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @Nullable
    @Contract(pure = true)
    public static String pathFromModuleFile(@NotNull final ResourceId moduleFile, @NotNull final ResourceId file) {
        Objects.requireNonNull(moduleFile, "moduleFile");
        Objects.requireNonNull(file, "file");
        final ResourceId folder = moduleFile.parent();
        if (folder == null || !file.isHierarchical()) {
            return null;
        }
        final String base = folder.canonical();
        final String canonical = file.canonical();
        if (!base.endsWith("/") || canonical.length() == base.length() || !canonical.startsWith(base)) {
            return null;
        }
        final String path = canonical.substring(base.length());
        for (int start = 0; start <= path.length(); ) {
            final int slash = path.indexOf('/', start);
            final int end = slash < 0 ? path.length() : slash;
            final String segment = path.substring(start, end);
            if (segment.equals(".") || segment.equals("..")) {
                return null;
            }
            start = end + 1;
        }
        return path;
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
     * Finds the file that stands for a module: its only file, or its {@link #MODULE_FILE} when it has several.
     *
     * @param name exact module name
     * @return the file, or {@code null} when the name is absent or duplicated
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public ResourceId find(@NotNull final ModuleName name) {
        Objects.requireNonNull(name, "name");
        final List<ResourceId> members = this.filesByName.get(name);
        return members == null ? null : members.getFirst();
    }

    /**
     * Returns every file of a module.
     *
     * <p>The file that {@link #find(ModuleName)} returns comes first. The others follow in the order in which it
     * includes them, whatever order the load reached them in.
     *
     * @param name exact module name
     * @return immutable ordered files, empty when the name is absent or duplicated
     * @throws NullPointerException if {@code name} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<ResourceId> filesOf(@NotNull final ModuleName name) {
        Objects.requireNonNull(name, "name");
        return this.filesByName.getOrDefault(name, List.of());
    }

    /**
     * Reports whether a file belongs to a module.
     *
     * <p>Declaring the name is not enough: while the name is duplicated, no file belongs to it. What a host or a file
     * grants to a module therefore never reaches a file that merely uses its name.
     *
     * @param name exact module name
     * @param file canonical file identity
     * @return whether {@link #filesOf(ModuleName)} contains the file, in constant expected time
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @Contract(pure = true)
    public boolean isMember(@NotNull final ModuleName name, @NotNull final ResourceId file) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(file, "file");
        return name.equals(this.namesByResource.get(file)) && !this.duplicated.contains(name);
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
     * Reports whether two or more files declare an exact name without being one module.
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
     * Returns conflicts in the table order of their second entries.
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
     * Compares the ordered entries and which of them form modules; the other indexes are derived from both.
     *
     * @param other value to compare
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ModuleTable that && this.files.equals(that.files)
                && this.filesByName.equals(that.filesByName) && this.conflicts.equals(that.conflicts));
    }

    /**
     * Hashes the ordered entries and the files of each module.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        return 31 * this.files.hashCode() + this.filesByName.hashCode();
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
     * Describes one named entry that conflicts with the entry that stands for its name.
     *
     * <p>The first entry stands earlier in the table, unless it is a {@link ModuleTable#MODULE_FILE}: that one stands
     * for its name wherever the load reached it.
     *
     * @param kind exact duplicate or case-only collision
     * @param first entry that stands for the name
     * @param second entry that is reported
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
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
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
