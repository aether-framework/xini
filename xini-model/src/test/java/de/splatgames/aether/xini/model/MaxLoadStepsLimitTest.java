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
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies exact load-step boundaries for one section and two entries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MaxLoadStepsLimitTest {
    @Test
    @DisplayName("dotted XINI paths do not add walk steps for their segments")
    void dottedXiniPathsKeepLiteralStepCounts() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "[a.b]\nc.d = 1\n",
                options -> options.withLimits(options.limits().withMaxLoadSteps(3)));
        final FileEntries entries = load.evaluator().get(
                XiniModelQueries.FILE_ENTRIES, new FileKey(load.key(), load.key().root()));
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());

        assertThat(entries.steps()).isEqualTo(2);
        assertThat(snapshot.paths()).containsExactly(XiniPath.of("a", "b", "c", "d"));
        assertThat(snapshot.isTruncated()).isFalse();
    }

    @Test
    @DisplayName("merge steps remain charged after the key limit truncates the walk")
    void chargesMergeAfterKeyLimit() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "a=1\nb=2\nc=3\n",
                options -> options.withLimits(options.limits().withMaxKeys(2).withMaxLoadSteps(3)));
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(snapshot.paths()).isEmpty();
        assertThat(snapshot.isTruncated()).isTrue();
        assertThat(diagnostics).extracting(diagnostic -> diagnostic.message().toPlainString())
                .contains("`mem:/app.ini` exceeds the limit of 2 keys",
                        "`mem:/app.ini` exceeds the limit of 3 load steps");
    }

    @Test
    @DisplayName("skipped over-deep entries do not leave merge steps free")
    void chargesMergeAfterSkippingAnOverDeepEntry() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "a=1\nb=2\nc=3\n[s]\nk=1\n",
                options -> options.withSyntaxLimits(options.syntaxLimits().withMaxPathDepth(1))
                        .withLimits(options.limits().withMaxLoadSteps(5)));
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(snapshot.paths()).isEmpty();
        assertThat(diagnostics).extracting(diagnostic -> diagnostic.message().toPlainString())
                .contains("`mem:/app.ini` exceeds the limit of 1 path segments",
                        "`mem:/app.ini` exceeds the limit of 5 load steps");
    }

    @Test
    @DisplayName("an exceeded value-inference budget ends the entry walk")
    void valueInferenceStepLimitStopsBeforeTheNextEntry() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "a = [1, 2, 3]\nb = 1\nc = 2\n",
                options -> options.withLimits(options.limits().withMaxLoadSteps(3)));
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI0040"))
                .singleElement().extracting(diagnostic -> diagnostic.message().toPlainString())
                .isEqualTo("`mem:/app.xini` exceeds the limit of 3 load steps");
    }

    @Test
    @DisplayName("a step-limited walk does not report a second load-step limit")
    void doesNotInferAKeyLimitFromThePathCount() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "a=1\nb=2\n",
                options -> options.withLimits(options.limits().withMaxKeys(1).withMaxLoadSteps(1)));
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(snapshot.paths()).containsExactly(XiniPath.of("a"));
        assertThat(diagnostics).extracting(diagnostic -> diagnostic.message().toPlainString())
                .containsExactly("`mem:/app.ini` exceeds the limit of 1 load steps");
    }

    @Test
    @DisplayName("per-file work is summed before cross-file merge steps")
    void sumsLoadStepsAcrossFiles() {
        final ModelLoads.Load over = ModelLoads.files(java.util.Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\na=1\nb=2\nc=3\n",
                "base.xini", "#xini 1\nd=4\ne=5\nf=6\n"), "input.xini",
                options -> options.withLimits(options.limits().withMaxLoadSteps(5)));
        final ModelLoads.Load exact = ModelLoads.files(java.util.Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\na=1\n",
                "base.xini", "#xini 1\nb=2\n"), "input.xini",
                options -> options.withLimits(options.limits().withMaxLoadSteps(4)));
        final XiniResolvedSnapshot overSnapshot = over.evaluator().get(XiniModelQueries.SNAPSHOT, over.key());
        final XiniResolvedSnapshot exactSnapshot = exact.evaluator().get(XiniModelQueries.SNAPSHOT, exact.key());
        final var diagnostics = over.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, over.key(), Accumulator.DIAGNOSTICS);

        assertThat(overSnapshot.paths()).isEmpty();
        assertThat(overSnapshot.isTruncated()).isTrue();
        assertThat(exactSnapshot.paths()).containsExactly(XiniPath.of("a"), XiniPath.of("b"));
        assertThat(exactSnapshot.isTruncated()).isFalse();
        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI0040"))
                .singleElement().satisfies(diagnostic -> assertThat(diagnostic.anchorSpan()).isNull());
    }

    @ParameterizedTest(name = "{0} steps keep {1} entries")
    @CsvSource({"5, 2, false, 0", "4, 1, true, 1", "3, 0, true, 1", "2, 1, true, 1"})
    @DisplayName("step boundaries retain only complete accepted work")
    void boundary(final long maximum, final int expectedEntries,
                  final boolean truncated, final int expectedDiagnostics) {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "[s]\na=1\nb=2\n",
                options -> options.withLimits(options.limits().withMaxLoadSteps(maximum)));
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
        assertThat(snapshot.size()).isEqualTo(expectedEntries);
        assertThat(snapshot.isTruncated()).isEqualTo(truncated);
        assertThat(diagnostics).hasSize(expectedDiagnostics);
        if (expectedEntries > 0) {
            assertThat(snapshot.find(XiniPath.of("s", "a"))).isNotNull();
        }
        if (expectedDiagnostics > 0) {
            assertThat(diagnostics.getFirst().code().id()).isEqualTo("XINI0040");
        }
    }
}
