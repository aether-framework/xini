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
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Loads one in-memory XINI file through the model query pipeline for conformance checks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniModel {

    /**
     * Stable root name whose extension selects the XINI language level.
     */
    static final String UNIT_NAME = "input.xini";

    /**
     * Prevents instantiation of the stateless load utility.
     */
    private XiniModel() {
    }

    /**
     * Loads exact bytes with the default XINI profile and ordinary model limits.
     *
     * @param bytes complete encoded file image
     * @return immutable model result, including diagnostics for malformed content
     * @throws NullPointerException if {@code bytes} is {@code null}
     * @throws AssertionError if the in-memory root is absent or is not read at XINI level
     */
    @NotNull
    static XiniLoad load(@NotNull final byte @NotNull [] bytes) {
        return load(bytes, null);
    }

    /**
     * Loads exact bytes, optionally under a uniform script ceiling that the root must reach.
     *
     * @param bytes complete encoded file image
     * @param mode required effective script mode of the root, granted as the ceiling, or {@code null} for the default
     *             ceiling without a requirement
     * @return immutable model result, including diagnostics for malformed content
     * @throws NullPointerException if {@code bytes} is {@code null}
     * @throws AssertionError if the in-memory root is absent, is not read at XINI level or has another effective mode
     */
    @NotNull
    private static XiniLoad load(@NotNull final byte @NotNull [] bytes, @Nullable final ScriptMode mode) {
        Objects.requireNonNull(bytes, "bytes");
        final byte[] copy = bytes.clone();
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceResolver resolver = XiniResolvers.memory(Map.of(UNIT_NAME, copy), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup lookup = resources.resolve(UNIT_NAME, null);
        if (!(lookup instanceof final ResourceLookup.Found found)) {
            throw new AssertionError("the in-memory XINI root was not found: " + lookup);
        }
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions defaults = XiniLoadOptions.of(resources);
        final XiniLoadOptions options = mode == null
                ? defaults : defaults.withScriptCeiling(ScriptCeiling.of(mode));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
        if (graph.root() == null) {
            throw new AssertionError("the in-memory XINI root was not decoded");
        }
        if (graph.root().level() != XiniLevel.XINI) {
            throw new AssertionError("the in-memory root was not read at XINI level");
        }
        final FileKey rootKey = new FileKey(key, key.root());
        if (mode != null) {
            final ScriptMode effective = evaluator.get(XiniModelQueries.SCRIPT_MODE, rootKey).effective();
            if (effective != mode) {
                throw new AssertionError("the in-memory root is read in script mode " + effective
                        + " instead of " + mode);
            }
        }
        final List<XiniType> quantityTypes = evaluator.get(XiniModelQueries.QUANTITY_TYPES, rootKey)
                .declarations().stream()
                .map(QuantityDeclaration::type)
                .filter(Objects::nonNull)
                .toList();
        final List<Diagnostic> accumulated = evaluator.accumulated(
                XiniModelQueries.MODEL_CHECK, key, Accumulator.DIAGNOSTICS);
        final DiagnosticList diagnostics = DiagnosticList.of(accumulated).sortedByLocation();
        return new XiniLoad(snapshot, graph, diagnostics, quantityTypes);
    }

    /**
     * Loads well-formed Unicode text as its exact UTF-8 representation.
     *
     * @param text complete decoded input
     * @return immutable model result
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} contains an unpaired surrogate
     * @throws AssertionError if the in-memory root is absent or is not read at XINI level
     */
    @NotNull
    static XiniLoad load(@NotNull final String text) {
        return load(encode(text), null);
    }

    /**
     * Loads well-formed Unicode text whose root must reach one effective script mode.
     *
     * <p>The host grants exactly {@code mode}. The check that the file requests it keeps a run in a higher mode from
     * silently being another run in {@code deny}.
     *
     * @param text complete decoded input
     * @param mode script mode granted by the host and expected as the effective mode of the root
     * @return immutable model result
     * @throws NullPointerException if {@code text} or {@code mode} is {@code null}
     * @throws IllegalArgumentException if {@code text} contains an unpaired surrogate
     * @throws AssertionError if the in-memory root is absent, is not read at XINI level or has another effective mode
     */
    @NotNull
    static XiniLoad load(@NotNull final String text, @NotNull final ScriptMode mode) {
        Objects.requireNonNull(mode, "mode");
        return load(encode(text), mode);
    }

    /**
     * Encodes well-formed Unicode text as UTF-8 and rejects text that has no exact representation.
     *
     * @param text complete decoded input
     * @return exact UTF-8 bytes
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} contains an unpaired surrogate
     */
    @NotNull
    private static byte @NotNull [] encode(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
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
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
