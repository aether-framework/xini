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

package de.splatgames.aether.xini.script.internal.type;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Solves finite-value equations and finds cyclic declarations with iterative linear-time walks.
 *
 * <p>Each definition consists of alternatives. A structure has one alternative containing all fields; an enumeration
 * has one alternative per variant. An alternative becomes finite when every required declaration is finite, and a
 * definition becomes finite when any alternative does. Tuple terms require every element, while result terms require
 * either branch. Optional, collection, function, scalar, and poison terms create no requirement edge.
 *
 * <h2>Thread safety</h2>
 * The helper is stateless and thread-safe. All mutable state is confined to one invocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
final class FiniteTypes {
    /**
     * Prevents construction of the static helper.
     */
    private FiniteTypes() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns non-finite declarations that participate in a requirement cycle.
     *
     * @param definitions source-ordered finite equations
     * @param cancellation cooperative cancellation token
     * @return immutable cycle-member set in source order
     * @throws NullPointerException if an argument or nested element is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static Set<XiniSymbol.Item> cyclicNonFinite(@NotNull final List<Definition> definitions,
                                                @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(definitions, "definitions");
        Objects.requireNonNull(cancellation, "cancellation");
        final Map<XiniSymbol.Item, Gate> roots = new LinkedHashMap<>();
        final Map<XiniSymbol.Item, List<XiniSymbol.Item>> graph = new LinkedHashMap<>();
        final List<Gate> gates = new ArrayList<>();
        int visited = 0;
        for (final Definition definition : definitions) {
            if ((visited++ & 0xff) == 0) {
                cancellation.checkCancelled();
            }
            final Definition present = Objects.requireNonNull(definition, "definitions element");
            final Gate root = new Gate(true);
            roots.put(present.symbol(), root);
            gates.add(root);
        }
        final IdentityHashMap<CheckType, Object> typeGates = new IdentityHashMap<>();
        for (final Definition definition : definitions) {
            if ((visited++ & 0xff) == 0) {
                cancellation.checkCancelled();
            }
            final Gate root = roots.get(definition.symbol());
            final LinkedHashSet<XiniSymbol.Item> outgoing = new LinkedHashSet<>();
            for (final List<CheckType> fields : definition.alternatives()) {
                if ((visited++ & 0xff) == 0) {
                    cancellation.checkCancelled();
                }
                final Gate alternative = new Gate(false);
                gates.add(alternative);
                link(alternative, root);
                for (final CheckType field : fields) {
                    if ((visited++ & 0xff) == 0) {
                        cancellation.checkCancelled();
                    }
                    collectRequirements(field, outgoing, cancellation);
                    final Gate requirement = typeGate(field, roots, typeGates, gates, cancellation);
                    if (requirement != null) {
                        link(requirement, alternative);
                    }
                }
            }
            graph.put(definition.symbol(), List.copyOf(outgoing));
        }
        final ArrayDeque<Gate> queue = new ArrayDeque<>();
        for (final Gate gate : gates) {
            if (!gate.disjunction && gate.remaining == 0 && !gate.resolved) {
                gate.resolved = true;
                queue.addLast(gate);
            }
        }
        while (!queue.isEmpty()) {
            if ((visited++ & 0xff) == 0) {
                cancellation.checkCancelled();
            }
            final Gate resolved = queue.removeFirst();
            for (final Gate waiter : resolved.waiters) {
                if ((visited++ & 0xff) == 0) {
                    cancellation.checkCancelled();
                }
                if (waiter.resolved) {
                    continue;
                }
                if (waiter.disjunction || --waiter.remaining == 0) {
                    waiter.resolved = true;
                    queue.addLast(waiter);
                }
            }
        }
        final Set<XiniSymbol.Item> cycles = cycleNodes(graph, cancellation);
        final LinkedHashSet<XiniSymbol.Item> result = new LinkedHashSet<>();
        for (final Definition definition : definitions) {
            if ((visited++ & 0xff) == 0) {
                cancellation.checkCancelled();
            }
            if (!roots.get(definition.symbol()).resolved && cycles.contains(definition.symbol())) {
                result.add(definition.symbol());
            }
        }
        return Collections.unmodifiableSet(result);
    }

    /**
     * Connects one required child gate to its parent.
     *
     * @param child required child
     * @param parent dependent parent
     */
    private static void link(@NotNull final Gate child, @NotNull final Gate parent) {
        child.waiters.add(parent);
        parent.remaining++;
    }

    /**
     * Builds or reuses the finite-value gate for one checker type without recursion.
     *
     * @param root checker type
     * @param roots declaration result gates
     * @param memo identity memo for already lowered checker nodes
     * @param gates mutable list of created gates
     * @param cancellation cooperative cancellation token
     * @return a gate, or {@code null} for an unconditionally finite type
     */
    @Nullable
    private static Gate typeGate(@NotNull final CheckType root,
                                 @NotNull final Map<XiniSymbol.Item, Gate> roots,
                                 @NotNull final IdentityHashMap<CheckType, Object> memo,
                                 @NotNull final List<Gate> gates,
                                 @NotNull final Cancellation cancellation) {
        final ArrayDeque<TypeFrame> stack = new ArrayDeque<>();
        stack.push(new TypeFrame(root));
        int visited = 0;
        while (!stack.isEmpty()) {
            if ((visited++ & 0xff) == 0) {
                cancellation.checkCancelled();
            }
            final TypeFrame frame = stack.peek();
            final CheckType type = frame.type;
            if (memo.containsKey(type)) {
                stack.pop();
                continue;
            }
            if (type.form() != CheckType.Form.TUPLE && type.form() != CheckType.Form.RESULT) {
                final Gate declaration = type.form() == CheckType.Form.ATOM && type.declaration() != null
                        ? roots.get(type.declaration()) : null;
                memo.put(type, declaration == null ? Truth.VALUE : declaration);
                stack.pop();
                continue;
            }
            if (frame.next < type.arguments().size()) {
                final CheckType child = type.arguments().get(frame.next++);
                if (!memo.containsKey(child)) {
                    stack.push(new TypeFrame(child));
                }
                continue;
            }
            final List<Gate> children = new ArrayList<>(type.arguments().size());
            boolean unconditional = false;
            for (final CheckType child : type.arguments()) {
                if ((visited++ & 0xff) == 0) {
                    cancellation.checkCancelled();
                }
                final Object value = memo.get(child);
                if (value == Truth.VALUE) {
                    unconditional = true;
                } else {
                    children.add((Gate) value);
                }
            }
            if ((type.form() == CheckType.Form.RESULT && unconditional)
                    || (type.form() == CheckType.Form.TUPLE && children.isEmpty())) {
                memo.put(type, Truth.VALUE);
            } else {
                final Gate gate = new Gate(type.form() == CheckType.Form.RESULT);
                gates.add(gate);
                for (final Gate child : children) {
                    if ((visited++ & 0xff) == 0) {
                        cancellation.checkCancelled();
                    }
                    link(child, gate);
                }
                memo.put(type, gate);
            }
            stack.pop();
        }
        final Object value = memo.get(root);
        return value == Truth.VALUE ? null : (Gate) value;
    }

    /**
     * Finds every node that belongs to a strongly connected component with a cycle.
     *
     * @param graph directed graph in deterministic order
     * @param cancellation cooperative cancellation token
     * @return immutable cycle-node set
     * @throws NullPointerException if an argument or nested element is {@code null}
     */
    @NotNull
    static Set<XiniSymbol.Item> cycleNodes(@NotNull final Map<XiniSymbol.Item, List<XiniSymbol.Item>> graph,
                                           @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(cancellation, "cancellation");
        final Set<XiniSymbol.Item> known = graph.keySet();
        final Set<XiniSymbol.Item> seen = new LinkedHashSet<>();
        final List<XiniSymbol.Item> finish = new ArrayList<>();
        int visited = 0;
        for (final XiniSymbol.Item start : known) {
            if (!seen.add(start)) {
                continue;
            }
            final ArrayDeque<DfsFrame> stack = new ArrayDeque<>();
            stack.push(new DfsFrame(start, graph.getOrDefault(start, List.of())));
            while (!stack.isEmpty()) {
                if ((visited++ & 0xff) == 0) {
                    cancellation.checkCancelled();
                }
                final DfsFrame frame = stack.peek();
                if (frame.next == frame.neighbours.size()) {
                    finish.add(frame.node);
                    stack.pop();
                    continue;
                }
                final XiniSymbol.Item next = frame.neighbours.get(frame.next++);
                if (known.contains(next) && seen.add(next)) {
                    stack.push(new DfsFrame(next, graph.getOrDefault(next, List.of())));
                }
            }
        }
        final Map<XiniSymbol.Item, List<XiniSymbol.Item>> reverse = new LinkedHashMap<>();
        for (final XiniSymbol.Item node : known) {
            if ((visited++ & 0xff) == 0) {
                cancellation.checkCancelled();
            }
            reverse.put(node, new ArrayList<>());
        }
        for (final Map.Entry<XiniSymbol.Item, List<XiniSymbol.Item>> entry : graph.entrySet()) {
            if ((visited++ & 0xff) == 0) {
                cancellation.checkCancelled();
            }
            for (final XiniSymbol.Item target : entry.getValue()) {
                if ((visited++ & 0xff) == 0) {
                    cancellation.checkCancelled();
                }
                if (known.contains(target)) {
                    reverse.get(target).add(entry.getKey());
                }
            }
        }
        final Set<XiniSymbol.Item> assigned = new LinkedHashSet<>();
        final LinkedHashSet<XiniSymbol.Item> cyclic = new LinkedHashSet<>();
        for (int index = finish.size() - 1; index >= 0; index--) {
            final XiniSymbol.Item start = finish.get(index);
            if (!assigned.add(start)) {
                continue;
            }
            final List<XiniSymbol.Item> component = new ArrayList<>();
            final ArrayDeque<XiniSymbol.Item> stack = new ArrayDeque<>();
            stack.push(start);
            while (!stack.isEmpty()) {
                if ((visited++ & 0xff) == 0) {
                    cancellation.checkCancelled();
                }
                final XiniSymbol.Item node = stack.pop();
                component.add(node);
                for (final XiniSymbol.Item next : reverse.getOrDefault(node, List.of())) {
                    if ((visited++ & 0xff) == 0) {
                        cancellation.checkCancelled();
                    }
                    if (assigned.add(next)) {
                        stack.push(next);
                    }
                }
            }
            if (component.size() > 1 || graph.getOrDefault(start, List.of()).contains(start)) {
                cyclic.addAll(component);
            }
        }
        return Collections.unmodifiableSet(cyclic);
    }

    /**
     * Collects nominal dependencies from one checker type with an explicit stack.
     *
     * @param root checker type
     * @param result mutable requirement set
     * @param cancellation cooperative cancellation token
     */
    private static void collectRequirements(@NotNull final CheckType root,
                                            @NotNull final Set<XiniSymbol.Item> result,
                                            @NotNull final Cancellation cancellation) {
        final ArrayDeque<CheckType> stack = new ArrayDeque<>();
        final Set<CheckType> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        stack.push(root);
        int visited = 0;
        while (!stack.isEmpty()) {
            if ((visited++ & 0xff) == 0) {
                cancellation.checkCancelled();
            }
            final CheckType type = stack.pop();
            if (!seen.add(type)) {
                continue;
            }
            if (type.form() == CheckType.Form.ATOM && type.declaration() != null) {
                result.add(type.declaration());
                continue;
            }
            if (type.form() == CheckType.Form.TUPLE || type.form() == CheckType.Form.RESULT) {
                for (int index = type.arguments().size() - 1; index >= 0; index--) {
                    if ((visited++ & 0xff) == 0) {
                        cancellation.checkCancelled();
                    }
                    stack.push(type.arguments().get(index));
                }
            }
        }
    }

    /**
     * Defines one declaration as alternatives of mandatory field types.
     *
     * @param symbol declaration identity
     * @param alternatives alternatives; each inner list requires all its types
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Definition(@NotNull XiniSymbol.Item symbol, @NotNull List<List<CheckType>> alternatives) {
        /**
         * Copies and validates nested alternatives.
         *
         * @throws NullPointerException if a component or nested element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Definition {
            Objects.requireNonNull(symbol, "symbol");
            Objects.requireNonNull(alternatives, "alternatives");
            final List<List<CheckType>> copied = new ArrayList<>(alternatives.size());
            for (final List<CheckType> alternative : alternatives) {
                copied.add(List.copyOf(Objects.requireNonNull(alternative, "alternative")));
            }
            alternatives = List.copyOf(copied);
        }
    }

    /**
     * Marks an unconditionally finite checker type in the identity memo.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Truth {
        /**
         * Sole marker value.
         */
        VALUE
    }

    /**
     * Tracks one conjunction or disjunction in the finite-value equation graph.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Gate {
        /**
         * Whether any child, rather than every child, satisfies the gate.
         */
        private final boolean disjunction;
        /**
         * Gates waiting for this gate to become true.
         */
        @NotNull private final List<Gate> waiters = new ArrayList<>();
        /**
         * Number of unresolved conjunction children.
         */
        private int remaining;
        /**
         * Whether this gate is known to be true.
         */
        private boolean resolved;

        /**
         * Starts an unresolved gate.
         *
         * @param disjunction whether one true child suffices
         */
        private Gate(final boolean disjunction) {
            this.disjunction = disjunction;
        }
    }

    /**
     * Stores one iterative checker-type lowering position.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TypeFrame {
        /**
         * Current checker type.
         */
        @NotNull private final CheckType type;
        /**
         * Next child index.
         */
        private int next;

        /**
         * Starts one checker-type frame.
         *
         * @param type current checker type
         */
        private TypeFrame(@NotNull final CheckType type) {
            this.type = type;
        }
    }

    /**
     * Stores one iterative depth-first position.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DfsFrame {
        /**
         * Current graph node.
         */
        @NotNull private final XiniSymbol.Item node;
        /**
         * Deterministic outgoing neighbours.
         */
        @NotNull private final List<XiniSymbol.Item> neighbours;
        /**
         * Next neighbour index.
         */
        private int next;

        /**
         * Starts one graph frame.
         *
         * @param node current node
         * @param neighbours outgoing neighbours
         */
        private DfsFrame(@NotNull final XiniSymbol.Item node,
                         @NotNull final List<XiniSymbol.Item> neighbours) {
            this.node = node;
            this.neighbours = neighbours;
        }
    }
}
