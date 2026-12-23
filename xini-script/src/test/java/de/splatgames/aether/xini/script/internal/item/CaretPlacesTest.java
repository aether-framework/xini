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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.query.QueryListener;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.script.CaretKey;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.CaretTypes;
import de.splatgames.aether.xini.script.internal.key.KeyLoads;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Checks the places at which a caret can stand and what a question about it leaves untouched.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(60)
class CaretPlacesTest {

    /**
     * Asks a load about an offset of its root file.
     *
     * @param loads the load
     * @param caret the offset
     * @return the answer
     */
    @NotNull
    private static CaretTypes ask(@NotNull final KeyLoads loads, final int caret) {
        return loads.load().evaluator()
                .get(XiniScriptQueries.CARET_TYPES, new CaretKey(loads.file("root.xini"), caret));
    }

    /**
     * Asks at the marker of a whole file.
     *
     * @param marked the file with one {@code ¦}
     * @return the answer
     */
    @NotNull
    private static CaretTypes file(@NotNull final String marked) {
        final int caret = marked.indexOf('¦');
        return ask(KeyLoads.files("root.xini", marked.substring(0, caret) + marked.substring(caret + 1)), caret);
    }

    @ParameterizedTest
    @CsvSource(delimiterString = "~~", textBlock = """
            'fn f(n: int) -> int { let a = n; a.¦ }'~~'int / int / a:int n!:int / null / false'
            'fn f(n: int) -> int { let a = n; a.a¦ }'~~'int / int / a:int n!:int / null / false'
            'fn f(n: int) -> int { n.¦.abs() }'~~'int / null / n!:int / null / false'
            'fn f(n: int) -> int { let b = n.¦^let c = 2; b + c }'~~'int / null / n!:int / null / false'
            'fn f(n: int) -> int { if n > 1 { n.¦^} else { 2 } }'~~'int / int / n!:int / null / false'
            'const C: int = ¦;'~~'null / int /  / null / false'
            'const C: int = "ab".l¦;'~~'string / int /  / null / false'
            'struct S { x: int }^impl S { fn m(self) -> int { self.¦ } }'~~'S / int / self!:S / null / false'
            'struct S { x: int }^impl S { fn m(self) -> int { self.x¦ } }'~~'S / int / self!:S / null / false'
            'extern fn h(a:int, b: bool) -> int;^fn f() -> int { host::h(1, ¦ }'~~'null / boolean /  / Item#1 / false'
            'extern clock;^fn f() -> int { max(clock::now(), ¦ }'~~'null / offsetdatetime /  / Builtin#1 / false'
            'fn f(n: int) -> int { let caret__ = n; caret__.¦ }'~~'int / int / caret__:int n!:int / null / false'
            """)
    @DisplayName("a caret in an item knows its surroundings")
    void items(@NotNull final String item, @NotNull final String expected) {
        final CaretTypes types = file("#xini 1\n#scripts allow\nscript {\n" + item.replace('^', '\n') + "\n}\n");

        assertThat(CaretTypesTest.shown(types) + " / " + types.mutating()).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiterString = "~~", textBlock = """
            'mut fn w() { ¦ }'~~true
            'mut fn w() { self.¦ }'~~true
            'mut fn w() { let f = |a: int| ¦; }'~~false
            'fn w() -> int { ¦ }'~~false
            'v = ${ ¦ }'~~false
            """)
    @DisplayName("only the body of a changing function may change keys")
    void mutating(@NotNull final String body, final boolean expected) {
        assertThat(file("#xini 1\n#scripts allow\nk = 1\n" + body + "\n").mutating()).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "¦#xini 1\n#scripts allow\nv = ${ 1 }\n",
        "#xini 1\n#scripts allow\nv¦ = ${ 1 }\n",
        "#xini 1\n#scripts allow\nv = 1¦2\n",
        "#xini 1\n#scripts allow\nscript {\nfn f() -> int { 1 }\n¦\nfn g() -> int { 2 }\n}\n",
        "#xini 1\n#scripts allow\nscript {\nfn f() -> int { 1 }\nfn f() -> int { ¦ }\n}\n",
        "#xini 1\n#scripts allow\nscript {\nfn () -> int { ¦ }\n}\n",
        "#xini 1\n#scripts allow\nfn h(a: int, ¦) -> int = a\n",
        "#xini 1\n#scripts allow\nfn h(¦) -> int = 1\n",
        "#xini 1\n#scripts allow\nmut fn w(¦) { }\n",
        "#xini 1\n#scripts allow\nscript {\nfn h(a: int, ¦) -> int { a }\n}\n"})
    @DisplayName("no answer outside a body and in an item that does not count")
    void nothing(@NotNull final String marked) {
        assertThat(file(marked)).isEqualTo(CaretTypes.NONE);
    }

    @Test
    @DisplayName("an offset behind the text has no answer")
    void behindTheText() {
        assertThat(ask(KeyLoads.script("v = ${ 1 }\n"), 100_000)).isEqualTo(CaretTypes.NONE);
    }

    @Test
    @DisplayName("a body that is complete has the locals of its check")
    void sameLocals() {
        final String text = "#xini 1\n#scripts allow\nv = ${ let a = 1; let b = \"s\"; let c = [a]; c.len() }\n";
        final KeyLoads loads = KeyLoads.files("root.xini", text);

        assertThat(loads.check("v").body().locals()).extracting(local -> local.name()).containsExactly("a", "b", "c");
        assertThat(ask(loads, text.indexOf("len()") + 3).locals())
                .extracting(local -> local.name() + ":" + local.type())
                .containsExactly("c:List<int>", "b:string", "a:int");
    }

    @Test
    @DisplayName("a question reports nothing, runs nothing and is answered once for each offset")
    void leavesNothing() {
        final List<String> ran = new ArrayList<>();
        final String text = "#xini 1\n#scripts allow\nscript { extern fn boom() -> int; }\n"
                + "v = ${ let a = host::boom(); a. }\nw = ${ let s = \"x\"; s.len() }\n";
        final KeyLoads loads = KeyLoads.of(ScriptLoads.files(Map.of("root.xini", text), "root.xini"),
                new QueryListener() {
                    @Override
                    public void executed(@NotNull final QueryFrame frame, final long nanos) {
                        ran.add(frame.query().name());
                    }
                });
        final List<String> before = loads.checked();
        final int first = text.indexOf("a. }") + 2;
        final int second = text.indexOf("s.len") + 2;
        ran.clear();

        assertThat(ask(loads, first).receiver()).hasToString("int");
        assertThat(ask(loads, second).receiver()).hasToString("string");
        assertThat(ran).containsExactly("xini.script.caretTypes", "xini.script.caretTypes");
        assertThat(ask(loads, first)).isEqualTo(ask(loads, first));
        assertThat(ran).hasSize(2);
        assertThat(loads.load().evaluator().accumulated(XiniScriptQueries.CARET_TYPES,
                new CaretKey(loads.file("root.xini"), first),
                Accumulator.DIAGNOSTICS))
                .noneMatch(diagnostic -> diagnostic.toString().contains("caret__"));
        assertThat(loads.checked()).isEqualTo(before);
    }

    @ParameterizedTest
    @CsvSource({"'{ ', ' }'", "'(', ')'", "'[', ']'", "'if true { ', ' } else { 1 }'"})
    @DisplayName("deep nesting ends without an exception")
    void deep(@NotNull final String open, @NotNull final String close) {
        assertThat(file("#xini 1\n#scripts allow\nv = ${ let a = 1; " + open.repeat(500) + "a.¦" + close.repeat(500)
                + " }\n")).isNotNull();
        assertThat(file("#xini 1\n#scripts allow\nv = ${ let a = 1; " + open.repeat(500) + "a.¦\n")).isNotNull();
    }

    @Test
    @DisplayName("a caret behind a chain of thousands of operators ends without an exception")
    void longChain() {
        assertThat(file("#xini 1\n#scripts allow\nv = ${ let a = 1; " + "a + ".repeat(20_000) + "a.¦ }\n"))
                .isNotNull();
        assertThat(file("#xini 1\n#scripts allow\nv = ${ let a = 1; a" + ".abs()".repeat(20_000) + ".¦ }\n"))
                .isNotNull();
    }

    @Test
    @DisplayName("a body beyond the limit of an answer ends in time")
    void hugeBody() {
        final StringBuilder text = new StringBuilder("#xini 1\n#scripts allow\nv = ${ let a = 1;\n");
        for (int index = 0; index < 20_000; index++) {
            text.append("let b").append(index).append(" = a + ").append(index).append(";\n");
        }

        final CaretTypes types = file(text.append("a.¦ }\n").toString());
        assertThat(types.locals()).hasSizeLessThanOrEqualTo(1_000);
    }

    @Test
    @DisplayName("a cancelled question ends as cancelled")
    void cancelled() {
        final CancellationSource cancellation = CancellationSource.create();
        final ScriptLoads.Load load = ScriptLoads.files(
                Map.of("root.xini", "#xini 1\n#scripts allow\nv = ${ let a = 1; a. }\n"), "root.xini",
                XiniSymbols.platform(), cancellation.token());
        final CaretKey key = new CaretKey(new FileKey(load.key(), load.key().root()), 45);
        cancellation.cancel();

        assertThatThrownBy(() -> load.evaluator().get(XiniScriptQueries.CARET_TYPES, key))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("a question cancelled at any point is answered in full when it is asked again")
    void cancelledHalfway() {
        final String text = "#xini 1\n#scripts allow\nk = 1\nscript { fn g(n: int) -> int = n }\n"
                + "v = ${ let a = root.k; g(a) + g(a. }\n";
        final int caret = text.indexOf("a. }") + 2;
        final KeyLoads clean = KeyLoads.files("root.xini", text);
        final List<String> diagnostics = clean.checked();
        final CaretTypes expected = ask(clean, caret);
        assertThat(expected).isNotEqualTo(CaretTypes.NONE);

        boolean cancelled = true;
        for (int checks = 0; cancelled && checks < 10_000; checks++) {
            final AtomicInteger left = new AtomicInteger(Integer.MAX_VALUE);
            final KeyLoads loads = KeyLoads.of(ScriptLoads.files(Map.of("root.xini", text), "root.xini",
                    XiniSymbols.platform(), () -> left.getAndDecrement() <= 0));
            left.set(checks);
            try {
                assertThat(ask(loads, caret)).as("after %d checks", checks).isEqualTo(expected);
                cancelled = false;
            } catch (final CancelledException exception) {
                left.set(Integer.MAX_VALUE);
                assertThat(ask(loads, caret)).as("asked again after %d checks", checks).isEqualTo(expected);
                assertThat(loads.checked()).isEqualTo(diagnostics);
            }
        }
        assertThat(cancelled).isFalse();
    }
}
