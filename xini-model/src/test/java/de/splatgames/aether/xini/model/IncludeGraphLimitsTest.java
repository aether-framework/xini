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
package de.splatgames.aether.xini.model;

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies include graph resource limits through model queries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncludeGraphLimitsTest {

    /**
     * Root with one include.
     */
    private static final String ROOT = "#xini 1\n#include 'a.xini'\n";
    /**
     * Small included file.
     */
    private static final String LEAF = "#xini 1\na=yes\n";

    @Test
    @DisplayName("depth zero refuses the first request")
    void depthZero() {
        final ModelLoads.Load load = load(LoadLimits.defaults().withMaxIncludeDepth(0));
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());

        assertAll(
                () -> assertThat(graph.documents()).hasSize(1),
                () -> assertThat(graph.edges()).singleElement().satisfies(edge -> {
                    assertThat(edge.outcome()).isEqualTo(IncludeEdgeInfo.Outcome.FAILED);
                    assertThat(edge.failure()).isEqualTo(IncludeEdgeInfo.Failure.TOO_DEEP);
                }),
                () -> assertThat(codes(load)).containsExactly("XINI1407"));
    }

    @Test
    @DisplayName("depth zero applies the include request budget")
    void depthZeroAppliesIncludeRequestBudget() {
        final String root = "#xini 1\n#include 'a.xini'\n#include 'b.xini'\n#include 'c.xini'\n";
        final ModelLoads.Load load = ModelLoads.files(Map.of("input.xini", root), "input.xini",
                options -> options.withLimits(LoadLimits.defaults().withMaxIncludeDepth(0).withMaxIncludeRequests(1)));
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());

        assertAll(
                () -> assertThat(graph.isComplete()).isFalse(),
                () -> assertThat(graph.edges()).singleElement().satisfies(edge ->
                        assertThat(edge.failure()).isEqualTo(IncludeEdgeInfo.Failure.TOO_DEEP)),
                () -> assertThat(codes(load)).containsExactly("XINI1407", "XINI1416"));
    }

    @Test
    @DisplayName("at depth zero the edges keep the source order")
    void depthZeroKeepsTheSourceOrder() {
        final String root = "#xini 1.1\n#include 'a.xini'\n#include 'xini:units'\n#include 'b.xini'\n";
        final ModelLoads.Load load = ModelLoads.files(Map.of("input.xini", root), "input.xini",
                options -> options.withLimits(LoadLimits.defaults().withMaxIncludeDepth(0)));
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());

        assertThat(graph.edges()).extracting(IncludeEdgeInfo::request)
                .containsExactly("a.xini", "xini:units", "b.xini");
    }

    @Test
    @DisplayName("file count includes the root")
    void fileCountIncludesRoot() {
        final ModelLoads.Load load = load(LoadLimits.defaults().withMaxFiles(1));
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());

        assertAll(
                () -> assertThat(graph.documents()).hasSize(1),
                () -> assertThat(graph.edges().getFirst().failure()).isEqualTo(IncludeEdgeInfo.Failure.TOO_MANY_FILES),
                () -> assertThat(codes(load)).containsExactly("XINI1408"));
    }

    @Test
    @DisplayName("gate file-count refusal does not claim a framework failure")
    void gateFileCountRefusalHasNoFrameworkCode() {
        final ModelLoads.Load load = load(LoadLimits.defaults().withMaxFiles(1));

        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1408"))
                .singleElement().satisfies(diagnostic -> assertThat(diagnostic.notes())
                        .extracting(note -> note.message().toPlainString())
                        .noneMatch(note -> note.startsWith("framework code:")));
    }

    @Test
    @DisplayName("total bytes admit the exact total and reject one byte less")
    void totalBytes() {
        final long total = (long) ROOT.getBytes(StandardCharsets.UTF_8).length
                + LEAF.getBytes(StandardCharsets.UTF_8).length;
        final ModelLoads.Load exact = load(LoadLimits.defaults().withMaxTotalBytes(total));
        final ModelLoads.Load shortByOne = load(LoadLimits.defaults().withMaxTotalBytes(total - 1));

        assertAll(
                () -> assertThat(exact.evaluator().get(XiniModelQueries.SOURCE_GRAPH, exact.key()).documents())
                        .hasSize(2),
                () -> assertThat(shortByOne.evaluator().get(
                        XiniModelQueries.SOURCE_GRAPH, shortByOne.key()).documents()).hasSize(1),
                () -> assertThat(codes(shortByOne)).containsExactly("XINI1412"));
    }

    @Test
    @DisplayName("root alone over the total-byte limit fails before graph traversal")
    void rootAloneOverTotalLimit() {
        final String root = "#xini 1\nkey=value\n";
        final ModelLoads.Load load = ModelLoads.load("input.xini", root,
                options -> options.withLimits(LoadLimits.defaults().withMaxTotalBytes(
                        root.getBytes(StandardCharsets.UTF_8).length - 1)));

        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());

        assertAll(
                () -> assertThat(graph.root()).isNull(),
                () -> assertThat(codes(load)).containsExactly("XINI1412"));
    }

    @Test
    @DisplayName("byte-order marks count toward the total-byte limit")
    void byteOrderMarkCountsTowardTotal() {
        final String root = "﻿" + ROOT;
        final long total = (long) root.getBytes(StandardCharsets.UTF_8).length
                + LEAF.getBytes(StandardCharsets.UTF_8).length;
        final ModelLoads.Load exact = ModelLoads.files(Map.of("input.xini", root, "a.xini", LEAF), "input.xini",
                options -> options.withLimits(LoadLimits.defaults().withMaxTotalBytes(total)));
        final ModelLoads.Load shortByOne = ModelLoads.files(Map.of("input.xini", root, "a.xini", LEAF), "input.xini",
                options -> options.withLimits(LoadLimits.defaults().withMaxTotalBytes(total - 1)));

        assertAll(
                () -> assertThat(exact.evaluator().get(XiniModelQueries.SOURCE_GRAPH, exact.key()).documents())
                        .hasSize(2),
                () -> assertThat(shortByOne.evaluator().get(
                        XiniModelQueries.SOURCE_GRAPH, shortByOne.key()).documents()).hasSize(1),
                () -> assertThat(codes(shortByOne)).containsExactly("XINI1412"));
    }

    @Test
    @DisplayName("included file byte limit counts raw UTF-8 bytes")
    void includedFileByteLimitCountsRawUtf8Bytes() {
        final String root = "#xini 1\n#include 'inc.xini'\n";
        final String included = "#xini 1\nk=" + "€".repeat(60) + "\n";
        final ModelLoads.Load load = ModelLoads.files(Map.of("input.xini", root, "inc.xini", included), "input.xini",
                options -> options.withLimits(LoadLimits.defaults().withMaxFileBytes(100)));
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());

        assertAll(
                () -> assertThat(graph.documents()).hasSize(1),
                () -> assertThat(graph.edges()).singleElement().satisfies(edge -> {
                    assertThat(edge.outcome()).isEqualTo(IncludeEdgeInfo.Outcome.FAILED);
                    assertThat(edge.failure()).isEqualTo(IncludeEdgeInfo.Failure.FILE_TOO_LARGE);
                }),
                () -> assertThat(codes(load)).containsExactly("XINI1409"));
    }

    @Test
    @DisplayName("request budget stops before a later root request")
    void requestBudget() {
        final String root = ROOT + "#include 'b.xini'\n";
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", root, "a.xini", LEAF, "b.xini", LEAF), "input.xini",
                options -> options.withLimits(LoadLimits.defaults().withMaxIncludeRequests(1)));
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());

        assertAll(
                () -> assertThat(graph.isComplete()).isFalse(),
                () -> assertThat(graph.edges()).hasSize(1),
                () -> assertThat(codes(load)).containsExactly("XINI1416"));
    }

    /**
     * Creates the shared two-file fixture with one limit set.
     *
     * @param limits limits to apply
     * @return load fixture
     */
    @NotNull
    private static ModelLoads.Load load(@NotNull final LoadLimits limits) {
        return ModelLoads.files(Map.of("input.xini", ROOT, "a.xini", LEAF), "input.xini",
                options -> options.withLimits(limits));
    }

    /**
     * Returns accumulated diagnostic identifiers.
     *
     * @param load load fixture
     * @return diagnostic identifiers
     */
    @NotNull
    private static java.util.List<String> codes(@NotNull final ModelLoads.Load load) {
        return load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS)
                .stream().map(diagnostic -> diagnostic.code().id()).toList();
    }
}
