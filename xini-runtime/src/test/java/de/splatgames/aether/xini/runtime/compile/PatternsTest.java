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
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirPattern;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies which values each pattern matches and what it binds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PatternsTest {

    /**
     * Items the bodies use.
     */
    @NotNull
    private static final String ITEMS = "struct Point { x: int, y: double, name: string }"
            + " enum Shape { Empty, Circle(int), Box { width: int, height: int }, Line(int, boolean) }"
            + " const LOW: int = 3; const WORD: string = \"w\"; const PAIR: (int, int) = (1, 2);"
            + " fn sure(x: int) -> Result<int, never> { Ok(x) } fn fails(x: int) -> Result<never, int> { Err(x) }"
            + " fn res(x: int) -> Result<int, int> { if x > 0 { Ok(x) } else { Err(x) } }"
            + " fn area(s: Shape) -> int { match s { Shape::Empty => 0, Shape::Circle(r) => r,"
            + " Shape::Box { height: h, width } => width * 10 + h, Shape::Line(n, true) => n,"
            + " Shape::Line(_, _) => -1 } }\n";

    @ParameterizedTest(name = "{0}")
    @DisplayName("a pattern matches and binds what it says")
    @CsvSource(delimiter = '~', textBlock = """
            match 3 { LOW => 1, _ => 2 }                                             ~ 1
            match 4 { LOW => 1, _ => 2 }                                             ~ 2
            match "w" { WORD => 1, _ => 2 }                                          ~ 1
            match 5 { 1..5 => 1, 5..=6 => 2, _ => 3 }                                ~ 2
            match 6 { 1..5 => 1, 5..=6 => 2, _ => 3 }                                ~ 2
            match 7 { 1..5 => 1, 5..=6 => 2, _ => 3 }                                ~ 3
            match 3 { LOW..=9 => 1, _ => 2 }                                         ~ 1
            let c: char = "c"; match c { "a".."c" => 1, "c"..="d" => 2, _ => 3 }     ~ 2
            match 5 { n @ 1..=9 => n, _ => 0 }                                       ~ 5
            match 12 { n @ 1..=9 => n, _ => 0 }                                      ~ 0
            match (1, (2, 3)) { (a, (b, 4)) => 0, (a, (b, c)) => a * 100 + b * 10 + c } ~ 123
            match (1, true, "s") { (_, false, _) => 0, (n, true, s) => if s == "s" { n } else { 9 } } ~ 1
            match Some((1, 2)) { Some((a, b)) => a * 10 + b, None => 0 }             ~ 12
            let p = Point { x: 4, y: 1.5, name: "p" }; match p { Point { name: "q", .. } => 0, _ => 4 } ~ 4
            let p = Point { x: 4, y: 1.5, name: "p" }; match p { Point { y: 1.5, x, .. } => x, _ => 1 } ~ 4
            let p @ Point { x: a, .. } = Point { x: 4, y: 1.5, name: "p" }; a * 10 + p.x ~ 44
            let (a, b) = (1, 2); a * 10 + b                                          ~ 12
            let (a, _) = (return 7, 2); a                                            ~ 7
            let (a, b) = { return 7; }; a                                            ~ 7
            let f = |(a, b): (int, int)| a * 10 + b; f((1, 2))                       ~ 12
            let f = |(a, b): (int, int), c: int| a * 100 + b * 10 + c; f((1, 2), 3)  ~ 123
            area(Shape::Empty)                                                       ~ 0
            area(Shape::Circle(7))                                                   ~ 7
            area(Shape::Box { width: 3, height: 4 })                                 ~ 34
            area(Shape::Line(5, true))                                               ~ 5
            area(Shape::Line(5, false))                                              ~ -1
            match Shape::Circle(7) { s @ Shape::Circle(_) => area(s), _ => 0 }       ~ 7
            """)
    void matchesWhatItSays(@NotNull final String body, @NotNull final String expected) {
        final Program program = Program.of(ITEMS + "fn t() -> int { "
                        + body.replace("match P", "match Point { x: 4, y: 1.5, name: \"p\" }") + " }")
                .define("LOW", XiniValue.of(3)).define("WORD", XiniValue.of("w"));

        assertThat(program.run(ExecutionContext.create())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("the first alternative that matches binds every name, and a guard never tries the next one")
    @CsvSource(delimiter = '~', textBlock = """
            match (1, 2) { (1, x) | (x, 1) => x, _ => 0 }                            ~ 2
            match (2, 1) { (1, x) | (x, 1) => x, _ => 0 }                            ~ 2
            match (1, 1) { (x @ 1, _) | (_, x) => x, _ => 0 }                        ~ 1
            match ((1, 2), 3) { ((a, b), 4) | ((b, a), 3) => a * 10 + b, _ => 0 }    ~ 21
            match ((1, 2), 4) { ((a, b), 4) | ((b, a), 3) => a * 10 + b, _ => 0 }    ~ 12
            match sure(5) { Err(a) | Ok(a) => a }                                    ~ 5
            match sure(5) { Ok(a) | Err(a) => a }                                    ~ 5
            match fails(6) { Err(a) | Ok(a) => a }                                   ~ 6
            match fails(6) { Ok(a) | Err(a) => a }                                   ~ 6
            match res(5) { Ok(a) | Err(a) => a }                                     ~ 5
            match res(-5) { Ok(a) | Err(a) => a }                                    ~ -5
            match sure(5) { Ok(a) => a, Err(e) => 0 }                                ~ 5
            let Ok(a) | Err(a) = res(-5); a                                          ~ -5
            match (1, 2) { (1 | 2, 3) => 1, (1 | 2, 1 | 2) => 2, _ => 3 }            ~ 2
            match (2, 5) { (1, x) | (x, 1) if x > 9 => x, (a, x) => a * 10 + x }     ~ 25
            match (1, 1) { (1, x) | (x, 1) if x > 9 => x, (x, 1) | (1, x) => x + 4, _ => 0 } ~ 5
            match (3, 4) { (a, b) | (b, a) if b == 3 => a * 100, (a, b) => a * 10 + b } ~ 34
            """)
    void triesAlternativesInOrder(@NotNull final String body, @NotNull final String expected) {
        assertThat(Program.of(ITEMS + "fn t() -> int { " + body + " }").run(ExecutionContext.create()))
                .isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} matches {1}")
    @DisplayName("a literal matches what the operator == calls equal")
    @CsvSource(delimiter = '~', textBlock = """
            double  ~ -0.0                 ~ 0.0                  ~ 1 ~ 0
            double  ~ 0.0 / 0.0            ~ 0.0                  ~ 0 ~ 0
            u64     ~ 18446744073709551615 ~ 18446744073709551615 ~ 1 ~ 0
            u64     ~ 18446744073709551615 ~ 1..=18446744073709551615 ~ 1 ~ 0
            u64     ~ 18446744073709551615 ~ 1..5                 ~ 0 ~ 0
            u8      ~ 200                  ~ 100..=255            ~ 1 ~ 0
            int     ~ -5                   ~ -9..=-1              ~ 1 ~ 0
            boolean ~ true                 ~ true                 ~ 1 ~ 0
            char    ~ "x"                  ~ "x"                  ~ 1 ~ 0
            """)
    void comparesAsTheOperatorDoes(@NotNull final String type, @NotNull final String value,
                                   @NotNull final String pattern, @NotNull final String expected, final long units) {
        Program.of("fn t() -> int { let v: " + type + " = " + value + "; match v { " + pattern + " => 1, _ => 0 } }")
                .requireCharges(expected, 0, units);
    }

    @Test
    @DisplayName("a decimal literal matches whatever its number of digits")
    void comparesDecimals() {
        assertThat(Program.of("fn t() -> int { let v: decimal = 1.00; match v { 1.0 => 1, _ => 0 } }")
                .run(ExecutionContext.create())).isEqualTo("1");
        assertThat(Program.of("fn t() -> int { let v: decimal = 1.01; match v { 1.0 => 1, _ => 0 } }")
                .run(ExecutionContext.create())).isEqualTo("0");
    }

    @Test
    @DisplayName("a text literal charges what the operator == charges")
    void chargesTextLikeTheOperator() {
        final ExecutionContext operator = ExecutionContext.create();
        final ExecutionContext pattern = ExecutionContext.create();

        assertThat(Program.of("fn t() -> int { let v = \"abc\"; if v == \"abc\" { 1 } else { 0 } }").run(operator))
                .isEqualTo("1");
        assertThat(Program.of("fn t() -> int { let v = \"abc\"; match v { \"abc\" => 1, _ => 0 } }").run(pattern))
                .isEqualTo("1");
        assertThat(pattern.allocationUnitsUsed()).isEqualTo(operator.allocationUnitsUsed());
    }

    @Test
    @DisplayName("a pattern that does not fit its value is an argument error")
    void refusesMalformedPatterns() {
        final HirExpr one = new HirExpr.Literal(XiniValue.of(1), CheckType.INT, CompileSupport.SPAN);
        final HirPattern any = new HirPattern.Wildcard(CheckType.INT, CompileSupport.SPAN);
        final HirPattern word = new HirPattern.Literal(XiniValue.of("a"), CheckType.STRING, CompileSupport.SPAN);
        final CheckType pair = CheckType.tupleOf(List.of(CheckType.INT, CheckType.INT));
        final HirExpr tuple = new HirExpr.TupleOf(List.of(one, one), pair, CompileSupport.SPAN);
        final LocalId local = new LocalId(0, "x");

        assertThatIllegalArgumentException().isThrownBy(() -> match(one, word));
        assertThatIllegalArgumentException().isThrownBy(() -> match(one, new HirPattern.Error(CompileSupport.SPAN)))
                .withMessage("a tree with errors cannot be compiled");
        assertThatIllegalArgumentException().isThrownBy(() -> match(tuple,
                new HirPattern.Tuple(List.of(any, any, any), pair, CompileSupport.SPAN)));
        assertThatIllegalArgumentException().isThrownBy(() -> match(one,
                new HirPattern.Range(any, any, true, CheckType.INT, CompileSupport.SPAN)));
        assertThatIllegalArgumentException().isThrownBy(() -> match(tuple, new HirPattern.Or(List.of(
                new HirPattern.Binding(local, null, pair, CompileSupport.SPAN),
                new HirPattern.Tuple(List.of(new HirPattern.Binding(local, null, CheckType.INT, CompileSupport.SPAN),
                        any), pair, CompileSupport.SPAN)), pair, CompileSupport.SPAN)));
    }

    @Test
    @DisplayName("a pattern nests as deep as the checker allows and no deeper")
    void boundsTheDepth() {
        assertThat(CompileSupport.run("int", "match " + "Some(".repeat(60) + "1" + ")".repeat(60) + " { "
                + "Some(".repeat(60) + "x" + ")".repeat(60) + " => x, _ => 0 }")).isEqualTo("1");
        final HirExpr one = new HirExpr.Literal(XiniValue.of(1), CheckType.INT, CompileSupport.SPAN);
        HirPattern pattern = new HirPattern.Wildcard(CheckType.INT, CompileSupport.SPAN);
        for (int level = 1; level < 256; level++) {
            pattern = new HirPattern.Binding(new LocalId(level, "x"), pattern, CheckType.INT, CompileSupport.SPAN);
        }
        final HirPattern deepest = pattern;

        assertThat(match(one, deepest)).isEqualTo("1");
        assertThatIllegalArgumentException().isThrownBy(() -> match(one, new HirPattern.Binding(new LocalId(0, "x"),
                deepest, CheckType.INT, CompileSupport.SPAN))).withMessage("a pattern is deeper than 256 levels");
    }

    /**
     * Runs a match with one arm whose value is 1.
     *
     * @param value tested value
     * @param pattern pattern of the arm
     * @return the result
     */
    @NotNull
    private static String match(@NotNull final HirExpr value, @NotNull final HirPattern pattern) {
        return CompileSupport.run(new HirExpr.Match(value, List.of(new HirExpr.Match.Arm(pattern, null,
                new HirExpr.Literal(XiniValue.of(1), CheckType.INT, CompileSupport.SPAN), CompileSupport.SPAN)),
                CheckType.INT, CompileSupport.SPAN));
    }
}
