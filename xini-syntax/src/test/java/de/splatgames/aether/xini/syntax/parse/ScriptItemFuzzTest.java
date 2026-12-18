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
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.testkit.invariant.Invariants;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes script item, function-body and computed-value regions against bounded recovery invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptItemFuzzTest {

    /**
     * Maximum arbitrary input bytes decoded into one script region.
     */
    private static final int MAX_BODY_BYTES = 4_096;

    /**
     * Feeds one bounded body through every structured script-region form.
     *
     * @param data arbitrary bytes
     * @throws Exception if a reusable tree invariant cannot complete
     */
    @FuzzTest(maxDuration = "10s")
    @Timeout(60)
    @DisplayName("arbitrary script items and statements preserve parser invariants")
    void arbitraryItems(@NotNull final byte[] data) throws Exception {
        final byte[] bounded = data.length <= MAX_BODY_BYTES ? data : Arrays.copyOf(data, MAX_BODY_BYTES);
        final String body = new String(bounded, StandardCharsets.UTF_8);
        verify("script { " + body + " }\nk = 1\n");
        verify("fn f() { " + body + " }\nk = 1\n");
        verify("fn f() = " + body + "\nk = 1\n");
        verify("check c = " + body + "\nk = 1\n");
        verify("x = ${ " + body + " }\nk = 1\n");
    }

    /**
     * Applies lossless, deterministic, low-limit, boundary and opaque-equivalence oracles.
     *
     * @param source complete generated XINI source
     * @throws Exception if a reusable tree invariant cannot complete
     */
    private static void verify(@NotNull final String source) throws Exception {
        final SyntaxLimits defaults = SyntaxLimits.defaults();
        Invariants.lossless(input -> ScriptParseSupport.parse(input, defaults).tree()).check(source);
        Invariants.rangeConsistency(input -> ScriptParseSupport.parse(input, defaults).tree()).check(source);

        final ScriptParseSupport.Parsed first = ScriptParseSupport.parse(source, defaults);
        final ScriptParseSupport.Parsed second = ScriptParseSupport.parse(source, defaults);
        final SyntaxLimits lowLimits = defaults.withMaxParserFuel(16).withMaxRepeatedErrors(2);
        final ScriptParseSupport.Parsed lowFuel = ScriptParseSupport.parse(source, lowLimits);
        assertThat(second.dump()).isEqualTo(first.dump());
        assertThat(second.diagnostics()).isEqualTo(first.diagnostics());
        assertThat(lowFuel.dump()).isEqualTo(first.dump());
        assertXiniCodes(first);
        assertXiniCodes(lowFuel);
        verifyReservedWords(source, first);

        for (final int maxNesting : new int[]{1, 2, 3}) {
            final ScriptParseSupport.Parsed shallow = ScriptParseSupport.parse(
                    source, defaults.withMaxNesting(maxNesting));
            assertThat(shallow.tree().text()).isEqualTo(source);
            assertXiniCodes(shallow);
        }
        verifyBoundary(source, first);
        verifyOpaqueEquivalence(source, first);
    }

    /**
     * Requires every surfaced diagnostic to use the XINI code space.
     *
     * @param parsed completed structured parse
     */
    private static void assertXiniCodes(@NotNull final ScriptParseSupport.Parsed parsed) {
        assertThat(parsed.reported()).allSatisfy(
                diagnostic -> assertThat(diagnostic.code().id()).startsWith("XINI"));
    }

    /**
     * Requires exactly one reserved-word diagnostic for every non-exempt identifier in structured syntax.
     *
     * @param source complete source used to recover lexer token classifications
     * @param parsed completed structured parse
     */
    private static void verifyReservedWords(@NotNull final String source,
                                            @NotNull final ScriptParseSupport.Parsed parsed) {
        final XiniParseOptions options = XiniParseOptions.defaults()
                .withScriptStructure(ScriptStructure.STRUCTURED);
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("script-item-reserved-fuzz.xini", source));
        final TokenInput tokens = XiniLanguage.xini(options).language().tokenize(unit, Cancellation.NONE);
        int rawIndex = 0;
        for (final SyntaxToken token : parsed.tree().root().descendantTokens()) {
            if (!token.kind().equals(XiniKind.IDENT.kind())) {
                continue;
            }
            while (rawIndex < tokens.size()
                    && (tokens.start(rawIndex) != token.range().start()
                    || tokens.end(rawIndex) != token.range().end())) {
                rawIndex++;
            }
            assertThat(rawIndex).as("lexer token for identifier range %s", token.range()).isLessThan(tokens.size());
            final int classification = ReservedWords.classify(tokens, rawIndex);
            rawIndex++;
            if (classification == ReservedWords.NONE) {
                continue;
            }
            final SyntaxNode body = structuredBodyOutsideError(token);
            if (body == null || symbolExempt(token, body)) {
                continue;
            }
            final String code = classification == ReservedWords.LATER ? "XINI2105" : "XINI2106";
            final long reports = parsed.reported().stream()
                    .filter(diagnostic -> diagnostic.code().id().equals(code))
                    .filter(diagnostic -> diagnostic.anchorSpan().start() == token.range().start())
                    .filter(diagnostic -> diagnostic.anchorSpan().end() == token.range().end())
                    .count();
            assertThat(reports).as("%s report at identifier range %s", code, token.range()).isOne();
        }
    }

    /**
     * Finds a containing script body unless an error wrapper contains the token.
     *
     * @param token identifier token
     * @return containing script body, or {@code null} outside structured syntax or inside recovery
     */
    @Nullable
    private static SyntaxNode structuredBodyOutsideError(@NotNull final SyntaxToken token) {
        SyntaxNode body = null;
        SyntaxNode ancestor = token.parent();
        while (ancestor != null) {
            if (ancestor.kind().equals(XiniKind.ERROR.kind())) {
                return null;
            }
            if (body == null && ancestor.kind().equals(XiniKind.SCRIPT_BODY.kind())) {
                body = ancestor;
            }
            ancestor = ancestor.parent();
        }
        return body;
    }

    /**
     * Tests the two syntactic exemptions for names that may denote preprocessor symbols.
     *
     * @param token reserved identifier token
     * @param body containing script body
     * @return whether the parser must defer classification to symbol resolution
     */
    private static boolean symbolExempt(@NotNull final SyntaxToken token, @NotNull final SyntaxNode body) {
        final SyntaxNode parent = token.parent();
        if (parent.kind().equals(XiniKind.FIELD_EXPR.kind())
                && token.equals(fieldName(parent)) && symbolField(parent)) {
            return true;
        }
        final SyntaxNode bodyParent = body.parent();
        if (!parent.kind().equals(XiniKind.NAME_EXPR.kind()) || bodyParent == null
                || !bodyParent.kind().equals(XiniKind.COMPUTED_VALUE.kind())) {
            return false;
        }
        SyntaxNode expression = parent;
        while (!body.equals(expression.parent())) {
            final SyntaxNode outer = expression.parent();
            if (outer == null || !outer.kind().equals(XiniKind.FIELD_EXPR.kind())
                    || !expression.equals(fieldReceiver(outer)) || !jointField(outer)) {
                return false;
            }
            expression = outer;
        }
        return true;
    }

    /**
     * Tests whether a field chain starts at one plain name and keeps every dot lexically joint.
     *
     * @param field outer field-expression node
     * @return whether the field name is one symbol-shaped step
     */
    private static boolean symbolField(@NotNull final SyntaxNode field) {
        SyntaxNode current = field;
        while (current.kind().equals(XiniKind.FIELD_EXPR.kind())) {
            if (!jointField(current)) {
                return false;
            }
            final SyntaxNode receiver = fieldReceiver(current);
            if (receiver == null) {
                return false;
            }
            current = receiver;
        }
        return current.kind().equals(XiniKind.NAME_EXPR.kind()) && current.elementCount() == 1
                && current.element(0) instanceof final SyntaxToken token
                && token.kind().equals(XiniKind.IDENT.kind());
    }

    /**
     * Tests whether one field node has no trivia around its dot.
     *
     * @param field field-expression node
     * @return whether receiver, dot and field name are pairwise adjacent
     */
    private static boolean jointField(@NotNull final SyntaxNode field) {
        final SyntaxNode receiver = fieldReceiver(field);
        SyntaxToken dot = null;
        SyntaxToken name = null;
        for (int index = 0; index < field.elementCount(); index++) {
            final SyntaxElement element = field.element(index);
            if (element instanceof final SyntaxToken token) {
                if (token.kind().equals(XiniKind.DOT.kind())) {
                    dot = token;
                } else if (dot != null) {
                    name = token;
                }
            }
        }
        return receiver != null && dot != null && name != null
                && receiver.range().end() == dot.range().start()
                && dot.range().end() == name.range().start();
    }

    /**
     * Returns the direct expression receiver of one field node.
     *
     * @param field field-expression node
     * @return receiver node, or {@code null} under recovery
     */
    @Nullable
    private static SyntaxNode fieldReceiver(@NotNull final SyntaxNode field) {
        for (int index = 0; index < field.elementCount(); index++) {
            final SyntaxElement element = field.element(index);
            if (element instanceof final SyntaxNode node) {
                return node;
            }
        }
        return null;
    }

    /**
     * Returns the direct identifier after a field node's dot.
     *
     * @param field field-expression node
     * @return field-name token, or {@code null} under recovery
     */
    @Nullable
    private static SyntaxToken fieldName(@NotNull final SyntaxNode field) {
        boolean dot = false;
        for (int index = 0; index < field.elementCount(); index++) {
            final SyntaxElement element = field.element(index);
            if (element instanceof final SyntaxToken token) {
                if (token.kind().equals(XiniKind.DOT.kind())) {
                    dot = true;
                } else if (dot && token.kind().equals(XiniKind.IDENT.kind())) {
                    return token;
                }
            }
        }
        return null;
    }

    /**
     * Verifies recovery nodes exclude lexer-owned region closers and a surviving suffix entry stays outside them.
     *
     * @param parsed completed structured parse
     */
    private static void verifyBoundary(@NotNull final String source,
                                       @NotNull final ScriptParseSupport.Parsed parsed) {
        final XiniParseOptions options = XiniParseOptions.defaults()
                .withScriptStructure(ScriptStructure.STRUCTURED);
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("script-item-boundary-fuzz.xini", source));
        final TokenInput tokens = XiniLanguage.xini(options).language().tokenize(unit, Cancellation.NONE);
        boolean hasCloser = false;
        boolean hasSuffix = false;
        final int suffix = parsed.tree().text().lastIndexOf("k = 1");
        for (final SyntaxNode node : parsed.tree().root().descendants()) {
            if (node.kind().equals(XiniKind.ERROR.kind())) {
                assertThat(node.tokens()).noneMatch(token -> isRegionCloser(token, tokens));
            }
            if (node.tokens().stream().anyMatch(token -> isRegionCloser(token, tokens))) {
                hasCloser = true;
            }
            if (node.kind().equals(XiniKind.ENTRY.kind()) && node.range().start() == suffix) {
                hasSuffix = true;
            }
        }
        if (hasCloser && suffix >= 0) {
            assertThat(hasSuffix).as("entry after a terminated script region").isTrue();
        }
    }

    /**
     * Tests whether one tree token owns a lexer-marked script-region closer.
     *
     * @param token tree token to inspect
     * @param tokens raw lexer tokens for the same source
     * @return whether the token is a region terminator
     */
    private static boolean isRegionCloser(@NotNull final SyntaxToken token, @NotNull final TokenInput tokens) {
        for (int index = 0; index < tokens.size(); index++) {
            if (tokens.start(index) == token.range().start() && tokens.end(index) == token.range().end()) {
                return (tokens.flags(index) & XiniLexer.REGION_END) != 0;
            }
        }
        return false;
    }

    /**
     * Compares structured source tokens with the default opaque parse after expanding glued operators.
     *
     * @param source complete source
     * @param structured completed structured parse
     */
    private static void verifyOpaqueEquivalence(@NotNull final String source,
                                                @NotNull final ScriptParseSupport.Parsed structured) {
        final XiniParseOptions options = XiniParseOptions.defaults().withScriptStructure(ScriptStructure.OPAQUE);
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("script-item-fuzz.xini", source));
        final XiniParse opaque = XiniLanguage.xini(options).parse(unit);
        assertThat(expandedTokens(structured.tree().root()))
                .containsExactlyElementsOf(expandedTokens(opaque.tree().root()));
    }

    /**
     * Materializes source token signatures while expanding parser-glued right-angle operators.
     *
     * @param root syntax-tree root
     * @return expanded token signatures
     */
    @NotNull
    private static List<String> expandedTokens(@NotNull final SyntaxNode root) {
        final List<String> result = new ArrayList<>();
        for (final SyntaxToken token : root.descendantTokens()) {
            final int start = token.range().start();
            final int end = token.range().end();
            if (token.kind().equals(XiniKind.GT_EQ.kind())) {
                result.add(signature(XiniKind.GT, start, start + 1));
                result.add(signature(XiniKind.EQUALS, start + 1, end));
            } else if (token.kind().equals(XiniKind.SHR.kind())) {
                result.add(signature(XiniKind.GT, start, start + 1));
                result.add(signature(XiniKind.GT, start + 1, end));
            } else if (token.kind().equals(XiniKind.SHR_EQ.kind())) {
                result.add(signature(XiniKind.GT, start, start + 1));
                result.add(signature(XiniKind.GT, start + 1, start + 2));
                result.add(signature(XiniKind.EQUALS, start + 2, end));
            } else {
                result.add(token.kind().name() + '@' + start + ".." + end);
            }
        }
        return result;
    }

    /**
     * Formats one source-token signature.
     *
     * @param kind token declaration
     * @param start inclusive source offset
     * @param end exclusive source offset
     * @return stable kind and range signature
     */
    @NotNull
    private static String signature(@NotNull final XiniKind kind, final int start, final int end) {
        return kind.name() + '@' + start + ".." + end;
    }
}
