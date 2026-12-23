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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Checks how calls of built-in functions and methods find their types, and that one mistake leaves one report.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TypeCheckerBuiltinTest {

    private static final String PARAMETERS = "b: u8, n: int, l: long, u: u32, x: double, c: char, s: string, "
            + "t: duration, z: size, xs: List<int>, o: int?";

    @NotNull
    private static CheckSupport.Outcome check(@NotNull final String expression) {
        return CheckSupport.bodyWith("type Port = u16; type Wait = duration; type Names = List<string>;\n"
                + "struct Pair { a: int, b: int }", PARAMETERS, "int", "let v = " + expression + "; 0");
    }

    @ParameterizedTest
    @DisplayName("a call finds its type whatever the order of what decides it")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "min(1, 2) ~ int", "min(1, 2L) ~ long", "min(2L, 1) ~ long", "min(b, 1) ~ u8", "min(1, b) ~ u8",
            "min(x, 1) ~ double", "min(1, x) ~ double", "min(1, 2.5) ~ double", "min(2.5, 1) ~ double",
            "clamp(1, b, 3) ~ u8", "clamp(1, 2, b) ~ u8", "clamp(b, 2, 3) ~ u8",
            "min(c, \"a\") ~ char", "min(\"a\", c) ~ char", "min((\"a\"), c) ~ char", "min(\"a\", \"b\") ~ string",
            "min(c, if true { \"a\" } else { \"b\" }) ~ char", "min(if true { \"a\" } else { \"b\" }, c) ~ char",
            "min(c, { let k = 1; \"a\" }) ~ char", "min({ (\"a\") }, c) ~ char", "min(c, loop { break \"a\"; }) ~ char",
            "min(c, match n { 1 => \"a\", _ => \"b\" }) ~ char", "min(match n { 1 => \"a\", _ => \"b\" }, c) ~ char",
            "min(c, min(\"a\", \"b\")) ~ char", "min(min(\"a\", \"b\"), c) ~ char", "clamp(\"a\", c, \"z\") ~ char",
            "min(if true { \"a\" } else { c }, c) ~ char", "min(\"b\", if true { c } else { \"a\" }) ~ char",
            "min(if true { c } else { \"a\" }, \"b\") ~ char", "min(if true { \"a\" } else { \"b\" }, s) ~ string",
            "min({ \"a\" }, \"b\") ~ string", "min(c, c.to_lower()) ~ char",
            "min(b, if true { 1 } else { 2 }) ~ u8", "min(if true { 1 } else { 2 }, b) ~ u8",
            "min(s, \"a\") ~ string", "min(\"a\", s) ~ string", "min(min(1, 2), b) ~ u8", "min(b, min(1, 2)) ~ u8",
            "[1, 2].sum() ~ int", "[1, 2L].sum() ~ long", "[1.5].sum() ~ double", "1.abs() ~ int",
            "(-30s).as_nanos() ~ long", "-30s.as_nanos() ~ long", "-1.abs() ~ int",
            "xs.map(|n| n * 2) ~ List<int>", "xs.map(|n| n > 2).map(|b| [b]) ~ List<List<boolean>>",
            "xs.flat_map(|n| [n, n]).flat_map(|n| [n.to_string()]) ~ List<string>",
            "xs.fold(0, |a, n| a + n) ~ int", "xs.fold(0L, |a, n| a + n.to<long>()) ~ long",
            "xs.fold(\"\", |a, n| a + n.to_string()) ~ string",
            "xs.zip([1.5]).map(|p| p.1) ~ List<double>",
            "None.unwrap_or(1) ~ int", "None.unwrap_or(b) ~ u8", "Some(1).unwrap_or(b) ~ u8",
            "Some(b).unwrap_or(1) ~ u8", "o.map(|v| v.to<u8>()).unwrap_or(1) ~ u8",
            "Some(|x| x).unwrap_or(|x: int| x) ~ fn(int) -> int", "Some(|x: int| x).unwrap_or(|x| x) ~ fn(int) -> int",
            "Some(1).map(|v| Some(v)).unwrap_or(None) ~ int?", "o.ok_or(\"a\").map_err(|e| e.len()) ~ Result<int, int>",
            "u.to<char>() ~ char", "u.try_to<char>() ~ char?", "c.to<u32>().to<int>() ~ int", "1.to<u8>() ~ u8",
            "1.5.rounding_to<float>() ~ float", "s.parse<Port>() ~ Result<u16, string>",
            "s.parse<duration>() ~ Result<duration, string>", "n.to<Port>() ~ u16",
            "Port::MAX ~ u16", "Wait::MAX ~ duration", "int::MAX.abs() ~ int", "int::BITS ~ u32"
    })
    void findsTypes(@NotNull final String expression, @NotNull final String type) {
        final CheckSupport.Outcome checked = check(expression);

        assertThat(checked.errors()).as(expression).isEmpty();
        assertThat(CheckSupport.letValue(checked, 0).type().name()).isEqualTo(type);
    }

    @ParameterizedTest
    @DisplayName("one mistake leaves one report")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "[].gone() ~ XINI2209", "None.gone() ~ XINI2209", "None.gone(|x| x) ~ XINI2209",
            "[].map(|x| gone(x)) ~ XINI2201", "n.gone<int>() ~ XINI2209", "n.abs<int>() ~ XINI2208",
            "n.to() ~ XINI2304", "n.to<int, long>() ~ XINI2305", "n.to<gone>() ~ XINI2202", "n.gone(gone) ~ TWO",
            "n.to<char>() ~ XINI2321", "t.to<long>() ~ XINI2321", "s.to<int>() ~ XINI2321", "c.to<int>() ~ XINI2321",
            "min([1], [2]) ~ XINI2301", "min(1, true) ~ XINI2301", "min(true, 1) ~ XINI2301", "min(gone, 1) ~ XINI2201",
            "min(1, gone) ~ XINI2201", "min([], gone) ~ XINI2201", "min() ~ XINI2305", "min(None) ~ XINI2305",
            "[[1]].sum() ~ XINI2301", "[\"a\"].sum() ~ XINI2301", "[].sum() ~ XINI2304", "[].len() ~ XINI2304",
            "None.is_some() ~ XINI2304", "[None].contains(None) ~ XINI2304", "[|| 1].contains(|| 1) ~ XINI2301",
            "xs.map(1) ~ XINI2301", "xs.map(|a, b| a) ~ XINI2301", "xs.fold([], |a, n| gone) ~ XINI2201",
            "xs.map(|n| gone(n)).map(|n| n) ~ XINI2201", "xs.sorted_by_key(|n| [n]) ~ XINI2301",
            "s.parse() ~ XINI2304", "s.parse<Pair>() ~ XINI2301", "min ~ XINI2208", "int::abs ~ XINI2208",
            "int::GONE ~ XINI2209", "Port::GONE ~ XINI2209", "Names::MAX ~ XINI2209", "List::MAX ~ XINI2209",
            "string::MAX ~ XINI2209", "int::MAX(1) ~ XINI2306", "int::MAX { a: 1 } ~ XINI2208",
            "debug(|| 1) ~ XINI2301", "debug([]) ~ XINI2304", "fail(1) ~ XINI2301",
            "[:] ~ XINI2304", "[:].keys() ~ XINI2304", "[:].values() ~ XINI2304", "[:].entries() ~ XINI2304",
            "[:].len() ~ XINI2304", "[:].get(1) ~ XINI2304", "[:].merge([:]).keys() ~ XINI2304",
            "gone([:].keys()) ~ XINI2201", "[[:].keys()] ~ XINI2304", "[].first() ~ XINI2304",
            "[].reverse() ~ XINI2304", "[].enumerate() ~ XINI2304", "[].map(|x| x) ~ XINI2304",
            "[].map(|x| [x]) ~ XINI2304", "None.unwrap() ~ XINI2304",
            "t.to() ~ XINI2321", "z.try_to() ~ XINI2321", "s.to() ~ XINI2321", "c.wrapping_to() ~ XINI2321",
            "x.wrapping_to() ~ XINI2321", "xs.to() ~ XINI2321", "t.parse() ~ XINI2209",
            "min(c, if true { \"ab\" } else { \"b\" }) ~ XINI2322", "min(n, { \"a\" }) ~ XINI2301"
    })
    void reportsOnce(@NotNull final String expression, @NotNull final String code) {
        final CheckSupport.Outcome outcome = check(expression);

        if (code.equals("TWO")) {
            assertThat(outcome.errors()).hasSize(2);
            assertThat(outcome.codes()).contains("XINI2209", "XINI2201");
        } else {
            assertThat(outcome.errors()).as(expression + " " + outcome.codes()).hasSize(1);
            assertThat(outcome.codes()).contains(code);
        }
    }

    @Test
    @DisplayName("a report says what would work")
    void explains() {
        assertThat(check("n.to<char>()").first("XINI2321").message()).isEqualTo("no conversion from `int` to `char`");
        assertThat(check("n.to<char>()").first("XINI2321").helps()).containsExactly("write `.to<u32>().to<char>()`");
        assertThat(check("t.to<long>()").first("XINI2321").helps())
                .containsExactly("read the number with `.as_nanos()`, `.as_millis()` or `.as_seconds()`");
        assertThat(check("t.to()").first("XINI2321").message()).isEqualTo("no conversion from `duration` to `_`");
        assertThat(check("t.to()").first("XINI2321").helps())
                .containsExactly("read the number with `.as_nanos()`, `.as_millis()` or `.as_seconds()`");
        assertThat(check("s.to()").first("XINI2321").helps()).containsExactly("read the text with `.parse<..>()`");
        assertThat(check("xs.to()").first("XINI2321").helps()).isEmpty();
        assertThat(check("z.to<long>()").first("XINI2321").helps())
                .containsExactly("read the number with `.as_bytes()`");
        assertThat(check("s.to<int>()").first("XINI2321").helps())
                .containsExactly("read the text with `.parse<int>()`");
        assertThat(check("n.to<string>()").first("XINI2321").helps()).containsExactly("write `.to_string()`");
        assertThat(check("c.to<int>()").first("XINI2321").helps())
                .containsExactly("a `char` converts to `u32` with `.to<u32>()`");
        assertThat(check("min([1], [2])").first("XINI2301").message()).contains("a type with an order", "List<int>");
    }

    @Test
    @DisplayName("the tree keeps the receiver first, the arguments in source order and the named type")
    void buildsCalls() {
        assertThat(data("min(\"a\", c)")).isEqualTo("min(char:a, c)");
        assertThat(data("min(1, b)")).isEqualTo("min(u8:1, b)");
        assertThat(data("s.substring(1, 2)")).isEqualTo("substring(s, int:1, int:2)");
        assertThat(data("n.to<long>()")).isEqualTo("to<long>(n)");
        assertThat(data("(-30s).as_nanos()")).isEqualTo("as_nanos(duration:PT-30S)");
        assertThat(CheckSupport.letValue(check("-30s.as_nanos()"), 0)).isInstanceOfSatisfying(HirExpr.Unary.class,
                negation -> assertThat(CheckSupport.data(negation.operand())).isEqualTo("as_nanos(duration:PT30S)"));
    }

    @Test
    @DisplayName("a type that nothing decides is reported at the argument that leaves it open")
    void namesOpenArguments() {
        assertThat(check("debug([])").first("XINI2304").column()).isEqualTo(16);
        assertThat(check("\"\\{debug([])}\"").errors()).hasSize(2);
    }

    @Test
    @DisplayName("constants have exact values")
    void computesConstants() {
        assertThat(data("int::MAX")).isEqualTo("int:2147483647");
        assertThat(data("int::MIN")).isEqualTo("int:-2147483648");
        assertThat(data("Port::MAX")).isEqualTo("u16:65535");
        assertThat(data("Port::MIN")).isEqualTo("u16:0");
        assertThat(data("long::BITS")).isEqualTo("u32:64");
        assertThat(data("Port::BITS")).isEqualTo("u32:16");
        assertThat(data("duration::ZERO")).isEqualTo("duration:PT0S");
        assertThat(data("duration::MIN")).isEqualTo("duration:PT-2562047H-47M-16.854775808S");
        assertThat(data("duration::MAX")).isEqualTo("duration:PT2562047H47M16.854775807S");
        assertThat(CheckSupport.letValue(check("size::MAX"), 0)).isInstanceOf(HirExpr.Literal.class);
        assertThat(data("size::MIN")).isEqualTo(data("size::ZERO")).isEqualTo(data("0B"));
    }

    @Test
    @DisplayName("a constant is a pattern and a bound of a range")
    void matchesConstants() {
        assertThat(CheckSupport.body("n: int", "int",
                "match n { int::MAX => 1, 0..=int::MAX => 2, _ => 3 }").errors()).isEmpty();
        assertThat(CheckSupport.body("n: int", "int", "match n { long::MAX => 1, _ => 3 }").errors()).hasSize(1);
        assertThat(CheckSupport.body("n: int", "int", "match n { int::GONE => 1, _ => 3 }").codes())
                .containsExactly("XINI2209");
    }

    @ParameterizedTest
    @DisplayName("a call that never yields has the type never")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "fail(\"a\")", "todo()", "unreachable()", "min(return 1, 2)", "min(2, return 1)", "min(return 1, return 2)",
            "xs.get(return 1)", "xs.map(return 1)", "xs.fold(return 1, |a, n| a)", "assert(return 1, \"a\")",
            "debug(return 1)", "Some(1).ok_or(return 1)"
    })
    void diverges(@NotNull final String expression) {
        final CheckSupport.Outcome outcome = CheckSupport.body(PARAMETERS, "int", expression);

        assertThat(outcome.errors()).as(expression).isEmpty();
        assertThat(CheckSupport.tail(outcome).type().name()).isEqualTo("never");
        assertThat(CheckSupport.errorNodes(outcome.function().body())).isEmpty();
    }

    @ParameterizedTest
    @DisplayName("a closure that never yields leaves no open type")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "xs.map(|n| fail(\"a\"))", "o.map(|n| fail(\"a\"))", "o.and_then(|n| todo())",
            "xs.fold(0, |a, n| fail(\"a\"))", "xs.sorted_by_key(|n| todo())", "xs.filter(|n| todo())"
    })
    void acceptsDivergingClosures(@NotNull final String expression) {
        assertThat(check(expression).errors()).as(expression).isEmpty();
    }

    @Test
    @DisplayName("a local and a parameter may hide a built-in function, an item may not be named like one")
    void hidesFunctions() {
        assertThat(CheckSupport.body("min: int", "int", "min").errors()).isEmpty();
        assertThat(CheckSupport.body("", "int", "let min = |a: int, b: int| a; min(1, 2)").errors()).isEmpty();
        assertThat(CheckSupport.body("min: int", "int", "min(1, 2)").codes()).containsExactly("XINI2306");
    }

    @Test
    @DisplayName("a chain adapts its first literal to what the end expects only where a type parameter says so")
    void adaptsLiterals() {
        assertThat(CheckSupport.body("", "long", "min(1, 2)").errors()).isEmpty();
        assertThat(CheckSupport.body("", "List<long>", "[1].reverse()").errors()).isEmpty();
        assertThat(CheckSupport.body("", "long", "[1].len()").codes()).containsExactly("XINI2301");
    }

    @ParameterizedTest
    @DisplayName("an expected char reaches the arguments as it reaches those of a declared function")
    @CsvSource(delimiter = '~', quoteCharacter = '`', value = {
            "min(\"a\", \"b\")", "min(\"a\", if true { \"b\" } else { \"c\" })", "clamp((\"a\"), { \"b\" }, \"c\")",
            "max(min(\"a\", \"b\"), \"c\")",
            "if true { min(\"a\", \"b\") } else { \"c\" }", "min(\"a\", \"b\").to_upper()",
            "min(return \"a\", \"b\")", "{ let w: char = min(\"a\", \"b\"); w }"
    })
    void passesTheExpectationOn(@NotNull final String expression) {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "char", expression);

        if (expression.endsWith(".to_upper()")) {
            // a receiver has no expected type, so the text stays a string
            assertThat(outcome.codes()).containsExactly("XINI2301");
        } else {
            assertThat(outcome.codes()).as(expression).isEmpty();
        }
    }

    @Test
    @DisplayName("an expected char that does not fit is one report")
    void reportsAnExpectationOnce() {
        assertThat(CheckSupport.body("", "char", "min(\"ab\", \"c\")").codes()).containsExactly("XINI2322");
        assertThat(CheckSupport.body("", "char", "min(1, 2)").codes()).containsExactly("XINI2301");
        assertThat(CheckSupport.body("s: string", "char", "min(s, \"a\")").codes()).containsExactly("XINI2301");
        assertThat(CheckSupport.body("c: char", "string", "min(c, \"a\")").codes()).containsExactly("XINI2301");
    }

    @Test
    @DisplayName("the collaborators must be present")
    void rejectsNulls() {
        assertThatNullPointerException().isThrownBy(() -> new BuiltinTyping(null, null, null, null, null, null,
                List.of(), 0));
    }

    @NotNull
    private static String data(@NotNull final String expression) {
        final CheckSupport.Outcome outcome = check(expression);
        assertThat(outcome.errors()).as(expression).isEmpty();
        return CheckSupport.data(CheckSupport.letValue(outcome, 0));
    }
}
