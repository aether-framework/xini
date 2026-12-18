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

import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the inclusive model path-depth bound at its default boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MaxPathDepthLimitTest {

    /**
     * Thirty-two literal path segments.
     */
    private static final String[] SEGMENTS = IntStream.range(0, 32)
            .mapToObj(index -> "s" + index)
            .toArray(String[]::new);

    /**
     * One entry at the default path-depth boundary.
     */
    private static final String INPUT = String.join(".", SEGMENTS) + " = 1\n";

    @Test
    @DisplayName("thirty-two path segments complete at the default bound")
    void defaultBoundAcceptsThirtyTwoSegments() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", INPUT);
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());

        assertThat(snapshot.paths()).containsExactly(XiniPath.of(SEGMENTS));
        assertThat(snapshot.isTruncated()).isFalse();
    }

    @Test
    @DisplayName("a bound of thirty-one reports the thirty-two-segment path")
    void thirtyFirstBoundReportsLimit() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", INPUT,
                options -> options.withSyntaxLimits(options.syntaxLimits().withMaxPathDepth(31)));
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(snapshot.paths()).isEmpty();
        assertThat(snapshot.isTruncated()).isTrue();
        assertThat(diagnostics).filteredOn(diagnostic -> diagnostic.code().id().equals("XINI0040"))
                .singleElement().satisfies(diagnostic ->
                        assertThat(diagnostic.message().toPlainString())
                                .isEqualTo("`mem:/app.xini` exceeds the limit of 31 path segments"));
    }
}
