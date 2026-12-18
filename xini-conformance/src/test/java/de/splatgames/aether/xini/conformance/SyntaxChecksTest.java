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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies every independently failing syntax invariant and prefix schedule.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SyntaxChecksTest {

    @Test
    @DisplayName("a list containing only XINI primary codes is accepted")
    void acceptsXiniCodes() {
        final XiniParse parse = IniSyntax.parse(XiniProfile.INI_1, "[a] x\nflag\n\u001A");

        SyntaxChecks.primaryCodes("codes", parse.diagnostics());
        assertThat(parse.diagnostics()).hasSize(3);
    }

    @Test
    @DisplayName("a framework primary code identifies its diagnostic and span")
    void rejectsAFrameworkPrimaryCode() {
        final Diagnostics sink = Diagnostics.create();
        sink.report(LexCodes.TOO_MANY_TOKENS, Span.of(SourceId.of(1), 2, 12),
                Arg.number("limit", 2));
        final DiagnosticList diagnostics = sink.finish();

        assertThatThrownBy(() -> SyntaxChecks.primaryCodes("limited", diagnostics))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("AN0106")
                .hasMessageContaining("#0 at 2..12");
    }

    @Test
    @DisplayName("a rewritten token limit belongs to the XINI primary code space")
    void acceptsARewrittenTokenLimit() {
        final XiniParseOptions options = XiniParseOptions.defaults()
                .withLimits(SyntaxLimits.defaults().withMaxTokens(2));
        final XiniParse parse = IniSyntax.parse(options, "a = 1\nb = 2\n");

        SyntaxChecks.primaryCodes("limited", parse.diagnostics());
        assertThat(parse.diagnostics()).extracting(diagnostic -> diagnostic.code().id()).contains("XINI0040");
    }

    @Test
    @DisplayName("a diagnostic without a code is rejected explicitly")
    void rejectsADiagnosticWithoutACode() {
        final XiniParse parse = IniSyntax.parse(XiniProfile.INI_1, "x");
        final Diagnostic diagnostic = Diagnostic.error(parse.unit().span(0, 1), "x");
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(diagnostic));

        assertThatThrownBy(() -> SyntaxChecks.primaryCodes("uncoded", diagnostics))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("<no code>");
    }

    @Test
    @DisplayName("primary-code failures retain twenty entries and report omitted diagnostics")
    void primaryCodesTruncateReportedViolations() {
        assertTruncatedPrimaryCodeFailure(21, 1);
        assertTruncatedPrimaryCodeFailure(25, 5);
    }

    @Test
    @DisplayName("a lossless mismatch names the first differing UTF-16 offset")
    void losslessNamesTheFirstDifference() {
        final XiniParse parse = IniSyntax.parse(XiniProfile.INI_1, "a=1");

        assertThatThrownBy(() -> SyntaxChecks.lossless("entry", parse, "a=2"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("offset 2");
    }

    @Test
    @DisplayName("a lossless mismatch at the shared length names that endpoint")
    void losslessNamesTheSharedLengthWhenTextsDifferInLength() {
        final XiniParse parse = IniSyntax.parse(XiniProfile.INI_1, "a=1");

        assertThatThrownBy(() -> SyntaxChecks.lossless("entry", parse, "a=12"))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("offset 3")
                .hasMessageContaining("input 4 units, tree 3 units");
    }

    @Test
    @DisplayName("well-formed checks reject a diagnostic whose span belongs to another source map")
    void wellFormedRejectsAnUnknownDiagnosticUnit() {
        final XiniParse parse = IniSyntax.parse(XiniProfile.INI_1, "a=1\n");
        final Diagnostic diagnostic = Diagnostic.error(Span.of(SourceId.of(1), 0, 1), "foreign span");

        assertThatThrownBy(() -> SyntaxChecks.wellFormed(DiagnosticList.of(List.of(diagnostic)), parse.unit().map()))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("unknown-unit");
    }

    @Test
    @DisplayName("deterministic checks accept two equivalent fresh parses")
    void deterministicAcceptsEquivalentFreshParses() {
        SyntaxChecks.deterministic("entry", XiniProfile.INI_1, "a=1\n");
    }

    @Test
    @DisplayName("the complete callback reaches its final prefix stage")
    void allReachesThePrefixStage() throws Exception {
        final var callback = SyntaxChecks.all(XiniParseOptions.defaults().withProfile(XiniProfile.INI_1),
                (name, input) -> {
                    throw new AssertionError(name + ": prefix stage reached for " + input);
                });

        assertThatThrownBy(() -> callback.check("entry", "a=1\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessage("entry: prefix stage reached for a=1\n");
    }

    @Test
    @DisplayName("every prefix position is selected at or below the full-prefix limit")
    void prefixPositionsAreEveryOffsetUpToTheLimit() {
        assertThat(SyntaxChecks.prefixPositions(0)).containsExactly(0);
        assertThat(SyntaxChecks.prefixPositions(1)).containsExactly(0, 1);
        assertThat(SyntaxChecks.prefixPositions(4_096)).hasSize(4_097).startsWith(0, 1, 2).endsWith(4_096);
    }

    @Test
    @DisplayName("prefix positions use a bounded stride above the full-prefix limit")
    void prefixPositionsStrideAboveTheLimit() {
        assertThat(SyntaxChecks.prefixPositions(4_097))
                .hasSize(2_050)
                .startsWith(0, 2, 4)
                .endsWith(4_096, 4_097);
        assertThat(SyntaxChecks.prefixPositions(10_000))
                .startsWith(0, 3, 6)
                .endsWith(9_996, 9_999, 10_000);
    }

    @Test
    @DisplayName("prefix stride calculation stays bounded at the maximum string length")
    void prefixPositionsHandleMaximumLength() {
        assertThat(SyntaxChecks.prefixPositions(Integer.MAX_VALUE))
                .hasSizeLessThanOrEqualTo(SyntaxChecks.FULL_PREFIX_LIMIT + 2)
                .startsWith(0)
                .endsWith(Integer.MAX_VALUE);
    }

    @Test
    @DisplayName("every UTF-16 prefix of a CRLF input remains lossless")
    void everyPrefixAcceptsACrlfInput() {
        SyntaxChecks.everyPrefix("crlf", XiniProfile.INI_1, "a = 1\r\nb = 2\r\n");
    }

    @Test
    @DisplayName("a failing prefix names its endpoint")
    void everyPrefixNamesFailingEndpoint() {
        final XiniParseOptions options = XiniParseOptions.defaults().withProfile(XiniProfile.INI_1);
        final AtomicInteger calls = new AtomicInteger();

        assertThatThrownBy(() -> SyntaxChecks.everyPrefix(
                "limited", XiniLevel.INI, options, "a = 1\nb = 2\n",
                diagnostics -> calls.getAndIncrement() == 3
                        ? SyntaxChecks.withFrameworkTokenLimit(diagnostics) : diagnostics))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("limited[0..3]")
                .hasMessageContaining("AN0106");
    }

    @Test
    @DisplayName("every-prefix checks accept rewritten token limits")
    void everyPrefixAcceptsARewrittenTokenLimit() {
        final XiniParseOptions options = XiniParseOptions.defaults()
                .withProfile(XiniProfile.INI_1)
                .withLimits(SyntaxLimits.defaults().withMaxTokens(2));
        final String input = "a = 1\nb = 2\n";

        SyntaxChecks.everyPrefix("limited", options, input);
        assertThat(IniSyntax.parse(options, input).diagnostics())
                .extracting(diagnostic -> diagnostic.code().id()).contains("XINI0040");
    }

    @Test
    @DisplayName("error checks enforce both expected mark directions")
    void errorsCheckBothDirections() throws Exception {
        assertThatThrownBy(() -> SyntaxChecks.errors(XiniProfile.INI_1, true).check("entry", "a=1\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessage("entry: expected at least one error");
        assertThatThrownBy(() -> SyntaxChecks.errors(XiniProfile.INI_1, false).check("entry", "[a\n"))
                .isInstanceOf(AssertionError.class)
                .hasMessage("entry: expected no errors");
    }

    /**
     * Checks the capped primary-code report for a specified number of invalid diagnostics.
     *
     * @param count total diagnostics that lack a XINI code
     * @param omitted diagnostics expected after the first twenty
     */
    private static void assertTruncatedPrimaryCodeFailure(final int count, final int omitted) {
        final XiniParse parse = IniSyntax.parse(XiniProfile.INI_1, "x");
        final Diagnostic diagnostic = Diagnostic.error(parse.unit().span(0, 1), "x");
        final DiagnosticList diagnostics = DiagnosticList.of(Collections.nCopies(count, diagnostic));

        assertThatThrownBy(() -> SyntaxChecks.primaryCodes("many", diagnostics))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("diagnostic #19")
                .hasMessageContaining("... and " + omitted + " more")
                .hasMessageNotContaining("diagnostic #20");
    }
}
