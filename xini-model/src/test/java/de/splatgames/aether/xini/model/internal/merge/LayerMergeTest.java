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
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.support.AllocatedBytes;
import de.splatgames.aether.xini.model.support.ProcessorTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies load path order, rank indexing, union limits, and opaque INI names.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LayerMergeTest {

    /**
     * XINI marker shared by fixtures.
     */
    private static final String MARKER = "#xini 1\n";

    @Test
    @DisplayName("paths follow the highest defining file and chains retain ascending ranks")
    void pathAndOccurrenceOrderFollowRanks() {
        final Map<String, String> files = new LinkedHashMap<>();
        files.put("input.xini", MARKER + "#include 'a.xini'\n#include 'b.xini'\nroot = yes\n");
        files.put("a.xini", MARKER + "a-only = 1\nshared = a\n");
        files.put("b.xini", MARKER + "b-only = 2\nshared = b\n");
        final ModelLoads.Load load = ModelLoads.files(files, "input.xini", options -> options);
        final LoadPaths paths = load.evaluator().get(ModelQueries.LOAD_PATHS, load.key());
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final DeclarationChainView shared = new DeclarationChainView(load.evaluator().get(
                XiniModelQueries.DECLARATION_CHAIN, new KeyRef(load.key(), XiniPath.of("shared"))));

        assertAll(
                () -> assertThat(paths.paths()).containsExactly(XiniPath.of("root"), XiniPath.of("b-only"),
                        XiniPath.of("shared"), XiniPath.of("a-only")),
                () -> assertThat(paths.ranks(XiniPath.of("shared"))).containsExactly(0, 1),
                () -> assertThat(snapshot.files()).extracting(XiniFile::name)
                        .containsExactly("mem:/input.xini", "mem:/b.xini", "mem:/a.xini"),
                () -> assertThat(snapshot.find(XiniPath.of("shared")).value().text()).isEqualTo("b"),
                () -> assertThat(shared.resources()).containsExactly("mem:/a.xini", "mem:/b.xini"),
                () -> assertThat(shared.winner()).isEqualTo("mem:/b.xini"));
    }

    @Test
    @DisplayName("a load without visibility rules does not allocate a file-by-file visibility matrix")
    void indexWithoutVisibilityRulesStaysSparseAtFileCeiling() {
        ProcessorTime.within(Duration.ofSeconds(10), () -> AllocatedBytes.within(16L << 20, () -> {
            final LoadPaths paths = LoadPaths.builder(List.of(), Map.of(), false, 65_536).build();

            assertThat(paths.paths()).isEmpty();
        }));
    }

    @Test
    @DisplayName("maxKeys applies once to the distinct union")
    void unionKeyLimitAdmitsExactlyTheBoundary() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'base.xini'\nr1 = 1\nr2 = 2\n",
                "base.xini", MARKER + "b1 = 1\nb2 = 2\n"), "input.xini",
                options -> options.withLimits(options.limits().withMaxKeys(3)));
        final LoadPaths paths = load.evaluator().get(ModelQueries.LOAD_PATHS, load.key());
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(paths.paths()).containsExactly(
                        XiniPath.of("r1"), XiniPath.of("r2"), XiniPath.of("b1")),
                () -> assertThat(paths.isTruncated()).isTrue(),
                () -> assertThat(snapshot.isTruncated()).isTrue(),
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI0040"))
                        .singleElement().satisfies(diagnostic ->
                                assertThat(diagnostic.message().toPlainString())
                                        .isEqualTo("`mem:/base.xini` exceeds the limit of 3 keys")));
    }

    @Test
    @DisplayName("an opaque dotted INI key remains separate and reports its structured XINI neighbor")
    void opaqueIniKeyReportsStructuredNeighbor() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'local.ini'\nserver.http.port = 8080\n",
                "local.ini", "[server]\nhttp.port = 9090\n"), "input.xini", options -> options);
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(snapshot.paths()).containsExactly(
                        XiniPath.of("server", "http", "port"), XiniPath.of("server", "http.port")),
                () -> assertThat(snapshot.find(XiniPath.of("server", "http", "port")).value().text())
                        .isEqualTo("8080"),
                () -> assertThat(snapshot.find(XiniPath.of("server", "http.port")).value().text())
                        .isEqualTo("9090"),
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI1214"))
                        .singleElement().satisfies(diagnostic -> assertAll(
                                () -> assertThat(diagnostic.message().toPlainString())
                                        .contains("http.port", "mem:/local.ini", "server.http.port"),
                                () -> assertThat(diagnostic.labels()).hasSize(2))));
    }

    @Test
    @DisplayName("matching opaque XINI and INI sections merge without an ambiguity warning")
    void quotedXiniSectionMatchesOpaqueIniSection() {
        final ModelLoads.Load load = ModelLoads.files(Map.of(
                "input.xini", MARKER + "#include 'local.ini'\n[\"server.http\"]\nport = 8080\n",
                "local.ini", "[server.http]\nport = 9090\n"), "input.xini", options -> options);
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(snapshot.paths()).containsExactly(XiniPath.of("server.http", "port")),
                () -> assertThat(snapshot.find(XiniPath.of("server.http", "port")).provenance()).hasSize(2),
                () -> assertThat(diagnostics).noneMatch(diagnostic -> diagnostic.code().id().equals("XINI1214")));
    }

    /**
     * Bounded source-free view used by ordering assertions.
     *
     * @param chain declaration chain
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DeclarationChainView(
            @org.jetbrains.annotations.NotNull de.splatgames.aether.xini.model.modifier.DeclarationChain chain) {

        /**
         * Returns occurrence resource names in chain order.
         *
         * @return resource names
         */
        @org.jetbrains.annotations.NotNull
        private java.util.List<String> resources() {
            return this.chain.occurrences().stream().map(declaration -> declaration.resource().toString()).toList();
        }

        /**
         * Returns the winner resource name.
         *
         * @return winner resource name
         */
        @org.jetbrains.annotations.NotNull
        private String winner() {
            return this.chain.winner().resource().toString();
        }
    }
}
