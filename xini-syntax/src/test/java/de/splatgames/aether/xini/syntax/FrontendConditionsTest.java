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

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.ParseCodes;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies safe re-reporting of framework lexer and parser conditions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FrontendConditionsTest {

    /**
     * Parser-event bound supplied to synthetic rewrites.
     */
    private static final int MAX_EVENTS = 123;

    @ParameterizedTest(name = "{0}")
    @MethodSource("limitCases")
    @DisplayName("each framework resource condition becomes XINI0040")
    void rewritesLimits(@NotNull final String name,
                        @NotNull final DiagnosticCode code,
                        final int maximum,
                        @NotNull final String unit,
                        @NotNull final String help) {
        final Fixture fixture = fixture("p.ini", "a = 1\n");
        final Diagnostic original = diagnostic(code, fixture.unit(), 2, 4);

        final Diagnostic rewritten = rewrite(fixture, original, Cancellation.NONE).get(0);

        assertThat(rewritten.code()).as(name).isEqualTo(XiniSyntaxCodes.LIMIT_EXCEEDED);
        assertThat(rewritten.severity()).isEqualTo(Severity.ERROR);
        assertThat(rewritten.anchorSpan()).isEqualTo(Span.of(fixture.unit().id(), 2, 4));
        assertThat(rewritten.message().toPlainString())
                .isEqualTo("`p.ini` exceeds the limit of " + maximum + " " + unit);
        assertThat(rewritten.notes()).extracting(note -> note.message().toPlainString())
                .containsExactly("framework code: " + code.id(), help);
        assertThat(rewritten.labels()).hasSize(1);
        assertThat(rewritten.suggestions()).isEmpty();
    }

    @Test
    @DisplayName("lexer and grammar contract defects remain unchanged by identity")
    void preservesFrameworkDefects() {
        final Fixture fixture = fixture("p.ini", "a = 1\n");
        for (final DiagnosticCode code : List.of(
                LexCodes.LEXER_CONTRACT_VIOLATED,
                ParseCodes.NO_PROGRESS,
                ParseCodes.GRAMMAR_CONTRACT_VIOLATED)) {
            final Diagnostic diagnostic = diagnostic(code, fixture.unit(), 2, 4);

            assertThat(rewrite(fixture, diagnostic, Cancellation.NONE).get(0)).as(code.id()).isSameAs(diagnostic);
        }
    }

    @Test
    @DisplayName("XINI and codeless diagnostics remain unchanged by identity")
    void preservesOwnedAndCodelessDiagnostics() {
        final Fixture fixture = fixture("p.ini", "a = 1\n");
        final Diagnostic owned = diagnostic(XiniSyntaxCodes.EXPECTED_TOKEN, fixture.unit(), 2, 4);
        final Diagnostic codeless = Diagnostic.builder(Severity.ERROR, Message.text("fixed condition"))
                .primary(Span.of(fixture.unit().id(), 1, 1), null)
                .build();

        final DiagnosticList rewritten = rewrite(fixture, DiagnosticList.of(List.of(owned, codeless)),
                Cancellation.NONE);

        assertThat(rewritten.get(0)).isSameAs(owned);
        assertThat(rewritten.get(1)).isSameAs(codeless);
    }

    @Test
    @DisplayName("lexical conditions choose configuration and script code families by tree owner")
    void lexicalConditionsFollowTheirOwner() {
        final String scriptText = "x = ${ " + Character.toString(0x202E) + " }\n";
        final Fixture script = fixture("p.xini", scriptText);
        final Diagnostic scriptCondition = diagnostic(LexCodes.UNEXPECTED_CHARACTER, script.unit(), 7, 8);
        final Fixture config = fixture("p.xini", "x = " + Character.toString(0x202E) + "\n");
        final Diagnostic configCondition = diagnostic(LexCodes.UNEXPECTED_CHARACTER, config.unit(), 4, 5);

        final Diagnostic inside = rewrite(script, scriptCondition, Cancellation.NONE).get(0);
        final Diagnostic outside = rewrite(config, configCondition, Cancellation.NONE).get(0);

        assertThat(inside.code().id()).isEqualTo("XINI2017");
        assertThat(outside.code().id()).isEqualTo("XINI0030");
        assertThat(inside.message().toPlainString()).isEqualTo("unexpected character `U+202E` in a script");
        assertThat(outside.message().toPlainString()).isEqualTo("unexpected character `U+202E`");
        assertThat(inside.message().toPlainString()).doesNotContain(Character.toString(0x202E));
        assertThat(outside.message().toPlainString()).doesNotContain(Character.toString(0x202E));
    }

    @Test
    @DisplayName("parse conditions use safe token-kind text and preserve a null-anchor fallback")
    void syntacticConditionsUseSafeArguments() {
        final Fixture script = fixture("p.xini", "x = ${ a }\n");
        final Diagnostic inside = rewrite(script,
                diagnostic(ParseCodes.EXPECTED_TOKEN, script.unit(), 7, 8), Cancellation.NONE).get(0);
        final Diagnostic locationless = Diagnostic.builder(ParseCodes.UNEXPECTED_TOKEN,
                        Message.text("source text must not escape"))
                .build();
        final Diagnostic atEnd = rewrite(script, locationless, Cancellation.NONE).get(0);

        assertThat(inside.code().id()).isEqualTo("XINI2100");
        assertThat(inside.message().toPlainString()).isEqualTo("expected a different token, found ident");
        assertThat(atEnd.code().id()).isEqualTo("XINI2100");
        assertThat(atEnd.anchorSpan()).isEqualTo(Span.of(script.unit().id(), 11, 11));
        assertThat(atEnd.message().toPlainString())
                .isEqualTo("expected a different token, found the end of the input")
                .doesNotContain("source text");
    }

    @Test
    @DisplayName("bounded names retain suffixes without splitting surrogate pairs")
    void boundsNamesSafely() {
        final String sixty = "a".repeat(60);
        final String sixtyOne = "b" + sixty;
        final String surrogateCut = "x" + "😀" + "a".repeat(59);

        assertThat(FrontendConditions.boundedName(sixty)).isSameAs(sixty);
        assertThat(FrontendConditions.boundedName(sixtyOne)).isEqualTo("..." + sixty);
        assertThat(FrontendConditions.boundedName(surrogateCut)).isEqualTo("..." + "a".repeat(59));
    }

    @Test
    @DisplayName("rewrite observes cancellation before its first diagnostic")
    void observesCancellation() {
        final Fixture fixture = fixture("p.ini", "a = 1\n");
        final Diagnostic diagnostic = diagnostic(LexCodes.TOO_MANY_TOKENS, fixture.unit(), 2, 4);

        assertThatThrownBy(() -> rewrite(fixture, diagnostic, () -> true))
                .isInstanceOf(CancelledException.class);
    }

    /**
     * Supplies all framework resource conditions and their public arguments.
     *
     * @return framework code, configured maximum, unit phrase and exact help
     */
    @NotNull
    private static Stream<Arguments> limitCases() {
        final SyntaxLimits limits = SyntaxLimits.defaults();
        return Stream.of(
                Arguments.of("tokens", LexCodes.TOO_MANY_TOKENS, limits.maxTokens(), "tokens",
                        "raise the limit with `SyntaxLimits.withMaxTokens(int)` or split the file"),
                Arguments.of("mode depth", LexCodes.MODE_DEPTH_EXCEEDED, limits.maxModeDepth(),
                        "nested lexer modes",
                        "raise the limit with `SyntaxLimits.withMaxModeDepth(int)` or split the file"),
                Arguments.of("nesting", ParseCodes.NESTING_TOO_DEEP, limits.maxNesting(), "nested brackets",
                        "raise the limit with `SyntaxLimits.withMaxNesting(int)` or split the file"),
                Arguments.of("fuel", ParseCodes.OUT_OF_FUEL, limits.maxParserFuel(),
                        "parser lookups without progress",
                        "raise the limit with `SyntaxLimits.withMaxParserFuel(int)` or simplify the file"),
                Arguments.of("repeated errors", ParseCodes.REPEATED_ERRORS, limits.maxRepeatedErrors(),
                        "errors at one position",
                        "raise the limit with `SyntaxLimits.withMaxRepeatedErrors(int)` or fix the syntax"),
                Arguments.of("events", ParseCodes.INPUT_TOO_LARGE, MAX_EVENTS, "parser events", "split the file"));
    }

    /**
     * Creates one synthetic framework diagnostic whose unsafe details must not escape.
     *
     * @param code diagnostic code
     * @param unit source unit owning the span
     * @param start inclusive anchor start
     * @param end exclusive anchor end
     * @return synthetic diagnostic with secondary source-derived content
     */
    @NotNull
    private static Diagnostic diagnostic(@NotNull final DiagnosticCode code,
                                         @NotNull final SourceUnit unit,
                                         final int start,
                                         final int end) {
        return Diagnostic.builder(code, Message.text("unsafe source text"))
                .primary(Span.of(unit.id(), start, end), "unsafe label")
                .secondary(Span.of(unit.id(), 0, 1), "unsafe secondary")
                .note("unsafe note")
                .help("unsafe help")
                .build();
    }

    /**
     * Rewrites one synthetic diagnostic under default limits.
     *
     * @param fixture parsed source fixture
     * @param diagnostic synthetic input diagnostic
     * @param cancellation cooperative cancellation token
     * @return finished rewritten diagnostics
     */
    @NotNull
    private static DiagnosticList rewrite(@NotNull final Fixture fixture,
                                          @NotNull final Diagnostic diagnostic,
                                          @NotNull final Cancellation cancellation) {
        return rewrite(fixture, DiagnosticList.of(List.of(diagnostic)), cancellation);
    }

    /**
     * Rewrites one synthetic list under default limits.
     *
     * @param fixture parsed source fixture
     * @param diagnostics synthetic input diagnostics
     * @param cancellation cooperative cancellation token
     * @return finished rewritten diagnostics
     */
    @NotNull
    private static DiagnosticList rewrite(@NotNull final Fixture fixture,
                                          @NotNull final DiagnosticList diagnostics,
                                          @NotNull final Cancellation cancellation) {
        final Diagnostics target = Diagnostics.create();
        FrontendConditions.rewrite(diagnostics, fixture.unit(), fixture.tokens(), fixture.tree(),
                SyntaxLimits.defaults(), MAX_EVENTS, target, cancellation);
        return target.finish();
    }

    /**
     * Parses a source only to obtain a token buffer and tree for ownership queries.
     *
     * @param name source-unit name
     * @param text complete source text
     * @return parsed synthetic fixture
     */
    @NotNull
    private static Fixture fixture(@NotNull final String name, @NotNull final String text) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of(name, text));
        final XiniParseOptions options = XiniParseOptions.defaults()
                .withScriptStructure(ScriptStructure.STRUCTURED);
        final Language language = XiniLanguage.xini(options).language();
        final TokenBuffer tokens = language.tokenize(unit, Cancellation.NONE);
        final Diagnostics diagnostics = language.newDiagnostics();
        final SyntaxTree tree = language.parse(tokens, diagnostics, Cancellation.NONE);
        return new Fixture(unit, tokens, tree);
    }

    /**
     * Holds the source products needed by the re-reporting pass.
     *
     * @param unit parsed source unit
     * @param tokens completed token buffer
     * @param tree completed syntax tree
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fixture(@NotNull SourceUnit unit, @NotNull TokenBuffer tokens, @NotNull SyntaxTree tree) {
    }
}
