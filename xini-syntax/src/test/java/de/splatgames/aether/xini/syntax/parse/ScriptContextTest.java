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

import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import de.splatgames.aether.xini.syntax.lex.XiniMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.function.BiConsumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the bounded bracket table and active-region operations used by script rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptContextTest {

    /**
     * Verifies balanced and crossed bracket families by raw token index.
     */
    @Test
    @DisplayName("the bracket table pairs balanced families and ends a crossed opener at the bracket around it")
    void matchesBracketFamilies() {
        inspect("([])", (context, tokens) -> {
            assertThat(context.closer(0)).isEqualTo(3);
            assertThat(context.closer(1)).isEqualTo(2);
            assertThat(context.closer(2)).isEqualTo(1);
            assertThat(context.closer(3)).isZero();
        });
        inspect("([)]", (context, tokens) -> {
            assertThat(context.closer(0)).isEqualTo(2);
            assertThat(context.closes(2, 0)).isTrue();
            assertThat(context.closer(1)).isEqualTo(2);
            assertThat(context.closes(2, 1)).isFalse();
            assertThat(context.closer(2)).isZero();
            assertThat(context.closer(3)).isEqualTo(-1);
        });
    }

    /**
     * Verifies that narrowing hides a closer and widening restores the original boundary.
     */
    @Test
    @DisplayName("nested bounds return EOF at the closer and restore the containing region")
    void narrowsAndWidens() {
        inspect("(a)b", (context, tokens) -> {
            assertThat(context.kind()).isEqualTo(XiniKind.L_PAREN);
            final int previous = context.narrow(2);
            assertThat(context.kindAt(2)).isEqualTo(XiniKind.EOF);
            assertThat(context.next(1)).isEqualTo(2);
            context.widen(previous);
            assertThat(context.kindAt(2)).isEqualTo(XiniKind.R_PAREN);
            assertThat(context.kindAt(tokens.size() - 1)).isEqualTo(XiniKind.EOF);
        });
    }

    /**
     * Verifies linear completion on a large adversarial crossed-family sequence.
     */
    @Test
    @Timeout(60)
    @DisplayName("the match pass remains linear for one hundred thousand crossed bracket pairs")
    void largeCrossedSequenceIsLinear() {
        final String text = "(".repeat(100_000) + "]".repeat(100_000);
        inspect(text, (context, tokens) -> {
            assertThat(context.closer(0)).isEqualTo(-1);
            assertThat(context.closer(99_999)).isEqualTo(-1);
            assertThat(context.closer(100_000)).isEqualTo(-1);
            assertThat(context.closer(199_999)).isEqualTo(-1);
        });
    }

    /**
     * Tokenizes one line-body region and exposes its active context to an assertion callback.
     *
     * @param text script source
     * @param assertion context and token assertion
     */
    private static void inspect(@NotNull final String text,
                                @NotNull final BiConsumer<ScriptContext, TokenBuffer> assertion) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("context.xini", text));
        final LexOptions options = LexOptions.defaults().withInitialModes(
                ModeStack.of(new XiniMode.Script(XiniMode.Script.Region.LINE_BODY, 0)));
        final TokenBuffer tokens = Tokenizer.tokenize(unit, XiniKind.VOCABULARY, XiniLexer.xini().lexer(), options);
        final ParseResult<Void> parsed = Parsing.parse(
                tokens, parser -> new Harness(parser, new ScriptContext(parser, new LineContext(parser))),
                harness -> {
                    harness.context().enter(0, tokens.size() - 1);
                    assertion.accept(harness.context(), tokens);
                    harness.context().leave();
                    while (!harness.parser().atEof()) {
                        harness.parser().bump();
                    }
                    return null;
                });
        assertThat(parsed.aborted()).isFalse();
    }

    /**
     * Carries the parser and context through a value-mode parser callback.
     *
     * @param parser active parser
     * @param context script context bound to the parser
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Harness(@NotNull Parser parser, @NotNull ScriptContext context) {
    }
}
