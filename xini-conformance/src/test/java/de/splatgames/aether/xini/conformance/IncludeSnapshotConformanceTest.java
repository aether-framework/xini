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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies one-load snapshot semantics when a resolver's later answers can change.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IncludeSnapshotConformanceTest {

    @Test
    @DisplayName("a diamond target is read once")
    void diamondTargetReadOnce() {
        final ResourceResolver memory = memory(Map.of(
                "input.xini", "#xini 1\n#include 'a.xini'\n#include 'b.xini'\n",
                "a.xini", "#xini 1\n#include 'd.xini'\na = 1\n",
                "b.xini", "#xini 1\n#include 'd.xini'\nb = 1\n",
                "d.xini", "#xini 1\nd = 1\n"));
        final ResourceId diamond = found(memory, "d.xini");
        final RecordingResolver resolver = new RecordingResolver(memory);

        final Scenario scenario = load(resolver, "input.xini");

        assertThat(resolver.loadCount(diamond)).isEqualTo(1);
        assertThat(scenario.graph().documents()).hasSize(4);
        assertThat(scenario.diagnostics()).isEmpty();
    }

    @Test
    @DisplayName("a changed resolution answer is not consulted after the first snapshot answer")
    void changedAfterLoadIsNotReread() {
        final ResourceResolver memory = memory(Map.of(
                "input.xini", "#xini 1\n#include 'value.xini'\n#include 'value.xini'\n",
                "value.xini", "#xini 1\nvalue = 1\n",
                "changed.xini", "#xini 1\nvalue = 2\n"));
        final ResourceId value = found(memory, "value.xini");
        final ResourceId changed = found(memory, "changed.xini");
        final RecordingResolver resolver = new RecordingResolver(memory);
        resolver.replaceAfterLoad(value, "value.xini", new ResourceLookup.Found(changed));

        final Scenario scenario = load(resolver, "input.xini");

        assertThat(resolver.loadCount(value)).isEqualTo(1);
        assertThat(resolver.loadCount(changed)).isZero();
        assertThat(scenario.graph().documents()).hasSize(2);
        assertThat(scenario.snapshot().entries())
                .extracting(entry -> Objects.requireNonNull(entry.value(), "value").text())
                .containsExactly("1");
        assertThat(scenario.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI1411");
    }

    @Test
    @DisplayName("two spellings may resolve to different answers after a file changes")
    void twoSpellingsMayResolveToDifferentAnswers() {
        final ResourceResolver memory = memory(Map.of(
                "input.xini", "#xini 1\n#include 'a.xini'\n#include 'd/b.xini'\n",
                "a.xini", "#xini 1\n#include? 'x'\n",
                "d/b.xini", "#xini 1\n#include? '../x'\n",
                "x", "#xini 1\nvalue = 1\n",
                "changed.xini", "#xini 1\nvalue = 2\n"));
        final ResourceId value = found(memory, "x");
        final ResourceId changed = found(memory, "changed.xini");
        final RecordingResolver resolver = new RecordingResolver(memory);
        resolver.replaceAfterLoad(value, "../x", new ResourceLookup.Found(changed));

        final Scenario scenario = load(resolver, "input.xini");

        assertThat(resolver.loadCount(value)).isEqualTo(1);
        assertThat(resolver.loadCount(changed)).isEqualTo(1);
        assertThat(scenario.graph().documents()).hasSize(5);
        assertThat(scenario.snapshot().entries())
                .extracting(entry -> Objects.requireNonNull(entry.value(), "value").text())
                .containsExactly("2");
        assertThat(scenario.diagnostics()).isEmpty();
    }

    @Test
    @DisplayName("an optional target deleted before resolution is skipped")
    void optionalDeletedBeforeReachedIsSkipped() {
        final ResourceResolver memory = memory(Map.of(
                "input.xini", "#xini 1\n#include 'trigger.xini'\n#include? 'gone.xini'\n",
                "trigger.xini", "#xini 1\ntrigger = 1\n",
                "gone.xini", "#xini 1\ngone = 1\n"));
        final ResourceId trigger = found(memory, "trigger.xini");
        final ResourceId gone = found(memory, "gone.xini");
        final RecordingResolver resolver = new RecordingResolver(memory);
        resolver.replaceAfterLoad(trigger, "gone.xini", new ResourceLookup.NotFound(List.of("mem:/gone.xini")));

        final Scenario scenario = load(resolver, "input.xini");

        assertThat(resolver.loadCount(gone)).isZero();
        assertThat(scenario.graph().edges()).extracting(IncludeEdgeInfo::outcome)
                .containsExactly(IncludeEdgeInfo.Outcome.ENTERED, IncludeEdgeInfo.Outcome.SKIPPED);
        assertThat(scenario.diagnostics()).isEmpty();
    }

    /**
     * Builds a memory resolver from UTF-8 texts in insertion order.
     *
     * @param texts relative resource names and contents
     * @return memory resolver
     */
    @NotNull
    private static ResourceResolver memory(@NotNull final Map<String, String> texts) {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        for (final Map.Entry<String, String> entry : texts.entrySet()) {
            files.put(entry.getKey(), entry.getValue().getBytes(StandardCharsets.UTF_8));
        }
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
        return XiniResolvers.memory(files, decoder);
    }

    /**
     * Resolves one mandatory fixture resource.
     *
     * @param resolver resolver containing the fixture
     * @param request relative request
     * @return canonical resource identity
     * @throws AssertionError if the fixture is absent
     */
    @NotNull
    private static ResourceId found(@NotNull final ResourceResolver resolver, @NotNull final String request) {
        final ResourceLookup lookup = resolver.resolve(request, null);
        if (lookup instanceof ResourceLookup.Found answer) {
            return answer.resource();
        }
        throw new AssertionError("fixture resource not found: " + request + " -> " + lookup);
    }

    /**
     * Loads one root and computes the graph, checks and merged snapshot.
     *
     * @param resolver resolver used behind one immutable snapshot
     * @param root root request
     * @return completed scenario values
     * @throws AssertionError if the root is absent
     */
    @NotNull
    private static Scenario load(@NotNull final ResourceResolver resolver, @NotNull final String root) {
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup lookup = resources.resolve(root, null);
        if (!(lookup instanceof ResourceLookup.Found found)) {
            throw new AssertionError("root resource not found: " + root + " -> " + lookup);
        }
        final LoadKey key = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
                .build();
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
        evaluator.get(XiniModelQueries.MODEL_CHECK, key);
        final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
        final List<Diagnostic> diagnostics = evaluator.accumulated(
                XiniModelQueries.MODEL_CHECK, key, Accumulator.DIAGNOSTICS);
        return new Scenario(graph, snapshot, diagnostics);
    }

    /**
     * Holds values observed after one snapshot-backed load.
     *
     * @param graph source graph
     * @param snapshot resolved values
     * @param diagnostics accumulated diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Scenario(@NotNull XiniSourceGraph graph,
                            @NotNull XiniResolvedSnapshot snapshot,
                            @NotNull List<Diagnostic> diagnostics) {
    }
}
