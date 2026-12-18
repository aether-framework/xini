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
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.check.CheckedBody;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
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
 * Verifies that a form without a compiler is refused before anything runs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnsupportedFormsTest {

    /**
     * Items the refused bodies use.
     */
    @NotNull
    private static final String ITEMS = "struct Point { x: int } enum Color { Red, Green } const PAIR: (int, int) ="
            + " (1, 2); fn one(x: int) -> int { x } fn two(x: int, y: int) -> int { x }"
            + " fn bad() -> int { PAIR.0 } fn opt() -> int? { None }"
            + " fn res() -> Result<int, string> { Ok(1) } fn three(x: int, y: int) -> int { let l = PAIR; y }"
            + " fn choose(n: int) -> int { match n { 1 => 2, _ => 3 } }"
            + " fn test(n: int?) -> int { if let Some(x) = n { x } else { 0 } }"
            + " fn split() -> int { let (a, b) = PAIR; a + b }"
            + " fn low() -> int { min(1, 2) } fn size(m: Map<string, int>) -> int { m.len() }"
            + " fn count(l: List<int>) -> int { l.len() } fn total(l: List<int>) -> int { l.fold(0, |a, x| a) }"
            + " fn k0(s: Section) -> int { s.keys().len() } fn k1(s: Section) -> int { 1 + s.keys().len() }"
            + " fn k2(s: Section) -> int { one(s.keys().len()) } fn k3(s: Section) -> int { min(s.keys().len(), 2) }"
            + " fn k4(s: Section) -> int { let n = s.keys(); 0 } fn k5(s: Section) -> boolean { s.has(\"a\") }"
            + " fn k6(s: Section) -> List<string> { s.sections() } fn k7(s: Section) -> int { s.has(\"a\"); 0 }"
            + " fn k8(s: Section) -> int { return 1; s.keys().len() }"
            + " fn k9(s: Section) -> int { two(return 1, s.keys().len()) }"
            + " fn k10(s: Section) -> int { min(return 1, s.keys().len()) }"
            + " fn k11(s: Section) -> int { s.has(return 1); 0 }"
            + " fn k12(s: Section) -> int { if 1 == 2 { s.keys().len() } else { 0 } }"
            + " fn k13(s: Section) -> int { let f = |x: int| s.keys().len(); 0 } fn k14(s: Section) -> int { k0(s) }"
            + " extern clock; extern fn ext(x: int) -> int; fn ask() -> int { host::ext(1) }";

    @ParameterizedTest(name = "{0}: {2}")
    @DisplayName("an unsupported expression is refused with its form and location, also where nothing reaches it")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            Constant ~ int ~ let p = PAIR; 0 ~ PAIR
            Constant ~ int ~ return 1; PAIR.0 ~ PAIR
            Constant ~ int ~ one(PAIR.0) ~ PAIR
            Constant ~ int ~ two(return 1, PAIR.0) ~ PAIR
            Constant ~ int ~ let f = |x: int| PAIR.0; 0 ~ PAIR
            Constant ~ int ~ bad() ~ PAIR
            Constant ~ int ~ let f = bad; 0 ~ PAIR
            Constant ~ int ~ three(return 1, 2) ~ PAIR
            Constant ~ int ~ three(1, return 1) ~ PAIR
            Constant ~ int ~ one(return three(1, return 2)) ~ PAIR
            Constant ~ int ~ 1 + three(return 1, 2) ~ PAIR
            Constant ~ int ~ let f = |x: int| three(x, return 2); 0 ~ PAIR
            Constant ~ int ~ let f = |x: int, y: int| x; f(return 1, three(1, 2)) ~ PAIR
            Constant ~ int ~ let (a, b) = PAIR; a ~ PAIR
            Constant ~ int ~ split() ~ PAIR
            Constant ~ int ~ one(split()) ~ PAIR
            Constant ~ int ~ match 1 { 1 => 2, _ => PAIR.0 } ~ PAIR
            Constant ~ int ~ match 1 { n if PAIR.0 == n => 2, _ => 3 } ~ PAIR
            Constant ~ int ~ match (return 1) { 1 => 2, _ => PAIR.0 } ~ PAIR
            Constant ~ int ~ while false { let p = PAIR; } 0 ~ PAIR
            Constant ~ int ~ for x in [PAIR] { } 0 ~ PAIR
            Constant ~ int ~ for i in 0..PAIR.0 { } 0 ~ PAIR
            Constant ~ int ~ loop { break PAIR.0; } ~ PAIR
            Constant ~ int ~ let l = [return 1, PAIR.0]; 0 ~ PAIR
            Constant ~ int ~ [1, 2][PAIR.0] ~ PAIR
            Constant ~ int ~ opt() ?? PAIR.0 ~ PAIR
            Constant ~ string ~ "\\{PAIR.0}" ~ PAIR
            Constant ~ int ~ let mut v = [1]; v[PAIR.0] = 2; 0 ~ PAIR
            Constant ~ int ~ let mut v = [1]; v[0] += PAIR.0; 0 ~ PAIR
            CallHost ~ int ~ host::ext(1) ~ host::ext(1)
            CallHost ~ int ~ 1 + host::ext(1) ~ host::ext(1)
            CallHost ~ int ~ return 1; host::ext(2) ~ host::ext(2)
            CallHost ~ int ~ host::ext(return 1) ~ host::ext(return 1)
            CallHost ~ int ~ let f = |x: int| host::ext(x); 0 ~ host::ext(x)
            CallHost ~ int ~ ask() ~ host::ext(1)
            """)
    void refusesExpressions(@NotNull final String form, @NotNull final String type, @NotNull final String body,
                            @NotNull final String refused) {
        final Program program = Program.of(ITEMS + " fn t() -> " + type + " { " + body + " }");
        final UnsupportedFormException exception = assertThatExceptionOfType(UnsupportedFormException.class)
                .isThrownBy(program::compile).actual();

        assertThat(exception.form()).isEqualTo(form);
        assertThat(program.at(exception.span())).isEqualTo(refused);
        assertThat(exception).hasMessage("the backend does not support the script form " + form);
    }

    @Test
    @DisplayName("a write to a key compiles, plain or compound")
    void compilesWrites() {
        final ConfigurationTarget.Key key = new ConfigurationTarget.Key(XiniPath.parse("a"),
                ResourceId.parse("mem:/app.xini"));

        for (final BinaryOperator operator : new BinaryOperator[] {null, BinaryOperator.ADD}) {
            final HirStmt write = new HirStmt.WriteKey(key, CheckType.INT, operator,
                    new HirExpr.Literal(XiniValue.of(1), CheckType.INT, CompileSupport.SPAN), CompileSupport.SPAN);
            assertThat(CompileSupport.compile(CompileSupport.body(List.of(write), null, CheckType.UNIT))).isNotNull();
        }
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("every form of a loop, a match, a composite value and an assignment to a part compiles and runs")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            int ~ min(1, 2) ~ 1
            int ~ 1 + min(1, 2) ~ 2
            int ~ "a".len() ~ 1
            string ~ 97.to<u32>().to<char>().to_string() ~ a
            int ~ debug(1); 0 ~ 0
            int ~ min(return 1, 2) ~ 1
            int ~ let f = |x: int| x.abs(); f(-3) ~ 3
            int ~ low() ~ 1
            int ~ let f = low; f() ~ 1
            int ~ let v = [1, 2]; 0 ~ 0
            int ~ [1].len() ~ 1
            int ~ 1 + [1].len() ~ 2
            int ~ one([1].len()) ~ 1
            int ~ min([1].len(), 2) ~ 1
            boolean ~ opt().is_some() ~ false
            int ~ opt().unwrap_or(2) ~ 2
            int ~ res().is_ok(); 0 ~ 0
            int ~ return 4; [1].len() ~ 4
            int ~ two(return 4, [1].len()) ~ 4
            int ~ opt().unwrap_or(return 4) ~ 4
            int ~ if 1 == 2 { [1].len() } else { 0 } ~ 0
            int ~ let f = |x: int| [x].len(); f(3) ~ 1
            int ~ let f = count; f([1, 2]) ~ 2
            int ~ return 4; count([1]) ~ 4
            int ~ let v = ["a": 1]; 0 ~ 0
            int ~ ["a": 1].len() ~ 1
            int ~ 1 + ["a": 1].len() ~ 2
            int ~ one(["a": 1].len()) ~ 1
            int ~ min(["a": 1].len(), 2) ~ 1
            int ~ let n = ["a": 1].len(); 0 ~ 0
            boolean ~ ["a": 1].is_empty() ~ false
            int? ~ ["a": 1].get("a") ~ 1
            int ~ ["a": 1].contains_key("a"); 0 ~ 0
            int ~ return 4; ["a": 1].len() ~ 4
            int ~ two(return 4, ["a": 1].len()) ~ 4
            int ~ min(return 4, ["a": 1].len()) ~ 4
            int ~ ["a": 1].contains_key(return 4); 0 ~ 4
            int ~ if 1 == 2 { ["a": 1].len() } else { 0 } ~ 0
            int ~ let f = |x: int| ["a": x].len(); f(3) ~ 1
            int ~ size(["a": 1]) ~ 1
            int ~ let f = size; f(["a": 1, "b": 2]) ~ 2
            int ~ return 4; size(["a": 1]) ~ 4
            int ~ let v = (1, 2); 0 ~ 0
            int? ~ Some(1) ~ 1
            int? ~ None ~ ()
            int ~ let v = Point { x: 1 }; 0 ~ 0
            int ~ let v = Color::Red; 0 ~ 0
            int ~ 1 + Point { x: 1 }.x ~ 2
            int ~ 1 + [1, 2][0] ~ 2
            int ~ opt() ?? 2 ~ 2
            int ~ loop { break; } 0 ~ 0
            int ~ for x in [1] { } 0 ~ 0
            int ~ for i in 0..3 { } 0 ~ 0
            int ~ return 1; [1][0] ~ 1
            int ~ one([1][0]) ~ 1
            int ~ two(return 1, [1][0]) ~ 1
            int ~ let f = |x: int| [x][0]; f(5) ~ 5
            int ~ match 1 { 1 => 2, _ => 3 } ~ 2
            int ~ 1 + match 1 { 1 => 2, _ => 3 } ~ 3
            string ~ match 1 { 1 => "a", _ => "b" } ~ a
            int ~ match 1 { 1 => { }, _ => { } } 0 ~ 0
            int ~ match 1 { 1 => return 2, _ => return 3 } ~ 2
            int ~ choose(1) ~ 2
            int ~ let f = choose; f(2) ~ 3
            int ~ choose(return 1) ~ 1
            int ~ if let x = 1 { x } else { 0 } ~ 1
            int ~ if let 1 = 2 { return 1; } 0 ~ 0
            int ~ let f = test; f(Some(4)) ~ 4
            int ~ while let 1 = 2 { } 0 ~ 0
            int ~ let (a, b) = (1, 2); a ~ 1
            int ~ let f = |(a, b): (int, int)| a; f((3, 4)) ~ 3
            string ~ let a = 1; "\\{a}b" ~ 1b
            int ~ let mut v = [1, 2]; v[1] = 5; v[1] ~ 5
            int ~ let mut v = Point { x: 1 }; v.x += 5; v.x ~ 6
            int ~ [1].fold(0, |a, x| a) ~ 0
            int ~ 1 + [1].fold(0, |a, x| a) ~ 1
            int ~ one([1].fold(0, |a, x| a)) ~ 0
            int ~ min([1].fold(0, |a, x| a), 2) ~ 0
            int ~ let n = [1].fold(0, |a, x| a); 0 ~ 0
            boolean ~ [1].any(|x| true) ~ true
            int? ~ opt().map(|x| x) ~ ()
            int ~ [1].any(|x| true); 0 ~ 0
            int ~ [1].map(|x| x); 0 ~ 0
            int ~ return 1; [1].fold(0, |a, x| a) ~ 1
            int ~ two(return 1, [1].fold(0, |a, x| a)) ~ 1
            int ~ min(return 1, [1].fold(0, |a, x| a)) ~ 1
            int ~ [1].any(return 1); 0 ~ 1
            int ~ if 1 == 2 { [1].fold(0, |a, x| a) } else { 0 } ~ 0
            int ~ let f = |x: int| [x].fold(0, |a, y| a); f(1) ~ 0
            int ~ total([1]) ~ 0
            int ~ let f = total; f([1, 2]) ~ 0
            int ~ return 1; total([1]) ~ 1
            """)
    void compilesControlAndComposites(@NotNull final String type, @NotNull final String body,
                                      @NotNull final String expected) {
        assertThat(Program.of(ITEMS + " fn t() -> " + type + " { " + body + " }").run(ExecutionContext.create()))
                .isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a method of a section compiles in every position, also where nothing reaches it")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            let f = k0; 0 ~ 0
            let f = k1; 0 ~ 0
            let f = k2; 0 ~ 0
            let f = k3; 0 ~ 0
            let f = k4; 0 ~ 0
            let f = k5; 0 ~ 0
            let f = k6; 0 ~ 0
            let f = k7; 0 ~ 0
            let f = k8; 0 ~ 0
            let f = k9; 0 ~ 0
            let f = k10; 0 ~ 0
            let f = k11; 0 ~ 0
            let f = k12; 0 ~ 0
            let f = k13; 0 ~ 0
            let f = k14; 0 ~ 0
            return 1; let f = k0; 0 ~ 1
            let f = |x: int| k0; 0 ~ 0
            """)
    void compilesSectionMethods(@NotNull final String body, @NotNull final String expected) {
        assertThat(Program.of(ITEMS + " fn t() -> int { " + body + " }").run(ExecutionContext.create()))
                .isEqualTo(expected);
    }

    @Test
    @DisplayName("a tree with an error is an argument error in every position")
    void refusesErrors() {
        final HirExpr error = new HirExpr.Error(CompileSupport.SPAN);
        final HirExpr typed = new HirExpr.Local(new LocalId(0, "v"), CheckType.listOf(CheckType.ERROR),
                CompileSupport.SPAN);

        for (final HirExpr node : List.of(error, typed)) {
            for (final CheckedBody body : List.of(
                    CompileSupport.body(List.of(), node, node.type()),
                    CompileSupport.body(List.of(new HirStmt.Expr(node, CompileSupport.SPAN)), null, CheckType.UNIT),
                    CompileSupport.body(List.of(new HirStmt.Let(new LocalId(1, "w"), false, node,
                            CompileSupport.SPAN)), null, CheckType.UNIT),
                    CompileSupport.body(List.of(), new HirExpr.Return(node, CompileSupport.SPAN),
                            CheckType.NEVER))) {
                assertThatIllegalArgumentException().isThrownBy(() -> CompileSupport.compile(body))
                        .withMessage("a tree with errors cannot be compiled");
            }
        }
    }

    /**
     * Compiles a body that must be refused.
     *
     * @param body checked body
     * @return the refusal
     */
    @NotNull
    private static UnsupportedFormException refusal(@NotNull final CheckedBody body) {
        return assertThatExceptionOfType(UnsupportedFormException.class)
                .isThrownBy(() -> CompileSupport.compile(body)).actual();
    }
}
