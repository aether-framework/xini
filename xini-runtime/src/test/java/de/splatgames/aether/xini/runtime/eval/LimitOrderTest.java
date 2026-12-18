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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.value.Charges;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static de.splatgames.aether.xini.runtime.eval.TestProgram.compiled;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.evaluate;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.failure;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.show;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the limit a script reaches first is the one that is reported, on every run and every thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class LimitOrderTest {

    /**
     * Scripts that charge exact numbers, one round at a time.
     *
     * <p>A round of {@code mixed} costs two steps and three units. The key {@code recursive} spends a step and a call
     * level per round. The key {@code growing} asks for strings of 10, 20, 30 and more characters, each of which costs
     * a unit per character.
     */
    @NotNull
    private static final TestProgram PROGRAM = new TestProgram()
            .key("mixed", (context, _) -> {
                for (int round = 0; round < 100; round++) {
                    context.step(2);
                    context.allocate(3);
                }
                return XiniValue.of(1);
            })
            .key("recursive", compiled("fn f(n: int) -> int { if n == 0 { 0 } else { f(n - 1) } }"
                    + " fn t() -> int { f(50) }"))
            .key("growing", (context, environment) -> {
                for (int round = 1; round <= 100; round++) {
                    Charges.string(context, round * 10L, environment.maxLength());
                }
                return XiniValue.of(1);
            });

    @ParameterizedTest(name = "{0}: {1} steps, {2} levels, {3} units, length {4}")
    @DisplayName("of two limits the one reached first is reported, however close the other is")
    @CsvSource({
            // Round 5 needs steps 9 and 10 and the units 13 to 15.
            "mixed,     9,  200, 14,    1000, XINI3011",
            "mixed,     10, 200, 14,    1000, XINI3013",
            "mixed,     11, 200, 15,    1000, XINI3011",
            "mixed,     12, 200, 15,    1000, XINI3013",
            "mixed,     200, 200, 300,  1000, 1",
            "mixed,     199, 200, 300,  1000, XINI3011",
            "mixed,     200, 200, 299,  1000, XINI3013",
            "recursive, 10, 200, 1000,  1000, XINI3011",
            "recursive, 100000, 10, 1000, 1000, XINI3012",
            "growing,   100, 200, 1000000, 39, XINI3013",
            "growing,   100, 200, 1000000, 1000, 1",
    })
    void reportsTheFirst(@NotNull final String key, final long steps, final int depth, final long units,
                         final int length, @NotNull final String expected) {
        assertThat(show(run(key, limits(steps, depth, units, length)))).isEqualTo(expected);
    }

    @Test
    @DisplayName("the length limit and the units of the same string are told apart by the message")
    void separatesLengthFromUnits() {
        // Strings of 10, 20 and 30 characters cost 60 units together.
        assertThat(failure(run("growing", limits(100, 200, 60, 39))).message())
                .isEqualTo("allocation limit exceeded (a string of 40 UTF-16 units is longer than the length limit of"
                        + " 39)");
        assertThat(failure(run("growing", limits(100, 200, 59, 39))).message())
                .isEqualTo("allocation limit exceeded (a request for 30 units exceeds what is left of the limit of 59"
                        + " units)");
        assertThat(failure(run("growing", limits(100, 200, 60, 40))).message())
                .isEqualTo("allocation limit exceeded (a request for 40 units exceeds what is left of the limit of 60"
                        + " units)");
    }

    @Test
    @DisplayName("eight threads get the same report a hundred times each")
    void isTheSameOnEveryThread() throws Exception {
        final ExecutorService threads = Executors.newFixedThreadPool(8);
        try {
            final List<Future<List<String>>> results = new ArrayList<>();
            for (int thread = 0; thread < 8; thread++) {
                results.add(threads.submit(() -> {
                    final List<String> seen = new ArrayList<>();
                    for (int round = 0; round < 100; round++) {
                        seen.add(show(run("mixed", limits(9, 200, 14, 1_000))));
                        seen.add(show(run("mixed", limits(10, 200, 14, 1_000))));
                        seen.add(show(run("recursive", limits(100_000, 10, 1_000, 1_000))));
                    }
                    return seen;
                }));
            }
            for (final Future<List<String>> result : results) {
                final List<String> seen = result.get(60, TimeUnit.SECONDS);
                assertThat(seen).hasSize(300);
                for (int index = 0; index < 300; index += 3) {
                    assertThat(seen.subList(index, index + 3)).containsExactly("XINI3011", "XINI3013", "XINI3012");
                }
            }
        } finally {
            threads.shutdownNow();
        }
    }

    @Test
    @DisplayName("with a deadline that has already passed only the step limit may be reported instead")
    void competesWithTheDeadline() {
        final TestProgram program = new TestProgram().key("loop", compiled("fn t() -> int { loop { } }"));
        try (InProcessExecutor executor = InProcessExecutor.callerThread(program)) {
            for (int round = 0; round < 100; round++) {
                assertThat(show(executor.execute(evaluate("loop").withLimits(ScriptLimits.defaults()
                        .withMaxSteps(2_000).withDeadline(Duration.ofNanos(1)))).single()))
                        .isIn("XINI3011", "XINI3015");
            }
        }
    }

    /**
     * Returns limits whose deadline no test reaches.
     *
     * @param steps greatest number of steps
     * @param depth greatest call depth
     * @param units greatest number of allocation units
     * @param length greatest length
     * @return the limits
     */
    @NotNull
    private static ScriptLimits limits(final long steps, final int depth, final long units, final int length) {
        return ScriptLimits.defaults().withMaxSteps(steps).withMaxCallDepth(depth).withMaxAllocationUnits(units)
                .withMaxLength(length).withDeadline(Duration.ofMinutes(10));
    }

    /**
     * Evaluates a key on the shared evaluation threads.
     *
     * @param key key
     * @param limits limits
     * @return its outcome
     */
    @NotNull
    private static ScriptOutcome run(@NotNull final String key, @NotNull final ScriptLimits limits) {
        final ExecutionRequest request = evaluate(key).withLimits(limits);
        try (InProcessExecutor executor = InProcessExecutor.create(PROGRAM)) {
            return executor.execute(request).single();
        }
    }
}
