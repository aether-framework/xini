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

package de.splatgames.aether.xini.script.internal.key;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.query.QueryListener;
import de.splatgames.aether.xini.script.EffectSet;
import de.splatgames.aether.xini.script.ItemRef;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the one query that a loader reads all script diagnostics from.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ScriptCheckTest {

    /**
     * Scripts with one error each of several kinds.
     */
    private static final String BROKEN = """
            secret pw = "x"
            v: int = ${ "a" }
            w = ${ self.pw }
            fn f() -> int = self.nope
            check ok = 1
            mut fn m() { self.pw = 1; }
            final fn g() -> int = 1
            script { const C: int = root.pw; fn h() -> int = "b"; struct S { x: int } impl S { fn i() -> int = "c"; } }
            """;

    @Test
    @DisplayName("every kind of script reports through the one query, in a fixed order")
    void collectsEverything() {
        final KeyLoads loads = KeyLoads.script(BROKEN);

        assertThat(loads.checked()).extracting(line -> line.substring(0, 8)).containsExactlyInAnyOrder(
                "XINI2301", "XINI2506", "XINI2501", "XINI2318", "XINI2606", "XINI2808", "XINI2317", "XINI2301",
                "XINI2301", "XINI2610");
        assertThat(loads.checked()).isEqualTo(KeyLoads.script(BROKEN).checked());
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a file that runs no script contributes no script diagnostic")
    @ValueSource(strings = {"deny", "text"})
    void silentModes(@NotNull final String mode) {
        final KeyLoads loads = KeyLoads.files("root.xini", "#xini 1\n#scripts " + mode + "\n" + BROKEN);

        assertThat(loads.checked()).filteredOn(line -> !line.startsWith("XINI1")).isEmpty();
        assertThat(loads.effects().of(loads.definition("root.xini", "w"))).isEqualTo(EffectSet.NONE);
    }

    @Test
    @DisplayName("a symbol reference never becomes a script")
    void symbols() {
        final KeyLoads loads = KeyLoads.files("root.xini", "#xini 1\n#define A 1\n#scripts allow\n"
                + "secret pw = \"x\"\nk = ${A}\n");

        assertThat(loads.checked()).isEmpty();
        assertThat(loads.load().evaluator().get(KeyQueries.EFFECT_NODES, loads.load().key()).nodes()).isEmpty();
    }

    @Test
    @DisplayName("a second demand runs nothing, and two evaluators give equal diagnostics in equal order")
    void stable() {
        final List<String> ran = new ArrayList<>();
        final ScriptLoads.Load source = KeyLoads.script(BROKEN).load();
        final QueryEvaluator evaluator = evaluator(source, ran);

        assertThat(evaluator.get(XiniScriptQueries.SCRIPT_CHECK, source.key())).isTrue();
        final List<Diagnostic> first = evaluator.accumulated(XiniScriptQueries.SCRIPT_CHECK, source.key(),
                Accumulator.DIAGNOSTICS);
        ran.clear();
        assertThat(evaluator.get(XiniScriptQueries.SCRIPT_CHECK, source.key())).isTrue();
        assertThat(ran).isEmpty();
        assertThat(first).hasSizeGreaterThan(5);
        assertThat(evaluator(source, new ArrayList<>()).accumulated(XiniScriptQueries.SCRIPT_CHECK, source.key(),
                Accumulator.DIAGNOSTICS)).isEqualTo(first);
    }

    /**
     * Builds an evaluator of a load that records the executed queries.
     *
     * @param source the load
     * @param ran receives the names of the executed queries
     * @return the evaluator
     */
    @NotNull
    private static QueryEvaluator evaluator(@NotNull final ScriptLoads.Load source, @NotNull final List<String> ran) {
        return QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, source.key(), Objects.requireNonNull(
                        source.evaluator().inputOrNull(XiniModelQueries.LOAD_OPTIONS, source.key()), "options"))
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
    }

    @Test
    @DisplayName("null is refused and an unknown script has no effect")
    void contracts() {
        final KeyLoads loads = KeyLoads.script("v = ${ 1 }\n");

        assertThatNullPointerException().isThrownBy(() -> loads.effects().of((KeyDefinition) null));
        assertThatNullPointerException().isThrownBy(() -> loads.effects().of((ItemRef) null));
        assertThatNullPointerException().isThrownBy(() -> loads.effects().declaresSecret(null));
        assertThat(loads.effects().of(loads.definition("root.xini", "x.y"))).isEqualTo(EffectSet.NONE);
        assertThat(loads.effects().of(new ItemRef(loads.file("root.xini"), "S", "m"))).isEqualTo(EffectSet.NONE);
    }
}
