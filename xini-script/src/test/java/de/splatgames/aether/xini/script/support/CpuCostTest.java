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

package de.splatgames.aether.xini.script.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * Verifies that a cost is the same whether the clock of the processor time is fine or coarse.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class CpuCostTest {

    /**
     * Nanoseconds by which the clock of Windows advances at once.
     */
    private static final long TICK = 15_625_000L;

    /**
     * Processor time that the simulated work has used.
     */
    private long used;

    @Test
    @DisplayName("work shorter than a step of the clock is repeated until the steps no longer matter")
    void shorterThanAStep() {
        final long cost = CpuCost.of(() -> () -> this.used += 8_108_000L, () -> this.used / TICK * TICK, TICK);

        assertThat(cost).isCloseTo(8_108_000L, within(300_000L));
        assertThat(this.used).isGreaterThanOrEqualTo(32 * TICK);
    }

    @Test
    @DisplayName("work of a few steps is measured as closely, so that two costs compare")
    void aFewStepsLong() {
        final long cost = CpuCost.of(() -> () -> this.used += 70_000_000L, () -> this.used / TICK * TICK, TICK);

        assertThat(cost).isCloseTo(70_000_000L, within(3_000_000L));
    }

    @Test
    @DisplayName("preparing a run does not count")
    void preparingIsFree() {
        final long cost = CpuCost.of(() -> {
            this.used += 1_000_000_000L;
            return () -> this.used += 4_000L;
        }, () -> this.used, 1L);

        assertThat(cost).isEqualTo(4_000L);
    }

    @Test
    @DisplayName("of runs that each span enough steps the fastest counts")
    void fastestOfLongRuns() {
        final long[] lengths = {900_000_000L, 600_000_000L, 800_000_000L};
        final int[] run = {0};

        final long cost = CpuCost.of(() -> () -> this.used += lengths[run[0]++], () -> this.used, TICK);

        assertThat(cost).isEqualTo(600_000_000L);
    }

    @Test
    @DisplayName("a clock that does not advance fails instead of passing every limit")
    void standingClock() {
        assertThatThrownBy(() -> CpuCost.of(() -> () -> { }, () -> 0L, TICK)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("advanced by 0 ns");
    }
}
