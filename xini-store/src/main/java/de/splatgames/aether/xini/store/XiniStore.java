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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.store.internal.EditedText;
import de.splatgames.aether.xini.store.internal.Reencoding;
import de.splatgames.aether.xini.store.internal.ReparseCheck;
import de.splatgames.aether.xini.store.internal.TargetLocks;
import de.splatgames.aether.xini.store.internal.TextChange;
import de.splatgames.aether.xini.store.io.AtomicFileWriter;
import de.splatgames.aether.xini.store.io.ChangeProbe;
import de.splatgames.aether.xini.store.io.WriteOutcome;
import de.splatgames.aether.xini.store.io.XiniFileStore;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Plans byte-preserving changes and executes conflict-checked saves through a host file store.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=savePipeline :
 * final SavePlan plan = XiniStore.builder().fileStore(files).paths(paths).build()
 *         .plan(evaluator, load, changes);
 * final SaveResult result = XiniStore.builder().fileStore(files).paths(paths).build()
 *         .save(plan, XiniSaveOptions.defaults());
 * return result.files().getFirst().status();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Planning</h2>
 * A plan applies the immutable change log, reparses each edited file, proves unchanged bytes reproducible and
 * resolves a fresh complete model through file-text query inputs. No bytes are exposed to execution unless all these
 * checks pass. Planning reads only evaluator state and performs no file-store operation.
 *
 * <h2>Execution and conflicts</h2>
 * Saving checks every changed file before the first write. The default refuses external changes; overwrite records the
 * replacement. {@link XiniSaveOptions.Conflict#MERGE} also reports a conflict: a caller reloads, replans its changes
 * and saves the resulting plan. Atomic replacement is used unless an explicitly enabled fallback reports otherwise.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe when the supplied store and path function are thread-safe. Saves that target
 * the same file, identified by its real path, run one after the other inside one class loader, over all instances: the
 * check of a file and its replacement are one step for them, so the later save reports the conflict. Another process,
 * or a host that writes the file itself, is not held back and can still be overwritten between check and replacement.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class XiniStore {

    /**
     * Shared disk-backed store.
     */
    @NotNull
    private static final XiniStore DISK = new XiniStore(XiniFileStore.disk(), ResourceId::toPath);

    /**
     * Raw file operations.
     */
    @NotNull
    private final XiniFileStore fileStore;

    /**
     * Host mapping from canonical resource identity to store path.
     */
    @NotNull
    private final Function<? super ResourceId, ? extends @Nullable Path> paths;

    /**
     * Stores one immutable configuration.
     *
     * @param fileStore raw file operations
     * @param paths resource-to-path mapping
     */
    private XiniStore(@NotNull final XiniFileStore fileStore,
                      @NotNull final Function<? super ResourceId, ? extends @Nullable Path> paths) {
        this.fileStore = fileStore;
        this.paths = paths;
    }

    /**
     * Returns the shared disk store using each file resource's path.
     *
     * @return shared disk-backed instance
     */
    @NotNull
    @Contract(pure = true)
    public static XiniStore disk() {
        return DISK;
    }

    /**
     * Starts an independent mutable builder with disk defaults.
     *
     * @return new builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the raw file store used by save execution.
     *
     * @return configured file store
     */
    @NotNull
    @Contract(pure = true)
    public XiniFileStore fileStore() {
        return this.fileStore;
    }

    /**
     * Plans pending changes without performing file-store I/O.
     *
     * @param evaluator evaluator that owns the completed load
     * @param load completed root load identity
     * @param log immutable pending changes for that load
     * @return verified immutable save plan
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the load is incomplete or lacks its options
     * @throws IllegalArgumentException if the log names a file outside this load
     * @throws RuntimeException if the host path function fails
     */
    @NotNull
    @CheckReturnValue
    public SavePlan plan(@NotNull final QueryEvaluator evaluator, @NotNull final LoadKey load,
                         @NotNull final ChangeLog log) {
        return this.plan(evaluator, load, log, Cancellation.NONE);
    }

    /**
     * Plans pending changes without performing file-store I/O.
     *
     * @param evaluator evaluator that owns the completed load
     * @param load completed root load identity
     * @param log immutable pending changes for that load
     * @param cancellation cooperative cancellation token
     * @return verified immutable save plan
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the load is incomplete or lacks its options
     * @throws IllegalArgumentException if the log names a file outside this load
     * @throws RuntimeException if the host path function fails
     * @throws CancelledException if cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    public SavePlan plan(@NotNull final QueryEvaluator evaluator, @NotNull final LoadKey load,
                         @NotNull final ChangeLog log, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(evaluator, "evaluator");
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(log, "log");
        Objects.requireNonNull(cancellation, "cancellation").checkCancelled();
        final XiniResolvedSnapshot old = evaluator.get(XiniModelQueries.SNAPSHOT, load);
        if (!old.isLoaded() || old.isTruncated()) {
            throw new IllegalStateException("the load did not complete");
        }
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, load);
        final XiniLoadOptions loadOptions = requireOptions(evaluator, load);

        final Map<ResourceId, List<PendingChange>> changesByFile = new HashMap<>();
        final Map<ResourceId, List<XiniPath>> pathsByFile = new HashMap<>();
        int visited = 0;
        for (final PendingChange change : log.changes()) {
            visited = poll(cancellation, visited);
            final Set<ResourceId> seen = new HashSet<>();
            for (final de.splatgames.aether.xini.store.plan.WriteTarget target : change.targets()) {
                final ResourceId resource = target.file();
                if (graph.find(resource) == null) {
                    throw new IllegalArgumentException("the change log names a file outside this load");
                }
                if (seen.add(resource)) {
                    changesByFile.computeIfAbsent(resource, ignored -> new ArrayList<>()).add(change);
                    pathsByFile.computeIfAbsent(resource, ignored -> new ArrayList<>()).add(change.path());
                }
            }
        }
        for (final ResourceId resource : log.files()) {
            if (graph.find(resource) == null) {
                throw new IllegalArgumentException("the change log names a file outside this load");
            }
        }

        final List<SavePlan.FilePlan> files = new ArrayList<>(changesByFile.size());
        final Map<ResourceId, XiniFileImage> prospective = new HashMap<>();
        for (final XiniDocument document : graph.documents()) {
            visited = poll(cancellation, visited);
            final ResourceId resource = document.image().resource();
            final List<PendingChange> fileChanges = changesByFile.get(resource);
            if (fileChanges == null) {
                continue;
            }
            final Path path = this.paths.apply(resource);
            final SavePlan.FilePlan file = planFile(document, fileChanges, pathsByFile.get(resource), path, true,
                    loadOptions.limits().maxFileBytes(), cancellation);
            files.add(file);
            if (file.after() != null) {
                prospective.put(resource, file.after());
            }
        }
        if (files.size() != changesByFile.size()) {
            throw new IllegalArgumentException("the change log names a file outside this load");
        }

        SavePlan.FilePlan root = findFile(files, graph.root().image().resource());
        if (root == null) {
            root = planFile(graph.root(), List.of(), List.of(), null, false,
                    loadOptions.limits().maxFileBytes(), cancellation);
        }
        boolean dirtyErrors = hasFileErrors(files);
        if (!dirtyErrors) {
            final QueryEvaluator freshEvaluator = prospectiveEvaluator(
                    evaluator, load, loadOptions, graph, prospective, cancellation, _ -> { });
            final XiniResolvedSnapshot fresh = freshEvaluator.get(XiniModelQueries.SNAPSHOT, load);
            final List<Diagnostic> oldDiagnostics = evaluator.accumulated(
                    XiniModelQueries.MODEL_CHECK, load, Accumulator.DIAGNOSTICS);
            final List<Diagnostic> freshDiagnostics = freshEvaluator.accumulated(
                    XiniModelQueries.MODEL_CHECK, load, Accumulator.DIAGNOSTICS);
            final Map<ResourceId, XiniLevel> levels = levels(graph);
            final ModelAgreement.Mismatch mismatch = ModelAgreement.check(old, fresh, log, levels,
                    oldDiagnostics, freshDiagnostics, cancellation);
            if (mismatch != null) {
                final XiniDocument mismatchDocument = graph.find(mismatch.file());
                final SavePlan.FilePlan named = findFile(files, mismatch.file());
                final int failureIndex = named == null ? 0 : files.indexOf(named);
                final SavePlan.FilePlan failed = files.get(failureIndex);
                final SourceId sourceId = mismatchDocument == null
                        ? failed.sourceId() : mismatchDocument.unit().id();
                final Diagnostic limit = ModelAgreement.newLimit(oldDiagnostics, freshDiagnostics);
                final Diagnostic diagnostic = limit == null
                        ? SaveReports.valueMismatch(sourceId, mismatch.file(), mismatch.path())
                        : SaveReports.limitExceeded(sourceId, limit);
                final SavePlan.FilePlan replacement = failedPlan(failed, diagnostic);
                files.set(failureIndex, replacement);
                if (root == failed) {
                    root = replacement;
                }
                dirtyErrors = true;
            }
        }

        final List<Diagnostic> diagnostics = new ArrayList<>();
        for (final SavePlan.FilePlan file : files) {
            diagnostics.addAll(file.diagnostics());
        }
        addPendingNotes(diagnostics, log);
        return new SavePlan(load, log, files, root, diagnostics,
                loadOptions.limits().maxFileBytes(), dirtyErrors);
    }

    /**
     * Plans the replacement of one whole file by the text of a document.
     *
     * <p>The plan expects the stored file to be the image of the document, so a document taken before another save or
     * reload is a conflict when the plan is written. It holds one file, or none when the text is that of the image. The
     * text is not checked as configuration: use {@link #prospect} with the planned image. The plan lists no edits and
     * no paths, because the text of secret keys could not be told apart in them.
     *
     * @param evaluator evaluator of a completed load
     * @param load load identity
     * @param document changed document of a file of this load
     * @param cancellation cooperative cancellation token
     * @return plan of that file, with an error when the text cannot be stored in it
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the load lacks its options
     * @throws IllegalArgumentException if the document has no file image, or its file is outside this load
     * @throws RuntimeException if the host path function fails
     * @throws CancelledException if cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    public SavePlan planDocument(@NotNull final QueryEvaluator evaluator, @NotNull final LoadKey load,
                                 @NotNull final XiniDocument document, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(evaluator, "evaluator");
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(cancellation, "cancellation").checkCancelled();
        final XiniFileImage image = document.image();
        if (image == null) {
            throw new IllegalArgumentException("the document was not read from a file");
        }
        final XiniLoadOptions options = requireOptions(evaluator, load);
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, load);
        final XiniDocument loaded = graph.find(image.resource());
        if (loaded == null) {
            throw new IllegalArgumentException("the file of the document is outside this load");
        }
        final int maxBytes = options.limits().maxFileBytes();
        final boolean isRoot = loaded == graph.root();
        final boolean isChanged = !document.text().equals(image.text().asString());
        final List<SavePlan.FilePlan> files = isChanged
                ? List.of(this.planText(loaded.unit().id(), image, document.text(), maxBytes, cancellation))
                : List.of();
        final SavePlan.FilePlan root = isRoot && isChanged ? files.getFirst()
                : planFile(graph.root(), List.of(), List.of(), null, false, maxBytes, cancellation);
        return new SavePlan(load, ChangeLog.empty(), files, root,
                isChanged ? files.getFirst().diagnostics() : List.of(), maxBytes, hasFileErrors(files));
    }

    /**
     * Plans the replacement of the whole text of one file.
     *
     * @param sourceId source identity for reports
     * @param image expected stored image
     * @param text new text, different from that of the image
     * @param maxBytes maximum size of the new file
     * @param cancellation cooperative cancellation token
     * @return dirty file plan, with an error when the text cannot be stored
     */
    @NotNull
    private SavePlan.FilePlan planText(@NotNull final SourceId sourceId, @NotNull final XiniFileImage image,
                                       @NotNull final String text, final int maxBytes,
                                       @NotNull final Cancellation cancellation) {
        final ResourceId resource = image.resource();
        final Path path = this.paths.apply(resource);
        final String reason;
        if (image.origin() == OriginKind.LIBRARY) {
            reason = "the file is part of the XINI standard library";
        } else if (image.origin() == OriginKind.CLASSPATH || image.origin() == OriginKind.HOST) {
            reason = "the file is a class-path or host resource";
        } else if (path == null) {
            reason = "the file has no path in this store";
        } else {
            final String old = image.text().asString();
            final Reencoding.Result encoded = Reencoding.encode(image, old,
                    List.of(TextChange.of(0, old.length(), text)), text, maxBytes, cancellation);
            final byte[] bytes = encoded.bytes();
            if (bytes != null) {
                final XiniFileImage after = XiniFileImage.ofBytes(resource, image.origin(), bytes,
                        new LoadResult.Loaded(SourceText.of(image.text().name(), text, image.bomLength()),
                                image.charset(), false));
                return new SavePlan.FilePlan(resource, sourceId, image, after, path, List.of(), List.of(), true,
                        bytes, List.of());
            }
            reason = switch (Objects.requireNonNull(encoded.failure(), "failure")) {
                case UNENCODABLE -> "the charset " + image.charset().name() + " cannot encode the text";
                case TOO_LARGE -> "the saved file would exceed the limit of " + maxBytes + " bytes";
                case NOT_REPRODUCIBLE -> "the bytes of the file cannot be reproduced in its charset";
            };
        }
        return new SavePlan.FilePlan(resource, sourceId, image, null, path, List.of(), List.of(), true, null,
                List.of(SaveReports.notWritable(sourceId, resource, List.of(), reason)));
    }

    /**
     * Evaluates a load again with other text for some of its files.
     *
     * <p>The returned evaluator has the options and type resolvers of the load and reads every file that is not
     * replaced from the original evaluator. No file is opened, and the original evaluator stays valid and unchanged.
     * Queries of the returned evaluator run when they are asked for and observe the given token.
     *
     * @param evaluator evaluator of a completed load
     * @param load load identity
     * @param replaced new images of files of this load
     * @param cancellation cooperative cancellation token
     * @return fresh evaluator for the same load identity
     * @throws NullPointerException if an argument, a key or a value is {@code null}
     * @throws IllegalStateException if the load lacks its options
     * @throws IllegalArgumentException if {@code replaced} names a file outside this load
     * @throws CancelledException if cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    public static QueryEvaluator prospect(@NotNull final QueryEvaluator evaluator, @NotNull final LoadKey load,
                                          @NotNull final Map<ResourceId, XiniFileImage> replaced,
                                          @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(evaluator, "evaluator");
        Objects.requireNonNull(load, "load");
        return prospect(evaluator, load, requireOptions(evaluator, load).limits(), replaced, cancellation);
    }

    /**
     * Evaluates a load again with other text for some of its files and with other limits.
     *
     * <p>A save that could write only some of its files leaves a combination on disk that nobody planned and that can
     * exceed a limit. Its content is known all the same; with higher limits it can be read. Everything else is as in
     * {@link #prospect(QueryEvaluator, LoadKey, Map, Cancellation)}.
     *
     * @param evaluator evaluator of a completed load
     * @param load load identity
     * @param limits limits of the returned evaluation
     * @param replaced new images of files of this load
     * @param cancellation cooperative cancellation token
     * @return fresh evaluator for the same load identity
     * @throws NullPointerException if an argument, a key or a value is {@code null}
     * @throws IllegalStateException if the load lacks its options
     * @throws IllegalArgumentException if {@code replaced} names a file outside this load
     * @throws CancelledException if cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    public static QueryEvaluator prospect(@NotNull final QueryEvaluator evaluator, @NotNull final LoadKey load,
                                          @NotNull final LoadLimits limits,
                                          @NotNull final Map<ResourceId, XiniFileImage> replaced,
                                          @NotNull final Cancellation cancellation) {
        return prospect(evaluator, load, limits, replaced, cancellation, _ -> { });
    }

    /**
     * Evaluates a load again with other text for some of its files, with other limits and with extra inputs.
     *
     * <p>The returned evaluator carries only the inputs of the model: the options, the file texts and the type
     * resolvers. A host whose own queries need inputs of their own, such as the scripts of the load, supplies them
     * through {@code inputs}, which receives the builder before it builds. Everything else is as in
     * {@link #prospect(QueryEvaluator, LoadKey, LoadLimits, Map, Cancellation)}.
     *
     * @param evaluator evaluator of a completed load
     * @param load load identity
     * @param limits limits of the returned evaluation
     * @param replaced new images of files of this load
     * @param cancellation cooperative cancellation token
     * @param inputs adds the host's inputs to the builder of the returned evaluator
     * @return fresh evaluator for the same load identity
     * @throws NullPointerException if an argument, a key or a value is {@code null}
     * @throws IllegalStateException if the load lacks its options
     * @throws IllegalArgumentException if {@code replaced} names a file outside this load
     * @throws CancelledException if cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    public static QueryEvaluator prospect(@NotNull final QueryEvaluator evaluator, @NotNull final LoadKey load,
                                          @NotNull final LoadLimits limits,
                                          @NotNull final Map<ResourceId, XiniFileImage> replaced,
                                          @NotNull final Cancellation cancellation,
                                          @NotNull final Consumer<? super QueryEvaluator.Builder> inputs) {
        Objects.requireNonNull(evaluator, "evaluator");
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(inputs, "inputs");
        final Map<ResourceId, XiniFileImage> images = Map.copyOf(Objects.requireNonNull(replaced, "replaced"));
        Objects.requireNonNull(cancellation, "cancellation").checkCancelled();
        final XiniLoadOptions options = requireOptions(evaluator, load).withLimits(limits);
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, load);
        for (final ResourceId resource : images.keySet()) {
            if (graph.find(resource) == null) {
                throw new IllegalArgumentException("a replaced file is outside this load");
            }
        }
        return prospectiveEvaluator(evaluator, load, options, graph, images, cancellation, inputs);
    }

    /**
     * Returns the options a load was made with.
     *
     * @param evaluator evaluator of a completed load
     * @param load load identity
     * @return options of the load
     * @throws IllegalStateException if the load lacks its options
     */
    @NotNull
    private static XiniLoadOptions requireOptions(@NotNull final QueryEvaluator evaluator,
                                                  @NotNull final LoadKey load) {
        final XiniLoadOptions options = evaluator.inputOrNull(XiniModelQueries.LOAD_OPTIONS, load);
        if (options == null) {
            throw new IllegalStateException("the load has no options");
        }
        return options;
    }

    /**
     * Executes a verified plan with cancellation disabled.
     *
     * @param plan immutable save plan
     * @param options execution policy
     * @return immutable save result
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if cancellation is observed before any write
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    public SaveResult save(@NotNull final SavePlan plan, @NotNull final XiniSaveOptions options) {
        return this.save(plan, options, Cancellation.NONE);
    }

    /**
     * Executes a verified plan in two phases: every changed file is checked before the first write.
     *
     * @param plan immutable save plan
     * @param options conflict and writer policy
     * @param cancellation cooperative cancellation token
     * @return immutable per-file result
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if cancellation is observed before a file has been written
     * @throws IllegalStateException if a successful writer reports another fingerprint
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    public SaveResult save(@NotNull final SavePlan plan, @NotNull final XiniSaveOptions options,
                           @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(cancellation, "cancellation");
        if (plan.hasErrors()) {
            final List<SaveResult.FileResult> blocked = new ArrayList<>(plan.files().size());
            for (final SavePlan.FilePlan file : plan.files()) {
                blocked.add(result(file, SaveResult.Status.NOT_ATTEMPTED, null, null, null, null,
                        file.diagnostics()));
            }
            return new SaveResult(blocked, List.of(), plan.diagnostics(), false);
        }
        if (plan.isEmpty()) {
            return new SaveResult(List.of(), List.of(), plan.diagnostics(), false);
        }

        final List<Path> locked = new ArrayList<>();
        for (final SavePlan.FilePlan file : plan.files()) {
            if (file.isChanged()) {
                locked.add(this.lockKey(Objects.requireNonNull(file.path(), "changed file plan path")));
            }
        }
        try (TargetLocks.Held ignored = TargetLocks.acquire(locked, cancellation)) {
            return this.saveLocked(plan, options, cancellation);
        }
    }

    /**
     * Names the lock of one target: its real path, or for a missing file the real directory and the file name.
     *
     * @param path store path
     * @return key shared by every spelling of the file
     * @since 0.2.0
     */
    @NotNull
    @Blocking
    private Path lockKey(@NotNull final Path path) {
        try {
            return this.fileStore.realPath(path);
        } catch (final IOException missing) {
            final Path absolute = path.toAbsolutePath().normalize();
            final Path parent = absolute.getParent();
            final Path name = absolute.getFileName();
            if (parent == null || name == null) {
                return absolute;
            }
            try {
                return this.fileStore.realPath(parent).resolve(name);
            } catch (final IOException unreachable) {
                return absolute;
            }
        }
    }

    /**
     * Checks and writes a plan that has changes, while the targets are locked.
     *
     * @param plan error-free plan with changes
     * @param options conflict and writer policy
     * @param cancellation cooperative cancellation token
     * @return immutable per-file result
     * @throws CancelledException if cancellation is observed before a file has been written
     * @throws IllegalStateException if a successful writer reports another fingerprint
     * @since 0.2.0
     */
    @NotNull
    @Blocking
    private SaveResult saveLocked(@NotNull final SavePlan plan, @NotNull final XiniSaveOptions options,
                                  @NotNull final Cancellation cancellation) {
        final int count = plan.files().size();
        final SaveResult.FileResult[] outcomes = new SaveResult.FileResult[count];
        final Path[] targets = new Path[count];
        final List<List<Diagnostic>> phaseDiagnostics = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            phaseDiagnostics.add(new ArrayList<>());
        }
        boolean blocked = false;
        for (int index = 0; index < count; index++) {
            cancellation.checkCancelled();
            final SavePlan.FilePlan file = plan.files().get(index);
            if (!file.isChanged()) {
                outcomes[index] = result(file, SaveResult.Status.UNCHANGED, null,
                        file.expected().sha256(), null, file.before(), List.of());
                continue;
            }
            final Path path = Objects.requireNonNull(file.path(), "changed file plan path");
            final PhaseCheck check = this.check(file, path, plan.maxFileBytes(), options, cancellation);
            targets[index] = check.target();
            phaseDiagnostics.get(index).addAll(check.diagnostics());
            if (check.status() == SaveResult.Status.CONFLICT || check.status() == SaveResult.Status.FAILED) {
                outcomes[index] = result(file, check.status(), null, null, check.currentHash(), null,
                        phaseDiagnostics.get(index));
                blocked = true;
            }
        }
        if (blocked) {
            for (int index = 0; index < count; index++) {
                if (outcomes[index] == null) {
                    final SavePlan.FilePlan file = plan.files().get(index);
                    outcomes[index] = result(file, SaveResult.Status.NOT_ATTEMPTED, null, null, null, null,
                            phaseDiagnostics.get(index));
                }
            }
            return executionResult(plan, outcomes, List.of(), phaseDiagnostics, false, false);
        }

        final List<ResourceId> written = new ArrayList<>();
        boolean cancelled = false;
        boolean stopped = false;
        final int changedTotal = changedCount(plan.files());
        for (int index = 0; index < count; index++) {
            final SavePlan.FilePlan file = plan.files().get(index);
            if (outcomes[index] != null) {
                continue;
            }
            if (stopped) {
                outcomes[index] = result(file, SaveResult.Status.NOT_ATTEMPTED, null, null, null, null, List.of());
                continue;
            }
            if (cancellation.isCancelled()) {
                if (written.isEmpty()) {
                    throw CancelledException.shared();
                }
                cancelled = true;
                stopped = true;
                outcomes[index] = result(file, SaveResult.Status.NOT_ATTEMPTED, null, null, null, null, List.of());
                continue;
            }
            final AtomicFileWriter writer = AtomicFileWriter.of(this.fileStore)
                    .withRetries(options.retries())
                    .withInPlaceFallback(options.inPlaceFallback())
                    .withCancellation(cancellation::isCancelled);
            final WriteOutcome outcome = writer.write(Objects.requireNonNull(targets[index], "phase target"),
                    file.bytes());
            if (outcome.status() != WriteOutcome.Status.FAILED) {
                if (!Objects.requireNonNull(file.planned(), "planned fingerprint").equals(outcome.fingerprint())) {
                    throw new IllegalStateException("the file store reported a different written fingerprint");
                }
                final SaveResult.Status status = outcome.status() == WriteOutcome.Status.WRITTEN
                        ? SaveResult.Status.WRITTEN : SaveResult.Status.WRITTEN_IN_PLACE;
                if (status == SaveResult.Status.WRITTEN_IN_PLACE) {
                    phaseDiagnostics.get(index).add(SaveReports.writtenInPlace(file));
                }
                outcomes[index] = result(file, status, outcome.target(), file.planned().sha256(), null,
                        file.after(), phaseDiagnostics.get(index));
                written.add(file.resource());
                continue;
            }
            if (outcome.failure() == WriteOutcome.Failure.CANCELLED && outcome.targetUntouched()) {
                if (written.isEmpty()) {
                    throw CancelledException.shared();
                }
                cancelled = true;
            } else {
                phaseDiagnostics.get(index).add(writeFailure(file, outcome));
            }
            outcomes[index] = result(file, SaveResult.Status.FAILED, null, null, null, null,
                    phaseDiagnostics.get(index));
            stopped = true;
        }
        final boolean incomplete = stopped && !written.isEmpty() && written.size() < changedTotal;
        return executionResult(plan, outcomes, written, phaseDiagnostics, cancelled, incomplete);
    }

    /**
     * Writes the root plan to a caller-granted target without probing loaded files.
     *
     * <p>The target may itself be a symbolic link; supplying it explicitly grants the writer permission to follow that
     * link. Only diagnostics on the root block this operation: its bytes have already passed reparse verification.
     * A separate dirty file's error, and a model-check result of the load that was skipped because of it, do not
     * alter the root bytes written to the caller-granted target; the reparse check is the gate for those bytes.
     * Conflict and comment-removal options do not apply. Retry and fallback options do apply.
     *
     * @param plan immutable save plan whose root bytes are written
     * @param target caller-granted destination
     * @param options writer policy
     * @param cancellation cooperative cancellation token
     * @return one-file immutable result; {@link SaveResult#written()} remains empty
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if cancellation stops the operation before success
     * @throws IllegalStateException if a successful writer reports another fingerprint
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    public SaveResult saveTo(@NotNull final SavePlan plan, @NotNull final Path target,
                             @NotNull final XiniSaveOptions options, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(cancellation, "cancellation").checkCancelled();
        final SavePlan.FilePlan root = plan.root();
        if (hasErrors(root.diagnostics())) {
            final SaveResult.FileResult failed = result(root, SaveResult.Status.FAILED, null, null, null, null,
                    root.diagnostics());
            final List<Diagnostic> diagnostics = new ArrayList<>(root.diagnostics());
            addPendingNotes(diagnostics, plan.log());
            return new SaveResult(List.of(failed), List.of(), diagnostics, false);
        }
        final AtomicFileWriter writer = AtomicFileWriter.of(this.fileStore)
                .withRetries(options.retries())
                .withInPlaceFallback(options.inPlaceFallback())
                .withCancellation(cancellation::isCancelled);
        final WriteOutcome outcome;
        try (TargetLocks.Held ignored = TargetLocks.acquire(List.of(this.lockKey(target)), cancellation)) {
            outcome = writer.write(target, root.bytes());
        }
        if (outcome.status() == WriteOutcome.Status.FAILED && outcome.failure() == WriteOutcome.Failure.CANCELLED
                && outcome.targetUntouched()) {
            throw CancelledException.shared();
        }
        final List<Diagnostic> fileDiagnostics = new ArrayList<>();
        final SaveResult.FileResult fileResult;
        if (outcome.status() == WriteOutcome.Status.FAILED) {
            fileDiagnostics.add(writeFailure(root, outcome));
            fileResult = result(root, SaveResult.Status.FAILED, null, null, null, null, fileDiagnostics);
        } else {
            if (!Objects.requireNonNull(root.planned(), "planned fingerprint").equals(outcome.fingerprint())) {
                throw new IllegalStateException("the file store reported a different written fingerprint");
            }
            final SaveResult.Status status = outcome.status() == WriteOutcome.Status.WRITTEN
                    ? SaveResult.Status.WRITTEN : SaveResult.Status.WRITTEN_IN_PLACE;
            if (status == SaveResult.Status.WRITTEN_IN_PLACE) {
                fileDiagnostics.add(SaveReports.writtenInPlace(root));
            }
            fileResult = result(root, status, outcome.target(), root.planned().sha256(), null,
                    root.after(), fileDiagnostics);
        }
        final List<Diagnostic> diagnostics = new ArrayList<>(fileDiagnostics);
        addPendingNotes(diagnostics, plan.log());
        return new SaveResult(List.of(fileResult), List.of(), diagnostics, false);
    }

    /**
     * Plans and verifies one dirty file or one clean root.
     *
     * @param document loaded document
     * @param changes changes targeting the document
     * @param paths changed model paths
     * @param path store path, or {@code null}
     * @param dirty whether this is a dirty-file plan
     * @param maxBytes finite encoded-byte bound
     * @param cancellation cooperative cancellation token
     * @return immutable file plan
     */
    @NotNull
    private static SavePlan.FilePlan planFile(@NotNull final XiniDocument document,
                                              @NotNull final List<PendingChange> changes,
                                              @NotNull final List<XiniPath> paths, @Nullable final Path path,
                                              final boolean dirty, final int maxBytes,
                                              @NotNull final Cancellation cancellation) {
        final XiniFileImage image = Objects.requireNonNull(document.image(), "loaded image");
        final ResourceId resource = image.resource();
        final List<Diagnostic> diagnostics = new ArrayList<>();
        if (image.origin() == OriginKind.CLASSPATH || image.origin() == OriginKind.HOST
                || image.origin() == OriginKind.LIBRARY) {
            diagnostics.add(SaveReports.notWritable(document.unit().id(), resource, paths,
                    image.origin() == OriginKind.LIBRARY
                            ? "the file is part of the XINI standard library"
                            : "the file is a class-path or host resource"));
            return new SavePlan.FilePlan(resource, document.unit().id(), image, null, path,
                    List.of(), paths, dirty, null, diagnostics);
        }
        if (!image.isReproducible()) {
            diagnostics.add(SaveReports.notWritable(document.unit().id(), resource, paths,
                    "the bytes of the file cannot be reproduced in its charset"));
            return new SavePlan.FilePlan(resource, document.unit().id(), image, null, path,
                    List.of(), paths, dirty, null, diagnostics);
        }
        if (dirty && path == null) {
            diagnostics.add(SaveReports.notWritable(document.unit().id(), resource, paths,
                    "the file has no path in this store"));
            return new SavePlan.FilePlan(resource, document.unit().id(), image, null, null,
                    List.of(), paths, true, null, diagnostics);
        }
        final LogApplier.Applied applied = LogApplier.apply(document, changes, cancellation);
        if (applied.text() == null) {
            diagnostics.add(SaveReports.reparseMismatch(document.unit().id(), resource));
            return new SavePlan.FilePlan(resource, document.unit().id(), image, null, path,
                    List.of(), paths, dirty, null, diagnostics);
        }
        final EditedText edited = applied.text();
        final List<SavePlan.Edit> edits = publicEdits(image.text().asString(), edited.changes(),
                applied.secretSites(), cancellation);
        final XiniDocument reparsed;
        try {
            reparsed = document.withText(edited.text(), cancellation);
            if (reparsed.level() != document.level() || ReparseCheck.firstMismatch(
                    document.syntax(), reparsed.syntax(), edited.changes(), cancellation) >= 0) {
                diagnostics.add(SaveReports.reparseMismatch(document.unit().id(), resource));
                return new SavePlan.FilePlan(resource, document.unit().id(), image, null, path,
                        edits, paths, dirty, null, diagnostics);
            }
        } catch (final IllegalArgumentException | IllegalStateException failure) {
            diagnostics.add(SaveReports.reparseMismatch(document.unit().id(), resource));
            return new SavePlan.FilePlan(resource, document.unit().id(), image, null, path,
                    edits, paths, dirty, null, diagnostics);
        }
        final Reencoding.Result encoded = Reencoding.encode(image, image.text().asString(),
                edited.changes(), edited.text(), maxBytes, cancellation);
        if (encoded.bytes() == null) {
            if (encoded.failure() == Reencoding.Failure.UNENCODABLE) {
                diagnostics.add(SaveReports.unencodable(document.unit().id(),
                        unencodablePath(changes, edited.changes(), encoded.failedChange(), paths), image.charset()));
            } else {
                final String reason = encoded.failure() == Reencoding.Failure.TOO_LARGE
                        ? "the saved file would exceed the limit of " + maxBytes + " bytes"
                        : "the bytes of the file cannot be reproduced in its charset";
                diagnostics.add(SaveReports.notWritable(document.unit().id(), resource, paths, reason));
            }
            return new SavePlan.FilePlan(resource, document.unit().id(), image, null, path,
                    edits, paths, dirty, null, diagnostics);
        }
        final byte[] bytes = encoded.bytes();
        final LoadResult.Loaded loaded = new LoadResult.Loaded(SourceText.of(
                image.text().name(), edited.text(), image.bomLength()), image.charset(), false);
        final XiniFileImage after = XiniFileImage.ofBytes(resource, image.origin(), bytes, loaded);
        return new SavePlan.FilePlan(resource, document.unit().id(), image, after, path,
                edits, paths, dirty, bytes, diagnostics);
    }

    /**
     * Constructs a fresh evaluator with prospective file-text inputs and copied file-specific inputs.
     *
     * @param old original evaluator
     * @param load load identity
     * @param options original load options
     * @param graph loaded source graph
     * @param prospective verified dirty images
     * @param cancellation cooperative cancellation token
     * @param inputs adds the host's inputs to the builder
     * @return fresh evaluator
     */
    @NotNull
    private static QueryEvaluator prospectiveEvaluator(@NotNull final QueryEvaluator old,
                                                       @NotNull final LoadKey load,
                                                       @NotNull final XiniLoadOptions options,
                                                       @NotNull final XiniSourceGraph graph,
                                                       @NotNull final Map<ResourceId, XiniFileImage> prospective,
                                                       @NotNull final Cancellation cancellation,
                                                       @NotNull final Consumer<? super QueryEvaluator.Builder>
                                                               inputs) {
        final QueryEvaluator.Builder builder = QueryEvaluator.builder()
                .cancellation(cancellation)
                .input(XiniModelQueries.LOAD_OPTIONS, load, options);
        int visited = 0;
        for (final XiniDocument document : graph.documents()) {
            visited = poll(cancellation, visited);
            final ResourceId resource = document.image().resource();
            final XiniFileImage image = prospective.containsKey(resource)
                    ? prospective.get(resource) : old.inputOrNull(XiniModelQueries.FILE_TEXT, resource);
            if (image != null) {
                builder.input(XiniModelQueries.FILE_TEXT, resource, image);
            }
            final FileKey fileKey = new FileKey(load, resource);
            final TypeResolver resolver = old.inputOrNull(XiniModelQueries.TYPE_RESOLVER, fileKey);
            if (resolver != null) {
                builder.input(XiniModelQueries.TYPE_RESOLVER, fileKey, resolver);
            }
        }
        inputs.accept(builder);
        return builder.build();
    }

    /**
     * Creates public edits while masking every closed interval that intersects a secret site.
     *
     * <p>The ordered edits and sites share one forward cursor, so confidential changes are masked in linear time.
     *
     * @param oldText loaded text
     * @param changes internal text changes
     * @param secretSites closed secret sites
     * @param cancellation cooperative cancellation token
     * @return public edits in source order
     */
    @NotNull
    private static List<SavePlan.Edit> publicEdits(@NotNull final String oldText,
                                                   @NotNull final List<TextChange> changes,
                                                   @NotNull final List<LogApplier.Site> secretSites,
                                                   @NotNull final Cancellation cancellation) {
        final List<SavePlan.Edit> edits = new ArrayList<>(changes.size());
        int cursor = 0;
        int line = 1;
        boolean pendingLf = false;
        int secretIndex = 0;
        for (int index = 0; index < changes.size(); index++) {
            if ((index + 1) % 1_024 == 0) {
                cancellation.checkCancelled();
            }
            final TextChange change = changes.get(index);
            if (pendingLf && cursor < change.offset() && oldText.charAt(cursor) == '\n') {
                cursor++;
                pendingLf = false;
            }
            while (cursor < change.offset()) {
                final char character = oldText.charAt(cursor++);
                if (character == '\r') {
                    line++;
                    if (cursor < change.offset() && oldText.charAt(cursor) == '\n') {
                        cursor++;
                    } else if (cursor == change.offset() && cursor < oldText.length()
                            && oldText.charAt(cursor) == '\n') {
                        pendingLf = true;
                    }
                } else if (character == '\n') {
                    line++;
                }
            }
            final long editEnd = (long) change.offset() + change.length();
            while (secretIndex < secretSites.size()
                    && secretSites.get(secretIndex).end() < change.offset()) {
                secretIndex++;
            }
            final boolean masked = secretIndex < secretSites.size()
                    && secretSites.get(secretIndex).start() <= editEnd;
            edits.add(new SavePlan.Edit(change.offset(), change.length(), line,
                    masked ? "***" : change.replacement(), masked));
        }
        return edits;
    }

    /**
     * Finds the model path associated with one unencodable replacement.
     *
     * @param changes pending changes for the file
     * @param edits internal source edits
     * @param failedEdit failed source-edit index
     * @param paths fallback changed paths
     * @return matching or fallback path
     */
    @NotNull
    private static XiniPath unencodablePath(@NotNull final List<PendingChange> changes,
                                            @NotNull final List<TextChange> edits, final int failedEdit,
                                            @NotNull final List<XiniPath> paths) {
        if (failedEdit >= 0 && failedEdit < edits.size()) {
            final String replacement = edits.get(failedEdit).replacement();
            for (final PendingChange change : changes) {
                if (change.spelling() != null && replacement.contains(change.spelling())) {
                    return change.path();
                }
            }
        }
        return paths.isEmpty() ? XiniPath.root() : paths.getFirst();
    }

    /**
     * Finds the normalized path identity the completed load authorized for one planned target.
     *
     * <p>A file-system resource retains its loaded path independently of a host path mapping. The loaded identity
     * accepts relative, case-variant and equivalent host spellings while still rejecting a link introduced after load.
     * Other stores have no file-system load identity and use the normalized planned target.
     *
     * @param file changed file plan
     * @param path planned store path
     * @return normalized path that the loaded file authorized
     */
    @NotNull
    private static Path loadedPath(@NotNull final SavePlan.FilePlan file, @NotNull final Path path) {
        if (file.before().origin() != OriginKind.FILE) {
            return path.toAbsolutePath().normalize();
        }
        final Path loaded = file.resource().toPath();
        return loaded == null ? path.toAbsolutePath().normalize() : loaded.toAbsolutePath().normalize();
    }

    /**
     * Performs phase-A path, writability and fingerprint checks for one changed file.
     *
     * @param file changed file plan
     * @param path planned store path
     * @param maxFileBytes maximum complete fingerprint size
     * @param options conflict policy
     * @param cancellation cooperative cancellation token
     * @return phase-A outcome
     * @throws CancelledException if probing is cancelled
     */
    @NotNull
    @Blocking
    private PhaseCheck check(@NotNull final SavePlan.FilePlan file, @NotNull final Path path,
                             final int maxFileBytes, @NotNull final XiniSaveOptions options,
                             @NotNull final Cancellation cancellation) {
        Path real = path;
        boolean missing = false;
        try {
            real = this.fileStore.realPath(path);
        } catch (final NoSuchFileException absent) {
            missing = true;
        } catch (final IOException failure) {
            return PhaseCheck.failed(path, SaveReports.writeFailed(file, "the path could not be resolved"));
        }
        if (!missing && !real.equals(loadedPath(file, path))) {
            return PhaseCheck.failed(real, SaveReports.writeFailed(file,
                    "the path leads through a symbolic link the load did not follow"));
        }
        if (!missing && !this.fileStore.isWritable(real)) {
            return PhaseCheck.failed(real, SaveReports.writeFailed(file, "the file is not writable"));
        }
        final ChangeProbe.Result probe;
        if (missing) {
            probe = null;
        } else {
            probe = ChangeProbe.of(this.fileStore)
                    .withMaxBytes(maxFileBytes)
                    .withCancellation(cancellation::isCancelled)
                    .check(real, file.expected());
            if (probe.state() == ChangeProbe.State.ABORTED) {
                throw CancelledException.shared();
            }
            if (probe.state() == ChangeProbe.State.UNREADABLE) {
                return PhaseCheck.failed(real, SaveReports.writeFailed(file,
                        Objects.requireNonNull(probe.reason(), "probe reason")));
            }
        }
        final boolean changed = missing || probe.state() == ChangeProbe.State.MISSING
                || probe.state() == ChangeProbe.State.CHANGED;
        if (!changed) {
            return PhaseCheck.ready(real, List.of());
        }
        if (options.conflict() != XiniSaveOptions.Conflict.OVERWRITE) {
            if (missing || probe.state() == ChangeProbe.State.MISSING) {
                return PhaseCheck.conflict(real, null, SaveReports.fileDeleted(file));
            }
            final String current = probe.current() == null ? null : probe.current().sha256();
            return PhaseCheck.conflict(real, current, SaveReports.fileChanged(file, current));
        }
        return PhaseCheck.ready(real, List.of(SaveReports.overwritten(file)));
    }

    /**
     * Maps a failed writer outcome to its required diagnostic.
     *
     * <p>A rewrite in place that stopped halfway is reported as damage whatever stopped it, also an interruption.
     *
     * @param file planned file
     * @param outcome failed writer outcome
     * @return file-level diagnostic
     */
    @NotNull
    private static Diagnostic writeFailure(@NotNull final SavePlan.FilePlan file,
                                           @NotNull final WriteOutcome outcome) {
        if (!outcome.targetUntouched()) {
            return SaveReports.writeTorn(file, outcome.reason());
        }
        return switch (Objects.requireNonNull(outcome.failure(), "writer failure")) {
            case REPLACE_REFUSED -> SaveReports.replaceRefused(file, outcome.attempts(), outcome.reason());
            case ATOMIC_MOVE_UNSUPPORTED -> SaveReports.notAtomic(file);
            case NOT_WRITABLE, IO_ERROR -> SaveReports.writeFailed(file, outcome.reason());
            case CANCELLED -> SaveReports.writeFailed(file, "the write was cancelled");
        };
    }

    /**
     * Creates a public file result from one file plan and execution facts.
     *
     * @param file source file plan
     * @param status result status
     * @param target written target, or {@code null}
     * @param afterHash resulting hash, or {@code null}
     * @param currentHash conflicting hash, or {@code null}
     * @param image resulting image, or {@code null}
     * @param diagnostics file diagnostics
     * @return immutable file result
     */
    @NotNull
    private static SaveResult.FileResult result(@NotNull final SavePlan.FilePlan file,
                                                @NotNull final SaveResult.Status status,
                                                @Nullable final Path target, @Nullable final String afterHash,
                                                @Nullable final String currentHash,
                                                @Nullable final XiniFileImage image,
                                                @NotNull final List<Diagnostic> diagnostics) {
        return new SaveResult.FileResult(file.resource(), status, target, file.edits(), file.paths(),
                file.expected().sha256(), afterHash, currentHash, image, diagnostics);
    }

    /**
     * Assembles result diagnostics in per-file order, then completion and pending-note order.
     *
     * @param plan source save plan
     * @param outcomes file results by plan index
     * @param written replaced loaded resources
     * @param perFile mutable per-file diagnostics
     * @param cancelled cancellation flag
     * @param incomplete whether to add the incomplete-save diagnostic
     * @return immutable complete result
     */
    @NotNull
    private static SaveResult executionResult(@NotNull final SavePlan plan,
                                               @NotNull final SaveResult.FileResult[] outcomes,
                                               @NotNull final List<ResourceId> written,
                                               @NotNull final List<List<Diagnostic>> perFile,
                                               final boolean cancelled, final boolean incomplete) {
        final List<SaveResult.FileResult> files = List.of(outcomes);
        final List<Diagnostic> diagnostics = new ArrayList<>();
        for (final List<Diagnostic> fileDiagnostics : perFile) {
            diagnostics.addAll(fileDiagnostics);
        }
        if (incomplete) {
            diagnostics.add(SaveReports.incomplete(written.size(), changedCount(plan.files())));
        }
        addPendingNotes(diagnostics, plan.log());
        return new SaveResult(files, written, diagnostics, cancelled);
    }

    /**
     * Returns a failed copy of one file plan after a load-wide model mismatch.
     *
     * @param file verified file plan
     * @param diagnostic model mismatch diagnostic
     * @return failed file plan retaining public edits
     */
    @NotNull
    private static SavePlan.FilePlan failedPlan(@NotNull final SavePlan.FilePlan file,
                                                @NotNull final Diagnostic diagnostic) {
        final List<Diagnostic> diagnostics = new ArrayList<>(file.diagnostics());
        diagnostics.add(diagnostic);
        return new SavePlan.FilePlan(file.resource(), file.sourceId(), file.before(), null, file.path(),
                file.edits(), file.paths(), file.isDirty(), null, diagnostics);
    }

    /**
     * Returns language levels for every graph resource.
     *
     * @param graph loaded source graph
     * @return level map
     */
    @NotNull
    private static Map<ResourceId, XiniLevel> levels(@NotNull final XiniSourceGraph graph) {
        final Map<ResourceId, XiniLevel> levels = new LinkedHashMap<>();
        for (final XiniDocument document : graph.documents()) {
            levels.put(document.image().resource(), document.level());
        }
        return levels;
    }

    /**
     * Finds one file plan by resource identity.
     *
     * @param files candidate file plans
     * @param resource requested resource
     * @return matching plan, or {@code null}
     */
    @Nullable
    private static SavePlan.FilePlan findFile(@NotNull final List<SavePlan.FilePlan> files,
                                              @NotNull final ResourceId resource) {
        for (final SavePlan.FilePlan file : files) {
            if (file.resource().equals(resource)) {
                return file;
            }
        }
        return null;
    }

    /**
     * Reports whether any file has an error-severity diagnostic.
     *
     * @param files file plans
     * @return whether an error is present
     */
    private static boolean hasFileErrors(@NotNull final List<SavePlan.FilePlan> files) {
        for (final SavePlan.FilePlan file : files) {
            if (hasErrors(file.diagnostics())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether diagnostics contain an error or bug.
     *
     * @param diagnostics diagnostics to inspect
     * @return whether an error-severity item exists
     */
    private static boolean hasErrors(@NotNull final List<Diagnostic> diagnostics) {
        for (final Diagnostic diagnostic : diagnostics) {
            if (diagnostic.severity().isError()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Counts dirty files whose verified bytes differ from loaded bytes.
     *
     * @param files dirty file plans
     * @return changed-file count
     */
    private static int changedCount(@NotNull final List<SavePlan.FilePlan> files) {
        int count = 0;
        for (final SavePlan.FilePlan file : files) {
            if (file.isChanged()) {
                count++;
            }
        }
        return count;
    }

    /**
     * Appends pending-change notes in log order.
     *
     * @param diagnostics destination diagnostics
     * @param log immutable pending log
     */
    private static void addPendingNotes(@NotNull final List<Diagnostic> diagnostics,
                                        @NotNull final ChangeLog log) {
        for (final PendingChange change : log.changes()) {
            diagnostics.addAll(change.notes());
        }
    }

    /**
     * Polls cancellation after one more bounded item.
     *
     * @param cancellation cooperative token
     * @param visited prior item count
     * @return incremented count
     */
    private static int poll(@NotNull final Cancellation cancellation, final int visited) {
        final int next = visited + 1;
        if (next % 1_024 == 0) {
            cancellation.checkCancelled();
        }
        return next;
    }

    /**
     * Holds one phase-A observation without exposing path details in its string form.
     *
     * @param status ready placeholder ({@code null}), conflict or failure status
     * @param target real write target
     * @param currentHash conflicting digest, or {@code null}
     * @param diagnostics file diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PhaseCheck(@Nullable SaveResult.Status status, @NotNull Path target,
                              @Nullable String currentHash, @NotNull List<Diagnostic> diagnostics) {

        /**
         * Validates and copies one phase observation.
         *
         * @throws NullPointerException if target or diagnostics is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private PhaseCheck {
            Objects.requireNonNull(target, "target");
            diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        }

        /**
         * Creates a ready observation.
         *
         * @param target real write target
         * @param diagnostics overwrite notes
         * @return ready observation
         */
        @NotNull
        private static PhaseCheck ready(@NotNull final Path target,
                                        @NotNull final List<Diagnostic> diagnostics) {
            return new PhaseCheck(null, target, null, diagnostics);
        }

        /**
         * Creates a conflict observation.
         *
         * @param target checked target
         * @param currentHash current digest, or {@code null}
         * @param diagnostic conflict diagnostic
         * @return conflict observation
         */
        @NotNull
        private static PhaseCheck conflict(@NotNull final Path target, @Nullable final String currentHash,
                                           @NotNull final Diagnostic diagnostic) {
            return new PhaseCheck(SaveResult.Status.CONFLICT, target, currentHash, List.of(diagnostic));
        }

        /**
         * Creates a failed observation.
         *
         * @param target checked target
         * @param diagnostic failure diagnostic
         * @return failed observation
         */
        @NotNull
        private static PhaseCheck failed(@NotNull final Path target, @NotNull final Diagnostic diagnostic) {
            return new PhaseCheck(SaveResult.Status.FAILED, target, null, List.of(diagnostic));
        }
    }

    /**
     * Builds immutable stores; instances are confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public static final class Builder {

        /**
         * Raw file operations.
         */
        @NotNull
        private XiniFileStore fileStore = XiniFileStore.disk();

        /**
         * Resource-to-path mapping.
         */
        @NotNull
        private Function<? super ResourceId, ? extends @Nullable Path> paths = ResourceId::toPath;

        /**
         * Creates a builder with disk defaults.
         */
        private Builder() {
        }

        /**
         * Selects raw file operations.
         *
         * @param store file-store implementation
         * @return this builder
         * @throws NullPointerException if {@code store} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder fileStore(@NotNull final XiniFileStore store) {
            this.fileStore = Objects.requireNonNull(store, "store");
            return this;
        }

        /**
         * Selects the host mapping from canonical resources to store paths.
         *
         * <p>The function is called once per dirty file during planning. A {@code null} answer records a planning
         * error; an exception from host code propagates.
         *
         * @param paths resource-to-path mapping
         * @return this builder
         * @throws NullPointerException if {@code paths} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder paths(@NotNull final Function<? super ResourceId, ? extends @Nullable Path> paths) {
            this.paths = Objects.requireNonNull(paths, "paths");
            return this;
        }

        /**
         * Builds an immutable store from the current selections.
         *
         * @return new immutable store
         */
        @NotNull
        @CheckReturnValue
        public XiniStore build() {
            return new XiniStore(this.fileStore, this.paths);
        }
    }
}
