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

package de.splatgames.aether.xini.script.internal.effect;

import de.splatgames.aether.nodes.control.Budget;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;

/**
 * Groups the nodes of a graph so that two nodes share a group when each can reach the other.
 *
 * <p>The groups are numbered in the order in which they are finished: every edge leads into its own group or into one
 * with a smaller number. The algorithm is Tarjan's, with stacks of its own.
 *
 * @param of number of the group of each node
 * @param sizes number of nodes in each group
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ArrayRecordComponent")
public record Components(@NotNull int[] of, @NotNull int[] sizes) {

    /**
     * Groups the nodes of a graph.
     *
     * @param edges targets of each node
     * @param budget budget stepped for every node and edge
     * @return the groups
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Components find(@NotNull final int[][] edges, @NotNull final Budget budget) {
        final int count = edges.length;
        final int[] component = new int[count];
        Arrays.fill(component, -1);
        final int[] entered = new int[count];
        final int[] lowest = new int[count];
        final int[] next = new int[count];
        final int[] path = new int[count];
        final int[] open = new int[count];
        final int[] sizes = new int[count];
        int clock = 0;
        int opened = 0;
        int groups = 0;
        for (int start = 0; start < count; start++) {
            if (entered[start] != 0) {
                continue;
            }
            int depth = 0;
            path[depth++] = start;
            while (depth > 0) {
                budget.step();
                final int node = path[depth - 1];
                if (next[node] == 0) {
                    clock++;
                    entered[node] = clock;
                    lowest[node] = clock;
                    open[opened++] = node;
                }
                if (next[node] < edges[node].length) {
                    final int target = edges[node][next[node]++];
                    if (entered[target] == 0) {
                        path[depth++] = target;
                    } else if (component[target] < 0) {
                        lowest[node] = Math.min(lowest[node], entered[target]);
                    }
                    continue;
                }
                depth--;
                if (depth > 0) {
                    lowest[path[depth - 1]] = Math.min(lowest[path[depth - 1]], lowest[node]);
                }
                if (lowest[node] == entered[node]) {
                    int member;
                    do {
                        member = open[--opened];
                        component[member] = groups;
                        sizes[groups]++;
                    } while (member != node);
                    groups++;
                }
            }
        }
        return new Components(component, Arrays.copyOf(sizes, groups));
    }

    /**
     * Reports whether a node can reach itself.
     *
     * @param node the node
     * @param edges targets of each node
     * @return {@code true} for a member of a larger group and for a node with an edge to itself
     */
    public boolean isCyclic(final int node, @NotNull final int[][] edges) {
        if (this.sizes[this.of[node]] > 1) {
            return true;
        }
        for (final int target : edges[node]) {
            if (target == node) {
                return true;
            }
        }
        return false;
    }
}
