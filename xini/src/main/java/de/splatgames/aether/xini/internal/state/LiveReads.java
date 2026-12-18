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

package de.splatgames.aether.xini.internal.state;

import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.xini.internal.read.EntryRead;
import de.splatgames.aether.xini.internal.read.KeyIndex;
import de.splatgames.aether.xini.internal.read.SnapshotReads;
import de.splatgames.aether.xini.internal.read.StringRead;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.XiniOrigin;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.PendingChange;
import de.splatgames.aether.xini.store.XiniWriteRequest;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Resolves facade reads across a volatile overlay, pending source changes, and a loaded snapshot.
 *
 * <p>The volatile overlay wins, then the pending log, then the loaded model. A pending value targeting an INI-level
 * file
 * is projected through its string view before it reaches facade conversion; secret wrapping is restored after that
 * projection. Insertions append to loaded listing order according to the live layer's first-change order. Every walk is
 * iterative and bounded by model and live-layer limits. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class LiveReads {

    /**
     * Loaded immutable model.
     */
    @NotNull
    private final XiniResolvedSnapshot snapshot;

    /**
     * Frozen live changes.
     */
    @NotNull
    private final LiveLayer live;

    /**
     * Evaluator retained with the snapshot for later query-backed live projections.
     */
    @NotNull
    private final QueryEvaluator evaluator;

    /**
     * Lazy loaded-path index supplied by the owning publication.
     */
    @NotNull
    private final Supplier<KeyIndex> keyIndex;

    /**
     * Creates one read projection.
     *
     * @param snapshot loaded immutable model
     * @param live frozen live changes
     * @param evaluator evaluator that produced the model
     * @param keyIndex lazy shared loaded-path index
     * @throws NullPointerException if an argument is {@code null}
     */
    public LiveReads(@NotNull final XiniResolvedSnapshot snapshot, @NotNull final LiveLayer live,
                     @NotNull final QueryEvaluator evaluator, @NotNull final Supplier<KeyIndex> keyIndex) {
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
        this.live = Objects.requireNonNull(live, "live");
        this.evaluator = Objects.requireNonNull(evaluator, "evaluator");
        this.keyIndex = Objects.requireNonNull(keyIndex, "keyIndex");
    }

    /**
     * Reads one entry through all live layers.
     *
     * @param path absolute path
     * @return classified live read
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    public EntryRead read(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        final ResolvedEntry base = this.snapshot.find(path);
        final boolean section = this.hasSection(path);
        final LiveLayer.Overlay volatileValue = this.live.overlay(path);
        if (volatileValue != null) {
            if (volatileValue.value() == null) {
                return EntryRead.absent(path, base, section, this.iniLevel(base));
            }
            return EntryRead.value(path, base, volatileValue.value(), section, this.iniLevel(base));
        }
        final PendingChange change = this.live.pending().find(path);
        if (change != null) {
            if (change.kind() == XiniWriteRequest.Kind.REMOVE) {
                return EntryRead.absent(path, base, section, this.iniLevel(base));
            }
            final XiniValue value = this.pendingValue(change);
            return EntryRead.value(path, base, value, section, this.iniLevel(change, base));
        }
        return SnapshotReads.read(this.snapshot, path);
    }

    /**
     * Reads the universal string view through all live layers.
     *
     * @param path absolute path
     * @return non-secret string-read branch
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    public StringRead string(@NotNull final XiniPath path) {
        final EntryRead located = this.read(path);
        return switch (located.kind()) {
            case ABSENT -> StringRead.absent(located.isSection());
            case COMPUTED -> StringRead.computed();
            case VALUE -> SnapshotReads.stringOf(located.value(), located.isSection());
        };
    }

    /**
     * Reports whether a path denotes an entry or an existing live section.
     *
     * @param path absolute path
     * @return whether either shape exists
     * @throws NullPointerException if {@code path} is {@code null}
     */
    public boolean has(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        final EntryRead read = this.read(path);
        return read.kind() != EntryRead.Kind.ABSENT || this.hasSection(path)
                || (read.entry() != null && !this.hidden(path));
    }

    /**
     * Reports whether a path denotes an entry with a value.
     *
     * @param path absolute path
     * @return whether a literal or computed value exists
     * @throws NullPointerException if {@code path} is {@code null}
     */
    public boolean hasKey(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        final LiveLayer.Overlay volatileValue = this.live.overlay(path);
        if (volatileValue != null) {
            return volatileValue.value() != null;
        }
        final PendingChange change = this.live.pending().find(path);
        if (change != null) {
            return change.kind() != XiniWriteRequest.Kind.REMOVE;
        }
        return SnapshotReads.hasKey(this.snapshot, path);
    }

    /**
     * Reports whether a live section exists.
     *
     * @param path absolute section path
     * @return whether an explicit loaded section or any visible descendant exists
     * @throws NullPointerException if {@code path} is {@code null}
     */
    public boolean hasSection(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        if (path.isRoot() && this.snapshot.isLoaded()) {
            return true;
        }
        if (this.live.insertedBelow(path)) {
            return true;
        }
        if (!this.live.hidesBelow(path)) {
            return SnapshotReads.hasSection(this.snapshot, path);
        }
        for (final SectionDeclaration declaration : this.snapshot.sectionDeclarations()) {
            if (declaration.path().equals(path) || declaration.path().startsWith(path)) {
                return true;
            }
        }
        for (final ResolvedEntry entry : this.snapshot.entries()) {
            if (!entry.path().equals(path) && entry.path().startsWith(path) && !this.hidden(entry.path())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns immediate child sections in loaded order followed by insertion order.
     *
     * @param path absolute section path
     * @return immutable immediate child paths
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<XiniPath> childSections(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        final Set<XiniPath> result = new LinkedHashSet<>();
        for (final XiniPath child : this.snapshot.childSections(path)) {
            if (this.hasSection(child)) {
                result.add(child);
            }
        }
        for (final XiniPath changed : this.live.paths()) {
            if (changed.length() > path.length() + 1 && changed.startsWith(path) && this.hasKey(changed)) {
                result.add(path.child(changed.segments().get(path.length())));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns loaded entries below a section followed by live insertions.
     *
     * @param path absolute section path
     * @return immutable classified reads in deterministic order
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<EntryRead> entriesBelow(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        final List<EntryRead> result = new ArrayList<>();
        final Set<XiniPath> seen = new LinkedHashSet<>();
        final List<ResolvedEntry> loaded = path.isRoot() ? this.snapshot.entries() : this.keyIndex.get().below(path);
        for (final ResolvedEntry entry : loaded) {
            if (!this.hidden(entry.path())) {
                result.add(this.read(entry.path()));
                seen.add(entry.path());
            }
        }
        for (final XiniPath changed : this.live.paths()) {
            if (changed.startsWith(path) && !changed.equals(path) && !seen.contains(changed)
                    && this.hasKey(changed)) {
                result.add(this.read(changed));
                seen.add(changed);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns the visible origin at one path.
     *
     * @param path absolute entry path
     * @return loaded origin or deterministic synthetic insertion origin
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if the path has no visible entry
     */
    @NotNull
    public XiniOrigin origin(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        final EntryRead located = this.read(path);
        if (located.kind() == EntryRead.Kind.ABSENT) {
            throw new IllegalArgumentException("path has no visible entry: " + path);
        }
        if (located.entry() != null) {
            return located.entry().origin();
        }
        final PendingChange change = this.live.pending().find(path);
        if (change != null && change.kind() == XiniWriteRequest.Kind.INSERT) {
            return XiniOrigin.of(this.file(change.targets().getFirst().file()), 1, 1, false);
        }
        XiniPath section = path.parent();
        while (section != null) {
            for (final SectionDeclaration declaration : this.snapshot.sectionDeclarations()) {
                if (declaration.path().equals(section)) {
                    return XiniOrigin.of(this.file(declaration.resource()), 1, 1, false);
                }
            }
            section = section.parent();
        }
        return XiniOrigin.of(this.snapshot.files().getFirst(), 1, 1, false);
    }

    /**
     * Returns the immutable loaded-model value before live changes.
     *
     * @param path absolute entry path
     * @return classified file value, still secret-wrapped, or {@code null} without a loaded value
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    public XiniValue fileValue(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        final ResolvedEntry entry = this.snapshot.find(path);
        if (entry == null) {
            return null;
        }
        final EntryRead classified = SnapshotReads.classify(entry);
        return classified.kind() == EntryRead.Kind.ABSENT ? null : classified.value();
    }

    /**
     * Returns the graph resource of a file of the loaded snapshot.
     *
     * @param file model file of the snapshot
     * @return its canonical resource
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the file is not part of the snapshot
     */
    @NotNull
    public de.splatgames.aether.nodes.source.ResourceId resource(@NotNull final XiniFile file) {
        return this.snapshot.resource(Objects.requireNonNull(file, "file"));
    }

    /**
     * Reports whether a path differs from the loaded snapshot.
     *
     * @param path absolute path
     * @return whether either live layer carries the path
     * @throws NullPointerException if {@code path} is {@code null}
     */
    public boolean isModified(@NotNull final XiniPath path) {
        return this.live.contains(Objects.requireNonNull(path, "path"));
    }

    /**
     * Returns the loaded entry at a path when one exists.
     *
     * @param path absolute path
     * @return loaded entry or {@code null}
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    public ResolvedEntry resolvedEntry(@NotNull final XiniPath path) {
        return this.snapshot.find(Objects.requireNonNull(path, "path"));
    }

    /**
     * Reports whether a loaded path is hidden or removed by live state.
     *
     * @param path path to inspect
     * @return hidden flag
     */
    private boolean hidden(@NotNull final XiniPath path) {
        final LiveLayer.Overlay volatileValue = this.live.overlay(path);
        if (volatileValue != null) {
            return volatileValue.value() == null;
        }
        final PendingChange change = this.live.pending().find(path);
        return change != null && change.kind() == XiniWriteRequest.Kind.REMOVE;
    }

    /**
     * Applies the INI string-value rule to one pending value.
     *
     * @param change non-removal pending change
     * @return visible pending value with secret status preserved
     * @throws IllegalStateException if the live state or a documented bound forbids the operation
     */
    @NotNull
    private XiniValue pendingValue(@NotNull final PendingChange change) {
        final XiniValue value = Objects.requireNonNull(change.value(), "change.value");
        if (!this.iniLevel(change, this.snapshot.find(change.path()))) {
            return value;
        }
        final StringRead text = SnapshotReads.stringOf(value, false);
        if (text.kind() != StringRead.Kind.VALUE) {
            throw new IllegalStateException("a planned INI value must have a string view");
        }
        final XiniValue projected = new XiniValue.Text(text.text(), XiniType.STRING, text.text());
        return value instanceof XiniValue.Secret ? XiniValue.secret(projected) : projected;
    }

    /**
     * Reports whether one loaded entry belongs to an INI-level file.
     *
     * @param entry loaded entry or null
     * @return defining-level flag
     */
    private boolean iniLevel(@Nullable final ResolvedEntry entry) {
        return entry != null && entry.origin().file().level() == XiniLevel.INI;
    }

    /**
     * Reports whether one pending change targets an INI-level file.
     *
     * @param change pending change
     * @param entry loaded fallback entry or null
     * @return target-level flag
     */
    private boolean iniLevel(@NotNull final PendingChange change, @Nullable final ResolvedEntry entry) {
        if (!change.targets().isEmpty()) {
            return this.file(change.targets().getFirst().file()).level() == XiniLevel.INI;
        }
        return this.iniLevel(entry);
    }

    /**
     * Resolves one graph resource to its model file.
     *
     * @param resource canonical graph resource
     * @return matching model file
     * @throws IllegalStateException if graph and model disagree
     */
    @NotNull
    private XiniFile file(@NotNull final de.splatgames.aether.nodes.source.ResourceId resource) {
        final XiniFile file = this.snapshot.file(resource);
        if (file == null) {
            throw new IllegalStateException("a live change target must belong to the loaded graph");
        }
        return file;
    }

    /**
     * Returns a value-free summary and keeps the evaluator strongly reachable with the snapshot.
     *
     * @return live read summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LiveReads[" + this.snapshot.size() + " loaded, " + this.live.paths().size()
                + " live, evaluator=" + this.evaluator.getClass().getSimpleName() + ']';
    }
}
