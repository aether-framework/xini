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

package de.splatgames.aether.xini.model.internal.include;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.diagnostic.XiniIncludeCodes;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Diagnoses cached include edges that cannot affect the fixed document precedence order.
 *
 * <p>Only loaded edges participate. Repeating a canonical target takes precedence over the weaker warning for a
 * lower-ranked late include. The walk is linear in the supplied edges and emits diagnostics in edge order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IncludePrecedence {

    /**
     * Prevents construction of the static helper.
     */
    private IncludePrecedence() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds precedence diagnostics for the edges written by one includer.
     *
     * @param graph completed public source graph
     * @param edgeIndexes indexes into the graph's processing-order edge list
     * @param cancellation cooperative cancellation token
     * @return immutable diagnostics in supplied edge order
     * @throws NullPointerException if an argument or index is {@code null}
     * @throws IndexOutOfBoundsException if an edge index is invalid
     * @throws IllegalArgumentException if supplied edges have different includers
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static @Unmodifiable List<Diagnostic> reports(@NotNull final XiniSourceGraph graph,
                                                   @NotNull final List<Integer> edgeIndexes,
                                                   @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(edgeIndexes, "edgeIndexes");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<Diagnostic> result = new ArrayList<>();
        final Map<ResourceId, IncludeEdgeInfo> firstByTarget = new HashMap<>();
        ResourceId includer = null;
        int maximumRank = -1;
        int inspected = 0;
        for (final Integer boxed : edgeIndexes) {
            if ((inspected & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            inspected++;
            final int index = Objects.requireNonNull(boxed, "edge index");
            final IncludeEdgeInfo edge = graph.edges().get(index);
            if (includer == null) {
                includer = edge.includer();
            } else if (!includer.equals(edge.includer())) {
                throw new IllegalArgumentException("edge indexes must belong to one includer");
            }
            if (!edge.isLoaded()) {
                continue;
            }
            final ResourceId target = Objects.requireNonNull(edge.target(), "loaded target");
            final IncludeEdgeInfo first = firstByTarget.get(target);
            if (edge.outcome() == IncludeEdgeInfo.Outcome.CACHED && first != null) {
                result.add(Diagnostic.builder(XiniIncludeCodes.DUPLICATE_INCLUDE,
                                XiniIncludeCodes.DUPLICATE_INCLUDE.message(
                                        Arg.path("path", ModelReports.bounded(edge.request()))))
                        .primary(edge.directive(), null)
                        .secondary(first.directive(), "included here first")
                        .tag(DiagnosticTag.UNNECESSARY)
                        .build());
            } else if (edge.outcome() == IncludeEdgeInfo.Outcome.CACHED && graph.rank(target) < maximumRank) {
                final IncludeEdgeInfo entered = Objects.requireNonNull(graph.enteredBy(target), "target entering edge");
                result.add(Diagnostic.builder(XiniIncludeCodes.INCLUDE_RANKS_BELOW,
                                XiniIncludeCodes.INCLUDE_RANKS_BELOW.message(
                                        Arg.path("path", ModelReports.bounded(edge.request())),
                                        Arg.path("other", GraphReports.display(graph, entered.includer()))))
                        .primary(edge.directive(), null)
                        .secondary(entered.directive(), "included here first")
                        .build());
            }
            firstByTarget.putIfAbsent(target, edge);
            maximumRank = Math.max(maximumRank, graph.rank(target));
        }
        return List.copyOf(result);
    }
}
