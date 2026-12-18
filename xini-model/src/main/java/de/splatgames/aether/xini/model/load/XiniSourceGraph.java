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

package de.splatgames.aether.xini.model.load;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.xini.model.source.FileRead;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Owns the parsed documents, include edges and source-map lineage of one load graph.
 *
 * <p>Exactly one of {@link #root()} and {@link #rootFailure()} is present. Documents are ordered post-order, with an
 * included file before its includer and the root last. Edges are ordered depth-first and in source order within each
 * file. A graph is incomplete only when its include-request budget stopped processing; ordinary failed edges still form
 * a complete graph. The source map is complete when supplied and callers must not add units to it.
 *
 * <h2>Performance</h2>
 * Document, rank, and entering-edge lookup by canonical resource identity take constant expected time. Filtering edges
 * from one includer is linear in the number of edges. Visibility queries walk at most all files and loaded edges.
 * Instances are immutable and thread-safe apart from the externally enforced source-map discipline.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=includeGraphEdges :
 * final SourceLoader decoder = XiniResolvers.decoder(
 *         StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
 * final ResourceResolver files = XiniResolvers.memory(Map.of(
 *         "app.xini", "#xini 1\n#include 'base.xini'\n".getBytes(StandardCharsets.UTF_8),
 *         "base.xini", "#xini 1\nname = base\n".getBytes(StandardCharsets.UTF_8)), decoder);
 * final ResourceSnapshot resources = XiniResolvers.snapshot(files);
 * final ResourceLookup.Found root = (ResourceLookup.Found) resources.resolve("app.xini", null);
 * final LoadKey key = LoadKey.of(root.resource());
 * final QueryEvaluator evaluator = QueryEvaluator.builder()
 *         .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
 *         .build();
 * final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
 * final IncludeEdgeInfo edge = graph.edges().getFirst();
 * return edge.outcome() + " -> " + edge.target();
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class XiniSourceGraph {

    /**
     * Canonical root identity.
     */
    @NotNull
    private final ResourceId rootResource;
    /**
     * Parsed root, or null after a read failure.
     */
    @Nullable
    private final XiniDocument root;
    /**
     * Root read failure, or null after success.
     */
    @Nullable
    private final FileRead.Failed rootFailure;
    /**
     * Documents in post-order.
     */
    @NotNull
    private final List<XiniDocument> documents;
    /**
     * Edges in processing order.
     */
    @NotNull
    private final List<IncludeEdgeInfo> edges;
    /**
     * Whether every request was processed.
     */
    private final boolean complete;
    /**
     * Source-map lineage of every document span.
     */
    @NotNull
    private final SourceMap sources;
    /**
     * Document indexes by canonical resource identity.
     */
    @NotNull
    private final Map<ResourceId, Integer> documentIndexes;
    /**
     * Entering edges by canonical target identity.
     */
    @NotNull
    private final Map<ResourceId, IncludeEdgeInfo> enteringEdges;
    /**
     * Loaded outgoing targets by includer identity.
     */
    @NotNull
    private final Map<ResourceId, List<ResourceId>> adjacency;

    /**
     * Stores either a successful graph or one root failure.
     *
     * @param rootResource canonical root identity
     * @param root parsed root, or {@code null}
     * @param rootFailure root failure, or {@code null}
     * @param documents immutable post-order documents
     * @param edges immutable processing-order edges
     * @param complete whether every request was processed
     * @param sources source-map lineage
     * @param documentIndexes lookup indexes for documents
     * @param enteringEdges lookup table for entering edges
     */
    private XiniSourceGraph(@NotNull final ResourceId rootResource, @Nullable final XiniDocument root,
                            @Nullable final FileRead.Failed rootFailure,
                            @NotNull final List<XiniDocument> documents,
                            @NotNull final List<IncludeEdgeInfo> edges, final boolean complete,
                            @NotNull final SourceMap sources,
                            @NotNull final Map<ResourceId, Integer> documentIndexes,
                            @NotNull final Map<ResourceId, IncludeEdgeInfo> enteringEdges) {
        this.rootResource = rootResource;
        this.root = root;
        this.rootFailure = rootFailure;
        this.documents = documents;
        this.edges = edges;
        this.complete = complete;
        this.sources = sources;
        this.documentIndexes = documentIndexes;
        this.enteringEdges = enteringEdges;
        this.adjacency = adjacency(documentIndexes, edges);
    }

    /**
     * Creates a successful single-root graph.
     *
     * @param root loaded root document
     * @param sources source map that owns the root unit
     * @return a new immutable graph
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the root has no image or belongs to another source map
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static XiniSourceGraph of(@NotNull final XiniDocument root, @NotNull final SourceMap sources) {
        return of(List.of(Objects.requireNonNull(root, "root")), List.of(), true,
                Objects.requireNonNull(sources, "sources"));
    }

    /**
     * Creates a successful source graph from post-order documents and processing-order edges.
     *
     * <p>The final document is the root. Every document must have an image and belong to {@code sources}. Each
     * canonical resource appears once. An entered target appears as a document and has exactly one entering edge.
     *
     * @param documents documents in post-order, root last
     * @param edges include edges in processing order
     * @param complete whether every include request was processed
     * @param sources source map owning every document unit
     * @return a new immutable graph
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalArgumentException if the document or entered-edge invariants do not hold
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static XiniSourceGraph of(@NotNull final List<XiniDocument> documents,
                                     @NotNull final List<IncludeEdgeInfo> edges, final boolean complete,
                                     @NotNull final SourceMap sources) {
        final List<XiniDocument> copiedDocuments = List.copyOf(Objects.requireNonNull(documents, "documents"));
        final List<IncludeEdgeInfo> copiedEdges = List.copyOf(Objects.requireNonNull(edges, "edges"));
        Objects.requireNonNull(sources, "sources");
        if (copiedDocuments.isEmpty()) {
            throw new IllegalArgumentException("documents must contain a root");
        }
        final Map<ResourceId, Integer> documentIndexes = new HashMap<>();
        for (int index = 0; index < copiedDocuments.size(); index++) {
            final XiniDocument document = copiedDocuments.get(index);
            if (document.image() == null) {
                throw new IllegalArgumentException("every document must have a loaded image");
            }
            if (document.unit().map() != sources) {
                throw new IllegalArgumentException("every document unit must belong to the supplied source map");
            }
            final ResourceId resource = document.image().resource();
            if (documentIndexes.put(resource, index) != null) {
                throw new IllegalArgumentException("two documents share resource " + resource.canonical());
            }
        }
        final Map<ResourceId, IncludeEdgeInfo> enteringEdges = new HashMap<>();
        for (final IncludeEdgeInfo edge : copiedEdges) {
            if (edge.outcome() == IncludeEdgeInfo.Outcome.ENTERED) {
                final ResourceId target = edge.target();
                if (target == null || !documentIndexes.containsKey(target)) {
                    throw new IllegalArgumentException("an entered edge must target a document");
                }
                if (enteringEdges.put(target, edge) != null) {
                    throw new IllegalArgumentException("two entered edges share target " + target.canonical());
                }
            }
        }
        final XiniDocument root = copiedDocuments.getLast();
        return new XiniSourceGraph(root.image().resource(), root, null, copiedDocuments, copiedEdges, complete, sources,
                Map.copyOf(documentIndexes), Map.copyOf(enteringEdges));
    }

    /**
     * Creates a graph whose root could not be read.
     *
     * @param failure root read failure
     * @param sources empty source map of the failed load
     * @return a new immutable failed graph
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static XiniSourceGraph failed(@NotNull final FileRead.Failed failure, @NotNull final SourceMap sources) {
        Objects.requireNonNull(failure, "failure");
        Objects.requireNonNull(sources, "sources");
        return new XiniSourceGraph(failure.resource(), null, failure, List.of(), List.of(), true, sources, Map.of(),
                Map.of());
    }

    /**
     * Returns the canonical root resource identity.
     *
     * @return the immutable root identity
     */
    @NotNull
    @Contract(pure = true)
    public ResourceId rootResource() {
        return this.rootResource;
    }

    /**
     * Returns the parsed root after a successful read.
     *
     * @return the root document, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public XiniDocument root() {
        return this.root;
    }

    /**
     * Returns the root failure after an unsuccessful read.
     *
     * @return the failure, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public FileRead.Failed rootFailure() {
        return this.rootFailure;
    }

    /**
     * Returns documents in deterministic post-order with the root last.
     *
     * @return immutable document list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<XiniDocument> documents() {
        return this.documents;
    }

    /**
     * Returns include edges in deterministic graph-processing order.
     *
     * @return immutable edge list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<IncludeEdgeInfo> edges() {
        return this.edges;
    }

    /**
     * Returns the edges written in one file, retaining processing order.
     *
     * <p>The operation is linear in the total edge count.
     *
     * @param includer canonical identity of the file containing the directives
     * @return a new immutable list, empty when the file has no processed request
     * @throws NullPointerException if {@code includer} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public @Unmodifiable List<IncludeEdgeInfo> edgesFrom(@NotNull final ResourceId includer) {
        Objects.requireNonNull(includer, "includer");
        return this.edges.stream().filter(edge -> edge.includer().equals(includer)).toList();
    }

    /**
     * Finds the edge that first entered a target document.
     *
     * @param resource canonical target identity
     * @return entering edge, or {@code null} for the root and unknown resources
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public IncludeEdgeInfo enteredBy(@NotNull final ResourceId resource) {
        Objects.requireNonNull(resource, "resource");
        return this.enteringEdges.get(resource);
    }

    /**
     * Reports whether every include request was processed.
     *
     * @return {@code false} only when the include-request budget was exhausted
     */
    @Contract(pure = true)
    public boolean isComplete() {
        return this.complete;
    }

    /**
     * Finds a document by canonical resource identity.
     *
     * @param resource identity to find
     * @return the document, or {@code null} when absent
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public XiniDocument find(@NotNull final ResourceId resource) {
        Objects.requireNonNull(resource, "resource");
        final Integer index = this.documentIndexes.get(resource);
        return index == null ? null : this.documents.get(index);
    }

    /**
     * Returns one document's precedence rank.
     *
     * <p>The rank is the document's index in {@link #documents()} and lookup has constant expected cost.
     *
     * @param resource canonical resource identity
     * @return nonnegative rank, or {@code -1} when the resource is absent
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @Contract(pure = true)
    public @Range(from = -1, to = Integer.MAX_VALUE) int rank(@NotNull final ResourceId resource) {
        Objects.requireNonNull(resource, "resource");
        final Integer index = this.documentIndexes.get(resource);
        return index == null ? -1 : index;
    }

    /**
     * Reports whether one loaded file includes another directly or transitively.
     *
     * <p>A loaded file sees itself. The iterative walk follows only entered and cached edges and costs
     * {@code O(files + edges)} in the worst case. An absent viewer or target is not visible.
     *
     * @param viewer file whose visible set is queried
     * @param target candidate visible file
     * @return whether {@code target} is visible from {@code viewer}
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean sees(@NotNull final ResourceId viewer, @NotNull final ResourceId target) {
        Objects.requireNonNull(viewer, "viewer");
        Objects.requireNonNull(target, "target");
        if (!this.documentIndexes.containsKey(viewer) || !this.documentIndexes.containsKey(target)) {
            return false;
        }
        if (viewer.equals(target)) {
            return true;
        }
        final Set<ResourceId> visited = new HashSet<>();
        final ArrayDeque<ResourceId> pending = new ArrayDeque<>();
        visited.add(viewer);
        pending.add(viewer);
        while (!pending.isEmpty()) {
            final ResourceId current = pending.removeLast();
            for (final ResourceId next : this.adjacency.getOrDefault(current, List.of())) {
                if (next.equals(target)) {
                    return true;
                }
                if (visited.add(next)) {
                    pending.add(next);
                }
            }
        }
        return false;
    }

    /**
     * Returns all files visible from one loaded file in ascending precedence rank.
     *
     * <p>The viewer is included. The iterative walk follows only entered and cached edges and costs
     * {@code O(visible * log visible)} in the visible set. An absent viewer yields an empty immutable list.
     *
     * @param viewer file whose visible set is queried
     * @return visible canonical identities in ascending rank
     * @throws NullPointerException if {@code viewer} is {@code null}
     */
    @NotNull
    public @Unmodifiable List<ResourceId> visibleFrom(@NotNull final ResourceId viewer) {
        Objects.requireNonNull(viewer, "viewer");
        if (!this.documentIndexes.containsKey(viewer)) {
            return List.of();
        }
        final Set<ResourceId> visited = new HashSet<>();
        final ArrayDeque<ResourceId> pending = new ArrayDeque<>();
        visited.add(viewer);
        pending.add(viewer);
        while (!pending.isEmpty()) {
            final ResourceId current = pending.removeLast();
            for (final ResourceId next : this.adjacency.getOrDefault(current, List.of())) {
                if (visited.add(next)) {
                    pending.add(next);
                }
            }
        }
        final int[] ranks = new int[visited.size()];
        int count = 0;
        for (final ResourceId resource : visited) {
            ranks[count++] = this.documentIndexes.get(resource);
        }
        Arrays.sort(ranks);
        final List<ResourceId> result = new ArrayList<>(ranks.length);
        for (final int rank : ranks) {
            result.add(Objects.requireNonNull(this.documents.get(rank).image(), "loaded image").resource());
        }
        return List.copyOf(result);
    }

    /**
     * Returns the complete source-map lineage.
     *
     * @return source map used by all spans
     */
    @NotNull
    @Contract(pure = true)
    public SourceMap sources() {
        return this.sources;
    }

    /**
     * Returns the number of successfully parsed documents.
     *
     * @return document count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        return this.documents.size();
    }

    /**
     * Builds immutable loaded-edge adjacency for visibility walks.
     *
     * @param documents loaded document indexes
     * @param edges graph edges in processing order
     * @return immutable adjacency with immutable target lists
     */
    @NotNull
    private static Map<ResourceId, List<ResourceId>> adjacency(
            @NotNull final Map<ResourceId, Integer> documents, @NotNull final List<IncludeEdgeInfo> edges) {
        final Map<ResourceId, List<ResourceId>> mutable = new HashMap<>();
        for (final ResourceId resource : documents.keySet()) {
            mutable.put(resource, new ArrayList<>());
        }
        for (final IncludeEdgeInfo edge : edges) {
            final ResourceId target = edge.target();
            if (edge.isLoaded() && target != null && documents.containsKey(edge.includer())
                    && documents.containsKey(target)) {
                Objects.requireNonNull(mutable.get(edge.includer()), "includer adjacency").add(target);
            }
        }
        final Map<ResourceId, List<ResourceId>> frozen = new HashMap<>();
        for (final Map.Entry<ResourceId, List<ResourceId>> entry : mutable.entrySet()) {
            frozen.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return Map.copyOf(frozen);
    }

    /**
     * Compares root identity, documents, root failure, edges and completeness.
     *
     * @param other value
     * @return whether both graphs describe equal load results
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final XiniSourceGraph that
                && this.complete == that.complete
                && this.rootResource.equals(that.rootResource)
                && this.documents.equals(that.documents)
                && Objects.equals(this.rootFailure, that.rootFailure)
                && this.edges.equals(that.edges));
    }

    /**
     * Hashes the structural load result while omitting the source-map instance.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        int result = this.rootResource.hashCode();
        result = 31 * result + this.documents.hashCode();
        result = 31 * result + Objects.hashCode(this.rootFailure);
        result = 31 * result + this.edges.hashCode();
        return 31 * result + Boolean.hashCode(this.complete);
    }

    /**
     * Returns a bounded source-free graph summary.
     *
     * @return graph summary
     */
    @NotNull
    @Override
    public String toString() {
        if (this.rootFailure != null) {
            return "XiniSourceGraph[" + bounded(shown(this.rootResource)) + ", failed: "
                    + this.rootFailure.problem().kind() + ']';
        }
        return "XiniSourceGraph[" + bounded(shown(this.rootResource)) + ", " + this.documents.size()
                + (this.documents.size() == 1 ? " document]" : " documents]");
    }

    /**
     * Names a resource for a {@code toString}: the last segment of a file path, otherwise the canonical form, so that
     * no directory above the file is revealed.
     *
     * @param resource the resource
     * @return the shown name
     */
    @NotNull
    private static String shown(@NotNull final ResourceId resource) {
        final String canonical = resource.canonical();
        if (!"file".equals(resource.scheme())) {
            return canonical;
        }
        final int slash = Math.max(canonical.lastIndexOf('/'), canonical.lastIndexOf('\\'));
        return slash < 0 ? canonical : canonical.substring(slash + 1);
    }

    /**
     * Truncates a canonical identity without splitting a surrogate pair.
     *
     * @param value identity text
     * @return bounded text
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 60) {
            return value;
        }
        int end = 60;
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}
