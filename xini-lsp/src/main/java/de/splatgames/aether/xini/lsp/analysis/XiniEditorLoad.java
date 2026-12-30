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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.pipeline.query.QueryEngine;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceLimitException;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.library.LibraryModules;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import java.util.regex.Pattern;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Runs the XINI model over the editor's view of one document for the length of one provider call.
 *
 * <p>The analysis host offers language providers no input of their own and no tracked text read outside a provider
 * call, so the XINI queries cannot live on the host's engine. A load therefore has a {@link QueryEngine} of its own,
 * seeded with load options whose resource snapshot reads through {@link FeatureContext#resolver()}. Every file the
 * model reads goes through that resolver: an unsaved buffer wins over disk, and the host records the read as a
 * dependency of the running feature, so it memoises the feature's result and runs it again exactly when a file the load
 * read, an overlay or the settings change. The engine runs on the calling thread and observes the context's
 * cancellation.
 *
 * <p>Spans of the model's own source map are translated to the host's source map by {@link #hostSpan(Span)}, because
 * the host locates only spans of its own units. Both maps hold the same text of the same revision, read through the
 * same resolver, so a translation keeps the offsets and replaces the unit.
 *
 * <h2>Lifetime</h2>
 * A load is valid only during the provider call whose context opened it. The context's resolver and query access end
 * with the call, and so does every use of the load. What a load computed can outlive the call: a load of
 * {@link #openShared(FeatureContext, VfsPath)} gives it back at {@link #close()}, and a later request continues with
 * it. After an edit it computes only what the edit changed.
 *
 * <h2>Thread safety</h2>
 * Not thread-safe; a load is confined to the thread of its provider call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class XiniEditorLoad implements AutoCloseable {

    /**
     * What marks a text that may hold scripts.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final Pattern SCRIPT = Pattern.compile("\\$\\{|\\b(script|fn|check)\\b");

    /**
     * Feature context that opened the load.
     */
    @NotNull
    private final FeatureContext context;

    /**
     * The evaluator with what it computed; its evaluator is {@code null} when the root did not resolve.
     */
    @NotNull
    private final LoadState state;

    /**
     * The cache that the state goes back to when the load is closed, or {@code null} for a load that is not kept.
     */
    @Nullable
    private final LoadCache cache;

    /**
     * Resource of the context's own document, or {@code null} when its path did not resolve.
     */
    @Nullable
    private final ResourceId document;

    /**
     * Whether the root is the door of the module whose part the context's document is, so that the document is the
     * file that {@link #rootFile()} names.
     *
     * @since 0.2.0
     */
    private final boolean throughDoor;

    /**
     * Host units already looked up, by the canonical resource the model read.
     */
    @NotNull
    private final Map<ResourceId, HostUnit> hostUnits = new HashMap<>();

    /**
     * Source graph of the load once it was asked for.
     */
    @Nullable
    private XiniSourceGraph graph;

    /**
     * Stores the parts of an opened load.
     *
     * @param context feature context of the provider call
     * @param state the evaluator of the load
     * @param cache the cache that the state goes back to, or {@code null} for a load that is not kept
     * @param throughDoor whether the root is the door of the module whose part the context's document is
     */
    private XiniEditorLoad(@NotNull final FeatureContext context, @NotNull final LoadState state,
                           @Nullable final LoadCache cache, final boolean throughDoor) {
        this.context = context;
        this.state = state;
        this.cache = cache;
        this.document = state.resources().resolve(context.path().value(), null)
                instanceof final ResourceLookup.Found found ? found.resource() : null;
        this.throughDoor = throughDoor && this.document != null;
    }

    /**
     * Returns the root that a load of a file is read from: the door of its module when the file is a part that the
     * door lists and is the context's own document, otherwise the file itself.
     *
     * @param context feature context of the running provider call
     * @param root path of the file
     * @return the door, or {@code null} when the file itself is the root
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @Nullable
    private static VfsPath door(@NotNull final FeatureContext context, @NotNull final VfsPath root) {
        return root.equals(context.path()) ? ModuleDoors.door(context) : null;
    }

    /**
     * Opens the load of the context's document.
     *
     * <p>The document's path is resolved through a resource snapshot over the context's resolver. A path that does not
     * resolve gives an empty load, which {@link #isLoaded()} reports and which yields no diagnostics. Otherwise the
     * load options carry the snapshot, the symbols of the editor settings ({@link EditorSymbols}), the default limits
     * and profile, and a script ceiling of {@code allow} for every file. The ceiling lets each file's own
     * {@code #scripts} request decide whether its scripts are analysed; nothing reads a computed value, so no script
     * runs. The grants of the host are not known and not seeded. The settings are read through the context, so the
     * host runs a check again when they change.
     *
     * @param context feature context of the running provider call
     * @return a new load, valid until the provider call returns
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws IllegalStateException if the provider call has already ended
     */
    @NotNull
    public static XiniEditorLoad open(@NotNull final FeatureContext context) {
        Objects.requireNonNull(context, "context");
        return open(context, context.path());
    }

    /**
     * Opens the load whose root is another document, read through the context of the running provider call.
     *
     * <p>The load is built as {@link #open(FeatureContext)} builds the load of the context's own document, with
     * {@code root} as its root file. Every file is read through the context's resolver, so an unsaved buffer wins and
     * the host records each read. {@link #hostSpan(Span)} maps the context's own document to the context's unit
     * whether or not it is the root, and every other file to a host unit holding the text the model read.
     *
     * @param context feature context of the running provider call
     * @param root path of the load's root file
     * @return a new load, valid until the provider call returns; empty when {@code root} does not resolve
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the provider call has already ended
     */
    @NotNull
    public static XiniEditorLoad open(@NotNull final FeatureContext context, @NotNull final VfsPath root) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(root, "root");
        final VfsPath door = door(context, root);
        final XiniEditorLoad load = new XiniEditorLoad(context,
                new LoadState(context, door == null ? root : door, false), null, door != null);
        return load.missesDocument()
                ? new XiniEditorLoad(context, new LoadState(context, root, false), null, false) : load;
    }

    /**
     * Opens the load of a root file and continues with what an earlier request computed, as far as no edit since then
     * changed it.
     *
     * <p>The load equals one of {@link #open(FeatureContext, VfsPath)}. It must be closed when the provider call ends;
     * a load that is not closed only leaves nothing for the next request.
     *
     * @param context feature context of the running provider call
     * @param root path of the load's root file
     * @return a load, valid until it is closed; empty when {@code root} does not resolve
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the provider call has already ended
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static XiniEditorLoad openShared(@NotNull final FeatureContext context, @NotNull final VfsPath root) {
        final LoadCache cache = LoadCache.of(context);
        final VfsPath door = door(context, root);
        final XiniEditorLoad load = new XiniEditorLoad(context,
                cache.take(context, door == null ? root : door, false), cache, door != null);
        if (!load.missesDocument()) {
            return load;
        }
        load.close();
        return new XiniEditorLoad(context, cache.take(context, root, false), cache, false);
    }

    /**
     * Finds the closed files of the load of the context's document that have another text on the disk.
     *
     * <p>That happens when an editor does not report the change of a file, for example because it lies outside of its
     * project. Included files that are new or gone count as well. Line ends and a byte order mark make no difference,
     * and neither does a file that cannot be read or whose folder is missing.
     *
     * @param context feature context of the running provider call
     * @return the paths of the files, by name
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws IllegalStateException if the provider call has already ended
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @Blocking
    @NotNull
    @Unmodifiable
    public static List<VfsPath> changedFiles(@NotNull final FeatureContext context) {
        final DiskContext disk = new DiskContext(Objects.requireNonNull(context, "context"));
        try (XiniEditorLoad load = openShared(disk, disk.path())) {
            if (load.isLoaded()) {
                // the graph is what reads the files
                final XiniSourceGraph _ = load.graph();
            }
            return disk.changes().keySet().stream().map(VfsPath::of).toList();
        }
    }

    /**
     * Opens the load that a root file would have if some of its files had another text.
     *
     * <p>It is read as {@link #openForHelp(FeatureContext, VfsPath)} reads. Nothing of it is kept for a later request.
     * Its spans
     * count in the other texts, so {@link #hostSpan(Span)} and {@link #locate(Span)} have no meaning for a file that
     * has one.
     *
     * @param context feature context of the running provider call
     * @param root path of the load's root file
     * @param texts the texts to read in the place of what the host has, by file
     * @return a new load, valid until the provider call returns; empty when {@code root} does not resolve
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the provider call has already ended
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    public static XiniEditorLoad openEdited(@NotNull final FeatureContext context, @NotNull final VfsPath root,
                                            @NotNull final Map<ResourceId, String> texts) {
        final VfsPath door = door(context, root);
        VfsPath read = door == null ? root : door;
        XiniEditorLoad written = new XiniEditorLoad(context, new LoadState(context, read, false, texts), null,
                door != null);
        if (written.missesDocument()) {
            read = root;
            written = new XiniEditorLoad(context, new LoadState(context, read, false, texts), null, false);
        }
        return written.leavesScriptsUnread()
                ? new XiniEditorLoad(context, new LoadState(context, read, true, texts), null, written.throughDoor)
                : written;
    }

    /**
     * Opens the load of the context's document that the editor helps with.
     *
     * <p>Help does not depend on whether a file asks to run its scripts, because the editor never runs any; what a file
     * says about running decides about the messages of the library alone. This is the load as written unless a file of
     * it holds scripts that it does not run. Then it is another load whose files are all read as if they ran theirs. It
     * tells nothing about what is wrong. A document with scripts and without the word {@code #scripts} cannot run them,
     * so the load as written is not opened for it.
     *
     * @param context feature context of the running provider call
     * @return a load, valid until it is closed; empty when the document does not resolve
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws IllegalStateException if the provider call has already ended
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    public static XiniEditorLoad openForHelp(@NotNull final FeatureContext context) {
        final String text = Objects.requireNonNull(context, "context").text().asString();
        // asking a load costs as much as using it
        if (text.startsWith("#xini") && !text.contains("#scripts") && SCRIPT.matcher(text).find()) {
            return openAssumed(context, context.path());
        }
        return openForHelp(context, context.path());
    }

    /**
     * Opens the load of a root file that the editor helps with, as {@link #openForHelp(FeatureContext)} does for the
     * context's own document.
     *
     * @param context feature context of the running provider call
     * @param root path of the load's root file
     * @return a load, valid until it is closed; empty when {@code root} does not resolve
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the provider call has already ended
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    public static XiniEditorLoad openForHelp(@NotNull final FeatureContext context, @NotNull final VfsPath root) {
        final XiniEditorLoad written = openShared(context, root);
        if (!written.leavesScriptsUnread()) {
            return written;
        }
        written.close();
        return openAssumed(context, root);
    }

    /**
     * Opens the load of a root file whose files are all read as if they ran their scripts.
     *
     * @param context feature context of the running provider call
     * @param root path of the load's root file
     * @return a load, valid until it is closed
     * @since 0.2.0
     */
    @NotNull
    static XiniEditorLoad openAssumed(@NotNull final FeatureContext context, @NotNull final VfsPath root) {
        final LoadCache cache = LoadCache.of(context);
        final VfsPath door = door(context, root);
        final XiniEditorLoad load = new XiniEditorLoad(context,
                cache.take(context, door == null ? root : door, true), cache, door != null);
        if (!load.missesDocument()) {
            return load;
        }
        load.close();
        return new XiniEditorLoad(context, cache.take(context, root, true), cache, false);
    }

    /**
     * Tells whether a load through a door did not read the context's document after all, so that the document is read
     * alone: its line stands in a branch that is not active, or the load ended at a limit before it.
     *
     * @return {@code true} if the root is a door and the document is no file of the load
     * @since 0.2.0
     */
    private boolean missesDocument() {
        return this.throughDoor && isLoaded() && own() == null;
    }

    /**
     * Tells whether a file of the load holds scripts that it does not run, so that help needs another reading of it.
     *
     * @return {@code true} if there is such a file
     * @since 0.2.0
     */
    boolean leavesScriptsUnread() {
        if (!this.isLoaded()) {
            return false;
        }
        for (final XiniDocument read : this.graph().documents()) {
            final XiniFileImage image = read.image();
            if (image != null && read.level() == XiniLevel.XINI && SCRIPT.matcher(read.text()).find()
                    && !this.evaluator().get(XiniModelQueries.SCRIPT_MODE, new FileKey(this.key(), image.resource()))
                    .runsScripts()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Ends the use of the load and keeps what it computed for the next request, also when this one was cancelled.
     */
    @Override
    public void close() {
        if (this.cache != null && this.isLoaded()) {
            this.cache.give(this.state);
        }
    }

    /**
     * Returns an object that is kept with what the load computed, creating it on first use.
     *
     * <p>The object must depend on the files of the load alone, never on the provider call.
     *
     * @param <T> the type of the object
     * @param type the class that identifies the object
     * @param create creates the object
     * @return the object, the same one until a file of the load changes or a request is cancelled
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public <T> T kept(@NotNull final Class<T> type, @NotNull final Supplier<T> create) {
        return this.state.kept(type, create);
    }

    /**
     * Returns the cancellation of the provider call that opened the load.
     *
     * @return the context's request and revision cancellation
     */
    @NotNull
    public Cancellation cancellation() {
        return this.context.cancellation();
    }

    /**
     * Returns whether the document resolved and the model can be asked.
     *
     * @return {@code true} unless the load is empty
     */
    @Contract(pure = true)
    public boolean isLoaded() {
        return this.state.evaluator() != null;
    }

    /**
     * Returns the evaluator that holds the options and files of the load.
     *
     * @return the query engine of this provider call
     * @throws IllegalStateException if the load is empty
     */
    @NotNull
    public QueryEngine evaluator() {
        final QueryEngine evaluator = this.state.evaluator();
        if (evaluator == null) {
            throw new IllegalStateException("the document did not resolve");
        }
        return evaluator;
    }

    /**
     * Returns the identity of the load.
     *
     * @return the load key of the document's resource
     * @throws IllegalStateException if the load is empty
     */
    @NotNull
    public LoadKey key() {
        final LoadKey key = this.state.key();
        if (key == null) {
            throw new IllegalStateException("the document did not resolve");
        }
        return key;
    }

    /**
     * Returns the resource of the context's own document, which is the root of the load unless the load was opened
     * for another root.
     *
     * @return the document's canonical resource, or {@code null} when its path does not resolve
     */
    @Nullable
    public ResourceId document() {
        return this.document;
    }

    /**
     * Returns the file key of the root of the load, or of the context's own document when the load reads it through
     * the door of its module.
     *
     * @return the file that the load is about
     * @throws IllegalStateException if the load is empty
     */
    @NotNull
    public FileKey rootFile() {
        final LoadKey load = this.key();
        return new FileKey(load, this.throughDoor ? Objects.requireNonNull(this.document, "document") : load.root());
    }

    /**
     * Tells whether the load reads the context's own document through the door of its module, which is the real root.
     *
     * @return whether the root is a door and the document one of its parts
     * @since 0.2.0
     */
    public boolean isThroughDoor() {
        return this.throughDoor;
    }

    /**
     * Returns the document the load is about: the root, or the context's own part when the root is its door.
     *
     * @return the document, or {@code null} when the graph holds none
     * @throws IllegalStateException if the load is empty
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @Nullable
    public XiniDocument own() {
        return this.throughDoor ? this.graph().find(Objects.requireNonNull(this.document, "document"))
                : this.graph().root();
    }

    /**
     * Returns the source graph of the load, computing it on first use.
     *
     * @return the files and source map the model read
     * @throws IllegalStateException if the load is empty
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public XiniSourceGraph graph() {
        XiniSourceGraph current = this.graph;
        if (current == null) {
            current = this.evaluator().get(XiniModelQueries.SOURCE_GRAPH, this.key());
            this.graph = current;
        }
        return current;
    }

    /**
     * Translates a span of the model's source map to the host's source map.
     *
     * <p>A span inside an expansion is first reduced to its file range. The file's resource then selects the host unit:
     * the document's own resource maps to the context's unit, and any other resource to a host unit holding the text
     * the model read for that file. Offsets stay as they are, except in an included module of the standard library: the
     * model reads it as one text joined from its parts, while the editor shows each part as a document of its own, so a
     * span there moves to the part that holds it.
     *
     * @param xini span of a unit of the load's source map
     * @return the same range in a host unit, or {@code null} when the span names no unit of the load, has no file
     *         resource, names a file the host cannot hold or reaches beyond the host text
     * @throws NullPointerException if {@code xini} is {@code null}
     * @throws IllegalStateException if the load is empty
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public Span hostSpan(@NotNull final Span xini) {
        Objects.requireNonNull(xini, "xini");
        final SourceMap sources = this.graph().sources();
        if (sources.findUnit(xini.unit()) == null) {
            return null;
        }
        final Span file;
        try {
            final Span range = sources.fileRange(xini);
            file = range == null ? sources.fileLocation(xini) : range;
        } catch (final IllegalArgumentException | IndexOutOfBoundsException exception) {
            return null;
        }
        if (file == null) {
            return null;
        }
        final SourceUnit unit = sources.findUnit(file.unit());
        final String module = unit == null || unit.resource() == null ? null : LibraryModules.moduleOf(unit.resource());
        if (module != null) {
            return this.librarySpan(module, unit, file);
        }
        final HostUnit host = this.hostUnit(unit);
        if (host.id() == null || file.end() > host.length()) {
            return null;
        }
        return new Span(host.id(), file.start(), file.end());
    }

    /**
     * Moves a span of an included module of the standard library to the part of the module that holds it.
     *
     * @param module id of the module
     * @param unit the model's unit of the joined module text
     * @param file the span in that unit
     * @return the span in the host unit of the part, or {@code null} when the model read another text or the span
     *         crosses parts
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @Nullable
    private Span librarySpan(@NotNull final String module, @NotNull final SourceUnit unit, @NotNull final Span file) {
        if (!unit.text().asString().equals(LibraryModules.text(module))) {
            return null;
        }
        final LibraryModules.PartPlace start = LibraryModules.locate(module, file.start());
        final LibraryModules.PartPlace end = LibraryModules.locate(module, file.end());
        if (start == null || end == null || !start.part().equals(end.part()) || end.offset() < start.offset()) {
            return null;
        }
        final LibraryPart part = start.part();
        HostUnit host = this.hostUnits.get(part.resource());
        if (host == null) {
            host = HostUnit.NONE;
            try {
                final SourceUnit added = this.context.unit().map()
                        .addRoot(SourceText.of(part.resource().canonical(), part.text()), part.resource());
                host = new HostUnit(added.id(), added.length());
            } catch (final IllegalArgumentException | SourceLimitException exception) {
                // The host cannot hold the part; the span has no place there.
            }
            this.hostUnits.put(part.resource(), host);
        }
        return host.id() == null || end.offset() > host.length() ? null
                : new Span(host.id(), start.offset(), end.offset());
    }

    /**
     * Continues with another text of the document, without a change in the editor.
     *
     * <p>Only what depends on the text is computed again. Spans and trees taken from the load before belong to the text
     * before. The next load of the document has the text of the editor again.
     *
     * @param text the text
     * @return {@code false} when the load cannot go on and is empty from now on
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalStateException if the load is empty
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    boolean replaceText(@NotNull final String text) {
        final ResourceId changed = this.rootFile().resource();
        Objects.requireNonNull(text, "text");
        this.state.detach();
        this.graph = null;
        this.hostUnits.clear();
        return this.state.attach(this.context, replacing(this.context, changed, text));
    }

    /**
     * Continues a load that was released, with another text of its root file.
     *
     * @param context feature context of the running provider call
     * @param state what {@link #release()} returned
     * @param text the text to read in the place of what the host has
     * @return the load, valid until the provider call returns, or {@code null} when nothing of it can be used
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @Nullable
    static XiniEditorLoad resume(@NotNull final FeatureContext context, @NotNull final LoadState state,
                                 @NotNull final String text) {
        Objects.requireNonNull(context, "context");
        final LoadKey key = Objects.requireNonNull(state, "state").key();
        final boolean throughDoor = !state.root().equals(context.path());
        final ResourceId changed = throughDoor && state.resources().resolve(context.path().value(), null)
                instanceof final ResourceLookup.Found found ? found.resource() : key == null ? null : key.root();
        return key != null && changed != null && state.attach(context, replacing(context, changed,
                Objects.requireNonNull(text, "text"))) ? new XiniEditorLoad(context, state, null, throughDoor) : null;
    }

    /**
     * Ends this load without a loss of what it computed.
     *
     * @return the state to pass to {@link #resume}, which belongs to no request
     * @since 0.2.0
     */
    @NotNull
    LoadState release() {
        this.state.detach();
        return this.state;
    }

    /**
     * Reads one file with another text.
     *
     * @param context feature context of the running provider call
     * @param changed the file
     * @param text its text
     * @return a resolver that reads everything else like the host
     * @since 0.2.0
     */
    @NotNull
    private static ResourceResolver replacing(@NotNull final FeatureContext context, @NotNull final ResourceId changed,
                                              @NotNull final String text) {
        final ResourceResolver host = context.resolver();
        final SourceText replacement = SourceText.of(context.text().name(), text);
        return new ResourceResolver() {

            /**
             * Resolves a path like the host.
             *
             * @param request the requested path
             * @param base the including file, or {@code null} for a root
             * @return the answer of the host
             */
            @NotNull
            @Override
            public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
                return host.resolve(request, base);
            }

            /**
             * Reads a file like the host, but for the changed one.
             *
             * @param resource the file
             * @param cancellation the token of the read
             * @return the text
             */
            @NotNull
            @Override
            public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
                final LoadResult read = host.load(resource, cancellation);
                return resource.equals(changed) && read instanceof final LoadResult.Loaded loaded
                        ? new LoadResult.Loaded(replacement, loaded.charset(), loaded.replacedMalformedInput()) : read;
            }
        };
    }

    /**
     * Translates a suggestion of the model's source map to the host's source map.
     *
     * <p>An edit has to stand exactly where it was meant, so this is stricter than {@link #hostSpan(Span)}: an edit in
     * an expansion is mapped only to the spelling that was copied from the file, never to the range of the whole
     * expansion, and the host has to hold a text of the same length as the model read. One edit without a place in the
     * host's files drops the whole suggestion, because half a fix is none.
     *
     * @param xini suggestion whose edits name units of the load's source map
     * @return the suggestion with the same title, applicability and style on host units, or {@code null} when an edit
     *         has no exact place in a file the host holds
     * @throws NullPointerException if {@code xini} is {@code null}
     * @throws IllegalStateException if the load is empty
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @Nullable
    Suggestion hostSuggestion(@NotNull final Suggestion xini) {
        Objects.requireNonNull(xini, "xini");
        final SourceMap sources = this.graph().sources();
        final Suggestion written = Provenance.mapToEditable(xini, sources);
        if (written == null) {
            return null;
        }
        final List<TextEdit> edits = new ArrayList<>(written.edits().size());
        for (final TextEdit edit : written.edits()) {
            final Span span = edit.span();
            final SourceUnit unit = sources.findUnit(span.unit());
            final HostUnit host = this.hostUnit(unit);
            if (unit == null || host.id() == null || host.length() != unit.length() || span.end() > unit.length()) {
                return null;
            }
            edits.add(new TextEdit(new Span(host.id(), span.start(), span.end()), edit.replacement()));
        }
        return Suggestion.of(written.message(), written.applicability(), edits).withStyle(written.style());
    }

    /**
     * Returns the host unit that holds the text of a unit of the load, looking it up on first use.
     *
     * @param unit unit of the load's source map, or {@code null} when the map has none
     * @return the host unit, or a unit without identity when there is no unit, no file resource or no host text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    private HostUnit hostUnit(@Nullable final SourceUnit unit) {
        final ResourceId resource = unit == null ? null : unit.resource();
        if (resource == null) {
            return HostUnit.NONE;
        }
        HostUnit host = this.hostUnits.get(resource);
        if (host == null) {
            host = this.lookUp(resource, unit);
            this.hostUnits.put(resource, host);
        }
        return host;
    }

    /**
     * Locates a span of the model's source map as a host file range.
     *
     * <p>The span is translated by {@link #hostSpan(Span)} and then located by the context, which assigns a file id to
     * a file the host has not seen yet.
     *
     * @param xini span of a unit of the load's source map
     * @return the host file and UTF-16 range, or {@code null} when the span has no host span or the host cannot locate
     *         it
     * @throws NullPointerException if {@code xini} is {@code null}
     * @throws IllegalStateException if the load is empty
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public FileRange locate(@NotNull final Span xini) {
        final Span host = this.hostSpan(xini);
        return host == null ? null : this.context.locate(host);
    }

    /**
     * Finds the host unit of a resource the model read.
     *
     * <p>The context's own document maps to the context's unit, whether or not it is the root of the load. Any other
     * file is entered into the host's source map from the text the model itself read, so the host is never asked to
     * parse it: its document limit applies to the document under check only, and a failed parse of an included file
     * could not be told apart from a failed check. The host map interns equal text of a resource, so a file the host
     * has parsed shares its unit.
     *
     * @param resource canonical resource of a file of the load
     * @param model the model's unit that holds the file's text
     * @return the host unit and its length, or a unit without identity when the host cannot hold the file
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private HostUnit lookUp(@NotNull final ResourceId resource, @NotNull final SourceUnit model) {
        if (resource.equals(this.document)) {
            final SourceUnit root = this.context.unit();
            return new HostUnit(root.id(), root.length());
        }
        try {
            VfsPath.of(resource.canonical());
            final SourceUnit host = this.context.unit().map().addRoot(model.text(), resource);
            return new HostUnit(host.id(), host.length());
        } catch (final IllegalArgumentException | SourceLimitException exception) {
            return HostUnit.NONE;
        }
    }

    /**
     * Pairs a host unit with the length of its text.
     *
     * @param id host unit, or {@code null} when the host has no unit for the resource
     * @param length text length in UTF-16 units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record HostUnit(@Nullable SourceId id, int length) {

        /**
         * The answer for a resource the host has no unit for.
         */
        @NotNull
        private static final HostUnit NONE = new HostUnit(null, 0);
    }
}
