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
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies {@code loop}, {@code while}, {@code for}, {@code break} and {@code continue}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerLoopTest {
    private static final String DECLARATIONS = "struct Point { x: int, y: int }"
            + " fn stop() -> never = loop { };";

    @NotNull
    private static CheckSupport.Outcome check(@NotNull final String parameters, @NotNull final String result,
                                              @NotNull final String body) {
        return CheckSupport.bodyWith(DECLARATIONS, parameters, result, body);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("the values of break give the type of a loop")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            @@ ~ int ~ let v = loop { break 1; }; v ~ int
            c: boolean ~ int ~ let v = loop { if c { break 1; } break 2L; }; 0 ~ long
            @@ ~ int ~ let v: u8 = loop { break 1; }; 0 ~ u8
            @@ ~ int ~ let v = loop { break; }; 0 ~ ()
            @@ ~ int ~ let v = loop { loop { break 1; }; break "a"; }; 0 ~ string
            @@ ~ int ~ let v = loop { let f = || { loop { break 1; } }; f(); break "a"; }; 0 ~ string
            """)
    void infersLoops(@NotNull final String parameters, @NotNull final String result, @NotNull final String body,
            @NotNull final String expected) {
        final CheckSupport.Outcome outcome = check(parameters, result, body);

        assertThat(outcome.errors()).as(body).isEmpty();
        assertThat(CheckSupport.letValue(outcome, 0).type().name()).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("loops that are right have no error")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            @@ ~ int ~ loop { } ~ Loop
            c: boolean ~ int ~ while c { continue; } 1 ~ int:1
            @@ ~ int ~ while true { break; } 1 ~ int:1
            xs: List<string> ~ int ~ for x in xs { let s: string = x; } 1 ~ int:1
            m: Map<string, long> ~ int ~ for e in m { let s: string = e.0; let n: long = e.1; } 1 ~ int:1
            @@ ~ int ~ for _ in 0..3 { } 1 ~ int:1
            n: long ~ int ~ for i in 0..n { let l: long = i; } 1 ~ int:1
            n: long ~ int ~ for i in n..=9 { let l: long = i; } 1 ~ int:1
            c: char, d: char ~ int ~ for i in c..=d { let l: char = i; } 1 ~ int:1
            @@ ~ int ~ for i in 0..3 { let l: u8 = i; } 1 ~ int:1
            """)
    void acceptsLoops(@NotNull final String parameters, @NotNull final String result, @NotNull final String body,
            @NotNull final String expected) {
        final CheckSupport.Outcome outcome = check(parameters, result, body);

        assertThat(outcome.errors()).as(body).isEmpty();
        assertThat(CheckSupport.data(CheckSupport.tail(outcome))).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{2}")
    @DisplayName("a wrong loop is one error")
    @CsvSource(delimiter = '~', quoteCharacter = '@', textBlock = """
            @@ ~ int ~ loop { if true { break; } break 1; }; 0 ~ XINI2301
            @@ ~ int ~ let v: int = loop { break "a"; }; 0 ~ XINI2301
            @@ ~ int ~ while 1 { } 0 ~ XINI2313
            @@ ~ int ~ while true { 1 } 0 ~ XINI2301
            @@ ~ int ~ for x in 5 { } 0 ~ XINI2307
            @@ ~ int ~ for x in gone { let a: string = x; } 0 ~ XINI2201
            @@ ~ int ~ for x in 0.."a" { } 0 ~ XINI2301
            @@ ~ int ~ for x in "a".."b" { } 0 ~ XINI2301
            @@ ~ int ~ for x in 0.5..1.5 { } 0 ~ XINI2301
            a: int, b: long ~ int ~ for x in a..b { } 0 ~ XINI2301
            @@ ~ int ~ for x in 0..3 { x = 1; } 0 ~ XINI2311
            """)
    void rejectsLoops(@NotNull final String parameters, @NotNull final String result, @NotNull final String body,
            @NotNull final String expected) {
        final CheckSupport.Outcome outcome = check(parameters, result, body);

        assertThat(outcome.errors()).as(body).containsExactly(expected);
    }

    @Test
    @DisplayName("a for over a value that cannot be iterated names the loop and the type")
    void namesTheIteratedType() {
        final CheckSupport.Outcome outcome = check("", "int", "for x in 5 { } 0");

        assertThat(outcome.first("XINI2307").message()).contains("`for`").contains("`int`");
    }

    @Test
    @DisplayName("a break with a value outside a loop statement is reported by the parser alone")
    void leavesMisplacedJumpsToTheParser() {
        for (final String body : new String[] {"break; 0", "continue; 0", "while true { break 1; } 0",
                "loop { let f = || { break; }; f(); break; }; 0"}) {
            assertThat(check("", "int", body).errors()).as(body).isEmpty();
        }
    }

    @Test
    @DisplayName("the loop records its variable, its element type and whether the end belongs to the range")
    void recordsLoops() {
        final CheckSupport.Outcome outcome = check("m: Map<string, int>", "int",
                "for e in m { let a = e; } for i in 0..=2 { let b = i; } for _ in 0..2 { } 0");
        final HirExpr.ForEach each = CheckSupport.nodes(outcome.function().body()).stream()
                .filter(HirExpr.ForEach.class::isInstance).map(HirExpr.ForEach.class::cast).findFirst().orElseThrow();
        final HirExpr.ForRange[] ranges = CheckSupport.nodes(outcome.function().body()).stream()
                .filter(HirExpr.ForRange.class::isInstance).toArray(HirExpr.ForRange[]::new);

        assertThat(outcome.errors()).isEmpty();
        assertThat(each.element().name()).isEqualTo("e");
        assertThat(each.elementType().name()).isEqualTo("(string, int)");
        assertThat(ranges[0].inclusive()).isTrue();
        assertThat(ranges[0].element().name()).isEqualTo("i");
        assertThat(ranges[1].inclusive()).isFalse();
        assertThat(ranges[1].element()).isNull();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a jump in the head of a loop belongs to the loop around it")
    @ValueSource(strings = {"while { break 3; true } { }", "for _ in { break 3; xs } { }",
            "for _ in 0..{ break 3; 5 } { }"})
    void keepsHeadsOutside(@NotNull final String inner) {
        final CheckSupport.Outcome outcome = check("xs: List<int>", "int", "let v = loop { " + inner + " }; v");
        final HirExpr outer = CheckSupport.letValue(outcome, 0);

        assertThat(outcome.errors()).isEmpty();
        assertThat(outer).isInstanceOf(HirExpr.Loop.class);
        assertThat(outer.type()).isEqualTo(CheckType.INT);
        assertThat(CheckSupport.nodes(outer)).filteredOn(HirExpr.Break.class::isInstance).hasSize(1);
    }
}
