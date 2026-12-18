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
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies class-path include identities and the configured prefix jail.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IncludeClasspathConformanceTest {

    /**
     * Class-loader member prefix used by every fixture.
     */
    private static final String PREFIX = "classpath-include/config";

    @Test
    @DisplayName("relative includes stay on the class path")
    void relativeIncludesStayOnTheClassPath() {
        final Scenario scenario = load("input.xini");

        assertThat(scenario.graph().documents()).hasSize(3);
        assertThat(scenario.graph().documents())
                .allSatisfy(document -> assertThat(Objects.requireNonNull(document.image()).resource().scheme())
                        .isEqualTo("classpath"));
        assertThat(scenario.graph().documents())
                .extracting(document -> Objects.requireNonNull(document.image()).resource().canonical())
                .allSatisfy(identity -> assertThat(identity).startsWith("classpath:/" + PREFIX + "/"));
        assertThat(scenario.diagnostics()).isEmpty();
    }

    @Test
    @DisplayName("an absolute request from a class-path resource is denied and linted")
    void absoluteRequestFromClasspathIsDenied() {
        final Scenario scenario = load("absolute.xini");

        assertThat(codes(scenario)).containsExactly("XINI1415", "XINI1404");
        assertThat(scenario.graph().documents()).hasSize(1);
    }

    @Test
    @DisplayName("a parent request cannot leave the configured class-path prefix")
    void parentOfPrefixIsDenied() {
        final Scenario scenario = load("parent.xini");

        assertThat(codes(scenario)).containsExactly("XINI1404");
        assertThat(scenario.graph().documents()).hasSize(1);
    }

    /**
     * Loads one class-path root through the explicit-prefix resolver form.
     *
     * @param root root name relative to the configured prefix
     * @return completed graph and diagnostics
     * @throws AssertionError if the fixture root cannot be resolved
     */
    @NotNull
    private static Scenario load(@NotNull final String root) {
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
        final ClassLoader loader = Objects.requireNonNull(
                IncludeClasspathConformanceTest.class.getClassLoader(), "test class loader");
        final ResourceResolver resolver = XiniResolvers.classpath(loader, PREFIX, decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup lookup = resources.resolve(root, null);
        if (!(lookup instanceof ResourceLookup.Found found)) {
            throw new AssertionError("class-path fixture not found: " + root + " -> " + lookup);
        }
        final LoadKey key = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
                .build();
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
        evaluator.get(XiniModelQueries.MODEL_CHECK, key);
        final List<Diagnostic> diagnostics = evaluator.accumulated(
                XiniModelQueries.MODEL_CHECK, key, Accumulator.DIAGNOSTICS);
        return new Scenario(graph, diagnostics);
    }

    /**
     * Returns diagnostic codes in emission order.
     *
     * @param scenario completed load
     * @return exact code identifiers
     */
    @NotNull
    private static List<String> codes(@NotNull final Scenario scenario) {
        return scenario.diagnostics().stream().map(diagnostic -> diagnostic.code().id()).toList();
    }

    /**
     * Holds graph and diagnostic values for one class-path load.
     *
     * @param graph source graph
     * @param diagnostics accumulated diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Scenario(@NotNull XiniSourceGraph graph, @NotNull List<Diagnostic> diagnostics) {
    }
}
