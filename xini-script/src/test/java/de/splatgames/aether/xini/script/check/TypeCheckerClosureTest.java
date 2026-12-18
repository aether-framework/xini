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

import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies closures, function values and calls of values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerClosureTest {
    private static final String DECLARATIONS = "struct Point { x: int, y: int }"
            + " fn twice(f: fn(int) -> int, n: int) -> int = f(f(n));"
            + " fn plain(n: long) -> string = \"a\"; const F: fn(long) -> string = plain;"
            + " fn stop() -> never = loop { }; fn ap(f: fn() -> int) -> int = f();";

    @NotNull
    private static CheckSupport.Outcome check(@NotNull final String parameters, @NotNull final String result,
                                              @NotNull final String body) {
        return CheckSupport.bodyWith(DECLARATIONS, parameters, result, body);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("the uses decide the type of a closure")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            @@ ~ long ~ let f = |x| x + 1; f(2L) ~ fn(long) -> long
            @@ ~ int ~ let f = |x| x + 1; f(2) ~ fn(int) -> int
            @@ ~ long ~ let f = |x| { let y = x + 1; y }; f(2L) ~ fn(long) -> long
            @@ ~ string ~ let f = |s| "a" + s; f("b") ~ fn(string) -> string
            @@ ~ int ~ let f = |x: long| x; 0 ~ fn(long) -> long
            @@ ~ int ~ let f = |x: int| -> long { 1 }; 0 ~ fn(int) -> long
            @@ ~ int ~ let f: fn(u8) -> u8 = |x| x + 1; 0 ~ fn(u8) -> u8
            @@ ~ int ~ let f = || 1; f() ~ fn() -> int
            @@ ~ int ~ let f = |x: int| { if x > 1 { return 2L; } 1 }; 0 ~ fn(int) -> long
            @@ ~ int ~ let f = |x: int, _| x; f(1, 2) ~ fn(int, int) -> int
            @@ ~ int ~ let f = || { loop { } }; 0 ~ fn() -> never
            @@ ~ int ~ let f = plain; 0 ~ fn(long) -> string
            @@ ~ int ~ let f = F; 0 ~ fn(long) -> string
            """)
    void infersClosures(@NotNull final String parameters, @NotNull final String result, @NotNull final String body,
            @NotNull final String expected) {
        final CheckSupport.Outcome outcome = check(parameters, result, body);

        assertThat(outcome.errors()).as(body).isEmpty();
        assertThat(CheckSupport.letValue(outcome, 0).type().name()).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("an expected function type and a called value give their types")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            @@ ~ int ~ twice(|x| x, 3) ~ Call
            @@ ~ string ~ F(1) ~ Constant(long:1)
            @@ ~ string ~ plain(1) ~ Call
            f: fn(u8) -> int ~ int ~ f(1) ~ f(u8:1)
            f: fn(u8) -> int ~ int ~ (f)(1) ~ f(u8:1)
            p: (fn(u8) -> int, int) ~ int ~ (p.0)(1) ~ p.0(u8:1)
            @@ ~ int ~ (|x: int| x)(2) ~ |x| x(int:2)
            """)
    void callsValues(@NotNull final String parameters, @NotNull final String result, @NotNull final String body,
            @NotNull final String expected) {
        final CheckSupport.Outcome outcome = check(parameters, result, body);

        assertThat(outcome.errors()).as(body).isEmpty();
        assertThat(CheckSupport.data(CheckSupport.tail(outcome))).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("a wrong closure or call is one error")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            @@ ~ int ~ let f = |x| x; 0 ~ XINI2304
            @@ ~ int ~ let f = |g| g(1); 0 ~ XINI2304
            @@ ~ int ~ let f = |x| f(x); 0 ~ XINI2201
            @@ ~ int ~ twice(|x, y| x, 3) ~ XINI2301
            @@ ~ int ~ twice(|x| "a", 3) ~ XINI2301
            @@ ~ int ~ let f = |x: int| x; f() ~ XINI2305
            @@ ~ int ~ let f = |x: int| x; f("a") ~ XINI2301
            @@ ~ int ~ let f = |x: int, x: int| x; 0 ~ XINI2203
            @@ ~ int ~ let mut a = 1; let f = || { a = 2; }; a ~ XINI2312
            @@ ~ int ~ let mut a = 1; let f = || { a += 2; }; a ~ XINI2312
            @@ ~ int ~ let mut a = [1]; let f = || { a[0] = 2; }; a[0] ~ XINI2312
            @@ ~ int ~ let a = 1; let f = || { a = 2; }; a ~ XINI2312
            n: int ~ int ~ n(1) ~ XINI2306
            n: int ~ int ~ (n + 1)(|x| x) ~ XINI2306
            """)
    void rejectsClosures(@NotNull final String parameters, @NotNull final String result, @NotNull final String body,
            @NotNull final String expected) {
        final CheckSupport.Outcome outcome = check(parameters, result, body);

        assertThat(outcome.errors()).as(body).containsExactly(expected);
    }

    @Test
    @DisplayName("an unused parameter that stays open is reported at the parameter and nowhere else")
    void reportsOpenParametersOnce() {
        final CheckSupport.Outcome outcome = check("", "int", "let f = |x| x; 0");

        assertThat(outcome.errors()).containsExactly("XINI2304");
        assertThat(outcome.first("XINI2304").message()).contains("`x`");
        assertThat(outcome.first("XINI2304").column()).isEqualTo(11);
    }

    @Test
    @DisplayName("captures are listed in the order of their first read, through every closure in between")
    void listsCaptures() {
        final CheckSupport.Outcome outcome = check("a: int, b: int, c: int", "int",
                "let f = |x: int| { let own = b + a; let g = || own + c + b + x; g() }; f(1)");
        final HirExpr.Closure outer = (HirExpr.Closure) CheckSupport.letValue(outcome, 0);
        final HirExpr.Closure inner = (HirExpr.Closure) CheckSupport.nodes(outer.body()).stream()
                .filter(HirExpr.Closure.class::isInstance).findFirst().orElseThrow();

        assertThat(outcome.codes()).isEmpty();
        assertThat(outer.parameters().stream().map(LocalId::name)).containsExactly("x");
        assertThat(outer.captures().stream().map(LocalId::name)).containsExactly("b", "a", "c");
        assertThat(outer.locals().stream().map(LocalId::name)).containsExactly("x", "own", "g");
        assertThat(inner.captures().stream().map(LocalId::name)).containsExactly("own", "c", "b", "x");
        assertThat(inner.locals()).isEmpty();
    }

    @Test
    @DisplayName("an own mutable local of a closure can be assigned")
    void assignsOwnLocals() {
        assertThat(check("", "int", "let f = || { let mut a = 1; a += 1; a }; f()").codes()).isEmpty();
    }

    @Test
    @DisplayName("a return in a closure belongs to the closure")
    void returnsFromTheClosure() {
        final CheckSupport.Outcome outcome = check("", "int", "let f = || -> string { return \"a\"; }; f(); 0");

        assertThat(outcome.errors()).isEmpty();
        assertThat(check("", "int", "let f = || { return; }; f(); 0").errors()).isEmpty();
    }

    @Test
    @DisplayName("the message of a captured assignment names the local")
    void namesTheCapturedLocal() {
        final CheckSupport.Outcome outcome = check("", "int", "let mut a = 1; let f = || { a = 2; }; a");

        assertThat(outcome.first("XINI2312").message()).contains("`a`");
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("a closure that never ends fits a function type with any result, in either order")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            c: boolean ~ let f = if c { || stop() } else { || 1 }; f()
            c: boolean ~ let f = if c { || 1 } else { || stop() }; f()
            @@ ~ let fs = [|| loop { }, || 1]; (fs[0])()
            @@ ~ let fs = [|| 1, || loop { }]; (fs[0])()
            @@ ~ let mut f = || loop { }; f = || 1; f()
            @@ ~ let mut f = || 1; f = || loop { }; f()
            @@ ~ let f = || loop { }; ap(f)
            @@ ~ ap(|| loop { })
            """)
    void fitsEndlessClosures(@NotNull final String parameters, @NotNull final String body) {
        final CheckSupport.Outcome outcome = check(parameters, "int", body);

        assertThat(outcome.errors()).as(body).isEmpty();
        assertThat(CheckSupport.tail(outcome).type()).isEqualTo(CheckType.INT);
    }

    @Test
    @DisplayName("the call of a closure that never ends is never, and decides the closure")
    void decidesEndlessClosuresAtTheCall() {
        final CheckSupport.Outcome called = check("", "int", "let f = || loop { }; f()");

        assertThat(called.errors()).isEmpty();
        assertThat(CheckSupport.letValue(called, 0).type().name()).isEqualTo("fn() -> never");
        assertThat(CheckSupport.tail(called).type()).isEqualTo(CheckType.NEVER);
        assertThat(check("", "int", "let f = || loop { }; { f(); }").errors()).isEmpty();
        assertThat(check("", "int", "let mut f = || loop { }; f(); f = || 1; 0").errors())
                .containsExactly("XINI2301");
    }
}
