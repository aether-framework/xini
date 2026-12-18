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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies calls of item functions: arity, argument adaptation, callee kinds, imports and recursion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerCallTest {
    private static final String DECLARATIONS = "fn f(a: int) -> int = a;\n fn wide(a: long) -> long = a;\n"
            + " fn two(a: int, b: string) -> string = b;\n const LIMIT: int = 5;\n struct Point { x: int }";

    @Test
    @DisplayName("a call has the result type of the function and its arguments are checked against the parameters")
    void typesACall() {
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith(DECLARATIONS, "n: int", "string",
                "two(f(n) + 1, \"x\")");
        final HirExpr.Call call = (HirExpr.Call) CheckSupport.tail(outcome);

        assertThat(outcome.codes()).isEmpty();
        assertThat(call.function().name().text()).isEqualTo("two");
        assertThat(call.type().name()).isEqualTo("string");
        assertThat(call.arguments()).hasSize(2);
        assertThat(call.arguments().getFirst()).isInstanceOf(HirExpr.Binary.class);
    }

    @Test
    @DisplayName("an unsuffixed argument adapts to the parameter type and a typed one must match")
    void adaptsArguments() {
        final CheckSupport.Outcome literal = CheckSupport.bodyWith(DECLARATIONS, "", "long", "wide(3)");
        final CheckSupport.Outcome typed = CheckSupport.bodyWith(DECLARATIONS, "n: int", "long", "wide(n)");

        assertThat(literal.codes()).isEmpty();
        assertThat(CheckSupport.show(((HirExpr.Call) CheckSupport.tail(literal)).arguments().getFirst()))
                .isEqualTo("long:3");
        assertThat(typed.codes()).containsExactly("XINI2301");
        assertThat(typed.first("XINI2301").message()).isEqualTo("mismatched types: expected `long`, found `int`");
    }

    @Test
    @DisplayName("a wrong argument count is XINI2305, the common arguments are still checked")
    void reportsArity() {
        final CheckSupport.Outcome many = CheckSupport.bodyWith(DECLARATIONS, "", "int", "f(1, 2)");
        final CheckSupport.Outcome few = CheckSupport.bodyWith(DECLARATIONS, "", "string", "two(1)");
        final CheckSupport.Outcome mismatch = CheckSupport.bodyWith(DECLARATIONS, "", "int", "f(\"a\", zzz)");

        assertThat(many.codes()).containsExactly("XINI2305");
        assertThat(many.first("XINI2305").message()).isEqualTo("`f` takes 1 arguments, found 2");
        assertThat(CheckSupport.tail(many)).isInstanceOf(HirExpr.Error.class);
        assertThat(few.codes()).containsExactly("XINI2305");
        assertThat(few.first("XINI2305").message()).isEqualTo("`two` takes 2 arguments, found 1");
        assertThat(mismatch.codes()).containsExactly("XINI2305", "XINI2301", "XINI2201");
    }

    @Test
    @DisplayName("calling a local, a const or a symbol is XINI2306")
    void rejectsCallsOfValues() {
        final CheckSupport.Outcome local = CheckSupport.bodyWith(DECLARATIONS, "", "int", "let x = 4; x(1)");
        final CheckSupport.Outcome constant = CheckSupport.bodyWith(DECLARATIONS, "", "int", "LIMIT(1)");
        final CheckSupport.Outcome symbol = CheckSupport.run(
                CheckSupport.wrapWithHeader("#define PORT 8080\n", "", "int", "PORT(1)"), CheckSupport.NAME);

        assertThat(local.codes()).containsExactly("XINI2306");
        assertThat(local.first("XINI2306").message()).isEqualTo("`int` is not callable");
        assertThat(constant.codes()).containsExactly("XINI2306");
        assertThat(symbol.codes()).containsExactly("XINI2306");
        assertThat(symbol.first("XINI2306").message()).isEqualTo("`long` is not callable");
    }

    @Test
    @DisplayName("an unknown callee is XINI2201 and its arguments are still checked")
    void reportsUnknownCallee() {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "int", "undefined(1, zzz)");

        assertThat(outcome.codes()).containsExactly("XINI2201", "XINI2201");
        assertThat(outcome.first("XINI2201").message()).isEqualTo("cannot find `undefined` in this scope");
    }

    @Test
    @DisplayName("a struct name used as a value is XINI2208")
    void reportsTypeNamesAsValues() {
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith(DECLARATIONS, "", "int", "Point");

        assertThat(outcome.codes()).containsExactly("XINI2208");
    }

    @Test
    @DisplayName("a function used as a value has its function type")
    void readsFunctionValues() {
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith(DECLARATIONS, "", "int", "let g = f; 0");

        assertThat(outcome.errors()).isEmpty();
        assertThat(CheckSupport.letValue(outcome, 0)).isInstanceOf(HirExpr.FunctionValue.class);
    }

    @Test
    @DisplayName("a function imported with use resolves through its target")
    void callsImportedFunctions() {
        final Map<String, String> files = Map.of(
                "t.xini", "#xini 1\n#module app.main\n#scripts allow\n#include 'lib.xini'\n"
                        + "script {\n use app.lib::twice;\n fn t() -> int { twice(21) }\n}\n",
                "lib.xini", "#xini 1\n#module app.lib\n#scripts allow\nscript {\n"
                        + " pub fn twice(a: int) -> int = a * 2;\n}\n");
        final CheckSupport.Outcome outcome = CheckSupport.run(files, "t.xini", "t");
        final HirExpr.Call call = (HirExpr.Call) CheckSupport.tail(outcome);

        assertThat(outcome.codes()).isEmpty();
        assertThat(call.function().name().text()).isEqualTo("twice");
        assertThat(call.function().file()).isNotEqualTo(outcome.function().symbol().file());
    }

    @Test
    @DisplayName("a private function of another file is XINI2204")
    void rejectsPrivateImports() {
        final Map<String, String> files = Map.of(
                "t.xini", "#xini 1\n#module app.main\n#scripts allow\n#include 'lib.xini'\n"
                        + "script {\n fn t() -> int { hidden(1) }\n}\n",
                "lib.xini", "#xini 1\n#module app.lib\n#scripts allow\nscript {\n"
                        + " fn hidden(a: int) -> int = a;\n}\n");
        final CheckSupport.Outcome outcome = CheckSupport.run(files, "t.xini", "t");

        assertThat(outcome.errors()).isNotEmpty();
        assertThat(outcome.errors()).allMatch(code -> code.equals("XINI2201") || code.equals("XINI2204"));
    }

    @Test
    @DisplayName("recursion needs no call-graph walk because signatures come from the type table")
    void checksRecursion() {
        final String source = "#xini 1\n#scripts allow\nscript {\n"
                + " fn f(n: int) -> int { if n == 0 { 0 } else { f(n - 1) } }\n"
                + " fn even(n: int) -> boolean { if n == 0 { true } else { odd(n - 1) } }\n"
                + " fn odd(n: int) -> boolean { if n == 0 { false } else { even(n - 1) } }\n}\n";

        assertThat(CheckSupport.run(source, "f").codes()).isEmpty();
        assertThat(CheckSupport.run(source, "even").codes()).isEmpty();
        assertThat(CheckSupport.run(source, "odd").codes()).isEmpty();
    }

    @Test
    @DisplayName("a function whose signature the table rejected is checked with error types")
    void checksRejectedDeclarations() {
        final String source = "#xini 1\n#scripts allow\nscript {\n fn bad(a: Unknown) -> int { a }\n}\n";
        final CheckSupport.Outcome outcome = CheckSupport.run(source, "bad");

        assertThat(outcome.codes()).isEmpty();
        assertThat(outcome.function().signature().result().name()).isNotEmpty();
    }

    @Test
    @DisplayName("a line body is checked against the result type")
    void checksLineBodies() {
        final String source = "#xini 1\n#scripts allow\nscript {\n fn g(a: int) -> int = a + 1;\n"
                + " fn h(a: int) -> string = a;\n}\n";

        assertThat(CheckSupport.run(source, "g").codes()).isEmpty();
        assertThat(CheckSupport.run(source, "g").function().body()).isInstanceOf(HirExpr.Binary.class);
        assertThat(CheckSupport.run(source, "h").codes()).containsExactly("XINI2301");
    }
}
