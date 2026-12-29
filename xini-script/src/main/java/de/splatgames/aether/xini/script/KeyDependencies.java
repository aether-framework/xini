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

package de.splatgames.aether.xini.script;

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.internal.access.ScriptAccess;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Tells which keys the scripts of a load need.
 *
 * <p>The answers come from the text of the scripts: a path in a branch that never runs counts, and a key that a script
 * looks up by name at run time does not; {@link de.splatgames.aether.xini.script.name.ReadSet#hasDynamicReads()} tells
 * about those. A script needs everything that the functions, methods and constants need that it names. They are
 * followed and not listed, so the lists hold keys with a value only.
 *
 * <p>Lists are in the order of the files and, within a file, of the text.
 *
 * <p>Instances are immutable and thread-safe. Two are equal when they give the same answers for the same definitions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniScriptQueries#KEY_DEPENDENCIES
 */
@ApiStatus.Experimental
public final class KeyDependencies {

    static {
        ScriptAccess.register(new Calls());
    }

    /**
     * Definition behind each node, {@code null} for an item of a {@code script} block.
     */
    @NotNull private final KeyDefinition[] definitions;
    /**
     * Nodes that are keys with a value.
     */
    @NotNull private final BitSet values;
    /**
     * Nodes that each node names, ascending.
     */
    @NotNull private final int[][] edges;
    /**
     * Nodes on a ring that contains a value or a constant.
     */
    @NotNull private final BitSet cyclic;
    /**
     * Node of each definition.
     */
    @NotNull private final Map<KeyDefinition, Integer> index = new HashMap<>();

    /**
     * Copies the graph.
     *
     * @param definitions definition behind each node, {@code null} for an item
     * @param values nodes that are keys with a value
     * @param edges nodes that each node names
     * @param cyclic nodes on a reported ring
     */
    private KeyDependencies(@NotNull final List<KeyDefinition> definitions, @NotNull final BitSet values,
                            @NotNull final int[][] edges, @NotNull final BitSet cyclic) {
        this.definitions = definitions.toArray(KeyDefinition[]::new);
        this.values = (BitSet) values.clone();
        this.edges = new int[edges.length][];
        for (int node = 0; node < edges.length; node++) {
            this.edges[node] = edges[node].clone();
            Arrays.sort(this.edges[node]);
            if (this.definitions[node] != null) {
                this.index.put(this.definitions[node], node);
            }
        }
        this.cyclic = (BitSet) cyclic.clone();
    }

    /**
     * Creates the result from a graph.
     *
     * <p>This factory is public only for the query implementation. Callers obtain an instance from
     * {@link XiniScriptQueries#KEY_DEPENDENCIES}.
     *
     * @param definitions definition behind each node in the order of the lists, {@code null} for an item
     * @param values nodes that are keys with a value
     * @param edges nodes that each node names
     * @param cyclic nodes on a reported ring
     * @return an immutable copy
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the number of definitions differs from the number of nodes in {@code edges}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @NotNull
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public static KeyDependencies create(@NotNull final List<KeyDefinition> definitions,
                                         @NotNull final BitSet values, @NotNull final int[][] edges,
                                         @NotNull final BitSet cyclic) {
        Objects.requireNonNull(definitions, "definitions");
        Objects.requireNonNull(values, "values");
        Objects.requireNonNull(edges, "edges");
        Objects.requireNonNull(cyclic, "cyclic");
        if (definitions.size() != edges.length) {
            throw new IllegalArgumentException("every node needs a definition or null");
        }
        return new KeyDependencies(definitions, values, edges, cyclic);
    }

    /**
     * Lists the keys that a script reads itself or through functions, methods and constants.
     *
     * @param definition the definition that holds the script
     * @return the keys; empty for data and for an unknown definition
     * @throws NullPointerException if {@code definition} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<KeyDefinition> direct(@NotNull final KeyDefinition definition) {
        return this.reachable(definition, false);
    }

    /**
     * Lists the keys that have to be known before a script can run to its end.
     *
     * @param definition the definition that holds the script
     * @return the keys that {@link #direct(KeyDefinition)} lists, the keys that those need, and so on; the definition
     *         itself only if it needs itself
     * @throws NullPointerException if {@code definition} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<KeyDefinition> transitive(@NotNull final KeyDefinition definition) {
        return this.reachable(definition, true);
    }

    /**
     * Reports whether a definition is part of a cycle.
     *
     * <p>A function that only calls itself is not, because only values and constants are computed once.
     *
     * @param definition the definition
     * @return {@code true} for a member of a ring that contains a computed value or a constant
     * @throws NullPointerException if {@code definition} is {@code null}
     */
    public boolean isCyclic(@NotNull final KeyDefinition definition) {
        final Integer node = this.index.get(Objects.requireNonNull(definition, "definition"));
        return node != null && this.cyclic.get(node);
    }

    /**
     * Walks the graph from one definition.
     *
     * @param definition the start
     * @param further whether the walk goes on behind a key
     * @return the keys that were met
     * @throws NullPointerException if {@code definition} is {@code null}
     */
    @NotNull
    @Unmodifiable
    private List<KeyDefinition> reachable(@NotNull final KeyDefinition definition, final boolean further) {
        final Integer start = this.index.get(Objects.requireNonNull(definition, "definition"));
        if (start == null) {
            return List.of();
        }
        final BitSet seen = new BitSet(this.edges.length);
        final int[] open = new int[this.edges.length + 1];
        int count = 0;
        open[count++] = start;
        while (count > 0) {
            for (final int target : this.edges[open[--count]]) {
                if (!seen.get(target)) {
                    seen.set(target);
                    if (further || !this.values.get(target)) {
                        open[count++] = target;
                    }
                }
            }
        }
        seen.and(this.values);
        final List<KeyDefinition> result = new ArrayList<>(seen.cardinality());
        seen.stream().forEach(node -> result.add(this.definitions[node]));
        return List.copyOf(result);
    }

    /**
     * Compares two graphs.
     *
     * @param other candidate value
     * @return {@code true} if all nodes and edges are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final KeyDependencies that
                && Arrays.equals(this.definitions, that.definitions) && this.values.equals(that.values)
                && this.cyclic.equals(that.cyclic) && Arrays.deepEquals(this.edges, that.edges));
    }

    /**
     * Returns a hash of the graph.
     *
     * @return the hash
     */
    @Override
    public int hashCode() {
        return 31 * Arrays.hashCode(this.definitions) + Arrays.deepHashCode(this.edges);
    }

    /**
     * Returns a short description without any key.
     *
     * @return the number of scripts and keys
     */
    @NotNull
    @Override
    public String toString() {
        return "KeyDependencies[" + this.edges.length + " nodes]";
    }

    /**
     * Gives the script implementation the members of this package that the public API does not show.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @SuppressWarnings("removal")
    private static final class Calls implements ScriptAccess.Calls {

        /**
         * Creates the implementation that {@link ScriptAccess} holds.
         */
        Calls() {
        }

        @Override
        @NotNull
        public KeyDependencies dependencies(@NotNull final List<KeyDefinition> definitions,
                @NotNull final BitSet values, @NotNull final int[][] edges, @NotNull final BitSet cyclic) {
            return KeyDependencies.create(definitions, values, edges, cyclic);
        }

        @Override
        @NotNull
        public ScriptEffects effects(@NotNull final Map<KeyDefinition, EffectSet> keys,
                @NotNull final Map<ItemRef, EffectSet> items, @NotNull final Set<KeyDefinition> declared,
                @NotNull final Map<KeyDefinition, List<XiniPath>> writes,
                @NotNull final Map<KeyDefinition, List<KeyDefinition>> writingCalls) {
            return ScriptEffects.create(keys, items, declared, writes, writingCalls);
        }

        @Override
        @NotNull
        public ScriptForms forms(@NotNull final List<ScriptForms.Form> forms,
                @NotNull final Map<XiniPath, ScriptForms.Form> winners,
                @NotNull final Map<XiniPath, List<ScriptForms.Reader>> readers) {
            return ScriptForms.create(forms, winners, readers);
        }
    }
}
