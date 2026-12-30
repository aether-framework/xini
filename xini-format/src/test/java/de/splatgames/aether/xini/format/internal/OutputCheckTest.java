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

package de.splatgames.aether.xini.format.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.format.FormatCodes;
import de.splatgames.aether.nodes.format.PrintOptions;
import de.splatgames.aether.nodes.format.cst.FormatOptions;
import de.splatgames.aether.nodes.format.cst.Formatter;
import de.splatgames.aether.nodes.format.cst.SyntaxErrorPolicy;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxProblem;
import de.splatgames.aether.xini.format.diagnostic.XiniFormatCodes;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the narrow token normalizations accepted by output safety checks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OutputCheckTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("normalizations")
    @DisplayName("intended formatter rewrites preserve normalized tokens")
    void acceptsNormalizations(@NotNull @SuppressWarnings("unused") final String name,
                               @NotNull final String input, @NotNull final String output) {
        assertThat(OutputCheck.tokensEquivalent(
                parse(input), parse(output), true, true, false, Cancellation.NONE)).isTrue();
    }

    @Test
    @DisplayName("requested canonical marker insertion is the only ignored added directive")
    void acceptsRequestedMarkerInsertion() {
        assertThat(OutputCheck.tokensEquivalent(
                parse("k=v\n"), parse("#xini 1\nk=v\n"), true, true, true, Cancellation.NONE)).isTrue();
        assertThat(OutputCheck.tokensEquivalent(
                parse("k=v\n"), parse("#xini 1\nk=v\n"), true, true, false, Cancellation.NONE)).isFalse();
    }

    @Test
    @DisplayName("real token and retained trivia changes are rejected")
    void rejectsSemanticChanges() {
        assertThat(OutputCheck.tokensEquivalent(
                parse("k=one\n"), parse("k=two\n"), true, true, false, Cancellation.NONE)).isFalse();
        assertThat(OutputCheck.tokensEquivalent(
                parse("﻿k=v\n"), parse("k=v\n"), true, true, false, Cancellation.NONE)).isFalse();
        assertThat(OutputCheck.tokensEquivalent(
                parse("unit T: long { t=1 }\n"), parse("unit T: long { t=1, }\n"),
                true, true, false, Cancellation.NONE)).isFalse();
    }

    @Test
    @DisplayName("a comma added to a list without its closing bracket is a change")
    void rejectsCommaInOpenList() {
        assertThat(OutputCheck.tokensEquivalent(
                parse("unit T: long {\n  t = 1\n"), parse("unit T: long {\n  t = 1,\n"),
                true, true, false, Cancellation.NONE)).isFalse();
    }

    @Test
    @DisplayName("a lost, joined, repeated or swapped comment is reported at its place in the input")
    void reportsChangedComments() {
        final XiniParse input = parse("a = 1 # one\n# two\nb = 2\n");
        for (final String output : List.of("a = 1 # one\nb = 2\n", "a = 1 # one # two\nb = 2\n",
                "a = 1 # one\n# two\n# two\nb = 2\n", "a = 1 # two\n# one\nb = 2\n")) {
            final List<Diagnostic> failures = OutputCheck.verify(input, parse(output), true, true, false,
                    output, output, Cancellation.NONE);

            assertThat(failures).as(output).isNotEmpty();
            assertThat(failures.getFirst().code()).as(output).isEqualTo(switch (output) {
                case "a = 1 # one\nb = 2\n", "a = 1 # one # two\nb = 2\n" -> XiniFormatCodes.COMMENT_DROPPED;
                case "a = 1 # one\n# two\n# two\nb = 2\n" -> XiniFormatCodes.COMMENT_DUPLICATED;
                default -> XiniFormatCodes.TOKENS_CHANGED;
            });
        }
        assertThat(OutputCheck.verify(input, parse("a = 1 # one\nb = 2\n"), true, true, false,
                "", "", Cancellation.NONE).getFirst().anchorSpan()).isEqualTo(Span.of(input.unit().id(), 12, 17));
        assertThat(OutputCheck.verify(input, parse("a = 1  # one\n    # two\nb = 2\n"), true, true, false,
                "", "", Cancellation.NONE)).isEmpty();
    }

    @Test
    @DisplayName("unstable output is reported at the token in the input")
    void reportsPlaceOfUnstableOutput() {
        final XiniParse input = parse("a   =   1\nb   =   2\n");
        final List<Diagnostic> failures = OutputCheck.verify(input, parse("a = 1\nb = 2\n"), true, true, false,
                "a = 1\nb = 2\n", "a = 1\nb =  2\n", Cancellation.NONE);

        assertThat(failures).hasSize(1);
        assertThat(failures.getFirst().code()).isEqualTo(XiniFormatCodes.NOT_IDEMPOTENT);
        assertThat(failures.getFirst().anchorSpan()).isEqualTo(Span.of(input.unit().id(), 18, 18));
    }

    @Test
    @DisplayName("moving a final INI EOF character behind a terminator preserves normalized tokens")
    void acceptsFinalIniEofCharacterPlacement() {
        final XiniParse before = XiniLanguage.ini().parse(
                SourceUnit.standalone(SourceText.of("test.ini", "name = demo\u001A")));
        final XiniParse after = XiniLanguage.ini().parse(
                SourceUnit.standalone(SourceText.of("test.ini", "name = demo\n\u001A")));
        final FormatOptions frameworkOptions = FormatOptions.builder(XiniKindSets.COMMENTS)
                .print(PrintOptions.defaults())
                .errorPolicy(SyntaxErrorPolicy.VERBATIM)
                .build();
        final String formatted = Formatter.create(
                        new XiniNodeFormatter(before.tree().root(), before.tree().text(), XiniLevel.INI,
                                false, true, true, 1, Cancellation.NONE), frameworkOptions)
                .format(before.tree()).text();

        assertThat(formatted).isEqualTo("name = demo\n\u001A");
        assertThat(OutputCheck.tokensEquivalent(
                before, after, true, true, false, Cancellation.NONE)).isTrue();
    }

    @Test
    @DisplayName("verification reports token changes before all later checks at the input token span")
    void reportsTokenChangesBeforeLaterChecks() {
        final XiniParse input = parse("k=one\n");
        final List<Diagnostic> failures = OutputCheck.verify(input, parse("k=two\n"), true, true, false,
                "first", "second", Cancellation.NONE);

        assertThat(failures).hasSize(1);
        assertThat(failures.getFirst().code()).isEqualTo(XiniFormatCodes.TOKENS_CHANGED);
        assertThat(failures.getFirst().anchorSpan()).isEqualTo(Span.of(input.unit().id(), 2, 5));
    }

    @Test
    @DisplayName("verification reports parser finding changes after equivalent tokens")
    void reportsDiagnosticChangesAfterEquivalentTokens() {
        final String text = "k=" + "[".repeat(33) + "1" + "]".repeat(33) + "\n";
        final XiniParse input = parse(text);
        final XiniParse constrained = XiniLanguage.of(XiniLevel.XINI,
                XiniParseOptions.defaults().withLimits(SyntaxLimits.strict())).parse(
                SourceUnit.standalone(SourceText.of("test.xini", text)));
        final List<Diagnostic> failures = OutputCheck.verify(input, constrained, true, true, false,
                text, text, Cancellation.NONE);

        assertThat(failures).hasSize(1);
        assertThat(failures.getFirst().code()).isEqualTo(XiniFormatCodes.DIAGNOSTICS_CHANGED);
        assertThat(failures.getFirst().anchorSpan()).isEqualTo(Span.of(input.unit().id(), 34, 34));
    }

    @Test
    @DisplayName("verification reports unstable output after equivalent tokens and findings")
    void reportsNonIdempotentOutputAfterEarlierChecks() {
        final XiniParse input = parse("k=one\n");
        final List<Diagnostic> failures = OutputCheck.verify(input, parse("k=one\n"), true, true, false,
                "first", "second", Cancellation.NONE);

        assertThat(failures).hasSize(1);
        assertThat(failures.getFirst().code()).isEqualTo(XiniFormatCodes.NOT_IDEMPOTENT);
        assertThat(failures.getFirst().anchorSpan()).isEqualTo(Span.of(input.unit().id(), 0, 0));
    }

    @Test
    @DisplayName("framework formatter problems translate to fixed XINI codes and framework notes")
    void translatesFrameworkProblemsWithoutFrameworkMessages() {
        final XiniParse parse = parse("k=v\n");
        final List<Diagnostic> diagnostics = ProblemTranslation.translate(List.of(
                new SyntaxProblem(FormatCodes.COMMENT_DROPPED, TextRange.of(0, 1), "framework message"),
                new SyntaxProblem(FormatCodes.COMMENT_DUPLICATED, TextRange.of(1, 2), "framework message"),
                new SyntaxProblem(FormatCodes.NOT_IDEMPOTENT, TextRange.of(2, 3), "framework message"),
                new SyntaxProblem(FormatCodes.TOKENS_CHANGED, TextRange.of(3, 4), "framework message")),
                parse.tree(), parse.unit().id(), Cancellation.NONE);

        assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI7001", "XINI7002", "XINI7004", "XINI7003");
        assertThat(diagnostics).extracting(diagnostic -> diagnostic.notes().getFirst().message().toPlainString())
                .containsExactly("reported by the framework as AN0901", "reported by the framework as AN0902",
                        "reported by the framework as AN0904", "reported by the framework as AN0905");
        assertThat(diagnostics).extracting(diagnostic -> diagnostic.message().toPlainString())
                .doesNotContain("framework message");
    }

    @Test
    @DisplayName("disabled optional rewrites are not normalized")
    void respectsDisabledRewrites() {
        assertThat(OutputCheck.tokensEquivalent(
                parse("read-only required k=v\n"), parse("required read-only k=v\n"),
                false, false, false, Cancellation.NONE)).isFalse();
        assertThat(OutputCheck.tokensEquivalent(
                parse("#include \"a.xini\"\n"), parse("#include 'a.xini'\n"),
                false, false, false, Cancellation.NONE)).isFalse();
    }

    @NotNull
    private static Stream<Arguments> normalizations() {
        return Stream.of(
                Arguments.of("modifier order", "read-only required k=v\n", "required read-only k=v\n"),
                Arguments.of("include quotes", "#include \"a.xini\"\n", "#include 'a.xini'\n"),
                Arguments.of("marker version", "#xini 1.0\nk=v\n", "#xini 1\nk=v\n"),
                Arguments.of("unit comma",
                        "unit T: long {\n t=1\n}\n",
                        "unit T: long {\n t=1,\n}\n"),
                Arguments.of("token terminators",
                        "tb = \"\"\"\r\na\r\"\"\"\r\n",
                        "tb = \"\"\"\na\n\"\"\"\n"));
    }

    @NotNull
    private static XiniParse parse(@NotNull final String text) {
        return XiniLanguage.xini().parse(SourceUnit.standalone(SourceText.of("test.xini", text)));
    }
}
