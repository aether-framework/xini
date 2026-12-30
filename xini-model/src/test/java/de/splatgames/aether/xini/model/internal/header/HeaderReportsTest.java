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

package de.splatgames.aether.xini.model.internal.header;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the change that the warning about scripts that will not run offers.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class HeaderReportsTest {

    @ParameterizedTest
    @DisplayName("the request is offered below the marker and is never certain")
    @ValueSource(strings = {
            "#xini 1|\nx = ${ 1 }\n",
            "#xini 1|\r\nx = ${ 1 }\r\n",
            "\uFEFF#xini 1|\r\nx = ${ 1 }\r\n",
            "#!/usr/bin/xini\n#xini 1|\n#module a\nx = ${ 1 }\n",
            "#xini 1|\n#if false\n#module a\n#endif\nx = ${ 1 }\n"})
    void offered(@NotNull final String marked) {
        final String source = marked.replace("|", "");
        final String terminator = source.contains("\r\n") ? "\r\n" : "\n";

        final List<Suggestion> changes = warning(source, ScriptMode.ALLOW).suggestions();

        assertThat(changes).extracting(Suggestion::applicability).containsExactly(Applicability.MAYBE_INCORRECT);
        final TextEdit edit = changes.getFirst().edits().getFirst();
        assertThat(edit.replacement()).isEqualTo(terminator + "#scripts allow");
        assertThat(edit.span().range().length()).isZero();
        assertThat(edit.span().range().start()).isEqualTo(marked.replace("\uFEFF", "").indexOf('|'));
    }

    @ParameterizedTest
    @DisplayName("a header that says something about scripts, has a mistake or has no marker gets no change")
    @ValueSource(strings = {
            "#xini 1\n#scripts deny\nx = ${ 1 }\n",
            "#xini 1\n#scripts text\nx = ${ 1 }\n",
            "#xini 1\n#scripts maybe\nx = ${ 1 }\n",
            "#xini 1\n#scripts\nx = ${ 1 }\n",
            "#xini 1\n#if true\n#scripts allow\n#endif\nx = ${ 1 }\n",
            "x = ${ 1 }\n"})
    void refused(@NotNull final String source) {
        assertThat(warning(source, ScriptMode.ALLOW).suggestions()).isEmpty();
    }

    @Test
    @DisplayName("a decision of the host is no change of the file")
    void hostDecides() {
        assertThat(warning("#xini 1\n#scripts allow\nx = ${ 1 }\n", ScriptMode.DENY).suggestions()).isEmpty();
        assertThat(warning("#xini 1\n#scripts allow\nx = ${ 1 }\n", ScriptMode.TEXT).suggestions()).isEmpty();
    }

    /**
     * Loads a file whose scripts do not run.
     *
     * @param source the text of the file
     * @param grant what the host grants
     * @return the warning about them
     */
    @NotNull
    private static Diagnostic warning(@NotNull final String source, @NotNull final ScriptMode grant) {
        final ModelLoads.Load load = ModelLoads.load("app.xini", source,
                options -> options.withScriptCeiling(ScriptCeiling.of(grant)));
        return load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS).stream()
                .filter(diagnostic -> diagnostic.code().id().equals("XINI2015")).findFirst().orElseThrow();
    }
}
