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

package de.splatgames.aether.xini.model.internal.include;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies precedence and duplicate warnings for cached include edges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IncludePrecedenceTest {

    /**
     * XINI marker shared by fixtures.
     */
    private static final String MARKER = "#xini 1\n";

    @Test
    @DisplayName("a direct include below an earlier transitive target reports XINI1410")
    void directAfterTransitiveRanksBelow() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'b.xini'\n#include 'd.xini'\n",
                "b.xini", MARKER + "#include 'd.xini'\n",
                "d.xini", MARKER + "d = 1\n"), "input.xini", options -> options);
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        final List<Diagnostic> diagnostics = diagnostics(load);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1410"))
                .singleElement().satisfies(diagnostic -> assertAll(
                        () -> assertThat(diagnostic.message().toPlainString()).contains("d.xini", "b.xini"),
                        () -> assertThat(graph.sources().unit(diagnostic.anchorSpan().unit()).text().lines()
                                .lineOf(diagnostic.anchorSpan().start()) + 1).isEqualTo(3),
                        () -> assertThat(diagnostic.labels()).hasSize(2)));
    }

    @Test
    @DisplayName("a diamond is silent because cached sharing occurs in another includer")
    void diamondIsSilent() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'b.xini'\n#include 'c.xini'\n",
                "b.xini", MARKER + "#include 'd.xini'\n",
                "c.xini", MARKER + "#include 'd.xini'\n",
                "d.xini", MARKER + "d = 1\n"), "input.xini", options -> options);

        assertThat(diagnostics(load)).noneMatch(diagnostic ->
                diagnostic.code().id().equals("XINI1410") || diagnostic.code().id().equals("XINI1411"));
    }

    @Test
    @DisplayName("canonical target identity detects duplicate includes and wins over rank warnings")
    void duplicateTargetWins() {
        final ModelLoads.Load direct = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'a.xini'\n#include './a.xini'\n",
                "a.xini", MARKER + "a = 1\n"), "input.xini", options -> options);
        final ModelLoads.Load separated = ModelLoads.files(Map.of(
                "input.xini", MARKER
                        + "#include 'a.xini'\n#include 'b.xini'\n#include 'a.xini'\n",
                "a.xini", MARKER + "a = 1\n",
                "b.xini", MARKER + "b = 1\n"), "input.xini", options -> options);

        assertAll(
                () -> assertThat(precedenceCodes(direct)).containsExactly("XINI1411"),
                () -> assertThat(precedenceCodes(separated)).containsExactly("XINI1411"));
    }

    @Test
    @DisplayName("a nested late include compares ranks within its own includer")
    void nestedLateIncludeReportsInNestedFile() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 't.xini'\n#include 'f.xini'\n",
                "f.xini", MARKER + "#include 's.xini'\n#include 't.xini'\n",
                "s.xini", MARKER + "s = 1\n",
                "t.xini", MARKER + "t = 1\n"), "input.xini", options -> options);
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());

        assertThat(diagnostics(load)).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1410"))
                .singleElement().satisfies(diagnostic ->
                        assertThat(graph.sources().unit(diagnostic.anchorSpan().unit()).text().name())
                                .isEqualTo("mem:/f.xini"));
    }

    @Test
    @DisplayName("failed and skipped edges never establish precedence")
    void unsuccessfulEdgesAreIgnored() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include? 'gone.xini'\n#include 'a.xini'\n",
                "a.xini", MARKER + "a = 1\n"), "input.xini", options -> options);

        assertThat(precedenceCodes(load)).isEmpty();
    }

    @Test
    @DisplayName("precedence reporting observes cancellation before scanning edges")
    void cancellationStopsReports() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'a.xini'\n#include 'a.xini'\n",
                "a.xini", MARKER + "a = 1\n"), "input.xini", options -> options);
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        final CancellationSource cancellation = CancellationSource.create();
        cancellation.cancel();

        assertThatThrownBy(() -> IncludePrecedence.reports(graph, List.of(0, 1), cancellation.token()))
                .isInstanceOf(CancelledException.class);
    }

    /**
     * Collects complete diagnostics for one load.
     *
     * @param load load fixture
     * @return accumulated diagnostics
     */
    @NotNull
    private static List<Diagnostic> diagnostics(@NotNull final ModelLoads.Load load) {
        return load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
    }

    /**
     * Returns precedence diagnostic identifiers in report order.
     *
     * @param load load fixture
     * @return precedence identifiers
     */
    @NotNull
    private static List<String> precedenceCodes(@NotNull final ModelLoads.Load load) {
        return diagnostics(load).stream().map(diagnostic -> diagnostic.code().id())
                .filter(code -> code.equals("XINI1410") || code.equals("XINI1411")).toList();
    }
}
