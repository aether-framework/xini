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
import de.splatgames.aether.xini.script.hir.HirPattern;
import de.splatgames.aether.xini.script.hir.HirStmt;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the typing of patterns in {@code match}, {@code let}, {@code for}, closures, {@code if let} and
 * {@code while let}, and the names they bind.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerPatternTest {
    private static final String DECLARATIONS = "const LIMIT: int = 5; enum Env { Dev, Prod } enum Only { One(int) }"
            + " fn stop() -> never = loop { }; fn sure() -> Result<int, never> = Ok(2);"
            + " struct Point { x: int, y: int } struct Odd { bad: Gone, good: int }"
            + " enum Shape { Dot, Line(int), Box { w: int, h: int } } fn f(a: int) -> int = a;";
    private static final String PARAMETERS = "env: Env, only: Only, p: Point, shape: Shape, n: int, b: boolean,"
            + " s: string, o: int?, t: (int, int), u: (int, string), list: List<(int, int)>, ol: List<int?>, x: double,"
            + " fine: Result<int, never>, lost: Result<never, int>, pair: Result<(int, int), never>, gap: never?,"
            + " half: (never, int)";

    @NotNull
    private static CheckSupport.Outcome check(@NotNull final String body) {
        return CheckSupport.bodyWith(DECLARATIONS, PARAMETERS, "int", body);
    }

    @NotNull
    private static CheckSupport.Outcome withSymbol(@NotNull final String body) {
        return CheckSupport.run(CheckSupport.wrapWithHeader("#define PORT 48213\n", "n: int", "int", body),
                CheckSupport.NAME);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a pattern that always matches takes a value apart in let, for, a closure and a condition")
    @ValueSource(strings = {
            "let (a, c) = t; a + c",
            "let Point { x, y: h } = p; x + h",
            "let Only::One(a) = only; a",
            "let all @ (a, _) = t; all.1 + a",
            "let (a, c): (int, int) = (1, 2); a + c",
            "let mut sum = 0; for (a, c) in list { sum += a + c; } sum",
            "let add = |(a, c): (int, int)| a + c; add(t)",
            "let add = |(a, _): (int, int), Point { y, .. }: Point| a + y; add(t, p)",
            "if let Some(a) = o { a } else { 0 }",
            "if b { 1 } else if let Some(a) = o { a } else { 0 }",
            "while let Some(a) = o { f(a); break; } 0",
            "match n { LIMIT => 1, _ => 2 }",
            "match t { (1, a) | (a, 1) => a, _ => 0 }"})
    void acceptsPatterns(@NotNull final String body) {
        final CheckSupport.Outcome outcome = check(body);

        assertThat(outcome.errors()).isEmpty();
        assertThat(CheckSupport.errorNodes(outcome.function().body())).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a mistake in a pattern is one error with its own message")
    @CsvSource(delimiter = '~', quoteCharacter = '|', textBlock = """
            match t { (a, 1) | (1, _) => 1 } ~ XINI2404 ~ alternatives
            match t { (1, _) | (a, 1) => 1 } ~ XINI2404 ~ alternatives
            match u { (a, "x") | (1, a) => 1 } ~ XINI2404 ~ alternatives
            match n { "a" => 1 } ~ XINI2405 ~ string / int
            match n { Env::Dev => 1 } ~ XINI2405 ~ Env / int
            match env { Shape::Line(_) => 1 } ~ XINI2405 ~ Shape / Env
            match x { 1.0 ..= 2.0 => 1 } ~ XINI2405 ~ range / double
            match env { Env::Dev ..= Env::Prod => 1 } ~ XINI2405 ~ range / Env
            match n { (_,) => 1 } ~ XINI2405 ~ (_,) / int
            match n { 5 ..= 4 => 1 } ~ XINI2406 ~ empty range pattern `5 ..= 4`
            match n { 5 .. 5 => 1 } ~ XINI2406 ~ empty range pattern `5 .. 5`
            match t { (a, a) => 1 } ~ XINI2407 ~ `a` is bound more than once in this pattern
            match p { Point { x, y: x } => 1 } ~ XINI2407 ~ `x` is bound more than once in this pattern
            match p { Point { z: 1, .. } => 1 } ~ XINI2310 ~ struct `Point`: missing, unknown or repeated field `z`
            match p { Point { z, .. } => 1 } ~ XINI2310 ~ struct `Point`: missing, unknown or repeated field `z`
            match p { Point { x: 1 } => 1 } ~ XINI2310 ~ struct `Point`: missing, unknown or repeated field `y`
            match p { Point { x, x, .. } => 1 } ~ XINI2310 ~ struct `Point`: missing, unknown or repeated field `x`
            match p { Point { x, x: 1, .. } => 1 } ~ XINI2310 ~ struct `Point`: missing, unknown or repeated field `x`
            match p { Point { x: 1, x, .. } => 1 } ~ XINI2310 ~ struct `Point`: missing, unknown or repeated field `x`
            match p { Point {x: a, x: c, .. } => 1 } ~ XINI2310 ~ struct `Point`: missing, unknown or repeated field `x`
            match None { None ..= None => 1 } ~ XINI2405 ~ range / Option<_>
            match None { None => 1, None ..= None => 1 } ~ XINI2405 ~ range / Option<_>
            let f = |x| match x { None ..= None => 1, _ => 2 }; f(None) ~ XINI2405 ~ range / Option<_>
            match half { ((_,), 1) => 1 } ~ XINI2405 ~ (_,) / never
            """)
    void reportsMistakes(@NotNull final String body, @NotNull final String code, @NotNull final String message) {
        final CheckSupport.Outcome outcome = check(body);

        assertThat(outcome.errors()).containsExactly(code);
        assertThat(outcome.first(code).message()).isEqualTo(switch (code) {
            case "XINI2404" -> "alternatives of a pattern bind different names or types";
            case "XINI2405" -> "pattern of type `" + message.substring(0, message.indexOf(" / "))
                    + "` cannot match a value of type `" + message.substring(message.indexOf(" / ") + 3) + "`";
            default -> message;
        });
        assertThat(outcome.codes()).doesNotContain("XINI2402");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a pattern that may fail is one XINI2403 in let, for and a closure parameter")
    @ValueSource(strings = {
            "let Some(a) = o; a",
            "let (a, 1) = t; a",
            "let Err(_) = fine; 1",
            "let Err(5) = fine; 1",
            "let Ok((a, 1)) | Err((a, _)) = pair; a",
            "let Some((a, _)) = gap; 1",
            "for Some(a) in ol { } 0",
            "let add = |(a, Some(c)): (int, int?)| a + c; add((1, o))"})
    void reportsRefutablePatterns(@NotNull final String body) {
        final CheckSupport.Outcome outcome = check(body);

        assertThat(outcome.errors()).containsExactly("XINI2403");
        assertThat(outcome.first("XINI2403").message()).isEqualTo(
                "refutable pattern in a `let`, `for` or closure parameter; use `match` or `if let`");
        assertThat(CheckSupport.errorNodes(outcome.function().body())).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a pattern for a part without values covers nothing and is no error of its own")
    @CsvSource(delimiter = '~', quoteCharacter = '|', textBlock = """
            match fine { Ok(1) => 1, Err(2) => 2 } ~ Ok(-2147483648 ..= 0)
            match sure() { Ok(1) => 1, Err(2) => 2 } ~ Ok(-2147483648 ..= 0)
            let r: Result<int, never> = Ok(2); match r { Ok(1) => 1, Err(2) => 2 } ~ Ok(-2147483648 ..= 0)
            match fine { Ok(1) => 1, Err(LIMIT) => 2 } ~ Ok(-2147483648 ..= 0)
            match fine { Ok(1) => 1, Err(1 ..= 3) => 2 } ~ Ok(-2147483648 ..= 0)
            match fine { Ok(1) => 1, Err(Env::Dev) => 2 } ~ Ok(-2147483648 ..= 0)
            match fine { Ok(1) => 1, Err(Point { x: 1, .. }) => 2 } ~ Ok(-2147483648 ..= 0)
            match fine { Ok(1) => 1, Err(Only::One(_)) => 2 } ~ Ok(-2147483648 ..= 0)
            match lost { Ok((a, c)) => 1, Err(1) => 2 } ~ Err(-2147483648 ..= 0)
            match lost { Ok(5) => 1, Err(1) => 2 } ~ Err(-2147483648 ..= 0)
            match lost { Ok(None) => 1, Err(1) => 2 } ~ Err(-2147483648 ..= 0)
            match gap { Some((a, c)) => a } ~ None
            """)
    void reportsValuesNextToEmptyParts(@NotNull final String body, @NotNull final String witness) {
        final CheckSupport.Outcome outcome = check(body);

        assertThat(outcome.errors()).containsExactly("XINI2401");
        assertThat(outcome.first("XINI2401").message()).contains("`" + witness + "`");
        assertThat(CheckSupport.errorNodes(outcome.function().body())).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a pattern for a value that cannot exist is a finished node that matches nothing")
    @ValueSource(strings = {"match stop() { (a, c) => 1 }", "match stop() { Some(a) => 1 }",
            "match stop() { 1 => 1 }", "match stop() { LIMIT => 1 }", "match stop() { 1 ..= 5 => 1 }",
            "match stop() { None ..= None => 1 }", "match stop() { Env::Dev | Env::Prod => 1 }",
            "match stop() { Point { x, y: 1 } => x }", "match stop() { all @ (a, 1) => a }",
            "match stop() { NaN => 1 }", "match stop() { None => 1 }", "let (a, c) = stop(); 1",
            "let () = stop(); 1", "if let Some(a) = return 1 { 2 } else { 3 }",
            "match half { (Some(a), 1) => 1 }", "if let Err(5) = pair { 1 } else { 2 }"})
    void buildsPatternsWithoutValues(@NotNull final String body) {
        final CheckSupport.Outcome outcome = check(body);

        assertThat(outcome.errors()).isEmpty();
        assertThat(CheckSupport.errorNodes(outcome.function().body())).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a mistake inside a pattern for a value that cannot exist is reported once and nothing else")
    @CsvSource(delimiter = '~', quoteCharacter = '|', textBlock = """
            match fine { Ok(1) => 1, Err(Env::Gone) => 2 } ~ XINI2209
            match fine { Ok(1) => 1, Err((gone::x, 1)) => 2 } ~ XINI2513
            match fine { Ok(1) => 1, Err(Some(Point { z: 1, .. })) => 2 } ~ XINI2310
            match fine { Ok(1) => 1, Err(Only::One("a")) => 2 } ~ XINI2405
            match stop() { (a, a) => 1 } ~ XINI2407
            """)
    void reportsMistakesInPartsWithoutValues(@NotNull final String body, @NotNull final String code) {
        assertThat(check(body).errors()).containsExactly(code);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a name that one alternative binds to a value that cannot exist has the type of the other one")
    @ValueSource(strings = {"match fine { Err(a) | Ok(a) => a }", "match fine { Ok(a) | Err(a) => a }",
            "match lost { Ok(a) | Err(a) => a }"})
    void unitesNamesOfEmptyParts(@NotNull final String body) {
        final CheckSupport.Outcome right = check(body);
        final CheckSupport.Outcome wrong = CheckSupport.bodyWith(DECLARATIONS, PARAMETERS, "string", body);

        assertThat(right.codes()).doesNotContain("XINI2404", "XINI2301");
        assertThat(CheckSupport.tail(right).type().name()).isEqualTo("int");
        assertThat(wrong.errors()).isNotEmpty();
    }

    @Test
    @DisplayName("a closure parameter that a pattern binds again is the error XINI2203")
    void reportsRepeatedParameter() {
        final CheckSupport.Outcome outcome = check("let g = |n: int, (n, c): (int, int)| n + c; g(1, t)");

        assertThat(outcome.errors()).containsExactly("XINI2203");
    }

    @Test
    @DisplayName("a capitalised name that binds is the warning XINI2811 with the path that may be meant")
    void warnsAboutForgottenEnum() {
        final CheckSupport.Outcome known = check("match env { Dev => 1 }");
        final CheckSupport.Outcome other = check("match n { Dev => 1 }");

        assertThat(known.errors()).isEmpty();
        assertThat(known.first("XINI2811").message())
                .isEqualTo("`Dev` binds a new variable; a variant is written `Env::Dev`");
        assertThat(other.errors()).isEmpty();
        assertThat(other.first("XINI2811").message())
                .isEqualTo("`Dev` binds a new variable; a variant is written `Enum::Dev`");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a name of a pattern ends with the arm or branch that declares it")
    @ValueSource(strings = {"match n { a => 1 } a", "match o { Some(a) => 1, None => a }",
            "if let Some(a) = o { 1 } else { a }", "while let Some(a) = o { } a",
            "for (a, _) in list { } a", "if let Some(a) = o { 1 } else if a > 1 { 2 } else { 3 }"})
    void endsNames(@NotNull final String body) {
        final CheckSupport.Outcome outcome = check(body);

        assertThat(outcome.errors()).containsExactly("XINI2201");
        assertThat(outcome.first("XINI2201").message()).isEqualTo("cannot find `a` in this scope");
    }

    @Test
    @DisplayName("a guard sees the names of its pattern and a closure in an arm captures them")
    void readsNamesInGuardAndClosure() {
        final CheckSupport.Outcome outcome = check("match n { a if a > 3 => { let g = || a; g() }, _ => 0 }");

        assertThat(outcome.errors()).isEmpty();
        final HirExpr.Match match = (HirExpr.Match) CheckSupport.tail(outcome);
        final HirPattern.Binding binding = (HirPattern.Binding) match.arms().getFirst().pattern();
        final HirExpr.Closure closure = (HirExpr.Closure) CheckSupport.nodes(match).stream()
                .filter(HirExpr.Closure.class::isInstance).findFirst().orElseThrow();
        assertThat(closure.captures()).hasSize(1);
        assertThat(closure.captures().getFirst().toString()).contains(binding.local().toString());
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a mistake in the value, a pattern or a field type has no further report")
    @CsvSource(delimiter = '~', quoteCharacter = '|', textBlock = """
            match gone { 1 => 1 } ~ XINI2201
            match gone { Some(a) => a, None => 1 } ~ XINI2201
            let v = match [] { gone::x => 1 }; 0 ~ XINI2513
            let Some(a) = gone; a ~ XINI2201
            match o { Some("a") => 1 } ~ XINI2405
            if let Some((a, c)) = o { a + c } else { 0 } ~ XINI2405
            let (a, c) = n; a + c ~ XINI2405
            let (a, c, d) = t; a + d ~ XINI2405
            let Shape::Line(a, c) = shape; a + c ~ XINI2305
            """)
    void reportsOnce(@NotNull final String body, @NotNull final String code) {
        assertThat(check(body).errors()).containsExactly(code);
    }

    @Test
    @DisplayName("a field whose declared type is an error has no report at the pattern")
    void acceptsFieldOfUnknownType() {
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith(DECLARATIONS, "odd: Odd", "int",
                "match odd { Odd { bad: 1, good } => good }");

        assertThat(outcome.codes()).doesNotContain("XINI2401", "XINI2402", "XINI2405", "XINI2304");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("malformed syntax gives no exception and no second report")
    @ValueSource(strings = {"match n { => 1 }", "match n { a if => 1 }", "match n { a => }", "match { a => 1 }",
            "if let = o { 1 } else { 2 }", "if let Some(a) { 1 } else { 2 }", "let (a, ) = ; 0",
            "match n { (a) => 1 }", "match t { (a, => 1 }", "match n { 1 ..= => 1, _ => 2 }",
            "match p { Point { x: } => 1 }", "match shape { Shape::Line( => 1 }", "match n { a @ => 1 }",
            "match n { 1 | => 1 }", "match n", "while let { } 0", "for (a in list { } 0", "|(a| a; 0"})
    void survivesMalformedSyntax(@NotNull final String body) {
        assertThat(check(body).codes()).doesNotContain("BUG", "XINI2304", "XINI2401", "XINI2402", "XINI2403",
                "XINI2405");
    }

    @Test
    @DisplayName("a constant or symbol covers nothing, and the value of a symbol is in no message")
    void hidesSymbols() {
        final CheckSupport.Outcome single = withSymbol("match n { PORT => 1, PORT => 2 }");
        final CheckSupport.Outcome range = withSymbol("match n { 0 ..= PORT => 1 }");
        final CheckSupport.Outcome mismatch = withSymbol("match \"a\" { PORT => 1, _ => 2 }");

        assertThat(single.codes()).containsExactly("XINI2401");
        assertThat(single.first("XINI2401").message()).isEqualTo("non-exhaustive `match`: `_` not covered");
        assertThat(range.codes()).containsExactly("XINI2401");
        assertThat(mismatch.codes()).containsExactly("XINI2405");
        assertThat(single.diagnostics().toString() + range.diagnostics() + mismatch.diagnostics())
                .doesNotContain("48213").doesNotContain("48212").doesNotContain("48214");
        assertThat(check("match n { LIMIT => 1 }").codes()).containsExactly("XINI2401");
    }

    @Test
    @DisplayName("a missing string is shown as _")
    void hidesStrings() {
        assertThat(check("match u { (_, \"key\") => 1 }").first("XINI2401").message())
                .isEqualTo("non-exhaustive `match`: `_` not covered");
    }

    @Test
    @DisplayName("a plain name stays a let, and a composite pattern becomes a statement with a pattern")
    void buildsStatements() {
        final CheckSupport.Outcome outcome = check("let a = n; let _ = n; let (c, d) = t; a + c + d");

        assertThat(outcome.codes()).isEmpty();
        assertThat(CheckSupport.block(outcome).statements().get(0)).isInstanceOf(HirStmt.Let.class);
        assertThat(CheckSupport.block(outcome).statements().get(1)).isInstanceOf(HirStmt.Let.class);
        assertThat(CheckSupport.block(outcome).statements().get(2)).isInstanceOf(HirStmt.Destructure.class);
    }

    @Test
    @DisplayName("negative durations are literals of a pattern")
    void typesNegativeDuration() {
        assertThat(CheckSupport.body("d: duration", "int", "match d { -5min => 1, 1h => 2, _ => 3 }").codes())
                .isEmpty();
    }
}
