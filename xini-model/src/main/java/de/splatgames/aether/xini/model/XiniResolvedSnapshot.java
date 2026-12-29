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

package de.splatgames.aether.xini.model;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.entry.KeyProvenance;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.internal.access.SnapshotAccess;
import de.splatgames.aether.xini.model.internal.entry.SectionIndex;
import de.splatgames.aether.xini.model.internal.merge.LoadedXiniFile;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.LoadKey;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Represents the immutable resolved configuration of one load with provenance.
 *
 * <p>Files are ordered with the root first, then by descending precedence. Entries and paths follow the file order and
 * first occurrence of each path's highest-ranked definition, and lookups are constant time. A failed root produces a
 * not-loaded snapshot with empty files and entries. A truncated snapshot can omit
 * invalid entries while retaining later valid entries. No syntax tree or source text is retained.
 *
 * <h2>Sections</h2>
 * Headers and keys share one path namespace. Written descendants and keys create implicit parent sections, while an
 * entry does not make its own path a section. Immediate children retain the first appearance that proves they exist.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=snapshotSections :
 * final SourceLoader decoder = XiniResolvers.decoder(
 *         StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
 * final ResourceResolver files = XiniResolvers.memory(Map.of("app.xini",
 *         "[server.http]\nport = 8080\n[server]\nhttp.host = \"x\"\n"
 *                 .getBytes(StandardCharsets.UTF_8)), decoder);
 * final ResourceSnapshot resources = XiniResolvers.snapshot(files);
 * final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
 * final LoadKey key = LoadKey.of(found.resource());
 * final QueryEvaluator evaluator = QueryEvaluator.builder()
 *         .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
 *         .build();
 * final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
 * return snapshot.hasSection(XiniPath.of("server")) + " "
 *         + snapshot.childSections(XiniPath.of("server"));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety and performance</h2>
 * Instances are immutable and thread-safe. Iterating entries is linear in {@link #size()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class XiniResolvedSnapshot {

    static {
        SnapshotAccess.register(new Calls());
    }

    /**
     * Load query key.
     */
    @NotNull private final LoadKey load;
    /**
     * Whether the root was read.
     */
    private final boolean loaded;
    /**
     * Whether a limit omitted entries.
     */
    private final boolean truncated;
    /**
     * Files root first and then by descending precedence.
     */
    @NotNull private final List<XiniFile> files;
    /**
     * Entries in first-definition order.
     */
    @NotNull private final List<ResolvedEntry> entries;
    /**
     * Paths in entry order.
     */
    @NotNull private final List<XiniPath> paths;
    /**
     * Written section headers across files in file and document order.
     */
    @NotNull private final List<SectionDeclaration> sectionDeclarations;
    /**
     * Prefix index over entry and section paths.
     */
    @NotNull private final SectionIndex sectionIndex;
    /**
     * Lookup by canonical resource.
     */
    @NotNull private final Map<ResourceId, XiniFile> filesByResource;
    /**
     * Reverse membership lookup.
     */
    @NotNull private final Map<XiniFile, ResourceId> resourcesByFile;
    /**
     * Lookup by normalized path.
     */
    @NotNull private final Map<XiniPath, ResolvedEntry> entriesByPath;
    /**
     * Cached structural hash.
     */
    private final int hash;

    /**
     * Builds immutable ordered indexes without written section headers.
     *
     * @param load load key
     * @param loaded whether the root was read
     * @param truncated whether a limit omitted entries
     * @param files files root first
     * @param entries resolved entries in first-definition order
     * @throws NullPointerException if an argument or element is {@code null}
     * @throws IllegalArgumentException if loaded state and files disagree or a path is duplicated
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public XiniResolvedSnapshot(@NotNull final LoadKey load, final boolean loaded, final boolean truncated,
                         @NotNull final List<XiniFile> files, @NotNull final List<ResolvedEntry> entries) {
        this(load, loaded, truncated, files, entries, List.of());
    }

    /**
     * Builds immutable ordered indexes for one resolved result.
     *
     * @param load load key
     * @param loaded whether the root was read
     * @param truncated whether a limit omitted entries
     * @param files files root first
     * @param entries resolved entries in first-definition order
     * @param sections written section headers in file and document order
     * @throws NullPointerException if an argument or element is {@code null}
     * @throws IllegalArgumentException if loaded state and files disagree or a path is duplicated
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public XiniResolvedSnapshot(@NotNull final LoadKey load, final boolean loaded, final boolean truncated,
                         @NotNull final List<XiniFile> files, @NotNull final List<ResolvedEntry> entries,
                         @NotNull final List<SectionDeclaration> sections) {
        this.load = Objects.requireNonNull(load, "load");
        this.loaded = loaded;
        this.truncated = truncated;
        this.files = List.copyOf(Objects.requireNonNull(files, "files"));
        this.entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
        this.sectionDeclarations = List.copyOf(Objects.requireNonNull(sections, "sections"));
        if (loaded != !this.files.isEmpty()) {
            throw new IllegalArgumentException("a loaded snapshot must have a root file and a failed one must not");
        }
        final LinkedHashMap<ResourceId, XiniFile> byResource = new LinkedHashMap<>();
        final LinkedHashMap<XiniFile, ResourceId> byFile = new LinkedHashMap<>();
        final LinkedHashMap<ResourceId, Integer> fileIndexes = new LinkedHashMap<>();
        int fileIndex = 0;
        for (final XiniFile file : this.files) {
            if (!(file instanceof final LoadedXiniFile loadedFile)) {
                throw new IllegalArgumentException("every file must belong to the model snapshot");
            }
            byResource.put(loadedFile.resource(), file);
            byFile.put(file, loadedFile.resource());
            fileIndexes.put(loadedFile.resource(), fileIndex);
            fileIndex++;
        }
        final LinkedHashMap<XiniPath, ResolvedEntry> byPath = new LinkedHashMap<>();
        final SectionIndex.Builder sectionBuilder = SectionIndex.builder(this.entries.size(),
                this.sectionDeclarations.size());
        int entryIndex = 0;
        for (final ResolvedEntry entry : this.entries) {
            final ResolvedEntry old = byPath.put(entry.path(), entry);
            if (old != null) {
                throw new IllegalArgumentException("resolved entry path occurs twice: " + entry.path());
            }
            sectionBuilder.key(entry.path(), entryOrder(fileIndexes, entry), entryIndex);
            entryIndex++;
        }
        int sectionIndex = 0;
        for (final SectionDeclaration section : this.sectionDeclarations) {
            sectionBuilder.header(section.path(), order(fileIndexes, section.resource(), section.pathSpan().start()),
                    sectionIndex);
            sectionIndex++;
        }
        this.filesByResource = Collections.unmodifiableMap(byResource);
        this.resourcesByFile = Collections.unmodifiableMap(byFile);
        this.entriesByPath = Collections.unmodifiableMap(byPath);
        this.paths = List.copyOf(byPath.keySet());
        this.sectionIndex = sectionBuilder.build();
        this.hash = 31 * (31 * this.load.hashCode() + this.files.hashCode()) + this.entries.hashCode();
    }

    /**
     * Returns the load query key.
     *
     * @return the immutable load key
     */
    @NotNull public LoadKey load() { return this.load; }
    /**
     * Reports whether the root file was read.
     *
     * @return the loaded state
     */
    public boolean isLoaded() { return this.loaded; }
    /**
     * Reports whether a configured limit omitted entries.
     *
     * @return the truncation state
     */
    public boolean isTruncated() { return this.truncated; }
    /**
     * Returns the root file.
     *
     * @return the first file, or {@code null} when not loaded
     */
    @Nullable public XiniFile root() { return this.files.isEmpty() ? null : this.files.getFirst(); }
    /**
     * Returns files with the root first and remaining files by descending precedence.
     *
     * @return the immutable file list
     */
    @NotNull public @Unmodifiable List<XiniFile> files() { return this.files; }

    /**
     * Finds a file by canonical resource identity.
     *
     * @param resource identity to find
     * @return the file descriptor, or {@code null} when absent
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public XiniFile file(@NotNull final ResourceId resource) {
        return this.filesByResource.get(Objects.requireNonNull(resource, "resource"));
    }

    /**
     * Returns the canonical identity retained beside one file descriptor.
     *
     * @param file a file descriptor equal to one retained by this snapshot
     * @return the canonical resource identity
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if no retained file equals {@code file}
     */
    @NotNull
    @Contract(pure = true)
    public ResourceId resource(@NotNull final XiniFile file) {
        final ResourceId resource = this.resourcesByFile.get(Objects.requireNonNull(file, "file"));
        if (resource == null) {
            throw new IllegalArgumentException("the file does not belong to this snapshot");
        }
        return resource;
    }

    /**
     * Returns entries in first-definition order.
     *
     * @return the immutable resolved entry list
     */
    @NotNull public @Unmodifiable List<ResolvedEntry> entries() { return this.entries; }
    /**
     * Returns paths in entry order.
     *
     * @return the immutable path list
     */
    @NotNull public @Unmodifiable List<XiniPath> paths() { return this.paths; }

    /**
     * Returns every written section header across the loaded files.
     *
     * <p>Files follow {@link #files()} and declarations retain document order within each file. Implicit parents are
     * not materialized. A not-loaded snapshot returns an empty list.
     *
     * @return the immutable section-declaration list
     */
    @NotNull
    public @Unmodifiable List<SectionDeclaration> sectionDeclarations() {
        return this.sectionDeclarations;
    }

    /**
     * Reports whether a path denotes an existing section.
     *
     * <p>The root exists exactly for a loaded snapshot. A non-root section exists when a header names it or a
     * descendant, or when an entry lies strictly below it. An entry at {@code path} does not by itself create that
     * section, so a path can be both an entry and a section. The lookup performs two binary searches
     * and costs {@code O(log n * depth)}.
     *
     * @param path normalized path to test
     * @return whether the loaded snapshot contains that section
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Contract(pure = true)
    public boolean hasSection(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        return this.loaded && this.sectionIndex.isSection(path);
    }

    /**
     * Returns existing sections exactly one segment below a parent.
     *
     * <p>Children are distinct and ordered by the first header or entry that makes each child exist, using file order
     * and then source position. A missing parent does not prevent descendants from defining children beneath that path.
     * The operation is linear in the headers and entries below {@code parent} and creates one candidate path per
     * matching declaration.
     *
     * @param parent parent path
     * @return immutable child section paths in first-appearance order, or an empty list when not loaded
     * @throws NullPointerException if {@code parent} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<XiniPath> childSections(@NotNull final XiniPath parent) {
        Objects.requireNonNull(parent, "parent");
        return this.loaded ? this.sectionIndex.children(parent) : List.of();
    }

    /**
     * Finds one resolved entry by normalized path.
     *
     * @param path path to find
     * @return the entry, or {@code null} when absent
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public ResolvedEntry find(@NotNull final XiniPath path) {
        return this.entriesByPath.get(Objects.requireNonNull(path, "path"));
    }

    /**
     * Reports whether one normalized path is present.
     *
     * @param path path to test
     * @return whether an entry exists
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Contract(pure = true)
    public boolean contains(@NotNull final XiniPath path) {
        return this.entriesByPath.containsKey(Objects.requireNonNull(path, "path"));
    }

    /**
     * Returns the number of resolved paths.
     *
     * @return the entry count
     */
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() { return this.entries.size(); }

    /**
     * Compares load, states, files and entries.
     *
     * @param other value to compare
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final XiniResolvedSnapshot that
                && this.loaded == that.loaded && this.truncated == that.truncated && this.load.equals(that.load)
                && this.files.equals(that.files) && this.entries.equals(that.entries)
                && this.sectionDeclarations.equals(that.sectionDeclarations));
    }

    /**
     * Returns the cached load, file and entry hash.
     *
     * @return deterministic structural hash
     */
    @Override public int hashCode() { return this.hash; }

    /**
     * Returns root name and key count without values.
     *
     * @return bounded snapshot summary
     */
    @NotNull
    @Override
    public String toString() {
        if (!this.loaded) {
            return "XiniResolvedSnapshot[" + bounded(this.load.root().displayName()) + ", not loaded]";
        }
        return "XiniResolvedSnapshot[" + bounded(Objects.requireNonNull(this.root(), "root").name()) + ", "
                + this.entries.size() + " keys"
                + (this.sectionDeclarations.isEmpty() ? "" : ", " + this.sectionDeclarations.size() + " sections")
                + (this.truncated ? ", truncated]" : "]");
    }

    /**
     * Finds the earliest file-major occurrence among all provenance declarations.
     *
     * @param indexes file indexes by resource
     * @param entry resolved entry
     * @return minimum file-major appearance rank
     */
    private static long entryOrder(@NotNull final Map<ResourceId, Integer> indexes,
                                   @NotNull final ResolvedEntry entry) {
        long result = Long.MAX_VALUE;
        for (final KeyProvenance provenance : entry.provenance()) {
            final Declaration declaration = provenance.declaration();
            result = Math.min(result, order(indexes, declaration.resource(), declaration.keySpan().start()));
        }
        return result;
    }

    /**
     * Encodes file order and source offset into one nonnegative appearance rank.
     *
     * @param indexes file-index lookup
     * @param resource declaration resource
     * @param offset nonnegative source offset
     * @return file-major appearance rank
     * @throws IllegalArgumentException if {@code resource} is absent from the snapshot
     */
    private static long order(@NotNull final Map<ResourceId, Integer> indexes,
                              @NotNull final ResourceId resource, final int offset) {
        final Integer index = indexes.get(resource);
        if (index == null) {
            throw new IllegalArgumentException("every declaration must belong to a snapshot file");
        }
        return ((long) index << 32) | Integer.toUnsignedLong(offset);
    }

    /**
     * Bounds display text without splitting a surrogate pair.
     *
     * @param value display text
     * @return bounded text
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 60) {
            return value;
        }
        int end = 60;
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }

    /**
     * Gives the model implementation the constructors of {@link XiniResolvedSnapshot}.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Calls implements SnapshotAccess.Calls {

        /**
         * Creates the implementation that {@link SnapshotAccess} holds.
         */
        Calls() {
        }

        /**
         * Creates a snapshot without written section headers.
         *
         * @param load load key
         * @param loaded whether the root was read
         * @param truncated whether a limit omitted entries
         * @param files files root first
         * @param entries resolved entries in first-definition order
         * @return a new immutable snapshot
         * @throws NullPointerException if an argument or element is {@code null}
         * @throws IllegalArgumentException if loaded state and files disagree or a path is duplicated
         */
        @Override
        @NotNull
        public XiniResolvedSnapshot snapshot(@NotNull final LoadKey load, final boolean loaded,
                final boolean truncated, @NotNull final List<XiniFile> files,
                @NotNull final List<ResolvedEntry> entries) {
            return new XiniResolvedSnapshot(load, loaded, truncated, files, entries);
        }

        /**
         * Creates a snapshot with its written section headers.
         *
         * @param load load key
         * @param loaded whether the root was read
         * @param truncated whether a limit omitted entries
         * @param files files root first
         * @param entries resolved entries in first-definition order
         * @param sections written section headers in file and document order
         * @return a new immutable snapshot
         * @throws NullPointerException if an argument or element is {@code null}
         * @throws IllegalArgumentException if loaded state and files disagree or a path is duplicated
         */
        @Override
        @NotNull
        public XiniResolvedSnapshot snapshot(@NotNull final LoadKey load, final boolean loaded,
                final boolean truncated, @NotNull final List<XiniFile> files,
                @NotNull final List<ResolvedEntry> entries, @NotNull final List<SectionDeclaration> sections) {
            return new XiniResolvedSnapshot(load, loaded, truncated, files, entries, sections);
        }
    }
}
