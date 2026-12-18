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
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies assignments to a part of a variable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UpdateTest {

    /**
     * Items the bodies use.
     */
    @NotNull
    private static final String ITEMS = "struct Point { x: int, y: int }"
            + " struct Line { name: string, ends: List<Point> }"
            + " struct Mix { d: double, b: boolean, s: string, u: u8 }"
            + " fn p(x: int) -> Point { Point { x: x, y: 0 } } fn zero() -> int { 0 } ";

    @ParameterizedTest(name = "{1}")
    @DisplayName("an assignment changes the part it names and nothing else")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            5 2    ~ let mut v = Point { x: 1, y: 2 }; v.x = 5; "\\{v.x} \\{v.y}"
            1 7 3  ~ let mut v = [1, 2, 3]; v[1] = 7; "\\{v[0]} \\{v[1]} \\{v[2]}"
            1 7 3  ~ let mut v = [1, 2, 3]; v[1] += 5; "\\{v[0]} \\{v[1]} \\{v[2]}"
            1 9    ~ let mut v = (1, 2); v.1 = 9; "\\{v.0} \\{v.1}"
            3 5    ~ let mut v = ["a": 1]; v["a"] = 3; v["b"] = 5; "\\{v["a"]} \\{v["b"]}"
            4      ~ let mut v = ["a": 1]; v["a"] += 3; "\\{v["a"]}"
            1 8    ~ let mut v = [[1], [2]]; v[1][0] *= 4; "\\{v[0][0]} \\{v[1][0]}"
            b 3 4  ~ let mut v = ["k": Line { name: "a", ends: [p(3), p(1)] }]; v["k"].ends[1].x += 3;\
              v["k"].name = "b"; "\\{v["k"].name} \\{v["k"].ends[0].x} \\{v["k"].ends[1].x}"
            2.0 false ab 12 ~ let mut v = Mix { d: 1.5, b: true, s: "a", u: 3 }; v.d += 0.5; v.b = false;\
              v.s += "b"; v.u <<= 2; "\\{v.d} \\{v.b} \\{v.s} \\{v.u}"
            6      ~ let mut v = [0]; for i in 1..4 { v[0] += i; } "\\{v[0]}"
            2      ~ let mut v = [1]; let r = { v[0] = 2; }; "\\{v[0]}"
            """)
    void changesParts(@NotNull final String expected, @NotNull final String body) {
        assertThat(program(body).run(ExecutionContext.create())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("no other variable, element, loop or closure sees the change")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            1 5    ~ let a = [1]; let mut b = a; b[0] = 5; "\\{a[0]} \\{b[0]}"
            5 1    ~ let mut a = [1]; let b = a; a[0] = 5; "\\{a[0]} \\{b[0]}"
            5 1    ~ let mut a = p(1); let b = [a]; a.x = 5; "\\{a.x} \\{b[0].x}"
            1 5 1  ~ let l = [p(1)]; let mut m = ["a": l, "b": l]; m["a"][0].x = 5;\
              "\\{l[0].x} \\{m["a"][0].x} \\{m["b"][0].x}"
            6 10   ~ let mut a = [1, 2, 3]; let mut s = 0; for x in a { a[2] = 10; s += x; } "\\{s} \\{a[2]}"
            1 5    ~ let mut a = [1]; let f = || a[0]; a[0] = 5; "\\{f()} \\{a[0]}"
            1 5    ~ let a = [1]; let f = || { let mut b = a; b[0] = 5; b[0] }; let r = f(); "\\{a[0]} \\{r}"
            5 5 1  ~ let a = [1]; let f = || { let mut b = a; b[0] += 4; b[0] }; "\\{f()} \\{f()} \\{a[0]}"
            1 2    ~ let mut a = [p(1)]; let q = a[0]; a[0].x = 2; "\\{q.x} \\{a[0].x}"
            """)
    void keepsOtherValues(@NotNull final String expected, @NotNull final String body) {
        assertThat(program(body).run(ExecutionContext.create())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("indexes come first, then the old part, then the value, and the change starts from the current value")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            abv 6  ~ let mut l = ""; let mut v = [[1, 5]]; v[{ l += "a"; 0 }][{ l += "b"; 1 }] += { l += "v"; 1 };\
              "\\{l} \\{v[0][1]}"
            abv 1  ~ let mut l = ""; let mut v = [[1, 5]]; v[{ l += "a"; 0 }][{ l += "b"; 1 }] = { l += "v"; 1 };\
              "\\{l} \\{v[0][1]}"
            2      ~ let mut v = [1]; v[0] += { v[0] = 100; 1 }; "\\{v[0]}"
            1 8    ~ let mut v = [5, 6]; v[0] = { v = [7, 8]; 1 }; "\\{v[0]} \\{v[1]}"
            6 8    ~ let mut v = [5, 6]; v[0] += { v = [7, 8]; 1 }; "\\{v[0]} \\{v[1]}"
            3 9    ~ let mut v = [p(1)]; v[0].x += { v[0] = Point { x: 50, y: 9 }; 2 }; "\\{v[0].x} \\{v[0].y}"
            7 8 1  ~ let mut v = [5]; v[{ v = [7, 8, 9]; 2 }] = 1; "\\{v[0]} \\{v[1]} \\{v[2]}"
            """)
    void keepsTheOrder(@NotNull final String expected, @NotNull final String body) {
        assertThat(program(body).run(ExecutionContext.create())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("a part that does not exist traps at its index, and an operation that fails at the statement")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            XINI3004 ~ 1 + 1            ~ let mut v = [1]; v[1 + 1] = 2;
            XINI3004 ~ -1               ~ let mut v = [1]; v[-1] += 2;
            XINI3004 ~ 1                ~ let mut v = [1, 2]; v[1] = { v = [1]; 2 };
            XINI3004 ~ 1                ~ let mut v = [1, 2]; v[1] += { v = [1]; 2 };
            XINI3005 ~ "b"              ~ let mut v = ["a": 1]; v["b"] += 2;
            XINI3005 ~ "b"              ~ let mut v = ["a": 1]; v["b"] += 1 / 0;
            XINI3005 ~ "b"              ~ let mut v = ["a": [1]]; v["b"][0] = 2;
            XINI3005 ~ "b"              ~ let mut v = ["a": p(1)]; v["b"].x = 2;
            XINI3005 ~ "a"              ~ let mut v = ["a": 1]; v["a"] += { v = ["b": 1]; 2 };
            XINI3002 ~ v[0] /= zero()   ~ let mut v = [1]; v[0] /= zero();
            XINI3002 ~ 1 / 0            ~ let mut v = [1]; v[5] = 1 / 0;
            """)
    void locatesTraps(@NotNull final String code, @NotNull final String location, @NotNull final String body) {
        final Program program = program(body + " \"\"");
        final XiniTrap trap = assertThatExceptionOfType(XiniTrap.class)
                .isThrownBy(() -> program.run(ExecutionContext.create())).actual();

        assertThat(trap.code().id()).isEqualTo(code);
        assertThat(program.at(trap.location()).replaceAll(";$", "")).isEqualTo(location);
    }

    @Test
    @DisplayName("a change is charged what it copies of every container on its path")
    void charges() {
        program("let mut v = [1]; v[0] = 2; \"\"").requireCharges("", 0, 4);
        program("let mut v = [1]; v[0] += 2; \"\"").requireCharges("", 0, 4);
        program("let mut v = [[[1]]]; v[0][0][0] += 2; \"\"").requireCharges("", 0, 12);
        program("let mut v = [1: 1]; v[2] = 2; \"\"").requireCharges("", 0, 5);
        program("let mut v = [\"a\"]; v[0] += \"b\"; \"\"").requireCharges("", 0, 6);
        program("let mut v = (1, 2); v.0 = 2; \"\"").requireCharges("", 0, 6);
        program("let mut v = p(1); v.x = 2; \"\"").requireCharges("", 1, 6);
        program("let mut v = [(1, 2)]; v[0].1 = 2; \"\"").requireCharges("", 0, 10);
    }

    @ParameterizedTest(name = "{0} elements")
    @DisplayName("a change of a list or a map costs its building up to 16 units and no more for a larger one")
    @CsvSource({"14, 15", "15, 16", "16, 16", "200, 16"})
    void capsTheCharge(final int size, final long units) {
        final String numbers = IntStream.range(0, size).mapToObj(Integer::toString)
                .collect(Collectors.joining(", "));
        final String pairs = IntStream.range(0, size).mapToObj(key -> key + ": 1")
                .collect(Collectors.joining(", "));

        program("let mut v = [" + numbers + "]; v[3] = 2; \"\"").requireCharges("", 0, 1L + size + units);
        program("let mut v = [" + pairs + "]; v[3] = 2; \"\"").requireCharges("", 0, 1L + 2L * size + units);
        program("let mut v = [" + pairs + "]; v[-1] = 2; \"\"").requireCharges("", 0, 1L + 2L * size + units);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("an assignment pays for each key of its path once, and once more if an operator reads the old part")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            let mut v = ["ab": 1]; v["ab"] = 2; ""              ~ 4  ~ 5
            let mut v = ["ab": 1]; v["cd"] = 2; ""              ~ 4  ~ 5
            let mut v = ["ab": 1]; v["cde"] = 2; ""             ~ 5  ~ 5
            let mut v = ["ab": 1]; v["ab"] += 2; ""             ~ 6  ~ 5
            let mut v = ["ab": ["c": 1]]; v["ab"]["c"] = 2; ""  ~ 6  ~ 10
            let mut v = ["ab": ["c": 1]]; v["ab"]["c"] += 2; "" ~ 9  ~ 10
            let mut v = ["ab": [1]]; v["ab"][0] += 2; ""        ~ 6  ~ 9
            let mut v = [true: 1]; v[true] += 2; ""             ~ 0  ~ 5
            """)
    void chargesTheKeys(@NotNull final String body, final long steps, final long units) {
        program(body).requireCharges("", steps, units);
    }

    @Test
    @DisplayName("an operand that leaves the body is the last thing that runs")
    void leavesTheBody() {
        assertThat(program("let mut v = [1]; v[return \"i\"] = 2; \"\"").run(ExecutionContext.create()))
                .isEqualTo("i");
        assertThat(program("let mut v = [1]; v[0] = return \"v\"; \"\"").run(ExecutionContext.create()))
                .isEqualTo("v");
        assertThat(program("let mut v = [1]; v[0] += return \"o\"; \"\"").run(ExecutionContext.create()))
                .isEqualTo("o");
        assertThat(program("let mut v = [1, 2]; for i in 0..2 { v[i] = if i == 0 { continue } else { 5 }; }"
                + " \"\\{v[0]}\\{v[1]}\"").run(ExecutionContext.create())).isEqualTo("15");
    }

    @Test
    @DisplayName("compiled updates keep nothing between evaluations, on one thread or several")
    void keepsNoState() throws Exception {
        final CompiledScript script = program("let mut v = [0, 0]; for i in 0..1000 { v[i % 2] += i; }"
                + " \"\\{v[0]} \\{v[1]}\"").compile();
        final Callable<String> run = () -> CompileSupport.show(
                script.evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT));
        final ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            final List<Future<String>> results = new ArrayList<>();
            for (int index = 0; index < 8; index++) {
                results.add(workers.submit(run));
            }
            for (final Future<String> result : results) {
                assertThat(result.get(60, TimeUnit.SECONDS)).isEqualTo("249500 250000");
            }
        } finally {
            workers.shutdownNow();
        }
        assertThat(run.call()).isEqualTo("249500 250000");
    }

    @Test
    @DisplayName("a path or a value that does not fit the variable is an argument error")
    void refusesMisfits() {
        final CheckType pair = CheckType.tupleOf(List.of(CheckType.INT, CheckType.STRING));
        final HirExpr tuple = new HirExpr.TupleOf(List.of(number(), text()), pair, CompileSupport.SPAN);
        final CheckType numbers = CheckType.listOf(CheckType.INT);
        final HirExpr list = new HirExpr.ListOf(List.of(number()), numbers, CompileSupport.SPAN);

        refuse(tuple, new HirStmt.Update.Step.Field(2, CheckType.INT), null, number());
        refuse(tuple, new HirStmt.Update.Step.Field(1, CheckType.INT), null, number());
        refuse(tuple, new HirStmt.Update.Step.Field(0, CheckType.INT), null, text());
        refuse(tuple, new HirStmt.Update.Step.Index(number(), CheckType.INT), null, number());
        refuse(list, new HirStmt.Update.Step.Field(0, CheckType.INT), null, number());
        refuse(list, new HirStmt.Update.Step.Index(text(), CheckType.INT), null, number());
        refuse(list, new HirStmt.Update.Step.Index(number(), CheckType.STRING), null, text());
        refuse(list, new HirStmt.Update.Step.Index(number(), CheckType.INT), BinaryOperator.LESS, number());
        refuse(tuple, new HirStmt.Update.Step.Field(1, CheckType.STRING), BinaryOperator.SUBTRACT, text());
        refuse(number(), new HirStmt.Update.Step.Field(0, CheckType.INT), null, number());
        assertThatIllegalArgumentException().isThrownBy(() -> CompileSupport.compile(CompileSupport.body(List.of(
                new HirStmt.Update(new LocalId(0, "v"), List.of(new HirStmt.Update.Step.Field(0, CheckType.INT)),
                        null, number(), CompileSupport.SPAN)), null, CheckType.UNIT)));
    }

    @Test
    @DisplayName("a variable whose first value never arrives is never changed")
    void compilesUnreachableUpdates() {
        final LocalId local = new LocalId(0, "v");
        final HirStmt leave = new HirStmt.Let(local, true, new HirExpr.Return(text(), CompileSupport.SPAN),
                CompileSupport.SPAN);
        final HirStmt update = new HirStmt.Update(local,
                List.of(new HirStmt.Update.Step.Index(number(), CheckType.INT)), null, number(),
                CompileSupport.SPAN);

        assertThat(CompileSupport.outcome(CompileSupport.body(List.of(leave, update), text(), CheckType.STRING)))
                .isEqualTo("a");
    }

    /**
     * Requires that an assignment to a part of a new variable is not compiled.
     *
     * @param initial first value of the variable
     * @param step step to the part
     * @param operator operator, or {@code null}
     * @param value assigned value
     */
    private static void refuse(@NotNull final HirExpr initial, @NotNull final HirStmt.Update.Step step,
                               @Nullable final BinaryOperator operator, @NotNull final HirExpr value) {
        final LocalId local = new LocalId(0, "v");
        final List<HirStmt> statements = List.of(new HirStmt.Let(local, true, initial, CompileSupport.SPAN),
                new HirStmt.Update(local, List.of(step), operator, value, CompileSupport.SPAN));

        assertThatIllegalArgumentException().isThrownBy(
                () -> CompileSupport.compile(CompileSupport.body(statements, null, CheckType.UNIT)));
    }

    /**
     * Creates a number.
     *
     * @return literal 1
     */
    @NotNull
    private static HirExpr number() {
        return new HirExpr.Literal(XiniValue.of(1), CheckType.INT, CompileSupport.SPAN);
    }

    /**
     * Creates a text.
     *
     * @return literal {@code "a"}
     */
    @NotNull
    private static HirExpr text() {
        return new HirExpr.Literal(XiniValue.of("a"), CheckType.STRING, CompileSupport.SPAN);
    }

    /**
     * Creates a program whose function {@code t} yields a string.
     *
     * @param body statements and tail
     * @return the program
     */
    @NotNull
    private static Program program(@NotNull final String body) {
        return Program.of(ITEMS + "fn t() -> string { " + body + " }");
    }
}
