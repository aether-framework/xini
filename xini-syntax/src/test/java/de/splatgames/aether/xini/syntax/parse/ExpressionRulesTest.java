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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.grammar.Pratt;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the shared expression precedence declarations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExpressionRulesTest {

    @Test
    @DisplayName("the condition operator table contains exactly its restricted token alphabet")
    void conditionOperatorAlphabetIsClosed() {
        assertThat(ExpressionRules.CONDITION_OPERATORS.operatorTokens().toList())
                .extracting(SyntaxKind::name)
                .containsExactly("EQUALS", "LT", "GT", "EQ_EQ", "BANG_EQ", "LT_EQ", "BANG", "AMP_AMP",
                        "PIPE_PIPE", "GT_EQ");
    }

    @Test
    @DisplayName("the script and complete tables expose the same operator alphabet")
    void scriptOperatorAlphabetMatchesCompleteTable() {
        assertThat(ExpressionRules.SCRIPT_OPERATORS.operatorTokens().toList())
                .containsExactlyElementsOf(ExpressionRules.OPERATORS.operatorTokens().toList());
    }

    @Test
    @DisplayName("the complete operator table groups expressions by precedence and associativity")
    void groupsExpressionsFromTheCompleteTable() {
        assertThat(expression("a + b * c")).isEqualTo("""
                FILE@0..14
                  KW_IF@0..3 "#if"
                  BINARY_EXPR@4..13
                    LITERAL_EXPR@4..5
                      IDENT@4..5 "a"
                    PLUS@6..7 "+"
                    BINARY_EXPR@8..13
                      LITERAL_EXPR@8..9
                        IDENT@8..9 "b"
                      STAR@10..11 "*"
                      LITERAL_EXPR@12..13
                        IDENT@12..13 "c"
                  EOF@14..14 ""
                """);
        assertThat(expression("a | b & c")).contains("""
                  BINARY_EXPR@4..13
                    LITERAL_EXPR@4..5
                      IDENT@4..5 "a"
                    PIPE@6..7 "|"
                    BINARY_EXPR@8..13
                      LITERAL_EXPR@8..9
                        IDENT@8..9 "b"
                      AMP@10..11 "&"
                      LITERAL_EXPR@12..13
                        IDENT@12..13 "c"
                """);
        assertThat(expression("a << 1 + 2")).contains("""
                  BINARY_EXPR@4..14
                    LITERAL_EXPR@4..5
                      IDENT@4..5 "a"
                    SHL@6..8 "<<"
                    BINARY_EXPR@9..14
                      LITERAL_EXPR@9..10
                        INT_LITERAL@9..10 "1"
                      PLUS@11..12 "+"
                      LITERAL_EXPR@13..14
                        INT_LITERAL@13..14 "2"
                """);
        assertThat(expression("a ?? b || c")).contains("""
                  BINARY_EXPR@4..15
                    LITERAL_EXPR@4..5
                      IDENT@4..5 "a"
                    QUESTION_QUESTION@6..8 "??"
                    BINARY_EXPR@9..15
                      LITERAL_EXPR@9..10
                        IDENT@9..10 "b"
                      PIPE_PIPE@11..13 "||"
                      LITERAL_EXPR@14..15
                        IDENT@14..15 "c"
                """);
        assertThat(expression("a ?? b ?? c")).contains("""
                  BINARY_EXPR@4..15
                    LITERAL_EXPR@4..5
                      IDENT@4..5 "a"
                    QUESTION_QUESTION@6..8 "??"
                    BINARY_EXPR@9..15
                      LITERAL_EXPR@9..10
                        IDENT@9..10 "b"
                      QUESTION_QUESTION@11..13 "??"
                      LITERAL_EXPR@14..15
                        IDENT@14..15 "c"
                """);
        assertThat(expression("a >> b")).contains("SHR@6..8");
    }

    @Test
    @DisplayName("shared precedence levels remain distinct and descending")
    void levelsAreStable() {
        assertThat(new int[]{ExpressionRules.PREFIX_LEVEL, ExpressionRules.MULTIPLICATIVE_LEVEL,
                ExpressionRules.ADDITIVE_LEVEL, ExpressionRules.SHIFT_LEVEL, ExpressionRules.BIT_AND_LEVEL,
                ExpressionRules.BIT_XOR_LEVEL, ExpressionRules.BIT_OR_LEVEL, ExpressionRules.COMPARISON_LEVEL,
                ExpressionRules.AND_LEVEL, ExpressionRules.OR_LEVEL, ExpressionRules.COALESCE_LEVEL})
                .containsExactly(12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2);
    }

    /**
     * Parses one expression behind a conditional keyword with a test atom that accepts words and integers.
     *
     * @param expression expression source without its directive prefix
     * @return the deterministic expression tree dump
     */
    @NotNull
    private static String expression(@NotNull final String expression) {
        final String text = "#if " + expression + "\n";
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("expression.xini", text));
        final TokenBuffer tokens = Tokenizer.tokenize(unit, XiniKind.VOCABULARY, XiniLexer.xini().lexer(),
                LexOptions.defaults().withInitialModes(XiniLexer.xini().initialModes()));
        return Objects.requireNonNull(Parsing.parseTree(tokens, XiniKind.FILE.kind(), ParseOptions.tree(),
                Diagnostics.create(), parser -> parser, parser -> {
                    parser.bump();
                    Pratt.expression(parser, ExpressionRules.OPERATORS, ExpressionRulesTest::atom);
                }).events(), "events").dump();
    }

    /**
     * Builds a literal expression node for the test atom's two supported token kinds.
     *
     * @param parser parser positioned at one candidate operand
     * @return completed literal node, or {@code null} when no supported operand begins here
     */
    @Nullable
    private static CompletedMarker atom(@NotNull final de.splatgames.aether.nodes.parse.Parser parser) {
        if (parser.current() != XiniKind.IDENT.kind() && parser.current() != XiniKind.INT_LITERAL.kind()) {
            return null;
        }
        final Marker marker = parser.open();
        parser.bump();
        return marker.complete(XiniKind.LITERAL_EXPR.kind());
    }
}
