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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.query.QueryListener;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.internal.key.KeyLoads;
import de.splatgames.aether.xini.script.name.UseSite;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests when the place for another import is looked for and where it is.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(60)
class UseSitesTest {

    /**
     * A file that exports a function.
     */
    private static final String LIBRARY = """
            #xini 1
            #module app.lib
            #scripts allow
            script { pub fn helper(x: int) -> int = x * 2; }
            """;

    /**
     * Counts how often the place is looked for.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Counter implements QueryListener {
        /**
         * Executions of the query.
         */
        @NotNull private final AtomicInteger count = new AtomicInteger();

        @Override
        public void executed(@NotNull final QueryFrame frame, final long nanos) {
            if (frame.query() == XiniScriptQueries.USE_SITE) {
                this.count.incrementAndGet();
            }
        }
    }

    /**
     * Loads a file that includes the library.
     *
     * @param body the text behind its header
     * @param counter the counter
     * @return the load
     */
    @NotNull
    private static KeyLoads load(@NotNull final String body, @NotNull final Counter counter) {
        return KeyLoads.of(ScriptLoads.files(Map.of("lib.xini", LIBRARY, "root.xini",
                "#xini 1\n#scripts allow\n#include 'lib.xini'\n" + body), "root.xini"), counter);
    }

    /**
     * Finds the place in a file of its own.
     *
     * @param text the text of the file
     * @return the place
     */
    @NotNull
    private static List<UseSite> site(@NotNull final String text) {
        final KeyLoads loads = KeyLoads.files("root.xini", text);
        return loads.load().evaluator().get(XiniScriptQueries.USE_SITE, loads.file("root.xini"));
    }

    /**
     * Checks the scripts of a load.
     *
     * @param loads the load
     * @return the reports
     */
    @NotNull
    private static List<Diagnostic> reports(@NotNull final KeyLoads loads) {
        return loads.load().evaluator().accumulated(XiniScriptQueries.SCRIPT_CHECK, loads.load().key(),
                Accumulator.DIAGNOSTICS);
    }

    @Test
    @DisplayName("a load without a missing import never looks for the place")
    void healthy() {
        final Counter counter = new Counter();

        assertThat(load("a = ${ app.lib::helper(1) }\n", counter).checked()).isEmpty();
        assertThat(counter.count).hasValue(0);
    }

    @Test
    @DisplayName("a mistake that no import repairs does not look for the place")
    void otherMistake() {
        final Counter counter = new Counter();

        assertThat(load("a = ${ nothing(1) }\n", counter).checked()).hasSize(1);
        assertThat(counter.count).hasValue(0);
    }

    @Test
    @DisplayName("a hundred missing imports look for the place once and carry equal changes")
    void once() {
        final Counter counter = new Counter();
        final StringBuilder body = new StringBuilder();
        for (int index = 0; index < 100; index++) {
            body.append('k').append(index).append(" = ${ helper(").append(index).append(") }\n");
        }
        final KeyLoads loads = load(body.toString(), counter);

        assertThat(loads.checked()).hasSize(100);
        assertThat(counter.count).hasValue(1);
        final List<Suggestion> first = loads.diagnostics("root.xini", "k0").stream().map(Diagnostic::suggestions)
                .flatMap(List::stream).toList();
        assertThat(first).hasSize(1);
        assertThat(loads.diagnostics("root.xini", "k99").stream().map(Diagnostic::suggestions).flatMap(List::stream)
                .toList()).isEqualTo(first);
    }

    @Test
    @DisplayName("an import of an unknown name suggests a public name of the file and never a private one")
    void suggestsPublicNames() {
        final KeyLoads loads = KeyLoads.of(ScriptLoads.files(Map.of(
                "lib.xini", "#xini 1\n#module app.lib\n#scripts allow\nscript { fn helped() -> int = 1; }\n",
                "root.xini", "#xini 1\n#scripts allow\n#include 'lib.xini'\nscript { use app.lib::helpr; }\n"),
                "root.xini"));

        assertThat(reports(loads)).singleElement().satisfies(one -> {
            assertThat(one.message().toPlainString()).isEqualTo("cannot resolve name `helpr` in module `app.lib`");
            assertThat(one.suggestions()).isEmpty();
        });
        assertThat(reports(load("script { use app.lib::helpr; }\n", new Counter()))).singleElement()
                .satisfies(one -> assertThat(one.suggestions()).flatExtracting(Suggestion::edits)
                        .extracting(TextEdit::replacement).containsExactly("helper"));
    }

    @Test
    @DisplayName("the place keeps the line ends and the indentation of the file")
    void lineEnds() {
        assertThat(site("\uFEFF#xini 1\r\n#scripts allow\r\nscript {\r\n\tfn f() -> int = 1;\r\n}\r\n"))
                .contains(new UseSite(33, "\r\n\t", ""));
        assertThat(site("#xini 1\r\n#scripts allow\r\na = 1\r\n"))
                .contains(new UseSite(23, "\r\n\r\nscript {\r\n    ", "\r\n}\r\n"));
    }

    @Test
    @DisplayName("a file without a script marker or with a mistake in its header has no place")
    void none() {
        assertThat(site("a = 1\n")).isEmpty();
        assertThat(site("#xini 1\n#scripts perhaps\na = 1\n")).isEmpty();
    }
}
