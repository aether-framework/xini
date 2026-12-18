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

package de.splatgames.aether.xini.internal.view;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.UnaryOperator;

/**
 * Builds deterministic text-mode snapshots for facade tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TextModeStates {

    /**
     * Prevents construction of the test fixture factory.
     *
     * @throws AssertionError always
     */
    private TextModeStates() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads one UTF-8 XINI source with text as the host script ceiling.
     *
     * @param name memory-resource name
     * @param content source text
     * @return immutable text-mode snapshot view
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if the root file does not run in text mode
     */
    @NotNull
    public static SnapshotView text(@NotNull final String name, @NotNull final String content) {
        final SnapshotView result = load(name, content,
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.TEXT)));
        if (result.files().getFirst().scriptMode() != ScriptMode.TEXT) {
            throw new AssertionError("expected text script mode");
        }
        return result;
    }

    /**
     * Loads one source with a selected path-depth limit.
     *
     * @param name memory-resource name
     * @param content source text
     * @param maxPathDepth maximum parsed path depth
     * @return immutable snapshot view
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code maxPathDepth} is outside the syntax limit range
     */
    @NotNull
    static SnapshotView pathDepth(@NotNull final String name, @NotNull final String content,
                                  final int maxPathDepth) {
        return load(name, content, options -> options.withSyntaxLimits(
                SyntaxLimits.defaults().withMaxPathDepth(maxPathDepth)));
    }

    /**
     * Loads one source after transforming its model options.
     *
     * @param name memory-resource name
     * @param content source text
     * @param configure options transformation
     * @return immutable snapshot view
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    private static SnapshotView load(@NotNull final String name, @NotNull final String content,
                                     @NotNull final UnaryOperator<XiniLoadOptions> configure) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(configure, "configure");
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceSnapshot resources = XiniResolvers.snapshot(XiniResolvers.memory(
                Map.of(name, content.getBytes(StandardCharsets.UTF_8)), decoder));
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(name, null);
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = configure.apply(XiniLoadOptions.of(resources));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
        final SourceMap sources = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key).sources();
        return new SnapshotView(new PublishedState(
                snapshot, DiagnosticList.of(List.of()), sources, RenderPlan.human(sources), 1L));
    }
}
