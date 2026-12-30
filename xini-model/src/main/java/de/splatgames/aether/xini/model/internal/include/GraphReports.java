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
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.diagnostic.XiniIncludeCodes;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.load.internal.GraphLoad;
import de.splatgames.aether.xini.model.load.internal.StoredNames;
import de.splatgames.aether.xini.model.source.FileRead;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Builds XINI diagnostics for failed include edges and include-request exhaustion.
 *
 * <p>All user-controlled strings are bounded before they become diagnostic arguments. Include chains are reconstructed
 * iteratively from entered edges and bounded by the configured depth.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GraphReports {

    /**
     * The directive that needs its file to exist.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String INCLUDE = "#include";

    /**
     * Prevents construction of the static report factory.
     *
     * @throws AssertionError always
     */
    private GraphReports() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds the XINI diagnostic for one failed edge.
     *
     * @param edge failed edge
     * @param fact framework facts parallel to the edge
     * @param graph public graph used to reconstruct chains
     * @param limits configured finite limits
     * @param text the text of the file that holds the directive
     * @return a new diagnostic with the edge path as primary label
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code edge} is not failed
     * @throws IllegalStateException if the failure belongs to a refused prefixed request, which is never an edge
     */
    @NotNull
    static Diagnostic edge(@NotNull final IncludeEdgeInfo edge, @NotNull final GraphLoad.EdgeFact fact,
                           @NotNull final XiniSourceGraph graph, @NotNull final LoadLimits limits,
                           @NotNull final String text) {
        Objects.requireNonNull(edge, "edge");
        Objects.requireNonNull(fact, "fact");
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(limits, "limits");
        final IncludeEdgeInfo.Failure failure = edge.failure();
        if (edge.outcome() != IncludeEdgeInfo.Outcome.FAILED || failure == null) {
            throw new IllegalArgumentException("edge must have a failed outcome");
        }
        final Arg path = Arg.path("path", ModelReports.bounded(edge.written()));
        final Diagnostic.Builder builder = switch (failure) {
            case INVALID_REQUEST -> Diagnostic.builder(XiniIncludeCodes.INVALID_INCLUDE_PATH,
                    XiniIncludeCodes.INVALID_INCLUDE_PATH.message(Arg.text("reason",
                            edge.detail() == null ? "the resolver refused the request" : edge.detail())));
            case RESERVED_SCHEME -> Diagnostic.builder(XiniIncludeCodes.RESERVED_SCHEME,
                    XiniIncludeCodes.RESERVED_SCHEME.message())
                    .help("rename the file or use a relative path")
                    .help("the standard library needs `#xini 1.1`");
            case LIBRARY_DAMAGED -> Diagnostic.builder(XiniIncludeCodes.LIBRARY_INTEGRITY,
                    XiniIncludeCodes.LIBRARY_INTEGRITY.message(Arg.code("module", edge.written())))
                    .help("the XINI jar is damaged; replace it");
            case UNKNOWN_LIBRARY_MODULE, MALFORMED_LIBRARY_REQUEST, UNKNOWN_PREFIX ->
                    throw new IllegalStateException("a refused prefixed request is no edge of the graph");
            case NOT_FOUND -> Diagnostic.builder(XiniIncludeCodes.INCLUDE_NOT_FOUND,
                    XiniIncludeCodes.INCLUDE_NOT_FOUND.message(path))
                    .help("write `#include?` when the file may be absent");
            case DENIED -> Diagnostic.builder(XiniIncludeCodes.INCLUDE_OUTSIDE_ROOTS,
                    XiniIncludeCodes.INCLUDE_OUTSIDE_ROOTS.message(path));
            case AMBIGUOUS -> Diagnostic.builder(XiniIncludeCodes.INCLUDE_AMBIGUOUS,
                    XiniIncludeCodes.INCLUDE_AMBIGUOUS.message(path, Arg.text("reason",
                            edge.detail() == null ? "several members answer it" : edge.detail())))
                    .help("load the root from the member it belongs to: a file, a resource or a memory root");
            case UNREADABLE -> Diagnostic.builder(XiniIncludeCodes.FILE_UNREADABLE,
                    XiniIncludeCodes.FILE_UNREADABLE.message(path, Arg.text("reason",
                            edge.detail() == null ? "the resource could not be read" : edge.detail())));
            case MALFORMED -> malformed(fact);
            case FILE_TOO_LARGE -> Diagnostic.builder(XiniIncludeCodes.FILE_TOO_LARGE,
                    XiniIncludeCodes.FILE_TOO_LARGE.message(path, Arg.number("limit", fileLimit(fact, limits))))
                    .help("raise the limit with `LoadLimits.withMaxFileBytes(int)`");
            case CYCLE -> Diagnostic.builder(XiniIncludeCodes.INCLUDE_CYCLE,
                    XiniIncludeCodes.INCLUDE_CYCLE.message(Arg.text("chain", cycle(edge, graph, limits))));
            case TOO_DEEP -> Diagnostic.builder(XiniIncludeCodes.INCLUDE_TOO_DEEP,
                    XiniIncludeCodes.INCLUDE_TOO_DEEP.message(
                            Arg.number("limit", limits.maxIncludeDepth())))
                    .help("raise the limit with `LoadLimits.withMaxIncludeDepth(int)`");
            case TOO_MANY_FILES -> Diagnostic.builder(XiniIncludeCodes.TOO_MANY_FILES,
                    XiniIncludeCodes.TOO_MANY_FILES.message(Arg.number("limit", limits.maxFiles()),
                            Arg.text("noun", limits.maxFiles() == 1 ? "file" : "files")))
                    .help("raise the limit with `LoadLimits.withMaxFiles(int)`");
            case TOTAL_TOO_LARGE -> Diagnostic.builder(XiniIncludeCodes.LOAD_TOO_LARGE,
                    XiniIncludeCodes.LOAD_TOO_LARGE.message(Arg.number("limit", limits.maxTotalBytes())))
                    .help("raise the limit with `LoadLimits.withMaxTotalBytes(long)`");
        };
        final Span directive = edge.directive();
        final Diagnostic.Builder _ = builder.primary(directive, null);
        int behind = Math.min(directive.start(), text.length());
        while (behind > 0 && (text.charAt(behind - 1) == ' ' || text.charAt(behind - 1) == '\t')) {
            behind--;
        }
        if (failure == IncludeEdgeInfo.Failure.NOT_FOUND && text.startsWith(INCLUDE, behind - INCLUDE.length())) {
            final Diagnostic.Builder _ = builder.suggest(TextFixes.likely(
                    "Allow missing file with `#include?`",
                    TextEdit.insert(directive.unit(), behind, "?")));
        }
        if (failure == IncludeEdgeInfo.Failure.DENIED && edge.detail() != null) {
            final Diagnostic.Builder _ = builder.note(edge.detail());
        }
        if (failure == IncludeEdgeInfo.Failure.CYCLE || failure == IncludeEdgeInfo.Failure.TOO_DEEP) {
            addChainNotes(builder, edge, graph, limits);
        }
        if (fact.frameworkCode() != null) {
            final Diagnostic.Builder _ = builder.note("framework code: " + fact.frameworkCode());
        }
        return builder.build();
    }

    /**
     * Builds the diagnostic for the first unprocessed include request.
     *
     * @param span first unprocessed directive path
     * @param frameworkCode framework budget code, or {@code null}
     * @param limits configured finite limits
     * @return a new request-limit diagnostic
     * @throws NullPointerException if {@code span} or {@code limits} is {@code null}
     */
    @NotNull
    static Diagnostic requestLimit(@NotNull final Span span, @Nullable final String frameworkCode,
                                   @NotNull final LoadLimits limits) {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(limits, "limits");
        final Diagnostic.Builder builder = Diagnostic.builder(XiniIncludeCodes.TOO_MANY_INCLUDE_REQUESTS,
                        XiniIncludeCodes.TOO_MANY_INCLUDE_REQUESTS.message(
                                Arg.number("limit", limits.maxIncludeRequests())))
                .primary(span, null)
                .help("raise the limit with `LoadLimits.withMaxIncludeRequests(int)`");
        if (frameworkCode != null) {
            final Diagnostic.Builder _ = builder.note("framework code: " + frameworkCode);
        }
        return builder.build();
    }

    /**
     * Reports the include paths that name their file only because the resolver ignores case.
     *
     * <p>The comparison reads the texts the graph already holds and never asks the resolver. Only when they differ by
     * case are the directory entries of a file read, because a followed link shows the same difference for a correct
     * path. Without that proof nothing is reported. An edge without a target is skipped, and a failed edge with a
     * target is judged like any other, because its path has the same defect.
     *
     * @param graph completed source graph
     * @param edgeIndexes indexes of the edges of one includer in directive order
     * @param cancellation cooperative cancellation
     * @return reports in directive order
     * @throws NullPointerException if an argument or index is {@code null}
     * @throws IndexOutOfBoundsException if an edge index is invalid
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static @Unmodifiable List<Diagnostic> caseMismatches(@NotNull final XiniSourceGraph graph,
                                                         @NotNull final List<Integer> edgeIndexes,
                                                         @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(edgeIndexes, "edgeIndexes");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<Diagnostic> result = new ArrayList<>();
        int inspected = 0;
        for (final Integer boxed : edgeIndexes) {
            if ((inspected & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            inspected++;
            final IncludeEdgeInfo edge = graph.edges().get(Objects.requireNonNull(boxed, "edge index"));
            final ResourceId target = edge.target();
            final String correction = target == null ? null
                    : StoredNames.correction(edge.request(), edge.includer(), target, cancellation);
            if (correction == null) {
                continue;
            }
            final String actual = ModelReports.bounded(correction);
            result.add(Diagnostic.builder(XiniIncludeCodes.INCLUDE_CASE_MISMATCH,
                            XiniIncludeCodes.INCLUDE_CASE_MISMATCH.message(
                                    Arg.path("request", ModelReports.bounded(edge.request())),
                                    Arg.path("actual", actual)))
                    .primary(edge.directive(), null)
                    .child(ModelReports.note(NoteKind.HELP, "write the path as the file is named: {name}",
                            Arg.code("name", actual)))
                    .build());
        }
        return List.copyOf(result);
    }

    /**
     * Builds malformed-input reporting from the retained read failure.
     *
     * @param fact edge reporting facts
     * @return diagnostic builder without its primary label
     * @throws IllegalStateException if no read failure was retained
     */
    @NotNull
    private static Diagnostic.Builder malformed(@NotNull final GraphLoad.EdgeFact fact) {
        final FileRead.Failed read = fact.read();
        if (read == null) {
            throw new IllegalStateException("a malformed edge has no read failure");
        }
        final Charset charset = read.charset();
        return Diagnostic.builder(XiniSyntaxCodes.MALFORMED_INPUT,
                        XiniSyntaxCodes.MALFORMED_INPUT.message(
                                Arg.text("charset", charset == null ? "unknown" : charset.name()),
                                Arg.number("offset", Math.max(0L, read.problem().byteOffset()))))
                .note("in " + ModelReports.boundedFileName(read.problem().name()))
                .help("pass the charset of the file to the loader, or save it as UTF-8");
    }

    /**
     * Selects the retained file limit when available.
     *
     * @param fact edge reporting facts
     * @param limits configured fallback
     * @return retained byte limit or configured per-file limit
     */
    private static long fileLimit(@NotNull final GraphLoad.EdgeFact fact, @NotNull final LoadLimits limits) {
        return fact.read() != null && fact.read().problem().byteOffset() >= 0
                ? fact.read().problem().byteOffset() : limits.maxFileBytes();
    }

    /**
     * Reconstructs and bounds a cycle display from canonical file names.
     *
     * @param edge closing edge
     * @param graph source graph
     * @param limits configured depth bound
     * @return bounded chain text
     */
    @NotNull
    private static String cycle(@NotNull final IncludeEdgeInfo edge, @NotNull final XiniSourceGraph graph,
                                @NotNull final LoadLimits limits) {
        final ResourceId target = Objects.requireNonNull(edge.target(), "cycle target");
        final List<ResourceId> inward = new ArrayList<>();
        ResourceId current = edge.includer();
        for (int depth = 0; depth <= limits.maxIncludeDepth(); depth++) {
            inward.add(current);
            if (current.equals(target)) {
                break;
            }
            final IncludeEdgeInfo entered = graph.enteredBy(current);
            if (entered == null) {
                break;
            }
            current = entered.includer();
        }
        Collections.reverse(inward);
        final List<String> names = new ArrayList<>();
        names.add(display(graph, target));
        for (final ResourceId resource : inward) {
            if (!resource.equals(target)) {
                names.add(display(graph, resource));
            }
        }
        names.add(display(graph, target));
        if (names.size() <= 9) {
            return String.join(" -> ", names);
        }
        final List<String> bounded = new ArrayList<>(9);
        bounded.addAll(names.subList(0, 4));
        bounded.add("...");
        bounded.addAll(names.subList(names.size() - 4, names.size()));
        return String.join(" -> ", bounded);
    }

    /**
     * Adds bounded outermost-first entering-link notes.
     *
     * @param builder diagnostic builder
     * @param edge failing edge
     * @param graph source graph
     * @param limits configured depth bound
     */
    private static void addChainNotes(@NotNull final Diagnostic.Builder builder,
                                      @NotNull final IncludeEdgeInfo edge,
                                      @NotNull final XiniSourceGraph graph,
                                      @NotNull final LoadLimits limits) {
        final List<IncludeEdgeInfo> links = new ArrayList<>();
        ResourceId current = edge.includer();
        for (int depth = 0; depth <= limits.maxIncludeDepth(); depth++) {
            final IncludeEdgeInfo entered = graph.enteredBy(current);
            if (entered == null) {
                break;
            }
            links.add(entered);
            if (edge.failure() == IncludeEdgeInfo.Failure.CYCLE && current.equals(edge.target())) {
                break;
            }
            current = entered.includer();
        }
        Collections.reverse(links);
        if (links.size() <= 16) {
            addNotes(builder, links, 0, links.size(), graph);
            return;
        }
        addNotes(builder, links, 0, 8, graph);
        final Diagnostic.Builder _ = builder.note(
                (links.size() - 16) + " intermediate includes are not shown");
        addNotes(builder, links, links.size() - 8, links.size(), graph);
    }

    /**
     * Adds a range of located include notes.
     *
     * @param builder diagnostic builder
     * @param links entering links
     * @param start inclusive index
     * @param end exclusive index
     * @param graph source graph
     */
    private static void addNotes(@NotNull final Diagnostic.Builder builder,
                                 @NotNull final List<IncludeEdgeInfo> links, final int start, final int end,
                                 @NotNull final XiniSourceGraph graph) {
        for (int index = start; index < end; index++) {
            final IncludeEdgeInfo link = links.get(index);
            final Diagnostic.Builder _ = builder.note(link.directive(),
                    display(graph, Objects.requireNonNull(link.target(), "entered target"))
                            + " is included from here");
        }
    }

    /**
     * Returns a bounded display name for one resource.
     *
     * @param graph source graph
     * @param resource canonical identity
     * @return bounded source-unit display name
     */
    @NotNull
    static String display(@NotNull final XiniSourceGraph graph, @NotNull final ResourceId resource) {
        final de.splatgames.aether.xini.model.load.XiniDocument document = graph.find(resource);
        if (document == null) {
            return ModelReports.displayName(resource);
        }
        final SourceUnit unit = document.unit();
        return ModelReports.boundedFileName(unit.name());
    }
}
