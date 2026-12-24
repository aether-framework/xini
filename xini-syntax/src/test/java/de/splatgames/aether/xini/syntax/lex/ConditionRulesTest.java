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

import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenStream;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the line-local lexer subset used by conditional expressions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConditionRulesTest {

    @Test
    @DisplayName("condition lines use script words numbers strings and operators")
    void scansConditionSubset() {
        final TokenBuffer tokens = LexerSupport.xiniTokens("#if xini.impl >= 1 && !defined('x')\n");

        assertThat(LexerSupport.compact(tokens)).isEqualTo("KW_IF<#if> WS< > IDENT<xini> DOT<.> IMPL<impl> "
                + "WS< > GT<>> EQUALS<=> WS< > INT_LITERAL<1> WS< > AMP_AMP<&&> WS< > BANG<!> "
                + "IDENT<defined> L_PAREN<(> RAW_STRING<'x'> R_PAREN<)> NL<\\u000A>");
        assertThat(tokens.diagnostics()).isEmpty();
    }

    @Test
    @DisplayName("condition frames preserve spacing and leave to the line base at a terminator")
    void retainsConditionFrameState() {
        final TokenStream stream = Tokenizer.stream(LexerSupport.unit("#if A # note\n"), XiniKind.VOCABULARY,
                XiniLexer.xini().lexer(), LexerSupport.xiniOptions());
        final java.util.ArrayList<String> observed = new java.util.ArrayList<>();

        while (stream.advance()) {
            observed.add(XiniKind.of(stream.kind()).name() + " " + stream.modes().top());
        }

        assertThat(observed).containsExactly(
                "KW_IF Line[header=true, cuts=0, groups=0]", "WHITESPACE Condition[spaced=false]",
                "IDENT Condition[spaced=true]", "WHITESPACE Condition[spaced=false]",
                "HASH_COMMENT Condition[spaced=true]", "NEWLINE Condition[spaced=false]",
                "EOF Line[header=true, cuts=0, groups=1]");
    }

    @Test
    @DisplayName("condition comments require a separating blank")
    void enforcesCommentSpacing() {
        final TokenBuffer separated = LexerSupport.xiniTokens("#if A ; note\n");
        final TokenBuffer joined = LexerSupport.xiniTokens("#if A; note\n");

        assertThat(LexerSupport.compact(separated))
                .isEqualTo("KW_IF<#if> WS< > IDENT<A> WS< > SEMI_COMMENT<; note> NL<\\u000A>");
        assertThat(joined.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI1720");
        assertThat(LexerSupport.compact(joined)).contains("ERROR_TOKEN<; note>");
    }

    @Test
    @DisplayName("unspaced comments and multiline raw strings become condition errors")
    void rejectsUnspacedAndMultilineForms() {
        final TokenBuffer hash = LexerSupport.xiniTokens("#if A#x\n");
        final TokenBuffer slash = LexerSupport.xiniTokens("#if A /* c\n");
        final TokenBuffer rawBlock = LexerSupport.xiniTokens("#if '''\n");

        assertThat(hash.diagnostics()).extracting(diagnostic -> diagnostic.code().id()).containsExactly("XINI1720");
        assertThat(slash.diagnostics()).extracting(diagnostic -> diagnostic.code().id()).containsExactly("XINI1720");
        assertThat(rawBlock.diagnostics()).extracting(diagnostic -> diagnostic.code().id()).containsExactly("XINI1720");
        assertThat(LexerSupport.compact(rawBlock)).contains("ERROR_TOKEN<'''>", "NL<\\u000A>");
    }

    @Test
    @DisplayName("condition stray characters describe printable and Unicode reasons")
    void reportsStrayCharacterReasons() {
        final TokenBuffer dollar = LexerSupport.xiniTokens("#if $\n");
        final TokenBuffer nonAscii = LexerSupport.xiniTokens("#if  \n");

        assertThat(LexerSupport.diagnostics(dollar))
                .isEqualTo("XINI1720@4..5 this condition is not valid: unexpected character `$`");
        assertThat(LexerSupport.diagnostics(nonAscii))
                .isEqualTo("XINI1720@4..5 this condition is not valid: unexpected character U+00A0");
    }

    @Test
    @DisplayName("condition controls retain their lexer-owned diagnostics")
    void preservesControlDiagnostics() {
        final TokenBuffer format = LexerSupport.xiniTokens("#if " + Character.toString(0x202E) + "\n");
        final TokenBuffer control = LexerSupport.xiniTokens("#if \u0001\n");

        assertThat(format.diagnostics()).extracting(diagnostic -> diagnostic.code().id()).containsExactly("XINI0013");
        assertThat(control.diagnostics()).extracting(diagnostic -> diagnostic.code().id()).containsExactly("XINI0011");
    }

    @Test
    @DisplayName("script literal and operator token rows remain available in conditions")
    void scansLiteralAndOperatorRows() {
        final TokenBuffer tokens = LexerSupport.xiniTokens("#if 1.5 30s 10MiB 60t 017 match _ >= > =\n");

        assertThat(LexerSupport.compact(tokens)).isEqualTo("KW_IF<#if> WS< > FLOAT_LITERAL<1.5> WS< > "
                + "DURATION_LITERAL<30s> WS< > SIZE_LITERAL<10MiB> WS< > UNIT_LITERAL<60t> WS< > "
                + "INT_LITERAL<017> WS< > MATCH<match> WS< > UNDERSCORE<_> WS< > GT<>> EQUALS<=> WS< > "
                + "GT<>> WS< > EQUALS<=> NL<\\u000A>");
        assertThat(tokens.diagnostics()).extracting(diagnostic -> diagnostic.code().id()).containsExactly("XINI2010");
    }

    @Test
    @DisplayName("a refused condition frame push leaves the line lexer usable")
    void handlesRefusedConditionFramePush() {
        final TokenBuffer tokens = LexerSupport.xiniTokens("#if A == 1\n#endif\n",
                LexerSupport.xiniOptions().withMaxModeDepth(1));

        assertThat(tokens.diagnostics()).extracting(diagnostic -> diagnostic.code().id()).containsExactly("AN0107");
        assertThat(LexerSupport.compact(tokens)).startsWith("KW_IF<#if> WS< > KEY_TEXT<A>");
    }

    @Test
    @DisplayName("script comments and text blocks become one line-local error token")
    void rejectsMultilineForms() {
        final TokenBuffer comment = LexerSupport.xiniTokens("#if A // note\nkey = 1\n");
        final TokenBuffer block = LexerSupport.xiniTokens("#if \"\"\"open\nkey = 1\n");

        assertThat(comment.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI1720");
        assertThat(block.diagnostics()).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI1720");
        assertThat(LexerSupport.compact(block)).contains("NL<\\u000A> KEY_TEXT<key>");
    }

    @Test
    @DisplayName("a rejected condition comment has no interpolation diagnostic")
    void doesNotScanRejectedConditionCommentForInterpolation() {
        final TokenBuffer tokens = LexerSupport.xiniTokens("#if A // a\\{b}\n");

        assertThat(LexerSupport.diagnostics(tokens))
                .isEqualTo("XINI1720@6..7 this condition is not valid: "
                        + "a comment on a directive line starts with `;` or `#` after a blank");
    }
}
