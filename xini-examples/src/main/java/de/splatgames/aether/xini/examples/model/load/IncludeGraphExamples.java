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
package de.splatgames.aether.xini.examples.model.load;

import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Provides compiled examples for inspecting include graphs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class IncludeGraphExamples {

    /**
     * Prevents construction of the example container.
     *
     * @throws AssertionError always
     */
    private IncludeGraphExamples() {
        throw new AssertionError("no instances");
    }

    /**
     * Loads two in-memory files and describes their include edge.
     *
     * @return edge outcome and canonical target
     */
    @NotNull
    public static String includeGraphEdges() {
        // @formatter:off
        // @start region="includeGraphEdges"
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
        final ResourceResolver files = XiniResolvers.memory(Map.of(
                "app.xini", "#xini 1\n#include 'base.xini'\n".getBytes(StandardCharsets.UTF_8),
                "base.xini", "#xini 1\nname = base\n".getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(files);
        final ResourceLookup.Found root = (ResourceLookup.Found) resources.resolve("app.xini", null);
        final LoadKey key = LoadKey.of(root.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
                .build();
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
        final IncludeEdgeInfo edge = graph.edges().getFirst();
        return edge.outcome() + " -> " + edge.target();
        // @end
        // @formatter:on
    }
}
