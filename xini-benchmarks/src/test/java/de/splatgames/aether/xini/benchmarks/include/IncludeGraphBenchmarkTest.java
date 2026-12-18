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

package de.splatgames.aether.xini.benchmarks.include;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Runs the include-graph benchmark once outside JMH for every parameter value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class IncludeGraphBenchmarkTest {

    @Test
    @DisplayName("counts the keys of every graph size, twice in a row")
    void snapshotCountsEveryGraphSize() {
        final int[] files = {1, 16, 256};
        final int[] keys = {1, 151, 2551};
        for (int i = 0; i < files.length; i++) {
            final IncludeGraphBenchmark.Graph state = new IncludeGraphBenchmark.Graph();
            state.files = files[i];
            try {
                state.setUp();
                final IncludeGraphBenchmark benchmark = new IncludeGraphBenchmark();
                final int expected = keys[i];
                final int first = benchmark.snapshot(state);
                final int second = benchmark.snapshot(state);
                assertAll(
                        () -> assertThat(state.loader().tryLoad(state.source()).diagnostics()).isEmpty(),
                        () -> assertThat(first).isEqualTo(expected),
                        () -> assertThat(second).isEqualTo(expected));
            } finally {
                state.tearDown();
            }
        }
    }

    @Test
    @DisplayName("tears down harmlessly before setup and refuses the source afterwards")
    void teardownBeforeSetupIsHarmless() {
        final IncludeGraphBenchmark.Graph state = new IncludeGraphBenchmark.Graph();
        assertAll(
                () -> assertThatCode(state::tearDown).doesNotThrowAnyException(),
                () -> assertThatIllegalStateException().isThrownBy(state::source));
    }
}
