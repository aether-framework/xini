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

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.query.QueryListener;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.function.UnaryOperator;

/**
 * Records what a load does beyond reading its root: requests, loads, syntax outside the INI kinds, script values and
 * script or runtime queries.
 *
 * <p>The recorder is a {@link QueryListener} for the query names and wraps the resolver of the load in a
 * {@link RecordingResolver} for the requests. The kinds are read from the syntax tree of every document of the
 * source graph after the load, and the script values from the resolved snapshot. Each observation becomes one line;
 * the lines are sorted, so the text of a recording is the same for every run of the same input. A file that does
 * nothing but be read records no line at all, which is what the {@code effects} expectation of an {@code INI-1}
 * inert case pins.
 *
 * <p>The query lines name only queries whose name starts with {@code xini.script.} or {@code xini.runtime.}. The load
 * here registers the model queries only, so these lines stay empty unless a caller demands a script query on the
 * same evaluator; a load through the facade is what makes them meaningful.
 *
 * <p>A wrapped resolver makes every file a host resource, which a store plans as not writable, so a recording load
 * is never the load whose save is compared.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EffectsRecorder implements QueryListener {

    /**
     * Names of every syntax kind an {@code INI-1} tree may hold: exactly the kinds of the frozen INI trees.
     */
    @NotNull
    static final Set<String> INI_KINDS = Set.of(
            "BARE_VALUE", "BYTE_ORDER_MARK", "ENTRY", "EOF", "EOF_CHARACTER", "EQUALS", "ERROR", "FILE",
            "HASH_COMMENT", "KEY_TEXT", "L_BRACKET", "NEWLINE", "PLAIN_VALUE", "ROOT_SECTION", "R_BRACKET",
            "SECTION", "SECTION_HEADER", "SECTION_TEXT", "SEMI_COMMENT", "STRAY_TEXT", "WHITESPACE");

    /**
     * Query lines seen so far; concurrent because an evaluator may report from more than one thread.
     */
    @NotNull
    private final NavigableSet<String> queries = new ConcurrentSkipListSet<>();

    /**
     * Records an executed query when it belongs to the script or runtime layer.
     *
     * @param frame executed query and key
     * @param nanos execution time, not recorded
     */
    @Override
    public void executed(@NotNull final QueryFrame frame, final long nanos) {
        this.note(frame);
    }

    /**
     * Records a failed query when it belongs to the script or runtime layer; a failed attempt is an attempt.
     *
     * @param frame failed query and key
     * @param failure failure of the provider, not recorded
     */
    @Override
    public void failed(@NotNull final QueryFrame frame, @NotNull final Throwable failure) {
        this.note(frame);
    }

    /**
     * Returns the query lines recorded so far in sorted order.
     *
     * @return immutable copy of the {@code query <name>} lines
     */
    @NotNull
    @Unmodifiable
    List<String> queries() {
        return List.copyOf(this.queries);
    }

    /**
     * Loads {@code root} from in-memory files and records every effect of the load.
     *
     * <p>The model check and the snapshot are demanded, so every file the load reaches is read and parsed. The
     * resolver chain is memory, then {@code wrap}, then the recording resolver, then the snapshot.
     *
     * @param files file contents by name
     * @param root name of the root file
     * @param wrap wrapper around the memory resolver, for example one that refuses foreign requests
     * @param configure adjustment of the load options
     * @return the recording with its evaluator, key, resolver and sorted effect lines
     * @throws NullPointerException if an argument or a result of a function is {@code null}
     * @throws AssertionError if the root is not found
     */
    @NotNull
    static Recording record(@NotNull final Map<String, byte[]> files,
                            @NotNull final String root,
                            @NotNull final UnaryOperator<ResourceResolver> wrap,
                            @NotNull final UnaryOperator<XiniLoadOptions> configure) {
        Objects.requireNonNull(files, "files");
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(wrap, "wrap");
        Objects.requireNonNull(configure, "configure");
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final RecordingResolver recording = new RecordingResolver(Objects.requireNonNull(
                wrap.apply(XiniResolvers.memory(files, decoder)), "wrap result"));
        final ResourceSnapshot resources = XiniResolvers.snapshot(recording);
        final ResourceLookup lookup = resources.resolve(root, null);
        if (!(lookup instanceof final ResourceLookup.Found found)) {
            throw new AssertionError("the in-memory root was not found: " + lookup);
        }
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = Objects.requireNonNull(
                configure.apply(XiniLoadOptions.of(resources)), "configure result");
        final EffectsRecorder recorder = new EffectsRecorder();
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .listener(recorder)
                .build();
        evaluator.accumulated(XiniModelQueries.MODEL_CHECK, key, Accumulator.DIAGNOSTICS);
        final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
        final TreeSet<String> lines = new TreeSet<>(recorder.queries());
        for (final RecordingResolver.Request request : recording.requests()) {
            if (!request.request().equals(root) || request.base() != null) {
                lines.add("resolve " + request.request() + " from "
                        + (request.base() == null ? "-" : request.base()));
            }
        }
        for (final ResourceId loaded : recording.loaded()) {
            if (!loaded.equals(found.resource())) {
                lines.add("load " + loaded);
            }
        }
        for (final XiniDocument document : graph.documents()) {
            foreignKinds(document, lines);
        }
        if (snapshot.isLoaded()) {
            for (final ResolvedEntry entry : snapshot.entries()) {
                if (isScript(entry.value())) {
                    lines.add("script " + entry.path() + " in " + snapshot.resource(entry.origin().file()));
                }
            }
        }
        return new Recording(evaluator, key, recording, recorder, List.copyOf(lines));
    }

    /**
     * Returns whether a value is a script form, looking through a {@code secret} wrapper.
     *
     * @param value resolved value, or {@code null} for a key without a value
     * @return whether the value is computed by a script
     */
    static boolean isScript(@Nullable final XiniValue value) {
        final XiniValue plain = SecretPayloads.unmask(value);
        return plain instanceof XiniValue.Script;
    }

    /**
     * Adds one {@code node <kind> in <file>} line for every kind of a document's tree outside {@link #INI_KINDS}.
     *
     * <p>The walk is the lazy iterative preorder of the tree, bounded by the file size limit of the load.
     *
     * @param document parsed file
     * @param lines sorted line set receiving the findings
     */
    private static void foreignKinds(@NotNull final XiniDocument document, @NotNull final TreeSet<String> lines) {
        final ResourceId resource = document.image().resource();
        final SyntaxNode top = document.syntax().root();
        noteKind(top.kind().name(), resource, lines);
        for (final SyntaxNode node : top.descendants()) {
            noteKind(node.kind().name(), resource, lines);
        }
        for (final SyntaxToken token : top.descendantTokens()) {
            noteKind(token.kind().name(), resource, lines);
        }
    }

    /**
     * Adds the line of one kind when it is not an INI kind.
     *
     * @param kind kind name
     * @param resource file of the tree
     * @param lines sorted line set receiving the finding
     */
    private static void noteKind(@NotNull final String kind,
                                 @NotNull final ResourceId resource,
                                 @NotNull final TreeSet<String> lines) {
        if (!INI_KINDS.contains(kind)) {
            lines.add("node " + kind + " in " + resource);
        }
    }

    /**
     * Adds the line of one query frame when its name belongs to the script or runtime layer.
     *
     * @param frame reported frame
     */
    private void note(@NotNull final QueryFrame frame) {
        final String name = frame.query().name();
        if (name.startsWith("xini.script.") || name.startsWith("xini.runtime.")) {
            this.queries.add("query " + name);
        }
    }

    /**
     * One recorded load.
     *
     * @param evaluator evaluator of the load, for further queries
     * @param key key of the load
     * @param resolver recording resolver of the load
     * @param recorder listener of the evaluator, which keeps recording queries asked after the load
     * @param effects sorted effect lines, empty when the load only read its root
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Recording(@NotNull QueryEvaluator evaluator,
                     @NotNull LoadKey key,
                     @NotNull RecordingResolver resolver,
                     @NotNull EffectsRecorder recorder,
                     @NotNull @Unmodifiable List<String> effects) {

        /**
         * Copies the effect lines.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Recording {
            Objects.requireNonNull(evaluator, "evaluator");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(resolver, "resolver");
            Objects.requireNonNull(recorder, "recorder");
            effects = List.copyOf(effects);
        }

        /**
         * Returns the effect lines as the text of an {@code effects} expectation, each line terminated by a line
         * feed.
         *
         * @return the effects text, empty for no effect
         */
        @NotNull
        String text() {
            final StringBuilder result = new StringBuilder();
            for (final String line : this.effects) {
                result.append(line).append('\n');
            }
            return result.toString();
        }
    }
}
