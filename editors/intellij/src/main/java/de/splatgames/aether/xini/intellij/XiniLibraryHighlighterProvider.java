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

package de.splatgames.aether.xini.intellij;

import com.intellij.lexer.Lexer;
import com.intellij.lexer.LexerBase;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.PlainTextLanguage;
import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase;
import com.intellij.openapi.fileTypes.SyntaxHighlighterProvider;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Colours the texts of the XINI library from their index, with the colours {@link XiniColors} gives the server's tokens.
 *
 * <p>Every other file gets no highlighter here and keeps the one it has: the files of a project are coloured by the
 * language server.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniLibraryIndex
 */
public final class XiniLibraryHighlighterProvider implements SyntaxHighlighterProvider {

    /**
     * Creates the extension-point implementation.
     */
    public XiniLibraryHighlighterProvider() {
    }

    /**
     * Creates the highlighter of a library text.
     *
     * @param fileType type the platform asks for
     * @param project project of the editor, or {@code null}
     * @param file file to colour, or {@code null} when there is only a type
     * @return the highlighter, or {@code null} for a file that is no library text or has no index
     */
    @Override
    @Nullable
    public SyntaxHighlighter create(@NotNull final FileType fileType, @Nullable final Project project,
                                    @Nullable final VirtualFile file) {
        final String address = file == null ? null : XiniLibrary.address(file);
        final XiniLibraryIndex index = address == null ? null : XiniLibraryIndex.of(address);
        return index == null ? null : new Highlighter(index);
    }

    /**
     * Gives each token of the index its colour.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    static final class Highlighter extends SyntaxHighlighterBase {

        /**
         * Element type of text without a colour.
         */
        @NotNull
        static final IElementType PLAIN = new IElementType("XINI_LIBRARY_TEXT", PlainTextLanguage.INSTANCE);

        /**
         * One element type for each colour. The platform has a limited supply of them, so none is created later.
         */
        @NotNull
        private static final @Unmodifiable Map<TextAttributesKey, IElementType> TYPES = types();

        /**
         * Colour of each element type of {@link #TYPES}.
         */
        @NotNull
        private static final @Unmodifiable Map<IElementType, TextAttributesKey> KEYS = keys();

        /**
         * Index of the text.
         */
        @NotNull
        private final XiniLibraryIndex index;

        /**
         * Creates the highlighter of one text.
         *
         * @param index index of the text
         * @throws NullPointerException if {@code index} is {@code null}
         */
        Highlighter(@NotNull final XiniLibraryIndex index) {
            this.index = Objects.requireNonNull(index, "index");
        }

        /**
         * Creates the element types.
         *
         * @return an unmodifiable map from each colour to its type
         */
        @NotNull
        private static @Unmodifiable Map<TextAttributesKey, IElementType> types() {
            final Map<TextAttributesKey, IElementType> types = new HashMap<>();
            for (final TextAttributesKey key : XiniColors.ALL) {
                types.put(key, new IElementType(key.getExternalName() + "_LIBRARY", PlainTextLanguage.INSTANCE));
            }
            return Map.copyOf(types);
        }

        /**
         * Inverts {@link #TYPES}.
         *
         * @return an unmodifiable map from each type to its colour
         */
        @NotNull
        private static @Unmodifiable Map<IElementType, TextAttributesKey> keys() {
            final Map<IElementType, TextAttributesKey> keys = new HashMap<>();
            TYPES.forEach((@NotNull final TextAttributesKey key, @NotNull final IElementType type) ->
                    keys.put(type, key));
            return Map.copyOf(keys);
        }

        /**
         * Returns the element type of a token.
         *
         * @param token token of the index
         * @return the type of its colour, or {@link #PLAIN} when XINI has no colour for it
         * @throws NullPointerException if {@code token} is {@code null}
         */
        @NotNull
        static IElementType typeOf(@NotNull final XiniLibraryIndex.Token token) {
            final TextAttributesKey key = XiniColors.forToken(token.type(), token.modifiers());
            return key == null ? PLAIN : TYPES.getOrDefault(key, PLAIN);
        }

        /**
         * Creates a lexer that replays the tokens of the index.
         *
         * @return a new lexer
         */
        @Override
        @NotNull
        public Lexer getHighlightingLexer() {
            return new Replay(this.index);
        }

        /**
         * Returns the colour of an element type.
         *
         * @param type type from the lexer
         * @return the colour, or an empty array for text without one
         */
        @Override
        public @NotNull TextAttributesKey @NotNull [] getTokenHighlights(@NotNull final IElementType type) {
            return pack(KEYS.get(type));
        }
    }

    /**
     * Replays the tokens of an index and fills the gaps between them with plain text.
     *
     * <p>The tokens cover the requested part without a gap or an overlap, wherever it begins. A buffer with another text
     * than the indexed one is a single plain token. The lexer has no state, so the platform may start it anywhere.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Replay extends LexerBase {

        /**
         * Index of the text.
         */
        @NotNull
        private final XiniLibraryIndex index;

        /**
         * Tokens to replay, empty when the buffer holds another text.
         */
        @NotNull
        private @Unmodifiable List<XiniLibraryIndex.Token> tokens = List.of();

        /**
         * Text the platform asked to split.
         */
        @NotNull
        private CharSequence buffer = "";

        /**
         * End of the requested part.
         */
        private int bufferEnd;

        /**
         * Position in {@link #tokens} of the first one that ends after {@link #start}.
         */
        private int next;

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
         * Creates a lexer for one text.
         *
         * @param index index of the text
         */
        private Replay(@NotNull final XiniLibraryIndex index) {
            this.index = index;
        }

        /**
         * Starts at any offset of a buffer.
         *
         * @param newBuffer complete text
         * @param startOffset first offset to split
         * @param endOffset offset after the last one
         * @param initialState state from an earlier run, always zero
         */
        @Override
        public void start(@NotNull final CharSequence newBuffer, final int startOffset, final int endOffset,
                          final int initialState) {
            this.buffer = newBuffer;
            this.bufferEnd = endOffset;
            this.tokens = this.index.matches(newBuffer) ? this.index.tokens() : List.of();
            this.next = 0;
            this.end = startOffset;
            this.advance();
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
         * Moves to the next token of the index or to the plain text before it.
         */
        @Override
        public void advance() {
            this.start = this.end;
            if (this.start >= this.bufferEnd) {
                this.type = null;
                return;
            }
            while (this.next < this.tokens.size() && this.tokens.get(this.next).end() <= this.start) {
                this.next++;
            }
            if (this.next == this.tokens.size()) {
                this.type = Highlighter.PLAIN;
                this.end = this.bufferEnd;
                return;
            }
            final XiniLibraryIndex.Token token = this.tokens.get(this.next);
            final boolean inside = token.start() <= this.start;
            this.type = inside ? Highlighter.typeOf(token) : Highlighter.PLAIN;
            this.end = Math.min(this.bufferEnd, inside ? token.end() : token.start());
        }

        /**
         * Returns the text the platform asked to split.
         *
         * @return the complete text
         */
        @Override
        @NotNull
        public CharSequence getBufferSequence() {
            return this.buffer;
        }

        /**
         * Returns the end of the requested part.
         *
         * @return the offset after its last character
         */
        @Override
        public int getBufferEnd() {
            return this.bufferEnd;
        }
    }
}
