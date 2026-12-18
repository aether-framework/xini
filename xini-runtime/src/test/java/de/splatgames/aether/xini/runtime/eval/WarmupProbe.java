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

import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import org.jetbrains.annotations.NotNull;

/**
 * Program of a fresh JVM that runs a script with every kind of value after the warm-up of an executor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WarmupProbe {

    /**
     * Line between the warm-up and the script.
     */
    @NotNull
    static final String WARM = "== warm ==";

    /**
     * Line before the result of the script.
     */
    @NotNull
    static final String RESULT = "== result ==";

    /**
     * Script that uses numbers, text, lists, maps, structs, enums, options, results and closures.
     */
    @NotNull
    static final String ITEMS = """
            struct Point { x: int, y: int }
            enum Shape { Dot, Line(int) }
            fn size(shape: Shape) -> int { match shape { Shape::Dot => 1, Shape::Line(n) => n } }
            fn find(n: int) -> int? { if n > 0 { Some(n) } else { None } }
            fn half(n: int) -> Result<int, string> { if n % 2 == 0 { Ok(n / 2) } else { Err("odd") } }
            fn early(n: int) -> int { let m = 1 + if n > 2 { return 8 } else { n }; m }
            fn t() -> Map<string, List<string>> {
                let add = |a: int, b: int| a + b;
                let point = Point { x: 1, y: 2 };
                let mut total = add(point.x, point.y);
                for n in [1, 2, 3] { total += n; }
                let wide: long = 5L * 2L;
                let real = 1.5 + 2.0;
                total += size(Shape::Dot) + size(Shape::Line(4));
                total += match find(2) { Some(n) => n, None => 0 };
                total += match half(3) { Ok(n) => n, Err(text) => 1 };
                let known = ["a": 1, "b": 2];
                total += known["b"];
                let mut rounds = 0;
                while true {
                    rounds += 1;
                    if rounds < 3 { continue; }
                    let odd = if rounds % 2 == 1 { rounds } else { break };
                    if odd > 4 { break; }
                }
                let small: u8 = 7;
                let other = Point { x: 1, y: 2 };
                ["a": ["\\{total}", "\\{wide}", "\\{real}", "\\{real > 3.0}"],
                    "b": ["\\{rounds}", "\\{small}", "\\{point.x == other.x}", "\\{early(3)}"]]
            }
            """;

    /**
     * Script that divides by zero below some calls.
     */
    @NotNull
    static final String FAILING = """
            fn deep(n: int) -> int { if n == 0 { 1 / n } else { deep(n - 1) } }
            fn t() -> int { deep(5) }
            """;

    /**
     * Prevents instantiation.
     *
     * @throws AssertionError always
     */
    private WarmupProbe() {
        throw new AssertionError("no instances");
    }

    /**
     * Warms up and runs the script.
     *
     * @param arguments ignored
     */
    public static void main(@NotNull final String[] arguments) {
        final CompiledScript script = TestProgram.compiled(ITEMS);
        final CompiledScript failing = TestProgram.compiled(FAILING);
        final TestProgram program = new TestProgram().key("a", script).key("b", failing);
        try (InProcessExecutor executor = InProcessExecutor.callerThread(program)) {
            final var request = TestProgram.evaluate("a", "b");
            System.out.println(WARM);
            final var response = executor.execute(request);
            System.out.println(RESULT);
            System.out.println(TestProgram.show(response.outcome(0)));
            System.out.println(TestProgram.show(response.outcome(1)));
        }
    }
}
