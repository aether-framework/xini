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
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.HirMethod;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies calls of methods and associated functions, and the check of a method itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerMethodTest {
    private static final String DECLARATIONS = "struct Point { x: int, y: int }"
            + " enum Sink { Console, Extra }"
            + " impl Point { fn plus(self, by: long) -> long = by; fn origin() -> Point = Point { x: 0, y: 0 };"
            + " fn scaled(by: u8) -> int = 1; }"
            + " impl Sink { fn code(self) -> int = 1; }";

    @NotNull
    private static CheckSupport.Outcome check(@NotNull final String parameters, @NotNull final String result,
                                              @NotNull final String body) {
        return CheckSupport.bodyWith(DECLARATIONS, parameters, result, body);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("method calls carry their owner and name, with the receiver first")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            p: Point ~ long ~ p.plus(2) ~ Point::plus(p, long:2)
            @@ ~ Point ~ Point::origin() ~ Point::origin()
            @@ ~ int ~ Point::scaled(3) ~ Point::scaled(u8:3)
            @@ ~ long ~ Point::origin().plus(1) ~ Point::plus(Point::origin(), long:1)
            @@ ~ int ~ Sink::Extra.code() ~ Sink::code(Sink#1{})
            """)
    void acceptsCalls(@NotNull final String parameters, @NotNull final String result, @NotNull final String body,
            @NotNull final String expected) {
        final CheckSupport.Outcome outcome = check(parameters, result, body);

        assertThat(outcome.errors()).as(body).isEmpty();
        assertThat(CheckSupport.data(CheckSupport.tail(outcome))).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("a wrong method call is one error")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            p: Point ~ int ~ p.nope(1) ~ XINI2209
            p: Point ~ int ~ p.origin() ~ XINI2208
            p: Point ~ long ~ Point::plus(1) ~ XINI2208
            p: Point ~ int ~ let v = p.nope(|x| x); 0 ~ XINI2209
            p: Point ~ long ~ p.plus() ~ XINI2305
            p: Point ~ long ~ p.plus(1, 2) ~ XINI2305
            p: Point ~ long ~ p.plus("a") ~ XINI2301
            p: Point ~ int ~ p.plus<int>(1); 0 ~ XINI2208
            @@ ~ int ~ Point::gone(1) ~ XINI2209
            @@ ~ int ~ let f = |x| x.nope(); 0 ~ XINI2304
            @@ ~ int ~ gone.nope(1) ~ XINI2201
            n: int ~ int ~ n.gone() ~ XINI2209
            """)
    void rejectsCalls(@NotNull final String parameters, @NotNull final String result, @NotNull final String body,
            @NotNull final String expected) {
        final CheckSupport.Outcome outcome = check(parameters, result, body);

        assertThat(outcome.errors()).as(body).containsExactly(expected);
    }

    @Test
    @DisplayName("the messages name the method, the type and what was expected")
    void namesTheProblem() {
        assertThat(check("p: Point", "int", "p.nope(1)").first("XINI2209").message())
                .isEqualTo("no field or method `nope` on type `Point`");
        assertThat(check("p: Point", "int", "p.origin()").first("XINI2208").message())
                .isEqualTo("expected a method, found associated function `origin`");
    }

    @Test
    @DisplayName("the receiver of a method is the local 0 with the name self, also in a closure")
    void checksMethods() {
        final String declarations = "struct Point { x: int } impl Point { fn read(self, by: int) -> int = self.x + by;"
                + " fn make() -> Point = Point { x: 1 }; fn later(self) -> int { let f = || self.x; f() }"
                + " fn quiet(self) -> int = 1; }";
        final CheckSupport.MethodOutcome read = CheckSupport.method(declarations, "Point", 0);
        final CheckSupport.MethodOutcome make = CheckSupport.method(declarations, "Point", 1);
        final CheckSupport.MethodOutcome later = CheckSupport.method(declarations, "Point", 2);
        final CheckSupport.MethodOutcome quiet = CheckSupport.method(declarations, "Point", 3);

        assertThat(read.codes()).isEmpty();
        assertThat(read.method().parameters()).containsExactly(new LocalId(0, "self"), new LocalId(1, "by"));
        assertThat(read.method().method().name()).isEqualTo("read");
        assertThat(read.method().signature().result()).isEqualTo(CheckType.INT);
        assertThat(CheckSupport.data(((HirExpr.Binary) read.method().body()).left())).isEqualTo("self.0");
        assertThat(make.codes()).isEmpty();
        assertThat(make.method().parameters()).isEmpty();
        assertThat(later.codes()).isEmpty();
        final HirExpr.Closure closure = (HirExpr.Closure) CheckSupport.nodes(later.method().body()).stream()
                .filter(HirExpr.Closure.class::isInstance).findFirst().orElseThrow();
        assertThat(closure.captures()).containsExactly(new LocalId(0, "self"));
        assertThat(quiet.codes()).isEmpty();
    }

    @Test
    @DisplayName("a repeated method that differs in its receiver is checked with error types and no follow-up error")
    void poisonsRejectedMethods() {
        final CheckSupport.MethodOutcome second = CheckSupport.method("struct Point { x: int }"
                + " impl Point { fn a(self) -> int = self.x; fn a(b: int) -> string = b; }", "Point", 1);

        assertThat(second.codes()).isEmpty();
        assertThat(second.method().signature().result()).isEqualTo(CheckType.ERROR);
        assertThat(second.method().parameters()).containsExactly(new LocalId(0, "b"));
    }

    @Test
    @DisplayName("assigning self or a part of it is XINI2311")
    void keepsTheReceiverUnchanged() {
        final CheckSupport.MethodOutcome part = CheckSupport.method("struct Point { x: int }"
                + " impl Point { fn a(self) -> int { self.x = 1; 0 } }", "Point", 0);

        assertThat(part.codes()).containsExactly("XINI2311");
    }

    @Test
    @DisplayName("a method is checked for a struct or an enum of the checker's file only, and once")
    void validatesTheOwner() {
        final CheckSupport.Prepared prepared = CheckSupport.prepare(CheckSupport.wrap(DECLARATIONS, "", "int", "0"),
                CheckSupport.NAME, Budget.builder().build());
        final TypeChecker checker = TypeChecker.create(prepared.environment());

        assertThatThrownBy(() -> checker.checkMethod(prepared.item(), prepared.declaration()))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("not a struct or an enum: FN");
        assertThatThrownBy(() -> checker.checkMethod(null, prepared.declaration()))
                .isInstanceOf(NullPointerException.class);
        final HirMethod method = checker.checkMethod(CheckSupport.item(prepared, "Point", XiniNamespace.TYPE),
                CheckSupport.functions(prepared).getFirst());
        assertThat(method.method().name()).isEqualTo("plus");
        assertThatThrownBy(() -> checker.checkFunction(prepared.item(), prepared.declaration()))
                .isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a repeated method is checked with error types, whatever its parameters are called")
    @ValueSource(strings = {
            "impl Point { fn a(self, b: int) -> int = b; fn a(self, c: string) -> string = c; }",
            "impl Point { fn a(self, b: int) -> int = b; fn a(self, b: string) -> string = b; }",
            "impl Point { fn a(self, b: int) -> int = b; } impl Point { fn a(self, b: string) -> string = b; }"})
    void poisonsRepeatedMethods(@NotNull final String methods) {
        final String declarations = "struct Point { x: int } " + methods;
        final CheckSupport.MethodOutcome first = CheckSupport.method(declarations, "Point", 0);
        final CheckSupport.MethodOutcome second = CheckSupport.method(declarations, "Point", 1);

        assertThat(first.codes()).isEmpty();
        assertThat(first.method().signature().result()).isEqualTo(CheckType.INT);
        assertThat(second.codes()).isEmpty();
        assertThat(second.method().signature().result()).isEqualTo(CheckType.ERROR);
    }

    @Test
    @DisplayName("a method of another type with the same name does not count as a repetition")
    void keepsMethodsOfOtherTypes() {
        final String declarations = "struct Point { x: int } struct Other { x: int }"
                + " impl Other { fn a(self, b: int) -> int = b; } impl Point { fn a(self, b: string) -> string = b; }";
        final CheckSupport.MethodOutcome second = CheckSupport.method(declarations, "Point", 1);

        assertThat(second.codes()).isEmpty();
        assertThat(second.method().signature().result()).isEqualTo(CheckType.STRING);
    }

    @Test
    @DisplayName("a repeated function is checked with error types")
    void poisonsRepeatedFunctions() {
        final CheckSupport.Prepared prepared = CheckSupport.prepare(CheckSupport.wrap(
                "fn a(b: int) -> int = b; fn a(c: string) -> string = c;", "", "int", "0"), CheckSupport.NAME,
                Budget.builder().build());
        final HirFunction second = TypeChecker.create(prepared.environment()).checkFunction(
                CheckSupport.item(prepared, "a", XiniNamespace.VALUE), CheckSupport.functions(prepared).get(1));

        assertThat(prepared.reported()).isEmpty();
        assertThat(second.signature().result()).isEqualTo(CheckType.ERROR);
    }
}
