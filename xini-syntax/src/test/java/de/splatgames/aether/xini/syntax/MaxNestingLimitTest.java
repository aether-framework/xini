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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the inclusive parser nesting bound across configuration, type and script forms.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MaxNestingLimitTest {

    @Test
    @DisplayName("three collection levels complete while two recover before the following entry")
    void collectionBoundaryIsInclusive() {
        final String input = "x = [[[1]]]\ny = 2\n";
        final XiniParse complete = parse(input, 3, ScriptStructure.OPAQUE);
        final XiniParse limited = parse(input, 2, ScriptStructure.OPAQUE);

        assertThat(complete.diagnostics()).isEmpty();
        assertThat(complete.tree().text()).isEqualTo(input);
        assertThat(ParserSupport.codes(limited)).containsExactly("XINI0040@6..9");
        assertLimit(limited.diagnostics().get(0), 2, 6, 9);
        assertThat(SyntaxDump.indented(limited.tree().root())).contains("KEY_TEXT@12..13 \"y\"");
        assertThat(limited.status()).isEqualTo(InputStatus.INVALID);
        assertThat(limited.tree().text()).isEqualTo(input);
    }

    @Test
    @DisplayName("three type levels complete while two report the skipped nested type")
    void typeBoundaryIsInclusive() {
        final String input = "x: map<string, list<int>> = {}";
        final XiniParse complete = parse(input, 3, ScriptStructure.OPAQUE);
        final XiniParse limited = parse(input, 2, ScriptStructure.OPAQUE);

        assertThat(complete.diagnostics()).isEmpty();
        assertThat(complete.tree().text()).isEqualTo(input);
        assertThat(ParserSupport.codes(limited)).containsExactly("XINI0040@20..23");
        assertLimit(limited.diagnostics().get(0), 2, 20, 23);
        assertThat(limited.status()).isEqualTo(InputStatus.INVALID);
        assertThat(limited.tree().text()).isEqualTo(input);
    }

    @Test
    @DisplayName("script expression depth remains a XINI script limit rather than a framework limit")
    void scriptDepthKeepsItsOwnedCode() {
        final String input = "x = ${ ((1)) }";
        final XiniParse complete = parse(input, 3, ScriptStructure.STRUCTURED);
        final XiniParse limited = parse(input, 2, ScriptStructure.STRUCTURED);

        assertThat(complete.diagnostics()).isEmpty();
        assertThat(complete.tree().text()).isEqualTo(input);
        assertThat(ParserSupport.codes(limited)).containsExactly("XINI2118@8..9");
        assertThat(ParserSupport.codes(limited)).noneMatch(code -> code.startsWith("XINI0040@"));
        assertThat(limited.status()).isEqualTo(InputStatus.INVALID);
        assertThat(limited.tree().text()).isEqualTo(input);
    }

    /**
     * Parses one XINI input under an explicit parser-nesting bound.
     *
     * @param input complete input text
     * @param maximum inclusive parser nesting depth
     * @param scripts requested script structure
     * @return completed parse
     */
    @NotNull
    private static XiniParse parse(@NotNull final String input,
                                   final int maximum,
                                   @NotNull final ScriptStructure scripts) {
        final XiniParseOptions options = XiniParseOptions.defaults()
                .withScriptStructure(scripts)
                .withLimits(SyntaxLimits.defaults().withMaxNesting(maximum));
        return XiniLanguage.xini(options).parse(SourceUnit.standalone(SourceText.of("p.ini", input)));
    }

    /**
     * Checks one exact rewritten parser-nesting diagnostic.
     *
     * @param diagnostic rewritten limit diagnostic
     * @param maximum configured bound
     * @param start expected anchor start
     * @param end expected anchor end
     */
    private static void assertLimit(@NotNull final Diagnostic diagnostic,
                                    final int maximum,
                                    final int start,
                                    final int end) {
        assertThat(diagnostic.code().id()).isEqualTo("XINI0040");
        assertThat(diagnostic.anchorSpan().start()).isEqualTo(start);
        assertThat(diagnostic.anchorSpan().end()).isEqualTo(end);
        assertThat(diagnostic.message().toPlainString())
                .isEqualTo("`p.ini` exceeds the limit of " + maximum + " nested brackets");
        assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                .containsExactly("framework code: AN0202",
                        "raise the limit with `SyntaxLimits.withMaxNesting(int)` or split the file");
    }
}
