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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the types of {@code match}, the values it leaves over and the arms that are never chosen.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerMatchTest {
    private static final String DECLARATIONS = "enum Env { Dev, Prod } enum Nothing { }"
            + " enum Shape { Dot, Line(int), Box { w: int, h: int } } fn stop() -> never = loop { };";
    private static final String PARAMETERS = "env: Env, b: u8, n: int, l: long, s: string, tls: boolean,"
            + " legacy: boolean, opt: int?, r: Result<int, string>, shape: Shape, c: char, x: double";

    @NotNull
    private static CheckSupport.Outcome check(@NotNull final String result, @NotNull final String body) {
        return CheckSupport.bodyWith(DECLARATIONS, PARAMETERS, result, body);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("a match that covers every value has no diagnostic")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            int ~ match env { Env::Dev => 1, Env::Prod => 4 }
            int ~ match (env) { Env::Dev | Env::Prod => 1 }
            string ~ match b { 0 ..= 127 => "low", 128 ..= 255 => "high" }
            string ~ match (tls, legacy) { (false, _) => "none", (true, true) => "a", (true, false) => "b" }
            string ~ match opt { Some(0) => "zero", Some(n) => "n=\\{n}", None => "absent" }
            int ~ match r { Ok(v) => v, Err(_) => 0 }
            int ~ match shape { Shape::Dot => 0, Shape::Line(a) => a, Shape::Box { w, .. } => w }
            int ~ match c { "a" => 1, "b" ..= "z" => 2, _ => 3 }
            int ~ match n { -1 => 1, all @ 0 ..= 9 => all, _ => 3 }
            int ~ match s { "a" if tls => 1, "a" => 2, _ => 3 }
            int ~ match x { -1.5 => 1, _ => 3 }
            int ~ match () { () => 1 }
            """)
    void acceptsCompleteMatches(@NotNull final String result, @NotNull final String body) {
        assertThat(check(result, body).diagnostics()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a match that leaves values over is one XINI2401 that names them")
    @CsvSource(delimiter = '~', quoteCharacter = '|', textBlock = """
            match env { Env::Dev => 1 } ~ `Env::Prod`
            match b { 0 ..= 127 => 1 } ~ `128 ..= 255`
            match n { v if v > 0 => v, 0 => 0 } ~ `-2147483648 ..= -1`, `1 ..= 2147483647`
            match l { v if v > 0 => 1, 0 => 0 } ~ `-9223372036854775808 ..= -1`, `1 ..= 9223372036854775807`
            match s { "a" => 1 } ~ `_`
            match (tls, legacy) { (false, _) => 1, (true, true) => 2 } ~ `(true, false)`
            match opt { Some(0) => 1, None => 2 } ~ `Some(-2147483648 ..= -1)`, `Some(1 ..= 2147483647)`
            match r { Ok(_) => 1 } ~ `Err(_)`
            match n { } ~ `_`
            """)
    void reportsMissingValues(@NotNull final String body, @NotNull final String witnesses) {
        final CheckSupport.Outcome outcome = check("int", body);

        assertThat(outcome.codes()).containsExactly("XINI2401");
        assertThat(outcome.first("XINI2401").message())
                .isEqualTo("non-exhaustive `match`: " + witnesses + " not covered");
        assertThat(outcome.first("XINI2401").line()).isEqualTo(7);
        assertThat(outcome.first("XINI2401").column()).isEqualTo(8);
    }

    @Test
    @DisplayName("an arm behind a catch-all is the warning XINI2402 at its pattern")
    void reportsUnreachableArm() {
        final CheckSupport.Outcome outcome = check("int", "match s { \"a\" => 1, _ => 0, \"b\" => 2 }");

        assertThat(outcome.codes()).containsExactly("XINI2402");
        assertThat(outcome.first("XINI2402").message()).isEqualTo("unreachable `match` arm");
        assertThat(outcome.first("XINI2402").severity()).isEqualTo("WARNING");
        assertThat(outcome.first("XINI2402").column()).isEqualTo(30);
    }

    @Test
    @DisplayName("a match without arms is never and complete for a value that cannot exist")
    void acceptsEmptyMatch() {
        final CheckSupport.Outcome nothing = CheckSupport.bodyWith(DECLARATIONS, "v: Nothing", "int", "match v { }");
        final CheckSupport.Outcome never = check("int", "match stop() { }");

        assertThat(nothing.codes()).isEmpty();
        assertThat(CheckSupport.tail(nothing).type().name()).isEqualTo("never");
        assertThat(never.codes()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the order of the arms does not change the type")
    @CsvSource(delimiter = '~', textBlock = """
            match env { Env::Dev => 1, Env::Prod => l } ~ long
            match env { Env::Dev => l, Env::Prod => 1 } ~ long
            match env { Env::Dev => return 0, Env::Prod => l } ~ long
            match env { Env::Dev => l, Env::Prod => return 0 } ~ long
            match env { Env::Dev => return 0, Env::Prod => 1 } ~ int
            match env { Env::Dev => 1, Env::Prod => return 0 } ~ int
            match env { Env::Dev => None, Env::Prod => opt } ~ int?
            match env { Env::Dev => opt, Env::Prod => None } ~ int?
            """)
    void typesArmsInAnyOrder(@NotNull final String match, @NotNull final String type) {
        final CheckSupport.Outcome outcome = check("int", "let v = " + match + "; 0");

        assertThat(outcome.errors()).isEmpty();
        assertThat(CheckSupport.letValue(outcome, 0)).isInstanceOf(HirExpr.Match.class);
        assertThat(CheckSupport.letValue(outcome, 0).type().name()).isEqualTo(type);
    }

    @Test
    @DisplayName("a match whose arms never yield is never")
    void typesMatchWithoutValue() {
        final CheckSupport.Outcome outcome = check("int", "match env { Env::Dev => return 1, _ => return 2 }");

        assertThat(outcome.codes()).isEmpty();
        assertThat(CheckSupport.tail(outcome).type().name()).isEqualTo("never");
    }

    @Test
    @DisplayName("an arm of another type is XINI2301 at its body")
    void reportsIncompatibleArm() {
        final CheckSupport.Outcome outcome = check("int", "match env { Env::Dev => 1, Env::Prod => \"a\" }");

        assertThat(outcome.codes()).containsExactly("XINI2301");
        assertThat(outcome.first("XINI2301").message()).isEqualTo("mismatched types: expected `int`, found `string`");
        assertThat(outcome.first("XINI2301").column()).isEqualTo(42);
    }

    @Test
    @DisplayName("a guard that is not a boolean is XINI2313")
    void reportsNonBooleanGuard() {
        assertThat(check("int", "match n { v if v => 1, _ => 2 }").codes()).containsExactly("XINI2313");
    }
}
