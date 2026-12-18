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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.read.XiniRender;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the copy of a diagnostic from a branch not taken never discloses secret text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class InactiveSecretTest {

    private static final String MARKER = "MARKERq7";

    @Test
    @DisplayName("A malformed secret entry in an inactive branch is masked in every view.")
    void malformedSecretEntryInInactiveBranch() {
        assertMasked("#xini 1\n#if false\nsecret password " + MARKER + "\n#endif\n");
    }

    @Test
    @DisplayName("A malformed key under a secret section header in an inactive branch is masked.")
    void malformedKeyUnderSecretSection() {
        assertMasked("#xini 1\n#if false\nsecret [s]\nbroken " + MARKER + "\n#endif\n");
    }

    @Test
    @DisplayName("Nested inactive branches are masked.")
    void nestedInactiveBranches() {
        assertMasked("#xini 1\n#if true\n#if false\nsecret password " + MARKER + "\n#endif\n#endif\n");
        assertMasked("#xini 1\n#if false\n#if true\nsecret password " + MARKER + "\n#endif\n#endif\n");
    }

    @Test
    @DisplayName("A duplicate of a malformed secret entry in an inactive branch is masked.")
    void duplicateInInactiveBranch() {
        assertMasked("#xini 1\n#if false\nsecret " + MARKER + "\nsecret " + MARKER + "\n#endif\n");
    }

    @Test
    @DisplayName("The same malformed entry without a secret keeps its quoted text (positive control).")
    void nonSecretKeepsQuotedText() {
        final XiniLoadResult result = Xini.tryParse("#xini 1\n#if false\nplain " + MARKER + "\n#endif\n");

        assertThat(result.codes()).contains("XINI1716");
        assertThat(result.render()).contains(MARKER);
    }

    private static void assertMasked(@NotNull final String text) {
        final XiniLoadResult result = Xini.tryParse(text);
        assertThat(result.codes()).contains("XINI1716");
        final List<String> views = new ArrayList<>();
        views.add(result.render());
        views.add(result.render(XiniRender.terminal()));
        views.add(result.toString());
        for (final XiniDiagnostic diagnostic : result.diagnostics()) {
            views.add(diagnostic.message());
            views.add(diagnostic.render());
            views.add(diagnostic.toString());
        }
        if (!result.hasErrors()) {
            final XiniConfig config = result.config();
            views.add(config.toString());
            views.add(config.snapshot().renderWarnings());
            views.add(config.snapshot().toString());
            for (final XiniDiagnostic warning : config.snapshot().warnings()) {
                views.add(warning.message());
                views.add(warning.render());
                views.add(warning.toString());
            }
        } else {
            final XiniLoadException exception = org.junit.jupiter.api.Assertions.assertThrows(
                    XiniLoadException.class, result::configOrThrow);
            views.add(exception.getMessage());
            views.add(exception.render());
            views.add(exception.toString());
        }
        for (final String view : views) {
            assertThat(view).doesNotContain(MARKER);
        }
    }
}
