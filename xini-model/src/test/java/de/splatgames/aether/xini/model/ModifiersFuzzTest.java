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

package de.splatgames.aether.xini.model;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes bounded modifier prefixes through complete model loading.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModifiersFuzzTest {

    /**
     * Modifier spellings and argument forms that exercise modifier recovery.
     */
    @NotNull
    private static final List<String> PREFIXES = List.of(
            "read-only", "volatile", "secret", "final", "open", "open(a.b)", "override",
            "deprecated(\"old\")", "deprecated", "required", "local", "secret raed-only");

    /**
     * Loads arbitrary bounded modifier input twice and requires deterministic diagnostics.
     *
     * @param data fuzzed prefix selector and value spelling
     */
    @FuzzTest
    void modifiersRemainTotalAndDeterministic(@NotNull final FuzzedDataProvider data) {
        final String prefix = PREFIXES.get(data.consumeInt(0, PREFIXES.size() - 1));
        final String value = data.consumeString(256).replace('\r', ' ').replace('\n', ' ');
        final String source = "#xini 1\n" + prefix + " key = " + value + '\n';
        final ModelLoads.Load first = ModelLoads.load("app.xini", source);
        final var diagnostics = first.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, first.key(), Accumulator.DIAGNOSTICS);

        final ModelLoads.Load second = ModelLoads.load("app.xini", source);
        assertThat(second.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, second.key(), Accumulator.DIAGNOSTICS)).isEqualTo(diagnostics);
    }
}
