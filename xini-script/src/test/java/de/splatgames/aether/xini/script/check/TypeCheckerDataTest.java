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

import de.splatgames.aether.nodes.control.Budget;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies lists, maps, tuples, optionals, results, {@code ??} and access to parts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerDataTest {
    private static final String DECLARATIONS = "fn opt(a: int) -> int? = Some(a);"
            + " fn res(a: int) -> Result<int, string> = Ok(a);";

    @NotNull
    private static CheckSupport.Outcome check(@NotNull final String parameters, @NotNull final String result,
                                              @NotNull final String body) {
        return CheckSupport.bodyWith(DECLARATIONS, parameters, result, body);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("composite literals take their type from their parts")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            @@ ~ List<long> ~ [80, 443L] ~ [long:80, long:443]
            @@ ~ List<List<long>> ~ [[1], [2L]] ~ [[long:1], [long:2]]
            @@ ~ List<int> ~ [1, 2] ~ [int:1, int:2]
            @@ ~ Map<string, int> ~ ["a": 1, "b": 2] ~ {string:a = int:1, string:b = int:2}
            @@ ~ Map<int, List<double>> ~ [1: [1.5]] ~ {int:1 = [double:1.5]}
            n: int ~ (int, string) ~ (n, "a") ~ (n, string:a)
            @@ ~ (int, (int, boolean)) ~ (1, (2, true)) ~ (int:1, (int:2, boolean:true))
            @@ ~ int? ~ Some(5) ~ Some(int:5)
            @@ ~ (int?)? ~ Some(Some(5)) ~ Some(Some(int:5))
            xs: List<int> ~ int ~ xs[0] ~ xs[int:0]
            m: Map<string, long> ~ long ~ m["a"] ~ m[string:a]
            t: (int, (string, long)) ~ string ~ t.1.0 ~ t.1.0
            a: int?, b: int? ~ int ~ a ?? b ?? 3 ~ (a ?? (b ?? int:3))
            a: int?, b: int? ~ int? ~ a ?? b ~ (a ?? b)
            a: long? ~ long ~ a ?? 3 ~ (a ?? long:3)
            a: (int?)? ~ int? ~ a ?? Some(1) ~ (a ?? Some(int:1))
            a: (int?)? ~ (int?)? ~ a ?? Some(Some(1)) ~ (a ?? Some(Some(int:1)))
            a: int? ~ int? ~ a ?? None ~ (a ?? None)
            r: Result<int, string> ~ int ~ r ?? 7 ~ (r ?? int:7)
            r: Result<int, string>, q: Result<int, string> ~ Result<int, string> ~ r ?? q ~ (r ?? q)
            a: int? ~ int ~ a ?? { 4 } ~ (a ?? Block)
            """)
    void typesValues(@NotNull final String parameters, @NotNull final String type, @NotNull final String value,
                     @NotNull final String expected) {
        final CheckSupport.Outcome outcome = check(parameters, "int", "let v = " + value + "; 0");

        assertThat(outcome.errors()).isEmpty();
        assertThat(CheckSupport.letValue(outcome, 0).type().name()).isEqualTo(type);
        assertThat(CheckSupport.data(CheckSupport.letValue(outcome, 0))).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("each wrong part is one report at the part")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            @@ ~ let v = [1, "a"]; 0 ~ 14 ~ XINI2301 ~ mismatched types: expected `int`, found `string`
            @@ ~ let xs = []; 0 ~ 6 ~ XINI2304 ~ cannot infer the type of `xs`; add an annotation
            @@ ~ let m = [:]; 0 ~ 6 ~ XINI2304 ~ cannot infer the type of `m`; add an annotation
            @@ ~ let n = None; 0 ~ 6 ~ XINI2304 ~ cannot infer the type of `n`; add an annotation
            @@ ~ let r = Ok(1); 0 ~ 6 ~ XINI2304 ~ cannot infer the type of `r`; add an annotation
            @@ ~ let xs = [nope]; 0 ~ 12 ~ XINI2201 ~ cannot find `nope` in this scope
            @@ ~ let xs = [nope]; let s = "a" + xs[0]; 0 ~ 12 ~ XINI2201 ~ cannot find `nope` in this scope
            @@ ~ let xs = [nope]; let i = xs[0] + 1; 0 ~ 12 ~ XINI2201 ~ cannot find `nope` in this scope
            @@ ~ let p: int? = 5; 0 ~ 16 ~ XINI2301 ~ mismatched types: expected `int?`, found `int`
            @@ ~ let m = [1.5: "x"]; 0 ~ 11 ~ XINI2315 ~ `double` cannot be a map key
            @@ ~ let m = [[1]: "x"]; 0 ~ 11 ~ XINI2315 ~ `List<int>` cannot be a map key
            @@ ~ let t: (int, int) = (1, 2, 3); 0 ~ 22 ~ XINI2301 ~ \
            mismatched types: expected `(int, int)`, found `(int, int, int)`
            @@ ~ let t: (int, string) = (1, 2); 0 ~ 29 ~ XINI2301 ~ mismatched types: expected `string`, found `int`
            t: (int, int) ~ t.2 ~ 4 ~ XINI2209 ~ no field or method `2` on type `(int, int)`
            t: (int, int) ~ t.00 ~ 4 ~ XINI2209 ~ no field or method `00` on type `(int, int)`
            n: int ~ n.cores ~ 4 ~ XINI2209 ~ no field, method or unit `cores` on type `int`
            s: string ~ let c = s[0]; 0 ~ 10 ~ XINI2307 ~ operator `[]` is not defined for `string`
            xs: List<int> ~ xs["a"] ~ 5 ~ XINI2301 ~ mismatched types: expected `int`, found `string`
            m: Map<string, int> ~ m[1] ~ 4 ~ XINI2301 ~ mismatched types: expected `string`, found `int`
            n: int ~ n ?? 1 ~ 2 ~ XINI2307 ~ operator `??` is not defined for `int`
            a: int? ~ a ?? "x" ~ 7 ~ XINI2301 ~ mismatched types: expected `int`, found `string`
            @@ ~ let v = Some(); 0 ~ 10 ~ XINI2305 ~ `Some` takes 1 arguments, found 0
            @@ ~ let v = Ok; 0 ~ 10 ~ XINI2305 ~ `Ok` takes 1 arguments, found 0
            @@ ~ let v = Err(1, 2); 0 ~ 10 ~ XINI2305 ~ `Err` takes 1 arguments, found 2
            @@ ~ let v = [[], [1], "a"]; 0 ~ 20 ~ XINI2301 ~ mismatched types: expected `List<int>`, found `string`
            @@ ~ let xs = []; let y = xs[0].a; 0 ~ 23 ~ XINI2304 ~ \
            cannot infer the type of `expression`; add an annotation
            @@ ~ let xs = []; let y = xs[0]; 0 ~ 6 ~ XINI2304 ~ cannot infer the type of `xs`; add an annotation
            """)
    void reportsMistakes(@NotNull final String parameters, @NotNull final String body, final int column,
                         @NotNull final String code, @NotNull final String message) {
        final CheckSupport.Outcome outcome = check(parameters, "int", body);

        assertThat(outcome.errors()).containsExactly(code);
        assertThat(outcome.first(code).message()).isEqualTo(message);
        assertThat(outcome.first(code).column()).isEqualTo(column);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("an expectation, a later use or an operand that never yields settles the type")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            @@ ~ let mut xs = []; xs = [1L]; 0
            @@ ~ let mut r = Ok(1); r = Err("a"); 0
            @@ ~ let mut m = [:]; m = ["a": 1]; 0
            @@ ~ let xs: List<int> = []; 0
            @@ ~ let r: Result<long, string> = Ok(1); 0
            @@ ~ let r: Result<long, string> = Err("a"); 0
            @@ ~ let o: long? = Some(1); 0
            @@ ~ let o: int? = None; 0
            @@ ~ let xs: List<int?> = [Some(1), None]; 0
            @@ ~ let t: (long, u8) = (1, 2); 0
            @@ ~ let t: (int, int) = (return 1, 2); 0
            @@ ~ let t: List<string> = [return 1]; 0
            @@ ~ let t: Map<string, int> = ["a": return 1]; 0
            @@ ~ let t: string = Some(return 1); 0
            xs: List<int> ~ let t: string = xs[return 1]; 0
            @@ ~ let t: string = (return 1) ?? 2; 0
            @@ ~ let t: string = (return 1).name; 0
            a: int? ~ a ?? return 3
            @@ ~ let Some = 1; Some
            @@ ~ let t: string = opt(return 1); 0
            @@ ~ let xs = []; let s: string = "a" + xs[0]; 0
            @@ ~ let xs = []; let n: long = xs[0] + 1; 0
            @@ ~ opt(1) ?? 2
            @@ ~ res(1) ?? 2
            """)
    void acceptsBodies(@NotNull final String parameters, @NotNull final String body) {
        assertThat(check(parameters, "int", body).errors()).isEmpty();
    }

    @Test
    @DisplayName("a value is never wrapped silently; the help shows the constructor")
    void suggestsSome() {
        final CheckSupport.Prepared prepared = CheckSupport.prepare(
                CheckSupport.wrap("", "", "int", "let p: int? = 5; p ?? 0"), CheckSupport.NAME,
                Budget.builder().build());

        CheckSupport.check(prepared);

        assertThat(prepared.diagnostics().snapshot().all()).hasSize(1);
        assertThat(prepared.diagnostics().snapshot().all().getFirst().notes().toString()).contains("write `Some(5)`");
    }

    @Test
    @DisplayName("None is no function")
    void rejectsACallOfNone() {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "int", "let v = None(1); 0");

        assertThat(outcome.errors()).containsExactly("XINI2306");
        assertThat(outcome.first("XINI2306").column()).isEqualTo(10);
    }
}
