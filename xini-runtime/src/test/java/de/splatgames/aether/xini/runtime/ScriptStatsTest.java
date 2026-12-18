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

package de.splatgames.aether.xini.runtime;

import de.splatgames.aether.nodes.runtime.EvaluationStats;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable script accounting values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptStatsTest {

    @Test
    @DisplayName("explicit counters are retained literally")
    void createsExplicitStats() {
        final ScriptStats stats = ScriptStats.of(17L, 3, 29L, 0L, Duration.ofMillis(5L));

        assertAll(
                () -> assertThat(stats.steps()).isEqualTo(17L),
                () -> assertThat(stats.maxCallDepth()).isEqualTo(3),
                () -> assertThat(stats.allocationUnits()).isEqualTo(29L),
                () -> assertThat(stats.outputChars()).isZero(),
                () -> assertThat(stats.elapsed()).isEqualTo(Duration.ofMillis(5L)));
    }

    @Test
    @DisplayName("framework counters convert without changing units")
    void convertsFrameworkStats() {
        final EvaluationStats framework = new EvaluationStats(7L, 2, 11L, 13L, Duration.ofNanos(19L));

        assertThat(ScriptStats.from(framework))
                .isEqualTo(ScriptStats.of(7L, 2, 11L, 13L, Duration.ofNanos(19L)));
    }

    @Test
    @DisplayName("the absent-counter marker is shared and zero-valued")
    void exposesSharedNone() {
        assertAll(
                () -> assertThat(ScriptStats.none()).isSameAs(ScriptStats.none()),
                () -> assertThat(ScriptStats.none())
                        .isEqualTo(ScriptStats.of(0L, 0, 0L, 0L, Duration.ZERO)));
    }

    @Test
    @DisplayName("negative counters and elapsed time are rejected")
    void rejectsNegativeState() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptStats.of(-1L, 0, 0L, 0L, Duration.ZERO))
                        .withMessage("steps must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptStats.of(0L, -1, 0L, 0L, Duration.ZERO))
                        .withMessage("maxCallDepth must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptStats.of(0L, 0, -1L, 0L, Duration.ZERO))
                        .withMessage("allocationUnits must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptStats.of(0L, 0, 0L, -1L, Duration.ZERO))
                        .withMessage("outputChars must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptStats.of(0L, 0, 0L, 0L, Duration.ofNanos(-1L)))
                        .withMessage("elapsed must not be negative: PT-0.000000001S"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ScriptStats.of(0L, 0, 0L, 0L, null))
                        .withMessage("elapsed"),
                () -> assertThatNullPointerException().isThrownBy(() -> ScriptStats.from(null))
                        .withMessage("stats"));
    }

    @Test
    @DisplayName("equality and hash include each counter and elapsed time")
    void hasStructuralValueSemantics() {
        final ScriptStats baseline = ScriptStats.of(1L, 2, 3L, 4L, Duration.ofNanos(5L));
        final ScriptStats equal = ScriptStats.of(1L, 2, 3L, 4L, Duration.ofNanos(5L));

        assertAll(
                () -> assertThat(baseline).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(baseline).isNotEqualTo(null),
                () -> assertThat(baseline.hashCode()).isNotEqualTo(
                        ScriptStats.of(2L, 2, 3L, 4L, Duration.ofNanos(5L)).hashCode()),
                () -> assertThat(baseline.hashCode()).isNotEqualTo(
                        ScriptStats.of(1L, 3, 3L, 4L, Duration.ofNanos(5L)).hashCode()),
                () -> assertThat(baseline.hashCode()).isNotEqualTo(
                        ScriptStats.of(1L, 2, 4L, 4L, Duration.ofNanos(5L)).hashCode()),
                () -> assertThat(baseline.hashCode()).isNotEqualTo(
                        ScriptStats.of(1L, 2, 3L, 5L, Duration.ofNanos(5L)).hashCode()),
                () -> assertThat(baseline.hashCode()).isNotEqualTo(
                        ScriptStats.of(1L, 2, 3L, 4L, Duration.ofNanos(6L)).hashCode()));
    }

    @Test
    @DisplayName("string form lists every counter without script data")
    void hasLiteralStringForm() {
        assertThat(ScriptStats.of(17L, 3, 29L, 0L, Duration.ofMillis(5L))).hasToString(
                "ScriptStats[steps=17, maxCallDepth=3, allocationUnits=29, outputChars=0, elapsed=PT0.005S]");
    }
}
