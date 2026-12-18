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

package de.splatgames.aether.xini.runtime.load;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.time.Duration;
import java.util.EnumSet;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that a memoised read equals a fresh evaluation: random configurations of data keys and computed keys that
 * read them statically and through {@code root.get}, over random sequences of changed data keys.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MemoPropertyTest {

    /**
     * Number of configurations.
     */
    private static final int CONFIGURATIONS = 40;

    /**
     * States of each configuration: the first and the ones after a change.
     */
    private static final int STATES = 4;

    /**
     * Processor time all configurations may spend.
     */
    @NotNull
    private static final Duration PROCESSOR_TIME = Duration.ofSeconds(30L);

    /**
     * Processor time of the threads.
     */
    @NotNull
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    @Test
    @Timeout(value = 120, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("after every change every key read through the cells equals a fresh evaluation, and cells are kept")
    void memoisedEqualsFresh() {
        final Set<MemoOracle.Reached> reached = EnumSet.noneOf(MemoOracle.Reached.class);
        final long before = THREADS.getCurrentThreadCpuTime();
        for (int seed = 0; seed < CONFIGURATIONS; seed++) {
            final MemoConfiguration.Choices choices = new MemoConfiguration.RandomChoices(new Random(seed));
            reached.addAll(MemoOracle.check(MemoConfiguration.plain(choices), choices, STATES, "seed " + seed));
        }
        final Duration spent = Duration.ofNanos(THREADS.getCurrentThreadCpuTime() - before);

        assertThat(reached).containsExactlyInAnyOrder(MemoOracle.Reached.VALUE, MemoOracle.Reached.HIT,
                MemoOracle.Reached.KEPT, MemoOracle.Reached.OVERLAID);
        assertThat(spent).isLessThan(PROCESSOR_TIME);
    }
}
