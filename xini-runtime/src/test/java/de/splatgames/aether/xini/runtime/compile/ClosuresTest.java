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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that closures copy what they capture and that function values can be passed around.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClosuresTest {

    /**
     * Functions the bodies use.
     */
    @NotNull
    private static final String ITEMS = "fn inc(x: int) -> int { x + 1 }"
            + " fn twice(f: fn(int) -> int, x: int) -> int { f(f(x)) }"
            + " fn adder(n: int) -> fn(int) -> int { |x| x + n }"
            + " fn choose(b: boolean) -> fn(int) -> int { if b { inc } else { |x| x * 10 } }\n";

    @ParameterizedTest(name = "{2}")
    @DisplayName("a call of a function value yields the expected value")
    @CsvSource(delimiter = '~', textBlock = """
            int    ~ 2    ~ let mut k = 1; let f = |x: int| x + k; k = 10; f(1)
            int    ~ 12   ~ let mut k = 1; let f = |x: int| x + k; k = 10; f(1) + k
            int    ~ 33   ~ let a = 3; let f = || { let g = |x: int| x * a; g(10) + a }; f()
            int    ~ 7    ~ let a = 3; let f = |b: int| |c: int| a + b - c; f(5)(1)
            int    ~ 3    ~ let mut a = 1; let f = || { let g = || a; g }; a = 5; f()() + 2
            int    ~ 5    ~ let f = |x: int| { let mut n = x; n += 1; n }; f(1) + f(2)
            int    ~ 6    ~ let a = 1; let f = |a: int| { let b = a; let a = b * 2; a }; f(3)
            int    ~ 3    ~ twice(inc, 1)
            int    ~ 4    ~ let one = 1; twice(|x| x + one, 2)
            int    ~ 15   ~ adder(5)(10)
            int    ~ 21   ~ let f = adder(1); let g = adder(10); f(0) + g(10)
            int    ~ 52   ~ choose(true)(1) + choose(false)(5)
            int    ~ 2    ~ (if 1 == 1 { inc } else { adder(5) })(1)
            int    ~ 9    ~ let f = |_: int, x: int| x; f(1, 9)
            double ~ -0.0 ~ let d = -0.0; let f = || d; f()
            double ~ 3.75 ~ let d = 2.5; let f = |x: double| x + d; f(1.25)
            boolean ~ true ~ let b = true; let f = |x: boolean| x && b; f(true)
            boolean ~ false ~ let b = false; let f = |x: boolean| x && b; f(true)
            string ~ abc  ~ let s = "b"; let f = |x: string, y: string| x + s + y; f("a", "c")
            string ~ a1   ~ let s = "a"; let i = 1; let d = 2.0;let f = || if d == 2.0 && i == 1{s + "1"} else {s}; f()
            ()     ~ ()   ~ let f = |x: int| { }; f(1)
            ()     ~ ()   ~ let f = || { }; f();
            """)
    void yields(@NotNull final String type, @NotNull final String expected, @NotNull final String body) {
        final Program program = Program.of(ITEMS + "fn t() -> " + type + " { " + body + " }");

        assertThat(program.run(ExecutionContext.create())).isEqualTo(expected);
    }
}
