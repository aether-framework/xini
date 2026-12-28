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

package de.splatgames.aether.xini.model.load.internal;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.IncludeEdge;
import de.splatgames.aether.nodes.preprocess.IncludeEdgeKind;
import de.splatgames.aether.nodes.preprocess.include.IncludeFailure;
import de.splatgames.aether.nodes.preprocess.include.IncludeGraph;
import de.splatgames.aether.nodes.preprocess.include.IncludeParse;
import de.splatgames.aether.nodes.preprocess.include.IncludeRequest;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.SourceCodes;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.KnownDocuments;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.source.FileRead;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.library.LibraryModules;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Adapts the framework structural include graph to XINI documents and edge values.
 *
 * <p>Framework include types remain confined to this adapter. One invocation owns its source map, gate, budget,
 * collector and all mutable indexing tables. Traversal itself is iterative in the framework. Conversion checks
 * cancellation every 1,024 edges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class GraphLoad {

    /**
     * Interval between cancellation checks in conversion loops.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Wire ids with which the framework reports an exhausted budget.
     */
    @NotNull
    private static final Set<String> BUDGET_CODES = Set.of("AN0600", "AN0601", "AN0602", "AN0603");

    /**
     * Prevents construction of the static adapter.
     *
     * @throws AssertionError always
     */
    private GraphLoad() {
        throw new AssertionError("no instances");
    }

    /**
     * Resolves and parses one complete include graph.
     *
     * @param root validated root image
     * @param options immutable load options and shared resource snapshot
     * @param scanner scanner applying XINI directive rules to each document
     * @param seeded query-input lookup for resolved identities
     * @param known documents of the previous graph, replaced by those of this one, or {@code null} to parse every file
     * @param cancellation cooperative cancellation token
     * @return graph, load-order documents and framework facts
     * @throws NullPointerException if an argument other than {@code known} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws IllegalStateException if the framework graph violates its documented contract
     */
    @NotNull
    @Blocking
    public static Result run(@NotNull final XiniFileImage root, @NotNull final XiniLoadOptions options,
                             @NotNull final FileScanner scanner,
                             @NotNull final Function<ResourceId, @Nullable XiniFileImage> seeded,
                             @Nullable final KnownDocuments known,
                             @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(scanner, "scanner");
        Objects.requireNonNull(seeded, "seeded");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();

        final LoadLimits limits = options.limits();
        // the modules of the standard library count toward no limit of the host, so the map gets room for all of them
        int libraryTotal = 0;
        int libraryLongest = 0;
        for (final String module : LibraryModules.includable()) {
            final int length = LibraryModules.text(module).length();
            libraryTotal += length;
            libraryLongest = Math.max(libraryLongest, length);
        }
        final long hostTotal = Math.max(limits.maxTotalBytes(), limits.maxFileBytes());
        final SourceLimits sourceLimits = SourceLimits.defaults()
                .withMaxUnits((int) Math.min(Integer.MAX_VALUE,
                        (long) limits.maxFiles() + LibraryModules.includable().size()))
                .withMaxUnitLength(Math.max(limits.maxFileBytes(), libraryLongest))
                .withMaxTotalLength(hostTotal + Math.min(libraryTotal, Long.MAX_VALUE - hostTotal))
                .withMaxIncludeDepth(Math.max(1, limits.maxIncludeDepth()));
        final SourceMap sources = SourceMap.create(sourceLimits);
        final SourceUnit rootUnit = sources.addRoot(root.text(), root.resource());
        final LoadGate gate = new LoadGate(options.resources(), limits, root.size(), seeded);
        final List<XiniDocument> loadOrder = new ArrayList<>();
        final Map<Span, IncludeLine> lines = new HashMap<>();
        final List<IncludeLine> depthZero = new ArrayList<>();

        final Diagnostics collector = Diagnostics.create();
        final Budget budget = Budget.create(
                BudgetLimits.defaults().withMaxSteps(limits.maxIncludeRequests()), cancellation);
        final IncludeGraph<XiniDocument> framework = IncludeGraph.builder(gate,
                        (final SourceUnit unit, final Diagnostics ignored, final Cancellation token) -> {
                            final XiniFileImage image;
                            if (unit == rootUnit) {
                                image = root;
                            } else {
                                image = gate.image(Objects.requireNonNull(unit.resource(), "included unit resource"));
                                if (image == null) {
                                    throw new IllegalStateException("an admitted included unit has no XINI image");
                                }
                            }
                            final XiniLoadOptions documentOptions = unit == rootUnit ? options
                                    : options.withForcedLevel(null);
                            final XiniDocument kept = known == null ? null
                                    : known.find(image, unit, documentOptions);
                            final XiniDocument document = kept != null ? kept
                                    : XiniDocument.parse(image, unit, documentOptions, token);
                            loadOrder.add(document);
                            final List<IncludeLine> scanned = scanner.scan(document, token);
                            final List<IncludeRequest> requests = new ArrayList<>(scanned.size());
                            for (int index = 0; index < scanned.size(); index++) {
                                if ((index & (CANCELLATION_INTERVAL - 1)) == 0) {
                                    token.checkCancelled();
                                }
                                final IncludeLine line = scanned.get(index);
                                lines.put(line.path(), line);
                                // a module of the standard library is no file of the host and counts toward no limit
                                if (limits.maxIncludeDepth() == 0
                                        && !IncludeRouting.isReservedScheme(line.request())) {
                                    depthZero.add(line);
                                } else {
                                    requests.add(new IncludeRequest(line.path(), line.request()));
                                }
                            }
                            return new IncludeParse<>(document, requests);
                        })
                .maxDepth(Math.max(1, limits.maxIncludeDepth()))
                .budget(budget)
                .cancellation(cancellation)
                .resolve(rootUnit, collector);
        final DiagnosticList frameworkDiagnostics = collector.finish();
        final Map<Span, Diagnostic> diagnosticBySpan = new HashMap<>();
        for (final Diagnostic diagnostic : frameworkDiagnostics.all()) {
            final Span anchor = diagnostic.anchorSpan();
            if (anchor != null) {
                diagnosticBySpan.putIfAbsent(anchor, diagnostic);
            }
        }

        final List<XiniDocument> documents = framework.nodes().stream().map(node -> node.value()).toList();
        final List<IncludeEdgeInfo> edges = new ArrayList<>(framework.edges().size() + depthZero.size());
        final List<EdgeFact> facts = new ArrayList<>(framework.edges().size() + depthZero.size());
        for (int index = 0; index < framework.edges().size(); index++) {
            if ((index & (CANCELLATION_INTERVAL - 1)) == 0) {
                cancellation.checkCancelled();
            }
            final IncludeEdge edge = framework.edges().get(index);
            final IncludeLine line = lines.get(edge.directive());
            if (line == null) {
                throw new IllegalStateException("an include edge has no matching scanned line");
            }
            final ResourceId includer = Objects.requireNonNull(
                    sources.unit(edge.directive().unit()).resource(), "include directive resource");
            final Diagnostic diagnostic = diagnosticBySpan.get(edge.directive());
            final String frameworkCode = diagnostic == null || diagnostic.code() == null
                    ? null : diagnostic.code().id();
            final EdgeConversion converted = convert(framework, edge, line, includer, gate, options,
                    frameworkCode);
            edges.add(converted.edge());
            facts.add(converted.fact());
        }
        // requests of the standard library went through the framework and are charged to the same budget
        final int depthZeroAllowance = Math.max(0, limits.maxIncludeRequests() - framework.edges().size());
        final boolean depthZeroBudgetExhausted = depthZero.size() > depthZeroAllowance;
        final int depthZeroProcessed = Math.min(depthZero.size(), depthZeroAllowance);
        for (int index = 0; index < depthZeroProcessed; index++) {
            if ((index & (CANCELLATION_INTERVAL - 1)) == 0) {
                cancellation.checkCancelled();
            }
            final IncludeLine line = depthZero.get(index);
            final ResourceId includer = Objects.requireNonNull(
                    sources.unit(line.path().unit()).resource(), "include directive resource");
            edges.add(IncludeEdgeInfo.of(includer, line.path(), line.written(), line.request(), line.optional(),
                    IncludeEdgeInfo.Outcome.FAILED, null, IncludeEdgeInfo.Failure.TOO_DEEP, null));
            facts.add(new EdgeFact(null, null));
        }

        Span requestLimitSite = null;
        String requestLimitCode = null;
        if (framework.budgetExhausted()) {
            final Diagnostic diagnostic = frameworkDiagnostics.all().stream()
                    .filter(candidate -> candidate.code() != null && BUDGET_CODES.contains(candidate.code().id()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("an exhausted budget has no diagnostic"));
            requestLimitSite = diagnostic.anchorSpan();
            requestLimitCode = diagnostic.code() == null ? null : diagnostic.code().id();
        } else if (depthZeroBudgetExhausted) {
            requestLimitSite = depthZero.get(depthZeroProcessed).path();
        }
        final boolean complete = !framework.budgetExhausted() && !depthZeroBudgetExhausted;
        final XiniSourceGraph graph = XiniSourceGraph.of(documents, edges, complete, sources);
        if (known != null) {
            known.replace(documents);
        }
        return new Result(graph, loadOrder, facts, requestLimitSite, requestLimitCode);
    }

    /**
     * Converts one framework edge and its replayable facts.
     *
     * @param graph completed framework graph
     * @param edge framework edge
     * @param line accepted XINI include line
     * @param includer identity of the containing file
     * @param gate load gate holding admitted images and failures
     * @param options load options containing the resource snapshot
     * @param frameworkCode framework diagnostic id, or {@code null}
     * @return converted public edge and private reporting fact
     * @throws IllegalStateException if a framework failure omits its required target or classification
     */
    @NotNull
    private static EdgeConversion convert(@NotNull final IncludeGraph<XiniDocument> graph,
                                          @NotNull final IncludeEdge edge, @NotNull final IncludeLine line,
                                          @NotNull final ResourceId includer, @NotNull final LoadGate gate,
                                          @NotNull final XiniLoadOptions options,
                                          @Nullable final String frameworkCode) {
        if (edge.kind() == IncludeEdgeKind.ENTERED || edge.kind() == IncludeEdgeKind.CACHED) {
            final IncludeEdgeInfo.Outcome outcome = edge.kind() == IncludeEdgeKind.ENTERED
                    ? IncludeEdgeInfo.Outcome.ENTERED : IncludeEdgeInfo.Outcome.CACHED;
            return new EdgeConversion(IncludeEdgeInfo.of(includer, edge.directive(), line.written(), line.request(),
                    line.optional(), outcome, edge.target(), null, null), new EdgeFact(null, frameworkCode));
        }
        if (edge.kind() != IncludeEdgeKind.FAILED) {
            throw new IllegalStateException("unexpected framework include edge kind: " + edge.kind());
        }
        final IncludeRequest request = new IncludeRequest(edge.directive(), edge.request());
        final IncludeFailure failure = graph.failure(request);
        if (failure == null) {
            throw new IllegalStateException("a failed framework edge has no failure classification");
        }
        final ResourceId target = edge.target();
        FileRead.Failed read = null;
        String detail = null;
        String factCode = frameworkCode;
        IncludeEdgeInfo.Failure converted = IncludeEdgeInfo.Failure.TOO_MANY_FILES;
        switch (failure) {
            case NOT_FOUND -> {
                if (line.optional()) {
                    return new EdgeConversion(IncludeEdgeInfo.of(includer, edge.directive(), line.written(),
                            line.request(), true, IncludeEdgeInfo.Outcome.SKIPPED, null, null, null),
                            new EdgeFact(null, frameworkCode));
                }
                converted = IncludeEdgeInfo.Failure.NOT_FOUND;
            }
            case DENIED -> {
                converted = IncludeEdgeInfo.Failure.DENIED;
                final ResourceLookup replay = options.resources().resolve(edge.request(), includer);
                if (replay instanceof final ResourceLookup.Denied denied) {
                    detail = cleanDetail(denied.reason());
                }
            }
            case INVALID_REQUEST -> {
                converted = IncludeRouting.isReservedScheme(edge.request())
                        ? IncludeEdgeInfo.Failure.RESERVED_SCHEME : IncludeEdgeInfo.Failure.INVALID_REQUEST;
                final ResourceLookup replay = options.resources().resolve(edge.request(), includer);
                if (replay instanceof final ResourceLookup.Invalid invalid) {
                    detail = cleanDetail(invalid.reason());
                }
            }
            case CYCLE -> converted = IncludeEdgeInfo.Failure.CYCLE;
            case DEPTH_EXCEEDED -> converted = IncludeEdgeInfo.Failure.TOO_DEEP;
            case LOAD_FAILED -> {
                if (target == null) {
                    throw new IllegalStateException("a load failure has no canonical target");
                }
                final LoadGate.Refusal refusal = gate.refusal(target);
                if (gate.isDamaged(target)) {
                    converted = IncludeEdgeInfo.Failure.LIBRARY_DAMAGED;
                    factCode = null;
                } else if (refusal == LoadGate.Refusal.FILES) {
                    converted = IncludeEdgeInfo.Failure.TOO_MANY_FILES;
                    factCode = null;
                } else if (refusal == LoadGate.Refusal.TOTAL) {
                    converted = IncludeEdgeInfo.Failure.TOTAL_TOO_LARGE;
                    factCode = null;
                } else {
                    read = gate.failure(target);
                    if (read == null) {
                        throw new IllegalStateException("a failed admitted load has no read failure");
                    }
                    converted = switch (read.problem().kind()) {
                        case TOO_LARGE -> IncludeEdgeInfo.Failure.FILE_TOO_LARGE;
                        case IO -> IncludeEdgeInfo.Failure.UNREADABLE;
                        case MALFORMED_INPUT, UNMAPPABLE_CHARACTER, UNEXPECTED_BYTE_ORDER_MARK ->
                                IncludeEdgeInfo.Failure.MALFORMED;
                    };
                    if (read.problem().kind() == LoadProblem.Kind.IO) {
                        detail = cleanDetail(ReadReasons.of(read.problem().detail()));
                    }
                }
            }
            case SOURCE_LIMIT -> converted = sourceLimitFailure(frameworkCode);
        }
        final IncludeEdgeInfo convertedEdge = IncludeEdgeInfo.of(includer, edge.directive(), line.written(),
                line.request(), line.optional(), IncludeEdgeInfo.Outcome.FAILED, target, converted, detail);
        return new EdgeConversion(convertedEdge, new EdgeFact(read, factCode));
    }

    /**
     * Maps a framework source-limit diagnostic to the nearest XINI load limit.
     *
     * @param frameworkCode framework wire id, or {@code null}
     * @return XINI edge-failure classification
     */
    @NotNull
    private static IncludeEdgeInfo.Failure sourceLimitFailure(@Nullable final String frameworkCode) {
        if (SourceCodes.SOURCE_UNIT_TOO_LONG.toString().equals(frameworkCode)) {
            return IncludeEdgeInfo.Failure.FILE_TOO_LARGE;
        }
        if (SourceCodes.TOTAL_SOURCE_TOO_LONG.toString().equals(frameworkCode)) {
            return IncludeEdgeInfo.Failure.TOTAL_TOO_LARGE;
        }
        if (SourceCodes.INCLUDE_DEPTH_EXCEEDED.toString().equals(frameworkCode)) {
            return IncludeEdgeInfo.Failure.TOO_DEEP;
        }
        return IncludeEdgeInfo.Failure.TOO_MANY_FILES;
    }

    /**
     * Bounds a resolver reason and replaces line breaks without splitting a surrogate pair.
     *
     * @param detail resolver detail
     * @return single-line detail of at most 200 UTF-16 units
     */
    @NotNull
    private static String cleanDetail(@NotNull final String detail) {
        final String oneLine = detail.replace('\r', ' ').replace('\n', ' ');
        if (oneLine.length() <= 200) {
            return oneLine;
        }
        int end = 200;
        if (Character.isHighSurrogate(oneLine.charAt(end - 1))) {
            end--;
        }
        return oneLine.substring(0, end);
    }

    /**
     * Couples a converted edge to the facts needed while reporting it.
     *
     * @param edge converted edge
     * @param fact replayed framework fact
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    private record EdgeConversion(@NotNull IncludeEdgeInfo edge, @NotNull EdgeFact fact) {

        /**
         * Rejects null components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private EdgeConversion {
            Objects.requireNonNull(edge, "edge");
            Objects.requireNonNull(fact, "fact");
        }
    }

    /**
     * Retains replayed details that do not belong in the public source graph.
     *
     * @param read read failure for malformed and file-local failures, or {@code null}
     * @param frameworkCode framework diagnostic wire id, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public record EdgeFact(@Nullable FileRead.Failed read, @Nullable String frameworkCode) {
    }

    /**
     * Returns every immutable product of one graph load.
     *
     * @param graph public source graph
     * @param loadOrder documents in parser-callback order
     * @param facts reporting facts parallel to graph edges
     * @param requestLimitSite first unprocessed request, or {@code null}
     * @param requestLimitCode framework budget code, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public record Result(@NotNull XiniSourceGraph graph,
                         @NotNull @Unmodifiable List<XiniDocument> loadOrder,
                         @NotNull @Unmodifiable List<EdgeFact> facts,
                         @Nullable Span requestLimitSite,
                         @Nullable String requestLimitCode) {

        /**
         * Copies lists and validates required components and parallel sizes.
         *
         * @throws NullPointerException if a required component or list element is {@code null}
         * @throws IllegalArgumentException if facts are not parallel to graph edges
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Result {
            Objects.requireNonNull(graph, "graph");
            loadOrder = List.copyOf(Objects.requireNonNull(loadOrder, "loadOrder"));
            facts = List.copyOf(Objects.requireNonNull(facts, "facts"));
            if (facts.size() != graph.edges().size()) {
                throw new IllegalArgumentException("facts must be parallel to graph edges");
            }
        }
    }
}
