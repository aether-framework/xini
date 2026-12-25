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
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies how calls of host functions and of the functions of a capability are typed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class TypeCheckerExternTest {

    /**
     * Declarations of a file that asks the host for everything.
     */
    private static final String ALL = "extern clock; extern random; extern env(\"A\", \"B C\");"
            + " extern fn f(x: int) -> string; extern fn g(); @volatile extern fn rate(a: string, b: double) -> double;"
            + " fn own(x: int) -> int { x } ";

    @ParameterizedTest(name = "{0} is {1}")
    @DisplayName("a call has the type that its declaration or its capability gives")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            clock::now()              | offsetdatetime | clock::now()
            clock::unix_millis()      | long           | clock::unix_millis()
            random::next_long()       | long           | random::next_long()
            random::next_int(6)       | int            | random::next_int(int:6)
            random::next_double()     | double         | random::next_double()
            env::get("A")             | string?        | env::get(string:A)
            env::get("B C")           | string?        | env::get(string:B C)
            env::get("\\u{41}")        | string?        | env::get(string:A)
            env::get("A") ?? "x"      | string         | (env::get(string:A) ?? string:x)
            host::f(1)                | string         | host::f(int:1)
            host::g()                 | ()             | host::g()
            host::rate("a", 1)        | double         | volatile host::rate(string:a, double:1.0)
            host::f(random::next_int(2)) | string      | host::f(random::next_int(int:2))
            """)
    void typesCalls(@NotNull final String call, @NotNull final String type, @NotNull final String tree) {
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith(ALL, "", "int", "let v = " + call + "; 0");

        assertThat(outcome.errors()).isEmpty();
        assertThat(CheckSupport.letValue(outcome, 0).type().name()).isEqualTo(type);
        assertThat(CheckSupport.data(CheckSupport.letValue(outcome, 0))).isEqualTo(tree);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a wrong call is one report and poison, and its arguments are typed once")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            host::nope(1)               | XINI2616 | host function `nope` is not declared; add `extern fn nope(...)`
            host::nope(own("a"))        | XINI2616,XINI2301 | host function `nope` is not declared; add \
            `extern fn nope(...)`
            clock::later()              | XINI2201 | cannot resolve function `later` in module `clock`
            random::next_float(1)       | XINI2201 | cannot resolve function `next_float` in module `random`
            env::set("A", "b")          | XINI2201 | cannot resolve function `set` in module `env`
            clock::NOW()                | XINI2201 | cannot resolve function `NOW` in module `clock`
            host::f()                   | XINI2305 | any
            host::f(1, own("a"))        | XINI2305,XINI2301 | any
            random::next_int()          | XINI2305 | any
            clock::now(1)               | XINI2305 | any
            env::get()                  | XINI2305 | any
            env::get("A", "B C")        | XINI2305 | any
            env::get("\\q")              | XINI1001 | any
            host::f::g(1)               | XINI2209 | any
            clock::now::x()             | XINI2209 | any
            """)
    void reportsOnce(@NotNull final String call, @NotNull final String codes, @NotNull final String message) {
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith(ALL, "", "int",
                "let v = " + call + "; let w: int = v; 0");

        assertThat(outcome.errors()).containsExactlyInAnyOrder(codes.split(","));
        assertThat(CheckSupport.letValue(outcome, 0)).isInstanceOf(HirExpr.Error.class);
        if (!message.equals("any")) {
            assertThat(outcome.first(codes.split(",")[0]).message()).isEqualTo(message);
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("an argument of a wrong type is one report, and the call keeps its type")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            host::f("a")                | string
            random::next_int(1L)        | int
            host::rate("a", "b")        | double
            """)
    void reportsWrongArguments(@NotNull final String call, @NotNull final String type) {
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith(ALL, "", "int",
                "let v: " + type + " = " + call + "; 0");

        assertThat(outcome.errors()).containsExactly("XINI2301");
        assertThat(CheckSupport.letValue(outcome, 0).type().name()).isEqualTo(type);
    }

    @ParameterizedTest(name = "{0} {1}")
    @DisplayName("a call of a declaration with a report of its own is poison without another report")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            extern fn f(a: int, a: int) -> int;   | host::f(1, 2)
            extern fn f(a: int, a: int) -> int;   | host::f("a", "b")
            extern fn f(a) -> int;                | host::f(1)
            extern fn f(a, b: int) -> int;        | host::f(1, "b")
            extern fn f(a: , b: int) -> int;      | host::f(1)
            extern fn f(: int, b: int) -> int;    | host::f(1, 2)
            extern fn f(a: int) -> ;              | host::f("a")
            extern fn f -> int;                   | host::f(1)
            extern fn f(a: Missing, b: int) -> int; | host::f(1, "b")
            extern fn f(a: Missing) -> int;       | host::f()
            extern fn f(a: int) -> Missing;       | host::f("a")
            extern fn f(a: int) -> List<Missing>; | host::f("a", 1)
            """)
    void damagedDeclarationsAreReportedOnce(@NotNull final String declaration, @NotNull final String call) {
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith(declaration, "", "int",
                "let v = " + call + "; let w: int = v; 0");

        assertThat(outcome.errors()).isEmpty();
        assertThat(CheckSupport.letValue(outcome, 0)).isInstanceOf(HirExpr.Error.class);
    }

    @Test
    @DisplayName("the arguments of a call of a damaged declaration are typed once")
    void damagedDeclarationsTypeTheirArguments() {
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith(
                "extern fn f(a: int, a: int) -> int; fn own(x: int) -> int { x }", "", "int",
                "let v = host::f(own(\"a\"), 2); 0");

        assertThat(outcome.errors()).containsExactly("XINI2301");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the name of a variable is one plain literal that the file declares")
    @ValueSource(strings = {"env::get(name)", "env::get(\"A\" + \"B\")", "env::get(\"\\{name}\")", "env::get((\"A\"))",
            "env::get('A')", "env::get(\"NOPE\")", "env::get(\"a\")", "env::get(\"\")", "env::get(1)",
            "env::get(\"A \")", "env::get({ \"A\" })"})
    void needsLiteralNames(@NotNull final String call) {
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith(ALL, "name: string", "int", "let v = " + call
                + "; 0");

        assertThat(outcome.errors()).containsExactly("XINI2614");
        assertThat(outcome.first("XINI2614").message())
                .isEqualTo("`env::get` needs a literal name declared by `extern env`");
        assertThat(CheckSupport.letValue(outcome, 0)).isInstanceOf(HirExpr.Error.class);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a file that declares nothing gets one report for each call")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            host::f(1)             | XINI2616 | host function `f` is not declared; add `extern fn f(...)`
            clock::now()           | XINI2619 | capability `clock` is not declared; add `extern clock;`
            clock::unix_millis()   | XINI2619 | capability `clock` is not declared; add `extern clock;`
            random::next_int(3)    | XINI2619 | capability `random` is not declared; add `extern random;`
            random::next_int()     | XINI2619 | capability `random` is not declared; add `extern random;`
            env::get("A")          | XINI2614 | `env::get` needs a literal name declared by `extern env`
            """)
    void needsDeclarations(@NotNull final String call, @NotNull final String code, @NotNull final String message) {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "int", "let v = " + call + "; 0");

        assertThat(outcome.errors()).containsExactly(code);
        assertThat(outcome.first(code).message()).isEqualTo(message);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a host function is no value")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            let v = [1].map(host::f);        | XINI2208 | host function       | host::f
            let v = host::f;                 | XINI2208 | host function       | host::f
            let v = host::nope;              | XINI2208 | host function       | host::nope
            let v = clock::now;              | XINI2208 | capability function | clock::now
            let v = env::get;                | XINI2208 | capability function | env::get
            let v = clock::later;            | XINI2201 | later               | clock
            let v = host::P { x: 1 };        | XINI2208 | host function       | host::P
            match 1 { host::f => 1, _ => 2 } | XINI2208 | host function       | host::f
            let v = host::f::g;              | XINI2209 | g                   | host::f
            """)
    void refusesNamesWithoutCall(@NotNull final String statement, @NotNull final String code,
                                 @NotNull final String kind, @NotNull final String name) {
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith(ALL, "", "int", statement + " 0");

        assertThat(outcome.errors()).containsExactly(code);
        assertThat(outcome.first(code).message()).contains(kind, name);
    }

    @Test
    @DisplayName("an optional text of the environment is no text")
    void environmentIsOptional() {
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith(ALL, "", "string", "env::get(\"A\") + \"x\"");

        assertThat(outcome.errors()).containsExactly("XINI2307");
    }

    @Test
    @DisplayName("a type of the file named like a qualifier comes first")
    void ownTypesComeFirst() {
        final String types = "struct host { x: int } impl host { fn make() -> int { 1 } } enum clock { now(int) } ";
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith(types, "", "int",
                "let a = host::make(); let b = clock::now(2); a");

        assertThat(outcome.errors()).isEmpty();
        assertThat(CheckSupport.letValue(outcome, 0)).isInstanceOf(HirExpr.CallMethod.class);
        assertThat(CheckSupport.letValue(outcome, 1)).isInstanceOf(HirExpr.VariantOf.class);
    }

    @Test
    @DisplayName("a declaration in another file does not count, also when that file is imported")
    void declarationsBelongToTheirFile() {
        final CheckSupport.Outcome outcome = CheckSupport.run(Map.of("t.xini", """
                #xini 1
                #include 'base.xini'
                #scripts allow
                script {
                  use base::*;
                  fn t() -> int { let a = host::f(1); let b = clock::now(); let c = env::get("A"); 0 }
                }
                """, "base.xini", "#xini 1\n#module base\n#scripts allow\nscript { extern fn f(x: int) -> int;"
                + " extern clock; extern env(\"A\"); pub fn one() -> int { 1 } }\n"), "t.xini", "t");

        assertThat(outcome.errors()).containsExactly("XINI2616", "XINI2619", "XINI2614");
    }

    @Test
    @DisplayName("a refused declaration of the file has its own report, so a call is silent poison")
    void refusedDeclarationsAreSilent() {
        final CheckSupport.Outcome outcome = CheckSupport.run(CheckSupport.wrapWithHeader("#define call 1", "", "int",
                "let a = host::call(1); 0\n }\n extern fn call(x: int) -> int;\n fn last() -> int { 0"), "t");

        assertThat(outcome.errors()).isEmpty();
        assertThat(CheckSupport.letValue(outcome, 0)).isInstanceOf(HirExpr.Error.class);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("calls nested deeper than the limit are one report and a tree within the limit")
    @ValueSource(strings = {"host::same(", "random::next_int("})
    void limitsDepth(@NotNull final String call) {
        final String declarations = "extern random; extern fn same(x: int) -> int;";
        final int rejected = TypeChecker.MAX_DEPTH + 10;
        final CheckSupport.Outcome deep = CheckSupport.bodyWith(declarations, "", "int",
                call.repeat(rejected) + "1" + ")".repeat(rejected));
        final CheckSupport.Outcome chain = CheckSupport.bodyWith(declarations, "", "int",
                "-".repeat(250) + call.repeat(10) + "1" + ")".repeat(10));
        final CheckSupport.Outcome accepted = CheckSupport.bodyWith(declarations, "", "int",
                call.repeat(50) + "1" + ")".repeat(50));

        assertThat(accepted.errors()).isEmpty();
        assertThat(CheckSupport.depth(accepted.function().body())).isEqualTo(52);
        assertThat(chain.errors()).containsExactly("XINI2118");
        assertThat(deep.errors()).hasSizeLessThanOrEqualTo(1);
        assertThat(CheckSupport.depth(chain.function().body())).isLessThanOrEqualTo(TypeChecker.MAX_DEPTH + 2);
    }

    @Test
    @DisplayName("a call that never gets its argument never yields")
    void neverArguments() {
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith(ALL, "", "int", "host::f(return 1);");

        assertThat(outcome.errors()).isEmpty();
        assertThat(CheckSupport.nodes(outcome.function().body()).stream().filter(HirExpr.CallHost.class::isInstance)
                .map(node -> node.type().name()).toList()).isEqualTo(List.of("never"));
    }
}
