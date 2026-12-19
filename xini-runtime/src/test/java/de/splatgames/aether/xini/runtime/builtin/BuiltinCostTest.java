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

package de.splatgames.aether.xini.runtime.builtin;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies every reviewed built-in cost formula and stable text row.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BuiltinCostTest {

    @Test
    @DisplayName("step formulas produce literal boundary charges with saturation")
    void computesStepCharges() {
        assertAll(
                () -> assertThat(BuiltinCost.Steps.SORT.charge(0L)).isEqualTo(1L),
                () -> assertThat(BuiltinCost.Steps.SORT.charge(1L)).isEqualTo(1L),
                () -> assertThat(BuiltinCost.Steps.SORT.charge(2L)).isEqualTo(3L),
                () -> assertThat(BuiltinCost.Steps.SORT.charge(3L)).isEqualTo(7L),
                () -> assertThat(BuiltinCost.sortCharge(3L, 4L)).isEqualTo(15L),
                () -> assertThat(BuiltinCost.sortCharge(3L, Long.MAX_VALUE)).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(BuiltinCost.Allocation.PAIRS.charge(0L)).isEqualTo(1L),
                () -> assertThat(BuiltinCost.Allocation.PAIRS.charge(3L)).isEqualTo(13L),
                () -> assertThat(BuiltinCost.Allocation.PAIRS.charge(Long.MAX_VALUE)).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(BuiltinCost.Steps.SORT.charge(1_024L)).isEqualTo(10_241L),
                () -> assertThat(BuiltinCost.Steps.SORT.charge(Long.MAX_VALUE)).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(BuiltinCost.Steps.EXPONENT_BITS.charge(0L)).isEqualTo(1L),
                () -> assertThat(BuiltinCost.Steps.EXPONENT_BITS.charge(1L)).isEqualTo(2L),
                () -> assertThat(BuiltinCost.Steps.EXPONENT_BITS.charge(8L)).isEqualTo(5L),
                () -> assertThat(BuiltinCost.Steps.EXPONENT_BITS.charge(4_294_967_295L)).isEqualTo(33L),
                () -> assertThat(BuiltinCost.Steps.PRODUCT.charge(0L)).isEqualTo(1L),
                () -> assertThat(BuiltinCost.Steps.PRODUCT.charge(6L)).isEqualTo(7L),
                () -> assertThat(BuiltinCost.Steps.PRODUCT.charge(Long.MAX_VALUE)).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(BuiltinCost.Steps.WALKED.charge(Long.MAX_VALUE)).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(BuiltinCost.Steps.VALUES.charge(3L)).isEqualTo(4L),
                () -> assertThat(BuiltinCost.Steps.CALLED.charge(0L)).isEqualTo(1L),
                () -> assertThat(BuiltinCost.Steps.CALLED.charge(5L)).isEqualTo(6L),
                () -> assertThat(BuiltinCost.Steps.FLATTENED.charge(5L)).isEqualTo(6L),
                () -> assertThat(BuiltinCost.Steps.CALL.charge(5L)).isEqualTo(1L),
                () -> assertThat(BuiltinCost.Steps.KEYED_SORT.charge(0L)).isEqualTo(1L),
                () -> assertThat(BuiltinCost.Steps.KEYED_SORT.charge(1L)).isEqualTo(2L),
                () -> assertThat(BuiltinCost.Steps.KEYED_SORT.charge(3L)).isEqualTo(10L),
                () -> assertThat(BuiltinCost.keyedSortCharge(3L, 4L)).isEqualTo(18L),
                () -> assertThat(BuiltinCost.Steps.KEYED_SORT.charge(Long.MAX_VALUE)).isEqualTo(Long.MAX_VALUE));
    }

    @Test
    @DisplayName("allocation formulas delegate to the central charge formulas")
    void computesAllocationCharges() {
        assertAll(
                () -> assertThat(BuiltinCost.Allocation.NONE.charge(5L)).isZero(),
                () -> assertThat(BuiltinCost.Allocation.STRING.charge(5L)).isEqualTo(5L),
                () -> assertThat(BuiltinCost.Allocation.LIST.charge(5L)).isEqualTo(6L),
                () -> assertThat(BuiltinCost.Allocation.MAP.charge(3L)).isEqualTo(7L),
                () -> assertThat(BuiltinCost.Allocation.COMPOSITE.charge(3L)).isEqualTo(4L),
                () -> assertThat(BuiltinCost.Allocation.TEXTS.charge(0L)).isEqualTo(1L),
                () -> assertThat(BuiltinCost.Allocation.TEXTS.charge(9L)).isEqualTo(10L),
                () -> assertThat(BuiltinCost.Allocation.TEXTS.charge(Long.MAX_VALUE)).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(BuiltinCost.Allocation.PARSED.charge(0L)).isEqualTo(2L),
                () -> assertThat(BuiltinCost.Allocation.PARSED.charge(9L)).isEqualTo(11L),
                () -> assertThat(BuiltinCost.Allocation.PARSED.charge(Long.MAX_VALUE)).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(BuiltinCost.Allocation.CHANGE.charge(0L)).isEqualTo(1L),
                () -> assertThat(BuiltinCost.Allocation.CHANGE.charge(14L)).isEqualTo(15L),
                () -> assertThat(BuiltinCost.Allocation.CHANGE.charge(15L)).isEqualTo(16L),
                () -> assertThat(BuiltinCost.Allocation.CHANGE.charge(Long.MAX_VALUE)).isEqualTo(16L),
                () -> assertThat(BuiltinCost.Allocation.SHIFTED.charge(3L)).isEqualTo(4L),
                () -> assertThat(BuiltinCost.Allocation.DROPPED.charge(0L)).isZero(),
                () -> assertThat(BuiltinCost.Allocation.DROPPED.charge(1L)).isEqualTo(1L),
                () -> assertThat(BuiltinCost.Allocation.DROPPED.charge(3L)).isEqualTo(5L),
                () -> assertThat(BuiltinCost.Allocation.VALUE.charge(0L)).isEqualTo(5L),
                () -> assertThat(BuiltinCost.Allocation.VALUE.charge(2L)).isEqualTo(11L),
                () -> assertThat(BuiltinCost.Allocation.VALUE.charge(Long.MAX_VALUE)).isEqualTo(Long.MAX_VALUE),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        BuiltinCost.Allocation.MAP.charge(-1L)),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        BuiltinCost.Steps.CONSTANT.charge(-1L)));
    }

    @Test
    @DisplayName("all hundred and thirty-two cost rows have non-blank distinct text")
    void describesAllCombinations() {
        final Set<String> rows = new HashSet<>();
        for (final BuiltinCost.Steps steps : BuiltinCost.Steps.values()) {
            for (final BuiltinCost.Allocation allocation : BuiltinCost.Allocation.values()) {
                final BuiltinCost cost = new BuiltinCost(steps, allocation);
                assertThat(cost.text()).isNotBlank();
                rows.add(cost.text());
            }
        }

        assertThat(rows).hasSize(132);
    }
}
