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

package de.splatgames.aether.xini.script.internal.graph;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.KeyDependencies;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.script.internal.access.ScriptAccess;
import de.splatgames.aether.xini.script.internal.effect.Components;
import de.splatgames.aether.xini.script.internal.effect.EffectNodes;
import de.splatgames.aether.xini.script.internal.graph.GraphNodes.Role;
import de.splatgames.aether.xini.script.internal.key.KeyChecks;
import de.splatgames.aether.xini.script.internal.key.KeyQueries;
import de.splatgames.aether.xini.script.internal.key.KeyTable;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Connects the scripts of a load with everything they name and reports the rings.
 *
 * <p>Nodes are the scripts of sections, the items of {@code script} blocks, and the data keys that one of them reads.
 * An edge leads from a body to what its text names. A ring is an error when a value or a constant is part of it,
 * because those are computed once; functions alone may call each other.
 *
 * <p>The graph is walked with stacks and queues on the heap, in time linear in its size.
 *
 * <h2>Thread safety</h2>
 * An instance serves one load on one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DependencyGraph {

    /**
     * Most steps of a ring that one diagnostic shows.
     */
    public static final int MAX_LABELS = 16;
    /**
     * Most further values that a note names.
     */
    private static final int MAX_NAMES = 5;

    /**
     * Active query context.
     */
    @NotNull private final QueryContext context;
    /**
     * The load.
     */
    @NotNull private final LoadKey load;
    /**
     * Known paths and ranks of the files.
     */
    @NotNull private final KeyTable table;
    /**
     * Budget stepped for every node and edge.
     */
    @NotNull private final Budget budget;
    /**
     * Nodes of keys.
     */
    @NotNull private final Map<KeyDefinition, Node> keys = new LinkedHashMap<>();
    /**
     * Nodes of items.
     */
    @NotNull private final Map<ItemRef, Node> items = new LinkedHashMap<>();

    /**
     * Stores the surroundings.
     *
     * @param context active query context
     * @param load the load
     */
    private DependencyGraph(@NotNull final QueryContext context, @NotNull final LoadKey load) {
        this.context = context;
        this.load = load;
        this.table = context.get(KeyQueries.KEY_TABLE, load);
        this.budget = KeyChecks.budget(context);
    }

    /**
     * Connects the scripts of a load and reports each group of values that need each other once.
     *
     * @param context active query context
     * @param load the load
     * @return the dependencies
     */
    @NotNull
    public static KeyDependencies build(@NotNull final QueryContext context, @NotNull final LoadKey load) {
        final DependencyGraph graph = new DependencyGraph(context, load);
        final GraphNodes listed = context.get(KeyQueries.GRAPH_NODES, load);
        final List<Node> created = new ArrayList<>(listed.nodes().size());
        for (final GraphNodes.Node node : listed.nodes()) {
            graph.budget.step();
            final Node added = new Node(node.definition(), node.role(), node.rank(), node.offset(), node.name());
            created.add(added);
            if (node.definition() != null) {
                graph.keys.putIfAbsent(node.definition(), added);
            } else {
                graph.items.putIfAbsent(node.item(), added);
            }
        }
        for (int slice = 0; slice < listed.slices(); slice++) {
            final GraphNodes.Slice found = context.get(KeyQueries.GRAPH_SLICE,
                    new EffectNodes.SliceKey(load, slice));
            for (int index = 0; index < found.entries().size(); index++) {
                final Node node = created.get(slice * EffectNodes.SLICE + index);
                final GraphNodes.Entry entry = found.entries().get(index);
                if (node.definition != null) {
                    node.offset = entry.offset();
                }
                for (final GraphNodes.Edge edge : entry.edges()) {
                    graph.budget.step();
                    final Node target = edge.key() != null ? graph.key(edge.key(), edge.offset())
                            : graph.items.get(edge.item());
                    if (target != null) {
                        node.needs(target, edge.span());
                    }
                }
            }
        }
        return graph.finish();
    }

    /**
     * Finds the node of a key, or adds one for data.
     *
     * @param definition the key
     * @param offset start of its last line
     * @return the node
     */
    @NotNull
    private Node key(@NotNull final KeyDefinition definition, final int offset) {
        final Node known = this.keys.get(definition);
        if (known != null) {
            return known;
        }
        final Node added = new Node(definition, Role.VALUE, this.table.rank(definition.file().resource()), offset,
                "");
        this.keys.put(definition, added);
        return added;
    }

    /**
     * Numbers the nodes in the order of the text, looks for rings and builds the result.
     *
     * @return the dependencies
     */
    @NotNull
    private KeyDependencies finish() {
        final List<Node> nodes = new ArrayList<>(this.keys.values());
        nodes.addAll(this.items.values());
        nodes.sort(Comparator.comparingInt((Node node) -> node.rank).thenComparingInt(node -> node.offset));
        for (int index = 0; index < nodes.size(); index++) {
            nodes.get(index).number = index;
        }
        final int[][] edges = new int[nodes.size()][];
        final List<KeyDefinition> definitions = new ArrayList<>();
        final BitSet values = new BitSet();
        for (final Node node : nodes) {
            this.budget.step();
            edges[node.number] = node.targets.keySet().stream().mapToInt(target -> target.number).sorted().toArray();
            definitions.add(node.definition);
            values.set(node.number, node.role == Role.VALUE);
        }
        final Components components = Components.find(edges, this.budget);
        final Map<Integer, List<Node>> groups = new HashMap<>();
        for (final Node node : nodes) {
            if (components.sizes()[components.of()[node.number]] > 1) {
                groups.computeIfAbsent(components.of()[node.number], ignored -> new ArrayList<>()).add(node);
            }
        }
        final int[] origins = new int[edges.length];
        Arrays.fill(origins, -1);
        final BitSet reported = new BitSet();
        for (final Node node : nodes) {
            final int group = components.of()[node.number];
            if (node.role != Role.CODE && !reported.get(group) && components.isCyclic(node.number, edges)) {
                reported.set(group);
                final List<Node> ring = this.ring(node, nodes, edges, components, origins);
                final Set<Node> shown = new HashSet<>(ring);
                this.report(ring, groups.getOrDefault(group, List.of()).stream()
                        .filter(member -> !shown.contains(member)).map(member -> member.name).toList());
            }
        }
        final BitSet cyclic = new BitSet();
        for (int number = 0; number < edges.length; number++) {
            cyclic.set(number, reported.get(components.of()[number]));
        }
        return ScriptAccess.dependencies(definitions, values, edges, cyclic);
    }

    /**
     * Finds the shortest ring through a node.
     *
     * @param start a node that can reach itself
     * @param nodes all nodes by number
     * @param edges targets of each node, ascending
     * @param components groups of the graph
     * @param origins the node that each node was reached from, or -1; filled for the group of {@code start}, which no
     *         other ring enters, so one array serves all groups
     * @return the nodes of the ring from {@code start} on
     */
    @NotNull
    private List<Node> ring(@NotNull final Node start, @NotNull final List<Node> nodes,
                            @NotNull final int[][] edges, @NotNull final Components components,
                            @NotNull final int[] origins) {
        final int group = components.of()[start.number];
        final ArrayDeque<Integer> open = new ArrayDeque<>();
        open.add(start.number);
        while (origins[start.number] < 0) {
            this.budget.step();
            final int current = open.remove();
            for (final int target : edges[current]) {
                if (components.of()[target] == group && origins[target] < 0) {
                    origins[target] = current;
                    open.add(target);
                }
            }
        }
        final List<Node> ring = new ArrayList<>();
        int current = origins[start.number];
        while (current != start.number) {
            ring.add(nodes.get(current));
            current = origins[current];
        }
        ring.add(start);
        return ring.reversed();
    }

    /**
     * Reports a ring at its first step.
     *
     * @param ring the nodes, each needing the next one and the last one the first
     * @param others names of what also needs itself through a part of the ring, in the order of the text
     */
    private void report(@NotNull final List<Node> ring, @NotNull final List<String> others) {
        final int shown = Math.min(ring.size(), MAX_LABELS);
        final StringBuilder chain = new StringBuilder();
        for (int index = 0; index < shown; index++) {
            chain.append('`').append(ring.get(index).name).append("` -> ");
        }
        chain.append(shown < ring.size() ? "... -> " : "").append('`').append(ring.getFirst().name).append('`');
        Diagnostic.Builder builder = Diagnostic.builder(XiniScriptCodes.VALUE_CYCLE,
                XiniScriptCodes.VALUE_CYCLE.message(Arg.code("name", ring.getFirst().name),
                        Arg.text("chain", chain.toString())));
        for (int index = 0; index < shown; index++) {
            final Node node = ring.get(index);
            final Node target = ring.get((index + 1) % ring.size());
            final String label = "`" + node.name + "` needs `" + target.name + "`";
            final Span span = node.targets.get(target);
            builder = index == 0 ? builder.primary(span, label) : builder.secondary(span, label);
        }
        if (shown < ring.size()) {
            builder = builder.note("and " + (ring.size() - shown) + " more");
        }
        if (!others.isEmpty()) {
            builder = builder.note("also in a cycle with these: " + names(others));
        }
        this.context.diagnostics().emit(builder.build());
    }

    /**
     * Lists names for a note.
     *
     * @param names the names, at least one
     * @return the first {@link #MAX_NAMES} names in code style and the number of the others
     */
    @NotNull
    public static String names(@NotNull final List<String> names) {
        final String listed = names.stream().limit(MAX_NAMES).map(name -> "`" + name + "`")
                .collect(Collectors.joining(", "));
        return names.size() > MAX_NAMES ? listed + " and " + (names.size() - MAX_NAMES) + " more" : listed;
    }

    /**
     * Holds one script, item or key while the graph grows.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Node {
        /**
         * The definition, or {@code null} for an item.
         */
        @Nullable private final KeyDefinition definition;
        /**
         * Part in a ring.
         */
        @NotNull private final Role role;
        /**
         * Rank of the file.
         */
        private final int rank;
        /**
         * Place in the file.
         */
        private int offset;
        /**
         * Name in messages.
         */
        @NotNull private final String name;
        /**
         * What the body names, with the first place where it does.
         */
        @NotNull private final Map<Node, Span> targets = new HashMap<>();
        /**
         * Number in the finished graph.
         */
        private int number;

        /**
         * Stores a node without edges.
         *
         * @param definition the definition, or {@code null} for an item
         * @param role part in a ring
         * @param rank rank of the file
         * @param offset place in the file
         * @param name name in messages
         */
        private Node(@Nullable final KeyDefinition definition, @NotNull final Role role, final int rank,
                     final int offset, @NotNull final String name) {
            this.definition = definition;
            this.role = role;
            this.rank = rank;
            this.offset = offset;
            this.name = name;
        }

        /**
         * Adds an edge.
         *
         * @param target what the body names
         * @param span where it does
         */
        private void needs(@NotNull final Node target, @NotNull final Span span) {
            this.targets.merge(target, span, (first, second) -> second.start() < first.start() ? second : first);
        }
    }
}
