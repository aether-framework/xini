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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies cached token-limit detection for parser recovery state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LineContextTest {

    /**
     * Checks that repeated recovery checks reuse the first token-diagnostic lookup.
     */
    @Test
    @DisplayName("token-limit detection reads attached diagnostics once per parse")
    void cachesTokenLimitDetection() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("p.ini", "k = [1, 2, 3, 4, 5, 6]\n"));
        final XiniParseOptions options = XiniParseOptions.defaults()
                .withLimits(SyntaxLimits.defaults().withMaxTokens(7));
        final TokenBuffer tokens = XiniLanguage.xini(options).language().tokenize(unit, Cancellation.NONE);
        final AtomicInteger diagnosticReads = new AtomicInteger();
        final Parser parser = Parser.create(new CountingInput(tokens, diagnosticReads), ParseOptions.tree(),
                Diagnostics.create());
        final LineContext context = new LineContext(parser);
        final int readsBefore = diagnosticReads.get();

        assertThat(context.truncated()).isTrue();
        final int readsAfterFirstCheck = diagnosticReads.get();
        assertThat(context.truncated()).isTrue();

        assertThat(readsAfterFirstCheck).isEqualTo(readsBefore + 1);
        assertThat(diagnosticReads).hasValue(readsAfterFirstCheck);
    }

    /**
     * Delegates token access while counting reads of the complete diagnostic sequence.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingInput implements TokenInput {

        /**
         * Token source whose values this wrapper exposes.
         */
        @NotNull
        private final TokenBuffer delegate;

        /**
         * Counter incremented for every diagnostics-sequence lookup.
         */
        @NotNull
        private final AtomicInteger diagnosticReads;

        /**
         * Creates a counting wrapper around one immutable token buffer.
         *
         * @param delegate token source to expose
         * @param diagnosticReads counter to increment for diagnostics reads
         * @throws NullPointerException if an argument is {@code null}
         */
        private CountingInput(@NotNull final TokenBuffer delegate, @NotNull final AtomicInteger diagnosticReads) {
            this.delegate = delegate;
            this.diagnosticReads = diagnosticReads;
        }

        /**
         * Returns the wrapped vocabulary.
         *
         * @return the wrapped vocabulary
         */
        @NotNull
        @Override
        public Vocabulary vocabulary() {
            return this.delegate.vocabulary();
        }

        /**
         * Returns the wrapped token count.
         *
         * @return the wrapped token count
         */
        @Override
        public int size() {
            return this.delegate.size();
        }

        /**
         * Returns the wrapped token kind.
         *
         * @param index raw token index
         * @return the token kind at {@code index}
         */
        @NotNull
        @Override
        public SyntaxKind kind(final int index) {
            return this.delegate.kind(index);
        }

        /**
         * Returns the wrapped token flags.
         *
         * @param index raw token index
         * @return flags at {@code index}
         */
        @Override
        public int flags(final int index) {
            return this.delegate.flags(index);
        }

        /**
         * Returns the wrapped source-unit identifier.
         *
         * @param index raw token index
         * @return source-unit identifier at {@code index}
         */
        @Override
        public int unitId(final int index) {
            return this.delegate.unitId(index);
        }

        /**
         * Returns the wrapped token start.
         *
         * @param index raw token index
         * @return inclusive start at {@code index}
         */
        @Override
        public int start(final int index) {
            return this.delegate.start(index);
        }

        /**
         * Returns the wrapped token end.
         *
         * @param index raw token index
         * @return exclusive end at {@code index}
         */
        @Override
        public int end(final int index) {
            return this.delegate.end(index);
        }

        /**
         * Returns the wrapped token spelling.
         *
         * @param index raw token index
         * @return exact token spelling at {@code index}
         */
        @NotNull
        @Override
        public String text(final int index) {
            return this.delegate.text(index);
        }

        /**
         * Returns the wrapped diagnostics after incrementing the read counter.
         *
         * @return diagnostics in token order
         */
        @NotNull
        @Override
        public List<Diagnostic> diagnostics() {
            this.diagnosticReads.incrementAndGet();
            return this.delegate.diagnostics();
        }
    }
}
