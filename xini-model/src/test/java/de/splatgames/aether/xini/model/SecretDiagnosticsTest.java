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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that model diagnostics never disclose or point into secret values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SecretDiagnosticsTest {

    @Test
    @DisplayName("secret model diagnostics neither contain the value marker nor label its range")
    void masksMessagesAndKeepsLabelsOutsideTheValue() {
        final String marker = "secret-marker-4d9c";
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\nsecret k = [" + marker + "]\n");
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                new FileKey(load.key(), load.key().root()));
        final List<Diagnostic> diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).isNotEmpty();
        assertThat(entries.maskedRanges()).singleElement().satisfies(range -> {
            for (final Diagnostic diagnostic : diagnostics) {
                assertThat(diagnostic.message().toPlainString()).doesNotContain(marker);
                assertThat(diagnostic.notes()).allSatisfy(note ->
                        assertThat(note.message().toPlainString()).doesNotContain(marker));
                assertThat(diagnostic.labels()).allSatisfy(label -> {
                    if (label.message() != null) {
                        assertThat(label.message().toPlainString()).doesNotContain(marker);
                    }
                    assertOutside(range, label.span());
                });
            }
        });
    }

    /**
     * Asserts that one label does not intersect a masked source range.
     *
     * @param range masked value range
     * @param label diagnostic label span
     */
    private static void assertOutside(@NotNull final Span range, @NotNull final Span label) {
        assertThat(label.range().end() <= range.start() || label.range().start() >= range.end()).isTrue();
    }
}
