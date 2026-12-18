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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.type.HostGrants;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies that a script load pins the platform, passes the grants and collects both checks' diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptLoadTest {

    @Test
    @DisplayName("every load pins the platform built-ins, the neutral host included")
    void platformIsPinned() {
        for (final ScriptLoad load : List.of(ScriptLoad.single("a = 1\n"),
                ScriptLoad.of(Map.of("r.xini", "a = 1\n".getBytes(StandardCharsets.UTF_8)), "r.xini",
                        XiniProfile.INI_1, CaseHost.NONE))) {
            final XiniSymbols symbols = Objects.requireNonNull(
                    load.evaluator().inputOrNull(XiniModelQueries.LOAD_OPTIONS, load.key()), "options").symbols();

            assertThat(symbols.find("os.name")).isEqualTo(SymbolValue.ofString("Linux"));
            assertThat(symbols.find("java.version")).isEqualTo(SymbolValue.ofLong(25));
        }
    }

    @Test
    @DisplayName("the host grants of the case reach the script queries")
    void grantsReachTheEvaluator() {
        final CaseHost host = CaseHost.parse(de.splatgames.aether.nodes.json.Json.parse(
                "{\"clock\": true, \"variables\": [\"HOME\"]}"), "fixture");
        final ScriptLoad load = ScriptLoad.of(Map.of("r.xini", "a = 1\n".getBytes(StandardCharsets.UTF_8)),
                "r.xini", XiniProfile.INI_1, host);

        final ScriptLoad single = ScriptLoad.single("a = 1\n");

        assertThat(load.evaluator().inputOrNull(XiniScriptQueries.HOST_GRANTS, load.key()))
                .isEqualTo(HostGrants.NONE.withClock().withVariables(List.of("HOME")));
        assertThat(single.evaluator().inputOrNull(XiniScriptQueries.HOST_GRANTS, single.key()))
                .isEqualTo(HostGrants.NONE);
    }

    @Test
    @DisplayName("diagnostics hold the model check first and the script check after it")
    void diagnosticsOfBothChecks() {
        final List<Diagnostic> diagnostics = ScriptLoad.single("""
                #xini 1
                #scripts allow
                n: int = word
                a: int = ${ "text" }
                """).diagnostics();

        assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI1102", "XINI2301");
    }

    @Test
    @DisplayName("a diagnostic both checks accumulate is listed once")
    void sharedDiagnosticsOnce() {
        assertThat(ScriptLoad.single("").diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI0005");
    }

    @Test
    @DisplayName("a root outside the files is rejected")
    void rootMustBeAFile() {
        assertThatThrownBy(() -> ScriptLoad.of(Map.of("a.xini", new byte[0]), "b.xini", XiniProfile.INI_1,
                CaseHost.NONE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the root file 'b.xini' is not part of the load");
    }
}
