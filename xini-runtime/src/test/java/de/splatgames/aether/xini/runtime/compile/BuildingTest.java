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
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.script.hir.HirExpr;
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
 * Verifies how composite values are built and read: the order, the charges and the traps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BuildingTest {

    /**
     * Items the bodies use.
     */
    @NotNull
    private static final String ITEMS = "struct Point { x: int, y: int, z: int } enum Kind { None, Some(int),"
            + " Pair { a: int, b: int } } struct Mixed { flag: boolean, d: double, s: string, o: int? }"
            + " fn one(x: int) -> int { x } fn nothing() -> int? { None }\n";

    @ParameterizedTest(name = "{0}")
    @DisplayName("a new value is charged by its parts, and one unit less is not enough")
    @CsvSource(delimiter = '~', textBlock = """
            let v: List<int> = []; 0                                 ~ 0 ~ 0 ~ 1
            let v = [1, 2, 3]; 0                                 ~ 0 ~ 0 ~ 4
            let v = [[1], [2, 3]]; 0                             ~ 0 ~ 0 ~ 8
            let v = ["a": 1]; 0                                  ~ 0 ~ 1 ~ 3
            let v = ["a": 1, "b": 2, "a": 3]; 0                  ~ 0 ~ 3 ~ 7
            let v = (1, 2); 0                                    ~ 0 ~ 0 ~ 3
            let v = Some(1); 0                                   ~ 0 ~ 0 ~ 2
            let v: int? = None; 0                                ~ 0 ~ 0 ~ 0
            let v = (); 0                                        ~ 0 ~ 0 ~ 0
            let v: Result<int, string> = Ok(1); 0                ~ 0 ~ 0 ~ 2
            let v: Result<int, string> = Err("a"); 0             ~ 0 ~ 0 ~ 2
            let v = Point { x: 1, y: 2, z: 3 }; 0                ~ 0 ~ 0 ~ 4
            let v = Point { x: 1, y: 2, z: 3 }; let w = Point { y: 5, ..v }; w.y * 10 + w.z ~ 53 ~ 0 ~ 8
            let v = Kind::None; 0                                ~ 0 ~ 0 ~ 1
            let v = Kind::Some(1); 0                             ~ 0 ~ 0 ~ 2
            let v = Kind::Pair { b: 1, a: 2 }; 0                 ~ 0 ~ 0 ~ 3
            let v = [1, 2]; v[0] + v[1]                          ~ 3 ~ 0 ~ 3
            let v = (1, 2); v.0 * 10 + v.1                       ~ 12 ~ 0 ~ 3
            """)
    void chargesTheParts(@NotNull final String body, @NotNull final String expected, final long steps,
                         final long units) {
        Program.of(ITEMS + "fn t() -> int { " + body + " }").requireCharges(expected, steps, units);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("finding a key costs the steps that comparing it with an equal one costs")
    @CsvSource(delimiter = '~', textBlock = """
            ["abc": 1]["abc"]                                    ~ 1 ~ 6 ~ 3
            let k = "ab" + "c"; ["abc": 1][k]                    ~ 1 ~ 6 ~ 6
            ["abc": 1][KEY]                                      ~ 1 ~ 6 ~ 3
            let v = [KEY: 1]; v[KEY] * 10 + v["abc"]             ~ 11 ~ 9 ~ 3
            ["a": 1, "bc": 2]["a"]                               ~ 1 ~ 4 ~ 5
            [1: 2][1]                                            ~ 2 ~ 0 ~ 3
            [true: 2][true]                                      ~ 2 ~ 0 ~ 3
            [Mode::Low: 4][Mode::Low]                            ~ 4 ~ 0 ~ 5
            """)
    void chargesTheKeys(@NotNull final String body, @NotNull final String expected, final long steps,
                        final long units) {
        Program.of(ITEMS + "enum Mode { High, Low } const KEY: string = \"abc\"; fn t() -> int { " + body + " }")
                .define("KEY", XiniValue.of("abc")).requireCharges(expected, steps, units);
    }

    @Test
    @DisplayName("a missing key is charged before the search")
    void chargesAMissingKey() {
        final Program program = Program.of("fn t() -> int { [\"a\": 1][\"bcd\"] }");
        final ExecutionContext context = ExecutionContext.create();

        assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> program.run(context));
        assertThat(context.stepsUsed()).isEqualTo(4L);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("parts are evaluated from left to right as written, a base last")
    @CsvSource(delimiter = '~', textBlock = """
            let v = [A, B, C]; l                                        ~ 123
            let v = (A, B, C); l                                        ~ 123
            let v = [A: B, C: D]; l                                     ~ 1234
            let v = Point { z: A, x: B, y: C }; l * 1000 + v.z * 100 + v.x * 10 + v.y ~ 123123
            let v = Point { z: A, ..{ l = l * 10 + 2; Point { x: 7, y: 8, z: 9 } } }; l * 100 + v.y * 10 + v.z ~ 1281
            let v = Kind::Pair { b: A, a: B }; l * 100 + match v { Kind::Pair { a, b } => a * 10 + b, _ => 0 } ~ 1221
            let v = { l = l * 10 + 9; [5, 6] }[{ l = l * 10 + 1; 1 }]; l * 10 + v ~ 916
            """)
    void evaluatesInWrittenOrder(@NotNull final String body, @NotNull final String expected) {
        String text = body;
        for (int index = 1; index <= 4; index++) {
            text = text.replaceAll("\\b" + "ABCD".charAt(index - 1) + "\\b",
                    "{ l = l * 10 + " + index + "; " + index + " }");
        }
        assertThat(Program.of(ITEMS + "fn t() -> int { let mut l = 0; " + text + " }")
                .run(ExecutionContext.create())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("parts of every kind come back as they went in")
    @CsvSource(delimiter = '~', textBlock = """
            double  ~ [1.5, 2.5][1]                                                  ~ 2.5
            boolean ~ [true, false][1]                                               ~ false
            string  ~ ["a", "b"][1]                                                  ~ b
            int     ~ ["a": 1, "b": 2]["b"]                                          ~ 2
            int     ~ [3: 1, 4: 2][4]                                                ~ 2
            int     ~ [true: 1, false: 2][false]                                     ~ 2
            int     ~ let mut n = 0; for (k, v) in ["a": 1, "b": 2, "a": 3] { n = n * 10 + v; } n ~ 32
            double  ~ Mixed { flag: true, d: 1.5, s: "t", o: None }.d                  ~ 1.5
            boolean ~ Mixed { flag: true, d: 1.5, s: "t", o: None }.flag               ~ true
            string  ~ Mixed { flag: true, d: 1.5, s: "t", o: None }.s                  ~ t
            int     ~ let m = Mixed { flag: true, d: 1.5, s: "t", o: Some(4) }; m.o ?? 0 ~ 4
            double  ~ 1.0 + (true, 1.5).1                                            ~ 2.5
            int     ~ 1 + [return 3, 4][0]                                           ~ 3
            int     ~ [1, return 3]; 4                                               ~ 3
            int     ~ let v = [one(1), return 3][0]; v                               ~ 3
            int     ~ (return 3, 1).1                                                ~ 3
            int     ~ [1, 2][return 5]                                               ~ 5
            int     ~ let f = |xs: List<int>| xs[1]; f([7, 8])                           ~ 8
            """)
    void keepsItsParts(@NotNull final String type, @NotNull final String body, @NotNull final String expected) {
        assertThat(Program.of(ITEMS + "fn t() -> " + type + " { " + body + " }").run(ExecutionContext.create()))
                .isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a missing element traps at the access, and a trap inside an operand keeps its own place")
    @CsvSource(delimiter = '~', textBlock = """
            1 + [1, 2][2]              ~ XINI3004 ~ [1, 2][2]
            [1, 2][-1]                 ~ XINI3004 ~ [1, 2][-1]
            [1, 2][2147483647]         ~ XINI3004 ~ [1, 2][2147483647]
            [1, 2][0 - 2147483647]     ~ XINI3004 ~ [1, 2][0 - 2147483647]
            ["a": 1]["b"]              ~ XINI3005 ~ ["a": 1]["b"]
            [5: 1][6]                  ~ XINI3005 ~ [5: 1][6]
            [[1][3]][0]                ~ XINI3004 ~ [1][3]
            [1, 2][1 / z]              ~ XINI3002 ~ 1 / z
            [1 / z, 2][9]              ~ XINI3002 ~ 1 / z
            one([1][1])                ~ XINI3004 ~ [1][1]
            """)
    void locatesMissingElements(@NotNull final String body, @NotNull final String code, @NotNull final String place) {
        final Program program = Program.of(ITEMS + "fn t() -> int { let z = 0; " + body + " }");

        assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> program.run(ExecutionContext.create()))
                .satisfies(trap -> {
                    assertThat(trap.code().id()).isEqualTo(code);
                    assertThat(program.at(trap.location())).isEqualTo(place);
                });
    }

    @Test
    @DisplayName("a node that does not fit its type is an argument error")
    void refusesMalformedNodes() {
        final HirExpr one = new HirExpr.Literal(XiniValue.of(1), CheckType.INT, CompileSupport.SPAN);
        final CheckType pair = CheckType.tupleOf(List.of(CheckType.INT, CheckType.INT));
        final HirExpr tuple = new HirExpr.TupleOf(List.of(one, one), pair, CompileSupport.SPAN);

        for (final HirExpr node : List.of(
                new HirExpr.ListOf(List.of(one), CheckType.listOf(CheckType.STRING), CompileSupport.SPAN),
                new HirExpr.ListOf(List.of(one), CheckType.optionalOf(CheckType.INT), CompileSupport.SPAN),
                new HirExpr.TupleOf(List.of(one, one, one), pair, CompileSupport.SPAN),
                new HirExpr.Field(tuple, 2, CheckType.INT, CompileSupport.SPAN),
                new HirExpr.Field(tuple, 0, CheckType.LONG, CompileSupport.SPAN),
                new HirExpr.Index(tuple, one, CheckType.INT, CompileSupport.SPAN),
                new HirExpr.Coalesce(tuple, one, CheckType.INT, CompileSupport.SPAN))) {
            assertThatIllegalArgumentException().as(node.toString()).isThrownBy(() -> CompileSupport.run(node));
        }
    }
}
