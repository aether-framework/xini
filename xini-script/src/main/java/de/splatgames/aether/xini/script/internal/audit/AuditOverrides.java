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

package de.splatgames.aether.xini.script.internal.audit;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.LineColumn;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.DeclarationChain;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.audit.AuditedOverride;
import de.splatgames.aether.xini.script.internal.item.SectionItems;
import de.splatgames.aether.xini.script.internal.key.KeyQueries;
import de.splatgames.aether.xini.script.internal.key.KeyTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Lists where a file of a load replaces a definition of another file.
 *
 * <p>Only paths that public definitions of two or more files share are examined. Their definitions are taken in rank
 * order - values and computed values from the declaration chain of the model, functions from the items of each
 * section - and every definition in a file other than that of the last accepted definition gives one edge from that
 * definition. A definition that the model refuses gives an edge marked refused and leaves the last accepted one in
 * place; a second definition in the same file gives no edge. Local definitions replace nothing, and checks are no
 * values and are not examined. A function is never refused: no rule of the model applies to it.
 *
 * <p>The paths are examined in slices of {@link AuditFacts#SLICE}, each one execution of its own, because every path
 * demands its declaration chain and two files may share a million paths, more dependencies than one execution may
 * record.
 *
 * <h2>Thread safety</h2>
 * The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AuditOverrides {

    /**
     * Orders the definitions of one path by the rank of their file, then by position.
     */
    @NotNull
    private static final Comparator<Definition> ORDER = Comparator.comparingInt(Definition::rank)
            .thenComparingInt(Definition::offset);

    /**
     * Prevents construction of the static helper.
     */
    private AuditOverrides() {
        throw new AssertionError("no instances");
    }

    /**
     * Lists the overrides of a load.
     *
     * @param context active query context
     * @param key the load
     * @param table its key table
     * @return the edges by path, then by the rank of the overriding file
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static List<AuditedOverride> collect(@NotNull final QueryContext context, @NotNull final LoadKey key,
                                         @NotNull final KeyTable table) {
        final Cancellation cancellation = context.cancellation();
        final Map<XiniPath, Shared> shared = new TreeMap<>();
        int count = 0;
        for (int rank = 0; rank < table.files().size(); rank++) {
            for (final KeyTable.Item item : table.files().get(rank).items()) {
                AuditBuilder.poll(cancellation, count++);
                if (!item.local() && item.kind() != KeyTable.Kind.CHECK) {
                    shared.computeIfAbsent(item.path(), _ -> new Shared()).add(rank, item.kind().isFunction());
                }
            }
        }
        final List<Share> shares = new ArrayList<>();
        for (final Map.Entry<XiniPath, Shared> entry : shared.entrySet()) {
            AuditBuilder.poll(cancellation, count++);
            final Shared found = entry.getValue();
            if (found.files >= 2) {
                shares.add(new Share(entry.getKey(), found.values, found.functions));
            }
        }
        final List<AuditedOverride> edges = new ArrayList<>();
        for (int start = 0; start < shares.size(); start += AuditFacts.SLICE) {
            cancellation.checkCancelled();
            edges.addAll(context.get(AuditQueries.AUDIT_OVERRIDES, new Slice(key, shares.subList(start,
                    Math.min(shares.size(), start + AuditFacts.SLICE)))));
        }
        return edges;
    }

    /**
     * Lists the overrides of one slice of the shared paths.
     *
     * @param context active query context
     * @param slice the load and the paths
     * @return the edges by path, then by the rank of the overriding file
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static @Unmodifiable List<AuditedOverride> slice(@NotNull final QueryContext context,
                                                     @NotNull final Slice slice) {
        final LoadKey key = slice.load();
        final KeyTable table = context.get(KeyQueries.KEY_TABLE, key);
        final Files files = new Files(context, key, context.get(XiniModelQueries.SOURCE_GRAPH, key), table);
        final Cancellation cancellation = context.cancellation();
        final List<AuditedOverride> edges = new ArrayList<>();
        int count = 0;
        for (final Share share : slice.shares()) {
            AuditBuilder.poll(cancellation, count++);
            edges(share.path(), definitions(context, key, table, files, share), files, edges);
        }
        return List.copyOf(edges);
    }

    /**
     * Gathers the public definitions of one path in rank order.
     *
     * @param context active query context
     * @param key the load
     * @param table the key table
     * @param files the files of the load
     * @param share the path and which files define it
     * @return the definitions
     */
    @NotNull
    private static List<Definition> definitions(@NotNull final QueryContext context, @NotNull final LoadKey key,
                                                @NotNull final KeyTable table, @NotNull final Files files,
                                                @NotNull final Share share) {
        final XiniPath path = share.path();
        final List<Definition> definitions = new ArrayList<>();
        if (share.values()) {
            final DeclarationChain chain = context.get(XiniModelQueries.DECLARATION_CHAIN, new KeyRef(key, path));
            for (final Declaration declaration : chain.occurrences()) {
                final int rank = table.rank(declaration.resource());
                if (rank >= 0 && !declaration.effectiveModifiers().contains(XiniModifier.LOCAL)) {
                    definitions.add(new Definition(rank, declaration.keySpan().start(),
                            declaration.value() instanceof XiniValue.Script, chain.isRefused(declaration)));
                }
            }
        }
        for (final int rank : share.functions()) {
            for (final int start : files.functions(rank, path)) {
                definitions.add(new Definition(rank, start, true, false));
            }
        }
        definitions.sort(ORDER);
        return definitions;
    }

    /**
     * Adds the edges between the definitions of one path.
     *
     * @param path the path
     * @param definitions its definitions in rank order
     * @param files the files of the load
     * @param edges receives the edges
     */
    private static void edges(@NotNull final XiniPath path, @NotNull final List<Definition> definitions,
                              @NotNull final Files files, @NotNull final List<AuditedOverride> edges) {
        Definition accepted = null;
        for (final Definition definition : definitions) {
            if (accepted != null && accepted.rank() != definition.rank()) {
                final LineColumn before = files.position(accepted);
                final LineColumn position = files.position(definition);
                edges.add(new AuditedOverride(path, files.resource(accepted.rank()), before.line() + 1,
                        files.resource(definition.rank()), definition.offset(), position.line() + 1,
                        position.column() + 1, files.mode(definition.rank()), definition.script(),
                        definition.refused()));
            }
            if (!definition.refused()) {
                accepted = definition;
            }
        }
    }

    /**
     * Records which files publish a definition of one path.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Shared {
        /**
         * Ranks of the files that define the path as a function, ascending.
         */
        @NotNull
        private final List<Integer> functions = new ArrayList<>(2);
        /**
         * Number of files that define the path.
         */
        private int files;
        /**
         * Whether some file defines the path as a value or a computed value.
         */
        private boolean values;

        /**
         * Adds the definition of one file.
         *
         * @param rank rank of the file
         * @param function whether the definition is a function
         */
        void add(final int rank, final boolean function) {
            this.files++;
            if (function) {
                this.functions.add(rank);
            } else {
                this.values = true;
            }
        }
    }

    /**
     * Describes one path that two or more files define publicly.
     *
     * @param path the path
     * @param values whether some file defines it as a value or a computed value
     * @param functions ranks of the files that define it as a function, ascending
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Share(@NotNull XiniPath path, boolean values, @NotNull List<Integer> functions) {

        /**
         * Copies the ranks.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Share {
            Objects.requireNonNull(path, "path");
            functions = List.copyOf(functions);
        }
    }

    /**
     * Identifies one slice of the shared paths of a load.
     *
     * @param load the load
     * @param shares one to {@link AuditFacts#SLICE} paths in path order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Slice(@NotNull LoadKey load, @NotNull List<Share> shares) {

        /**
         * Copies the paths and checks their number.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         * @throws IllegalArgumentException if there are no paths or more than a slice holds
         */
        @SuppressWarnings("RequireJavadocComplete")
        Slice {
            Objects.requireNonNull(load, "load");
            shares = List.copyOf(shares);
            if (shares.isEmpty() || shares.size() > AuditFacts.SLICE) {
                throw new IllegalArgumentException("a slice holds one to " + AuditFacts.SLICE + " paths");
            }
        }
    }

    /**
     * Couples one definition with its file and what the edge needs of it.
     *
     * @param rank rank of the file in the key table
     * @param offset start of the key path or of the function
     * @param script whether the value is a script or a function
     * @param refused whether the model refuses the definition
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Definition(int rank, int offset, boolean script, boolean refused) {
    }

    /**
     * Gives the documents, modes and functions of the files by their rank, each read once.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Files {
        /**
         * Active query context.
         */
        @NotNull
        private final QueryContext context;
        /**
         * The load.
         */
        @NotNull
        private final LoadKey key;
        /**
         * The source graph.
         */
        @NotNull
        private final XiniSourceGraph graph;
        /**
         * The key table.
         */
        @NotNull
        private final KeyTable table;
        /**
         * Effective modes by rank, read on first use.
         */
        @NotNull
        private final Map<Integer, ScriptMode> modes = new HashMap<>();
        /**
         * Starts of the public active functions of a file by path, by rank, read on first use.
         */
        @NotNull
        private final Map<Integer, Map<XiniPath, List<Integer>>> functions = new HashMap<>();

        /**
         * Creates the view of one load.
         *
         * @param context active query context
         * @param key the load
         * @param graph the source graph
         * @param table the key table
         */
        Files(@NotNull final QueryContext context, @NotNull final LoadKey key, @NotNull final XiniSourceGraph graph,
              @NotNull final KeyTable table) {
            this.context = context;
            this.key = key;
            this.graph = graph;
            this.table = table;
        }

        /**
         * Returns the file of a rank.
         *
         * @param rank the rank
         * @return the file
         */
        @NotNull
        ResourceId resource(final int rank) {
            return this.table.files().get(rank).file();
        }

        /**
         * Returns the effective script mode of the file of a rank.
         *
         * @param rank the rank
         * @return the mode
         */
        @NotNull
        ScriptMode mode(final int rank) {
            return this.modes.computeIfAbsent(rank, _ -> this.context.get(XiniModelQueries.SCRIPT_MODE,
                    new FileKey(this.key, this.resource(rank))).effective());
        }

        /**
         * Returns the starts of the public active functions of one path in the file of a rank.
         *
         * @param rank the rank
         * @param path the path
         * @return the starts in source order
         */
        @NotNull
        List<Integer> functions(final int rank, @NotNull final XiniPath path) {
            return this.functions.computeIfAbsent(rank, _ -> {
                final Map<XiniPath, List<Integer>> starts = new HashMap<>();
                for (final SectionItems.Item item : this.context.get(KeyQueries.SECTION_ITEMS,
                        new FileKey(this.key, this.resource(rank))).items()) {
                    if (item.active() && !item.local() && item.kind().isFunction()) {
                        starts.computeIfAbsent(item.path(), _ -> new ArrayList<>(1)).add(item.start());
                    }
                }
                return starts;
            }).getOrDefault(path, List.of());
        }

        /**
         * Converts the start of a definition into a position in its file.
         *
         * @param definition the definition
         * @return the zero-based position
         */
        @NotNull
        LineColumn position(@NotNull final Definition definition) {
            final XiniDocument document = Objects.requireNonNull(this.graph.find(this.resource(definition.rank())),
                    "document of a ranked file");
            return AuditBuilder.position(document, definition.offset());
        }
    }
}
