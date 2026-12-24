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

package de.splatgames.aether.xini.intellij.lang;

import com.intellij.lexer.LexerBase;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Function;

/**
 * Hands the tokens of a tree to the platform.
 *
 * <p>The lexer cannot start in the middle of a text: whatever part it gets is a complete text of its own.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniEditorLexer
 */
final class XiniTreeLexer extends LexerBase {

    /**
     * Makes the tokens of a complete text.
     */
    @NotNull
    private final Function<@NotNull CharSequence, @NotNull XiniTreeTokens> source;

    /**
     * Text that holds the part to split.
     */
    @NotNull
    private CharSequence buffer = "";

    /**
     * Start of the part to split.
     */
    private int bufferStart;

    /**
     * End of the part to split.
     */
    private int bufferEnd;

    /**
     * Tokens of the part, or {@code null} before the first start.
     */
    @Nullable
    private XiniTreeTokens tokens;

    /**
     * Position of the current token.
     */
    private int index;

    /**
     * Creates a lexer.
     *
     * @param source makes the tokens of a complete text
     * @throws NullPointerException if {@code source} is {@code null}
     */
    XiniTreeLexer(@NotNull final Function<@NotNull CharSequence, @NotNull XiniTreeTokens> source) {
        this.source = Objects.requireNonNull(source, "source");
    }

    /**
     * Starts with a complete text.
     *
     * @param newBuffer text that holds the part to split
     * @param startOffset start of the part
     * @param endOffset end of the part
     * @param initialState state from an earlier run, always zero
     */
    @Override
    public void start(@NotNull final CharSequence newBuffer, final int startOffset, final int endOffset,
                      final int initialState) {
        this.buffer = newBuffer;
        this.bufferStart = startOffset;
        this.bufferEnd = endOffset;
        this.tokens = this.source.apply(startOffset == 0 && endOffset == newBuffer.length() ? newBuffer
                : newBuffer.subSequence(startOffset, endOffset));
        this.index = 0;
    }

    /**
     * Returns the state, which the lexer does not have.
     *
     * @return zero
     */
    @Override
    public int getState() {
        return 0;
    }

    /**
     * Returns the type of the current token.
     *
     * @return the type, or {@code null} at the end
     */
    @Override
    @Nullable
    public IElementType getTokenType() {
        return this.tokens == null || this.index == this.tokens.size() ? null : this.tokens.type(this.index);
    }

    /**
     * Returns the start of the current token.
     *
     * @return the offset of its first character
     */
    @Override
    public int getTokenStart() {
        return this.tokens == null ? 0 : this.bufferStart + this.tokens.start(this.index);
    }

    /**
     * Returns the end of the current token.
     *
     * @return the offset after its last character
     */
    @Override
    public int getTokenEnd() {
        return this.tokens == null || this.index == this.tokens.size() ? this.bufferEnd
                : this.bufferStart + this.tokens.end(this.index);
    }

    /**
     * Moves to the next token, or stays at the end.
     */
    @Override
    public void advance() {
        if (this.tokens != null && this.index < this.tokens.size()) {
            this.index++;
        }
    }

    /**
     * Returns the text that holds the part to split.
     *
     * @return the text of the last start
     */
    @Override
    @NotNull
    public CharSequence getBufferSequence() {
        return this.buffer;
    }

    /**
     * Returns the end of the part to split.
     *
     * @return the offset after its last character
     */
    @Override
    public int getBufferEnd() {
        return this.bufferEnd;
    }
}
