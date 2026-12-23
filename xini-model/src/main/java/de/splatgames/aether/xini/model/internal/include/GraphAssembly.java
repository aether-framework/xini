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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.xini.model.diagnostic.XiniIncludeCodes;
import de.splatgames.aether.xini.model.internal.condition.ConditionalRegions;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.load.internal.GraphLoad;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.source.FileRead;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Assembles a public source graph and forwards its document and edge diagnostics.
 *
 * <p>The class keeps resource access in the load-internal adapter while allowing root-package diagnostic factories to
 * apply XINI codes. One million forwarded diagnostics bound the query output.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class GraphAssembly {

    /**
     * Maximum diagnostics forwarded by one source-graph query.
     */
    private static final int MAX_FORWARDED = 1_000_000;

    /**
     * Prevents construction of the static assembly helper.
     *
     * @throws AssertionError always
     */
    private GraphAssembly() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds one source graph from a validated root image.
     *
     * @param context active query context
     * @param key load identity
     * @param options load options
     * @param root validated root image
     * @return complete, incomplete or failed source graph
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static XiniSourceGraph assemble(@NotNull final QueryContext context, @NotNull final LoadKey key,
                                    @NotNull final XiniLoadOptions options, @NotNull final XiniFileImage root) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(root, "root");
        final LoadLimits limits = options.limits();
        if (root.size() > limits.maxTotalBytes()) {
            context.diagnostics().emit(Diagnostic.builder(XiniIncludeCodes.LOAD_TOO_LARGE,
                            XiniIncludeCodes.LOAD_TOO_LARGE.message(
                                    Arg.number("limit", limits.maxTotalBytes())))
                    .help("raise the limit with `LoadLimits.withMaxTotalBytes(long)`")
                    .build());
            final LoadProblem problem = new LoadProblem(root.text().name(), LoadProblem.Kind.TOO_LARGE,
                    limits.maxTotalBytes(), "load budget");
            return XiniSourceGraph.failed(new FileRead.Failed(key.root(), problem, root.charset()), SourceMap.create());
        }

        final IncludeReader reader = new IncludeReader(options);
        final GraphLoad.Result result = GraphLoad.run(root, options, reader,
                resource -> context.inputOrNull(XiniModelQueries.FILE_TEXT, resource),
                context.inputOrNull(XiniModelQueries.KNOWN_DOCUMENTS, key), context.cancellation());
        final EdgeIndexes edgeIndexes = edgeIndexes(result, context);
        int count = 0;
        boolean limited = false;
        for (int documentIndex = 0; documentIndex < result.loadOrder().size(); documentIndex++) {
            if ((documentIndex & 1_023) == 0) {
                context.checkCancelled();
            }
            final XiniDocument document = result.loadOrder().get(documentIndex);
            final ConditionalRegions regions = ConditionalRegions.of(document, context.cancellation());
            for (final Diagnostic diagnostic : document.diagnostics()) {
                if (count == MAX_FORWARDED) {
                    limited = true;
                    break;
                }
                if (!regions.withholds(diagnostic)) {
                    context.diagnostics().emit(diagnostic);
                }
                count++;
                if ((count & 1_023) == 0) {
                    context.checkCancelled();
                }
            }
            if (limited) {
                break;
            }
            final List<Diagnostic> includeReports = new ArrayList<>(reader.diagnostics(document.unit().id()));
            final var documentResource = Objects.requireNonNull(document.image(), "loaded image").resource();
            for (final int edgeIndex : edgeIndexes.failed().getOrDefault(documentResource, List.of())) {
                if ((edgeIndex & 1_023) == 0) {
                    context.checkCancelled();
                }
                includeReports.add(GraphReports.edge(result.graph().edges().get(edgeIndex),
                        result.facts().get(edgeIndex), result.graph(), limits,
                        document.unit().text().asString()));
            }
            final List<Integer> documentEdges = edgeIndexes.all().getOrDefault(documentResource, List.of());
            includeReports.addAll(GraphReports.caseMismatches(result.graph(), documentEdges, context.cancellation()));
            includeReports.addAll(IncludePrecedence.reports(result.graph(), documentEdges, context.cancellation()));
            includeReports.sort(Comparator.comparingInt(GraphAssembly::start));
            for (final Diagnostic diagnostic : includeReports) {
                if (count == MAX_FORWARDED) {
                    limited = true;
                    break;
                }
                context.diagnostics().emit(diagnostic);
                count++;
                if ((count & 1_023) == 0) {
                    context.checkCancelled();
                }
            }
            if (limited) {
                break;
            }
        }
        if (limited) {
            ModelReports.limit(context.diagnostics(), null, root.text().name(), MAX_FORWARDED, "diagnostics", null);
        } else if (result.requestLimitSite() != null) {
            context.diagnostics().emit(GraphReports.requestLimit(result.requestLimitSite(), result.requestLimitCode(),
                    limits));
        }
        return result.graph();
    }

    /**
     * Groups all and failed edge indexes by includer in one bounded graph pass.
     *
     * <p>The lists retain graph edge order, so diagnostic order stays source-order after the per-file merge.
     *
     * @param result completed graph conversion
     * @param context active query context for bounded cancellation checks
     * @return all and failed edge indexes keyed by includer
     */
    @NotNull
    private static EdgeIndexes edgeIndexes(@NotNull final GraphLoad.Result result,
                                           @NotNull final QueryContext context) {
        final Map<ResourceId, List<Integer>> all = new HashMap<>();
        final Map<ResourceId, List<Integer>> failed = new HashMap<>();
        final List<IncludeEdgeInfo> edges = result.graph().edges();
        for (int edgeIndex = 0; edgeIndex < edges.size(); edgeIndex++) {
            if ((edgeIndex & 1_023) == 0) {
                context.checkCancelled();
            }
            final IncludeEdgeInfo edge = edges.get(edgeIndex);
            all.computeIfAbsent(edge.includer(), ignored -> new ArrayList<>()).add(edgeIndex);
            if (edge.outcome() == IncludeEdgeInfo.Outcome.FAILED) {
                failed.computeIfAbsent(edge.includer(), ignored -> new ArrayList<>()).add(edgeIndex);
            }
        }
        return new EdgeIndexes(all, failed);
    }

    /**
     * Holds processing-order edge indexes grouped by includer.
     *
     * @param all all edge indexes by includer
     * @param failed failed edge indexes by includer
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record EdgeIndexes(@NotNull Map<ResourceId, List<Integer>> all,
                               @NotNull Map<ResourceId, List<Integer>> failed) {

        /**
         * Validates grouped index maps.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private EdgeIndexes {
            Objects.requireNonNull(all, "all");
            Objects.requireNonNull(failed, "failed");
        }
    }

    /**
     * Returns a diagnostic's anchor start, sorting unlocated diagnostics first.
     *
     * @param diagnostic diagnostic to order
     * @return anchor start or {@code -1}
     */
    private static int start(@NotNull final Diagnostic diagnostic) {
        final Span anchor = diagnostic.anchorSpan();
        return anchor == null ? -1 : anchor.start();
    }
}
