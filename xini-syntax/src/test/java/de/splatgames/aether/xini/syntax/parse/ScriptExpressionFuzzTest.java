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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.testkit.invariant.Invariants;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes structured script expressions against losslessness, recovery and determinism invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptExpressionFuzzTest {

    /**
     * Maximum arbitrary input bytes decoded into one body.
     */
    private static final int MAX_BODY_BYTES = 4_096;

    /**
     * Maximum atoms emitted by the structured generator.
     */
    private static final int MAX_ATOMS = 64;

    /**
     * Prefix that makes a committed structured seed replay its named source body literally.
     */
    @NotNull
    private static final byte[] BODY_PREFIX = "body:".getBytes(StandardCharsets.US_ASCII);

    /**
     * Fixed token-oriented alphabet independent from the parser implementation.
     */
    private static final String[] ATOMS = {
            "a", "b", "1", "-1", "true", "self", "root", " ", "\t", "\n", "+", "*", "&&", "||",
            "??", "<", ">", "==", "!=", "=", ".", "::", "?", "(", ")", "[", "]", "{", "}",
            ",", ":", ";", "|", "@", "..", "..=", "if ", "else ", "match ", "loop ", "while ",
            "for ", "in ", "let ", "return ", "break ", "continue ", "\"", "'", "\\{", "${", "//",
            "/*", "*/", "#", "_", "impl", "as ", "->", "30s", "512MiB", "́", "\uD800"
    };

    /**
     * Feeds bounded arbitrary UTF-8 bodies into the structured parser.
     *
     * @param data arbitrary bytes
     * @throws Exception if a reusable framework invariant cannot complete
     */
    @FuzzTest(maxDuration = "10s")
    @Timeout(60)
    @DisplayName("arbitrary script bodies preserve parser invariants")
    void arbitraryBodies(@NotNull final byte[] data) throws Exception {
        final byte[] bounded = data.length <= MAX_BODY_BYTES ? data : Arrays.copyOf(data, MAX_BODY_BYTES);
        verify(new String(bounded, StandardCharsets.UTF_8));
    }

    /**
     * Feeds a bounded token-oriented generator into the structured parser.
     *
     * <p>A committed seed beginning with {@code body:} replays the body after that prefix literally. Other inputs use
     * each byte as one token-alphabet selection, so mutation reaches token sequences rather than only text constants.
     *
     * @param data deterministic structured fuzz bytes
     * @throws Exception if a reusable framework invariant cannot complete
     */
    @FuzzTest(maxDuration = "10s")
    @Timeout(60)
    @DisplayName("structured random script bodies preserve parser invariants")
    void structuredBodies(@NotNull final byte[] data) throws Exception {
        verify(structuredBody(data));
    }

    @Test
    @DisplayName("script fuzzing excludes diagnostics after an early region close from its code oracle")
    void excludesConfigurationDiagnosticsAfterEarlyRegionClose() {
        final String source = "x = ${ }\nk: T<U> = 1\n }\nk = 1\n";
        final ScriptParseSupport.Parsed parsed = parse(source, SyntaxLimits.defaults().withMaxNesting(1));

        assertThat(parsed.reported()).anySatisfy(diagnostic ->
                assertThat(inComputedValue(parsed, diagnostic)).isFalse());
        assertScriptDiagnostics(parsed);
    }

    /**
     * Decodes a committed literal seed or generates one bounded sequence from arbitrary bytes.
     *
     * @param data structured fuzz bytes
     * @return one body to parse
     */
    @NotNull
    private static String structuredBody(@NotNull final byte[] data) {
        if (hasBodyPrefix(data)) {
            return new String(data, BODY_PREFIX.length, Math.min(data.length - BODY_PREFIX.length, MAX_BODY_BYTES),
                    StandardCharsets.UTF_8);
        }
        final int count = Math.min(data.length, MAX_ATOMS);
        final StringBuilder body = new StringBuilder(count * 4);
        for (int index = 0; index < count; index++) {
            body.append(ATOMS[Byte.toUnsignedInt(data[index]) % ATOMS.length]);
        }
        return body.toString();
    }

    /**
     * Reports whether bytes use the literal structured-seed encoding.
     *
     * @param data candidate fuzz bytes
     * @return whether the prefix is present
     */
    private static boolean hasBodyPrefix(@NotNull final byte[] data) {
        if (data.length < BODY_PREFIX.length) {
            return false;
        }
        for (int index = 0; index < BODY_PREFIX.length; index++) {
            if (data[index] != BODY_PREFIX[index]) {
                return false;
            }
        }
        return true;
    }

    /**
     * Applies all structured-script parser oracles to one body.
     *
     * @param body script body text
     * @throws Exception if a reusable framework invariant cannot complete
     */
    private static void verify(@NotNull final String body) throws Exception {
        final String source = "x = ${ " + body + " }\nk = 1\n";
        Invariants.lossless(input -> parse(input, SyntaxLimits.defaults()).tree()).check(source);
        Invariants.rangeConsistency(input -> parse(input, SyntaxLimits.defaults()).tree()).check(source);

        final SyntaxLimits defaults = SyntaxLimits.defaults();
        final SyntaxLimits bounded = defaults.withMaxParserFuel(16).withMaxRepeatedErrors(2);
        final ScriptParseSupport.Parsed first = parse(source, defaults);
        final ScriptParseSupport.Parsed second = parse(source, defaults);
        final ScriptParseSupport.Parsed lowFuel = parse(source, bounded);
        assertThat(second.dump()).isEqualTo(first.dump());
        assertThat(second.diagnostics()).isEqualTo(first.diagnostics());
        assertThat(lowFuel.dump()).isEqualTo(first.dump());
        assertScriptDiagnostics(first);
        assertScriptDiagnostics(lowFuel);

        for (final int maxNesting : new int[]{1, 2, 3}) {
            final ScriptParseSupport.Parsed shallow = parse(source, defaults.withMaxNesting(maxNesting));
            assertThat(shallow.tree().text()).isEqualTo(source);
            assertScriptDiagnostics(shallow);
        }
        verifyComputedValues(first, tokenize(source));
        verifyRecoveryBoundary(first);
    }

    /**
     * Parses source with one explicit limit set.
     *
     * @param source complete XINI source
     * @param limits syntax limits
     * @return completed structured parse
     */
    @NotNull
    private static ScriptParseSupport.Parsed parse(@NotNull final String source,
                                                   @NotNull final SyntaxLimits limits) {
        return ScriptParseSupport.parse(source, limits);
    }

    /**
     * Asserts that diagnostics anchored in a computed value belong to its script parser.
     *
     * <p>The fuzz input can close the generated script early and thereby make its remaining bytes configuration source.
     * Diagnostics in that separate source are checked by their owning parser tests, not by this script oracle.
     *
     * @param parsed completed parse
     */
    private static void assertScriptDiagnostics(@NotNull final ScriptParseSupport.Parsed parsed) {
        for (final Diagnostic diagnostic : parsed.reported()) {
            if (inComputedValue(parsed, diagnostic)) {
                assertThat(diagnostic.code().id()).startsWith("XINI");
            }
        }
    }

    /**
     * Reports whether a diagnostic anchor lies within one parsed computed value.
     *
     * @param parsed completed parse
     * @param diagnostic surfaced diagnostic
     * @return whether the diagnostic is anchored in a computed value
     */
    private static boolean inComputedValue(@NotNull final ScriptParseSupport.Parsed parsed,
                                           @NotNull final Diagnostic diagnostic) {
        final int start = diagnostic.anchorSpan().start();
        final int end = diagnostic.anchorSpan().end();
        for (final SyntaxNode node : parsed.tree().root().descendants()) {
            if (node.kind().equals(XiniKind.COMPUTED_VALUE.kind())
                    && node.range().start() <= start && end <= node.range().end()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Verifies that each computed value's closing flag agrees with its unterminated diagnostic.
     *
     * @param parsed completed parse
     * @param tokens original lexer output
     */
    private static void verifyComputedValues(@NotNull final ScriptParseSupport.Parsed parsed,
                                             @NotNull final TokenBuffer tokens) {
        for (final SyntaxNode node : parsed.tree().root().descendants()) {
            if (!node.kind().equals(XiniKind.COMPUTED_VALUE.kind())) {
                continue;
            }
            SyntaxToken opener = null;
            SyntaxToken closer = null;
            for (int index = 0; index < node.elementCount(); index++) {
                final SyntaxElement element = node.element(index);
                if (element instanceof SyntaxToken token && token.kind().equals(XiniKind.SCRIPT_OPEN.kind())) {
                    opener = token;
                } else if (element instanceof SyntaxToken token
                        && token.kind().equals(XiniKind.SCRIPT_CLOSE.kind())) {
                    closer = token;
                }
            }
            assertThat(opener).as("computed value opener").isNotNull();
            final boolean terminated = closer != null && hasRegionEnd(tokens, closer.range().start());
            final String expected = "XINI2001@" + opener.range().start() + ".." + opener.range().end();
            assertThat(parsed.diagnostics().contains(expected)).as(expected).isEqualTo(!terminated);
        }
    }

    /**
     * Verifies recovery never captures a script closer and preserves the fixed following entry.
     *
     * @param parsed completed parse
     */
    private static void verifyRecoveryBoundary(@NotNull final ScriptParseSupport.Parsed parsed) {
        boolean terminated = false;
        boolean followingEntry = false;
        for (final SyntaxNode node : parsed.tree().root().descendants()) {
            if (node.kind().equals(XiniKind.COMPUTED_VALUE.kind())
                    && directToken(node, XiniKind.SCRIPT_CLOSE) != null) {
                terminated = true;
            }
            if (node.kind().equals(XiniKind.ENTRY.kind())
                    && node.range().start() == parsed.tree().text().lastIndexOf("k = 1")) {
                followingEntry = true;
            }
            if (node.kind().equals(XiniKind.ERROR.kind())) {
                assertThat(node.tokens()).noneMatch(token -> token.kind().equals(XiniKind.SCRIPT_CLOSE.kind()));
            }
        }
        if (terminated) {
            assertThat(followingEntry).as("entry after a terminated computed value").isTrue();
        }
    }

    /**
     * Returns one direct token of a requested kind.
     *
     * @param node syntax node
     * @param kind requested kind
     * @return matching token, or {@code null}
     */
    @Nullable
    private static SyntaxToken directToken(@NotNull final SyntaxNode node, @NotNull final XiniKind kind) {
        for (int index = 0; index < node.elementCount(); index++) {
            final SyntaxElement element = node.element(index);
            if (element instanceof SyntaxToken token && token.kind().equals(kind.kind())) {
                return token;
            }
        }
        return null;
    }

    /**
     * Tests a token at one start offset for the script-region ending flag.
     *
     * @param tokens lexer output
     * @param start token start offset
     * @return whether the matching token carries the flag
     */
    private static boolean hasRegionEnd(@NotNull final TokenBuffer tokens, final int start) {
        for (int index = 0; index < tokens.size(); index++) {
            if (tokens.start(index) == start) {
                return (tokens.flags(index) & XiniLexer.REGION_END) != 0;
            }
        }
        return false;
    }

    /**
     * Tokenizes one complete source with production modes.
     *
     * @param source complete source
     * @return completed token buffer
     */
    @NotNull
    private static TokenBuffer tokenize(@NotNull final String source) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("script-fuzz.xini", source));
        return Tokenizer.tokenize(unit, XiniKind.VOCABULARY, XiniLexer.xini().lexer(),
                LexOptions.defaults().withInitialModes(XiniLexer.xini().initialModes()));
    }
}
