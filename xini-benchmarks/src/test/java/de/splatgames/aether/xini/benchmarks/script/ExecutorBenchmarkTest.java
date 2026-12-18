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

import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.eval.ComputedCells;
import de.splatgames.aether.xini.runtime.eval.InProcessExecutor;
import de.splatgames.aether.xini.runtime.eval.ScriptProgram;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Runs the executor benchmarks once outside JMH, on the shared pool and on the caller thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class ExecutorBenchmarkTest {

    @Test
    @DisplayName("evaluates the answer 42 as an integer on both executors, first and memoised, twice")
    void bothExecutorsEvaluateTheAnswer() {
        for (final String executor : new String[]{"pool", "caller"}) {
            final ExecutorBenchmark.Wired state = new ExecutorBenchmark.Wired();
            state.executor = executor;
            try {
                state.setUp();
                final ExecutorBenchmark benchmark = new ExecutorBenchmark();
                assertAll(
                        () -> assertThat(state.program().hasErrors()).isFalse(),
                        () -> assertAnswer(benchmark.firstRead(state)),
                        () -> assertAnswer(benchmark.firstRead(state)),
                        () -> assertAnswer(benchmark.memoisedRead(state)),
                        () -> assertAnswer(benchmark.memoisedRead(state)));
            } finally {
                state.tearDown();
            }
        }
    }

    @Test
    @DisplayName("closing pool executors never stops the shared pool")
    void closingPoolExecutorsKeepsThePool() {
        final ExecutorBenchmark.Wired state = new ExecutorBenchmark.Wired();
        state.executor = "pool";
        try {
            state.setUp();
            final ScriptProgram program = state.program();
            for (int i = 0; i < 20_000; i++) {
                InProcessExecutor.create(program).close();
            }
            assertAnswer(new ExecutorBenchmark().firstRead(state));
        } finally {
            state.tearDown();
        }
    }

    @Test
    @DisplayName("memoised cells answer from the settled value")
    void memoisedCellsAreSettled() {
        final ExecutorBenchmark.Wired state = new ExecutorBenchmark.Wired();
        state.executor = "caller";
        try {
            state.setUp();
            final ComputedCells cells = state.settledCells();
            assertThat(cells.isSettled(ExecutorBenchmark.ANSWER)).isTrue();
        } finally {
            state.tearDown();
        }
    }

    @Test
    @DisplayName("rejects an unknown executor name")
    void rejectsUnknownExecutor() {
        final ExecutorBenchmark.Wired state = new ExecutorBenchmark.Wired();
        state.executor = "virtual";
        try {
            assertThatIllegalArgumentException().isThrownBy(state::setUp);
        } finally {
            state.tearDown();
        }
    }

    @Test
    @DisplayName("tears down harmlessly before setup and twice")
    void teardownBeforeSetupIsHarmless() {
        final ExecutorBenchmark.Wired state = new ExecutorBenchmark.Wired();
        assertAll(
                () -> assertThatCode(state::tearDown).doesNotThrowAnyException(),
                () -> assertThatCode(state::tearDown).doesNotThrowAnyException(),
                () -> assertThatIllegalStateException().isThrownBy(state::program));
    }

    private static void assertAnswer(@NotNull final ScriptOutcome outcome) {
        assertThat(outcome).isInstanceOfSatisfying(ScriptOutcome.Value.class, value -> assertAll(
                () -> assertThat(value.value().kind()).isEqualTo(XiniValueKind.INTEGER),
                () -> assertThat(value.value().text()).isEqualTo("42")));
    }
}
