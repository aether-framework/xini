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

package de.splatgames.aether.xini.architecture.support;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Defines package ownership and direct package edges for published XINI modules.
 *
 * <p>A non-root node owns all packages below it. A root owns only itself and an unnamed {@code internal} descendant,
 * so an unlisted area is reported rather than absorbed. Runtime-library graphs and each implemented tooling graph
 * enforce direct edges; planned tooling graphs provide package ownership until their module is created. Static data and
 * returned collections are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PackageGraphs {

    /**
     * Complete graph table in published module order, excluding the source-free BOM.
     */
    private static final List<PackageGraph> GRAPHS = createGraphs();

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private PackageGraphs() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns package graphs in stable published module order.
     *
     * @return immutable complete graph list
     */
    @NotNull
    public static @Unmodifiable List<PackageGraph> graphs() {
        return GRAPHS;
    }

    /**
     * Finds the package graph of a published module with sources.
     *
     * @param artifactId module artifact id
     * @return matching graph, or {@code null} for source-free, unpublished, or unknown modules
     * @throws NullPointerException if {@code artifactId} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static PackageGraph find(@NotNull final String artifactId) {
        Objects.requireNonNull(artifactId, "artifactId");
        for (final PackageGraph graph : GRAPHS) {
            if (graph.module().equals(artifactId)) {
                return graph;
            }
        }
        return null;
    }

    /**
     * Builds the graph table from relative package names and direct edges.
     *
     * @return immutable graph list
     */
    @NotNull
    private static List<PackageGraph> createGraphs() {
        final List<PackageGraph> graphs = new ArrayList<>();
        graphs.add(graph("xini-syntax", true,
                List.of(".", "parse", "lex", "profile", "kind", "diagnostic", "view", "view.script", "lifecycle",
                        "internal"),
                edges(
                        edge(".", "parse", "lex", "profile", "kind", "diagnostic", "lifecycle", "internal"),
                        edge("parse", "lex", "kind", "profile", "diagnostic", "lifecycle", "internal"),
                        edge("lex", "kind", "profile", "diagnostic", "internal"),
                        edge("view.script", "view", "kind", "internal"),
                        edge("view", "kind", "lifecycle", "internal"), edge("lifecycle", "internal"),
                        edge("profile", "internal"), edge("kind", "internal"), edge("diagnostic", "internal"))));
        graphs.add(graph("xini-model", true,
                List.of(".", "load", "source", "header", "condition", "path", "type", "value", "modifier",
                        "diagnostic", "library"),
                edges(
                        edge(".", "load", "source", "header", "condition", "path", "type", "value", "modifier",
                                "diagnostic", "library"),
                        edge("load", "source", "header", "condition", "path", "library"),
                        edge("modifier", "value", "type", "path", "header"),
                        edge("value", "type", "path"), edge("header", "path"),
                        edge("condition", "diagnostic"), edge("type", "diagnostic"),
                        edge("path", "diagnostic"), edge("source", "diagnostic")),
                "query", "document", "entry", "secret", "doc"));
        graphs.add(graph("xini-script", true,
                List.of(".", "name", "type", "check", "hir", "audit", "diagnostic"),
                edges(
                        edge(".", "name", "type", "check", "hir", "audit", "diagnostic"),
                        edge("audit", "hir", "type", "name"), edge("check", "hir", "type", "name", "diagnostic"),
                        edge("hir", "type", "name"), edge("type", "name"))));
        graphs.add(graph("xini-runtime", true,
                List.of(".", "backend", "compile", "value", "builtin", "host", "eval", "load", "diagnostic"),
                edges(
                        edge(".", "backend", "diagnostic"),
                        edge("eval", ".", "backend", "host", "value", "diagnostic"),
                        edge("load", ".", "eval", "compile", "backend", "value", "host", "diagnostic"),
                        edge("compile", "backend", "builtin", "value", "host", "diagnostic"),
                        edge("builtin", "value", "diagnostic"), edge("host", "value"),
                        edge("backend", "value"), edge("value", "diagnostic"))));
        graphs.add(graph("xini-store", true,
                List.of(".", "plan", "io", "document", "export", "diagnostic", "internal"),
                edges(edge(".", "plan", "io", "document", "diagnostic", "internal"), edge("plan", "internal"),
                        edge("document", "plan", "internal"), edge("export", "diagnostic", "internal"))));
        graphs.add(graph("xini", true,
                List.of(".", "bind", "schema", "event", "audit", "host", "diagnostic", "internal"),
                edges(
                        edge(".", "bind", "schema", "event", "audit", "host", "diagnostic", "internal"),
                        edge("bind", ".", "diagnostic", "internal"),
                        edge("schema", ".", "bind", "diagnostic", "internal"),
                        edge("event", ".", "diagnostic", "internal"),
                        edge("audit", ".", "diagnostic", "internal"),
                        edge("host", ".", "diagnostic", "internal"), edge("internal", "diagnostic")),
                "load", "read", "edit", "live", "call", "exception", "internal.view", "internal.live",
                "internal.load", "internal.call", "internal.bind", "internal.access"));
        graphs.add(graph("xini-format", true, List.of(".", "diagnostic", "internal"),
                edges(edge(".", "diagnostic", "internal"), edge("internal", "diagnostic"))));
        graphs.add(graph("xini-isolation", true, List.of(".", "wire", "diagnostic", "internal"),
                edges(edge(".", "wire", "diagnostic", "internal"), edge("wire", "diagnostic"),
                        edge("internal", "wire", "diagnostic"))));
        graphs.add(graph("xini-cli", false, List.of(".", "diagnostic", "internal"), Map.of()));
        graphs.add(graph("xini-lsp", true,
                List.of(".", "analysis", "completion", "diagnostic", "hint", "internal", "navigation", "rename"),
                edges(edge(".", "analysis", "completion", "diagnostic", "hint", "internal", "navigation", "rename"),
                        edge("completion", "analysis", "internal", "navigation"),
                        edge("analysis", "diagnostic", "internal"), edge("internal", "diagnostic"),
                        edge("navigation", "analysis", "internal"), edge("hint", "navigation"),
                        edge("rename", "navigation"))));
        return List.copyOf(graphs);
    }

    /**
     * Creates one graph from relative package names.
     *
     * @param module module artifact id
     * @param enforced whether direct edges are enforced
     * @param nodes relative nodes in stable order
     * @param edges direct relative edge map
     * @param rootArea relative packages that divide the root node and keep its edges
     * @return immutable package graph
     */
    @NotNull
    private static PackageGraph graph(@NotNull final String module, final boolean enforced,
                                      @NotNull final List<String> nodes,
                                      @NotNull final Map<String, Set<String>> edges,
                                      @NotNull final String... rootArea) {
        return new PackageGraph(module, enforced, nodes, edges, List.of(rootArea));
    }

    /**
     * Creates one relative direct-edge entry.
     *
     * @param source relative source node
     * @param targets relative target nodes
     * @return immutable map entry
     */
    @NotNull
    private static Map.Entry<String, Set<String>> edge(@NotNull final String source,
                                                       @NotNull final String... targets) {
        return Map.entry(source, Set.of(targets));
    }

    /**
     * Combines relative edge entries while retaining declaration order.
     *
     * @param entries direct edge entries
     * @return immutable relative edge map
     */
    @SafeVarargs
    @NotNull
    private static Map<String, Set<String>> edges(@NotNull final Map.Entry<String, Set<String>>... entries) {
        final Map<String, Set<String>> result = new LinkedHashMap<>();
        for (final Map.Entry<String, Set<String>> entry : entries) {
            result.put(entry.getKey(), entry.getValue());
        }
        return Map.copyOf(result);
    }

    /**
     * Defines package nodes and direct dependency targets for one module.
     *
     * <p>Instances are immutable and thread-safe. Cycles are permitted because the facade's API packages form one
     * conceptual node even though they are represented separately for import checking.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class PackageGraph {

        /**
         * Module artifact id.
         */
        private final String module;

        /**
         * Module root package.
         */
        private final String rootPackage;

        /**
         * Fully qualified package nodes in stable order.
         */
        private final List<String> nodes;

        /**
         * Qualified packages that divide the root node: they own no edges and follow those of the root.
         */
        private final List<String> rootArea;

        /**
         * Whether direct edges are enforced.
         */
        private final boolean edgesEnforced;

        /**
         * Fully qualified direct targets by exact node.
         */
        private final Map<String, Set<String>> targets;

        /**
         * Qualifies relative package nodes and edges for one module.
         *
         * @param module module artifact id
         * @param edgesEnforced whether direct edges are enforced
         * @param relativeNodes relative nodes in stable order
         * @param relativeTargets direct relative targets by source node
         * @param relativeRootArea relative packages that divide the root node
         * @throws NullPointerException if any argument or collection element is {@code null}
         * @throws IllegalArgumentException if the module is unknown or has no source package
         */
        private PackageGraph(@NotNull final String module, final boolean edgesEnforced,
                             @NotNull final List<String> relativeNodes,
                             @NotNull final Map<String, Set<String>> relativeTargets,
                             @NotNull final List<String> relativeRootArea) {
            this.module = Objects.requireNonNull(module, "module");
            final ModuleMap.ModuleSpec specification = ModuleMap.find(module);
            if (specification == null || specification.rootPackage() == null) {
                throw new IllegalArgumentException("module has no source package: " + module);
            }
            this.rootPackage = specification.rootPackage();
            final List<String> qualifiedNodes = new ArrayList<>();
            for (final String relative : relativeNodes) {
                qualifiedNodes.add(this.qualify(relative));
            }
            this.nodes = List.copyOf(qualifiedNodes);
            final List<String> qualifiedArea = new ArrayList<>();
            for (final String relative : relativeRootArea) {
                qualifiedArea.add(this.qualify(relative));
            }
            this.rootArea = List.copyOf(qualifiedArea);
            this.edgesEnforced = edgesEnforced;
            final Map<String, Set<String>> qualifiedTargets = new LinkedHashMap<>();
            for (final String node : this.nodes) {
                qualifiedTargets.put(node, Set.of());
            }
            for (final Map.Entry<String, Set<String>> entry : relativeTargets.entrySet()) {
                final String source = this.qualify(entry.getKey());
                final Set<String> targetsForSource = new LinkedHashSet<>();
                for (final String target : entry.getValue()) {
                    targetsForSource.add(this.qualify(target));
                }
                qualifiedTargets.put(source, Set.copyOf(targetsForSource));
            }
            this.targets = Map.copyOf(qualifiedTargets);
        }

        /**
         * Returns the module artifact id.
         *
         * @return full artifact id
         */
        @NotNull
        public String module() {
            return this.module;
        }

        /**
         * Returns the module root package.
         *
         * @return fully qualified root package
         */
        @NotNull
        public String rootPackage() {
            return this.rootPackage;
        }

        /**
         * Returns package nodes in stable table order, with the root first.
         *
         * @return immutable fully qualified node list
         */
        @NotNull
        public @Unmodifiable List<String> nodes() {
            return this.nodes;
        }

        /**
         * Reports whether direct package edges are enforced for the module.
         *
         * @return {@code true} when callers must consult {@link #allowedTargets(String)}
         */
        public boolean edgesEnforced() {
            return this.edgesEnforced;
        }

        /**
         * Finds the graph node owning a package.
         *
         * <p>The longest non-root node owns every descendant. The root owns only itself and its unnamed
         * {@code internal} descendants.
         *
         * @param packageName package to classify
         * @return fully qualified owning node, or {@code null} when the package is not mapped
         * @throws NullPointerException if {@code packageName} is {@code null}
         */
        @Nullable
        @Contract(pure = true)
        public String nodeOf(@NotNull final String packageName) {
            Objects.requireNonNull(packageName, "packageName");
            String best = null;
            for (final String node : this.nodes) {
                if (!node.equals(this.rootPackage) && JavaNames.isWithin(packageName, node)
                        && (best == null || node.length() > best.length())) {
                    best = node;
                }
            }
            for (final String area : this.rootArea) {
                if (JavaNames.isWithin(packageName, area) && (best == null || area.length() > best.length())) {
                    return this.rootPackage;
                }
            }
            if (best != null) {
                return best;
            }
            if (packageName.equals(this.rootPackage)
                    || packageName.equals(this.rootPackage + ".internal")
                    || packageName.startsWith(this.rootPackage + ".internal.")) {
                return this.rootPackage;
            }
            return null;
        }

        /**
         * Returns direct cross-node targets allowed for one exact node.
         *
         * <p>The source node itself is intentionally absent; callers permit same-node references separately. A graph
         * whose edges are not enforced returns an empty set for every node.
         *
         * @param node exact fully qualified package node
         * @return immutable direct target set
         * @throws NullPointerException if {@code node} is {@code null}
         * @throws IllegalArgumentException if {@code node} is not in the graph
         */
        @NotNull
        public @Unmodifiable Set<String> allowedTargets(@NotNull final String node) {
            Objects.requireNonNull(node, "node");
            final Set<String> result = this.targets.get(node);
            if (result == null) {
                throw new IllegalArgumentException("not a package node of " + this.module + ": " + node);
            }
            return result;
        }

        /**
         * Qualifies one relative package node.
         *
         * @param relative relative package name, or {@code .} for the root
         * @return fully qualified package node
         */
        @NotNull
        private String qualify(@NotNull final String relative) {
            Objects.requireNonNull(relative, "relative");
            return ".".equals(relative) ? this.rootPackage : this.rootPackage + "." + relative;
        }
    }
}
