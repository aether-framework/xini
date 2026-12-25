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

package de.splatgames.aether.xini.internal.render;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDirectiveCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies where a place of a masked load is shown.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class HiddenPlacesTest {

    /**
     * Shows the place at the marker {@code ^}, which is not part of the text.
     *
     * @param marked text with {@code ^} at the place
     * @param shown the offset at which the place is shown
     */
    @ParameterizedTest(name = "{0}")
    @DisplayName("a place never stands behind anything that can be long")
    @CsvSource(delimiter = '@', ignoreLeadingAndTrailingWhitespace = false, value = {
            "key = \"hunter2\" ^x@6",
            "secret p: int = ${ \"hunter2\" ^}@16",
            "    \"hunter2\" ^x@4",
            "  ^@2",
            "a = \"\"\"\\n    hunter2 ^\\n@8",
            "a = \"\"\"\\n      ^x\\n@8",
            "a = one\\n    hunter2 = ^x@12",
            "  a = \"x\" ^@2",
            "#scripts ^allow@9",
            "\"a b\": bool = ^maybe@14",
            "secret \"k\" = \"hunter2\" ^x@13",
            "\"hunter2\" ^x@0",
    })
    void hidden(@NotNull final String marked, final int shown) {
        final String text = marked.translateEscapes();
        final int offset = text.indexOf('^');
        final SourceMap sources = SourceMap.create();
        final SourceText source = sources.addRoot(SourceText.of("a.xini", text.replace("^", ""))).text();

        assertThat(HiddenPlaces.hidden(source, offset)).isEqualTo(shown);
    }

    /**
     * Shows a label on a known literal of a line whose declaration is not recognised.
     *
     * @param line line with one literal in quotes
     */
    @ParameterizedTest(name = "{0}")
    @DisplayName("a span on a known literal ends where it starts, never in front of it")
    @CsvSource(delimiter = '@', ignoreLeadingAndTrailingWhitespace = false, value = {
            "  secret p = \"hunter2\"",
            "secret 1p = \"hunter2\"",
    })
    void spanOnAKnownLiteral(@NotNull final String line) {
        final SourceMap sources = SourceMap.create();
        final SourceId unit = sources.addRoot(SourceText.of("a.xini", "[a]\n" + line + "\n")).id();
        final int start = 4 + line.indexOf('"');
        final Span literal = Span.of(unit, start, 4 + line.length());
        final Diagnostic report = Diagnostic.error(literal, "here").toBuilder()
                .code(XiniDirectiveCodes.MISPLACED_DIRECTIVE).build();

        final Diagnostic shown = new HiddenPlaces(sources, Map.of(unit, List.of(literal))).of(report);

        assertThat(shown.labels().getFirst().span()).isEqualTo(Span.of(unit, start, start));
    }
}
