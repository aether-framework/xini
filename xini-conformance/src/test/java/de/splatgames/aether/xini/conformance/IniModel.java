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
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * Loads one in-memory INI file through the model query pipeline for conformance checks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IniModel {

    /**
     * Stable root name whose extension selects the INI language level.
     */
    static final String UNIT_NAME = "input.ini";

    /**
     * Prevents instantiation of the stateless load utility.
     */
    private IniModel() {
    }

    /**
     * Loads exact bytes with the reference profile and ordinary model limits.
     *
     * @param bytes complete encoded file image
     * @return immutable model result, including diagnostics for malformed bytes
     * @throws NullPointerException if {@code bytes} is {@code null}
     * @throws AssertionError if the in-memory resolver violates its lookup contract
     */
    @NotNull
    static IniLoad load(@NotNull final byte @NotNull [] bytes) {
        return load(bytes, UnaryOperator.identity());
    }

    /**
     * Loads exact bytes after applying one deterministic options transformation.
     *
     * <p>The decoder accepts the model's maximum supported file size so the configured model limit owns an oversized
     * input diagnostic. The caller's array is copied before it reaches the resolver.
     *
     * @param bytes complete encoded file image
     * @param configure transformation applied to default load options
     * @return immutable model result, including diagnostics for malformed or oversized input
     * @throws NullPointerException if an argument or the transformation result is {@code null}
     * @throws AssertionError if the in-memory resolver violates its lookup contract
     */
    @NotNull
    static IniLoad load(@NotNull final byte @NotNull [] bytes,
                        @NotNull final UnaryOperator<XiniLoadOptions> configure) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(configure, "configure");
        final byte[] copy = bytes.clone();
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceResolver resolver = XiniResolvers.memory(Map.of(UNIT_NAME, copy), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup lookup = resources.resolve(UNIT_NAME, null);
        if (!(lookup instanceof final ResourceLookup.Found found)) {
            throw new AssertionError("the in-memory INI root was not found: " + lookup);
        }
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = Objects.requireNonNull(
                configure.apply(XiniLoadOptions.of(resources)), "configure result");
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
        final List<Declaration> declarations;
        if (snapshot.isLoaded()) {
            final FileEntries entries = evaluator.get(
                    XiniModelQueries.FILE_ENTRIES, new FileKey(key, key.root()));
            declarations = entries.declarations();
        } else {
            declarations = List.of();
        }
        final List<Diagnostic> accumulated = evaluator.accumulated(
                XiniModelQueries.MODEL_CHECK, key, Accumulator.DIAGNOSTICS);
        final DiagnosticList diagnostics = DiagnosticList.of(accumulated).sortedByLocation();
        return new IniLoad(snapshot, graph, declarations, diagnostics);
    }

    /**
     * Loads well-formed Unicode text as its exact UTF-8 representation.
     *
     * @param text complete decoded input
     * @return immutable model result
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} contains an unpaired surrogate
     * @throws AssertionError if the in-memory resolver violates its lookup contract
     */
    @NotNull
    static IniLoad loadText(@NotNull final String text) {
        return loadText(text, XiniProfile.INI_1);
    }

    /**
     * Loads well-formed Unicode text as its exact UTF-8 representation under one loader profile.
     *
     * @param text complete decoded input
     * @param profile loader profile of the load
     * @return immutable model result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code text} contains an unpaired surrogate
     * @throws AssertionError if the in-memory resolver violates its lookup contract
     */
    @NotNull
    static IniLoad loadText(@NotNull final String text, @NotNull final XiniProfile profile) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(profile, "profile");
        for (int index = 0; index < text.length(); index++) {
            final char unit = text.charAt(index);
            if (Character.isHighSurrogate(unit)) {
                if (index + 1 >= text.length() || !Character.isLowSurrogate(text.charAt(index + 1))) {
                    throw new IllegalArgumentException("text contains an unpaired surrogate at offset " + index);
                }
                index++;
            } else if (Character.isLowSurrogate(unit)) {
                throw new IllegalArgumentException("text contains an unpaired surrogate at offset " + index);
            }
        }
        return load(text.getBytes(StandardCharsets.UTF_8), options -> options.withProfile(profile));
    }
}
