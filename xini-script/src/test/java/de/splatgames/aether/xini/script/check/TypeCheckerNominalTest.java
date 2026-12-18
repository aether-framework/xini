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
import de.splatgames.aether.xini.script.hir.HirExpr;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies struct literals, enum variants, paths and field access.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerNominalTest {
    private static final String DECLARATIONS = "struct Point { x: int, y: int }"
            + " struct Box { at: Point, label: string? }"
            + " type Place = Point;"
            + " type Whole = int;"
            + " enum Sink { Console, File(string, int), Syslog { host: string, port: int } }"
            + " enum Other { Console, Extra }"
            + " type Target = Sink;"
            + " impl Point { fn sum(self) -> int = 1; fn origin() -> int = 0; }"
            + " fn point() -> Point = Point { x: 1, y: 2 };"
            + " fn sink(s: Sink) -> int = 1;"
            + " fn other(s: Other) -> int = 1;";

    @NotNull
    private static CheckSupport.Outcome check(@NotNull final String parameters, @NotNull final String result,
                                              @NotNull final String body) {
        return CheckSupport.bodyWith(DECLARATIONS, parameters, result, body);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("struct literals, variants and fields carry declaration indices")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            @@ ~ Point ~ Point { y: 1, x: 2 } ~ Point{1: int:1, 0: int:2}
            @@ ~ Point ~ Place { x: 1, y: 2 } ~ Point{0: int:1, 1: int:2}
            x: int, y: int ~ Point ~ Point { x, y } ~ Point{0: x, 1: y}
            p: Point ~ Point ~ Point { x: 1, ..p } ~ Point{0: int:1} .. p
            p: Point ~ Box ~ Box { at: p, label: None } ~ Box{0: p, 1: None}
            @@ ~ Sink ~ Sink::Console ~ Sink#0{}
            @@ ~ Sink ~ Target::Console ~ Sink#0{}
            @@ ~ Sink ~ Sink::File("a", 1) ~ Sink#1{0: string:a, 1: int:1}
            @@ ~ Sink ~ Sink::Syslog { port: 1, host: "h" } ~ Sink#2{1: int:1, 0: string:h}
            b: Box ~ int ~ b.at.y ~ b.0.1
            @@ ~ int ~ point().x ~ Call.0
            """)
    void typesValues(@NotNull final String parameters, @NotNull final String type, @NotNull final String value,
                     @NotNull final String expected) {
        final CheckSupport.Outcome outcome = check(parameters, "int", "let v = " + value + "; 0");

        assertThat(outcome.errors()).isEmpty();
        assertThat(CheckSupport.letValue(outcome, 0).type().name()).isEqualTo(type);
        assertThat(CheckSupport.data(CheckSupport.letValue(outcome, 0))).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("each wrong name or field is one report")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            @@ ~ let p = Point { x: 1 }; 0 ~ 10 ~ XINI2310 ~ struct `Point`: missing, unknown or repeated field `y`
            @@ ~ let p = Point { }; 0 ~ 10 ~ XINI2310 ~ struct `Point`: missing, unknown or repeated field `x`
            @@ ~ let p = Point { x: 1, y: 2, z: 3 }; 0 ~ 30 ~ XINI2310 ~ \
            struct `Point`: missing, unknown or repeated field `z`
            @@ ~ let p = Point { x: 1, y: 2, x: 3 }; 0 ~ 30 ~ XINI2310 ~ \
            struct `Point`: missing, unknown or repeated field `x`
            @@ ~ let p = Point { x: "a", y: 2 }; 0 ~ 21 ~ XINI2301 ~ mismatched types: expected `int`, found `string`
            b: Box ~ let p = Point { x: 1, ..b }; 0 ~ 26 ~ XINI2301 ~ mismatched types: expected `Point`, found `Box`
            @@ ~ let p: Point = Point { x: 1 }; 0 ~ 17 ~ XINI2310 ~ \
            struct `Point`: missing, unknown or repeated field `y`
            @@ ~ let p = Nope { x: 1 }; 0 ~ 10 ~ XINI2201 ~ cannot find `Nope` in this scope
            @@ ~ let p = Sink { }; 0 ~ 10 ~ XINI2208 ~ expected a struct, found enum `Sink`
            @@ ~ let p = Whole { }; 0 ~ 10 ~ XINI2208 ~ expected a struct, found type alias `Whole`
            @@ ~ let p = point { }; 0 ~ 10 ~ XINI2208 ~ expected a struct, found function `point`
            @@ ~ let s = Sink::Console(); 0 ~ 10 ~ XINI2208 ~ \
            expected a tuple variant, found unit variant `Sink::Console`
            @@ ~ let s = Sink::Syslog("a"); 0 ~ 10 ~ XINI2208 ~ \
            expected a tuple variant, found struct variant `Sink::Syslog`
            @@ ~ let s = Sink::Syslog; 0 ~ 10 ~ XINI2208 ~ expected a value, found struct variant `Sink::Syslog`
            @@ ~ let s = Sink::File { }; 0 ~ 10 ~ XINI2208 ~ \
            expected a struct variant, found tuple variant `Sink::File`
            @@ ~ let s = Sink::Console { }; 0 ~ 10 ~ XINI2208 ~ \
            expected a struct variant, found unit variant `Sink::Console`
            @@ ~ let s = Sink::File; 0 ~ 10 ~ XINI2305 ~ `Sink::File` takes 2 arguments, found 0
            @@ ~ let s = Sink::File("a"); 0 ~ 10 ~ XINI2305 ~ `Sink::File` takes 2 arguments, found 1
            @@ ~ let s = Sink::Syslog { host: "a" }; 0 ~ 10 ~ XINI2310 ~ \
            struct `Sink::Syslog`: missing, unknown or repeated field `port`
            @@ ~ let s = Sink::Nope; 0 ~ 16 ~ XINI2209 ~ no field or method `Nope` on type `Sink`
            @@ ~ let s = Point::Nope; 0 ~ 17 ~ XINI2209 ~ no field or method `Nope` on type `Point`
            @@ ~ let s = Console; 0 ~ 10 ~ XINI2210 ~ enum variants are written qualified: `Sink::Console`
            @@ ~ sink(Console) ~ 7 ~ XINI2210 ~ enum variants are written qualified: `Sink::Console`
            @@ ~ other(Console) ~ 8 ~ XINI2210 ~ enum variants are written qualified: `Other::Console`
            @@ ~ let s = Syslog { host: "a", port: 1 }; 0 ~ 10 ~ XINI2210 ~ \
            enum variants are written qualified: `Sink::Syslog`
            @@ ~ let f = Point::sum; 0 ~ 10 ~ XINI2208 ~ expected a value, found method `Point::sum`
            @@ ~ let f = Point::origin; 0 ~ 10 ~ XINI2208 ~ expected a value, found associated function `Point::origin`
            @@ ~ let p = Point; 0 ~ 10 ~ XINI2208 ~ expected a value, found struct `Point`
            @@ ~ let p = gone::x; 0 ~ 10 ~ XINI2513 ~ no file named `gone` is visible from this file
            p: Point ~ p.z ~ 4 ~ XINI2209 ~ no field or method `z` on type `Point`
            p: Point ~ p."x" ~ 4 ~ XINI2209 ~ no field or method `"..."` on type `Point`
            p: Point ~ p.0 ~ 4 ~ XINI2209 ~ no field or method `0` on type `Point`
            """)
    void reportsMistakes(@NotNull final String parameters, @NotNull final String body, final int column,
                         @NotNull final String code, @NotNull final String message) {
        final CheckSupport.Outcome outcome = check(parameters, "int", body);

        assertThat(outcome.errors()).containsExactly(code);
        assertThat(outcome.first(code).message()).isEqualTo(message);
        assertThat(outcome.first(code).column()).isEqualTo(column);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("a field that never yields makes the literal never, and a local wins over a symbol")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            @@ ~ let s: string = Point { x: return 1, y: 2 }; 0
            @@ ~ let s: string = Sink::File("a", return 1); 0
            @@ ~ sink(Sink::Console)
            """)
    void acceptsBodies(@NotNull final String parameters, @NotNull final String body) {
        assertThat(check(parameters, "int", body).errors()).isEmpty();
    }

    @Test
    @DisplayName("all missing fields are listed in one help")
    void listsMissingFields() {
        final CheckSupport.Prepared prepared = CheckSupport.prepare(CheckSupport.wrap(DECLARATIONS, "", "int",
                "let p = Point { }; p.x"), CheckSupport.NAME, Budget.builder().build());

        CheckSupport.check(prepared);

        assertThat(prepared.diagnostics().snapshot().all()).hasSize(1);
        assertThat(prepared.diagnostics().snapshot().all().getFirst().notes().toString())
                .contains("missing: `x`, `y`");
    }

    @Test
    @DisplayName("a path reaches the items and variants of a module the file uses")
    void resolvesModules() {
        final Map<String, String> files = Map.of("lib.xini", "#xini 1\n#module lib\n#scripts allow\n\nscript {\n"
                        + " pub const LIMIT: int = 5;\n pub fn one() -> int = 1;\n const HIDDEN: int = 2;\n"
                        + " pub enum Mode { Fast, Slow(int) }\n}\n",
                "t.xini", "#xini 1\n#scripts allow\n#include 'lib.xini'\n\nscript {\n fn good() -> int {\n"
                        + " let m = lib::Mode::Slow(1); let f = lib::Mode::Fast; lib::one() + lib::LIMIT\n }\n"
                        + " fn hidden() -> int = lib::HIDDEN;\n fn gone() -> int = lib::NOPE;\n"
                        + " fn member() -> int { let m = lib::Mode::Nope; 0 }\n}\n");
        final CheckSupport.Outcome good = CheckSupport.run(files, "t.xini", "good");
        final CheckSupport.Outcome hidden = CheckSupport.run(files, "t.xini", "hidden");
        final CheckSupport.Outcome gone = CheckSupport.run(files, "t.xini", "gone");
        final CheckSupport.Outcome member = CheckSupport.run(files, "t.xini", "member");

        assertThat(good.errors()).isEmpty();
        assertThat(CheckSupport.data(CheckSupport.letValue(good, 0))).isEqualTo("Mode#1{0: int:1}");
        assertThat(CheckSupport.data(CheckSupport.letValue(good, 1))).isEqualTo("Mode#0{}");
        assertThat(hidden.errors()).containsExactly("XINI2204");
        assertThat(gone.errors()).containsExactly("XINI2201");
        assertThat(gone.first("XINI2201").message()).isEqualTo("cannot find `NOPE` in module `lib`");
        assertThat(member.errors()).containsExactly("XINI2209");
    }

    @Test
    @DisplayName("a chain of names is a preprocessor symbol unless its first name is a local")
    void resolvesDottedSymbols() {
        final CheckSupport.Outcome symbol = CheckSupport.run(CheckSupport.wrapWithHeader("", "", "string",
                "os.family"), CheckSupport.NAME);
        final CheckSupport.Outcome local = CheckSupport.run(CheckSupport.wrapWithHeader("", "os: int", "string",
                "os.family"), CheckSupport.NAME);
        final CheckSupport.Outcome longer = CheckSupport.run(CheckSupport.wrapWithHeader("", "", "string",
                "os.family.x"), CheckSupport.NAME);

        assertThat(symbol.errors()).isEmpty();
        assertThat(CheckSupport.tail(symbol)).isInstanceOf(HirExpr.Symbol.class);
        assertThat(local.errors()).containsExactly("XINI2209");
        assertThat(longer.errors()).containsExactly("XINI2209");
        assertThat(longer.first("XINI2209").message()).isEqualTo("no field or method `x` on type `string`");
    }

    @Test
    @DisplayName("a parameter without a type keeps its place, so a call has the right number of arguments")
    void untypedParameter() {
        final String declarations = "fn f(a, b: int) -> int = 1; struct S { x: int }"
                + " impl S { fn m(self, a, b: int) -> int = b; }";
        final CheckSupport.Outcome right = CheckSupport.run(CheckSupport.wrap(declarations, "s: S", "int",
                "f(1, 2) + s.m(1, 2)"), CheckSupport.NAME);
        final CheckSupport.Outcome wrong = CheckSupport.run(CheckSupport.wrap(declarations, "s: S", "int",
                "f(1) + s.m(1)"), CheckSupport.NAME);

        assertThat(right.errors()).doesNotContain("XINI2305");
        assertThat(wrong.errors()).filteredOn("XINI2305"::equals).hasSize(2);
    }
}
