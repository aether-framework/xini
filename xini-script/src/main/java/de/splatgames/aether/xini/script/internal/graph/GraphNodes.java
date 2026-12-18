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
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.internal.effect.EffectNodes;
import de.splatgames.aether.xini.script.internal.key.KeyChecks;
import de.splatgames.aether.xini.script.internal.key.KeyFactsBuilder;
import de.splatgames.aether.xini.script.internal.key.KeyQueries;
import de.splatgames.aether.xini.script.internal.key.KeyTable;
import de.splatgames.aether.xini.script.internal.key.ReadCollector;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ReadSite;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Lists the scripts that the dependency graph of a load is made of, and finds what each slice of them names.
 *
 * <p>A query execution may record a bounded number of dependencies, and a load may hold a million keys. So the graph
 * never demands one query per script itself: the list is built from the tables of the files, and the edges are read
 * one slice of {@link EffectNodes#SLICE} scripts at a time. The list holds the scripts of sections first, in the order
 * of the files and of the table, then the functions, constants and methods of the {@code script} blocks of each file.
 *
 * @param nodes the scripts
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record GraphNodes(@NotNull List<Node> nodes) {

    /**
     * Copies the list.
     *
     * @throws NullPointerException if the list or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public GraphNodes {
        nodes = List.copyOf(nodes);
    }

    /**
     * Lists the scripts of a load.
     *
     * @param context active query context
     * @param load the load
     * @return the scripts
     */
    @NotNull
    public static GraphNodes build(@NotNull final QueryContext context, @NotNull final LoadKey load) {
        final KeyTable table = context.get(KeyQueries.KEY_TABLE, load);
        final Budget budget = KeyChecks.budget(context);
        final List<Node> result = new ArrayList<>();
        final Set<KeyDefinition> seen = new HashSet<>();
        final Set<ItemRef> items = new HashSet<>();
        for (final KeyTable.FileKeys file : table.files()) {
            for (final KeyTable.Item item : file.items()) {
                budget.step();
                if (item.kind() == KeyTable.Kind.DATA) {
                    continue;
                }
                final KeyDefinition definition = new KeyDefinition(new FileKey(load, file.file()), item.path());
                if (seen.add(definition)) {
                    final String path = ReadCollector.shown(item.path().segments());
                    result.add(new Node(definition, null, item.kind() == KeyTable.Kind.COMPUTED
                            ? Role.VALUE : Role.CODE, table.rank(file.file()), 0,
                            item.kind().isFunction() ? path + "()" : path));
                }
            }
        }
        for (final ResourceId file : context.get(XiniScriptQueries.SCOPES, load).analysedFiles()) {
            final FileKey key = new FileKey(load, file);
            final int rank = table.rank(file);
            final ScriptItems found = context.get(XiniScriptQueries.SCRIPT_ITEMS, key);
            for (final ScriptItems.Declaration declaration : found.declarations()) {
                budget.step();
                final ItemKind kind = declaration.symbol().kind();
                if (declaration.isAccepted() && (kind == ItemKind.FN || kind == ItemKind.CONST)) {
                    final String name = declaration.symbol().name().text();
                    final ItemRef item = new ItemRef(key, name);
                    if (items.add(item)) {
                        result.add(new Node(null, item, kind == ItemKind.CONST ? Role.CONSTANT : Role.CODE, rank,
                                declaration.span().start(), kind == ItemKind.CONST ? name : name + "()"));
                    }
                }
            }
            for (final ScriptItems.ImplBlock block : found.impls()) {
                final String owner = block.typeName().text();
                final ScriptItems.Declaration type = found.find(owner, XiniNamespace.TYPE);
                if (type == null || (type.symbol().kind() != ItemKind.STRUCT
                        && type.symbol().kind() != ItemKind.ENUM)) {
                    continue;
                }
                for (final ScriptItems.Method method : block.methods()) {
                    budget.step();
                    final String name = method.name().text();
                    final ItemRef item = new ItemRef(key, owner, name);
                    if (items.add(item)) {
                        result.add(new Node(null, item, Role.CODE, rank, method.span().start(),
                                owner + "::" + name + "()"));
                    }
                }
            }
        }
        return new GraphNodes(result);
    }

    /**
     * Returns the number of slices.
     *
     * @return the number of slices that cover the list
     */
    int slices() {
        return (this.nodes.size() + EffectNodes.SLICE - 1) / EffectNodes.SLICE;
    }

    /**
     * Reads the bodies of one slice of the scripts and finds what they name.
     *
     * @param context active query context
     * @param slice the load and the number of the slice
     * @return the place and the edges of each script of the slice, in the order of the list
     */
    @NotNull
    public static Slice slice(@NotNull final QueryContext context, @NotNull final EffectNodes.SliceKey slice) {
        final List<Node> all = context.get(KeyQueries.GRAPH_NODES, slice.load()).nodes();
        final int start = Math.min(all.size(), slice.index() * EffectNodes.SLICE);
        final int end = Math.min(all.size(), start + EffectNodes.SLICE);
        final Budget budget = KeyChecks.budget(context);
        final KeyFactsBuilder.Winners winners = new KeyFactsBuilder.Winners(context, slice.load());
        final Map<KeyDefinition, Integer> offsets = new HashMap<>();
        final List<Entry> result = new ArrayList<>(end - start);
        for (final Node node : all.subList(start, end)) {
            budget.step();
            final Map<Object, Edge> edges = new LinkedHashMap<>();
            final int offset;
            final ReadSetBody body;
            final KeyDefinition definition = node.definition();
            if (definition != null) {
                final var checked = context.get(XiniScriptQueries.CHECKED_KEY, definition);
                final SyntaxNode script = context.get(KeyQueries.KEY_SCRIPT, definition).node();
                offset = script == null ? offsetOf(context, definition) : script.span().start();
                body = new ReadSetBody(checked.reads().sites(), checked.body().body());
            } else {
                final ItemRef item = Objects.requireNonNull(node.item(), "item");
                offset = node.offset();
                final HirExpr expr;
                if (node.role() == Role.CONSTANT) {
                    expr = context.get(XiniScriptQueries.CONSTANT_BODY, item).body();
                } else if (item.owner() == null) {
                    expr = context.get(XiniScriptQueries.FUNCTION_BODY, item).body();
                } else {
                    expr = context.get(XiniScriptQueries.METHOD_BODY, item).body();
                }
                body = new ReadSetBody(context.get(XiniScriptQueries.ITEM_READS, item).sites(), expr);
            }
            for (final ReadSite site : body.sites()) {
                budget.step();
                if (site.target() instanceof final ConfigurationTarget.Key key) {
                    final KeyDefinition target = winners.definitionOf(key);
                    final int targetOffset = offsets.computeIfAbsent(target,
                            ignored -> offsetOf(context, target));
                    edges.merge(target, new Edge(target, null, targetOffset, site.span()), Edge::first);
                }
            }
            for (final HirMentions.Mention mention : HirMentions.of(body.body(), budget)) {
                final FileKey file = new FileKey(slice.load(), mention.item().file());
                final String name = mention.item().name().text();
                final ItemRef target = mention.method() == null ? new ItemRef(file, name)
                        : new ItemRef(file, name, mention.method());
                edges.merge(target, new Edge(null, target, 0, mention.span()), Edge::first);
            }
            result.add(new Entry(offset, List.copyOf(edges.values())));
        }
        return new Slice(result);
    }

    /**
     * Finds where a file writes a key.
     *
     * @param context active query context
     * @param definition the key
     * @return the start of its last line, or 0 without one
     */
    private static int offsetOf(@NotNull final QueryContext context, @NotNull final KeyDefinition definition) {
        final List<Declaration> lines = context.get(XiniModelQueries.FILE_ENTRIES, definition.file())
                .find(definition.path());
        return lines.isEmpty() ? 0 : lines.getLast().span().start();
    }

    /**
     * Tells how a script takes part in a ring.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Role {
        /**
         * A key with a value, which is computed once.
         */
        VALUE,
        /**
         * A constant, which is computed once.
         */
        CONSTANT,
        /**
         * A function, a method or a check, which runs when it is called.
         */
        CODE
    }

    /**
     * Describes one script.
     *
     * @param definition the section script, or {@code null} for an item
     * @param item the item, or {@code null} for a section script
     * @param role part in a ring
     * @param rank rank of the file
     * @param offset start of an item, unused for a section script
     * @param name name in messages
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Node(@Nullable KeyDefinition definition, @Nullable ItemRef item, @NotNull Role role, int rank, int offset,
                @NotNull String name) {
    }

    /**
     * Holds what one slice found.
     *
     * @param entries the facts of each script, in the order of the list
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Slice(@NotNull List<Entry> entries) {

        /**
         * Copies the list.
         *
         * @throws NullPointerException if the list or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Slice {
            entries = List.copyOf(entries);
        }
    }

    /**
     * Holds the place and the edges of one script.
     *
     * @param offset start of the script in its file
     * @param edges what the body names, once each, with the first place where it does
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Entry(int offset, @NotNull List<Edge> edges) {
    }

    /**
     * Names one target of a body.
     *
     * @param key the key, or {@code null} for an item
     * @param item the item, or {@code null} for a key
     * @param offset start of the last line that writes the key, or 0
     * @param span the first place that names it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Edge(@Nullable KeyDefinition key, @Nullable ItemRef item, int offset, @NotNull Span span) {

        /**
         * Keeps the edge that names the target first.
         *
         * @param first an edge
         * @param second an edge to the same target
         * @return the edge with the lower start
         */
        @NotNull
        static Edge first(@NotNull final Edge first, @NotNull final Edge second) {
            return second.span.start() < first.span.start() ? second : first;
        }
    }

    /**
     * Holds the reads and the body of a script while its edges are found.
     *
     * @param sites the reads
     * @param body the typed body
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ReadSetBody(@NotNull List<ReadSite> sites, @NotNull HirExpr body) {
    }
}
