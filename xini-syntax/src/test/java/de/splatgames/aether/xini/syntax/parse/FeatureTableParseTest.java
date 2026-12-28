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
package de.splatgames.aether.xini.syntax.parse;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.TriviaPolicy;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDirectiveCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import de.splatgames.aether.xini.syntax.lifecycle.FeatureTable;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the checks of a {@code #feature} line against a table with entries, which the shipped, empty table never
 * reaches.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(30)
final class FeatureTableParseTest {

    /**
     * Verifies that the parser hands the line, the table and the version of the marker to the checks.
     *
     * @param marker first line of the file
     * @param line the feature line
     * @param code the expected code, empty for a silent line
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "#xini 1|#feature preview test.unknown for 9.9|XINI0223",
            "#xini 1|#feature experimental test.preview for 9.8|XINI0224",
            "#xini 1|#feature experimental test.preview for 9.9|XINI0225",
            "#xini 1|#feature preview test.withdrawn for 9.9|XINI0226",
            "#xini 1|#feature preview test.stable for 9.9|XINI0227",
            "#xini 1|#feature preview test.removed for 9.9|XINI0227",
            "#xini 1|#feature preview test.preview for 9.9|''",
            "#xini 1|#feature preview test.stable for 9.8|XINI0227",
            "#xini 1|#feature experimental test.deprecated for 9.8|XINI0227",
            "#xini 1|#feature preview test.stable for 10.0|XINI0224",
            "#xini 1.1|#feature preview test.preview for 9.9|''"
    })
    @DisplayName("a feature line is checked against the table of the grammar")
    void checkedAgainstTable(@NotNull final String marker, @NotNull final String line, @NotNull final String code) {
        final List<String> codes = parse(marker + "\n" + line + "\n").stream()
                .map(diagnostic -> diagnostic.code().id())
                .filter(id -> !id.equals("XINI0228"))
                .toList();
        assertThat(codes).isEqualTo(code.isEmpty() ? List.of() : List.of(code));
    }

    /**
     * Parses text with a grammar that checks against the conformance table.
     *
     * @param text complete text
     * @return the diagnostics of the parse
     */
    @NotNull
    private static List<Diagnostic> parse(@NotNull final String text) {
        final XiniLexer lexer = XiniLexer.xini();
        final Language language = Language.builder("xini", XiniKind.VOCABULARY, lexer.lexer())
                .tree(XiniKind.FILE, XiniGrammar.xiniChecking(FeatureTable.conformance()), XiniGrammar::file)
                .triviaPolicy(TriviaPolicy.sameLine())
                .codes(XiniSyntaxCodes.class)
                .codes(XiniDirectiveCodes.class)
                .lexOptions(LexOptions.defaults().withInitialModes(lexer.initialModes()))
                .build();
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("test.xini", text));
        final Diagnostics diagnostics = language.newDiagnostics();
        var _ = language.parse(language.tokenize(unit, Cancellation.NONE), diagnostics, Cancellation.NONE);
        final List<Diagnostic> result = new java.util.ArrayList<>();
        diagnostics.finish().forEach(result::add);
        return result;
    }
}
