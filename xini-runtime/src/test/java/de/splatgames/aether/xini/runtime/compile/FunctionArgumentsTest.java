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
import de.splatgames.aether.nodes.runtime.GuestFrame;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies the built-in methods that take a function, as scripts call them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FunctionArgumentsTest {

    /**
     * Items the bodies use.
     */
    @NotNull
    private static final String ITEMS = "fn twice(x: int) -> int { x * 2 } fn bad(x: int) -> int { 10 / (x - 2) }"
            + " fn parsed(s: string) -> int? { let n = s.parse<int>().ok()?; Some(n) }"
            + " fn sum(l: List<int>) -> int { l.map(|x| x + 1).fold(0, |a, x| a + x) } ";

    @ParameterizedTest(name = "{1}")
    @DisplayName("a function argument may be a closure, an item function or a stored value, and a body may leave it")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            int ~ [1, 2].map(twice)[1] ~ 4
            int ~ let f = |x: int| x + 1; [1, 2].map(f)[1] ~ 3
            int ~ let f = twice; [1, 2].map(f).fold(0, |a, x| a + x) ~ 6
            int ~ let k = 10; [1, 2].map(|x| x + k)[1] ~ 12
            int ~ [1, 2, 3].map(|x| { if x == 2 { return 0; } x }).fold(0, |a, x| a + x) ~ 4
            int ~ ["1", "x", "3"].map(parsed).filter(|o| o.is_some()).len() ~ 2
            int ~ ["1", "x", "3"].map(|s| -> int? { let n = s.parse<int>().ok()?; Some(n + 1) }).len() ~ 3
            int ~ ["1", "x"].map(|s| s.parse<int>()).filter(|r| r.is_err()).len() ~ 1
            int ~ sum([1, 2]) + sum([3]) ~ 9
            int ~ let mut s = 0; for i in 0..3 { s += [i].map(|x| x * 2)[0]; } s ~ 6
            int ~ let mut xs = [1, 2]; xs.fold({ xs = []; 0 }, |a, x| a + x) + xs.len() ~ 3
            int ~ let mut n = 0; let l = [1, 2, 3].map({ n += 1; |x: int| x }); n * 10 + l.len() ~ 13
            int ~ [[1, 2], [3]].flat_map(|l| l.map(|x| x * 10)).fold(0, |a, x| a + x) ~ 60
            int ~ [3, 1, 2].sorted_by_key(|x| [x].map(|y| -y)[0])[0] ~ 3
            int ~ let e: List<int> = []; e.map(|x| fail("a")).len() ~ 0
            int ~ let e: List<int> = []; e.sorted_by_key(|x| fail("a")).len() ~ 0
            int ~ let r: Result<int, never> = Ok(1); r.map_err(|e| 5).unwrap() ~ 1
            int ~ (None.map(|x: int| fail("a")) ?? 7) ~ 7
            boolean ~ [1, 2].any(|x| x == 1) && [1, 2].all(|x| x > 0) ~ true
            int ~ ["a": 1, "b": 2].filter(|k, v| k == "b").map_values(|v| v * 3)["b"] ~ 6
            """)
    void runsFunctions(@NotNull final String type, @NotNull final String body, @NotNull final String expected) {
        final CompiledScript script = Program.of(ITEMS + "fn t() -> " + type + " { " + body + " }").compile();
        for (int run = 0; run < 2; run++) {
            assertThat(CompileSupport.show(script.evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT)))
                    .isEqualTo(expected);
        }
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("a trap in a function argument keeps its own code and place, and the call is named <closure>")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            XINI3002 ~ 10 / (x - 2) ~ [1, 2].map(|x| 10 / (x - 2)).len()
            XINI3002 ~ 10 / (x - 2) ~ [1, 2].map(bad).len()
            XINI3009 ~ fail("a")    ~ [1].map(|x| fail("a")).len()
            XINI3009 ~ fail("a")    ~ [1].sorted_by_key(|x| fail("a")).len()
            XINI3009 ~ fail("a")    ~ [1].fold(0, |a, x| fail("a"))
            XINI3009 ~ fail("a")    ~ [1].filter(|x| fail("a")).len()
            XINI3009 ~ fail("a")    ~ [1].first().map(|x| fail("a")).unwrap()
            XINI3001 ~ int::MAX + x ~ [1].any(|x| int::MAX + x > 0); 0
            XINI3004 ~ [1][x]       ~ ["a": 5].map_values(|x| [1][x]).len()
            """)
    void keepsTheTrapOfTheFunction(@NotNull final String code, @NotNull final String location,
                                   @NotNull final String body) {
        final Program program = Program.of(ITEMS + "fn t() -> int { " + body + " }");
        final XiniTrap trap = assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> program.compile()
                .evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT)).actual();

        assertThat(trap.code().id()).isEqualTo(code);
        assertThat(program.at(trap.location())).isEqualTo(location);
        assertThat(trap.guestStack().frames().stream().map(GuestFrame::functionName))
                .containsExactly("<closure>", "<main>");
    }

    @Test
    @DisplayName("a function argument cannot assign the variable whose list it runs over")
    void refusesAssignmentInTheFunction() {
        assertThat(Program.of("fn t() -> int { let mut xs = [1]; xs.map(|x| { xs = []; x }).len() }")
                .accepts("t")).isFalse();
        assertThat(Program.of("fn t() -> int { let mut xs = [1]; xs.map(|x| { xs.push(1); x }).len() }")
                .accepts("t")).isFalse();
    }

    @ParameterizedTest(name = "{3}")
    @DisplayName("a function argument charges its calls, each with its own step and body, after its element")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            3     ~ 8  ~ 9  ~ l.map(|x| x * 2).len()
            2     ~ 8  ~ 8  ~ l.filter(|x| x > 1).len()
            6     ~ 7  ~ 5  ~ l.fold(0, |a, x| a + x)
            true  ~ 5  ~ 5  ~ l.any(|x| x == 1)
            false ~ 3  ~ 5  ~ l.all(|x| x == 1)
            1     ~ 6  ~ 7  ~ l.find(|x| x == 1).unwrap()
            3     ~ 14 ~ 9  ~ l.sorted_by_key(|x| -x).len()
            3     ~ 11 ~ 15 ~ l.flat_map(|x| [x]).len()
            4     ~ 4  ~ 9  ~ l.first().map(|x| x + 1).unwrap()
            true  ~ 4  ~ 9  ~ l.first().and_then(|x| Some(x)).is_some()
            """)
    void chargesCalls(@NotNull final String expected, final long steps, final long units,
                      @NotNull final String expression) {
        final String type = expected.equals("true") || expected.equals("false") ? "boolean" : "int";
        Program.of("fn t() -> " + type + " { let l = [3, 1, 2]; " + expression + " }")
                .requireCharges(expected, steps, units);
    }

    @ParameterizedTest(name = "{3}")
    @DisplayName("a function argument of a map charges its calls")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            2 ~ 9 ~ 11 ~ m.map_values(|v| v * 2).len()
            1 ~ 9 ~ 9  ~ m.filter(|k, v| v > 1).len()
            """)
    void chargesMapCalls(@NotNull final String expected, final long steps, final long units,
                         @NotNull final String expression) {
        Program.of("fn t() -> int { let m = [\"a\": 1, \"bc\": 2]; " + expression + " }")
                .requireCharges(expected, steps, units);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("the step of an element comes right before its call, so a trap in the middle leaves an exact count")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            7 ~ 9 ~ [1, 2, 3].map(|x| 10 / (x - 3)).len()
            5 ~ 5 ~ [1, 2, 3].fold(0, |a, x| 10 / (x - 2))
            3 ~ 9 ~ [1, 2, 3].sorted_by_key(|x| 10 / (x - 1)).len()
            5 ~ 5 ~ [1, 2, 3].filter(|x| 10 / (x - 2) > 0).len()
            """)
    void countsUpToTheTrap(final long steps, final long units, @NotNull final String body) {
        final Program program = Program.of("fn t() -> int { " + body + " }");
        final ExecutionContext context = ExecutionContext.create();
        assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> program.compile()
                .evaluate(context, CompileSupport.ENVIRONMENT));
        assertThat(context.stepsUsed()).isEqualTo(steps);
        assertThat(context.allocationUnitsUsed()).isEqualTo(units);
    }
}
