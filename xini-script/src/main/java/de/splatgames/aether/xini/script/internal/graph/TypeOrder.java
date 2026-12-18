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
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.internal.effect.Components;
import de.splatgames.aether.xini.script.internal.key.KeyChecks;
import de.splatgames.aether.xini.script.internal.key.KeyFactsBuilder;
import de.splatgames.aether.xini.script.internal.key.KeyQueries;
import de.splatgames.aether.xini.script.internal.key.KeyTable;
import de.splatgames.aether.xini.script.internal.key.ReadCollector;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ReadSite;
import de.splatgames.aether.xini.script.type.KeyFacts;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Orders the computed values without a declared type by what their types depend on.
 *
 * <p>A value on level 0 reads no other such value. A value on level {@code n} reads one on level {@code n - 1} and none
 * above. Values that need themselves are on no level, and neither are the ones from level {@link #MAX_DEPTH} on.
 *
 * <p>The order holds no position and no type, so it stays equal while a script changes without reading other keys.
 *
 * @param depths level of each value
 * @param levels the values of each level in file order
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record TypeOrder(@NotNull @Unmodifiable Map<KeyDefinition, Integer> depths,
                 @NotNull @Unmodifiable List<List<KeyDefinition>> levels) {

    /**
     * Longest chain of values whose types depend on each other.
     */
    static final int MAX_DEPTH = 256;
    /**
     * Number of levels whose types are found by one nested demand.
     */
    public static final int LAYER = 8;

    /**
     * Copies the collections.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TypeOrder {
        depths = Map.copyOf(depths);
        levels = levels.stream().map(List::copyOf).toList();
    }

    /**
     * Returns the level of a value.
     *
     * @param definition the value
     * @return the level, or {@code -1} if its type cannot be found
     */
    public int depth(@NotNull final KeyDefinition definition) {
        return this.depths.getOrDefault(definition, -1);
    }

    /**
     * Orders the values of a load and reports a chain that is too long.
     *
     * @param context active query context
     * @param load the load
     * @return the order
     */
    @NotNull
    public static TypeOrder build(@NotNull final QueryContext context, @NotNull final LoadKey load) {
        final Budget budget = KeyChecks.budget(context);
        final Map<KeyDefinition, Integer> index = new HashMap<>();
        final List<KeyDefinition> nodes = new ArrayList<>();
        for (final KeyTable.FileKeys file : context.get(KeyQueries.KEY_TABLE, load).files()) {
            for (final KeyTable.Item item : file.items()) {
                budget.step();
                final KeyDefinition definition = new KeyDefinition(new FileKey(load, file.file()), item.path());
                if (item.kind() != KeyTable.Kind.COMPUTED || index.containsKey(definition)) {
                    continue;
                }
                final KeyFacts outline = context.get(KeyQueries.KEY_OUTLINE, definition);
                if (outline.form() == KeyFacts.Form.COMPUTED && !outline.declared() && outline.runs()) {
                    index.put(definition, nodes.size());
                    nodes.add(definition);
                }
            }
        }
        final KeyFactsBuilder.Winners winners = new KeyFactsBuilder.Winners(context, load);
        final int[][] edges = new int[nodes.size()][];
        for (int node = 0; node < edges.length; node++) {
            edges[node] = context.get(XiniScriptQueries.KEY_READS, nodes.get(node)).sites().stream()
                    .map(ReadSite::target).filter(ConfigurationTarget.Key.class::isInstance)
                    .map(target -> index.get(winners.definitionOf((ConfigurationTarget.Key) target)))
                    .filter(Objects::nonNull).mapToInt(Integer::intValue).distinct().toArray();
            budget.step();
        }
        return order(context, nodes, edges, budget);
    }

    /**
     * Numbers the levels of a graph and reports the first value on the level behind the last one.
     *
     * @param context active query context
     * @param nodes the values
     * @param edges what each value reads, as indexes into {@code nodes}
     * @param budget budget stepped for every node
     * @return the order
     */
    @NotNull
    private static TypeOrder order(@NotNull final QueryContext context, @NotNull final List<KeyDefinition> nodes,
                                   @NotNull final int[][] edges, @NotNull final Budget budget) {
        final Components components = Components.find(edges, budget);
        final int[] members = new int[nodes.size()];
        for (int node = 0; node < members.length; node++) {
            if (components.sizes()[components.of()[node]] == 1) {
                members[components.of()[node]] = node;
            }
        }
        final int[] depths = new int[nodes.size()];
        for (int group = 0; group < components.sizes().length; group++) {
            final int node = members[group];
            if (components.sizes()[group] > 1 || components.isCyclic(node, edges)) {
                continue;
            }
            budget.step();
            int depth = 0;
            for (final int target : edges[node]) {
                depth = Math.max(depth, depths[target]);
            }
            // zero marks a value in a ring, which does not raise the level of its readers
            depths[node] = Math.min(depth, MAX_DEPTH + 1) + 1;
        }
        final Map<KeyDefinition, Integer> known = new HashMap<>();
        final List<List<KeyDefinition>> levels = new ArrayList<>();
        final List<KeyDefinition> excess = new ArrayList<>();
        for (int node = 0; node < depths.length; node++) {
            if (depths[node] == MAX_DEPTH + 1) {
                excess.add(nodes.get(node));
            }
            if (depths[node] == 0 || depths[node] > MAX_DEPTH) {
                continue;
            }
            known.put(nodes.get(node), depths[node] - 1);
            while (levels.size() < depths[node]) {
                levels.add(new ArrayList<>());
            }
            levels.get(depths[node] - 1).add(nodes.get(node));
        }
        report(context, excess);
        return new TypeOrder(known, levels);
    }

    /**
     * Reports that a chain is too long, once for the load.
     *
     * <p>The report stands at the first value behind the last level. A note names the others on that level, which have
     * no type for the same reason, in the order of the text.
     *
     * @param context active query context
     * @param excess the values right behind the last level, file by file
     */
    private static void report(@NotNull final QueryContext context, @NotNull final List<KeyDefinition> excess) {
        final Map<FileKey, Integer> ranks = new HashMap<>();
        final Map<KeyDefinition, Span> places = new HashMap<>();
        for (final KeyDefinition definition : excess) {
            ranks.putIfAbsent(definition.file(), ranks.size());
            final SyntaxNode node = context.get(KeyQueries.KEY_SCRIPT, definition).node();
            if (node != null) {
                places.put(definition, node.span());
            }
        }
        final List<KeyDefinition> ordered = excess.stream().filter(places::containsKey)
                .sorted(Comparator.comparingInt((KeyDefinition definition) -> ranks.get(definition.file()))
                        .thenComparingInt(definition -> places.get(definition).start())).toList();
        if (ordered.isEmpty()) {
            return;
        }
        Diagnostic.Builder builder = Diagnostic.builder(XiniSyntaxCodes.LIMIT_EXCEEDED,
                        XiniSyntaxCodes.LIMIT_EXCEEDED.message(Arg.code("file", "script"),
                                Arg.number("max", MAX_DEPTH),
                                Arg.text("unit", "computed values in a row without a declared type")))
                .primary(places.get(ordered.getFirst()), null).help("declare the type of this key");
        if (ordered.size() > 1) {
            builder = builder.note("this also applies to " + DependencyGraph.names(ordered.stream().skip(1)
                    .map(definition -> ReadCollector.shown(definition.path().segments())).toList()));
        }
        context.diagnostics().emit(builder.build());
    }

    /**
     * Demands the types of one layer of levels after the layer below it.
     *
     * @param context active query context
     * @param layer the layer
     * @return {@link Boolean#TRUE}, so that a changed type reaches no reader through the layer
     */
    @NotNull
    public static Boolean demand(@NotNull final QueryContext context, @NotNull final Layer layer) {
        if (layer.number() > 0) {
            context.get(KeyQueries.TYPE_LAYER, new Layer(layer.load(), layer.number() - 1));
        }
        final List<List<KeyDefinition>> levels = context.get(KeyQueries.KEY_ORDER, layer.load()).levels();
        final int start = layer.number() * LAYER;
        for (int level = start; level < Math.min(start + LAYER, levels.size()); level++) {
            for (final KeyDefinition definition : levels.get(level)) {
                context.checkCancelled();
                context.get(XiniScriptQueries.KEY_FACTS, definition);
            }
        }
        return Boolean.TRUE;
    }

    /**
     * Names {@link #LAYER} consecutive levels of a load.
     *
     * @param load the load
     * @param number number of the layer, from 0
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Layer(@NotNull LoadKey load, int number) {

        /**
         * Validates the load.
         *
         * @throws NullPointerException if {@code load} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Layer {
            Objects.requireNonNull(load, "load");
        }
    }
}
