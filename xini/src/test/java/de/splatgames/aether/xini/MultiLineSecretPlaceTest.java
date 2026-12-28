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

import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.host.XiniHost;
import de.splatgames.aether.xini.load.XiniLoadResult;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests that a secret over several lines adds nothing to what the numbers of later lines already tell.
 *
 * <p>The rendering of a report on the secret names the line and column where its value begins, rows behind it carry
 * the numbers of the file, and no reported end reaches into it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class MultiLineSecretPlaceTest {

    /**
     * A file with a map secret over four lines, followed by a section that repeats its name.
     */
    private static final String MAP = "#xini 1\nsecret db = {\n  z = 1,\n  y = 2\n}\n[db]\nk = 1\n";

    @Test
    @DisplayName("a type error on a text block secret names its first line and value column, also in its end")
    void typeErrorNamesTheFirstLine() {
        final XiniConfig config = Xini.parse("#xini 1\nsecret port = \"\"\"\n  L1\n  L2\n  L3\n  \"\"\"\n");

        final XiniTypeException mismatch = assertThrows(XiniTypeException.class, () -> config.getInt("port"));
        final XiniDiagnostic diagnostic = mismatch.diagnostics().getFirst();

        assertAll(
                () -> assertThat(mismatch.render()).contains(":2:15").doesNotContain(":6:")
                        .contains("2 | secret port = ***").doesNotContain("L1"),
                () -> assertThat(diagnostic.line()).isEqualTo(2),
                () -> assertThat(diagnostic.column()).isEqualTo(15),
                () -> assertThat(diagnostic.endLine()).isEqualTo(2),
                () -> assertThat(diagnostic.endColumn()).isEqualTo(15),
                () -> assertThat(diagnostic.sourceLine()).isEqualTo("secret port = ***"));
    }

    @Test
    @DisplayName("a report behind a map secret shows the real line number in the header and in the gutter")
    void laterRowKeepsItsNumber() {
        final XiniLoadResult result = Xini.tryParse(MAP);
        final XiniDiagnostic section = section(result);

        assertAll(
                () -> assertThat(section.line()).isEqualTo(6),
                () -> assertThat(section.sourceLine()).isEqualTo("[db]"),
                () -> assertThat(result.render()).contains(":6:2").contains("6 | [db]").doesNotContain("3 | [db]")
                        .contains("secret db = ***").doesNotContain("z = 1"));
    }

    @Test
    @DisplayName("a host renderer that ignores presumed lines prints the real line numbers as well")
    void physicalLinesAreRealLines() {
        final XiniLoadResult result = Xini.tryParse(MAP);

        final String rendered = XiniHost.render(result.diagnostics(),
                HumanRenderer.builder().presumedLocations(false).build());

        assertThat(rendered).contains(":6:2").contains("6 | [db]").doesNotContain(":3:2").doesNotContain("z = 1");
    }

    @Test
    @DisplayName("carriage returns alone inside a secret count as line breaks, so later rows keep their numbers")
    void carriageReturnsCountAsLines() {
        final XiniLoadResult result = Xini.tryParse(MAP.replace("\n", "\r"));
        final XiniDiagnostic section = section(result);

        assertAll(
                () -> assertThat(section.line()).isEqualTo(6),
                () -> assertThat(result.render()).contains(":6:2").contains("6 | [db]").doesNotContain("3 | [db]")
                        .doesNotContain("z = 1"));
    }

    /**
     * Returns the warning about the section that repeats the secret's name.
     *
     * @param result result of the map file
     * @return the warning on the section header
     */
    @NotNull
    private static XiniDiagnostic section(@NotNull final XiniLoadResult result) {
        return result.diagnostics().stream().filter(diagnostic -> "XINI1306".equals(diagnostic.code()))
                .findFirst().orElseThrow();
    }
}
