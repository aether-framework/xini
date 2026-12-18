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

package de.splatgames.aether.xini.runtime.compile;

import de.splatgames.aether.nodes.runtime.AllocationLimitExceeded;
import de.splatgames.aether.nodes.runtime.CallDepthExceeded;
import de.splatgames.aether.nodes.runtime.EvaluationCancelled;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Verifies what calls and closures charge, how much of it, and in which order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ChargesOfCallsTest {

    /**
     * Functions the bodies use.
     */
    @NotNull
    private static final String ITEMS = "fn one(x: int) -> int { x } fn zero() -> int { 0 }"
            + " fn two(x: int) -> int { one(x) + one(x) } fn three(x: int) -> int { two(x) }"
            + " fn pick(a: int, b: int) -> int { a } fn twice(f: fn(int) -> int, x: int) -> int { f(f(x)) }"
            + " fn over(x: int) -> int { 2147483647 + x } fn none() { }"
            + " fn forever(x: int) -> int { forever(x) }\n";

    @ParameterizedTest(name = "{0}")
    @DisplayName("a body passes with exactly the steps, levels and allocation units it needs and no fewer")
    @CsvSource(delimiter = '~', textBlock = """
            1 + 2                                                             ~ 0 ~ 0 ~ 0
            zero()                                                            ~ 1 ~ 1 ~ 0
            one(1)                                                            ~ 1 ~ 1 ~ 0
            one(1) + one(2)                                                   ~ 2 ~ 1 ~ 0
            one(one(one(1)))                                                  ~ 3 ~ 1 ~ 0
            two(1)                                                            ~ 3 ~ 2 ~ 0
            three(1)                                                          ~ 4 ~ 3 ~ 0
            none(); 1                                                         ~ 1 ~ 1 ~ 0
            let f = one; 1                                                    ~ 0 ~ 0 ~ 0
            let f = one; f(1)                                                 ~ 1 ~ 1 ~ 0
            twice(one, 1)                                                     ~ 3 ~ 2 ~ 0
            let f = |x: int| x; 1                                             ~ 0 ~ 0 ~ 1
            let a = 1; let f = |x: int| x + a; f(1)                           ~ 1 ~ 1 ~ 2
            let a = 1; let b = 1.5; let c = "s"; let f = || { let s = c; let d = b; a }; f() ~ 1 ~ 1 ~ 4
            let f = |x: int| x; f(f(1))                                       ~ 2 ~ 1 ~ 1
            twice(|x| x, 1)                                                   ~ 3 ~ 2 ~ 1
            let a = 1; let f = || { let g = || a; g() }; f() + f()            ~ 4 ~ 2 ~ 6
            pick(1, return one(2))                                            ~ 1 ~ 1 ~ 0
            if false { one(1) } else { 1 }                                    ~ 0 ~ 0 ~ 0
            """)
    void chargesExactly(@NotNull final String body, final int steps, final int depth, final int units) {
        final Program program = Program.of(ITEMS + "fn t() -> int { " + body + " }");
        final ExecutionLimits exact = ExecutionLimits.DEFAULTS.withMaxSteps(steps)
                .withMaxCallDepth(Math.max(1, depth)).withMaxAllocationUnits(Math.max(1, units));
        final ExecutionContext context = context(exact);

        program.run(context);

        assertThat(context.stepsUsed()).isEqualTo(steps);
        assertThat(context.allocationUnitsUsed()).isEqualTo(units);
        assertThat(context.depth()).isZero();
        if (steps > 0) {
            assertThatExceptionOfType(StepLimitExceeded.class)
                    .isThrownBy(() -> program.run(context(exact.withMaxSteps(steps - 1))));
        }
        if (depth > 1) {
            assertThatExceptionOfType(CallDepthExceeded.class)
                    .isThrownBy(() -> program.run(context(exact.withMaxCallDepth(depth - 1))));
        }
        if (units > 1) {
            assertThatExceptionOfType(AllocationLimitExceeded.class)
                    .isThrownBy(() -> program.run(context(exact.withMaxAllocationUnits(units - 1))));
        }
    }

    @Test
    @DisplayName("a closure without captures needs one allocation unit")
    void chargesTheSmallestClosure() {
        final Program program = Program.of("fn t() { let f = |x: int| x; }");

        assertThatExceptionOfType(AllocationLimitExceeded.class)
                .isThrownBy(() -> program.run(context(ExecutionLimits.DEFAULTS.withMaxAllocationUnits(0))));
    }

    @Test
    @DisplayName("a call from the host charges like a call in a script")
    void chargesCallsFromTheHost() {
        final Program program = Program.of(ITEMS);
        final CompiledFunction two = ClosureBackend.create(program).compileFunction(program.item("two"));
        final ExecutionContext context = context(ExecutionLimits.DEFAULTS.withMaxSteps(3).withMaxCallDepth(2));

        assertThat(two.call(context, CompileSupport.ENVIRONMENT, List.of(XiniValue.of(4))))
                .isEqualTo(CallOutcome.value(XiniValue.of(8)));
        assertThat(context.stepsUsed()).isEqualTo(3);
        assertThat(context.depth()).isZero();
    }

    @Test
    @DisplayName("the level of a call is charged before its step")
    void chargesTheLevelFirst() {
        final Program program = Program.of(ITEMS + "fn t() -> int { two(1) }");
        final ExecutionContext context = context(ExecutionLimits.DEFAULTS.withMaxSteps(1).withMaxCallDepth(1));

        assertThatExceptionOfType(CallDepthExceeded.class).isThrownBy(() -> program.run(context));
        assertThat(context.stepsUsed()).isEqualTo(1);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("arguments are evaluated from left to right before the call is charged")
    @CsvSource(delimiter = '~', textBlock = """
            pick(1 / z, MAX + 1)                        ~ XINI3002 ~ 0
            pick(MAX + 1, 1 / z)                        ~ XINI3001 ~ 0
            pick(one(1), 1 / z)                         ~ XINI3002 ~ 1
            let f = |a: int, b: int| a; f(1 / z, MAX + 1)  ~ XINI3002 ~ 0
            let f = |a: int, b: int| a; f(MAX + 1, 1 / z)  ~ XINI3001 ~ 0
            (if one(1) / z == 1 { one } else { one })(MAX + 1) ~ XINI3002 ~ 1
            pick(one(1) / z, return 1)                  ~ XINI3002 ~ 1
            """)
    void evaluatesFromLeftToRight(@NotNull final String body, @NotNull final String code, final int steps) {
        final Program program = Program.of(ITEMS + "fn t() -> int { let z = 0; "
                + body.replace("MAX", "2147483647") + " }");
        final ExecutionContext context = ExecutionContext.create();

        assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> program.run(context))
                .satisfies(trap -> assertThat(trap.code().id()).isEqualTo(code));
        assertThat(context.stepsUsed()).isEqualTo(steps);
    }

    @Test
    @DisplayName("a trap gives every level back")
    void releasesLevelsAfterATrap() {
        final Program program = Program.of(ITEMS + "fn t() -> int { twice(over, 1) }");
        final ExecutionContext context = ExecutionContext.create();

        assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> program.run(context));
        assertThat(context.depth()).isZero();
    }

    @Test
    @DisplayName("cancellation ends an endless evaluation as an abort")
    void endsWhenCancelled() {
        final Program program = Program.of(ITEMS + "fn t() -> int { return one(return forever(1)); }");
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withCheckWindow(1).withMaxCallDepth(100)).build();
        context.cancel();

        assertTimeoutPreemptively(Duration.ofSeconds(60), () ->
                assertThatExceptionOfType(EvaluationCancelled.class).isThrownBy(() -> program.run(context)));
    }

    /**
     * Creates a context.
     *
     * @param limits limits of the evaluation
     * @return new context
     */
    @NotNull
    private static ExecutionContext context(@NotNull final ExecutionLimits limits) {
        return ExecutionContext.builder().limits(limits).build();
    }
}
