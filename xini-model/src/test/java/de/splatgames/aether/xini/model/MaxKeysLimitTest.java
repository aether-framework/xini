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
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the distinct-key limit at and one below the input count.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MaxKeysLimitTest {
    @Test
    @DisplayName("dotted XINI keys consume one distinct-key slot each")
    void dottedXiniKeysCountAsSingleKeys() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "a.b = 1\na.c = 2\n",
                options -> options.withLimits(options.limits().withMaxKeys(1)));
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(snapshot.paths()).containsExactly(XiniPath.of("a", "b")),
                () -> assertThat(snapshot.hasSection(XiniPath.of("a"))).isTrue(),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI0005", "XINI0040"));
    }

    @Test
    @DisplayName("key-limit truncation retains earlier section declarations and ordinals")
    void truncationRetainsReadSections() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "[a]\nx = 1\n[b]\ny = 2\n",
                options -> options.withLimits(options.limits().withMaxKeys(1)));
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());

        assertAll(
                () -> assertThat(snapshot.isTruncated()).isTrue(),
                () -> assertThat(snapshot.sectionDeclarations()).extracting(declaration -> declaration.path())
                        .containsExactly(XiniPath.of("a"), XiniPath.of("b")),
                () -> assertThat(snapshot.sectionDeclarations()).extracting(declaration -> declaration.ordinal())
                        .containsExactly(0, 1));
    }

    @Test
    @DisplayName("three keys complete under three and truncate under two")
    void boundary() {
        final String text = "a=1\nb=2\nc=3\n";
        final ModelLoads.Load complete = ModelLoads.load("app.ini", text,
                options -> options.withLimits(options.limits().withMaxKeys(3)));
        final ModelLoads.Load truncated = ModelLoads.load("app.ini", text,
                options -> options.withLimits(options.limits().withMaxKeys(2)));
        final XiniResolvedSnapshot completeSnapshot = complete.evaluator().get(
                XiniModelQueries.SNAPSHOT, complete.key());
        final XiniResolvedSnapshot truncatedSnapshot = truncated.evaluator().get(
                XiniModelQueries.SNAPSHOT, truncated.key());
        final var diagnostics = truncated.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, truncated.key(), Accumulator.DIAGNOSTICS);
        assertAll(
                () -> assertThat(completeSnapshot.size()).isEqualTo(3),
                () -> assertThat(completeSnapshot.isTruncated()).isFalse(),
                () -> assertThat(truncatedSnapshot.paths()).containsExactly(
                        de.splatgames.aether.xini.model.path.XiniPath.of("a"),
                        de.splatgames.aether.xini.model.path.XiniPath.of("b")),
                () -> assertThat(truncatedSnapshot.isTruncated()).isTrue(),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI0040"),
                () -> assertThat(diagnostics.getFirst().message().toPlainString())
                        .isEqualTo("`mem:/app.ini` exceeds the limit of 2 keys"),
                () -> assertThat(diagnostics.getFirst().notes())
                        .extracting(note -> note.message().toPlainString())
                        .contains("raise the limit with `LoadLimits.withMaxKeys(int)`"));
    }

    @Test
    @DisplayName("duplicate occurrences do not consume distinct keys or repeat the limit diagnostic")
    void duplicatesDoNotConsumeTheDistinctKeyLimit() {
        final ModelLoads.Load duplicates = ModelLoads.load("app.ini", "a=1\na=2\na=3\n",
                options -> options.withLimits(options.limits().withMaxKeys(1)));
        final ModelLoads.Load overLimit = ModelLoads.load("app.ini", "a=1\nb=2\nc=3\nd=4\n",
                options -> options.withLimits(options.limits().withMaxKeys(1)));
        final XiniResolvedSnapshot duplicateSnapshot = duplicates.evaluator().get(
                XiniModelQueries.SNAPSHOT, duplicates.key());
        final var diagnostics = overLimit.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, overLimit.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(duplicateSnapshot.find(de.splatgames.aether.xini.model.path.XiniPath.of("a"))
                        .provenance()).hasSize(3),
                () -> assertThat(duplicateSnapshot.isTruncated()).isFalse(),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI0040"));
    }

    @Test
    @DisplayName("the key limit counts distinct paths across all file layers")
    void unionBoundaryAcrossFiles() {
        final ModelLoads.Load load = ModelLoads.files(java.util.Map.of(
                "input.xini", "#xini 1\n#include 'base.xini'\nr1=1\nr2=2\n",
                "base.xini", "#xini 1\nb1=1\nb2=2\n"), "input.xini",
                options -> options.withLimits(options.limits().withMaxKeys(3)));
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(snapshot.paths()).containsExactly(
                        XiniPath.of("r1"), XiniPath.of("r2"), XiniPath.of("b1")),
                () -> assertThat(snapshot.isTruncated()).isTrue(),
                () -> assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI0040"))
                        .singleElement().satisfies(diagnostic ->
                                assertThat(diagnostic.message().toPlainString())
                                        .isEqualTo("`mem:/base.xini` exceeds the limit of 3 keys")));
    }
}
