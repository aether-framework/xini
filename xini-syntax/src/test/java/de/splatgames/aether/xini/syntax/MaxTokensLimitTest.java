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

import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the inclusive frontend token bound and truncation-specific recovery.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MaxTokensLimitTest {

    @Test
    @DisplayName("six INI tokens complete while five report the public limit")
    void iniTokenBoundaryIsInclusive() {
        final String input = "a = 1\n";
        final XiniParse complete = parseIni(input, 6);
        final XiniParse limited = parseIni(input, 5);

        assertThat(complete.diagnostics()).isEmpty();
        assertThat(complete.tree().text()).isEqualTo(input);
        assertLimit(limited, 5, 5, 6, "SyntaxLimits.withMaxTokens(int)", "AN0106");
    }

    @Test
    @DisplayName("a marked XINI file completes at its measured token count")
    void xiniTokenBoundaryIsInclusive() {
        final String input = "#xini 1\nk = [1, 2]\n";
        final XiniParse complete = parseXini(input, 15, ScriptStructure.OPAQUE);
        final XiniParse limited = parseXini(input, 14, ScriptStructure.OPAQUE);

        assertThat(complete.diagnostics()).isEmpty();
        assertThat(complete.tree().text()).isEqualTo(input);
        assertLimit(limited, 14, 18, 19, "SyntaxLimits.withMaxTokens(int)", "AN0106");
    }

    @Test
    @DisplayName("a token cut inside a list reports no synthetic unclosed list")
    void truncatedListReportsOnlyLimit() {
        final String input = "k = [1, 2, 3, 4, 5, 6]\n";
        final XiniParse parse = parseXini(input, 7, ScriptStructure.OPAQUE);

        assertLimit(parse, 7, 7, 23, "SyntaxLimits.withMaxTokens(int)", "AN0106");
        assertThat(ParserSupport.codes(parse)).doesNotContain("XINI1010@4..5");
    }

    @Test
    @DisplayName("a token cut inside a map reports no synthetic unclosed map")
    void truncatedMapReportsOnlyLimit() {
        final String input = "x = { a = 1, b = 2 }\n";
        final XiniParse parse = parseXini(input, 7, ScriptStructure.OPAQUE);

        assertLimit(parse, 7, 7, 21, "SyntaxLimits.withMaxTokens(int)", "AN0106");
        assertThat(ParserSupport.codes(parse)).doesNotContain("XINI1010@4..5");
    }

    @Test
    @DisplayName("a token cut inside a structured script region reports no synthetic unclosed region")
    void truncatedScriptRegionReportsOnlyLimit() {
        final String input = "x = ${ a + b }\n";
        final XiniParse parse = parseXini(input, 7, ScriptStructure.STRUCTURED);

        assertLimit(parse, 7, 8, 15, "SyntaxLimits.withMaxTokens(int)", "AN0106");
        assertThat(ParserSupport.codes(parse)).doesNotContain("XINI2001@4..6");
    }

    @Test
    @DisplayName("a token cut inside any conditional prefix reports no synthetic unclosed group")
    void truncatedConditionalGroupReportsOnlyLimit() {
        final String input = "#if a\nx = 1\n#endif\n";
        for (int maximum = 4; maximum <= 11; maximum++) {
            final XiniParse parse = parseXini(input, maximum, ScriptStructure.OPAQUE);

            assertThat(parse.diagnostics()).as("maxTokens %s", maximum).singleElement()
                    .satisfies(diagnostic -> {
                        assertThat(diagnostic.code().id()).isEqualTo("XINI0040");
                        assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                                .contains("framework code: AN0106");
                    });
            assertThat(parse.status()).isEqualTo(InputStatus.INVALID);
            assertThat(parse.tree().text()).isEqualTo(input);
            assertThat(ParserSupport.codes(parse)).noneMatch(code -> code.startsWith("XINI1712@"));
        }
    }

    @Test
    @DisplayName("a token cut after a section opener reports no synthetic unclosed header")
    void truncatedSectionHeaderReportsOnlyLimit() {
        final String input = "[sec]\nk = \"abc\"\n";
        final XiniParse oneToken = parseXini(input, 1, ScriptStructure.OPAQUE);
        final XiniParse twoTokens = parseXini(input, 2, ScriptStructure.OPAQUE);

        assertThat(ParserSupport.codes(oneToken)).containsExactly("XINI0040@1..16");
        assertThat(oneToken.tree().text()).isEqualTo(input);
        assertLimit(twoTokens, 2, 4, 16, "SyntaxLimits.withMaxTokens(int)", "AN0106");
    }

    @Test
    @DisplayName("a token cut in a condition reports no synthetic condition error")
    void truncatedConditionReportsOnlyLimit() {
        final String input = "#if (a || b)\nx = 1\n#endif\n";
        for (int maximum = 3; maximum <= 6; maximum++) {
            final XiniParse parse = parseXini(input, maximum, ScriptStructure.OPAQUE);

            assertThat(parse.diagnostics()).as("maxTokens %s: %s", maximum, ParserSupport.codes(parse)).singleElement()
                    .satisfies(diagnostic -> assertThat(diagnostic.code().id()).isEqualTo("XINI0040"));
            assertThat(parse.tree().text()).isEqualTo(input);
        }
    }

    @Test
    @DisplayName("a token cut in a script form reports no synthetic script error")
    void truncatedScriptFormReportsOnlyLimit() {
        final String input = "fn f() { 1 }\n";
        final XiniParse parse = parseXini(input, 4, ScriptStructure.STRUCTURED);

        assertLimit(parse, 4, 5, 13, "SyntaxLimits.withMaxTokens(int)", "AN0106");
    }

    @Test
    @DisplayName("a collection error before a later token cut remains visible")
    void collectionErrorBeforeTruncationRemainsVisible() {
        final String input = "x = [1 2]\ny = 1\nz = 2\nw = 3\nv = 4\n";
        final XiniParse parse = parseXini(input, 20, ScriptStructure.OPAQUE);

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI1010@7..8", "XINI0040@20..34");
        assertThat(parse.tree().text()).isEqualTo(input);
    }

    @Test
    @DisplayName("an unclosed collection without truncation keeps its syntax diagnostic")
    void ordinaryOpenCollectionStillReports() {
        final String input = "x = [1, 2";
        final XiniParse parse = XiniLanguage.xini().parse(
                SourceUnit.standalone(SourceText.of("p.ini", input)));

        assertThat(ParserSupport.codes(parse)).containsExactly("XINI1010@4..5");
        assertThat(parse.status()).isEqualTo(InputStatus.INCOMPLETE);
        assertThat(parse.tree().text()).isEqualTo(input);
    }

    /**
     * Parses INI-1 input under one token bound.
     *
     * @param input complete input text
     * @param maximum maximum number of non-EOF tokens
     * @return completed parse
     */
    @NotNull
    private static XiniParse parseIni(@NotNull final String input, final int maximum) {
        final XiniParseOptions options = XiniParseOptions.defaults()
                .withLimits(SyntaxLimits.defaults().withMaxTokens(maximum));
        return XiniLanguage.ini(options).parse(SourceUnit.standalone(SourceText.of("p.ini", input)));
    }

    /**
     * Parses XINI input under one token bound and script policy.
     *
     * @param input complete input text
     * @param maximum maximum number of non-EOF tokens
     * @param scripts requested script structure
     * @return completed parse
     */
    @NotNull
    private static XiniParse parseXini(@NotNull final String input,
                                       final int maximum,
                                       @NotNull final ScriptStructure scripts) {
        final XiniParseOptions options = XiniParseOptions.defaults()
                .withScriptStructure(scripts)
                .withLimits(SyntaxLimits.defaults().withMaxTokens(maximum));
        return XiniLanguage.xini(options).parse(SourceUnit.standalone(SourceText.of("p.ini", input)));
    }

    /**
     * Checks one exact rewritten token-limit diagnostic.
     *
     * @param parse completed limited parse
     * @param maximum configured limit
     * @param start expected primary start
     * @param end expected primary end
     * @param method expected limit-method spelling
     * @param framework expected framework code
     */
    private static void assertLimit(@NotNull final XiniParse parse,
                                    final int maximum,
                                    final int start,
                                    final int end,
                                    @NotNull final String method,
                                    @NotNull final String framework) {
        assertThat(parse.diagnostics()).as("%s", ParserSupport.codes(parse)).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code().id()).isEqualTo("XINI0040");
            assertThat(diagnostic.anchorSpan().start()).isEqualTo(start);
            assertThat(diagnostic.anchorSpan().end()).isEqualTo(end);
            assertThat(diagnostic.message().toPlainString())
                    .isEqualTo("`p.ini` exceeds the limit of " + maximum + " tokens");
            assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                    .containsExactly("framework code: " + framework,
                            "raise the limit with `" + method + "` or split the file");
        });
        assertThat(parse.status()).isEqualTo(InputStatus.INVALID);
        assertThat(parse.tree().text()).isEqualTo(parse.unit().text().asString());
    }
}
