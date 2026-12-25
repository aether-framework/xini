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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the quick fix benchmarks once outside JMH, on a short file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class CodeActionBenchmarkTest {

    @Test
    @DisplayName("the caret and the whole file have an action, before and after an edit")
    void offers() {
        final CodeActionBenchmark.Editor state = new CodeActionBenchmark.Editor();
        state.lines = 400;
        try {
            state.setUp();
            final CodeActionBenchmark benchmark = new CodeActionBenchmark();
            assertThat(benchmark.atCaret(state)).isEqualTo(1);
            assertThat(benchmark.afterEdit(state)).isEqualTo(1);
            assertThat(benchmark.fixAll(state)).isEqualTo(1);
        } finally {
            state.tearDown();
        }
    }
}
