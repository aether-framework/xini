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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirPattern;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Verifies which arm of a {@code match} runs, what is evaluated on the way, and that every form has its value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MatchTest {

    /**
     * Items the bodies use.
     */
    @NotNull
    private static final String ITEMS = "fn one(x: int) -> int { x } fn yes(x: int) -> boolean { x > 0 }"
            + " fn never() -> never { loop { } } fn opt(x: int) -> int? { if x > 0 { Some(x) } else { None } }"
            + " fn pick(n: int) -> string { match n { 1 => \"a\", x if yes(x) => \"b\", _ => \"c\" } }"
            + " fn leave(n: int) -> int { 1 + match n { 1 => return 7, _ => 2 } }\n";

    @ParameterizedTest(name = "{1}")
    @DisplayName("a match has the value of its first fitting arm, in every position")
    @CsvSource(delimiter = '~', textBlock = """
            int     ~ match 2 { 1 => 10, 2 => 20, _ => 30 }                        ~ 20
            int     ~ 1 + match 3 { 1 => 10, 2 => 20, _ => 30 }                    ~ 31
            int     ~ match 1 { x => x + 1 }                                       ~ 2
            double  ~ match true { true => 1.5, false => 2.5 }                     ~ 1.5
            double  ~ 1.0 + match false { true => 1.5, false => 2.5 }              ~ 3.5
            boolean ~ match 'a' { 'a' => true, _ => false }                        ~ true
            boolean ~ !match 'b' { 'a' => true, _ => false }                       ~ true
            string  ~ match "x" { "y" => "a", _ => "b" }                           ~ b
            string  ~ "c" + match "y" { "y" => "a", _ => "b" }                     ~ ca
            ()      ~ match 1 { _ => { } }                                         ~ ()
            ()      ~ let v = match 1 { 2 => { }, _ => { } }; v                    ~ ()
            int     ~ let mut n = 0; match 1 { 1 => { n = 5; }, _ => { n = 6; } } n ~ 5
            int     ~ match 1 { 1 => 2, _ => 3 }; 4                                ~ 4
            int     ~ match 1 { 1 => return 2, _ => return 3 }                     ~ 2
            int     ~ 1 + match 2 { 1 => return 2, _ => return 3 }                 ~ 3
            int     ~ 1 + match 2 { 1 => return 2, _ => 5 }                        ~ 6
            int     ~ match (return 4) { 1 => 2, _ => 3 }                          ~ 4
            int     ~ 1 + match (return 4) { 1 => 2, _ => 3 }                      ~ 4
            int     ~ match (return 4) { }                                         ~ 4
            int     ~ match 1 { 1 => match 2 { 2 => 3, _ => 4 }, _ => 5 }          ~ 3
            int     ~ match match 1 { 1 => 2, _ => 4 } { 2 => 3, _ => 5 }          ~ 3
            string  ~ pick(1) + pick(2) + pick(0)                                  ~ abc
            int     ~ leave(1) * 10 + leave(2)                                     ~ 73
            int     ~ loop { match 1 { 1 => { break 3; }, _ => { } } }             ~ 3
            int     ~ loop { let v = 1 + match 1 { 1 => break 3, _ => 4 }; }       ~ 3
            """)
    void yieldsTheFirstFittingArm(@NotNull final String type, @NotNull final String body,
                                  @NotNull final String expected) {
        assertThat(Program.of(ITEMS + "fn t() -> " + type + " { " + body + " }").run(ExecutionContext.create()))
                .isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the tested value is evaluated once, a guard only after its pattern matched, a body only when chosen")
    @CsvSource(delimiter = '~', textBlock = """
            match one(3) { 1 => 1, 2 => 2, 3 => 3, _ => 4 }                        ~ 3 ~ 1
            match one(3) { 1 if yes(1) => 1, 3 if yes(0) => 2, 3 if yes(1) => 5, _ => one(4) } ~ 5 ~ 3
            match 3 { x if yes(x - 5) => one(x), x if yes(x) => x + 1, x => 0 }    ~ 4 ~ 2
            match 3 { x if x > 5 => x, x if x > 2 => x * 2, _ => 0 }               ~ 6 ~ 0
            let mut l = 0; match { l += 1; 2 } { 2 if { l *= 5; false } => l, x if { l += 3; x > 1 } => l, _ => 0 } ~8~0
            let mut n = 5; match n { x if { n = 9; x > 7 } => 1, 5 => n, _ => 3 }  ~ 9 ~ 0
            """)
    void evaluatesNothingTwice(@NotNull final String body, @NotNull final String expected, final long steps) {
        Program.of(ITEMS + "fn t() -> int { " + body + " }").requireCharges(expected, steps, 0);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("if let and while let bind only where the pattern matches, and anew each turn")
    @CsvSource(delimiter = '~', textBlock = """
            if let Some(x) = opt(3) { x } else { 0 }                                             ~ 3
            if let Some(x) = opt(0) { x } else { 9 }                                             ~ 9
            1 + if let Some(x) = opt(3) { x } else { 0 }                                         ~ 4
            if let 1 = 2 { return 1; } 0                                                         ~ 0
            if let 1 = 2 { 1 } else if let x = 5 { x } else { 0 }                                ~ 5
            let mut n = 3; let mut s = 0; while let Some(x) = opt(n) { s = s * 10 + x; n -= 1; } s ~ 321
            while let 1 = 2 { } 0                                                                ~ 0
            let mut n = 0; loop { n += 1; if let Some(x) = opt({ break }) { n = 9; } } n         ~ 1
            let f = |n: int?| if let Some(x) = n { x } else { 0 }; f(opt(4))                     ~ 4
            let x = 1; if let Some(x) = opt(2) { if let Some(x) = opt(x + 1) { x } else { 0 } } else { x } ~ 3
            """)
    void bindsWhereThePatternMatches(@NotNull final String body, @NotNull final String expected) {
        assertThat(Program.of(ITEMS + "fn t() -> int { " + body + " }").run(ExecutionContext.create()))
                .isEqualTo(expected);
    }

    @Test
    @DisplayName("a match no arm of which fits is an error of the compiler, not of the script")
    void failsWithoutAnArm() {
        final HirExpr one = new HirExpr.Literal(XiniValue.of(1), CheckType.INT, CompileSupport.SPAN);
        final HirPattern two = new HirPattern.Literal(XiniValue.of(2), CheckType.INT, CompileSupport.SPAN);
        final HirExpr match = new HirExpr.Match(one, List.of(new HirExpr.Match.Arm(two, null, one,
                CompileSupport.SPAN)), CheckType.INT, CompileSupport.SPAN);

        assertThatIllegalStateException().isThrownBy(() -> CompileSupport.run(match))
                .withMessage("no arm of a match fits its value");
    }
}
