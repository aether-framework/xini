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
import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IElementType;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.TokenStream;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import de.splatgames.aether.xini.syntax.lex.XiniMode;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Splits the text of an editor and can start again at the beginning of most lines.
 *
 * <p>The platform goes back from a changed place to the last token with state zero and starts there. State zero
 * therefore marks exactly the tokens before which XINI's lexer remembers nothing. Inside a script or a value of several
 * lines there is no such token.
 *
 * <p>Documentation comments are always recognised, whatever version the text names, so changing the version leaves no
 * stale tokens below. A file without the extension {@code .xini} is XINI only as long as its first lines say so. For
 * such a file only the first token has state zero, because each change may turn the whole text into the other language.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniTreeLexer
 */
public final class XiniEditorLexer extends LexerBase {

    /**
     * State of a token where the lexer can start.
     */
    private static final int RESTARTABLE = 0;

    /**
     * State of every other token.
     */
    private static final int INSIDE = 1;

    /**
     * What the lexer remembers at the beginning of a line below the header.
     */
    @NotNull
    private static final ModeStack LINE = ModeStack.of(new XiniMode.Line(false));

    /**
     * Name of the file.
     */
    @NotNull
    private final String name;

    /**
     * Lexer that fits every text of the file, or {@code null} when the text decides.
     */
    @Nullable
    private final XiniLexer fixed;

    /**
     * Text to split.
     */
    @NotNull
    private CharSequence buffer = "";

    /**
     * End of the part to split.
     */
    private int bufferEnd;

    /**
     * Tokens of the text, or {@code null} before the first start and after the last token.
     */
    @Nullable
    private TokenStream stream;

    /**
     * Start of the current token.
     */
    private int start;

    /**
     * End of the current token.
     */
    private int end;

    /**
     * Type of the current token, or {@code null} at the end.
     */
    @Nullable
    private IElementType type;

    /**
     * Creates the lexer of one file.
     *
     * @param name name of the file, whose extension counts when the text has no version marker
     * @param library whether the file belongs to the XINI library
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public XiniEditorLexer(@NotNull final String name, final boolean library) {
        this.name = Objects.requireNonNull(name, "name");
        this.fixed = library ? XiniLexer.library() : level("", name) == XiniLevel.XINI ? XiniLexer.xiniDocs() : null;
    }

    /**
     * Returns the language level of a text.
     *
     * @param text complete text
     * @param name name of its file
     * @return the level that the marker in the text or else the extension of the name gives it
     */
    @NotNull
    private static XiniLevel level(@NotNull final String text, @NotNull final String name) {
        return XiniLanguage.detectLevel(SourceText.of(name, text), null, name).level();
    }

    /**
     * Starts at the beginning of a text or at a token with state zero.
     *
     * @param newBuffer complete text
     * @param startOffset offset of the first token
     * @param endOffset offset after the last character to split
     * @param initialState state of the first token
     */
    @Override
    public void start(@NotNull final CharSequence newBuffer, final int startOffset, final int endOffset,
                      final int initialState) {
        final String text = newBuffer.toString();
        final XiniLexer lexer = this.fixed != null ? this.fixed
                : level(text, this.name) == XiniLevel.XINI ? XiniLexer.xiniDocs() : XiniLexer.ini(XiniProfile.INI_1);
        this.buffer = newBuffer;
        this.bufferEnd = endOffset;
        this.end = startOffset;
        this.stream = Tokenizer.stream(SourceUnit.standalone(SourceText.of(this.name, text)), XiniKind.VOCABULARY,
                lexer.lexer(), LexOptions.defaults()
                        .withRange(startOffset, endOffset)
                        .withInitialModes(startOffset == 0 ? lexer.initialModes() : LINE));
        this.advance();
    }

    /**
     * Reports whether the platform may start at the current token later.
     *
     * @return zero when it may or when there is no token, otherwise one
     */
    @Override
    public int getState() {
        if (this.start == 0 || this.type == null) {
            return RESTARTABLE;
        }
        return this.fixed != null && this.stream != null && this.stream.isRestartable() ? RESTARTABLE : INSIDE;
    }

    /**
     * Returns the type of the current token.
     *
     * @return the type, or {@code null} at the end
     */
    @Override
    @Nullable
    public IElementType getTokenType() {
        return this.type;
    }

    /**
     * Returns the start of the current token.
     *
     * @return the offset of its first character
     */
    @Override
    public int getTokenStart() {
        return this.start;
    }

    /**
     * Returns the end of the current token.
     *
     * @return the offset after its last character
     */
    @Override
    public int getTokenEnd() {
        return this.end;
    }

    /**
     * Moves to the next token that has a character.
     *
     * <p>The platform needs a token for every character. Where XINI's lexer gives up before the end, which only its
     * limit for the number of tokens can cause, the rest is one unknown token.
     */
    @Override
    public void advance() {
        this.start = this.end;
        while (this.stream != null && this.stream.advance()) {
            if (this.stream.end() > this.start && !this.stream.kind().isEof()) {
                this.type = XiniElementTypes.of(this.stream.kind());
                this.end = this.stream.end();
                return;
            }
        }
        this.stream = null;
        this.type = this.start < this.bufferEnd ? TokenType.BAD_CHARACTER : null;
        this.end = this.bufferEnd;
    }

    /**
     * Returns the text to split.
     *
     * @return the complete text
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
