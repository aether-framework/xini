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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the inclusive lexer mode-stack depth bound.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MaxModeDepthLimitTest {

    @Test
    @DisplayName("three mode levels complete while two retain the genuine open-list diagnostic")
    void compositeModeBoundaryIsInclusive() {
        final String input = "x = [[[1]]]\n";
        final XiniParse complete = parse(input, 3);
        final XiniParse limited = parse(input, 2);

        assertThat(complete.diagnostics()).isEmpty();
        assertThat(complete.tree().text()).isEqualTo(input);
        assertThat(ParserSupport.codes(limited)).containsExactly("XINI0040@4..5", "XINI1010@4..5");
        assertLimit(limited.diagnostics().get(0), 2, 4, 5);
        assertThat(limited.status()).isEqualTo(InputStatus.INVALID);
        assertThat(limited.tree().text()).isEqualTo(input);
    }

    @Test
    @DisplayName("two base mode levels complete while one reports at the input start")
    void baseModeBoundaryIsInclusive() {
        final String input = "a = 1\n";
        final XiniParse complete = parse(input, 2);
        final XiniParse limited = parse(input, 1);

        assertThat(complete.diagnostics()).isEmpty();
        assertThat(complete.tree().text()).isEqualTo(input);
        assertThat(ParserSupport.codes(limited)).containsExactly("XINI0040@0..0", "XINI0031@4..5");
        assertLimit(limited.diagnostics().get(0), 1, 0, 0);
        assertThat(limited.status()).isEqualTo(InputStatus.INVALID);
        assertThat(limited.tree().text()).isEqualTo(input);
    }

    /**
     * Parses one XINI input under an explicit lexer mode-depth bound.
     *
     * @param input complete input text
     * @param maximum inclusive mode-stack depth
     * @return completed parse
     */
    @NotNull
    private static XiniParse parse(@NotNull final String input, final int maximum) {
        final XiniParseOptions options = XiniParseOptions.defaults()
                .withLimits(SyntaxLimits.defaults().withMaxModeDepth(maximum));
        return XiniLanguage.xini(options).parse(SourceUnit.standalone(SourceText.of("p.ini", input)));
    }

    /**
     * Checks one exact rewritten mode-depth diagnostic.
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
                .isEqualTo("`p.ini` exceeds the limit of " + maximum + " nested lexer modes");
        assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                .containsExactly("framework code: AN0107",
                        "raise the limit with `SyntaxLimits.withMaxModeDepth(int)` or split the file");
    }
}
