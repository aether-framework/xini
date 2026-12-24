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

package de.splatgames.aether.xini.script.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.query.QueryListener;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.internal.key.KeyLoads;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostGrants;
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.script.type.HostSignatures;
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
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies calls of host functions and capabilities in every kind of body of a load.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ExternCallTest {

    /**
     * Text that must not leave a secret script; none of its parts stands in a message of the checker.
     */
    private static final String MARKER = "Qz7Kx9Vw";
    /**
     * One call in every kind of body.
     */
    private static final String BODIES = """
            script {
              extern clock;
              extern random;
              extern env("A");
              @volatile extern fn f(x: int) -> int;
              const LIMIT: int = 1;
              struct P { x: int }
              impl P { fn m(self) -> int = host::f(self.x); }
              fn item(x: int) -> int { let g = |y: int| host::f(y); g(x) }
            }
            v = ${ host::f(random::next_int(6)) }
            w = ${ "\\{env::get("A") ?? "none"} \\{clock::now()}" }
            fn k(x: int) -> int = host::f(x)
            check ok = host::f(1) == 1
            """;

    /**
     * Opens a load with the given grants.
     *
     * @param grants what the host grants
     * @param body text of the root file behind its header
     * @return the load
     */
    @NotNull
    private static KeyLoads granted(@NotNull final HostGrants grants, @NotNull final String body) {
        return new KeyLoads(ScriptLoads.files(Map.of("root.xini", KeyLoads.ALLOW + body), "root.xini",
                XiniSymbols.platform(), Cancellation.NONE, ScriptCeiling.of(ScriptMode.ALLOW), grants));
    }

    /**
     * Checks every body of {@link #BODIES}.
     *
     * @param loads the load
     * @return the typed bodies in a fixed order
     */
    @NotNull
    private static List<Object> trees(@NotNull final KeyLoads loads) {
        final List<Object> trees = new ArrayList<>();
        for (final String path : List.of("v", "w", "k", "ok")) {
            trees.add(loads.check(path).body());
        }
        trees.add(loads.load().evaluator().get(XiniScriptQueries.CONSTANT_BODY,
                new ItemRef(loads.file("root.xini"), "LIMIT")));
        trees.add(loads.load().evaluator().get(XiniScriptQueries.FUNCTION_BODY,
                new ItemRef(loads.file("root.xini"), "item")));
        trees.add(loads.load().evaluator().get(XiniScriptQueries.METHOD_BODY,
                new ItemRef(loads.file("root.xini"), "P", "m")));
        return trees;
    }

    /**
     * Joins everything the diagnostics of one key say.
     *
     * @param loads the load
     * @param path path of the key
     * @return the text of all diagnostics
     */
    @NotNull
    private static String said(@NotNull final KeyLoads loads, @NotNull final String path) {
        final StringBuilder all = new StringBuilder();
        for (final Diagnostic diagnostic : loads.load().evaluator().accumulated(XiniScriptQueries.CHECKED_KEY,
                loads.definition("root.xini", path), Accumulator.DIAGNOSTICS)) {
            all.append(diagnostic).append(diagnostic.message().toPlainString()).append(diagnostic.notes())
                    .append(diagnostic.labels()).append('\n');
        }
        return all.toString();
    }

    /**
     * Lists every run of four characters of the marker.
     *
     * @return the runs
     */
    @NotNull
    private static String[] windows() {
        return new String[] {"Qz7K", "z7Kx", "7Kx9", "Kx9V", "x9Vw"};
    }

    @Test
    @DisplayName("a body checks to the same tree whatever the host grants, and no body reports a missing grant")
    void grantsDoNotReachBodies() {
        final KeyLoads none = granted(HostGrants.NONE, BODIES);
        final KeyLoads all = granted(HostGrants.NONE.withClock().withRandom().withVariables(List.of("A"))
                .withFunctions(HostSignatures.of(List.of(HostSignature.of("f",
                        FunctionResultType.of(XiniType.INT), XiniType.INT)))), BODIES);

        assertThat(trees(none)).isEqualTo(trees(all)).hasSize(7);
        assertThat(String.valueOf(trees(none))).contains("CallHost", "CallCapability").doesNotContain("Error[");
        assertThat(none.problems()).isEmpty();
        assertThat(all.problems()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a call without its declaration is one report in every kind of body")
    @ValueSource(strings = {"v = ${ host::f(1) }", "v = ${ \"\\{host::f(1)}\" }", "fn v() -> int = host::f(1)",
            "check v = host::f(1) == 1", "v = ${ let g = || host::f(1); g() }",
            "script { const C: int = host::f(1); }#v: int = ${ C }",
            "script { fn c() -> int = host::f(1); }#v: int = ${ c() }",
            "script { struct P { x: int } impl P { fn m() -> int = host::f(1); } }#v: int = ${ P::m() }"})
    void oneReportInEveryBody(@NotNull final String text) {
        assertThat(KeyLoads.script(text.replace('#', '\n') + "\n").problems())
                .containsExactly("XINI2616 host function `f` is not declared; add `extern fn f(...)`");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("no message of a secret body holds a part of the name of a variable")
    @CsvSource(delimiter = '|', quoteCharacter = '^', textBlock = """
            v     | secret v = ${ env::get("%s") }                                 | XINI2614
            v     | secret v = ${ env::get("\\q%s") }                               | XINI1001
            v     | secret v = ${ env::get("C:\\new%s") }                           | XINI2614
            v     | secret v = ${ env::get("%s" + "x") }                           | XINI2614
            v     | secret v = ${ env::get(("%s")) }                               | XINI2614
            v     | secret v = ${ env::get('%s') }                                 | XINI2614
            v     | secret v = ${ env::get("\\{self.no}%s") }                       | XINI2614
            v     | secret v = ${ env::get("%s", 1) }                              | XINI2305
            v     | secret v = ${ clock::now("%s") }                               | XINI2619
            v     | secret v = ${ host::nope("%s") }                               | XINI2616
            f     | secret fn f() -> string? = env::get("%s")                      | XINI2614
            s.v   | secret [s]#v = ${ env::get("%s") }                             | XINI2614
            s.f   | secret [s]#fn f() -> string? = env::get("%s")                  | XINI2614
            s.ok  | secret [s]#check ok = env::get("%s") == None                   | XINI2614
            v     | script { extern fn f(x: int) -> int; }#secret v = ${ host::f("%s") }    | XINI2301
            v     | script { extern fn f(x: int) -> int; }#secret v = ${ host::f(1, "%s") } | XINI2305
            v     | script { extern fn f(x: int, x: int); }#secret v = ${ host::f("%s" - 1) } | XINI2
            v     | script { extern env("A"); }#secret v = ${#  let a = env::get("%s");#  a } | XINI2614
            f     | secret fn f() -> string? {#  env::get("%s")#}                   | XINI2614
            """)
    void secretNamesStay(@NotNull final String path, @NotNull final String text, @NotNull final String code) {
        final KeyLoads loads = KeyLoads.script(text.replace('#', '\n').replace("%s", MARKER) + "\n");

        assertThat(said(loads, path)).contains(code).doesNotContain(windows());
        assertThat(String.join("\n", loads.problems())).doesNotContain(windows());
        assertThat(shownSource(loads, KeyLoads.ALLOW + text.replace('#', '\n').replace("%s", MARKER) + "\n"))
                .doesNotContain(windows()).contains("#scripts allow");
    }

    /**
     * Removes from a file what a renderer must mask, so that the rest is what a source line can show.
     *
     * @param loads the load
     * @param text text of the root file
     * @return the text outside the masked ranges
     */
    @NotNull
    private static String shownSource(@NotNull final KeyLoads loads, @NotNull final String text) {
        final FileEntries entries = loads.load().evaluator().get(XiniModelQueries.FILE_ENTRIES,
                loads.file("root.xini"));
        assertThat(entries.maskedRangesComplete()).isTrue();
        final StringBuilder shown = new StringBuilder(text);
        for (final Span range : entries.maskedRanges().reversed()) {
            shown.delete(range.start(), range.end());
        }
        return shown.toString();
    }

    @Test
    @DisplayName("the bindings run no body, and no body runs the bindings")
    void bodiesAndBindingsAreIndependent() {
        final List<String> ran = new ArrayList<>();
        final KeyLoads source = granted(HostGrants.NONE, BODIES);
        final LoadKey key = source.load().key();
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, Objects.requireNonNull(
                        source.load().evaluator().inputOrNull(XiniModelQueries.LOAD_OPTIONS, key), "options"))
                .input(XiniScriptQueries.HOST_GRANTS, key, HostGrants.NONE)
                .listener(new QueryListener() {
                    /**
                     * Records the query of one frame.
                     *
                     * @param frame executed frame
                     * @param nanos execution time
                     */
                    @Override
                    public void executed(@NotNull final QueryFrame frame, final long nanos) {
                        ran.add(frame.query().name());
                    }
                }).build();

        assertThat(trees(new KeyLoads(new ScriptLoads.Load(key, evaluator)))).hasSize(7);
        assertThat(ran).contains(XiniScriptQueries.FUNCTION_BODY.name(), XiniScriptQueries.EXTERN_DECLARATIONS.name())
                .doesNotContain(XiniScriptQueries.EXTERN_BINDINGS.name());
        ran.clear();
        assertThat(evaluator.get(XiniScriptQueries.EXTERN_BINDINGS, key)).isNotNull();
        assertThat(ran).containsExactly(XiniScriptQueries.EXTERN_BINDINGS.name());
    }

    @Test
    @DisplayName("a declaration is no secret: the name of a variable that is not granted is shown")
    void declaredNamesAreShown() {
        final KeyLoads loads = granted(HostGrants.NONE, "script { extern env(\"" + MARKER + "\"); }\n");

        assertThat(loads.load().evaluator().accumulated(XiniScriptQueries.EXTERN_BINDINGS, loads.load().key(),
                Accumulator.DIAGNOSTICS)).extracting(found -> found.message().toPlainString())
                .containsExactly("capability `env(\"Qz7Kx9Vw\")` is not granted to this file");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("an argument of a call is a dependency of the body")
    @CsvSource(delimiter = '~', textBlock = """
            a: int = ${ host::f(self.b) }#b: int = ${ host::f(self.a) } ~ `a` -> `b` -> `a`
            a: int = ${ random::next_int(self.a) } ~ `a` -> `a`
            script { const C: int = D; const D: int = host::f(C); } ~ `C` -> `D` -> `C`
            script { const C: int = random::next_int(D); const D: int = C; } ~ `C` -> `D` -> `C`
            script { fn c() -> int = root.v; }#v: int = ${ host::f(host::f(c())) } ~ `v` -> `c()` -> `v`
            """)
    void argumentsAreDependencies(@NotNull final String text, @NotNull final String ring) {
        final List<String> problems = KeyLoads.script("script { extern random; extern fn f(x: int) -> int; }\n"
                + text.replace('#', '\n') + "\n").problems();

        // a constant that calls the host is refused as well; the ring is reported all the same
        assertThat(problems).filteredOn(line -> !line.startsWith("XINI2317 ")).singleElement().asString()
                .startsWith("XINI2505 " + ring.substring(0, 3) + " needs its own value: " + ring + " |");
        assertThat(problems).filteredOn(line -> line.startsWith("XINI2317 "))
                .hasSize(text.contains("const") ? 1 : 0);
    }
}
