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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.xini.internal.quantity.DeclaredQuantities;
import de.splatgames.aether.xini.internal.quantity.QuantityRecords;
import de.splatgames.aether.xini.internal.read.EntryRead;
import de.splatgames.aether.xini.internal.read.KeyIndex;
import de.splatgames.aether.xini.internal.read.StringRead;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.internal.render.ShownDiagnostic;
import de.splatgames.aether.xini.internal.script.ScriptState;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniOrigin;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.secret.SecretReports;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Retains one immutable model state, frozen live changes, and source lineage needed for later diagnostics.
 *
 * <p>A live publication creates another instance that shares the loaded model, evaluator, diagnostics, source map, and
 * render plan while replacing only the immutable live layer and revision. Readers can therefore retain a state without
 * observing later writes. All value lookup delegates through {@link LiveReads}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PublishedState {

    /**
     * Resolved model snapshot.
     */
    @NotNull
    private final XiniResolvedSnapshot snapshot;

    /**
     * Successful-load diagnostics.
     */
    @NotNull
    private final DiagnosticList diagnostics;

    /**
     * Source-map lineage.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Safe rendering strategy retained from the load.
     */
    @NotNull
    private final RenderPlan plan;

    /**
     * Evaluator that produced the immutable model.
     */
    @NotNull
    private final QueryEvaluator evaluator;

    /**
     * Pending and volatile changes frozen into this publication.
     */
    @NotNull
    private final LiveLayer live;

    /**
     * Read projection across the three value layers.
     */
    @NotNull
    private final LiveReads reads;

    /**
     * Safe projections of successful-load diagnostics.
     */
    @NotNull
    private final List<ShownDiagnostic> warnings;

    /**
     * Positive configuration revision.
     */
    private final long revision;

    /**
     * Lazily built path-order index for loaded subsection listings.
     */
    @Nullable
    private volatile KeyIndex keyIndex;

    /**
     * Lazily collected quantity types of the loaded files.
     */
    @Nullable
    private volatile DeclaredQuantities declaredQuantities;

    /**
     * Quantity records the loader registered.
     */
    @NotNull
    private final QuantityRecords quantityRecords;

    /**
     * Whether {@code getString} refuses a key declared with another type than string.
     *
     * @since 0.2.0
     */
    private final boolean strictStrings;

    /**
     * Scripts of this publication.
     */
    @NotNull
    private final ScriptState scripts;

    /**
     * Creates one initial published state with a fresh evaluator and no live changes.
     *
     * <p>This compatibility constructor is intended for isolated facade tests. Loaded configurations retain the
     * evaluator that produced their model through the evaluator-taking overload.
     *
     * @param snapshot complete loaded snapshot
     * @param diagnostics diagnostics without errors
     * @param sources source-map lineage
     * @param plan safe rendering strategy
     * @param revision positive revision
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code revision} is below one or diagnostics contain an error
     */
    public PublishedState(@NotNull final XiniResolvedSnapshot snapshot,
                          @NotNull final DiagnosticList diagnostics,
                          @NotNull final SourceMap sources,
                          @NotNull final RenderPlan plan,
                          @Range(from = 1, to = Long.MAX_VALUE) final long revision) {
        this(snapshot, diagnostics, sources, plan, QueryEvaluator.create(), LiveLayer.empty(),
                QuantityRecords.empty(), revision, ScriptState.NONE);
    }

    /**
     * Creates one initial published state using the load evaluator and no live changes.
     *
     * @param snapshot complete loaded snapshot
     * @param diagnostics diagnostics without errors
     * @param sources source-map lineage
     * @param plan safe rendering strategy
     * @param evaluator evaluator that produced the model
     * @param revision positive revision
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code revision} is below one or diagnostics contain an error
     */
    public PublishedState(@NotNull final XiniResolvedSnapshot snapshot,
                          @NotNull final DiagnosticList diagnostics,
                          @NotNull final SourceMap sources,
                          @NotNull final RenderPlan plan,
                          @NotNull final QueryEvaluator evaluator,
                          @Range(from = 1, to = Long.MAX_VALUE) final long revision) {
        this(snapshot, diagnostics, sources, plan, evaluator, QuantityRecords.empty(), revision);
    }

    /**
     * Creates one initial published state using the load evaluator, the loader's quantity records and no live changes.
     *
     * @param snapshot complete loaded snapshot
     * @param diagnostics diagnostics without errors
     * @param sources source-map lineage
     * @param plan safe rendering strategy
     * @param evaluator evaluator that produced the model
     * @param quantityRecords quantity records the loader registered
     * @param revision positive revision
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code revision} is below one or diagnostics contain an error
     */
    public PublishedState(@NotNull final XiniResolvedSnapshot snapshot,
                          @NotNull final DiagnosticList diagnostics,
                          @NotNull final SourceMap sources,
                          @NotNull final RenderPlan plan,
                          @NotNull final QueryEvaluator evaluator,
                          @NotNull final QuantityRecords quantityRecords,
                          @Range(from = 1, to = Long.MAX_VALUE) final long revision) {
        this(snapshot, diagnostics, sources, plan, evaluator, quantityRecords, revision, ScriptState.NONE);
    }

    /**
     * Creates one initial published state using the load evaluator, the loader's quantity records, the scripts of the
     * load and no live changes.
     *
     * @param snapshot complete loaded snapshot
     * @param diagnostics diagnostics without errors
     * @param sources source-map lineage
     * @param plan safe rendering strategy
     * @param evaluator evaluator that produced the model
     * @param quantityRecords quantity records the loader registered
     * @param revision positive revision
     * @param scripts scripts of the load, {@link ScriptState#NONE} when no file runs scripts
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code revision} is below one or diagnostics contain an error
     */
    public PublishedState(@NotNull final XiniResolvedSnapshot snapshot,
                          @NotNull final DiagnosticList diagnostics,
                          @NotNull final SourceMap sources,
                          @NotNull final RenderPlan plan,
                          @NotNull final QueryEvaluator evaluator,
                          @NotNull final QuantityRecords quantityRecords,
                          @Range(from = 1, to = Long.MAX_VALUE) final long revision,
                          @NotNull final ScriptState scripts) {
        this(snapshot, diagnostics, sources, plan, evaluator, LiveLayer.empty(), quantityRecords, revision, scripts);
    }

    /**
     * Stores one complete immutable publication.
     *
     * @param snapshot complete loaded snapshot
     * @param diagnostics diagnostics without errors
     * @param sources source-map lineage
     * @param plan safe rendering strategy
     * @param evaluator evaluator that produced the model
     * @param live frozen live changes
     * @param quantityRecords quantity records the loader registered
     * @param revision positive revision
     * @param scripts scripts of the publication
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code revision} is below one or diagnostics contain an error
     */
    private PublishedState(@NotNull final XiniResolvedSnapshot snapshot,
                           @NotNull final DiagnosticList diagnostics,
                           @NotNull final SourceMap sources,
                           @NotNull final RenderPlan plan,
                           @NotNull final QueryEvaluator evaluator,
                           @NotNull final LiveLayer live,
                           @NotNull final QuantityRecords quantityRecords,
                           @Range(from = 1, to = Long.MAX_VALUE) final long revision,
                           @NotNull final ScriptState scripts) {
        this(snapshot, diagnostics, sources, plan, evaluator, live,
                Objects.requireNonNull(plan, "plan").show(Objects.requireNonNull(diagnostics, "diagnostics")),
                revision, null, null, quantityRecords, scripts, false);
    }

    /**
     * Stores one publication while sharing loaded-state projections.
     *
     * @param snapshot complete loaded snapshot
     * @param diagnostics diagnostics without errors
     * @param sources source-map lineage
     * @param plan safe rendering strategy
     * @param evaluator evaluator that produced the model
     * @param live frozen live changes
     * @param warnings safe successful-load diagnostic projections
     * @param revision positive revision
     * @param keyIndex already-built loaded path index, or {@code null}
     * @param declaredQuantities already-collected quantity types, or {@code null}
     * @param quantityRecords quantity records the loader registered
     * @param scripts scripts of the publication
     * @param strictStrings whether {@code getString} refuses a key declared with another type
     * @throws NullPointerException if a required reference argument is {@code null}
     * @throws IllegalArgumentException if {@code revision} is below one or diagnostics contain an error
     */
    private PublishedState(@NotNull final XiniResolvedSnapshot snapshot,
                           @NotNull final DiagnosticList diagnostics,
                           @NotNull final SourceMap sources,
                           @NotNull final RenderPlan plan,
                           @NotNull final QueryEvaluator evaluator,
                           @NotNull final LiveLayer live,
                           @NotNull final List<ShownDiagnostic> warnings,
                           @Range(from = 1, to = Long.MAX_VALUE) final long revision,
                           @Nullable final KeyIndex keyIndex,
                           @Nullable final DeclaredQuantities declaredQuantities,
                           @NotNull final QuantityRecords quantityRecords,
                           @NotNull final ScriptState scripts,
                           final boolean strictStrings) {
        this.strictStrings = strictStrings;
        this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.sources = Objects.requireNonNull(sources, "sources");
        this.plan = Objects.requireNonNull(plan, "plan");
        this.evaluator = Objects.requireNonNull(evaluator, "evaluator");
        this.live = Objects.requireNonNull(live, "live");
        if (diagnostics.hasErrors()) {
            throw new IllegalArgumentException("a published state cannot contain errors");
        }
        this.warnings = Objects.requireNonNull(warnings, "warnings");
        if (revision < 1L) {
            throw new IllegalArgumentException("revision must be at least 1: " + revision);
        }
        this.revision = revision;
        this.reads = new LiveReads(snapshot, live, evaluator, this::keyIndex);
        this.keyIndex = keyIndex;
        this.declaredQuantities = declaredQuantities;
        this.quantityRecords = Objects.requireNonNull(quantityRecords, "quantityRecords");
        this.scripts = Objects.requireNonNull(scripts, "scripts");
    }

    /**
     * Returns a new publication with another live layer and a one-step revision increment.
     *
     * @param replacement replacement live layer
     * @return this state when the layer is equal, otherwise a new state
     * @throws NullPointerException if {@code replacement} is {@code null}
     * @throws IllegalStateException if the revision cannot be incremented
     */
    @NotNull
    public PublishedState withLive(@NotNull final LiveLayer replacement) {
        Objects.requireNonNull(replacement, "replacement");
        if (this.live.equals(replacement)) {
            return this;
        }
        if (this.revision == Long.MAX_VALUE) {
            throw new IllegalStateException("the configuration revision cannot exceed " + Long.MAX_VALUE);
        }
        return new PublishedState(this.snapshot, this.diagnostics, this.sources, this.plan, this.evaluator,
                replacement, this.warnings, this.revision + 1L, this.keyIndex,
                this.declaredQuantities, this.quantityRecords, this.relayered(replacement),
                this.strictStrings);
    }

    /**
     * Returns this loaded state with another live layer and an explicitly given revision.
     *
     * <p>Saving uses this to replace the loaded files without publishing a change: the current values stay the same,
     * so the revision does too.
     *
     * @param number revision of the result
     * @param replacement live layer of the result
     * @return a new state sharing everything that was loaded
     * @throws NullPointerException if {@code replacement} is {@code null}
     * @throws IllegalArgumentException if {@code number} is less than one
     */
    @NotNull
    public PublishedState continuing(@Range(from = 1, to = Long.MAX_VALUE) final long number,
                                     @NotNull final LiveLayer replacement) {
        return new PublishedState(this.snapshot, this.diagnostics, this.sources, this.plan, this.evaluator,
                Objects.requireNonNull(replacement, "replacement"), this.warnings, number, this.keyIndex,
                this.declaredQuantities, this.quantityRecords, this.relayered(replacement),
                this.strictStrings);
    }

    /**
     * Returns this publication with other scripts, the same values and the same revision.
     *
     * <p>A change uses this to publish the scripts its checks ran against, so the keys they forced stay settled and
     * what each check read is recorded.
     *
     * @param replacement scripts of the same snapshot and live changes
     * @return a new state that shares everything else with this one
     * @throws NullPointerException if {@code replacement} is {@code null}
     */
    @NotNull
    public PublishedState withScripts(@NotNull final ScriptState replacement) {
        return new PublishedState(this.snapshot, this.diagnostics, this.sources, this.plan, this.evaluator, this.live,
                this.warnings, this.revision, this.keyIndex, this.declaredQuantities, this.quantityRecords,
                Objects.requireNonNull(replacement, "replacement"), this.strictStrings);
    }

    /**
     * Returns this publication with the strict string reads of the loader switched on or off.
     *
     * @param strict whether {@code getString} refuses a key declared with another type than string
     * @return this state when nothing changes, otherwise a state with the same values and revision
     * @since 0.2.0
     */
    @NotNull
    public PublishedState withStrictStrings(final boolean strict) {
        if (strict == this.strictStrings) {
            return this;
        }
        return new PublishedState(this.snapshot, this.diagnostics, this.sources, this.plan, this.evaluator, this.live,
                this.warnings, this.revision, this.keyIndex, this.declaredQuantities, this.quantityRecords,
                this.scripts, strict);
    }

    /**
     * Reports whether {@code getString} refuses a key declared with another type than string.
     *
     * @return the strict string reads flag
     * @since 0.2.0
     */
    public boolean strictStrings() {
        return this.strictStrings;
    }

    /**
     * Names the paths at which this publication differs from an earlier one of the same snapshot.
     *
     * @param earlier publication of the same snapshot with other live changes
     * @return each changed path and, for a key that appeared or disappeared, every ancestor section, in first-seen
     *         order; empty when the live changes are equal
     * @throws NullPointerException if {@code earlier} is {@code null}
     */
    @NotNull
    public @Unmodifiable Set<XiniPath> changesSince(@NotNull final PublishedState earlier) {
        Objects.requireNonNull(earlier, "earlier");
        if (earlier.live.equals(this.live)) {
            return Set.of();
        }
        return ScriptState.changed(earlier.reads, this.reads, earlier.live, this.live);
    }

    /**
     * Derives the scripts of a publication of this snapshot with other live changes.
     *
     * <p>The cells of the result see the live changes, and those that read a changed key or a section in which a key
     * appeared or disappeared are dropped, so every computed read equals a fresh evaluation of the new values.
     *
     * @param replacement live changes of the publication
     * @return the scripts of the publication; this state's own when the changes are equal or no script runs
     */
    @NotNull
    private ScriptState relayered(@NotNull final LiveLayer replacement) {
        if (!this.scripts.runsScripts() || this.live.equals(replacement)) {
            return this.scripts;
        }
        return this.scripts.relayer(this.reads, new LiveReads(this.snapshot, replacement, this.evaluator,
                this::keyIndex), this.live, replacement);
    }

    /**
     * Returns the resolved model snapshot.
     *
     * @return the complete immutable loaded snapshot
     */
    @NotNull
    public XiniResolvedSnapshot snapshot() {
        return this.snapshot;
    }

    /**
     * Returns the scripts of this publication.
     *
     * @return the memo cells and executor of the computed keys, {@link ScriptState#NONE} when no file runs scripts
     */
    @NotNull
    public ScriptState scripts() {
        return this.scripts;
    }

    /**
     * Returns diagnostics retained from the successful load.
     *
     * @return the immutable diagnostic list
     */
    @NotNull
    public DiagnosticList diagnostics() {
        return this.diagnostics;
    }

    /**
     * Returns the source lineage used by diagnostic spans.
     *
     * @return the source map
     */
    @NotNull
    public SourceMap sources() {
        return this.sources;
    }

    /**
     * Returns the safe rendering strategy retained from the load.
     *
     * @return immutable rendering plan
     */
    @NotNull
    public RenderPlan plan() {
        return this.plan;
    }

    /**
     * Returns the evaluator retained with the loaded model.
     *
     * @return load evaluator
     */
    @NotNull
    public QueryEvaluator evaluator() {
        return this.evaluator;
    }

    /**
     * Reports whether a file of the load writes {@code secret}, before a key, a function, a field or anywhere else.
     *
     * <p>A load for which this is {@code false} holds no secret that a script could read. It is the question to ask
     * where the scripts were never analysed, as under script mode {@code text}.
     *
     * @return whether the load declares, or may declare, something secret
     * @since 0.2.0
     */
    public boolean writesSecret() {
        return SecretReports.writtenSecret(
                this.evaluator.get(XiniModelQueries.SOURCE_GRAPH, this.snapshot.load()),
                DiagnosticList.of(List.of()), Cancellation.NONE);
    }

    /**
     * Returns the frozen live layer.
     *
     * @return immutable pending and volatile state
     */
    @NotNull
    public LiveLayer live() {
        return this.live;
    }

    /**
     * Returns safe projections of successful-load diagnostics.
     *
     * @return immutable warning and note projections in report order
     */
    @NotNull
    @Unmodifiable
    public List<ShownDiagnostic> warnings() {
        return this.warnings;
    }

    /**
     * Reads one path through volatile, pending, and loaded layers.
     *
     * @param path absolute path
     * @return classified read
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    public EntryRead read(@NotNull final XiniPath path) {
        return this.reads.read(path);
    }

    /**
     * Reads one string view through volatile, pending, and loaded layers.
     *
     * @param path absolute path
     * @return classified string view
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    public StringRead string(@NotNull final XiniPath path) {
        return this.reads.string(path);
    }

    /**
     * Reports whether a path is an entry or live section.
     *
     * @param path absolute path
     * @return whether either shape exists
     * @throws NullPointerException if {@code path} is {@code null}
     */
    public boolean has(@NotNull final XiniPath path) {
        return this.reads.has(path);
    }

    /**
     * Reports whether a path is a valued entry.
     *
     * @param path absolute path
     * @return valued-entry flag
     * @throws NullPointerException if {@code path} is {@code null}
     */
    public boolean hasKey(@NotNull final XiniPath path) {
        return this.reads.hasKey(path);
    }

    /**
     * Reports whether a path is a live section.
     *
     * @param path absolute path
     * @return section-presence flag
     * @throws NullPointerException if {@code path} is {@code null}
     */
    public boolean hasSection(@NotNull final XiniPath path) {
        return this.reads.hasSection(path);
    }

    /**
     * Returns immediate live child sections.
     *
     * @param path absolute section path
     * @return immutable child paths in deterministic order
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<XiniPath> childSections(@NotNull final XiniPath path) {
        return this.reads.childSections(path);
    }

    /**
     * Returns classified entries below a section.
     *
     * @param path absolute section path
     * @return immutable reads in deterministic order
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<EntryRead> entriesBelow(@NotNull final XiniPath path) {
        return this.reads.entriesBelow(path);
    }

    /**
     * Returns the visible origin at one path.
     *
     * @param path absolute entry path
     * @return loaded or synthetic origin
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if no visible entry exists
     */
    @NotNull
    public XiniOrigin origin(@NotNull final XiniPath path) {
        return this.reads.origin(path);
    }

    /**
     * Returns the loaded value before live changes.
     *
     * @param path absolute path
     * @return loaded value, still secret-wrapped, or {@code null}
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    public XiniValue fileValue(@NotNull final XiniPath path) {
        return this.reads.fileValue(path);
    }

    /**
     * Reports whether a path differs from the loaded snapshot.
     *
     * @param path absolute path
     * @return modification flag
     * @throws NullPointerException if {@code path} is {@code null}
     */
    public boolean isModified(@NotNull final XiniPath path) {
        return this.reads.isModified(path);
    }

    /**
     * Returns the loaded entry at a path.
     *
     * @param path absolute path
     * @return loaded entry or {@code null}
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    public ResolvedEntry resolvedEntry(@NotNull final XiniPath path) {
        return this.reads.resolvedEntry(path);
    }

    /**
     * Returns the path-order index, building it on the first loaded subsection listing.
     *
     * <p>A concurrent first call may build equal immutable indexes. Volatile publication keeps one result for later
     * callers, and the benign race avoids synchronization on ordinary reads.
     *
     * @return the immutable index for this state's loaded snapshot
     */
    @NotNull
    public KeyIndex keyIndex() {
        final KeyIndex current = this.keyIndex;
        if (current != null) {
            return current;
        }
        final KeyIndex created = KeyIndex.of(this.snapshot);
        this.keyIndex = created;
        return created;
    }

    /**
     * Returns the already-built loaded path-order index without triggering its construction.
     *
     * <p>Section-listing tests use this narrow observation point to prove that a non-root listing takes the indexed
     * path rather than scanning the complete snapshot. Production callers use {@link #keyIndex()}.
     *
     * @return the published index, or {@code null} when no subsection listing has needed it
     */
    @Nullable
    public KeyIndex cachedKeyIndex() {
        return this.keyIndex;
    }

    /**
     * Returns the quantity records the loader registered.
     *
     * @return immutable registrations, shared by every copy of this state
     */
    @NotNull
    public QuantityRecords quantityRecords() {
        return this.quantityRecords;
    }

    /**
     * Returns the quantity types that the loaded files declare, collecting them on the first call.
     *
     * <p>Live changes never declare a type, so copies of this state share the result. Concurrent first calls may
     * collect equal lists, of which one is kept.
     *
     * @return the immutable list of this state's loaded files
     */
    @NotNull
    public DeclaredQuantities declaredQuantities() {
        return this.declaredQuantities(Cancellation.NONE);
    }

    /**
     * Returns the quantity types that the loaded files declare, collecting them on the first call and checking
     * cancellation once per file while it collects.
     *
     * @param cancellation cooperative cancellation token
     * @return the immutable list of this state's loaded files
     * @throws NullPointerException if {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed while collecting
     */
    @NotNull
    public DeclaredQuantities declaredQuantities(@NotNull final Cancellation cancellation) {
        Objects.requireNonNull(cancellation, "cancellation");
        final DeclaredQuantities current = this.declaredQuantities;
        if (current != null) {
            return current;
        }
        final DeclaredQuantities created = DeclaredQuantities.of(this.evaluator, this.snapshot.load(), cancellation);
        this.declaredQuantities = created;
        return created;
    }

    /**
     * Returns the positive configuration revision.
     *
     * @return the revision
     */
    public @Range(from = 1, to = Long.MAX_VALUE) long revision() {
        return this.revision;
    }

    /**
     * Returns revision and layer counts without file contents or values.
     *
     * @return a bounded state summary
     */
    @NotNull
    @Override
    public String toString() {
        return "PublishedState[revision " + this.revision + ", " + this.snapshot.size() + " loaded, "
                + this.live.pending().size() + " pending, " + this.live.overlaySize() + " volatile]";
    }
}
