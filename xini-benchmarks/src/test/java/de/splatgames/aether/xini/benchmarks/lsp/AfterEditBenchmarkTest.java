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

package de.splatgames.aether.xini.benchmarks.lsp;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the benchmarks after an edit once outside JMH, on short files.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class AfterEditBenchmarkTest {

    @ParameterizedTest
    @CsvSource({"none, key", "none, type", "none, hover", "none, diagnostics", "block, key", "block, script",
            "block, signature", "block, hover", "many, type", "many, script", "many, signature", "many, diagnostics",
            "block, hints", "many, hints"})
    @DisplayName("every request has an answer after each edit")
    void everyRequestAnswers(@NotNull final String scripts, @NotNull final String request) {
        final AfterEditBenchmark.Editor state = new AfterEditBenchmark.Editor();
        state.lines = 100;
        state.scripts = scripts;
        state.request = request;
        try {
            state.setUp();
            final AfterEditBenchmark benchmark = new AfterEditBenchmark();
            assertThat(benchmark.afterEdit(state)).isPositive();
            assertThat(benchmark.afterEdit(state)).isPositive();
        } finally {
            state.tearDown();
        }
    }
}
