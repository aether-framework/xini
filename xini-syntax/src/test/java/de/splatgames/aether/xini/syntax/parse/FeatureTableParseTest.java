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
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.TriviaPolicy;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDirectiveCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import de.splatgames.aether.xini.syntax.lifecycle.ConformanceTables;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
     * Verifies that the lint {@code stable-feature} sets the level of the warning for a stable feature.
     */
    @Test
    @DisplayName("the stable-feature lint hides, keeps or raises the warning")
    void stableFeatureLintSetsTheLevel() {
        final String text = "#xini 1.1\n#feature preview test.stable for 9.8\n";
        assertThat(levels(text, null)).containsExactly("XINI0227 WARNING");
        assertThat(levels(text, LintLevel.ALLOW)).isEmpty();
        assertThat(levels(text, LintLevel.WARN)).containsExactly("XINI0227 WARNING");
        assertThat(levels(text, LintLevel.DENY)).containsExactly("XINI0227 ERROR");
    }

    /**
     * Parses text under a level of the lint {@code stable-feature} and describes each diagnostic by code and severity.
     *
     * @param text complete text
     * @param level level of the lint, or {@code null} for the default policy
     * @return code and severity of every diagnostic except {@code XINI0228}
     */
    @NotNull
    private static List<String> levels(@NotNull final String text, @Nullable final LintLevel level) {
        final DiagnosticPolicy policy = level == null ? DiagnosticPolicy.builder().build()
                : DiagnosticPolicy.builder().level("stable-feature", level).build();
        return parse(text, Diagnostics.create(policy)).stream()
                .filter(diagnostic -> !diagnostic.code().id().equals("XINI0228"))
                .map(diagnostic -> diagnostic.code().id() + " " + diagnostic.severity())
                .toList();
    }

    /**
     * Parses text with a grammar that checks against the conformance table.
     *
     * @param text complete text
     * @return the diagnostics of the parse
     */
    @NotNull
    private static List<Diagnostic> parse(@NotNull final String text) {
        return parse(text, null);
    }

    /**
     * Parses text with a grammar that checks against the conformance table into the given diagnostics.
     *
     * @param text complete text
     * @param given diagnostics to report into, or {@code null} for those of the language
     * @return the diagnostics of the parse
     */
    @NotNull
    private static List<Diagnostic> parse(@NotNull final String text, @Nullable final Diagnostics given) {
        final XiniLexer lexer = XiniLexer.xini();
        final Language language = Language.builder("xini", XiniKind.VOCABULARY, lexer.lexer())
                .tree(XiniKind.FILE, XiniGrammar.xiniChecking(ConformanceTables.conformance()), XiniGrammar::file)
                .triviaPolicy(TriviaPolicy.sameLine())
                .codes(XiniSyntaxCodes.class)
                .codes(XiniDirectiveCodes.class)
                .lexOptions(LexOptions.defaults().withInitialModes(lexer.initialModes()))
                .build();
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("test.xini", text));
        final Diagnostics diagnostics = given != null ? given : language.newDiagnostics();
        var _ = language.parse(language.tokenize(unit, Cancellation.NONE), diagnostics, Cancellation.NONE);
        final List<Diagnostic> result = new java.util.ArrayList<>();
        diagnostics.finish().forEach(result::add);
        return result;
    }
}
