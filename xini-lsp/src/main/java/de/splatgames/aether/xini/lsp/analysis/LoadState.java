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
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.secret.MessageMasking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * The part of an editor load that does not depend on the request: the evaluator with everything it has computed.
 *
 * <p>A state can serve several requests one after the other. It records every answer it got from the host, the failed
 * ones included, and {@link #attach(FeatureContext)} accepts a new request only when the host still gives the same
 * answers. Asking again also tells the host which files the new request depends on.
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
     * The snapshot that the evaluator reads through.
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
     * The evaluator, or {@code null} when the root did not resolve.
     */
    @Nullable
    private final QueryEvaluator evaluator;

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
     * @throws NullPointerException if an argument is {@code null}
     */
    LoadState(@NotNull final FeatureContext context, @NotNull final VfsPath root) {
        this.context = Objects.requireNonNull(context, "context");
        this.root = Objects.requireNonNull(root, "root");
        this.symbols = symbols(context.settings());
        this.resources = XiniResolvers.snapshot(new Recorder());
        if (!(this.resources.resolve(root.value(), null) instanceof final ResourceLookup.Found found)) {
            this.evaluator = null;
            this.key = null;
            return;
        }
        this.key = LoadKey.of(found.resource());
        final XiniLoadOptions options = XiniLoadOptions.of(this.resources)
                .withSymbols(EditorSymbols.from(context.settings()))
                .withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW));
        this.evaluator = QueryEvaluator.builder()
                .maxDepth(QUERY_DEPTH)
                .cancellation(this::isCancelled)
                .input(XiniModelQueries.LOAD_OPTIONS, this.key, options)
                .input(MessageMasking.SHOWN_IN_FULL, this.key, Boolean.TRUE)
                .build();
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
     * Returns the evaluator.
     *
     * @return the evaluator, or {@code null} when the root did not resolve
     */
    @Nullable
    QueryEvaluator evaluator() {
        return this.evaluator;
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
     * Returns an object that lives as long as the state, creating it on first use.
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
     * Takes the state over for a new request, if the host still gives every recorded answer.
     *
     * @param next the context of the new request
     * @return {@code false} when a file or a setting changed and the state is of no more use
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws NullPointerException if {@code next} is {@code null}
     */
    boolean attach(@NotNull final FeatureContext next) {
        Objects.requireNonNull(next, "next");
        final Cancellation cancellation = next.cancellation();
        if (!this.symbols.equals(symbols(next.settings()))) {
            return false;
        }
        final ResourceResolver resolver = next.resolver();
        for (final Map.Entry<Request, ResourceLookup> lookup : this.lookups.entrySet()) {
            cancellation.checkCancelled();
            if (!lookup.getValue().equals(resolver.resolve(lookup.getKey().path(), lookup.getKey().base()))) {
                return false;
            }
        }
        for (final Map.Entry<ResourceId, LoadResult> read : this.reads.entrySet()) {
            if (!read.getValue().equals(resolver.load(read.getKey(), cancellation))) {
                return false;
            }
        }
        this.context = next;
        return true;
    }

    /**
     * Ends the current request.
     */
    void detach() {
        this.context = null;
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
     * Reports whether the current request is cancelled.
     *
     * @return whether the request is cancelled
     */
    private boolean isCancelled() {
        return this.current().cancellation().isCancelled();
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
            final LoadResult read = LoadState.this.current().resolver().load(resource, cancellation);
            LoadState.this.reads.put(resource, read);
            return read;
        }
    }
}
