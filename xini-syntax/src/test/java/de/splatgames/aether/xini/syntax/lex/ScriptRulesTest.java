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

package de.splatgames.aether.xini.syntax.lex;

import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies script frames through the complete XINI lexer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptRulesTest {

    @Test
    @DisplayName("computed values use script tokens and flag their close")
    void computedValueTokens() {
        final TokenBuffer tokens = LexerSupport.xiniTokens("a = ${ 1 + 2 }");

        assertThat(LexerSupport.compact(tokens)).isEqualTo(
                "KEY_TEXT<a> WS< > EQUALS<=> WS< > SCRIPT_OPEN<${> WS< > INT_LITERAL<1> WS< > "
                        + "PLUS<+> WS< > INT_LITERAL<2> WS< > SCRIPT_CLOSE<}>");
        assertThat(tokens.flags(tokens.size() - 2) & XiniLexer.REGION_END).isNotZero();
        assertThat(LexerSupport.diagnostics(tokens)).isEmpty();
    }

    @Test
    @DisplayName("braces inside strings and comments do not close a region")
    void bracesInsideOpaqueTokens() {
        final TokenBuffer string = LexerSupport.xiniTokens("a = ${ \"}\" }");
        final TokenBuffer comment = LexerSupport.xiniTokens("a = ${ 1 /* } */ + 2 }");

        assertThat(LexerSupport.compact(string)).contains("STRING<\"}\"> WS< > SCRIPT_CLOSE<}>");
        assertThat(LexerSupport.compact(comment)).contains("BLOCK_COMMENT</* } */>")
                .endsWith("WS< > SCRIPT_CLOSE<}>");
    }

    @Test
    @DisplayName("only heads and line bodies count parentheses and brackets")
    void nonCountingRegionsIgnoreParenthesesAndBrackets() {
        final TokenBuffer value = LexerSupport.xiniTokens("a = ${ ) }");
        final TokenBuffer block = LexerSupport.xiniTokens("script {\n ] \n}");
        final TokenBuffer interpolation = LexerSupport.xiniTokens("a = ${ \"x\\{ ) }\" }");
        final TokenBuffer composite = LexerSupport.xiniTokens("l = [${ [1 }]");

        assertThat(LexerSupport.compact(value)).endsWith("R_PAREN<)> WS< > SCRIPT_CLOSE<}>");
        assertThat(LexerSupport.compact(block)).endsWith("R_BRACE<}>");
        assertThat(LexerSupport.compact(interpolation)).contains("R_PAREN<)> WS< > INTERPOLATION_CLOSE<}>");
        assertThat(LexerSupport.compact(composite)).contains("SCRIPT_OPEN<${> WS< > L_BRACKET<[> INT_LITERAL<1>")
                .contains("WS< > SCRIPT_CLOSE<}> R_BRACKET<]>");
    }

    @Test
    @DisplayName("script item lookahead distinguishes keywords from ordinary keys")
    void itemKeywordPatterns() {
        assertThat(LexerSupport.compact(LexerSupport.xiniTokens("fn area() = 1\n")))
                .startsWith("KW_FN<fn> WS< > IDENT<area>")
                .endsWith("INT_LITERAL<1> NL<\\u000A>");
        assertThat(LexerSupport.compact(LexerSupport.xiniTokens("check ok = true\n")))
                .startsWith("KW_CHECK<check> WS< > IDENT<ok>");
        assertThat(LexerSupport.compact(LexerSupport.xiniTokens("script { }")))
                .isEqualTo("KW_SCRIPT<script> WS< > L_BRACE<{> WS< > R_BRACE<}>");
        assertThat(LexerSupport.compact(LexerSupport.xiniTokens("fn = 1\ncheck ok == 1\nscript = on")))
                .doesNotContain("KW_FN", "KW_CHECK", "KW_SCRIPT");
    }

    @Test
    @DisplayName("mut stays a configuration word unless it precedes a function item")
    void mutStaysContextualOutsideFunctionItems() {
        final TokenBuffer assignment = LexerSupport.xiniTokens("mut = 1");
        final TokenBuffer malformedFunction = LexerSupport.xiniTokens("mut fn = 1");
        final TokenBuffer malformedCheck = LexerSupport.xiniTokens("mut check c = 1");

        assertThat(LexerSupport.compact(assignment)).doesNotContain("KW_MUT", "KW_FN", "KW_CHECK");
        assertThat(LexerSupport.compact(malformedFunction)).doesNotContain("KW_MUT", "KW_FN", "KW_CHECK");
        assertThat(LexerSupport.compact(malformedCheck)).startsWith("KEY_TEXT<mut> WS< > KW_CHECK<check>")
                .doesNotContain("KW_MUT", "KW_FN");
    }

    @Test
    @DisplayName("single-expression and block endings carry the region-end flag")
    void itemEndFlags() {
        final TokenBuffer line = LexerSupport.xiniTokens("fn f() = 1\n");
        final TokenBuffer block = LexerSupport.xiniTokens("fn f() {\n}\n");
        final TokenBuffer eof = LexerSupport.xiniTokens("check ok = true");

        assertThat(flaggedKinds(line)).isEqualTo("NEWLINE");
        assertThat(flaggedKinds(block)).isEqualTo("R_BRACE");
        assertThat(flaggedKinds(eof)).isEqualTo("TRUE");
    }

    @Test
    @DisplayName("a nested script opener in a head preserves the head frame")
    void nestedScriptOpenerInHeadPreservesHeadFrame() {
        final TokenBuffer tokens = LexerSupport.xiniTokens("fn f() ${ }\nb = 1");

        assertThat(LexerSupport.compact(tokens)).contains("ERROR_TOKEN<${> WS< > R_BRACE<}> NL<\\u000A>");
        assertThat(flaggedKinds(tokens)).isEqualTo("NEWLINE");
    }

    @Test
    @DisplayName("templates isolate interpolation braces")
    void templateTokens() {
        final TokenBuffer tokens = LexerSupport.xiniTokens("a = ${ \"a\\{ \"}\" }b\" }");

        assertThat(LexerSupport.compact(tokens)).contains(
                "TEMPLATE_START<\"> TEMPLATE_TEXT<a> INTERPOLATION_OPEN<\\{> WS< > STRING<\"}\"> WS< > "
                        + "INTERPOLATION_CLOSE<}> TEMPLATE_TEXT<b> TEMPLATE_END<\">");
        assertThat(LexerSupport.diagnostics(tokens)).isEmpty();
    }

    @Test
    @DisplayName("tuple indexes are decimal integers directly after dots")
    void tupleIndexes() {
        final TokenBuffer direct = LexerSupport.xiniTokens("a = ${ t.0.1 }");
        final TokenBuffer spaced = LexerSupport.xiniTokens("a = ${ t. 0.1 }");

        assertThat(LexerSupport.compact(direct)).contains(
                "IDENT<t> DOT<.> INT_LITERAL<0> DOT<.> INT_LITERAL<1>");
        assertThat(LexerSupport.compact(spaced)).contains("IDENT<t> DOT<.> WS< > FLOAT_LITERAL<0.1>");
    }

    @Test
    @DisplayName("number scanning respects the lexed range")
    void numbersRespectLexedRange() {
        final LexOptions options = LexerSupport.xiniOptions().withRange(0, 8);
        final TokenBuffer duration = LexerSupport.xiniTokens("a = ${ 12s }", options);
        final TokenBuffer malformed = LexerSupport.xiniTokens("a = ${ 1x2 }", options);

        assertThat(LexerSupport.compact(duration)).endsWith("WS< > INT_LITERAL<1>");
        assertThat(LexerSupport.diagnostics(duration)).isEmpty();
        assertThat(LexerSupport.compact(malformed)).endsWith("WS< > INT_LITERAL<1>");
        assertThat(LexerSupport.diagnostics(malformed)).isEmpty();
    }

    @Test
    @DisplayName("number scanning records the lookahead used for classification")
    void numbersRecordClassificationLookahead() {
        final LexOptions options = LexerSupport.xiniOptions().withLookahead(true);
        final TokenBuffer tokens = LexerSupport.xiniTokens("a = ${ 1 }", options);

        assertThat(tokens.lookaheadEnd(6)).isEqualTo(9);
    }

    @Test
    @DisplayName("script lexical errors have XINI codes and fixed spans")
    void lexicalErrors() {
        final TokenBuffer hash = LexerSupport.xiniTokens("a = ${ # c }");
        final TokenBuffer nested = LexerSupport.xiniTokens("a = ${ ${x} }");
        final TokenBuffer number = LexerSupport.xiniTokens("a = ${ 017 }");
        final TokenBuffer character = LexerSupport.xiniTokens("a = ${ $x }");
        final TokenBuffer semicolon = LexerSupport.xiniTokens("fn f() = 1;\n");
        final TokenBuffer literal = LexerSupport.xiniTokens("a = ${ \"");
        final TokenBuffer continuation = LexerSupport.xiniTokens("fn f() = 1\n+ 2");
        final TokenBuffer flowControl = LexerSupport.xiniTokens("a = ${ \"" + Character.toString(0x202E) + "\" }");
        final TokenBuffer composite = LexerSupport.xiniTokens("a = [${ 1 }]");

        assertThat(LexerSupport.diagnostics(hash)).startsWith("XINI2004@7..8");
        assertThat(LexerSupport.diagnostics(nested)).startsWith("XINI2007@7..9");
        assertThat(LexerSupport.diagnostics(number)).startsWith("XINI2010@7..10");
        assertThat(LexerSupport.diagnostics(character)).startsWith("XINI2017@7..8");
        assertThat(LexerSupport.diagnostics(semicolon)).startsWith("XINI2005@10..11");
        assertThat(LexerSupport.diagnostics(literal)).startsWith("XINI2009@7..8");
        assertThat(LexerSupport.diagnostics(continuation)).startsWith("XINI2012@11..12");
        assertThat(LexerSupport.diagnostics(flowControl)).startsWith("XINI2013@8..9");
        assertThat(LexerSupport.diagnostics(composite)).startsWith("XINI2016@5..7");
    }

    @Test
    @DisplayName("stray script errors do not add text-flow diagnostics")
    void strayScriptErrorsDoNotAddTextFlowDiagnostics() {
        final TokenBuffer betweenTokens = LexerSupport.xiniTokens("a = ${ x" + Character.toString(0x202E) + "y }");
        final TokenBuffer followingStray = LexerSupport.xiniTokens("a = ${ 1 ~" + Character.toString(0x202E) + " }");

        assertThat(LexerSupport.diagnostics(betweenTokens)).startsWith("XINI2017@8..9").doesNotContain("XINI2013");
        assertThat(LexerSupport.diagnostics(followingStray)).startsWith("XINI2017@9..10").doesNotContain("XINI2013");
    }

    @Test
    @DisplayName("configuration strings and bare values reject script-shaped embedding")
    void configurationEmbeddingDiagnostics() {
        final TokenBuffer string = LexerSupport.xiniTokens("a = \"x\\{y}\"");
        final TokenBuffer bare = LexerSupport.xiniTokens("a = x${ 1 }");

        assertThat(LexerSupport.diagnostics(string)).startsWith("XINI2008@6..8");
        assertThat(LexerSupport.diagnostics(bare)).startsWith("XINI2003@5..7");
        assertThat(LexerSupport.flags(bare, 4) & TokenFlags.MALFORMED).isZero();
    }

    @Test
    @Timeout(60)
    @DisplayName("adjacent malformed number candidates do not rescan their tail")
    void malformedNumberCandidatesRemainLinear() {
        final String text = "a = ${ " + "1..".repeat(100_000) + "1 }";

        final TokenBuffer tokens = LexerSupport.xiniTokens(text);

        assertThat(tokens.diagnostics()).isEmpty();
        assertThat(tokens.size()).isGreaterThan(200_000);
    }

    @Test
    @Timeout(60)
    @DisplayName("many interpolations remain linear enough to finish")
    void manyInterpolationsFinish() {
        final StringBuilder text = new StringBuilder("a = ${ \"");
        for (int index = 0; index < 100_000; index++) {
            text.append("x\\{1}");
        }
        text.append("\" }");

        final TokenBuffer tokens = LexerSupport.xiniTokens(text.toString());

        assertThat(tokens.diagnostics()).isEmpty();
        assertThat(tokens.flags(tokens.size() - 2) & XiniLexer.REGION_END).isNotZero();
    }

    /**
     * Renders kinds carrying the region-end flag in token order.
     *
     * @param tokens complete token buffer
     * @return space-separated declaration names
     */
    @NotNull
    private static String flaggedKinds(@NotNull final TokenBuffer tokens) {
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < tokens.size(); index++) {
            if ((tokens.flags(index) & XiniLexer.REGION_END) != 0) {
                if (!result.isEmpty()) {
                    result.append(' ');
                }
                result.append(XiniKind.of(tokens.kind(index)).name());
            }
        }
        return result.toString();
    }
}
