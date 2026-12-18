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

package de.splatgames.aether.xini.benchmarks.script;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Runs the parallel first-read benchmark once outside JMH for every reader count.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class ParallelReadBenchmarkTest {

    @Test
    @DisplayName("sums the 64 computed values to 4032 with 1, 4 and 16 readers, twice")
    void everyReaderCountSumsTheValues()
            throws InterruptedException, ExecutionException, TimeoutException {
        for (final int readers : new int[]{1, 4, 16}) {
            final ParallelReadBenchmark.Reads state = new ParallelReadBenchmark.Reads();
            state.readers = readers;
            try {
                state.setUp();
                final ParallelReadBenchmark benchmark = new ParallelReadBenchmark();
                state.loadFresh();
                final long first = benchmark.firstReads(state);
                state.loadFresh();
                final long second = benchmark.firstReads(state);
                assertAll(
                        () -> assertThat(first).isEqualTo(4032L),
                        () -> assertThat(second).isEqualTo(4032L));
            } finally {
                state.tearDown();
            }
        }
    }

    @Test
    @DisplayName("stops its reader pool on teardown")
    void teardownStopsThePool() throws InterruptedException {
        final ParallelReadBenchmark.Reads state = new ParallelReadBenchmark.Reads();
        state.readers = 4;
        final ExecutorService pool;
        try {
            state.setUp();
            pool = state.pool();
        } finally {
            state.tearDown();
        }
        assertAll(
                () -> assertThat(pool.isTerminated()).isTrue(),
                () -> assertThatIllegalStateException().isThrownBy(state::pool));
    }

    @Test
    @DisplayName("tears down harmlessly before setup and refuses reads without a config")
    void teardownBeforeSetupIsHarmless() {
        final ParallelReadBenchmark.Reads state = new ParallelReadBenchmark.Reads();
        assertAll(
                () -> assertThatCode(state::tearDown).doesNotThrowAnyException(),
                () -> assertThatIllegalStateException().isThrownBy(state::config));
    }
}
