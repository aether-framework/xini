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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenStream;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes script-region lexing against losslessness and token-boundary invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptRulesFuzzTest {

    /**
     * Maximum decoded bytes retained in one ordinary fuzz execution.
     */
    private static final int MAX_BYTES = 512;

    /**
     * Checks every generated computed script for lossless nonempty tokens and valid ending flags.
     *
     * @param data arbitrary fuzz bytes
     */
    @FuzzTest
    @DisplayName("script lexer invariants hold for bounded arbitrary input")
    void scriptLexerInvariants(@NotNull final byte[] data) {
        final int length = Math.min(data.length, MAX_BYTES);
        final String body = new String(data, 0, length, StandardCharsets.UTF_8);
        for (int end = 0; end <= body.length(); end++) {
            for (final String text : scriptForms(body.substring(0, end))) {
                final LexOptions normal = LexerSupport.xiniOptions();
                final LexOptions depthOne = normal.withMaxModeDepth(1);
                final LexOptions depthTwo = normal.withMaxModeDepth(2);
                final LexOptions depthThree = normal.withMaxModeDepth(3);
                this.verify(text, LexerSupport.xiniTokens(text, normal), normal);
                this.verify(text, LexerSupport.xiniTokens(text, depthOne), depthOne);
                this.verify(text, LexerSupport.xiniTokens(text, depthTwo), depthTwo);
                this.verify(text, LexerSupport.xiniTokens(text, depthThree), depthThree);
            }
        }
    }

    /**
     * Places arbitrary script text in every form that starts a script frame.
     *
     * @param body arbitrary script body text
     * @return forms that exercise value, head, line-body and block regions
     */
    @NotNull
    private static String[] scriptForms(@NotNull final String body) {
        return new String[]{
                "key = ${ " + body + " }",
                "fn generated() = " + body + "\n",
                "fn generated() { " + body + " }\n",
                "check generated = " + body + "\n",
                "script { " + body + " }\n"
        };
    }

    /**
     * Checks losslessness, UTF-16 boundaries and end signals for one lexical result.
     *
     * @param text source text given to the lexer
     * @param tokens complete lexer output
     * @param options options used to produce {@code tokens}
     */
    private void verify(@NotNull final String text,
                        @NotNull final TokenBuffer tokens,
                        @NotNull final LexOptions options) {
        final StringBuilder rebuilt = new StringBuilder(text.length());
        int previous = -1;
        for (int index = 0; index < tokens.size(); index++) {
            final XiniKind kind = XiniKind.of(tokens.kind(index));
            assertThat(tokens.start(index)).isGreaterThan(previous);
            this.assertNotSplitSurrogate(text, tokens.start(index));
            this.assertNotSplitSurrogate(text, tokens.end(index));
            if (kind != XiniKind.EOF) {
                assertThat(tokens.text(index)).isNotEmpty();
                rebuilt.append(tokens.text(index));
            }
            if ((tokens.flags(index) & XiniLexer.REGION_END) != 0) {
                assertThat(kind == XiniKind.SCRIPT_CLOSE || kind == XiniKind.R_BRACE || kind == XiniKind.NEWLINE
                        || tokens.end(index) == text.length()).isTrue();
            }
            assertThat((tokens.flags(index) & TokenFlags.MALFORMED) == 0 || kind != XiniKind.EOF).isTrue();
            previous = tokens.start(index);
        }
        assertThat(rebuilt.toString()).isEqualTo(text);
        this.verifyModesAndRestarts(text, tokens, options);
    }

    /**
     * Checks region-frame limits, base-frame line starts and every restartable suffix.
     *
     * @param text source text given to the lexer
     * @param tokens complete lexer output
     * @param options options used to produce {@code tokens}
     */
    private void verifyModesAndRestarts(@NotNull final String text, @NotNull final TokenBuffer tokens,
                                        @NotNull final LexOptions options) {
        final XiniLexer lexer = XiniLexer.xini();
        final TokenStream stream = Tokenizer.stream(LexerSupport.unit(text), XiniKind.VOCABULARY, lexer.lexer(),
                options);
        boolean firstNonBlank = true;
        boolean header = true;
        int index = 0;
        while (stream.advance()) {
            final XiniKind kind = XiniKind.of(stream.kind());
            assertThat(stream.modes().depth()).isLessThanOrEqualTo(options.maxModeDepth());
            assertThat(stream.modes().frames().getFirst()).isEqualTo(new XiniMode.Line(header));
            if (options.maxModeDepth() == LexOptions.DEFAULT_MAX_MODE_DEPTH && stream.modes().isBase()
                    && kind != XiniKind.WHITESPACE && kind != XiniKind.NEWLINE && kind != XiniKind.EOF) {
                assertThat(firstNonBlank).isTrue();
            }
            if (stream.modes().isBase() && kind != XiniKind.WHITESPACE && kind != XiniKind.NEWLINE
                    && kind != XiniKind.BYTE_ORDER_MARK && kind != XiniKind.EOF) {
                header = false;
            }
            if (stream.isRestartable()) {
                this.verifyRestart(text, tokens, index, stream, options);
            }
            if (kind == XiniKind.NEWLINE) {
                firstNonBlank = true;
            } else if (kind != XiniKind.WHITESPACE && kind != XiniKind.EOF) {
                firstNonBlank = false;
            }
            index++;
        }
    }

    /**
     * Compares a suffix relexed from one reported restart point with the original tokens.
     *
     * @param text complete source text
     * @param tokens complete original token buffer
     * @param index raw index of the restartable token
     * @param stream stream positioned at that token
     * @param originalOptions options used to produce the original tokens
     */
    private void verifyRestart(@NotNull final String text, @NotNull final TokenBuffer tokens, final int index,
                               @NotNull final TokenStream stream, @NotNull final LexOptions originalOptions) {
        final LexOptions options = originalOptions.withRange(stream.start(), LexOptions.TO_END)
                .withInitialModes(stream.modes());
        final TokenBuffer suffix = LexerSupport.xiniTokens(text, options);
        for (int suffixIndex = 0; suffixIndex < suffix.size(); suffixIndex++) {
            final int originalIndex = index + suffixIndex;
            assertThat(originalIndex).isLessThan(tokens.size());
            assertThat(suffix.kind(suffixIndex)).isEqualTo(tokens.kind(originalIndex));
            assertThat(suffix.start(suffixIndex)).isEqualTo(tokens.start(originalIndex));
            assertThat(suffix.end(suffixIndex)).isEqualTo(tokens.end(originalIndex));
            assertThat(suffix.flags(suffixIndex) & TokenFlags.LEXER_SETTABLE)
                    .isEqualTo(tokens.flags(originalIndex) & TokenFlags.LEXER_SETTABLE);
        }
        assertThat(index + suffix.size()).isEqualTo(tokens.size());
    }

    /**
     * Rejects a token boundary between the two units of a valid surrogate pair.
     *
     * @param text source text containing the boundary
     * @param offset token boundary in UTF-16 units
     */
    private void assertNotSplitSurrogate(@NotNull final String text, final int offset) {
        if (offset > 0 && offset < text.length()) {
            assertThat(Character.isHighSurrogate(text.charAt(offset - 1))
                    && Character.isLowSurrogate(text.charAt(offset))).isFalse();
        }
    }
}
