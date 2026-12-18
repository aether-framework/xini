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
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that line expressions obey lexer-provided region bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptLineBodyTest {

    /**
     * Verifies that punctuation beginning a following line remains outside the expression.
     */
    @Test
    @DisplayName("line-body punctuation never becomes an expression continuation")
    void leavesFollowingLineUntouched() {
        assertBody("check c = f\n(x) = 1\n", XiniKind.NAME_EXPR, "f");
        assertBody("check c = f\n[sec]\n", XiniKind.NAME_EXPR, "f");
        assertBody("check c = f\n.y = 1\n", XiniKind.NAME_EXPR, "f");
    }

    /**
     * Verifies that a lexically continued bracket expression may cross a physical line.
     */
    @Test
    @DisplayName("a bracket continuation stays inside one line body")
    void acceptsBracketContinuation() {
        assertBody("check c = (x\n + y)\nk = 1\n", XiniKind.PAREN_EXPR, "(x\n + y)");
    }

    /**
     * Verifies that the final non-EOF token can carry the line-region ending flag.
     */
    @Test
    @DisplayName("a line body can end at end of input")
    void acceptsEndOfInputBound() {
        assertBody("check c = x", XiniKind.NAME_EXPR, "x");
    }

    /**
     * Parses one line body and checks its exclusive lexical bound.
     *
     * @param source complete driver source
     * @param bodyKind expected outer expression kind
     * @param bodyText exact expression source
     */
    private static void assertBody(@NotNull final String source, @NotNull final XiniKind bodyKind,
                                   @NotNull final String bodyText) {
        final ParsedLine parsed = parse(source);
        final SyntaxNode body = descendant(parsed.tree().root(), bodyKind);

        assertThat(parsed.tokens().flags(parsed.flaggedToken()) & XiniLexer.REGION_END).isNotZero();
        assertThat(body.text()).isEqualTo(bodyText);
        assertThat(body.range().end()).isLessThanOrEqualTo(parsed.tokens().end(parsed.flaggedToken()));
        assertThat(parsed.positionAfterBody()).isEqualTo(nextSignificant(parsed.tokens(), parsed.flaggedToken() + 1));
    }

    /**
     * Tokenizes and parses one check-header body with the package-private line-body entry.
     *
     * @param source complete driver source
     * @return parsed tree, tokens and observed bounds
     */
    @NotNull
    private static ParsedLine parse(@NotNull final String source) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("line-body.xini", source));
        final TokenBuffer tokens = Tokenizer.tokenize(unit, XiniKind.VOCABULARY, XiniLexer.xini().lexer(),
                LexOptions.defaults().withInitialModes(XiniLexer.xini().initialModes()));
        final int flagged = firstRegionEnd(tokens);
        final AtomicInteger position = new AtomicInteger(-1);
        final Language base = XiniLanguage.xini().language();
        final Language language = base.toBuilder().tree(XiniKind.FILE, parser -> parser, parser -> {
            parser.bump();
            parser.bump();
            parser.bump();
            final int start = parser.currentIndex();
            final LineContext line = new LineContext(parser);
            new ExpressionRules(parser, line, parser.options().maxNesting())
                    .lineBody(start, flagged + 1, false);
            position.set(parser.currentIndex());
            while (!parser.atEof()) {
                parser.bump();
            }
        }).build();
        final SyntaxTree tree = language.parse(tokens, Diagnostics.create(), Cancellation.NONE);
        return new ParsedLine(tokens, tree, flagged, position.get());
    }

    /**
     * Finds the first descendant with one declaration kind.
     *
     * @param root tree root
     * @param kind expected kind
     * @return first matching descendant
     * @throws AssertionError if the tree has no matching node
     */
    @NotNull
    private static SyntaxNode descendant(@NotNull final SyntaxNode root, @NotNull final XiniKind kind) {
        for (final SyntaxNode node : root.descendants()) {
            if (node.kind().equals(kind.kind())) {
                return node;
            }
        }
        throw new AssertionError("line body has no " + kind.name());
    }

    /**
     * Locates the first token carrying the lexer-provided line-region ending flag.
     *
     * @param tokens complete token buffer
     * @return raw token index
     * @throws AssertionError if no token carries the ending flag
     */
    private static int firstRegionEnd(@NotNull final TokenBuffer tokens) {
        for (int index = 0; index < tokens.size(); index++) {
            if ((tokens.flags(index) & XiniLexer.REGION_END) != 0) {
                return index;
            }
        }
        throw new AssertionError("test input has no region-ending token");
    }

    /**
     * Finds the next significant raw token at or behind a position.
     *
     * @param tokens complete token buffer
     * @param start first candidate index
     * @return next non-trivia index, or the final EOF index
     */
    private static int nextSignificant(@NotNull final TokenBuffer tokens, final int start) {
        for (int index = start; index < tokens.size(); index++) {
            if (!tokens.kind(index).isTrivia()) {
                return index;
            }
        }
        return tokens.size() - 1;
    }

    /**
     * Captures the line parser's observable bounds.
     *
     * @param tokens token input
     * @param tree parsed syntax tree
     * @param flaggedToken token carrying the end flag
     * @param positionAfterBody parser position after the line-body call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ParsedLine(@NotNull TokenBuffer tokens, @NotNull SyntaxTree tree, int flaggedToken,
                              int positionAfterBody) {
    }
}
