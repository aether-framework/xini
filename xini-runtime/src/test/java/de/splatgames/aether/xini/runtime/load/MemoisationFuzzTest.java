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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.time.Duration;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes memoisation with configurations that trap and have volatile keys: every memoised read equals a fresh
 * evaluation, a trap has a code that the configuration raises, and no view shows a secret.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MemoisationFuzzTest {

    /**
     * Number of fixed configurations.
     */
    private static final int CONFIGURATIONS = 60;

    /**
     * States of each configuration.
     */
    private static final int STATES = 3;

    /**
     * Processor time the fixed configurations may spend.
     */
    @NotNull
    private static final Duration PROCESSOR_TIME = Duration.ofSeconds(30L);

    /**
     * Processor time of the threads.
     */
    @NotNull
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    @FuzzTest(maxDuration = "10s")
    @DisplayName("every configuration of the fuzzer reads memoised as fresh and masks its secrets")
    void runsFuzzedConfigurations(@NotNull final FuzzedDataProvider data) {
        final MemoConfiguration.Choices choices = new MemoConfiguration.FuzzedChoices(data);
        MemoOracle.check(MemoConfiguration.trapping(choices), choices, STATES, "the fuzzer");
    }

    @Test
    @Timeout(value = 120, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("60 fixed configurations reach a value trap, a limit, a cycle, a volatile key and a secret read")
    void runsFixedConfigurations() {
        final Set<MemoOracle.Reached> reached = EnumSet.noneOf(MemoOracle.Reached.class);
        final Map<MemoOracle.Reached, Integer> shares = new EnumMap<>(MemoOracle.Reached.class);
        final long before = THREADS.getCurrentThreadCpuTime();
        for (int seed = 0; seed < CONFIGURATIONS; seed++) {
            final MemoConfiguration.Choices choices = new MemoConfiguration.RandomChoices(new Random(seed));
            final Set<MemoOracle.Reached> own = MemoOracle.check(MemoConfiguration.trapping(choices), choices, STATES,
                    "seed " + seed);
            reached.addAll(own);
            own.forEach(kind -> shares.merge(kind, 1, Integer::sum));
        }
        final Duration spent = Duration.ofNanos(THREADS.getCurrentThreadCpuTime() - before);

        assertThat(reached).containsExactlyInAnyOrder(MemoOracle.Reached.values());
        for (final MemoOracle.Reached kind : MemoOracle.Reached.values()) {
            assertThat(shares.getOrDefault(kind, 0)).as("seeds that reach %s", kind).isGreaterThanOrEqualTo(3);
        }
        assertThat(spent).isLessThan(PROCESSOR_TIME);
    }
}
