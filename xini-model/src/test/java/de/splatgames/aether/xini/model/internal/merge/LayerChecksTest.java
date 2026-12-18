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

package de.splatgames.aether.xini.model.internal.merge;

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies diagnostics and retained facts that exist only across file layers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LayerChecksTest {

    /**
     * XINI marker shared by fixtures.
     */
    private static final String MARKER = "#xini 1\n";

    @Test
    @DisplayName("a same-file volatile read-only pair is reported exactly once")
    void sameFileExclusivePairIsNotRepeatedByTheLayerCheck() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\n",
                "base.xini", MARKER + "read-only volatile k = 1\n"), "input.xini", options -> options);
        final var diagnostics = diagnostics(load);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1302"))
                .hasSize(1);
    }

    @Test
    @DisplayName("a volatile read-only union across files reports once with both contributing sites")
    void crossFileExclusivePairReportsOnce() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\n[server]\nvolatile hits = 2\n",
                "base.xini", MARKER + "read-only [server]\nhits = 1\n"), "input.xini", options -> options);
        final var diagnostics = diagnostics(load);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1302"))
                .singleElement().satisfies(diagnostic -> assertAll(
                        () -> assertThat(diagnostic.labels()).hasSize(3),
                        () -> assertThat(diagnostic.labels()).extracting(label -> label.message() == null
                                        ? "" : label.message().toPlainString())
                                .contains("read-only here", "volatile here")));
    }

    @Test
    @DisplayName("a local definition does not inherit a cross-file exclusive modifier pair")
    void localDefinitionDoesNotReportForeignExclusivePair() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'a.xini'\n#include 'b.xini'\n[s]\nlocal k = 1\n",
                "a.xini", MARKER + "read-only [s]\nx = 1\n",
                "b.xini", MARKER + "volatile [s]\ny = 1\n"), "input.xini", options -> options);
        final ResolvedEntry entry = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key())
                .find(XiniPath.of("s", "k"));
        final var graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        final var inputUnit = graph.find(load.key().root()).unit().id();

        assertThat(entry).isNull();
        assertThat(diagnostics(load)).noneMatch(diagnostic -> diagnostic.code().id().equals("XINI1302")
                && diagnostic.anchorSpan().unit().equals(inputUnit));
    }

    @Test
    @DisplayName("a foreign header can conflict with the only defining file")
    void headerOnlyContributionUsesTheDefinitionAsPrimary() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\nread-only [s]\n",
                "base.xini", MARKER + "[s]\nvolatile k = 0\n"), "input.xini", options -> options);
        final var diagnostics = diagnostics(load);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1302"))
                .singleElement().satisfies(diagnostic ->
                        assertThat(diagnostic.anchorSpan().unit()).isEqualTo(
                                load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key())
                                        .find(de.splatgames.aether.nodes.source.ResourceId.parse("mem:/base.xini"))
                                        .unit().id()));
    }

    @Test
    @DisplayName("the lowest-ranked deprecation contribution owns the resolved message")
    void lowestRankOwnsDeprecationMessage() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'b.xini'\n",
                "b.xini", MARKER + "#include 'd.xini'\n[s]\ndeprecated(\"b\") k = 1\n",
                "d.xini", MARKER + "deprecated(\"d\") [s]\nseed = 0\n"), "input.xini", options -> options);
        final ResolvedEntry entry = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key())
                .find(XiniPath.of("s", "k"));
        final FileEntries bEntries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), de.splatgames.aether.nodes.source.ResourceId.parse("mem:/b.xini")));

        assertAll(
                () -> assertThat(entry.modifiers().contains(XiniModifier.DEPRECATED)).isTrue(),
                () -> assertThat(entry.modifiers().deprecation()).isEqualTo("d"),
                () -> assertThat(bEntries.find(XiniPath.of("s", "k"))).singleElement()
                        .satisfies(declaration -> assertThat(
                                declaration.effectiveModifiers().deprecation()).isEqualTo("b")));
    }

    @Test
    @DisplayName("kind changes compare per-file winners and ignore equal numeric kinds")
    void kindChangesCompareFileWinners() {
        final ModelLoads.Load equal = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\n#include 'local.ini'\n",
                "base.xini", MARKER + "t = 30\n",
                "local.ini", "t = 60\n"), "input.xini", options -> options);
        final ModelLoads.Load changed = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\n#include 'local.ini'\n",
                "base.xini", MARKER + "t = true\n",
                "local.ini", "t = yes\n"), "input.xini", options -> options);

        assertAll(
                () -> assertThat(diagnostics(equal)).noneMatch(
                        diagnostic -> diagnostic.code().id().equals("XINI1114")),
                () -> assertThat(diagnostics(changed)).filteredOn(
                        diagnostic -> diagnostic.code().id().equals("XINI1114")).singleElement());
    }

    @Test
    @DisplayName("computed secret and same-file changes do not raise the cross-file kind lint")
    void excludedKindChangesStaySilent() {
        final ModelLoads.Load computed = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\nt = ${1}\n",
                "base.xini", MARKER + "t = true\n"), "input.xini", options -> options);
        final ModelLoads.Load secret = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\nsecret t = 1\n",
                "base.xini", MARKER + "t = true\n"), "input.xini", options -> options);
        final ModelLoads.Load duplicate = ModelLoads.load("input.xini", MARKER + "t = true\nt = 1\n");

        assertAll(
                () -> assertThat(diagnostics(computed)).noneMatch(
                        diagnostic -> diagnostic.code().id().equals("XINI1114")),
                () -> assertThat(diagnostics(secret)).noneMatch(
                        diagnostic -> diagnostic.code().id().equals("XINI1114")),
                () -> assertThat(diagnostics(duplicate)).noneMatch(
                        diagnostic -> diagnostic.code().id().equals("XINI1114")));
    }

    /**
     * Collects complete model diagnostics for one fixture.
     *
     * @param load load fixture
     * @return accumulated diagnostics
     */
    @org.jetbrains.annotations.NotNull
    private static java.util.List<de.splatgames.aether.nodes.diagnostic.Diagnostic> diagnostics(
            @org.jetbrains.annotations.NotNull final ModelLoads.Load load) {
        return load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
    }
}
