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
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies include graphs through the public model queries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncludeGraphQueryTest {

    /**
     * Marker shared by XINI fixtures.
     */
    private static final String MARKER = "#xini 1\n";

    @Test
    @DisplayName("diamond loads once and included-file symbols do not enter a shared leaf")
    void diamond() {
        final Map<String, String> files = new LinkedHashMap<>();
        files.put("input.xini", MARKER + "#include 'b.xini'\n#include 'c.xini'\nroot=yes\n");
        files.put("b.xini", MARKER + "#define X\n#include 'd.xini'\nb=yes\n");
        files.put("c.xini", MARKER + "#define X\n#include 'd.xini'\nc=yes\n");
        files.put("d.xini", MARKER + "#ifdef X\n#include 'e.xini'\n#endif\nd=yes\n");
        final ModelLoads.Load load = ModelLoads.files(files, "input.xini", options -> options);

        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());

        assertAll(
                () -> assertThat(graph.documents()).extracting(document -> document.image().resource().toString())
                        .containsExactly("mem:/d.xini", "mem:/b.xini", "mem:/c.xini", "mem:/input.xini"),
                () -> assertThat(graph.edges()).extracting(IncludeEdgeInfo::outcome)
                        .containsExactly(IncludeEdgeInfo.Outcome.ENTERED, IncludeEdgeInfo.Outcome.ENTERED,
                                IncludeEdgeInfo.Outcome.ENTERED, IncludeEdgeInfo.Outcome.CACHED),
                () -> assertThat(graph.isComplete()).isTrue(),
                () -> assertThat(graph.rank(ResourceId.parse("mem:/d.xini"))).isZero(),
                () -> assertThat(graph.rank(ResourceId.parse("mem:/input.xini"))).isEqualTo(3),
                () -> assertThat(graph.visibleFrom(ResourceId.parse("mem:/c.xini")))
                        .containsExactly(ResourceId.parse("mem:/d.xini"), ResourceId.parse("mem:/c.xini")),
                () -> assertThat(graph.sees(ResourceId.parse("mem:/b.xini"),
                        ResourceId.parse("mem:/c.xini"))).isFalse(),
                () -> assertThat(graph.sees(ResourceId.parse("mem:/input.xini"),
                        ResourceId.parse("mem:/d.xini"))).isTrue(),
                () -> assertThat(snapshot.files()).extracting(XiniFile::name)
                        .containsExactly("mem:/input.xini", "mem:/c.xini", "mem:/b.xini", "mem:/d.xini"),
                () -> assertThat(snapshot.paths()).containsExactly(XiniPath.of("root"), XiniPath.of("c"),
                        XiniPath.of("b"), XiniPath.of("d")),
                () -> assertThat(snapshot.find(XiniPath.of("d")).winner().origin().file().name())
                        .isEqualTo("mem:/d.xini"),
                () -> assertThat(snapshot.files().getLast().includedFrom()).extracting(XiniFile::name)
                        .containsExactly("mem:/b.xini", "mem:/input.xini"));
    }

    @Test
    @DisplayName("included documents support document header and script-mode queries")
    void includedQueries() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\n",
                "base.xini", MARKER + "value=yes\n"), "input.xini", options -> options);
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        final ResourceId base = ResourceId.parse("mem:/base.xini");
        final FileKey key = new FileKey(load.key(), base);

        assertAll(
                () -> assertThat(load.evaluator().get(XiniModelQueries.DOCUMENT, key).level())
                        .isEqualTo(XiniLevel.XINI),
                () -> assertThat(load.evaluator().get(XiniModelQueries.HEADER, key).level())
                        .isEqualTo(XiniLevel.XINI),
                () -> assertThat(load.evaluator().get(XiniModelQueries.SCRIPT_MODE, key)).isNotNull(),
                () -> assertThat(graph.find(base)).isNotNull());
    }

    @Test
    @DisplayName("optional absence is skipped while mandatory absence fails")
    void absentTargets() {
        final ModelLoads.Load optional = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include? 'gone.xini'\n"), "input.xini", options -> options);
        final ModelLoads.Load mandatory = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'gone.xini'\n"), "input.xini", options -> options);
        final XiniSourceGraph skipped = optional.evaluator().get(XiniModelQueries.SOURCE_GRAPH, optional.key());
        final XiniSourceGraph failed = mandatory.evaluator().get(XiniModelQueries.SOURCE_GRAPH, mandatory.key());
        final var diagnostics = mandatory.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, mandatory.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(skipped.edges().getFirst().outcome()).isEqualTo(IncludeEdgeInfo.Outcome.SKIPPED),
                () -> assertThat(skipped.isComplete()).isTrue(),
                () -> assertThat(failed.edges().getFirst().failure()).isEqualTo(IncludeEdgeInfo.Failure.NOT_FOUND),
                () -> assertThat(failed.isComplete()).isTrue(),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI1403"));
    }

    @Test
    @DisplayName("cycle reporting preserves its chain and framework note")
    void cycleReporting() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\n",
                "base.xini", MARKER + "#include 'input.xini'\n"), "input.xini", options -> options);

        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1406"))
                .singleElement().satisfies(diagnostic -> assertAll(
                        () -> assertThat(diagnostic.message().toPlainString())
                                .isEqualTo("include cycle: mem:/input.xini -> mem:/base.xini -> mem:/input.xini"),
                        () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                                .contains("framework code: AN0402")));
    }

    @Test
    @DisplayName("model check reports duplicate keys in included files")
    void modelCheckReportsDuplicatesInIncludedFiles() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'included.xini'\n",
                "included.xini", MARKER + "[server]\nport=8080\nport=9090\n"), "input.xini", options -> options);

        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1201"))
                .hasSize(1);
    }

    @Test
    @DisplayName("forced root level does not apply to included files")
    void forcedRootLevelDoesNotApplyToIncludedFiles() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'legacy.ini'\n",
                "legacy.ini", "#include 'ignored.xini'\nkey=value\n"), "input.xini",
                options -> options.withForcedLevel(XiniLevel.XINI));

        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(graph.documents()).extracting(document -> document.level())
                        .containsExactly(XiniLevel.INI, XiniLevel.XINI),
                () -> assertThat(graph.edges()).singleElement().satisfies(edge ->
                        assertThat(edge.request()).isEqualTo("legacy.ini")),
                () -> assertThat(diagnostics).isEmpty());
    }

    @Test
    @DisplayName("every marker-less included XINI file reports the missing marker at its first position")
    void markerlessIncludedXiniReportsMissingMarker() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\n",
                "base.xini", "value=yes\n"), "input.xini", options -> options);

        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI0005"))
                .singleElement().satisfies(diagnostic -> assertAll(
                        () -> assertThat(diagnostic.anchorSpan().start()).isZero(),
                        () -> assertThat(graph.sources().unit(diagnostic.anchorSpan().unit()).text().name())
                                .isEqualTo("mem:/base.xini")));
    }

    @Test
    @DisplayName("conditional includes request only the taken branch in source order")
    void conditionalIncludes() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", """
                        #xini 1
                        #if true
                        #include 'yes.xini'
                        #if false
                        #include 'nested-no.xini'
                        #else
                        #include 'nested-yes.xini'
                        #endif
                        #else
                        #include 'no.xini'
                        #endif
                        """,
                "yes.xini", MARKER + "yes = 1\n",
                "nested-yes.xini", MARKER + "nested = 1\n"), "input.xini", options -> options);

        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());

        assertAll(
                () -> assertThat(graph.edges()).extracting(IncludeEdgeInfo::request)
                        .containsExactly("yes.xini", "nested-yes.xini"),
                () -> assertThat(graph.documents()).extracting(document -> document.image().resource().toString())
                        .containsExactly("mem:/yes.xini", "mem:/nested-yes.xini", "mem:/input.xini"),
                () -> assertThat(load.evaluator().accumulated(
                        XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS))
                        .noneMatch(diagnostic -> diagnostic.code().id().startsWith("XINI14")));
    }

    @Test
    @DisplayName("inactive conditional includes are never probed through the resolver")
    void inactiveIncludeIsNeverProbed() {
        final Map<String, String> files = Map.of(
                "input.xini", """
                        #xini 1
                        #if true
                        #include 'yes.xini'
                        #else
                        #include 'no.xini'
                        #endif
                        """,
                "yes.xini", MARKER + "yes = 1\n");
        final List<String> requests = new ArrayList<>();
        final ModelLoads.Load load = recordingLoad(files, "input.xini", requests);

        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());

        assertAll(
                () -> assertThat(graph.edges()).extracting(IncludeEdgeInfo::request).containsExactly("yes.xini"),
                () -> assertThat(requests).doesNotContain("no.xini"));
    }

    @Test
    @DisplayName("includes after content inside a conditional group are never requested")
    void includeAfterContentInsideGroupIsNeverRequested() {
        final ModelLoads.Load load = ModelLoads.load("input.xini", """
                #xini 1
                #if true
                local = true
                #include 'after.xini'
                #endif
                """);

        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(graph.edges()).isEmpty(),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id()).contains("XINI0210"));
    }

    @Test
    @DisplayName("inactive and malformed conditional includes are never requested or diagnosed")
    void inactiveConditionalIncludesAreUnchecked() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", """
                        #xini 1
                        #if false
                        #include "bad\\q.xini"
                        #include 'missing.xini'
                        #endif
                        #if true
                        #include "also-bad\\q.xini"
                        """), "input.xini", options -> options);

        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(graph.edges()).isEmpty(),
                () -> assertThat(graph.documents()).hasSize(1),
                () -> assertThat(diagnostics).noneMatch(
                        diagnostic -> diagnostic.code().id().startsWith("XINI14")));
    }

    @Test
    @DisplayName("host symbols select conditional include requests")
    void hostSymbolDecidesInclude() {
        final XiniSymbols symbols = XiniSymbols.platform().toBuilder().define("FEATURE").build();
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", """
                        #xini 1
                        #if FEATURE
                        #include 'enabled.xini'
                        #else
                        #include 'disabled.xini'
                        #endif
                        """,
                "enabled.xini", MARKER + "enabled = true\n"), "input.xini",
                options -> options.withSymbols(symbols));

        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());

        assertThat(graph.edges()).extracting(IncludeEdgeInfo::request).containsExactly("enabled.xini");
    }

    @Test
    @DisplayName("a group crossing the header boundary may request its active include")
    void crossingGroupInclude() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", """
                        #xini 1
                        #if true
                        #include 'base.xini'
                        local = true
                        #endif
                        """,
                "base.xini", MARKER + "base = true\n"), "input.xini", options -> options);

        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());

        assertThat(graph.edges()).extracting(IncludeEdgeInfo::request).containsExactly("base.xini");
    }

    /**
     * Builds a load whose source supplier records every resolver lookup.
     *
     * @param files normalized source files
     * @param rootName root source name
     * @param requests destination for normalized resolver requests
     * @return model load backed by the recording resolver
     */
    @NotNull
    private static ModelLoads.Load recordingLoad(@NotNull final Map<String, String> files,
                                                 @NotNull final String rootName,
                                                 @NotNull final List<String> requests) {
        final Map<String, byte[]> bytes = new LinkedHashMap<>();
        for (final Map.Entry<String, String> entry : files.entrySet()) {
            bytes.put(entry.getKey(), entry.getValue().getBytes(StandardCharsets.UTF_8));
        }
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceResolver resolver = XiniResolvers.memory(name -> {
            requests.add(name);
            if (name.equals("no.xini")) {
                throw new AssertionError("inactive include was resolved");
            }
            return bytes.get(name);
        }, decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve(rootName, null);
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = XiniLoadOptions.of(resources);
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        return new ModelLoads.Load(key, evaluator, options);
    }

    @Test
    @DisplayName("equal bytes produce equal graphs and snapshots")
    void structuralEquality() {
        final Map<String, String> files = Map.of(
                "input.xini", MARKER + "#include 'base.xini'\nroot=yes\n",
                "base.xini", MARKER + "base=yes\n");
        final ModelLoads.Load first = ModelLoads.files(files, "input.xini", options -> options);
        final ModelLoads.Load second = ModelLoads.files(files, "input.xini", options -> options);

        assertAll(
                () -> assertThat(first.evaluator().get(XiniModelQueries.SOURCE_GRAPH, first.key()))
                        .isEqualTo(second.evaluator().get(XiniModelQueries.SOURCE_GRAPH, second.key())),
                () -> assertThat(first.evaluator().get(XiniModelQueries.SNAPSHOT, first.key()))
                        .isEqualTo(second.evaluator().get(XiniModelQueries.SNAPSHOT, second.key())));
    }
}
