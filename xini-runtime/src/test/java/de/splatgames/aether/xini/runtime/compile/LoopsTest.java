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

import de.splatgames.aether.nodes.runtime.EvaluationCancelled;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Verifies loops: their values, what their jumps leave, and that every turn is charged exactly once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LoopsTest {

    /**
     * Functions the bodies use.
     */
    @NotNull
    private static final String ITEMS = "fn one(x: int) -> int { x } fn two(x: int, y: int) -> int { x + y }"
            + " fn refuse(x: int) -> Result<int, string> { if x > 2 { Err(\"e\") } else { Ok(x) } }"
            + " fn nested() -> int { loop { while true { let v = 1 + one(return 7); } } }"
            + " fn failing() -> Result<int, string> { loop { for i in 0..9 { let v = 1 + refuse(i)?; } } }"
            + " fn find(xs: List<int>, x: int) -> int { for i in xs { if i == x { return i; } } -1 }"
            + " fn end() -> int { let mut n = 0; loop { n += 1; if n == 4 { break n * 2; } } }"
            + " fn text() -> string { loop { break \"t\"; } } fn real() -> double { loop { break 1.5; } }"
            + " fn truth() -> boolean { loop { break true; } } fn unit() { loop { break; } }\n";

    @ParameterizedTest(name = "{0}")
    @DisplayName("each turn that runs charges one step, and a limit of one less ends the evaluation")
    @CsvSource(delimiter = '~', textBlock = """
            let mut n = 0; while n < 5 { n += 1; } n                           ~ 5  ~ 5  ~ 0
            while false { } 0                                                  ~ 0  ~ 0  ~ 0
            let mut n = 0; loop { n += 1; if n == 3 { break; } } n             ~ 3  ~ 3  ~ 0
            loop { break 4; }                                                  ~ 4  ~ 1  ~ 0
            let mut n = 0; for i in 0..4 { n += i; } n                         ~ 6  ~ 4  ~ 0
            let mut n = 0; for i in 0..=4 { n += i; } n                        ~ 10 ~ 5  ~ 0
            for i in 4..4 { } 1                                                ~ 1  ~ 0  ~ 0
            for i in 4..=4 { } 1                                               ~ 1  ~ 1  ~ 0
            for i in 5..4 { } 1                                                ~ 1  ~ 0  ~ 0
            for i in 5..=4 { } 1                                               ~ 1  ~ 0  ~ 0
            let mut n = 0; for x in [2, 3, 4] { n = n * 10 + x; } n            ~ 234 ~ 3 ~ 4
            let mut n = 0; for x in [2, 3, 4] { if x == 3 { continue; } n += x; } n ~ 6 ~ 3 ~ 4
            let xs: List<int> = []; for x in xs { } 7                              ~ 7  ~ 0  ~ 1
            let mut n = 0; for (k, v) in ["a": 1, "b": 2] { n = n * 10 + v; } n ~ 12 ~ 4 ~ 11
            let mut n = 0; for _ in ["a": 1, "b": 2] { n += 1; } n             ~ 2  ~ 4  ~ 5
            let mut n = 0; while n < 2 { n += one(1); } n                      ~ 2  ~ 4  ~ 0
            let mut n = 0; for i in 0..2 { for j in 0..3 { n += 1; } } n       ~ 6  ~ 8  ~ 0
            """)
    void chargesEachTurnOnce(@NotNull final String body, @NotNull final String expected, final long steps,
                             final long units) {
        Program.of(ITEMS + "fn t() -> int { " + body + " }").requireCharges(expected, steps, units);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("a loop has the value of its break, wherever break and loop stand")
    @CsvSource(delimiter = '~', textBlock = """
            int     ~ loop { break 3; }                                              ~ 3
            int     ~ 1 + loop { break 3; }                                          ~ 4
            int     ~ 1 + loop { loop { break; } break 1 + loop { break 2; }; }      ~ 4
            int     ~ let v = loop { break one(3); }; v                              ~ 3
            int     ~ loop { break 3; }; 5                                           ~ 5
            int     ~ 1 + loop { let v = 1 + { break 3 }; }                          ~ 4
            int     ~ loop { let v = two(one(1), break 3); }                         ~ 3
            int     ~ loop { let v = one(two(1, if true { break 5; } else { 2 })); } ~ 5
            int     ~ let mut v = 0; loop { v = { break; 1 }; } v                    ~ 0
            double  ~ loop { break 1.5; }                                            ~ 1.5
            double  ~ 1.0 + loop { break 1.5; }                                      ~ 2.5
            boolean ~ loop { break true; }                                           ~ true
            boolean ~ !loop { break true; }                                          ~ false
            string  ~ loop { break "a"; }                                            ~ a
            string  ~ "b" + loop { break "a"; }                                      ~ ba
            ()      ~ loop { break; }                                                ~ ()
            ()      ~ let v = loop { break; }; v                                     ~ ()
            ()      ~ let v = while false { }; v                                     ~ ()
            ()      ~ let v = for i in 0..2 { }; v                                   ~ ()
            ()      ~ loop { break (); }                                             ~ ()
            int     ~ loop { return 8; }                                             ~ 8
            int     ~ 1 + loop { return 8; }                                         ~ 8
            int     ~ loop { return 8; } 9                                           ~ 8
            int     ~ let v = loop { return 8; }; 9                                  ~ 8
            int     ~ loop { break return 8; }                                       ~ 8
            int     ~ 1 + loop { break loop { return 8; }; }                         ~ 8
            int     ~ end() + 1                                                      ~ 9
            string  ~ text()                                                         ~ t
            double  ~ real()                                                         ~ 1.5
            boolean ~ truth()                                                        ~ true
            ()      ~ unit()                                                         ~ ()
            """)
    void yieldsTheValueOfBreak(@NotNull final String type, @NotNull final String body,
                               @NotNull final String expected) {
        assertThat(Program.of(ITEMS + "fn t() -> " + type + " { " + body + " }").run(limited(100)))
                .isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a jump leaves the innermost loop whose body it stands in, and no other")
    @CsvSource(delimiter = '~', textBlock = """
            let mut n = 0; for i in 0..3 { loop { n += 1; break; } n += 10; } n                  ~ 33
            let mut n = 0; for i in 0..3 { loop { n += 1; let v = 1 + { break }; } n += 10; } n  ~ 33
            let mut n = 0; for i in 0..3 { let v = 1 + if i == 1 { continue; } else { 2 }; n += v; } n ~ 6
            let mut n = 0; loop { while { break } { } } n                                        ~ 0
            let mut n = 0; loop { n += 1; while 1 + { break } == 2 { } } n                       ~ 1
            let mut n = 0; loop { n += 1; for x in [1, break] { } } n                            ~ 1
            let mut n = 0; loop { n += 1; for x in 0..{ break } { } } n                          ~ 1
            let mut n = 0; loop { n += 1; for x in { break }..3 { } } n                          ~ 1
            let mut n = 0; for i in 0..3 { while { continue } { } n += 1; } n                    ~ 0
            let mut n = 0; for i in 0..3 { for j in 0..one(continue) { } n += 1; } n             ~ 0
            let mut n = 0; for i in 0..3 { for j in 0..3 { n += two(1, continue); } n += 1; } n  ~ 3
            let mut n = 0; while n < 4 { n += 1; if n == 2 { break; } } n                        ~ 2
            let mut n = 0; for i in 0..3 { let f = || loop { break 2; }; n += f(); } n           ~ 6
            let f = |x: int| { loop { let v = 1 + one(break); } x }; let mut n = 0; for i in 0..3 { n += f(i); } n ~ 3
            let mut n = 0; for i in 0..3 { let f = || { return 2; }; n += 1 + f(); } n           ~ 9
            1 + nested()                                                                         ~ 8
            find([4, 5, 6], 5)                                                                   ~ 5
            find([4, 5, 6], 7)                                                                   ~ -1
            match failing() { Ok(v) => v, Err(e) => 5 }                                          ~ 5
            """)
    void leavesTheInnermostLoop(@NotNull final String body, @NotNull final String expected) {
        assertThat(Program.of(ITEMS + "fn t() -> int { " + body + " }").run(limited(100))).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the iterated value and the ends of a range are evaluated once, from left to right")
    @CsvSource(delimiter = '~', textBlock = """
            let mut xs = [1, 2]; let mut n = 0; for x in xs { xs = [7, 8, 9]; n = n * 10 + x; } n ~ 12
            let mut l = 0; for i in { l = l * 10 + 1; 0 }..{ l = l * 10 + 2; 3 } { } l            ~ 12
            let mut l = 0; for i in { l = l * 10 + 1; 3 }..={ l = l * 10 + 2; 0 } { } l           ~ 12
            let mut e = 3; let mut n = 0; for i in 0..e { e = 9; n += 1; } n                      ~ 3
            let mut l = 0; for x in { l += 1; [1, 2, 3] } { } l                                   ~ 1
            let mut n = 0; for i in 0..3 { let mut i = i; i += 5; n += i; } n                     ~ 18
            let mut n = 0; for (a, (b, c)) in [(1, (2, 3)), (4, (5, 6))] { n = n * 100 + a * b * c; } n ~ 720
            let mut n = 0; for v in ["a": 1] { let (k, x) = v; if k == "a" { n += x; } } n        ~ 1
            """)
    void evaluatesTheIteratedValueOnce(@NotNull final String body, @NotNull final String expected) {
        assertThat(Program.of(ITEMS + "fn t() -> int { " + body + " }").run(limited(100))).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}: {1}")
    @DisplayName("a range may end at the greatest value of its type and is ordered as the type is")
    @CsvSource(textBlock = """
            u8,   254..=255, 2
            u8,   254..255, 1
            u16,  65534..=65535, 2
            u32,  4294967294..=4294967295, 2
            u64,  18446744073709551614..=18446744073709551615, 2
            u64,  9223372036854775807..=9223372036854775809, 3
            u64,  9223372036854775809..9223372036854775807, 0
            i8,   126..=127, 2
            i8,   -128..=-127, 2
            i16,  32766..=32767, 2
            int,  2147483646..=2147483647, 2
            int,  -1..=1, 3
            long, 9223372036854775806..=9223372036854775807, 2
            """)
    void countsUpToTheGreatestValue(@NotNull final String type, @NotNull final String range, final int turns) {
        final String[] ends = range.split("\\.\\.=?", -1);
        final String operator = range.contains("=") ? "..=" : "..";
        Program.of("fn t() -> int { let a: " + type + " = " + ends[0] + "; let b: " + type + " = " + ends[1]
                        + "; let mut n = 0; let mut last = a; for i in a" + operator
                        + "b { n += 1; last = i; } n }")
                .requireCharges(Integer.toString(turns), turns, 0);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a range of characters skips the surrogates")
    @CsvSource(delimiter = '~', textBlock = """
            a        ~ ..  ~ d        ~ 3
            a        ~ ..= ~ d        ~ 4
            \\u{D7FF} ~ ..= ~ \\u{E000} ~ 2
            \\u{D7FF} ~ ..  ~ \\u{E000} ~ 1
            \\u{10FFFE} ~ ..= ~ \\u{10FFFF} ~ 2
            """)
    void skipsSurrogates(@NotNull final String first, @NotNull final String operator, @NotNull final String last,
                         final int turns) {
        Program.of("fn t() -> int { let a: char = \"" + first + "\"; let b: char = \"" + last
                        + "\"; let mut n = 0; for _ in a" + operator + "b { n += 1; } n }")
                .requireCharges(Integer.toString(turns), turns, 0);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a loop without an end stops at the step limit and when it is cancelled")
    @ValueSource(strings = {"loop { }", "while true { continue; }", "loop { let v = 1 + { continue }; }",
            "while true { }", "loop { loop { break; } }", "loop { for i in 0..0 { } }",
            "loop { let v = if let Some(x) = none() { x } else { continue }; }"})
    void neverRunsWithoutALimit(@NotNull final String body) {
        final CompiledScript script = Program.of("fn none() -> int? { None } fn t() { " + body + " }").compile();
        final ExecutionContext cancelled = ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withCheckWindow(1)).build();
        cancelled.cancel();

        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            final ExecutionContext context = limited(1_000);
            assertThatExceptionOfType(StepLimitExceeded.class)
                    .isThrownBy(() -> script.evaluate(context, CompileSupport.ENVIRONMENT));
            assertThatExceptionOfType(EvaluationCancelled.class)
                    .isThrownBy(() -> script.evaluate(cancelled, CompileSupport.ENVIRONMENT));
        });
    }

    @Test
    @DisplayName("a compiled loop keeps nothing between evaluations, on one thread or several")
    void keepsNoState() throws Exception {
        final CompiledScript script = Program.of(ITEMS + "fn t() -> int { let mut n = 0; for i in 0..1000 {"
                + " n += match i { 3 => { continue }, 900 => { break }, x => loop { break x; } }; } n }").compile();
        final Callable<String> run = () -> CompileSupport.show(
                script.evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT));
        final ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            final List<Future<String>> results = new ArrayList<>();
            for (int index = 0; index < 8; index++) {
                results.add(workers.submit(run));
            }
            for (final Future<String> result : results) {
                assertThat(result.get(60, TimeUnit.SECONDS)).isEqualTo("404547");
            }
        } finally {
            workers.shutdownNow();
        }
        assertThat(run.call()).isEqualTo("404547");
    }

    @Test
    @DisplayName("a jump outside of every loop and a break of another type are argument errors")
    void refusesMisplacedJumps() {
        final HirExpr one = new HirExpr.Break(new HirExpr.Unit(CompileSupport.SPAN), CompileSupport.SPAN);
        final HirExpr.Block body = new HirExpr.Block(List.of(), one, CheckType.NEVER, CompileSupport.SPAN);

        for (final HirExpr jump : List.of(one, new HirExpr.Continue(CompileSupport.SPAN))) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> CompileSupport.compile(CompileSupport.body(List.of(), jump, CheckType.NEVER)))
                    .withMessage("a jump stands outside of every loop");
        }
        assertThatIllegalArgumentException().isThrownBy(() -> CompileSupport.run(
                        new HirExpr.Loop(body, CheckType.INT, CompileSupport.SPAN)))
                .withMessage("a loop of the type int ends with ()");
    }

    /**
     * Creates a context.
     *
     * @param steps greatest number of steps
     * @return new context
     */
    @NotNull
    private static ExecutionContext limited(final long steps) {
        return ExecutionContext.builder().limits(ExecutionLimits.DEFAULTS.withMaxSteps(steps)).build();
    }
}
