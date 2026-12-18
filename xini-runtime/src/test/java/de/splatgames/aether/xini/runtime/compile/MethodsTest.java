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

package de.splatgames.aether.xini.runtime.compile;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.GuestFrame;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.MethodRef;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies calls of methods.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MethodsTest {

    /**
     * Types with methods and functions that call them.
     */
    @NotNull
    private static final String ITEMS = "struct Point { x: int, y: int } enum Color { Red, Mixed(int) }"
            + " const PAIR: (int, int) = (1, 2); "
            + Program.methods("Point", "fn sum(self) -> int { self.x + self.y }"
            + " fn moved(self, d: int) -> Point { let mut p = self; p.x += d; p }"
            + " fn down(self, n: int) -> int { if n == 0 { self.x } else { self.down(n - 1) + 1 } }"
            + " fn even(self, n: int) -> boolean { if n == 0 { true } else { odd(self, n - 1) } }"
            + " fn half(self) -> double { 0.5 }"
            + " fn over(self) -> int { self.x / 0 }"
            + " fn quit(self) -> int { return self.y; 1 }"
            + " fn nothing(self) { }"
            + " fn bad(self) -> int { PAIR.0 }"
            + " fn worse(self, n: int) -> int { PAIR.0 }"
            + " fn make(x: int) -> Point { Point { x: x, y: x + 1 } }"
            + " fn origin() -> Point { Point::make(0) }")
            + Program.methods("Color", "fn level(self) -> int { match self { Color::Red => 1, Color::Mixed(n) => n } }"
            + " fn name(self) -> string { \"c\\{self.level()}\" }")
            + "fn odd(p: Point, n: int) -> boolean { if n == 0 { false } else { p.even(n - 1) } }"
            + " fn p(x: int) -> Point { Point { x: x, y: 2 } } fn opt(b: boolean) -> Point? {"
            + " if b { Some(p(5)) } else { None } }"
            + " fn traps() -> int { 1 / 0 } ";

    @ParameterizedTest(name = "{2}")
    @DisplayName("a method yields the expected value, whatever its receiver is")
    @CsvSource(delimiter = '~', textBlock = """
            int     ~ 3    ~ let v = p(1); v.sum()
            int     ~ 3    ~ p(1).sum()
            int     ~ 7    ~ Point { x: 3, y: 4 }.sum()
            int     ~ 13   ~ p(1).moved(10).sum()
            int     ~ 47   ~ let v = p(2); let w = v.moved(5); v.sum() * 10 + w.x
            int     ~ 42   ~ p(2).down(40)
            boolean ~ true ~ p(1).even(10)
            boolean ~ false ~ p(1).even(7)
            double  ~ 0.5  ~ p(1).half()
            int     ~ 2    ~ p(1).quit()
            ()      ~ ()   ~ p(1).nothing()
            int     ~ 1    ~ p(1).nothing(); 1
            int     ~ 1    ~ Color::Red.level()
            int     ~ 9    ~ let c = Color::Mixed(9); c.level()
            string  ~ c4   ~ Color::Mixed(4).name()
            int     ~ 7    ~ match opt(true) { Some(v) => v.sum(), None => 0 }
            int     ~ 3    ~ (opt(false) ?? p(1)).sum()
            int     ~ 8    ~ [p(1), p(6)][1].sum()
            int     ~ 3    ~ let v = p(1); let f = || v.sum(); f()
            int     ~ 4    ~ let mut v = p(1); v = v.moved(1); v.sum()
            int     ~ 6    ~ p(return 6).sum()
            int     ~ 6    ~ p(1).moved(return 6).sum()
            int     ~ 3    ~ Point::make(1).sum()
            int     ~ 1    ~ Point::origin().sum()
            int     ~ 5    ~ Point::make(return 5).sum()
            """)
    void yields(@NotNull final String type, @NotNull final String expected, @NotNull final String body) {
        assertThat(program(type, body).run(ExecutionContext.create())).isEqualTo(expected);
    }

    @Test
    @DisplayName("a method call is charged like a call of a function with the receiver as its first argument")
    void charges() {
        program("int", "let v = Point { x: 1, y: 2 }; v.sum()").requireCharges("3", 1, 3);
        program("int", "Point { x: 1, y: 2 }.down(3)").requireCharges("4", 4, 3);
        program("int", "Point::make(1).y").requireCharges("2", 1, 3);
        program("int", "Point { x: 1, y: 2 }.moved(3).x").requireCharges("4", 1, 6);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the receiver is evaluated first, and a trap names the method and its type")
    @CsvSource(delimiter = '~', textBlock = """
            p(1).over()            ~ me.x / 0 ~ Point::over, <main>
            p(1 / 0).moved(traps()).sum() ~ 1 / 0 ~ <main>
            p(1).moved(traps()).sum()     ~ 1 / 0    ~ traps, <main>
            """)
    void locatesTraps(@NotNull final String body, @NotNull final String location, @NotNull final String frames) {
        final Program program = program("int", body);
        final XiniTrap trap = assertThatExceptionOfType(XiniTrap.class)
                .isThrownBy(() -> program.run(ExecutionContext.create())).actual();

        assertThat(trap.code().id()).isEqualTo("XINI3002");
        assertThat(program.at(trap.location())).isEqualTo(location);
        assertThat(trap.guestStack().frames().stream().map(GuestFrame::functionName))
                .containsExactly(frames.split(", "));
    }

    @Test
    @DisplayName("a method is requested once, also when it is recursive or reached on several ways")
    void compilesOnce() {
        final Program program = program("int", "let v = p(1); v.down(2) + v.down(3) + v.sum()");

        assertThat(program.run(ExecutionContext.create())).isEqualTo("10");
        assertThat(program.requests()).containsExactly("p", "Point::down", "Point::sum");

        final Program shared = program("int", "p(1).sum()");
        final ClosureBackend backend = ClosureBackend.create(shared);
        for (int round = 0; round < 2; round++) {
            assertThat(CompileSupport.show(backend.compileBody(shared.body("t"), "server.port", false, false)
                    .evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT))).isEqualTo("3");
        }
        assertThat(shared.requests()).containsExactly("Point::sum", "p");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("an unsupported form in the body of a method is found, also where nothing reaches the call")
    @CsvSource({"p(1).bad()", "return 1; p(1).bad()", "p(1).worse(return 1)"})
    void refusesUnsupportedBodies(@NotNull final String body) {
        final Program program = program("int", body);

        assertThat(assertThatExceptionOfType(UnsupportedFormException.class).isThrownBy(program::compile).actual()
                .form()).isEqualTo("Constant");
    }

    @Test
    @DisplayName("a call that does not fit its method is an argument error")
    void refusesMisfits() {
        final XiniSymbol.Item owner = ((HirExpr.StructOf) ((HirExpr.Block) Program.of(ITEMS).read("p").body())
                .tail()).declaration();
        final MethodRef sum = new MethodRef(owner, "sum");
        final HirExpr one = new HirExpr.Literal(XiniValue.of(1), CheckType.INT, CompileSupport.SPAN);
        final HirExpr text = new HirExpr.Literal(XiniValue.of("a"), CheckType.STRING, CompileSupport.SPAN);

        for (final HirExpr call : List.of(
                new HirExpr.CallMethod(sum, List.of(), CheckType.INT, CompileSupport.SPAN),
                new HirExpr.CallMethod(sum, List.of(text, one), CheckType.INT, CompileSupport.SPAN),
                new HirExpr.CallMethod(sum, List.of(text), CheckType.STRING, CompileSupport.SPAN))) {
            final Program program = program("int", "1");
            program.replace("traps", call);
            assertThatIllegalArgumentException().isThrownBy(
                    () -> ClosureBackend.create(program).compileFunction(program.item("traps")));
        }
    }

    /**
     * Creates a program whose function {@code t} has a body.
     *
     * @param type result type
     * @param body statements and tail
     * @return the program
     */
    @NotNull
    private static Program program(@NotNull final String type, @NotNull final String body) {
        return Program.of(ITEMS + "fn t()" + ("()".equals(type) ? "" : " -> " + type) + " { " + body + " }");
    }
}
