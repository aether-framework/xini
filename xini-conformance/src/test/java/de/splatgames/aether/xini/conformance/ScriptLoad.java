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
package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.type.HostGrants;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Holds one script-checked load of a conformance case: its key, its evaluator and its source graph.
 *
 * <p>The evaluator receives the load options that the case host applies, with the platform built-ins pinned in every
 * case, and the host grants as the {@link XiniScriptQueries#HOST_GRANTS} input. The facade does not check scripts on
 * its own, so the harness demands {@link XiniModelQueries#MODEL_CHECK} and {@link XiniScriptQueries#SCRIPT_CHECK}
 * itself. Loads use no cancellation and the default limits: the data is small and bounded by the corpus walkers.
 *
 * @param key root load key
 * @param evaluator evaluator holding every query of the load
 * @param graph source graph of the load
 * @author Erik Pförtner
 * @since 0.1.0
 */
record ScriptLoad(@NotNull LoadKey key, @NotNull QueryEvaluator evaluator, @NotNull XiniSourceGraph graph) {

    /**
     * Resource name of the single file of a corpus case.
     */
    static final String CORPUS_FILE = "input.xini";

    /**
     * Host of every corpus case: ceiling {@code allow}, no grants, the pinned platform.
     */
    static final CaseHost CORPUS_HOST = new CaseHost(ScriptCeiling.of(ScriptMode.ALLOW), false, null,
            XiniLoadOptions.NO_INI_SECTION_SEPARATOR, Collections.emptySortedMap(), Collections.emptySortedSet(),
            CaseHost.Platform.DEFAULT, HostGrants.NONE);

    /**
     * Rejects missing components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    ScriptLoad {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(evaluator, "evaluator");
        Objects.requireNonNull(graph, "graph");
    }

    /**
     * Loads in-memory files under their relative names with one host profile.
     *
     * @param files UTF-8 file bytes keyed by slash-separated relative name
     * @param root name of the root file among {@code files}
     * @param profile INI loader profile
     * @param host host settings and grants
     * @return completed load whose source graph is computed
     * @throws NullPointerException if an argument, a name or a content is {@code null}
     * @throws IllegalArgumentException if {@code root} does not name a file of the load
     */
    @NotNull
    static ScriptLoad of(@NotNull final Map<String, byte[]> files,
                         @NotNull final String root,
                         @NotNull final XiniProfile profile,
                         @NotNull final CaseHost host) {
        Objects.requireNonNull(files, "files");
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(host, "host");
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
        final ResourceSnapshot resources = XiniResolvers.snapshot(XiniResolvers.memory(files, decoder));
        if (!(resources.resolve(root, null) instanceof final ResourceLookup.Found found)) {
            throw new IllegalArgumentException("the root file '" + root + "' is not part of the load");
        }
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = host.apply(XiniLoadOptions.of(resources).withProfile(profile));
        final Supplier<QueryEvaluator.Builder> fresh = () -> QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .input(XiniScriptQueries.HOST_GRANTS, key, host.grants());
        final QueryEvaluator first = fresh.get().build();
        final TypeTable types = first.get(XiniScriptQueries.TYPE_TABLE, key);
        final QueryEvaluator.Builder second = fresh.get();
        for (final XiniDocument document : first.get(XiniModelQueries.SOURCE_GRAPH, key).documents()) {
            final ResourceId file = document.image().resource();
            second.input(XiniModelQueries.TYPE_RESOLVER, new FileKey(key, file), types.resolver(file));
        }
        final QueryEvaluator evaluator = second.build();
        return new ScriptLoad(key, evaluator, evaluator.get(XiniModelQueries.SOURCE_GRAPH, key));
    }

    /**
     * Loads the text of one corpus case as {@value #CORPUS_FILE} with the corpus host.
     *
     * @param text complete file text
     * @return completed load
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    static ScriptLoad single(@NotNull final String text) {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put(CORPUS_FILE, Objects.requireNonNull(text, "text").getBytes(StandardCharsets.UTF_8));
        return of(files, CORPUS_FILE, XiniProfile.INI_1, CORPUS_HOST);
    }

    /**
     * Returns the diagnostics of the model check followed by those that only the script check adds.
     *
     * <p>Both queries are demanded before either list is read, so the result does not depend on which other queries
     * ran first. The accumulated diagnostics of the script check include those of the model queries it reads; a
     * memoized query yields the same instance to both, so a diagnostic already listed is skipped by identity.
     *
     * @return accumulated diagnostics in query order, each once
     */
    @NotNull
    @Unmodifiable
    List<Diagnostic> diagnostics() {
        this.evaluator.get(XiniModelQueries.MODEL_CHECK, this.key);
        this.evaluator.get(XiniScriptQueries.SCRIPT_CHECK, this.key);
        final Set<Diagnostic> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        final List<Diagnostic> result = new ArrayList<>();
        for (final Diagnostic diagnostic : this.evaluator.accumulated(
                XiniModelQueries.MODEL_CHECK, this.key, Accumulator.DIAGNOSTICS)) {
            if (seen.add(diagnostic)) {
                result.add(diagnostic);
            }
        }
        for (final Diagnostic diagnostic : this.evaluator.accumulated(
                XiniScriptQueries.SCRIPT_CHECK, this.key, Accumulator.DIAGNOSTICS)) {
            if (seen.add(diagnostic)) {
                result.add(diagnostic);
            }
        }
        return List.copyOf(result);
    }
}
