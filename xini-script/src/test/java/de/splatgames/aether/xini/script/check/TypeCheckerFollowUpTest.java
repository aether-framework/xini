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

package de.splatgames.aether.xini.script.check;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that a mistake is reported once: an open value that met a report is never reported again as one that
 * cannot be inferred, and a field or a key is reported by one diagnostic only.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerFollowUpTest {
    private static final String DECLARATIONS = "fn f(a: int) -> int = a;"
            + " struct Point { x: int, y: int }"
            + " enum Sink { Console, File(string, int), Syslog { host: string } }";

    @NotNull
    private static CheckSupport.Outcome check(@NotNull final String parameters, @NotNull final String body) {
        return CheckSupport.bodyWith(DECLARATIONS, parameters, "int", body);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("a mistake in or around an open value is exactly one report")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            @@ ~ let q = [] ?? 5; 0 ~ XINI2307
            @@ ~ let xs = []; let q = xs ?? 5; 0 ~ XINI2307
            @@ ~ let q = (None, 1)[0]; 0 ~ XINI2307
            @@ ~ let q = [].foo; 0 ~ XINI2209
            @@ ~ let q = None.foo; 0 ~ XINI2209
            @@ ~ let q = (None, 1).5; 0 ~ XINI2209
            @@ ~ let xs = []; let q = xs.foo; 0 ~ XINI2209
            @@ ~ nope([]); 0 ~ XINI2201
            @@ ~ nope(None); 0 ~ XINI2201
            @@ ~ gone::x([]); 0 ~ XINI2513
            @@ ~ Sink::Nope([]); 0 ~ XINI2209
            @@ ~ let xs = []; nope(xs); 0 ~ XINI2201
            @@ ~ f(1, []); 0 ~ XINI2305
            @@ ~ let xs = []; f(1, xs); 0 ~ XINI2305
            @@ ~ let xs = []; xs(1); 0 ~ XINI2306
            @@ ~ None([]); 0 ~ XINI2306
            @@ ~ Sink::Console([]); 0 ~ XINI2208
            @@ ~ Sink::Syslog([]); 0 ~ XINI2208
            @@ ~ Point { x: 1, y: 2, z: [] }; 0 ~ XINI2310
            @@ ~ Nope { a: None }; 0 ~ XINI2201
            @@ ~ nope = []; 0 ~ XINI2201
            @@ ~ Point { x: 1, yy: 2 }; 0 ~ XINI2310
            @@ ~ let q: Map<double, int> = [:]; 0 ~ XINI2315
            @@ ~ let q: Map<List<int>, int> = [:]; 0 ~ XINI2315
            @@ ~ let q: List<Map<List<int>, int>> = []; 0 ~ XINI2315
            @@ ~ let a = [[]]; a[0][0] ?? 1; 0 ~ XINI2304
            @@ ~ let h = |a0| { a0[0] = 1; }; 0 ~ XINI2311
            @@ ~ let h = |a0| { a0.x = 1; }; 0 ~ XINI2311
            @@ ~ let h = |a0| { a0 = 1; }; 0 ~ XINI2311
            @@ ~ let h = |a0| { a0 += 1; }; 0 ~ XINI2311
            @@ ~ let h = |a0| { a0.push(1); }; 0 ~ XINI2304
            @@ ~ let xs = []; xs[0] = 1; 0 ~ XINI2311
            @@ ~ let xs = []; xs = [1]; 0 ~ XINI2311
            @@ ~ let xs = []; xs.push(1); 0 ~ XINI2311
            @@ ~ let t = ([], [1]); t.1.push(2); 0 ~ XINI2311
            @@ ~ let t = ([], [1]); t.1[0] = 2; 0 ~ XINI2311
            @@ ~ let mut xs = []; let h = || { xs[0] = 1; }; 0 ~ XINI2312
            @@ ~ let mut xs = []; let h = || { xs = [1]; }; 0 ~ XINI2312
            @@ ~ let mut xs = []; let h = || { xs.push(1); }; 0 ~ XINI2312
            """)
    void reportsOnce(@NotNull final String parameters, @NotNull final String body, @NotNull final String code) {
        final CheckSupport.Outcome outcome = check(parameters, body);

        assertThat(outcome.errors()).containsExactly(code);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a value that never yields checks clean")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            let q = Ok(return 1); 0 ~ XINI2304
            let q = Err(return 1); 0 ~ XINI2304
            let q = Some(return 1); 0 ~ XINI2304
            let q = (return 1) << 2; 0 ~ XINI2304
            let q = 1 << (return 1); 0 ~ XINI2304
            let q = (return 1) + 2; 0 ~ XINI2304
            """)
    void acceptsNever(@NotNull final String body, @NotNull final String ignored) {
        assertThat(check("", body).errors()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a field without a value or a name is reported by the syntax only")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            let q = Point { x: , y: 2 }; 0 ~ 0
            let q = Point { "x": 1, y: 2 }; 0 ~ 0
            let q = Point { x: 1, yy: 2 }; 0 ~ 1
            """)
    void reportsNoMissingField(@NotNull final String body, final int fieldReports) {
        assertThat(check("", body).errors().stream().filter("XINI2310"::equals).count()).isEqualTo(fieldReports);
    }

    @org.junit.jupiter.api.Test
    @DisplayName("a value that does not fit gets no help that would not help")
    void givesNoHelpForALiteralThatCannotWrap() {
        final CheckSupport.Prepared prepared = CheckSupport.prepare(
                CheckSupport.wrap(DECLARATIONS, "", "int", "let p: string? = 1 + 2; 0"), CheckSupport.NAME,
                de.splatgames.aether.nodes.control.Budget.builder().build());

        CheckSupport.check(prepared);

        assertThat(prepared.diagnostics().snapshot().all()).isNotEmpty().allSatisfy(item ->
                assertThat(item.notes().toString()).doesNotContain("Some("));
    }
}
