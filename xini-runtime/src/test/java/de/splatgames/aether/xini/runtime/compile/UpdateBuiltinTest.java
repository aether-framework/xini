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
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies the built-in methods that change the variable of their receiver, or a part of it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UpdateBuiltinTest {

    /**
     * Items the bodies use.
     */
    @NotNull
    private static final String ITEMS = "struct Point { x: int, y: int }"
            + " struct Line { name: string, ends: List<Point> } struct Bag { items: List<int>, n: int }"
            + " fn p(x: int) -> Point { Point { x: x, y: 0 } } ";

    @ParameterizedTest(name = "{1}")
    @DisplayName("a method changes the variable or the part it is called on, and nothing else")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            3 3        ~ let mut v = [1, 2]; v.push(3); "\\{v.len()} \\{v[2]}"
            9 1 7 4    ~ let mut v = [1, 2]; v.insert(0, 9); v.insert(3, 7); "\\{v[0]} \\{v[1]} \\{v[3]} \\{v.len()}"
            2 3        ~ let mut v = [1, 2, 3]; v.remove(1); "\\{v.len()} \\{v[1]}"
            a,b,c 5    ~ let mut m = ["a": 1, "b": 2]; m.insert("a", 5); m.insert("c", 3);\
              "\\{m.keys().join(",")} \\{m["a"]}"
            a,c 3      ~ let mut m = ["a": 1, "b": 2, "c": 3]; m.remove("b"); m.remove("x"); \
              "\\{m.keys().join(",")} \\{m["c"]}"
            b,a        ~ let mut m = ["a": 1, "b": 2]; m.remove("a"); m.insert("a", 3); "\\{m.keys().join(",")}"
            2 2        ~ let mut s = Line { name: "a", ends: [p(1)] }; s.ends.push(p(2));\
              "\\{s.ends.len()} \\{s.ends[1].x}"
            2          ~ let mut m = ["k": [1]]; m["k"].push(2); "\\{m["k"].len()}"
            5          ~ let mut t = ([1], 0); t.0.push(5); "\\{t.0[1]}"
            7 1        ~ let mut v = [[1], [2]]; v[1].insert(0, 7); "\\{v[1][0]} \\{v[0].len()}"
            0 1        ~ let mut v = [["a": 1], ["a": 1]]; v[0].remove("a"); "\\{v[0].len()} \\{v[1].len()}"
            2 0        ~ let mut v = [Bag { items: [], n: 0 }]; v[0].items.push(4); v[0].items.push(5);\
              "\\{v[0].items.len()} \\{v[0].n}"
            1 2        ~ let mut v = [1]; for i in 0..1 { v.push(2); } "\\{v[0]} \\{v[1]}"
            0          ~ let mut v = [1.5]; v.remove(0); "\\{v.len()}"
            """)
    void changesParts(@NotNull final String expected, @NotNull final String body) {
        assertThat(program(body).run(ExecutionContext.create())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("indexes, then arguments, then the variable as it is now; no other holder sees the change")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            2 1        ~ let mut xs = [1]; xs.push(xs.len()); "\\{xs.len()} \\{xs[1]}"
            1 1        ~ let mut xs = [1]; xs.push({ xs = []; 1 }); "\\{xs.len()} \\{xs[0]}"
            1 2        ~ let mut xs = [1]; let ys = xs; xs.push(2); "\\{ys.len()} \\{xs.len()}"
            1 2        ~ let mut xs = [1]; let f = || xs.len(); xs.push(2); "\\{f()} \\{xs.len()}"
            2 2 1      ~ let xs = [1]; let f = || { let mut w = xs; w.push(2); w.len() };\
              "\\{f()} \\{f()} \\{xs.len()}"
            3 4        ~ let mut xs = [1, 2]; let mut s = 0; for x in xs { xs.push(x); s += x; } "\\{s} \\{xs.len()}"
            1 2        ~ let mut v = [[1]]; let w = v; v[0].push(2); "\\{w[0].len()} \\{v[0].len()}"
            iab 5 1    ~ let mut l = ""; let mut v = [[1]];\
              v[{ l += "i"; 0 }].insert({ l += "a"; 0 }, { l += "b"; 5 });\
              "\\{l} \\{v[0][0]} \\{v[0][1]}"
            1 8        ~ let mut v = [[1], [2]]; v[{ v = [[7]]; 0 }].push(8); "\\{v.len()} \\{v[0][1]}"
            3 2        ~ let mut m = ["a": 1]; m.insert("b", { m.insert("c", 3); 2 }); "\\{m.len()} \\{m["b"]}"
            1          ~ let mut m = ["a": 1]; m.remove({ m = ["b": 2]; "a" }); "\\{m.len()}"
            1          ~ let mut v = [1, 2]; v.remove({ v = [5]; 0 }); "\\{v.len() + 1}"
            """)
    void keepsTheOrder(@NotNull final String expected, @NotNull final String body) {
        assertThat(program(body).run(ExecutionContext.create())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("a missing element traps at its step, a failed method at its call")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            XINI3004 ~ v.insert(5, 2)   ~ let mut v = [1]; v.insert(5, 2);
            XINI3004 ~ v.insert(-1, 2)  ~ let mut v = [1]; v.insert(-1, 2);
            XINI3004 ~ v.remove(1)      ~ let mut v = [1]; v.remove(1);
            XINI3004 ~ v[0].remove(0)   ~ let mut v = [[1]]; v[0].remove(0); v[0].remove(0);
            XINI3004 ~ 3                ~ let mut v = [[1]]; v[3].push(1);
            XINI3005 ~ "b"              ~ let mut m = ["a": [1]]; m["b"].push(1);
            XINI3005 ~ "b"              ~ let mut m = ["a": ["c": 1]]; m["b"].remove("c");
            XINI3004 ~ 0                ~ let mut v = [[1]]; v[0].push({ v = []; 1 });
            XINI3002 ~ 1 / 0            ~ let mut v = [1]; v.push(1 / 0);
            """)
    void locatesTraps(@NotNull final String code, @NotNull final String location, @NotNull final String body) {
        final Program program = program(body + " \"\"");
        final XiniTrap trap = assertThatExceptionOfType(XiniTrap.class)
                .isThrownBy(() -> program.run(ExecutionContext.create())).actual();

        assertThat(trap.code().id()).isEqualTo(code);
        assertThat(program.at(trap.location())).isEqualTo(location);
    }

    @Test
    @DisplayName("a change charges one step, its own steps, and what it copies of every container on its path")
    void charges() {
        final String twenty = IntStream.range(0, 20).mapToObj(Integer::toString).collect(Collectors.joining(", "));

        program("let mut v = [1]; v.push(2); \"\"").requireCharges("", 1, 4);
        program("let mut v = [1, 2, 3]; v.remove(0); \"\"").requireCharges("", 3, 10);
        program("let mut v = [1, 2, 3]; v.insert(1, 0); \"\"").requireCharges("", 3, 10);
        program("let mut s = Bag { items: [" + twenty + "], n: 0 }; s.items.push(1); \"\"")
                .requireCharges("", 1, 21 + 3 + 3 + 16);
        program("let mut m = [\"ab\": 1]; m.insert(\"cd\", 2); \"\"").requireCharges("", 5, 5);
        program("let mut m = [\"ab\": 1, \"c\": 2]; m.remove(\"ab\"); \"\"").requireCharges("", 8, 8);
        program("let mut m = [\"ab\": 1]; m.remove(\"x\"); \"\"").requireCharges("", 4, 3);
        program("let mut m = [\"ab\": [1]]; m[\"ab\"].insert(0, 5); \"\"").requireCharges("", 6, 10);
        program("let mut v = [1]; v.insert(1, 5); \"\"").requireCharges("", 1, 4);
    }

    @Test
    @DisplayName("an operand that leaves the body is the last thing that runs, and the variable stays")
    void leavesTheBody() {
        assertThat(program("let mut v = [1]; v.push(return \"x\"); \"\"").run(ExecutionContext.create()))
                .isEqualTo("x");
        assertThat(program("let mut v = [1]; v.insert(return \"i\", 1); \"\"").run(ExecutionContext.create()))
                .isEqualTo("i");
        assertThat(program("let mut v = [[1]]; v[return \"p\"].push(1); \"\"").run(ExecutionContext.create()))
                .isEqualTo("p");
        assertThat(program("let mut v = [1]; let u = v.push(return \"u\"); \"\"").run(ExecutionContext.create()))
                .isEqualTo("u");
        assertThat(program("let mut v = [1]; for i in 0..3 { v.push(if i == 1 { continue } else { i }); }"
                + " \"\\{v.len()} \\{v[2]}\"").run(ExecutionContext.create())).isEqualTo("3 2");
        assertThat(program("let mut v = [1]; loop { v.insert(if v.len() > 0 { break } else { 0 }, 1); }"
                + " \"\\{v.len()}\"").run(ExecutionContext.create())).isEqualTo("1");
    }

    @Test
    @DisplayName("a change is a value of the type () as an operand, a stored value and the result of a closure")
    void yieldsUnit() {
        assertThat(program("let mut v = [1]; let u = v.push(2); let w = [u, v.push(3)]; \"\\{v.len()} \\{w.len()}\"")
                .run(ExecutionContext.create())).isEqualTo("3 2");
        assertThat(program("let f = |x: int| { let mut w = [x]; w.push(x) }; let u = f(1); \"\\{[u].len()}\"")
                .run(ExecutionContext.create())).isEqualTo("1");
    }

    @Test
    @DisplayName("compiled changes keep nothing between evaluations")
    void keepsNoState() {
        final CompiledScript script = program("let mut v = [0]; for i in 0..100 { v.push(i); v.remove(0); }"
                + " \"\\{v.len()} \\{v[0]}\"").compile();
        for (int run = 0; run < 3; run++) {
            assertThat(CompileSupport.show(script.evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT)))
                    .isEqualTo("1 99");
        }
    }

    @Test
    @DisplayName("a change of a variable whose first value never arrives is never reached")
    void compilesUnreachableChanges() {
        final LocalId local = new LocalId(0, "v");
        final HirStmt leave = new HirStmt.Let(local, true, new HirExpr.Return(text(), CompileSupport.SPAN),
                CompileSupport.SPAN);
        final HirExpr push = new HirExpr.UpdateBuiltin(signature("List.push"), local, List.of(), List.of(number()),
                CheckType.UNIT, CompileSupport.SPAN);

        assertThat(CompileSupport.outcome(CompileSupport.body(List.of(leave, new HirStmt.Expr(push,
                CompileSupport.SPAN)), text(), CheckType.STRING))).isEqualTo("a");
    }

    @Test
    @DisplayName("a hand-built change that does not fit its variable, its function or its type is an argument error")
    void refusesMisfits() {
        final LocalId local = new LocalId(0, "v");
        final HirStmt numbers = new HirStmt.Let(local, true, new HirExpr.ListOf(List.of(number()),
                CheckType.listOf(CheckType.INT), CompileSupport.SPAN), CompileSupport.SPAN);

        for (final HirExpr change : List.of(
                change("List.push", local, List.of(text()), CheckType.UNIT),
                change("List.push", local, List.of(), CheckType.UNIT),
                change("Map.insert", local, List.of(number(), number()), CheckType.UNIT),
                change("List.insert", local, List.of(text(), number()), CheckType.UNIT),
                change("List.push", local, List.of(number()), CheckType.NEVER))) {
            final List<HirStmt> statements = List.of(numbers, new HirStmt.Expr(change, CompileSupport.SPAN));
            assertThatIllegalArgumentException().as("%s", change).isThrownBy(() -> CompileSupport.compile(
                    CompileSupport.body(statements, null, CheckType.UNIT)));
            assertThatIllegalArgumentException().as("%s", change).isThrownBy(() -> CompileSupport.compile(
                    CompileSupport.body(List.of(numbers), change, change.type())));
        }
    }

    /**
     * Creates a hand-built change.
     *
     * @param name id of the method
     * @param local variable
     * @param arguments arguments after the receiver
     * @param type type of the call
     * @return the node
     */
    @NotNull
    private static HirExpr change(@NotNull final String name, @NotNull final LocalId local,
                                  @NotNull final List<HirExpr> arguments, @NotNull final CheckType type) {
        return new HirExpr.UpdateBuiltin(signature(name), local, List.of(), arguments, type, CompileSupport.SPAN);
    }

    /**
     * Finds a signature of the standard set.
     *
     * @param name id of the function
     * @return the signature
     */
    @NotNull
    private static BuiltinSignature signature(@NotNull final String name) {
        return Objects.requireNonNull(BuiltinSignatures.standard().find(name), name);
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
