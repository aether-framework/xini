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

package de.splatgames.aether.xini.script.internal.item;

import de.splatgames.aether.xini.script.CaretKey;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.CaretTypes;
import de.splatgames.aether.xini.script.internal.key.KeyLoads;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests what the checker knows at a caret, which the cases write as {@code |}, or as {@code ¦} beside a closure.
 *
 * <p>A {@code ^} in a case is a line break.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class CaretTypesTest {

    /**
     * Keys and items that the cases use.
     */
    private static final String BEFORE = """
            #xini 1
            #scripts allow
            port = 80
            name = "x"
            script {
            struct P { x: int, y: string }
            enum Shape { Dot, Circle(int, string) }
            impl P {
              fn grown(self, by: int, note: string) -> int { self.x + by }
              fn make(x: int, y: string) -> P { P { x: x, y: y } }
            }
            fn add(a: int, b: int) -> int { a + b }
            const LIMIT: int = 3;
            }
            [a]
            n = 5
            s = "t"
            [a.b]
            deep = 1.5
            [main]
            own = 7
            """;

    /**
     * Asks at the marker of a script in the section {@code main}.
     *
     * @param body the section with one {@code |}
     * @return the answer
     */
    @NotNull
    static CaretTypes at(@NotNull final String body) {
        final String text = BEFORE + body;
        final int caret = text.indexOf(text.indexOf('¦') < 0 ? '|' : '¦');
        final KeyLoads loads = KeyLoads.files("root.xini", text.substring(0, caret) + text.substring(caret + 1));
        return loads.load().evaluator()
                .get(XiniScriptQueries.CARET_TYPES, new CaretKey(loads.file("root.xini"), caret));
    }

    /**
     * Shows an answer in one line.
     *
     * @param types the answer
     * @return receiver, expected type, locals and call
     */
    @NotNull
    static String shown(@NotNull final CaretTypes types) {
        return types.receiver() + " / " + types.expected() + " / " + types.locals().stream()
                .map(local -> local.name() + (local.parameter() ? "!" : "") + ":" + local.type())
                .collect(Collectors.joining(" ")) + " / " + (types.call() == null ? "null"
                : types.call().callee().getClass().getSimpleName() + "#" + types.call().argument());
    }

    @ParameterizedTest
    @CsvSource(delimiterString = "~~", textBlock = """
            'v = ${ let x = 1; x.| }'~~'int / null / x:int / null'
            'v = ${ let x = "s"; x.le| }'~~'string / null / x:string / null'
            'v = ${ root.a.| }'~~'Section / null /  / null'
            'v = ${ root.a.b.| }'~~'Section / null /  / null'
            'v = ${ root.a.n.| }'~~'int / null /  / null'
            'v = ${ self.| }'~~'Section / null /  / null'
            'v = ${ let q = root.a.s; root.a.n.|; let t = root.port; t }'~~'int / null / q:string / null'
            'v = ${ let q = root.a.s; root.a.|; let t = root.a.n; t }'~~'Section / null / q:string / null'
            'v = ${ let xs = [1, 2]; xs.| }'~~'List<int> / null / xs:List<int> / null'
            'v = ${ let xs = []; xs.| }'~~'List<{error}> / null / xs:List<{error}> / null'
            'v = ${ let mut xs = []; xs.|^xs.push("a"); 1 }'~~'List<string> / null / xs:List<string> / null'
            'v = ${ [1, 2].| }'~~'List<int> / null /  / null'
            'v = ${ 5.| }'~~'int / null /  / null'
            'v = ${ let p = P { x: 1, y: "" }; p.| }'~~'P / null / p:P / null'
            'v = ${ let p = P { x: 1, y: "" }; p.y.| }'~~'string / null / p:P / null'
            'v = ${ let xs = [1, 2]; xs.map(|e| e.ab¦) }'~~'int / null / e!:int xs:List<int> / Builtin#0'
            'v = ${ "a\\{root.a.n.|}" }'~~'int / null /  / null'
            'v = ${ let a = 1; "x\\{a.|'~~'int / null / a:int / null'
            'v = ${ let a = 1; "x\\{a.| }'~~'int / null / a:int / null'
            'v = ${ let a = 1; "x\\{a.|^let k = 2; k }'~~'int / null / a:int / null'
            'v = ${ unknown.| }'~~'null / null /  / null'
            'v = ${ let mut p = P { x: 1, y: "" }; p.|x = 2; 1 }'~~'P / null / p:P / null'
            'v = ${ let mut p = P { x: 1, y: "" }; p.| = 2; 1 }'~~'P / null / p:P / null'
            'v = ${ let mut p = P { x: 1, y: "" }; p.|x += 2; 1 }'~~'P / null / p:P / null'
            'v = ${ let mut l = [P { x: 1, y: "" }]; l[0].|x = 2; 1 }'~~'P / null / l:List<P> / null'
            'v = ${ let mut p = P { x: 1, y: "" }; (p).|x = 2; 1 }'~~'P / null / p:P / null'
            'v = ${ let p = P { x: 1, y: "" }; p.|x = 2; 1 }'~~'P / null / p:P / null'
            'v = ${ let xs = [1]; xs.map(|q| {^let z = q;^z.¦^}^}'~~'int / null / z:int q!:int xs:List<int> / Builtin#0'
            'v = ${ add({ let z = 1; z.| }^}'~~'int / int / z:int / Item#0'
            'v = ${ add(add({ let z = 1; z.| }^let k = 2; k }'~~'int / int / z:int / Item#0'
            """)
    @DisplayName("the value before the dot has its type")
    void receivers(@NotNull final String body, @NotNull final String expected) {
        assertThat(shown(at(body.replace('^', '\n') + "\n"))).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiterString = "~~", textBlock = """
            'v = ${ | }'~~'null / null /  / null'
            'v: int = ${ | }'~~'null / int /  / null'
            'v: int = ${ po| }'~~'null / int /  / null'
            'v = ${ let x: string = |; 1 }'~~'null / string /  / null'
            'v = ${ let x: string = na|; 1 }'~~'null / string /  / null'
            'v = ${ let x = 1; let y: int = |^let z = 2; x }'~~'null / int / x:int / null'
            'v = ${ let x = 1; if | { 2 } else { 3 } }'~~'null / boolean / x:int / null'
            'v = ${ let x = 1; if x| { 2 } else { 3 } }'~~'null / boolean / x:int / null'
            'v = ${ let x = 1; for i in [1] { let y = i; | } x }'~~'null / () / y:int i:int x:int / null'
            'v = ${ let x = 1; let x = "s"; | }'~~'null / null / x:string / null'
            'v = ${ let y = 1; { let x = y; { | } }; y }'~~'null / null / x:int y:int / null'
            'v = ${ let y = { let x = 1; x }; |^y }'~~'null / null / y:int / null'
            'v = ${ let s = 2; match s { 1 => |, _ => 3 } }'~~'null / null / s:int / null'
            'v = ${ let s = 2; match s { |, _ => 3 } }'~~'null / int / s:int / null'
            'v = ${ let s = 2; match s { ab|, _ => 3 } }'~~'null / int / s:int / null'
            'v = ${ let s = 2; match s { 1 => 2, |^_ => 3 } }'~~'null / int / s:int / null'
            'v = ${ let s = Shape::Dot; match s { Shape::Circle(|, _) => 1, _ => 3 } }'~~'null / int / s:Shape / null'
            'v = ${ [1, 2].map(|e| ¦) }'~~'null / null / e!:int / Builtin#0'
            'fn f(n: int) -> string = |'~~'null / string / n!:int / null'
            'fn f(n: int) -> int = n.|'~~'int / int / n!:int / null'
            'fn f(n: int) -> int { let k = n; | }'~~'null / int / k:int n!:int / null'
            'check c = |'~~'null / null /  / null'
            'check c = { let x = 1; x.| }'~~'int / null / x:int / null'
            'mut fn w(n: int) { self.own = |; }'~~'null / int / n!:int / null'
            'v = ${ let a = 1; let b: int = |^(a).abs() }'~~'null / int / a:int / null'
            'v = ${ let a = 1; let b: int = |^[a].len() }'~~'null / int / a:int / null'
            'v = ${ let a = 1; let b: int = |^{ a } }'~~'null / int / a:int / null'
            'v = ${ let a = 1; let b: int = |^-a }'~~'null / int / a:int / null'
            'v = ${ let a = 1; a |}'~~'null / null / a:int / null'
            'v = ${ let mut x = 1; x |+= 12c; x }'~~'null / null / x:int / null'
            """)
    @DisplayName("every place in a body knows its locals and the type it asks for")
    void positions(@NotNull final String body, @NotNull final String expected) {
        assertThat(shown(at(body.replace('^', '\n') + "\n"))).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiterString = "~~", textBlock = """
            'v = ${ add(| }'~~'null / int /  / Item#0'
            'v = ${ add(1, | }'~~'null / int /  / Item#1'
            'v = ${ add(1, |) }'~~'null / int /  / Item#1'
            'v = ${ let x = add(1, |^let y = 2; x }'~~'null / int /  / Item#1'
            'v = ${ let x = add(1, |^y }'~~'null / int /  / Item#1'
            'v = ${ add(1, add(2, | }'~~'null / int /  / Item#1'
            'v = ${ add(add(1, |), 3) }'~~'null / int /  / Item#1'
            'v = ${ add(add(|, 3) }'~~'null / int /  / Item#0'
            'v = ${ add(1, |^.abs() }'~~'null / int /  / Item#1'
            'v = ${ add([1, 2].len(), | }'~~'null / int /  / Item#1'
            'v = ${ P::make(1, | }'~~'null / string /  / Method#1'
            'v = ${ P { x: 1, y: "" }.grown(1, | }'~~'null / string /  / Method#1'
            'v = ${ Shape::Circle(1, | }'~~'null / string /  / Variant#1'
            'v = ${ let f = |a: int| a; f(¦ }'~~'null / int / f:fn(int) -> int / Value#0'
            'v = ${ max(1, | }'~~'null / null /  / Builtin#1'
            'v = ${ "abc".contains(| }'~~'null / string /  / Builtin#0'
            'v = ${ self.g(| }^fn g(n: int) -> int = n'~~'null / int /  / Key#0'
            'v = ${ add(1, (| }'~~'null / int /  / Item#1'
            'v = ${ add(1 | }'~~'null / null /  / Item#0'
            'v = ${ add(1, 2) | }'~~'null / null /  / null'
            'v = ${ add(add(1, 2) |) }'~~'null / null /  / Item#0'
            'v = ${ add((1) |) }'~~'null / null /  / Item#0'
            'v = ${ add(1, 2 // a, |^) }'~~'null / null /  / null'
            'v = ${ add(1, "a|'~~'null / int /  / Item#1'
            'v = ${ add(1, "a| }'~~'null / int /  / Item#1'
            'v = ${ add(1, "a|^let k = 2; k }'~~'null / int /  / Item#1'
            'v = ${ add(1, "a\\"|^let k = 2; k }'~~'null / int /  / Item#1'
            'v = ${ add(1, "\\{add(2, | }'~~'null / int /  / Item#1'
            """)
    @DisplayName("an unclosed call knows its callee and the argument")
    void calls(@NotNull final String body, @NotNull final String expected) {
        assertThat(shown(at(body.replace('^', '\n') + "\n"))).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiterString = "~~", textBlock = """
            'v = ${ root.a.| }'~~'a'
            'v = ${ self.| }'~~'main'
            'v = ${ root.| }'~~''
            'v = ${ root.a.b.de| }'~~'a.b'
            """)
    @DisplayName("a section before the dot has its path")
    void sections(@NotNull final String body, @NotNull final String expected) {
        assertThat(String.join(".", Objects.requireNonNull(at(body + "\n").section()).segments()))
                .isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiterString = "~~", textBlock = """
            'v = ${ let mut a = [1]; let b = 2; a.| }'~~'true / b a+'
            'v = ${ let mut a = [1]; let b = [2]; b.| }'~~'false / b a+'
            'v = ${ let mut a = [1]; let f = || a.|; 1 }'~~'false / a'
            'v = ${ let mut a = [[1]]; a[0].| }'~~'true / a+'
            'v = ${ root.a.n.| }'~~'false / '
            """)
    @DisplayName("what a script can change at the caret is known")
    void changeable(@NotNull final String body, @NotNull final String expected) {
        final CaretTypes types = at(body.replace(".|", ".¦") + "\n");
        assertThat(types.changeable() + " / " + types.locals().stream()
                .map(local -> local.name() + (local.assignable() ? "+" : "")).collect(Collectors.joining(" ")))
                .isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiterString = "~~", textBlock = """
            'v = ${ max(| }'~~'{}'
            'v = ${ max(1, | }'~~'{T=int}'
            'v = ${ max(1.5, |) }'~~'{T=double}'
            'v = ${ max("a", "b|") }'~~'{T=string}'
            'v = ${ [1, 2].contains(| }'~~'{Self=List<int>, T=int}'
            'v = ${ [1, 2].fold("", | }'~~'{Self=List<int>, T=int, U=string}'
            'v = ${ [1, 2].map(| }'~~'{Self=List<int>, T=int}'
            'v = ${ let mut xs = []; xs.push(| }'~~'{}'
            'v = ${ let mut xs = []; xs.push(|);^xs.push(P { x: 1, y: "" }); 1 }'~~'{Self=List<P>, T=P}'
            'v = ${ "a".contains(| }'~~'{Self=string}'
            """)
    @DisplayName("a built-in callee knows what its type parameters stand for")
    void bindings(@NotNull final String body, @NotNull final String expected) {
        final CaretTypes.Call call = at(body.replace('^', '\n') + "\n").call();
        assertThat(call).isNotNull();
        assertThat(call.callee()).isInstanceOfSatisfying(CaretTypes.Callee.Builtin.class,
                builtin -> assertThat(new TreeMap<>(builtin.types())).hasToString(expected));
    }
}
