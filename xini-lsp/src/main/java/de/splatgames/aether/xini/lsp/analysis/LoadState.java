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
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.IdeSettings;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.pipeline.query.QueryEngine;
import de.splatgames.aether.nodes.query.IncrementalQueryEngine;
import de.splatgames.aether.nodes.query.Snapshot;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.lsp.internal.RecentParses;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.KnownDocuments;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.secret.MessageMasking;
import de.splatgames.aether.xini.model.source.FileRead;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.type.TypeResolver;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * The part of an editor load that does not depend on the request: the query engine with everything it has computed.
 *
 * <p>A state can serve several requests one after the other. It records every answer it got from the host, the failed
 * ones included, and {@link #attach(FeatureContext)} asks for all of them again. A text that changed becomes an input
 * of the engine, which then computes only what depends on it. Any other difference ends the state. Asking again also
 * tells the host which files the new request depends on.
 *
 * <h2>Memory</h2>
 * The engine drops what no request of the last {@value #KEPT_REVISIONS} edits needed, and keeps the answers for
 * {@value #KEPT_CARETS} carets. The recorded answers have a bound of their own, because a path that is being typed
 * leaves one for every key press.
 *
 * <h2>Thread safety</h2>
 * A state serves one request at a time. The recorded answers may be written by any thread of that request.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LoadState {

    /**
     * Maximum query nesting of one load, the same bound the library's loader uses.
     */
    private static final int QUERY_DEPTH = 128;

    /**
     * Edits that a computed value outlives without being needed.
     *
     * @since 0.2.0
     */
    private static final int KEPT_REVISIONS = 4;

    /**
     * Carets whose types are kept. An editor asks for completion and for the signature at one caret, and each edit
     * moves it.
     *
     * @since 0.2.0
     */
    private static final int KEPT_CARETS = 4;

    /**
     * Recorded answers that a state may always hold.
     *
     * @since 0.2.0
     */
    private static final int MIN_ANSWERS = 256;

    /**
     * The path of the root file.
     */
    @NotNull
    private final VfsPath root;

    /**
     * The settings that define symbols.
     */
    @NotNull
    private final Map<String, String> symbols;

    /**
     * The answers of the host to path requests.
     */
    @NotNull
    private final Map<Request, ResourceLookup> lookups = new ConcurrentHashMap<>();

    /**
     * The answers of the host to reads.
     */
    @NotNull
    private final Map<ResourceId, LoadResult> reads = new ConcurrentHashMap<>();

    /**
     * Texts that stand for what the host has, by file; empty unless the load answers what an edit would do.
     *
     * @since 0.2.0
     */
    @NotNull
    private final Map<ResourceId, String> texts;

    /**
     * The snapshot that the engine reads through. It answers with what it saw first, so a text that changed later
     * reaches the engine as an input.
     */
    @NotNull
    private final ResourceSnapshot resources;

    /**
     * Objects that callers keep with the state, by their class.
     */
    @NotNull
    private final Map<Class<?>, Object> kept = new HashMap<>();

    /**
     * The context of the current request, or {@code null} between two requests.
     */
    @Nullable
    private volatile FeatureContext context;

    /**
     * The engine that outlives the requests, or {@code null} when the root did not resolve.
     *
     * @since 0.2.0
     */
    @Nullable
    private final IncrementalQueryEngine engine;

    /**
     * The types that the scripts of each file declare, as the engine knows them.
     *
     * @since 0.2.0
     */
    @NotNull
    private final Map<FileKey, TypeResolver> types = new HashMap<>();

    /**
     * Whether a file has changed since the declared types were compared.
     *
     * @since 0.2.0
     */
    private boolean typesOutdated = true;

    /**
     * The view of the current request, which ends with its cancellation, or {@code null} between two requests.
     *
     * @since 0.2.0
     */
    @Nullable
    private Snapshot snapshot;

    /**
     * Largest number of recorded answers, or 0 until the first request has ended.
     *
     * @since 0.2.0
     */
    private int maxAnswers;

    /**
     * Whether every file is read as if it ran its scripts.
     *
     * @since 0.2.0
     */
    private final boolean assumed;

    /**
     * The identity of the load, or {@code null} when the root did not resolve.
     */
    @Nullable
    private final LoadKey key;

    /**
     * Opens the load of a root file for a request.
     *
     * @param context the context of the request
     * @param root the path of the root file
     * @param assumed whether every file is read as if it ran its scripts
     * @throws NullPointerException if an argument is {@code null}
     */
    LoadState(@NotNull final FeatureContext context, @NotNull final VfsPath root, final boolean assumed) {
        this(context, root, assumed, Map.of());
    }

    /**
     * Opens the load of a root file for a request, with other texts for some of its files.
     *
     * @param context the context of the request
     * @param root the path of the root file
     * @param assumed whether every file is read as if it ran its scripts
     * @param texts the texts that stand for what the host has, by file
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    LoadState(@NotNull final FeatureContext context, @NotNull final VfsPath root, final boolean assumed,
              @NotNull final Map<ResourceId, String> texts) {
        this.context = Objects.requireNonNull(context, "context");
        this.texts = Map.copyOf(Objects.requireNonNull(texts, "texts"));
        this.root = Objects.requireNonNull(root, "root");
        this.assumed = assumed;
        this.symbols = symbols(context.settings());
        this.resources = XiniResolvers.snapshot(new Recorder());
        if (!(this.resources.resolve(root.value(), null) instanceof final ResourceLookup.Found found)) {
            this.engine = null;
            this.key = null;
            return;
        }
        this.key = LoadKey.of(found.resource());
        final XiniLoadOptions options = XiniLoadOptions.of(this.resources)
                .withSymbols(EditorSymbols.from(context.settings()))
                .withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW));
        this.engine = IncrementalQueryEngine.builder()
                .maxDepth(QUERY_DEPTH)
                .sweepAfter(KEPT_REVISIONS)
                .lru(XiniScriptQueries.CARET_TYPES, KEPT_CARETS)
                .build();
        this.engine.update(inputs -> {
            inputs.set(XiniModelQueries.LOAD_OPTIONS, this.key, options);
            inputs.set(MessageMasking.SHOWN_IN_FULL, this.key, Boolean.TRUE);
            inputs.set(XiniModelQueries.SCRIPTS_ASSUMED, this.key, assumed);
            inputs.set(XiniModelQueries.KNOWN_DOCUMENTS, this.key, KnownDocuments.create(RecentParses::find));
        });
        this.snapshot = this.engine.snapshot(context.cancellation());
        this.declareTypes(this.engine, this.key, context.cancellation());
    }

    /**
     * Tells the model which types the scripts of the files declare.
     *
     * <p>The model reads them from an input, because they come from the script analysis of the same load. The types of
     * a script do not depend on the annotations of the keys, so one round is enough.
     *
     * @param target the engine of the load
     * @param load the identity of the load
     * @param cancellation the token of the request
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed; the next request
     *         compares the types again
     * @since 0.2.0
     */
    private void declareTypes(@NotNull final IncrementalQueryEngine target, @NotNull final LoadKey load,
                              @NotNull final Cancellation cancellation) {
        final Snapshot before = this.snapshot;
        if (before == null || !this.typesOutdated) {
            return;
        }
        final Map<FileKey, TypeResolver> changed = new LinkedHashMap<>();
        try {
            final TypeTable table = before.get(XiniScriptQueries.TYPE_TABLE, load);
            for (final XiniDocument document : before.get(XiniModelQueries.SOURCE_GRAPH, load).documents()) {
                final XiniFileImage image = document.image();
                if (image == null) {
                    continue;
                }
                final FileKey file = new FileKey(load, image.resource());
                final TypeResolver declared = table.resolver(image.resource());
                if (!declared.equals(this.types.getOrDefault(file, TypeResolver.NONE))) {
                    changed.put(file, declared);
                }
            }
        } catch (final RuntimeException | Error failure) {
            this.snapshot = null;
            before.close();
            throw failure;
        }
        if (!changed.isEmpty()) {
            this.snapshot = null;
            before.close();
            target.update(inputs -> changed.forEach(
                    (file, declared) -> inputs.set(XiniModelQueries.TYPE_RESOLVER, file, declared)));
            this.types.putAll(changed);
            this.snapshot = target.snapshot(cancellation);
        }
        this.typesOutdated = false;
    }

    /**
     * Selects the settings that can define symbols.
     *
     * @param settings the workspace settings
     * @return a copy of the settings from the symbol prefix on
     */
    @NotNull
    private static Map<String, String> symbols(@NotNull final IdeSettings settings) {
        return new TreeMap<>(settings.values().tailMap(EditorSymbols.PREFIX));
    }

    /**
     * Returns the path of the root file.
     *
     * @return the root
     */
    @NotNull
    VfsPath root() {
        return this.root;
    }

    /**
     * Returns whether every file is read as if it ran its scripts.
     *
     * @return the choice the state was opened with
     * @since 0.2.0
     */
    boolean assumed() {
        return this.assumed;
    }

    /**
     * Returns the view of the current request.
     *
     * @return the view, or {@code null} when the root did not resolve or no request uses the state
     */
    @Nullable
    QueryEngine evaluator() {
        return this.snapshot;
    }

    /**
     * Returns the identity of the load.
     *
     * @return the key, or {@code null} when the root did not resolve
     */
    @Nullable
    LoadKey key() {
        return this.key;
    }

    /**
     * Returns the snapshot that the load reads through.
     *
     * @return the snapshot
     */
    @NotNull
    ResourceSnapshot resources() {
        return this.resources;
    }

    /**
     * Returns an object that lives until a file changes or a request is cancelled, creating it on first use.
     *
     * @param <T> the type of the object
     * @param type the class that identifies the object
     * @param create creates the object
     * @return the object
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    <T> T kept(@NotNull final Class<T> type, @NotNull final Supplier<T> create) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(create, "create");
        return type.cast(this.kept.computeIfAbsent(type, _ -> create.get()));
    }

    /**
     * Takes the state over for a new request, if the host still gives every recorded answer but for changed texts.
     *
     * <p>A cancellation leaves the state as it was, so a later request can still take it over.
     *
     * @param next the context of the new request
     * @return {@code false} when a path, a setting or whether a file can be read changed and the state is of no more
     *         use
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws NullPointerException if {@code next} is {@code null}
     */
    boolean attach(@NotNull final FeatureContext next) {
        return this.attach(next, Objects.requireNonNull(next, "next").resolver());
    }

    /**
     * Takes the state over for a new request that sees some files with another text than the host.
     *
     * <p>The request after it compares the texts again, so it sees the ones of the host.
     *
     * @param next the context of the new request
     * @param resolver answers for the recorded paths and reads instead of the host
     * @return {@code false} when the state is of no more use, as for {@link #attach(FeatureContext)}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    boolean attach(@NotNull final FeatureContext next, @NotNull final ResourceResolver resolver) {
        Objects.requireNonNull(next, "next");
        Objects.requireNonNull(resolver, "resolver");
        final Cancellation cancellation = next.cancellation();
        final IncrementalQueryEngine kept = this.engine;
        if (kept == null || this.lookups.size() + this.reads.size() > this.maxAnswers
                || !this.symbols.equals(symbols(next.settings()))) {
            return false;
        }
        for (final Map.Entry<Request, ResourceLookup> lookup : this.lookups.entrySet()) {
            cancellation.checkCancelled();
            if (!lookup.getValue().equals(resolver.resolve(lookup.getKey().path(), lookup.getKey().base()))) {
                return false;
            }
        }
        final Map<ResourceId, LoadResult> changed = new LinkedHashMap<>();
        final List<XiniFileImage> images = new ArrayList<>();
        for (final Map.Entry<ResourceId, LoadResult> read : this.reads.entrySet()) {
            final LoadResult now = resolver.load(read.getKey(), cancellation);
            if (!read.getValue().equals(now)) {
                if (!(read.getValue() instanceof LoadResult.Loaded) || !(now instanceof LoadResult.Loaded)
                        || !(XiniResolvers.read(XiniResolvers.snapshot(resolver), read.getKey(), cancellation)
                                instanceof final FileRead.Loaded loaded)) {
                    return false;
                }
                changed.put(read.getKey(), now);
                images.add(loaded.image());
            }
        }
        // the update also runs without a change, because the engine drops the answers for old carets only then
        kept.update(inputs -> images.forEach(
                image -> inputs.set(XiniModelQueries.FILE_TEXT, image.resource(), image)));
        if (!changed.isEmpty()) {
            this.reads.putAll(changed);
            this.kept.clear();
            this.typesOutdated = true;
        }
        this.context = next;
        this.snapshot = kept.snapshot(cancellation);
        this.declareTypes(kept, Objects.requireNonNull(this.key, "key"), cancellation);
        return true;
    }

    /**
     * Ends the current request.
     */
    void detach() {
        final Snapshot ended = this.snapshot;
        final FeatureContext request = this.context;
        this.snapshot = null;
        this.context = null;
        if (ended != null) {
            ended.close();
        }
        if (request != null && request.cancellation().isCancelled()) {
            this.kept.clear();
        }
        if (this.maxAnswers == 0) {
            this.maxAnswers = Math.max(MIN_ANSWERS, 2 * (this.lookups.size() + this.reads.size()));
        }
    }

    /**
     * Returns the context of the current request.
     *
     * @return the context
     * @throws IllegalStateException if no request uses the state
     */
    @NotNull
    private FeatureContext current() {
        final FeatureContext current = this.context;
        if (current == null) {
            throw new IllegalStateException("the request has ended");
        }
        return current;
    }

    /**
     * A request for a path.
     *
     * @param path the requested path
     * @param base the including file, or {@code null} for a root
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Request(@NotNull String path, @Nullable ResourceId base) {
    }

    /**
     * Asks the resolver of the current request and records its answers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Recorder implements ResourceResolver {

        /**
         * Creates the resolver.
         */
        private Recorder() {
        }

        /**
         * Resolves a path through the current request.
         *
         * @param request the requested path
         * @param base the including file, or {@code null} for a root
         * @return the answer of the host
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            final ResourceLookup found = LoadState.this.current().resolver().resolve(request, base);
            LoadState.this.lookups.put(new Request(request, base), found);
            return found;
        }

        /**
         * Reads a file through the current request.
         *
         * @param resource the file
         * @param cancellation the token of the read
         * @return the answer of the host
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            final LoadResult read = this.edited(resource,
                    LoadState.this.current().resolver().load(resource, cancellation));
            LoadState.this.reads.put(resource, read);
            return read;
        }

        /**
         * Puts the other text of a file in the place of the one that the host has.
         *
         * @param resource the file
         * @param read the answer of the host
         * @return the answer with the other text, or the same one when the file has none or cannot be read
         * @since 0.2.0
         */
        @NotNull
        private LoadResult edited(@NotNull final ResourceId resource, @NotNull final LoadResult read) {
            final String text = LoadState.this.texts.get(resource);
            return text == null || !(read instanceof final LoadResult.Loaded loaded) ? read
                    : new LoadResult.Loaded(SourceText.of(loaded.text().name(), text), loaded.charset(),
                            loaded.replacedMalformedInput());
        }
    }
}
