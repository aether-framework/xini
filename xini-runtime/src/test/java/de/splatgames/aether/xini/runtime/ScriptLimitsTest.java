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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies finite immutable script limits and their boundary values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptLimitsTest {

    @Test
    @DisplayName("ordinary and strict presets have literal finite values")
    void exposesPresets() {
        assertAll(
                () -> assertThat(ScriptLimits.defaults().maxSteps()).isEqualTo(1_000_000L),
                () -> assertThat(ScriptLimits.defaults().maxCallDepth()).isEqualTo(200),
                () -> assertThat(ScriptLimits.defaults().maxAllocationUnits()).isEqualTo(16_777_216L),
                () -> assertThat(ScriptLimits.defaults().maxLength()).isEqualTo(1_048_576),
                () -> assertThat(ScriptLimits.defaults().deadline()).isEqualTo(Duration.ofSeconds(5L)),
                () -> assertThat(ScriptLimits.strict().maxSteps()).isEqualTo(100_000L),
                () -> assertThat(ScriptLimits.strict().maxCallDepth()).isEqualTo(32),
                () -> assertThat(ScriptLimits.strict().maxAllocationUnits()).isEqualTo(1_048_576L),
                () -> assertThat(ScriptLimits.strict().maxLength()).isEqualTo(131_072),
                () -> assertThat(ScriptLimits.strict().deadline()).isEqualTo(Duration.ofSeconds(1L)));
    }

    @Test
    @DisplayName("numeric setters accept documented bounds and reject values below them")
    void validatesNumericBounds() {
        assertAll(
                () -> assertThat(ScriptLimits.defaults().withMaxSteps(1L).maxSteps()).isEqualTo(1L),
                () -> assertThat(ScriptLimits.defaults().withMaxSteps(Long.MAX_VALUE).maxSteps())
                        .isEqualTo(Long.MAX_VALUE),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptLimits.defaults().withMaxSteps(0L))
                        .withMessage("maxSteps must be in [1, 9223372036854775807]: 0"),
                () -> assertThat(ScriptLimits.defaults().withMaxAllocationUnits(1L).maxAllocationUnits())
                        .isEqualTo(1L),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptLimits.defaults().withMaxAllocationUnits(0L))
                        .withMessage("maxAllocationUnits must be in [1, 9223372036854775807]: 0"));
    }

    @Test
    @DisplayName("depth and length setters enforce implementation ceilings")
    void validatesIntegerCeilings() {
        assertAll(
                () -> assertThat(ScriptLimits.defaults().withMaxCallDepth(100_000).maxCallDepth())
                        .isEqualTo(100_000),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptLimits.defaults().withMaxCallDepth(100_001))
                        .withMessage("maxCallDepth must be in [1, 100000]: 100001"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptLimits.defaults().withMaxCallDepth(0))
                        .withMessage("maxCallDepth must be in [1, 100000]: 0"),
                () -> assertThat(ScriptLimits.defaults().withMaxLength(2_147_483_639).maxLength())
                        .isEqualTo(2_147_483_639),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptLimits.defaults().withMaxLength(Integer.MAX_VALUE))
                        .withMessage("maxLength must be in [1, 2147483639]: 2147483647"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptLimits.defaults().withMaxLength(0))
                        .withMessage("maxLength must be in [1, 2147483639]: 0"));
    }

    @Test
    @DisplayName("deadline accepts one nanosecond through one hour")
    void validatesDeadlineBounds() {
        assertAll(
                () -> assertThat(ScriptLimits.defaults().withDeadline(Duration.ofNanos(1L)).deadline())
                        .isEqualTo(Duration.ofNanos(1L)),
                () -> assertThat(ScriptLimits.defaults().withDeadline(Duration.ofHours(1L)).deadline())
                        .isEqualTo(Duration.ofHours(1L)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptLimits.defaults().withDeadline(Duration.ZERO))
                        .withMessage("deadline must be in [PT0.000000001S, PT1H]: PT0S"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptLimits.defaults().withDeadline(Duration.ofNanos(-1L)))
                        .withMessage("deadline must be in [PT0.000000001S, PT1H]: PT-0.000000001S"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ScriptLimits.defaults().withDeadline(
                                Duration.ofHours(1L).plusNanos(1L)))
                        .withMessage("deadline must be in [PT0.000000001S, PT1H]: PT1H0.000000001S"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ScriptLimits.defaults().withDeadline(null))
                        .withMessage("deadline"));
    }

    @Test
    @DisplayName("with methods return independent immutable values")
    void remainsImmutable() {
        final ScriptLimits original = ScriptLimits.defaults();
        final ScriptLimits changed = original.withMaxSteps(7L);

        assertAll(
                () -> assertThat(changed).isNotSameAs(original),
                () -> assertThat(original.maxSteps()).isEqualTo(1_000_000L),
                () -> assertThat(changed.maxSteps()).isEqualTo(7L));
    }

    @Test
    @DisplayName("value equality and hash include every limit")
    void hasStructuralValueSemantics() {
        final ScriptLimits baseline = ScriptLimits.defaults()
                .withMaxSteps(7L)
                .withMaxCallDepth(8)
                .withMaxAllocationUnits(9L)
                .withMaxLength(10)
                .withDeadline(Duration.ofMillis(11L));
        final ScriptLimits equal = ScriptLimits.defaults()
                .withMaxSteps(7L)
                .withMaxCallDepth(8)
                .withMaxAllocationUnits(9L)
                .withMaxLength(10)
                .withDeadline(Duration.ofMillis(11L));

        assertAll(
                () -> assertThat(baseline).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(baseline).isNotEqualTo(null),
                () -> assertThat(baseline).isNotEqualTo("limits"),
                () -> assertThat(baseline.hashCode()).isNotEqualTo(baseline.withMaxSteps(8L).hashCode()),
                () -> assertThat(baseline.hashCode()).isNotEqualTo(baseline.withMaxCallDepth(9).hashCode()),
                () -> assertThat(baseline.hashCode())
                        .isNotEqualTo(baseline.withMaxAllocationUnits(10L).hashCode()),
                () -> assertThat(baseline.hashCode()).isNotEqualTo(baseline.withMaxLength(11).hashCode()),
                () -> assertThat(baseline.hashCode())
                        .isNotEqualTo(baseline.withDeadline(Duration.ofMillis(12L)).hashCode()));
    }

    @Test
    @DisplayName("string form lists every finite limit")
    void hasLiteralStringForm() {
        assertThat(ScriptLimits.strict()).hasToString(
                "ScriptLimits[maxSteps=100000, maxCallDepth=32, maxAllocationUnits=1048576, "
                        + "maxLength=131072, deadline=PT1S]");
    }
}
