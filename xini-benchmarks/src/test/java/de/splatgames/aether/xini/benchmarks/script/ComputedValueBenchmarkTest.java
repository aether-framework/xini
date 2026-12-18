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

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.benchmarks.fixture.BenchmarkTexts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Runs the computed-value benchmarks once outside JMH.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class ComputedValueBenchmarkTest {

    @Test
    @DisplayName("loads the answer text without diagnostics and counts both keys, twice")
    void loadCountsBothKeys() {
        final ComputedValueBenchmark.Source state = new ComputedValueBenchmark.Source();
        try {
            state.setUp();
            final ComputedValueBenchmark benchmark = new ComputedValueBenchmark();
            final XiniLoadResult result = state.loader().tryLoad(state.source());
            assertAll(
                    () -> assertThat(result.diagnostics()).isEmpty(),
                    () -> assertThat(benchmark.load(state)).isEqualTo(2),
                    () -> assertThat(benchmark.load(state)).isEqualTo(2));
        } finally {
            state.tearDown();
        }
    }

    @Test
    @DisplayName("loads and reads the computed answer 42, twice")
    void loadAndFirstReadReturnsTheAnswer() {
        final ComputedValueBenchmark.Source state = new ComputedValueBenchmark.Source();
        try {
            state.setUp();
            final ComputedValueBenchmark benchmark = new ComputedValueBenchmark();
            assertAll(
                    () -> assertThat(benchmark.loadAndFirstRead(state)).isEqualTo(42),
                    () -> assertThat(benchmark.loadAndFirstRead(state)).isEqualTo(42));
        } finally {
            state.tearDown();
        }
    }

    @Test
    @DisplayName("reads the memoised answer 42, twice")
    void memoisedReadReturnsTheAnswer() {
        final ComputedValueBenchmark.Loaded state = new ComputedValueBenchmark.Loaded();
        try {
            state.setUp();
            final ComputedValueBenchmark benchmark = new ComputedValueBenchmark();
            assertAll(
                    () -> assertThat(benchmark.memoisedRead(state)).isEqualTo(42),
                    () -> assertThat(benchmark.memoisedRead(state)).isEqualTo(42));
        } finally {
            state.tearDown();
        }
    }

    @Test
    @DisplayName("a loader without the script grant reports the denial and refuses the read")
    void loaderWithoutGrantDenies() {
        final XiniSource source = XiniSource.text("answer.xini", BenchmarkTexts.ANSWER_TEXT);
        final XiniConfig config = Xini.loader().build().load(source);
        assertAll(
                () -> assertThat(Xini.loader().build().tryLoad(source).codes()).contains("XINI0241", "XINI2015"),
                () -> assertThatExceptionOfType(XiniScriptDeniedException.class)
                        .isThrownBy(() -> config.getInt("calc.answer")));
    }

    @Test
    @DisplayName("tears down harmlessly before setup and refuses the config afterwards")
    void teardownBeforeSetupIsHarmless() {
        final ComputedValueBenchmark.Loaded loaded = new ComputedValueBenchmark.Loaded();
        final ComputedValueBenchmark.Source source = new ComputedValueBenchmark.Source();
        assertAll(
                () -> assertThatCode(loaded::tearDown).doesNotThrowAnyException(),
                () -> assertThatCode(source::tearDown).doesNotThrowAnyException(),
                () -> assertThatIllegalStateException().isThrownBy(loaded::config));
    }
}
