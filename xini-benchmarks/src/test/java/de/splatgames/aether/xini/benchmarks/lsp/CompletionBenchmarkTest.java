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
import org.junit.jupiter.params.provider.ValueSource;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the completion benchmarks once outside JMH, on a short file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class CompletionBenchmarkTest {

    @ParameterizedTest
    @ValueSource(strings = {"key", "section", "unit", "type"})
    @DisplayName("every place offers items, before and after an edit")
    void everyPlaceOffers(@NotNull final String site) {
        final CompletionBenchmark.Editor state = new CompletionBenchmark.Editor();
        state.lines = 100;
        state.site = site;
        try {
            state.setUp();
            final CompletionBenchmark benchmark = new CompletionBenchmark();
            assertThat(benchmark.warm(state)).isPositive();
            assertThat(benchmark.afterEdit(state)).isPositive();
            assertThat(benchmark.afterEdit(state)).isPositive();
            benchmark.resolve(state);
        } finally {
            state.tearDown();
        }
    }
}
