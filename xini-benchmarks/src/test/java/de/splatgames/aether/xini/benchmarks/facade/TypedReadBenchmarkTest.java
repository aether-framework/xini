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

package de.splatgames.aether.xini.benchmarks.facade;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Runs the typed-read benchmarks once outside JMH.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class TypedReadBenchmarkTest {

    @Test
    @DisplayName("reads the keys of the middle section")
    void readsTheMiddleSection() {
        final TypedReadBenchmark benchmark = new TypedReadBenchmark();
        final TypedReadBenchmark.Loaded state = new TypedReadBenchmark.Loaded();
        state.setUp();

        assertAll(
                () -> assertThat(benchmark.readInt(state)).isEqualTo(8125),
                () -> assertThat(benchmark.readString(state)).isEqualTo("service-125"),
                () -> assertThat(benchmark.readBoolean(state)).isFalse(),
                () -> assertThat(benchmark.readDuration(state)).isEqualTo(Duration.ofSeconds(126)));
    }

    @Test
    @DisplayName("loads the typed fixture without diagnostics")
    void fixtureLoadsWithoutDiagnostics() {
        final XiniLoadResult result = Xini.tryLoad(
                XiniSource.text("typed.xini", BenchmarkInputs.typedText()));

        assertAll(
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.config().keys()).hasSize(1_000),
                () -> assertThat(result.config().sections()).hasSize(250));
    }
}
