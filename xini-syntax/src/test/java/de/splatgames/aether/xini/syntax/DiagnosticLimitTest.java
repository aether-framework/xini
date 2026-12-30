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

package de.splatgames.aether.xini.syntax;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests that one parse keeps a bounded number of diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(60)
final class DiagnosticLimitTest {

    /**
     * Verifies that errors and warnings beyond the limit are left out and that one report of each says so.
     */
    @Test
    @DisplayName("a parse keeps 100,000 errors and 100,000 warnings and says that more were left out")
    void boundsDiagnostics() {
        assertThat(ids("#xini 1\n" + "=\n".repeat(150_000)))
                .hasSize(100_001).contains("AN1101");
        assertThat(ids("#xini 1.1\n" + "#experimental x\n".repeat(150_000)))
                .hasSize(100_001).contains("AN1102");
    }

    /**
     * Verifies that the reports about the left out ones stand behind the kept ones, so that the order of the places
     * holds when one limit is passed long before the other severity ends.
     */
    @Test
    @DisplayName("a bounded list with both severities stays in the order of its places")
    void boundedListStaysSorted() {
        final String text = "#xini 1.1\n" + "#experimental x\n".repeat(120_000) + "=\n".repeat(120_000);

        final List<Integer> places = XiniLanguage.xini()
                .parse(SourceUnit.standalone(SourceText.of("a.xini", text))).diagnostics().stream()
                .map(diagnostic -> diagnostic.anchorSpan().start()).toList();

        assertThat(places).hasSizeGreaterThan(200_000).isSorted();
    }

    /**
     * Returns the codes of one parse.
     *
     * @param text complete text
     * @return the code ids
     */
    @NotNull
    private static List<String> ids(@NotNull final String text) {
        return XiniLanguage.xini().parse(SourceUnit.standalone(SourceText.of("a.xini", text))).diagnostics().stream()
                .map(diagnostic -> diagnostic.code().id()).toList();
    }
}
