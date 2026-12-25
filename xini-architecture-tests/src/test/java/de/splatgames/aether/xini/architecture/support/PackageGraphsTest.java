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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies package-node ownership and direct dependency edges for every graph.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PackageGraphsTest {

    @Test
    @DisplayName("graphs cover the ten published source modules in stable order")
    void listsGraphs() {
        assertThat(PackageGraphs.graphs()).extracting(PackageGraphs.PackageGraph::module).containsExactly(
                "xini-syntax", "xini-model", "xini-script", "xini-runtime", "xini-store", "xini",
                "xini-format", "xini-isolation", "xini-cli", "xini-lsp");
        assertThat(PackageGraphs.find("xini-bom")).isNull();
        assertThat(PackageGraphs.find("xini-examples")).isNull();
        assertThat(PackageGraphs.find("xini-unknown")).isNull();
        assertThat(PackageGraphs.graphs()).filteredOn(PackageGraphs.PackageGraph::edgesEnforced)
                .extracting(PackageGraphs.PackageGraph::module)
                .containsExactly(
                        "xini-syntax", "xini-model", "xini-script", "xini-runtime", "xini-store", "xini",
                        "xini-format", "xini-isolation", "xini-lsp");
    }

    @Test
    @DisplayName("packages belong to the longest listed node and roots absorb only internal descendants")
    void mapsPackageNodes() {
        assertThat(PackageGraphs.find("xini-model").nodeOf("de.splatgames.aether.xini.model.internal"))
                .isEqualTo("de.splatgames.aether.xini.model");
        assertThat(PackageGraphs.find("xini-model").nodeOf("de.splatgames.aether.xini.model.load.internal"))
                .isEqualTo("de.splatgames.aether.xini.model.load");
        assertThat(PackageGraphs.find("xini-syntax").nodeOf("de.splatgames.aether.xini.syntax.internal.chars"))
                .isEqualTo("de.splatgames.aether.xini.syntax.internal");
        assertThat(PackageGraphs.find("xini-syntax").nodeOf("de.splatgames.aether.xini.syntax.lex.internal"))
                .isEqualTo("de.splatgames.aether.xini.syntax.lex");
        assertThat(PackageGraphs.find("xini-runtime").nodeOf("de.splatgames.aether.xini.runtime.internal"))
                .isEqualTo("de.splatgames.aether.xini.runtime");
        assertThat(PackageGraphs.find("xini-store").nodeOf("de.splatgames.aether.xini.store.export.json"))
                .isEqualTo("de.splatgames.aether.xini.store.export");
        assertThat(PackageGraphs.find("xini").nodeOf("de.splatgames.aether.xini.internal.other"))
                .isEqualTo("de.splatgames.aether.xini.internal");
        assertThat(PackageGraphs.find("xini").nodeOf("de.splatgames.aether.xini.internal.load"))
                .isEqualTo("de.splatgames.aether.xini");
        assertThat(PackageGraphs.find("xini").nodeOf("de.splatgames.aether.xini.exception"))
                .isEqualTo("de.splatgames.aether.xini");
        assertThat(PackageGraphs.find("xini-model").nodeOf("de.splatgames.aether.xini.model.entry"))
                .isEqualTo("de.splatgames.aether.xini.model");
        assertThat(PackageGraphs.find("xini").nodeOf("de.splatgames.aether.xini.foo")).isNull();
        assertThat(PackageGraphs.find("xini-syntax").nodeOf("de.splatgames.aether.xini.syntax.foo")).isNull();
    }

    @Test
    @DisplayName("allowed targets are direct table edges and never include their source node")
    void returnsDirectTargets() {
        assertThat(PackageGraphs.find("xini-syntax").allowedTargets("de.splatgames.aether.xini.syntax.lex"))
                .containsExactlyInAnyOrder(
                        "de.splatgames.aether.xini.syntax.kind", "de.splatgames.aether.xini.syntax.profile",
                        "de.splatgames.aether.xini.syntax.diagnostic", "de.splatgames.aether.xini.syntax.internal");
        assertThat(PackageGraphs.find("xini-syntax")
                .allowedTargets("de.splatgames.aether.xini.syntax.view.script"))
                .containsExactlyInAnyOrder(
                        "de.splatgames.aether.xini.syntax.view", "de.splatgames.aether.xini.syntax.kind",
                        "de.splatgames.aether.xini.syntax.internal")
                .doesNotContain("de.splatgames.aether.xini.syntax.lex");
        assertThat(PackageGraphs.find("xini-model").allowedTargets("de.splatgames.aether.xini.model.value"))
                .containsExactlyInAnyOrder(
                        "de.splatgames.aether.xini.model.type", "de.splatgames.aether.xini.model.path");
        assertThat(PackageGraphs.find("xini-script").allowedTargets("de.splatgames.aether.xini.script.type"))
                .containsExactly("de.splatgames.aether.xini.script.name");
        assertThat(PackageGraphs.find("xini-script").allowedTargets("de.splatgames.aether.xini.script.check"))
                .containsExactlyInAnyOrder(
                        "de.splatgames.aether.xini.script.hir", "de.splatgames.aether.xini.script.type",
                        "de.splatgames.aether.xini.script.name", "de.splatgames.aether.xini.script.diagnostic");
        assertThat(PackageGraphs.find("xini-runtime").allowedTargets("de.splatgames.aether.xini.runtime.eval"))
                .containsExactlyInAnyOrder(
                        "de.splatgames.aether.xini.runtime", "de.splatgames.aether.xini.runtime.backend",
                        "de.splatgames.aether.xini.runtime.host", "de.splatgames.aether.xini.runtime.value",
                        "de.splatgames.aether.xini.runtime.diagnostic");
        assertThat(PackageGraphs.find("xini-runtime").allowedTargets("de.splatgames.aether.xini.runtime"))
                .containsExactlyInAnyOrder(
                        "de.splatgames.aether.xini.runtime.backend",
                        "de.splatgames.aether.xini.runtime.diagnostic");
        assertThat(PackageGraphs.find("xini-runtime").allowedTargets("de.splatgames.aether.xini.runtime.value"))
                .containsExactly("de.splatgames.aether.xini.runtime.diagnostic");
        assertThat(PackageGraphs.find("xini-runtime").allowedTargets("de.splatgames.aether.xini.runtime.builtin"))
                .containsExactlyInAnyOrder(
                        "de.splatgames.aether.xini.runtime.value",
                        "de.splatgames.aether.xini.runtime.diagnostic");
        assertThat(PackageGraphs.find("xini-store").allowedTargets("de.splatgames.aether.xini.store.io"))
                .isEmpty();
        assertThat(PackageGraphs.find("xini-store").allowedTargets("de.splatgames.aether.xini.store.export"))
                .containsExactlyInAnyOrder(
                        "de.splatgames.aether.xini.store.diagnostic", "de.splatgames.aether.xini.store.internal");
        assertThat(PackageGraphs.find("xini").allowedTargets("de.splatgames.aether.xini.schema"))
                .containsExactlyInAnyOrder(
                        "de.splatgames.aether.xini", "de.splatgames.aether.xini.bind",
                        "de.splatgames.aether.xini.diagnostic", "de.splatgames.aether.xini.internal");
        assertThat(PackageGraphs.find("xini").allowedTargets("de.splatgames.aether.xini.internal"))
                .containsExactly("de.splatgames.aether.xini.diagnostic");
        assertThat(PackageGraphs.find("xini-format")
                .allowedTargets("de.splatgames.aether.xini.format"))
                .containsExactlyInAnyOrder(
                        "de.splatgames.aether.xini.format.diagnostic",
                        "de.splatgames.aether.xini.format.internal");
        assertThat(PackageGraphs.find("xini-format")
                .allowedTargets("de.splatgames.aether.xini.format.internal"))
                .containsExactly("de.splatgames.aether.xini.format.diagnostic");
        assertThat(PackageGraphs.find("xini-isolation")
                .allowedTargets("de.splatgames.aether.xini.isolation"))
                .containsExactlyInAnyOrder(
                        "de.splatgames.aether.xini.isolation.wire",
                        "de.splatgames.aether.xini.isolation.diagnostic",
                        "de.splatgames.aether.xini.isolation.internal");
        assertThat(PackageGraphs.find("xini-isolation")
                .allowedTargets("de.splatgames.aether.xini.isolation.wire"))
                .containsExactly("de.splatgames.aether.xini.isolation.diagnostic");
        assertThat(PackageGraphs.find("xini-isolation")
                .allowedTargets("de.splatgames.aether.xini.isolation.internal"))
                .containsExactlyInAnyOrder(
                        "de.splatgames.aether.xini.isolation.wire",
                        "de.splatgames.aether.xini.isolation.diagnostic");
        assertThat(PackageGraphs.find("xini-lsp")
                .allowedTargets("de.splatgames.aether.xini.lsp"))
                .containsExactlyInAnyOrder(
                        "de.splatgames.aether.xini.lsp.analysis",
                        "de.splatgames.aether.xini.lsp.completion",
                        "de.splatgames.aether.xini.lsp.diagnostic",
                        "de.splatgames.aether.xini.lsp.hint",
                        "de.splatgames.aether.xini.lsp.internal",
                        "de.splatgames.aether.xini.lsp.navigation",
                        "de.splatgames.aether.xini.lsp.rename");
        assertThat(PackageGraphs.find("xini-lsp")
                .allowedTargets("de.splatgames.aether.xini.lsp.hint"))
                .containsExactly("de.splatgames.aether.xini.lsp.navigation");
        assertThat(PackageGraphs.find("xini-lsp")
                .allowedTargets("de.splatgames.aether.xini.lsp.rename"))
                .containsExactly("de.splatgames.aether.xini.lsp.navigation");
        assertThat(PackageGraphs.find("xini-lsp")
                .allowedTargets("de.splatgames.aether.xini.lsp.analysis"))
                .containsExactlyInAnyOrder(
                        "de.splatgames.aether.xini.lsp.diagnostic",
                        "de.splatgames.aether.xini.lsp.internal");
        assertThat(PackageGraphs.find("xini-lsp")
                .allowedTargets("de.splatgames.aether.xini.lsp.internal"))
                .containsExactly("de.splatgames.aether.xini.lsp.diagnostic");
        assertThat(PackageGraphs.find("xini-lsp")
                .allowedTargets("de.splatgames.aether.xini.lsp.navigation"))
                .containsExactlyInAnyOrder(
                        "de.splatgames.aether.xini.lsp.analysis",
                        "de.splatgames.aether.xini.lsp.internal");
        for (final PackageGraphs.PackageGraph graph : PackageGraphs.graphs()) {
            for (final String node : graph.nodes()) {
                assertThat(graph.allowedTargets(node)).doesNotContain(node).isSubsetOf(graph.nodes());
            }
        }
    }

    @Test
    @DisplayName("non-enforced package graphs expose no allowed targets")
    void nonEnforcedGraphsHaveNoAllowedTargets() {
        final PackageGraphs.PackageGraph graph = PackageGraphs.find("xini-cli");

        for (final String node : graph.nodes()) {
            assertThat(graph.allowedTargets(node)).isEmpty();
        }
    }

    @Test
    @DisplayName("the five layer package graphs are acyclic")
    void layerGraphsAreAcyclic() {
        for (final String module : new String[]{
                "xini-syntax", "xini-model", "xini-script", "xini-runtime", "xini-store"
        }) {
            assertThat(isAcyclic(PackageGraphs.find(module), Set.of())).as(module).isTrue();
        }
    }

    @Test
    @DisplayName("the facade graph is acyclic after its API packages are merged")
    void facadeGraphIsAcyclicAfterApiMerge() {
        final Set<String> api = Set.of(
                "de.splatgames.aether.xini", "de.splatgames.aether.xini.bind", "de.splatgames.aether.xini.schema",
                "de.splatgames.aether.xini.event", "de.splatgames.aether.xini.audit",
                "de.splatgames.aether.xini.host");
        assertThat(isAcyclic(PackageGraphs.find("xini"), api)).isTrue();
    }

    @Test
    @DisplayName("unknown and null package graph inputs are rejected")
    void rejectsInvalidInputs() {
        final PackageGraphs.PackageGraph graph = PackageGraphs.find("xini-syntax");
        assertThatThrownBy(() -> graph.allowedTargets("de.splatgames.aether.xini.syntax.unknown"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("not a package node of xini-syntax: de.splatgames.aether.xini.syntax.unknown");
        assertThatThrownBy(() -> graph.allowedTargets(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("node");
        assertThatThrownBy(() -> graph.nodeOf(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("packageName");
        assertThatThrownBy(() -> PackageGraphs.find(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("artifactId");
    }

    /**
     * Applies Kahn's algorithm after optionally merging a set of nodes into one conceptual vertex.
     *
     * @param graph graph to inspect
     * @param merged nodes represented by the synthetic API vertex
     * @return {@code true} when every resulting vertex is visited
     */
    private static boolean isAcyclic(@NotNull final PackageGraphs.PackageGraph graph,
                                     @NotNull final Set<String> merged) {
        final String mergedNode = "<merged>";
        final Map<String, Set<String>> outgoing = new LinkedHashMap<>();
        for (final String node : graph.nodes()) {
            final String source = merged.contains(node) ? mergedNode : node;
            outgoing.computeIfAbsent(source, (@NotNull final String unused) -> new LinkedHashSet<>());
            for (final String rawTarget : graph.allowedTargets(node)) {
                final String target = merged.contains(rawTarget) ? mergedNode : rawTarget;
                if (!source.equals(target)) {
                    outgoing.get(source).add(target);
                }
            }
        }
        final Map<String, Integer> incoming = new LinkedHashMap<>();
        for (final String node : outgoing.keySet()) {
            incoming.put(node, 0);
        }
        for (final Set<String> targets : outgoing.values()) {
            for (final String target : targets) {
                incoming.compute(target, (@NotNull final String unused, @NotNull final Integer count) -> count + 1);
            }
        }
        final ArrayDeque<String> ready = new ArrayDeque<>();
        incoming.forEach((@NotNull final String node, @NotNull final Integer count) -> {
            if (count == 0) {
                ready.add(node);
            }
        });
        int visited = 0;
        while (!ready.isEmpty()) {
            final String node = ready.removeFirst();
            visited++;
            for (final String target : outgoing.get(node)) {
                final int remaining = incoming.computeIfPresent(
                        target, (@NotNull final String unused, @NotNull final Integer count) -> count - 1);
                if (remaining == 0) {
                    ready.add(target);
                }
            }
        }
        return visited == outgoing.size();
    }
}
