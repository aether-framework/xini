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
package de.splatgames.aether.xini.internal.live;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.exception.XiniSaveConflictException;
import de.splatgames.aether.xini.exception.XiniSaveException;
import de.splatgames.aether.xini.internal.access.EditResults;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.access.LoadResults;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.load.ConfiguredLoader;
import de.splatgames.aether.xini.internal.load.SourceSpec;
import de.splatgames.aether.xini.internal.session.LoadOutcome;
import de.splatgames.aether.xini.internal.session.LoadSession;
import de.splatgames.aether.xini.internal.state.LiveLayer;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.internal.state.SaveFiles;
import de.splatgames.aether.xini.internal.state.StateDiff;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.IncludePathCheck;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.ChangeLog;
import de.splatgames.aether.xini.store.PendingChange;
import de.splatgames.aether.xini.store.SavePlan;
import de.splatgames.aether.xini.store.SaveResult;
import de.splatgames.aether.xini.store.XiniSaveOptions;
import de.splatgames.aether.xini.store.XiniStore;
import de.splatgames.aether.xini.store.diagnostic.XiniSaveCodes;
import de.splatgames.aether.xini.store.io.ChangeProbe;
import de.splatgames.aether.xini.store.io.FileFingerprint;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Saves the pending changes of one configuration and computes the state that follows.
 *
 * <p>The configuration calls {@link #write(Prepared, XiniSaveOptions)} under its writer lock and stores the returned
 * state itself. Kept here is the way back to the files: the store paths, the in-memory files the load read,
 * and the content of a text or byte source.
 *
 * <h2>Thread safety</h2>
 * Planning and checking read immutable states and may run on any thread. Both can run schema checks, which are code of
 * the application, and are therefore called without the writer lock. Writing the files of the configuration is confined
 * to that lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LiveSaves {

    /**
     * Part of a memory resource in front of the normalized file name.
     */
    private static final String MEMORY_PREFIX = XiniResolvers.MEMORY_SCHEME + ":/";

    /**
     * Reason for a document and an unsaved change that disagree.
     */
    private static final String BOTH_CHANGED = "the document has another value for this key";

    /**
     * Loader that created the configuration.
     */
    @NotNull
    private final ConfiguredLoader loader;

    /**
     * Source of the configuration with the content of its last save, or null for a state without a source.
     */
    @Nullable
    private volatile SourceSpec source;

    /**
     * Store operations on disk and in memory.
     */
    @NotNull
    private final SaveFiles files;

    /**
     * Planner and writer of complete saves.
     */
    @NotNull
    private final XiniStore store;

    /**
     * Ways from the source to the loaded files.
     */
    @NotNull
    private final LoadedRoutes routes;

    /**
     * Documents handed out, with what they contained.
     */
    @NotNull
    private final TakenDocuments taken = new TakenDocuments();

    /**
     * Binds the files of one loaded state.
     *
     * @param loader loader that created the configuration
     * @param source source of the load, or null for a state without one
     * @param state loaded state
     * @throws NullPointerException if {@code loader} or {@code state} is {@code null}
     */
    LiveSaves(@NotNull final ConfiguredLoader loader, @Nullable final SourceSpec source,
              @NotNull final PublishedState state) {
        this.loader = Objects.requireNonNull(loader, "loader");
        this.source = source;
        this.files = new SaveFiles(loader.fileStore());
        this.routes = new LoadedRoutes(loader.settings(), this.files);
        this.store = XiniStore.builder().fileStore(this.files).paths(this.files::path).build();
        this.bind(state);
    }

    /**
     * Returns the store operations of this configuration.
     *
     * @return store for disk and in-memory files
     */
    @NotNull
    SaveFiles files() {
        return this.files;
    }

    /**
     * Returns the loader that created the configuration.
     *
     * @return configured loader
     */
    @NotNull
    ConfiguredLoader loader() {
        return this.loader;
    }

    /**
     * Loads the source again with the settings of its first load.
     *
     * <p>Nothing of this object changes. A caller that uses the loaded state calls {@link #bind(PublishedState)}.
     *
     * @return new state or the failure of the load
     * @throws IllegalStateException if the state was created without a source
     * @throws de.splatgames.aether.nodes.control.CancelledException if the thread is interrupted
     */
    @NotNull
    @Blocking
    LoadOutcome load() {
        final SourceSpec origin = this.source;
        if (origin == null) {
            throw new IllegalStateException("the configuration has no source to load again");
        }
        return LoadSession.load(this.loader.settings(), origin.root(), this.loader.validator());
    }

    /**
     * Returns the parsed files of a state without the changes of the application.
     *
     * @param state loaded state
     * @return documents in load order
     */
    @NotNull
    static List<XiniDocument> documents(@NotNull final PublishedState state) {
        return state.evaluator().get(XiniModelQueries.SOURCE_GRAPH, state.snapshot().load()).documents();
    }

    /**
     * Compares the stored content of every file with the loaded one.
     *
     * @param state published state
     * @return whether a file differs, is missing, or cannot be read
     * @throws de.splatgames.aether.nodes.control.CancelledException if the thread is interrupted
     */
    @Blocking
    boolean isStale(@NotNull final PublishedState state) {
        final Set<ResourceId> loaded = new LinkedHashSet<>();
        for (final XiniDocument document : documents(state)) {
            loaded.add(Objects.requireNonNull(document.image(), "image of a loaded file").resource());
        }
        if (this.routes.firstRetargeted(state, this.source, loaded) != null) {
            return true;
        }
        for (final XiniDocument document : documents(state)) {
            final XiniFileImage image = Objects.requireNonNull(document.image(), "image of a loaded file");
            final Path path = this.files.path(image.resource());
            if (path == null) {
                continue;
            }
            final ChangeProbe.State found = ChangeProbe.of(this.files).withMaxBytes(image.size())
                    .withCancellation(() -> Thread.currentThread().isInterrupted())
                    .check(path, new FileFingerprint(image.size(), image.contentHash().hex())).state();
            if (found == ChangeProbe.State.ABORTED) {
                throw CancelledException.shared();
            }
            if (found != ChangeProbe.State.UNCHANGED) {
                return true;
            }
        }
        return false;
    }

    /**
     * Connects every in-memory file of a state to the place it was read from.
     *
     * <p>The first holder in the order of the load's resolvers wins: the source itself, then the file sets of the
     * loader. A file that is gone meanwhile belongs to the first set.
     *
     * @param state loaded state
     */
    void bind(@NotNull final PublishedState state) {
        final XiniResolvedSnapshot snapshot = state.snapshot();
        for (final XiniFile file : snapshot.files()) {
            final ResourceId resource = snapshot.resource(file);
            if (XiniResolvers.MEMORY_SCHEME.equals(resource.scheme())) {
                final SaveFiles.Slot slot = this.slot(
                        resource.canonical().substring(MEMORY_PREFIX.length()), file.isRoot());
                if (slot != null) {
                    this.files.bind(resource, slot);
                }
            }
        }
    }

    /**
     * Finds the storage of one in-memory file.
     *
     * @param name normalized memory name
     * @param root whether the file is the root of the load
     * @return live storage, or null when the configuration has none
     */
    @Nullable
    private SaveFiles.Slot slot(@NotNull final String name, final boolean root) {
        final SourceSpec origin = this.source;
        if (root && origin != null && origin.heldBytes() != null) {
            return new HeldContent();
        }
        final List<XiniMemoryFiles> sets = new ArrayList<>();
        if (origin != null && origin.memoryFiles() != null) {
            sets.add(origin.memoryFiles());
        }
        for (final Object owner : this.loader.settings().memoryOwners()) {
            if (owner instanceof final XiniMemoryFiles set) {
                sets.add(set);
            }
        }
        for (final XiniMemoryFiles set : sets) {
            if (LoadResults.stored(set, name) != null) {
                return LoadResults.slot(set, name);
            }
        }
        return sets.isEmpty() ? null : LoadResults.slot(sets.getFirst(), name);
    }

    /**
     * Plans the files of a state and checks them as a load would.
     *
     * <p>Files the loader would refuse are not written, whatever the options say about conflicts. The check runs code
     * of the application, so the caller must not hold the writer lock.
     *
     * @param state published state
     * @param options conflict, comment and writer policy
     * @return checked files
     */
    @NotNull
    Prepared prepare(@NotNull final PublishedState state, @NotNull final XiniSaveOptions options) {
        if (state.live().pending().isEmpty()) {
            return new Prepared(state, null, null, null, false);
        }
        final SavePlan plan = this.plan(state, options);
        final LoadOutcome outcome = this.check(state, plan, plan.files());
        if (outcome != null && !outcome.isLoaded()) {
            return new Prepared(state, plan, null,
                    Exceptions.save(outcome.failure(), planned(state, plan)).result(), false);
        }
        return new Prepared(state, plan, outcome == null ? null : outcome.state(), null, false);
    }

    /**
     * Plans the text of a document and checks it as a load would.
     *
     * <p>The check runs code of the application, so the caller must not hold the writer lock.
     *
     * <p>A document that nobody edited and that contained no change has nothing to write, whatever was saved since. It
     * gets no checked state. A document whose text is that of the loaded file has nothing to write either, but may take
     * unsaved changes back: its checked state is the loaded one.
     *
     * @param state published state
     * @param document edited document
     * @return checked file, without a plan when nothing is to be written
     * @throws IllegalArgumentException if the document belongs to no file of the state
     */
    @NotNull
    Prepared prepare(@NotNull final PublishedState state, @NotNull final XiniDocument document) {
        final SavePlan plan = this.store.planDocument(state.evaluator(), state.snapshot().load(), document,
                Cancellation.NONE);
        if (this.taken.find(document).isUntouched(document)) {
            return new Prepared(state, null, null, null, false);
        }
        if (plan.isEmpty() && !isCurrent(state, document)) {
            final XiniFileImage image = Objects.requireNonNull(document.image(), "image of a planned document");
            return new Prepared(state, null, null, conflict(state, List.of(), image.resource(),
                    image.contentHash().hex(), "the document was made from an earlier version of this file"), false);
        }
        if (plan.isEmpty()) {
            return new Prepared(state, null, state.continuing(state.revision(), LiveLayer.empty()), null, false);
        }
        final LoadOutcome outcome = this.check(state, plan, plan.files());
        final Failure refused = outcome == null ? Failure.of(DiagnosticList.of(plan.diagnostics()), state.plan())
                : outcome.isLoaded() ? null : outcome.failure();
        if (refused != null) {
            return new Prepared(state, plan, null, Exceptions.save(refused, planned(state, plan)).result(),
                    false);
        }
        return new Prepared(state, plan, outcome.state(), null, false);
    }

    /**
     * Decides what becomes of the unsaved changes when the text of a document is written.
     *
     * <p>The edits of a document are the differences to the text it had when it was taken. They are compared for each
     * key by the definitions in the document's file:
     * <ul>
     * <li>A change that the document contained and whose key was edited is replaced by the document.</li>
     * <li>Another change whose key was edited is a conflict, unless both want the same. Such a change was made after
     * the document was taken, or belongs to another file.</li>
     * <li>Every other change stays. What the document contained of it is part of the new text then, and only the part
     * in other files is left.</li>
     * </ul>
     * A change made after the operation began always stays: the caller could not know it when it passed the document.
     *
     * @param state state that holds the changes
     * @param checked state with the text of the document
     * @param document edited document
     * @param known unsaved changes when the operation began
     * @return replaced changes and conflicts
     */
    @NotNull
    Decision decide(@NotNull final PublishedState state, @NotNull final PublishedState checked,
                    @NotNull final XiniDocument document, @NotNull final ChangeLog known) {
        final ChangeLog pending = state.live().pending();
        if (pending.isEmpty()) {
            return new Decision(Set.of(), List.of());
        }
        final ResourceId resource = Objects.requireNonNull(document.image(), "image of a planned document").resource();
        final TakenDocuments.Taken before = this.taken.find(document);
        final FileEntries old = entries(this.evaluator(state, resource, before.text()), state, resource);
        final FileEntries edited = entries(checked.evaluator(), checked, resource);
        final Set<XiniPath> replaced = new HashSet<>();
        final List<LiveReplay.Drop> conflicts = new ArrayList<>();
        for (final PendingChange change : pending.changes()) {
            final XiniPath path = change.path();
            if (!change.equals(known.find(path)) || sameDefinitions(old, edited, path)) {
                continue;
            }
            if (before.contains(change, resource)) {
                replaced.add(path);
            } else if (!agrees(edited, change)) {
                conflicts.add(new LiveReplay.Drop(path, BOTH_CHANGED, false));
            }
        }
        return new Decision(Set.copyOf(replaced), List.copyOf(conflicts));
    }

    /**
     * Evaluates a state with another text for one of its files.
     *
     * @param state loaded state
     * @param resource file of the state
     * @param text text that the configuration wrote itself
     * @return evaluator of the state, or one that differs in this text
     */
    @NotNull
    private QueryEvaluator evaluator(@NotNull final PublishedState state, @NotNull final ResourceId resource,
                                     @NotNull final String text) {
        final LoadKey load = state.snapshot().load();
        final XiniFileImage image = image(state, resource);
        if (image.text().asString().equals(text)) {
            return state.evaluator();
        }
        final XiniFileImage other = XiniFileImage.ofText(resource, image.origin(), new LoadResult.Loaded(
                SourceText.of(image.text().name(), text, image.bomLength()), image.charset(), false));
        return XiniStore.prospect(state.evaluator(), load, this.loader.settings().loadLimits(),
                Map.of(resource, other), Cancellation.NONE, LoadSession.grantInputs(this.loader.settings(), load));
    }

    /**
     * Returns the definitions in one file.
     *
     * @param evaluator evaluator of the files
     * @param state state that names the load
     * @param resource file of the load
     * @return definitions in document order
     */
    @NotNull
    private static FileEntries entries(@NotNull final QueryEvaluator evaluator, @NotNull final PublishedState state,
                                       @NotNull final ResourceId resource) {
        return evaluator.get(XiniModelQueries.FILE_ENTRIES, new FileKey(state.snapshot().load(), resource));
    }

    /**
     * Compares the definitions of one key in two texts of a file.
     *
     * @param first definitions in one text
     * @param second definitions in the other text
     * @param path key
     * @return whether both texts define the key equally often and with the same values
     */
    private static boolean sameDefinitions(@NotNull final FileEntries first, @NotNull final FileEntries second,
                                           @NotNull final XiniPath path) {
        final List<Declaration> before = first.find(path);
        final List<Declaration> after = second.find(path);
        if (before.size() != after.size() || first.findWithheld(path).size() != second.findWithheld(path).size()) {
            return false;
        }
        for (int index = 0; index < before.size(); index++) {
            if (!StateDiff.sameValue(before.get(index).value(), after.get(index).value())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether the definitions in a file say what an unsaved change says.
     *
     * @param edited definitions in the new text
     * @param change unsaved change
     * @return whether the key is gone after a removal, or has the value of the change
     */
    private static boolean agrees(@NotNull final FileEntries edited, @NotNull final PendingChange change) {
        final List<Declaration> found = edited.find(change.path());
        final XiniValue value = change.value();
        if (value == null) {
            return found.isEmpty() && edited.findWithheld(change.path()).isEmpty();
        }
        final XiniValue last = found.isEmpty() ? null : found.getLast().value();
        return last != null && LiveConfig.sameRevealed(last, value);
    }

    /**
     * Reports whether a document was made from the loaded content of its file.
     *
     * <p>An older one lacks what this configuration itself saved or loaded since, and must not replace it.
     *
     * @param state published state
     * @param document document of a file of the state
     * @return whether the image of the document is the loaded one
     */
    static boolean isCurrent(@NotNull final PublishedState state, @NotNull final XiniDocument document) {
        final XiniFileImage image = Objects.requireNonNull(document.image(), "image of a planned document");
        final XiniDocument loaded = state.evaluator().get(XiniModelQueries.SOURCE_GRAPH, state.snapshot().load())
                .find(image.resource());
        return loaded != null && image.equals(loaded.image());
    }

    /**
     * Returns one loaded file with the unsaved changes applied to its text, and remembers what it contains.
     *
     * @param state published state
     * @param resource loaded file
     * @return document that still names the loaded image
     * @throws XiniSaveException if an unsaved change cannot be written into its file
     */
    @NotNull
    XiniDocument document(@NotNull final PublishedState state, @NotNull final ResourceId resource) {
        final XiniDocument loaded = document(state, resource, "document of a loaded file");
        final ChangeLog pending = state.live().pending();
        final XiniLoadOptions options = Objects.requireNonNull(state.evaluator()
                .inputOrNull(XiniModelQueries.LOAD_OPTIONS, state.snapshot().load()), "options of a loaded state");
        if (pending.isEmpty()) {
            return this.taken.remember(loaded, options, pending, null);
        }
        final SavePlan plan = this.plan(state, this.loader.settings().saveOptions());
        if (plan.hasErrors()) {
            throw Exceptions.save(Failure.of(DiagnosticList.of(plan.diagnostics()), state.plan()),
                    planned(state, plan));
        }
        final XiniFileImage after = images(plan.files()).get(resource);
        return this.taken.remember(loaded, options, pending, after == null ? null : after.text().asString());
    }

    /**
     * Writes prepared files and computes the state that follows.
     *
     * <p>Nothing below runs code of the application, so nothing can fail after a file was written: whatever is on disk
     * then is also in the returned state.
     *
     * <p>If a link leads to another file than the loaded one, nothing is written. The old file does not belong to the
     * configuration any more, and the new one was never read, so no option allows to replace it.
     *
     * @param prepared checked files that were not refused
     * @param options conflict, comment and writer policy
     * @return outcome for the caller together with the next state
     * @throws de.splatgames.aether.nodes.control.CancelledException if the thread is interrupted, or the host token
     * of the loader is cancelled, before a file is written
     */
    @NotNull
    @Blocking
    Attempt write(@NotNull final Prepared prepared, @NotNull final XiniSaveOptions options) {
        final PublishedState state = prepared.state();
        final SavePlan plan = prepared.plan();
        if (plan == null) {
            return new Attempt(state, EditResults.saved(List.of(), List.of(), state.plan()), false);
        }
        final Map<ResourceId, XiniFileImage> images = images(plan.files());
        final ResourceId elsewhere = this.routes.firstRetargeted(state, this.source, images.keySet());
        if (elsewhere != null) {
            return new Attempt(state, retargeted(state, plan, elsewhere), false);
        }
        final SaveResult result = this.store.save(plan, options, this.loader.settings().hostCancellation());
        return new Attempt(this.next(prepared, result), project(state, result), result.isCancelled());
    }

    /**
     * Describes a save that stopped because a link leads to another file now.
     *
     * @param state published state
     * @param plan planned files, none of which was written
     * @param elsewhere loaded file that the configuration would not load any more
     * @return conflict with the outcome of every file
     */
    @NotNull
    private static XiniSaveResult retargeted(@NotNull final PublishedState state, @NotNull final SavePlan plan,
                                             @NotNull final ResourceId elsewhere) {
        final List<XiniSaveResult.FileOutcome> outcomes = new ArrayList<>(plan.files().size());
        final XiniFile moved = file(state, elsewhere);
        for (final XiniSaveResult.FileOutcome outcome : planned(state, plan)) {
            outcomes.add(outcome.file().equals(moved) ? EditResults.fileOutcome(moved,
                    XiniSaveResult.Status.CONFLICT, outcome.edits(), outcome.paths(), outcome.beforeHash(),
                    outcome.afterHash()) : outcome);
        }
        return conflict(state, outcomes, elsewhere, image(state, elsewhere).contentHash().hex(),
                "its path leads to another file now");
    }

    /**
     * Describes a conflict that was found before a file was opened.
     *
     * @param state published state
     * @param outcomes outcome of every planned file
     * @param resource conflicting file
     * @param loadedHash hash of the content that the save expected
     * @param note reason
     * @return refused save
     */
    @NotNull
    private static XiniSaveResult conflict(@NotNull final PublishedState state,
                                           @NotNull final List<XiniSaveResult.FileOutcome> outcomes,
                                           @NotNull final ResourceId resource, @NotNull final String loadedHash,
                                           @NotNull final String note) {
        final XiniSaveCodes code = XiniSaveCodes.FILE_CHANGED_ON_DISK;
        final SourceUnit unit = document(state, resource, "document of a conflict").unit();
        final SourceId source = unit.id();
        final Diagnostic diagnostic = Diagnostic.builder(code, code.message(
                        Arg.code("file", Bounded.tail(unit.name()))))
                .primary(Span.of(source, 0, 0), "this file").note(note).build();
        return Exceptions.saveConflict(Failure.of(DiagnosticList.of(List.of(diagnostic)), state.plan()),
                outcomes, file(state, resource), loadedHash, null).result();
    }

    /**
     * Returns the loaded document of one file.
     *
     * @param state published state
     * @param resource loaded file
     * @param role name of the document for a message
     * @return document without unsaved changes
     */
    @NotNull
    private static XiniDocument document(@NotNull final PublishedState state, @NotNull final ResourceId resource,
                                         @NotNull final String role) {
        return Objects.requireNonNull(state.evaluator().get(XiniModelQueries.SOURCE_GRAPH, state.snapshot().load())
                .find(resource), role);
    }

    /**
     * Returns the loaded content of one file.
     *
     * @param state published state
     * @param resource loaded file
     * @return image without unsaved changes
     */
    @NotNull
    private static XiniFileImage image(@NotNull final PublishedState state, @NotNull final ResourceId resource) {
        return Objects.requireNonNull(document(state, resource, "document of a loaded file").image(),
                "image of a loaded file");
    }

    /**
     * Reports whether a failed save may succeed with the files another program wrote meanwhile.
     *
     * @param attempt outcome of the save
     * @return whether nothing was written, a file was changed, and none of the files to write is missing
     */
    static boolean isMergeable(@NotNull final Attempt attempt) {
        final XiniSaveResult result = attempt.result();
        return result.hasErrors() && !result.changed()
                && result.codes().contains(XiniSaveCodes.FILE_CHANGED_ON_DISK.spec().id())
                && !result.codes().contains(XiniSaveCodes.FILE_DELETED.spec().id());
    }

    /**
     * Describes a merge that stopped before the first file was written.
     *
     * @param first outcome of the save that found the changed files
     * @param failure reason
     * @return result with the files of the first save
     */
    @NotNull
    static XiniSaveResult unmerged(@NotNull final XiniSaveResult first, @NotNull final Failure failure) {
        final XiniSaveException exception =
                EditResults.failure(first) instanceof final XiniSaveConflictException conflict
                ? Exceptions.saveConflict(failure, first.files(), conflict.file(), conflict.loadedHash(),
                        conflict.currentHash())
                : Exceptions.save(failure, first.files());
        return exception.result();
    }

    /**
     * Computes the state after a save from what the save wrote.
     *
     * <p>The remaining changes keep the plan they have. Planning them again would ask the disk whether their files are
     * writable, and lose exactly the changes of the file that could not be written.
     *
     * <p>If the written files give no complete model, the state stays as it is: its values are still the current ones,
     * and the next save reports the written files as changed instead of replacing them.
     *
     * <p>A save of a document brings its next state along. When every planned file was written otherwise, the state of
     * the check is taken: its files are the written ones.
     *
     * @param prepared files of the save
     * @param result outcome of every file
     * @return the state of the save when nothing was settled or no model exists, otherwise a state of the same revision
     */
    @NotNull
    private PublishedState next(@NotNull final Prepared prepared, @NotNull final SaveResult result) {
        final PublishedState state = prepared.state();
        if (prepared.isFinal() || !result.changed() && !result.isSuccess()) {
            return state;
        }
        final Map<ResourceId, XiniFileImage> written = new HashMap<>();
        final Set<ResourceId> settled = new HashSet<>();
        for (final SaveResult.FileResult file : result.files()) {
            final boolean replaced = file.status() == SaveResult.Status.WRITTEN
                    || file.status() == SaveResult.Status.WRITTEN_IN_PLACE;
            if (replaced) {
                written.put(file.resource(), Objects.requireNonNull(file.image(), "image of a written file"));
            }
            if (replaced || file.status() == SaveResult.Status.UNCHANGED) {
                settled.add(file.resource());
            }
        }
        final LiveLayer layer = state.live().withPending(state.live().pending().withoutTargetsIn(settled));
        if (written.isEmpty()) {
            return state.continuing(state.revision(), layer);
        }
        final PublishedState checked = prepared.checked();
        final boolean scripts = state.scripts().runsScripts();
        if (checked != null && !scripts
                && written.equals(images(Objects.requireNonNull(prepared.plan(), "plan").files()))) {
            return checked.continuing(state.revision(), layer);
        }
        final LoadKey load = state.snapshot().load();
        final PublishedState loaded = LoadSession.afterSave(this.loader.settings(),
                XiniStore.prospect(state.evaluator(), load, unlimited(this.loader.settings().loadLimits()), written,
                        Cancellation.NONE, scripts ? LoadSession.scriptInputs(this.loader.settings(), load)
                                : LoadSession.grantInputs(this.loader.settings(), load)),
                load, state.revision(), state.scripts());
        return loaded == null ? state : loaded.continuing(state.revision(), layer);
    }

    /**
     * Lifts the limits that a combination of two allowed sets of files can exceed.
     *
     * <p>A save checks the limits for all of its files together. If only some of them could be written, the old text of
     * one file and the new text of another are on disk side by side, which may be more than the loader allows. The
     * files of the save are all in memory already, so nothing is gained by refusing them here; a limit would only hide
     * keys that are on disk. The next save judges its files by the limits of the loader again.
     *
     * @param limits limits of the loader
     * @return the same limits without those on sums over all files
     */
    @NotNull
    private static LoadLimits unlimited(@NotNull final LoadLimits limits) {
        return limits.withMaxTotalBytes(Long.MAX_VALUE).withMaxKeys(LoadLimits.MAX_KEYS_CEILING)
                .withMaxLoadSteps(Long.MAX_VALUE);
    }

    /**
     * Describes a save without writing and without looking at the files.
     *
     * @param state published state
     * @return planned edits and hashes
     */
    @NotNull
    XiniSaveResult preview(@NotNull final PublishedState state) {
        if (state.live().pending().isEmpty()) {
            return EditResults.saved(List.of(), List.of(), state.plan());
        }
        final SavePlan plan = this.plan(state, this.loader.settings().saveOptions());
        final List<XiniSaveResult.FileOutcome> outcomes = planned(state, plan);
        final LoadOutcome outcome = this.check(state, plan, plan.files());
        final Failure refused = plan.hasErrors() ? Failure.of(DiagnosticList.of(plan.diagnostics()), state.plan())
                : outcome == null || outcome.isLoaded() ? null : outcome.failure();
        if (refused != null) {
            return Exceptions.save(refused, outcomes).result();
        }
        return EditResults.saved(outcomes, plan.diagnostics(), state.plan());
    }

    /**
     * Describes the files of a plan none of which was written.
     *
     * @param state published state
     * @param plan planned files
     * @return outcome of every file
     */
    @NotNull
    private static List<XiniSaveResult.FileOutcome> planned(@NotNull final PublishedState state,
                                                            @NotNull final SavePlan plan) {
        final List<XiniSaveResult.FileOutcome> outcomes = new ArrayList<>(plan.files().size());
        for (final SavePlan.FilePlan file : plan.files()) {
            final XiniSaveResult.Status status = plan.hasErrors() || file.isChanged()
                    ? XiniSaveResult.Status.NOT_ATTEMPTED : XiniSaveResult.Status.UNCHANGED;
            outcomes.add(EditResults.fileOutcome(file(state, file.resource()), status, edits(file.edits()),
                    file.paths(), file.expected().sha256(),
                    file.planned() == null ? null : file.planned().sha256()));
        }
        return outcomes;
    }

    /**
     * Loads the planned text without writing it and reports what the loader would refuse.
     *
     * <p>The plan is already known to read back as the requested values. What it does not know is the schema, and the
     * checks of the whole configuration that a change of one key can break.
     *
     * @param state published state
     * @param plan plan of the save
     * @param files files of the plan that would be written
     * @return the planned state or the errors with the planned text as their source, or null when nothing would change
     * or the plan has errors itself
     */
    @Nullable
    private LoadOutcome check(@NotNull final PublishedState state, @NotNull final SavePlan plan,
                            @NotNull final List<SavePlan.FilePlan> files) {
        if (plan.hasErrors()) {
            return null;
        }
        final Map<ResourceId, XiniFileImage> images = images(files);
        return images.isEmpty() ? null : this.prospect(state, images);
    }

    /**
     * Collects the new images of planned files.
     *
     * @param files planned files
     * @return image of every file that a save would change
     */
    @NotNull
    public static Map<ResourceId, XiniFileImage> images(@NotNull final List<SavePlan.FilePlan> files) {
        final Map<ResourceId, XiniFileImage> images = new HashMap<>();
        for (final SavePlan.FilePlan file : files) {
            final XiniFileImage after = file.after();
            if (after != null && file.isChanged()) {
                images.put(file.resource(), after);
            }
        }
        return images;
    }

    /**
     * Loads a configuration with other text for some of its files, without opening any file.
     *
     * @param state published state
     * @param images new images of files of this configuration
     * @return what a load of these files gives
     */
    @NotNull
    LoadOutcome prospect(@NotNull final PublishedState state, @NotNull final Map<ResourceId, XiniFileImage> images) {
        final LoadKey load = state.snapshot().load();
        return LoadSession.complete(this.loader.settings(),
                XiniStore.prospect(state.evaluator(), load, this.loader.settings().loadLimits(), images,
                        Cancellation.NONE, LoadSession.grantInputs(this.loader.settings(), load)), load,
                state.revision(),
                this.loader.validator(), Cancellation.NONE);
    }

    /**
     * Writes the root file with its pending changes to another disk file.
     *
     * @param state published state
     * @param file destination
     * @throws IllegalArgumentException if the destination is on another file system or is a file of the configuration
     * @throws XiniSaveException if the loader would refuse the files, the includes would not work from the
     * destination, or the destination cannot be written
     * @throws de.splatgames.aether.nodes.control.CancelledException if the thread is interrupted while waiting, or the
     * host token of the loader is cancelled before the file is written
     */
    @Blocking
    void saveTo(@NotNull final PublishedState state, @NotNull final Path file) {
        if (!file.getFileSystem().equals(FileSystems.getDefault())) {
            throw new IllegalArgumentException("the path belongs to another file system");
        }
        final Path target = this.identity(file);
        for (final XiniFile loaded : state.snapshot().files()) {
            final Path path = loaded.path();
            if (path != null && (path.equals(target) || this.identity(path).equals(target))) {
                throw new IllegalArgumentException(
                        "the path is a file of this configuration; save() writes the files it was loaded from");
            }
        }
        final XiniSaveOptions options = this.loader.settings().saveOptions();
        final SavePlan plan = this.plan(state, options);
        this.refuseMovedIncludes(state, plan, target);
        final LoadOutcome outcome = this.check(state, plan, List.of(plan.root()));
        if (outcome != null && !outcome.isLoaded()) {
            throw Exceptions.save(outcome.failure(), planned(state, plan));
        }
        final SaveResult result = this.store.saveTo(plan, file.toAbsolutePath(), options,
                this.loader.settings().hostCancellation());
        project(state, result).orThrow();
    }

    /**
     * Refuses a destination from which the includes of the loaded files would not work as they did.
     *
     * <p>The load check resolves includes beside the root as it was loaded. In another directory a relative include of
     * the root fails or reads another file, and an optional one is dropped or added without a word. Without a jail the
     * directory of the root is also the directory below which includes are allowed, so an absolute include into the
     * old directory would be refused by the next load.
     *
     * @param state published state
     * @param plan planned root
     * @param target real destination
     * @throws XiniSaveException with {@code XINI4044} if the directories differ and the root includes by a relative
     * path, or a file of the configuration lies outside what a load of the destination would allow
     * @since 0.2.0
     */
    @Blocking
    private void refuseMovedIncludes(@NotNull final PublishedState state, @NotNull final SavePlan plan,
                                     @NotNull final Path target) {
        final XiniSourceGraph graph = state.evaluator().get(XiniModelQueries.SOURCE_GRAPH, state.snapshot().load());
        final Path root = graph.rootResource().toPath();
        final Path directory = root == null ? null : this.identity(root).getParent();
        final Path destination = target.getParent();
        if (directory != null && directory.equals(destination)) {
            return;
        }
        for (final IncludeEdgeInfo edge : graph.edgesFrom(graph.rootResource())) {
            if (XiniResolvers.checkIncludePath(edge.written()) instanceof final IncludePathCheck.Accepted accepted
                    && accepted.form() == IncludePathCheck.Form.RELATIVE) {
                throw this.moved(state, plan, target, "it lies in another directory than the loaded file, and '"
                                + Bounded.head(edge.written()) + "' is included relative to it",
                        "save beside the loaded file");
            }
        }
        if (this.loader.settings().jail() != null || destination == null) {
            // a jail allows the same files wherever the root lies
            return;
        }
        final List<Path> allowed = new ArrayList<>();
        allowed.add(destination);
        for (final Path granted : this.loader.settings().allowedRoots()) {
            allowed.add(this.identity(granted));
        }
        for (final XiniDocument document : documents(state)) {
            final ResourceId includer = Objects.requireNonNull(document.image(), "image of a loaded file").resource();
            final Path from = includer.toPath();
            for (final IncludeEdgeInfo edge : graph.edgesFrom(includer)) {
                if (XiniResolvers.checkIncludePath(edge.written()) instanceof final IncludePathCheck.Accepted accepted
                        && accepted.form() != IncludePathCheck.Form.RELATIVE) {
                    final Path base = from == null ? null : from.getParent();
                    final Path written = Path.of(edge.written());
                    this.requireAllowed(state, plan, target, allowed,
                            base == null ? written : base.resolve(written), edge.written());
                }
            }
            if (from != null && !includer.equals(graph.rootResource())) {
                this.requireAllowed(state, plan, target, allowed, from, String.valueOf(from.getFileName()));
            }
        }
    }

    /**
     * Refuses the destination if an included file lies below none of the roots a load of it would allow.
     *
     * @param state published state
     * @param plan planned root
     * @param target real destination
     * @param allowed real roots of a load of the destination
     * @param included included disk file
     * @param name name of the file for the message
     * @throws XiniSaveException with {@code XINI4044} if no root contains the file
     * @since 0.2.0
     */
    @Blocking
    private void requireAllowed(@NotNull final PublishedState state, @NotNull final SavePlan plan,
                                @NotNull final Path target, @NotNull final List<Path> allowed,
                                @NotNull final Path included, @NotNull final String name) {
        final Path real = this.identity(included);
        if (allowed.stream().noneMatch(real::startsWith)) {
            throw this.moved(state, plan, target, "from its directory the included file '" + Bounded.tail(name)
                    + "' is outside the allowed roots", "save above the included files, or allow their directory");
        }
    }

    /**
     * Describes a destination that was refused because of the includes.
     *
     * @param state published state
     * @param plan planned root, which is not written
     * @param target real destination
     * @param reason what would not work
     * @param help what to do instead
     * @return the refusal
     * @since 0.2.0
     */
    @NotNull
    private XiniSaveException moved(@NotNull final PublishedState state, @NotNull final SavePlan plan,
                                    @NotNull final Path target, @NotNull final String reason,
                                    @NotNull final String help) {
        final Diagnostic diagnostic = Diagnostic.builder(XiniSaveCodes.INCLUDES_NOT_MOVABLE,
                        XiniSaveCodes.INCLUDES_NOT_MOVABLE.message(
                                Arg.code("file", Bounded.tail(String.valueOf(target.getFileName()))),
                                Arg.text("reason", reason)))
                .help(help)
                .build();
        final Failure failure = Failure.of(DiagnosticList.of(List.of(diagnostic)), state.plan());
        return Exceptions.save(failure, planned(state, plan));
    }

    /**
     * Finds the file a path leads to, also when that file does not exist.
     *
     * @param file disk path
     * @return real path, or the nearest approximation for a missing file
     */
    @NotNull
    @Blocking
    private Path identity(@NotNull final Path file) {
        final Path absolute = file.toAbsolutePath();
        try {
            return this.files.realPath(absolute);
        } catch (final IOException missing) {
            final Path parent = absolute.normalize().getParent();
            final Path name = absolute.normalize().getFileName();
            if (parent == null || name == null) {
                return absolute.normalize();
            }
            try {
                return this.files.realPath(parent).resolve(name);
            } catch (final IOException unreachable) {
                return absolute.normalize();
            }
        }
    }

    /**
     * Plans the pending changes of one state with the comment rule of the given options.
     *
     * @param state published state
     * @param options save options
     * @return verified plan
     */
    @NotNull
    private SavePlan plan(@NotNull final PublishedState state, @NotNull final XiniSaveOptions options) {
        final ChangeLog log = state.live().pending()
                .withCommentPolicy(CommentPolicy.valueOf(options.commentRemoval().name()));
        return this.store.plan(state.evaluator(), state.snapshot().load(), log, Cancellation.NONE);
    }

    /**
     * Converts a store result to its public form.
     *
     * @param state state before the save
     * @param result store result
     * @return public result holding the exception of a failure
     */
    @NotNull
    private static XiniSaveResult project(@NotNull final PublishedState state, @NotNull final SaveResult result) {
        final List<XiniSaveResult.FileOutcome> outcomes = new ArrayList<>(result.files().size());
        SaveResult.FileResult conflict = null;
        for (final SaveResult.FileResult file : result.files()) {
            outcomes.add(EditResults.fileOutcome(file(state, file.resource()),
                    XiniSaveResult.Status.valueOf(file.status().name()), edits(file.edits()), file.paths(),
                    file.beforeHash(), file.afterHash()));
            if (conflict == null && file.status() == SaveResult.Status.CONFLICT) {
                conflict = file;
            }
        }
        final List<Diagnostic> diagnostics = result.diagnostics();
        final DiagnosticList list = DiagnosticList.of(diagnostics);
        if (!list.hasErrors()) {
            return EditResults.saved(outcomes, diagnostics, state.plan());
        }
        final Failure failure = Failure.of(list, state.plan());
        final XiniSaveException exception = conflict == null ? Exceptions.save(failure, outcomes)
                : Exceptions.saveConflict(failure, outcomes, file(state, conflict.resource()),
                        conflict.beforeHash(), conflict.currentHash());
        return exception.result();
    }

    /**
     * Copies edits to their public form; the store masked secret text already.
     *
     * @param edits planned edits
     * @return public edits in source order
     */
    @NotNull
    private static List<XiniSaveResult.Edit> edits(@NotNull final List<SavePlan.Edit> edits) {
        final List<XiniSaveResult.Edit> result = new ArrayList<>(edits.size());
        for (final SavePlan.Edit edit : edits) {
            result.add(EditResults.edit(edit.offset(), edit.length(), edit.line(), edit.replacement()));
        }
        return result;
    }

    /**
     * Returns the loaded file behind a saved resource.
     *
     * @param state state before the save
     * @param resource saved resource
     * @return loaded file
     */
    @NotNull
    private static XiniFile file(@NotNull final PublishedState state, @NotNull final ResourceId resource) {
        return Objects.requireNonNull(state.snapshot().file(resource), "loaded file of a saved resource");
    }

    /**
     * Holds the result of one save until the configuration has stored the next state.
     *
     * @param next state after the save, the previous one when nothing was settled
     * @param result public outcome
     * @param cancelled whether the save was interrupted after its first file
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Attempt(@NotNull PublishedState next, @NotNull XiniSaveResult result, boolean cancelled) {
    }

    /**
     * Holds what a document does to the unsaved changes.
     *
     * @param replaced paths of changes that the document replaces
     * @param conflicts changes that neither stay nor are known to the document
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Decision(@NotNull Set<XiniPath> replaced, @NotNull List<LiveReplay.Drop> conflicts) {
    }

    /**
     * Holds files that are planned and checked, but not written.
     *
     * @param state state the files belong to
     * @param plan planned files, or null without unsaved changes
     * @param checked state a load of all planned files gives, or null when there is none
     * @param refused outcome of the save when the loader would refuse the files, otherwise null
     * @param isFinal whether the state already describes the files after the save
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Prepared(@NotNull PublishedState state, @Nullable SavePlan plan, @Nullable PublishedState checked,
                    @Nullable XiniSaveResult refused, boolean isFinal) {

        /**
         * Returns the same files with the complete state that is current after they were written.
         *
         * @param after state with the planned files and every change that stays
         * @return prepared files
         */
        @NotNull
        Prepared followedBy(@NotNull final PublishedState after) {
            return new Prepared(after, this.plan, this.checked, this.refused, true);
        }
    }

    /**
     * Stores the content of a text or byte source inside the configuration.
     *
     * <p>A save replaces the content here and never in the descriptor the caller passed to the loader.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class HeldContent implements SaveFiles.Slot {

        /**
         * Creates the view of the enclosing configuration's source.
         */
        private HeldContent() {
        }

        /**
         * Returns the content of the last load or save.
         *
         * @return held bytes
         */
        @Override
        public byte @Nullable [] read() {
            return Objects.requireNonNull(LiveSaves.this.source, "source").heldBytes();
        }

        /**
         * Reports that held content can always be replaced.
         *
         * @return {@code true}
         */
        @Override
        public boolean isWritable() {
            return true;
        }

        /**
         * Replaces the held content.
         *
         * @param bytes new content
         */
        @Override
        public void write(@NotNull final byte[] bytes) {
            LiveSaves.this.source = Objects.requireNonNull(LiveSaves.this.source, "source").withBytes(bytes);
        }
    }
}
