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

import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IElementType;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.List;

/**
 * The tokens of a tree in the order of the text, with its blanks and comments.
 *
 * <p>The tokens touch each other, none is empty, and together they are the text. Neighbouring blanks and line ends are
 * one token, as the platform expects it. The exception is a place between two blanks where the parser has a token
 * without a character: a node may begin or end there, so the blanks stay apart.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniTreeLexer
 */
final class XiniTreeTokens {

    /**
     * Type of each token; the rest of the array is unused.
     */
    @NotNull
    private final IElementType @NotNull [] types;

    /**
     * End of each token; the rest of the array is unused.
     */
    private final int @NotNull [] ends;

    /**
     * Number of tokens.
     */
    private final int size;

    /**
     * Takes the collected tokens.
     *
     * @param types type of each token
     * @param ends end of each token
     * @param size number of tokens
     */
    private XiniTreeTokens(@NotNull final IElementType @NotNull [] types, final int @NotNull [] ends, final int size) {
        this.types = types;
        this.ends = ends;
        this.size = size;
    }

    /**
     * Collects the tokens of a tree.
     *
     * @param root root of the tree
     * @return its tokens
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    static XiniTreeTokens of(@NotNull final SyntaxNode root) {
        final Collector collector = new Collector();
        XiniTreeWalk.walk(root.green(), collector);
        return new XiniTreeTokens(collector.types, collector.ends, collector.size);
    }

    /**
     * Returns the number of tokens.
     *
     * @return zero for an empty text
     */
    int size() {
        return this.size;
    }

    /**
     * Returns the type of a token.
     *
     * @param index position of the token
     * @return its type
     */
    @NotNull
    IElementType type(final int index) {
        return this.types[index];
    }

    /**
     * Returns the start of a token.
     *
     * @param index position of the token, or {@link #size()} for the end of the text
     * @return the offset of its first character
     */
    int start(final int index) {
        return index == 0 ? 0 : this.ends[index - 1];
    }

    /**
     * Returns the end of a token.
     *
     * @param index position of the token
     * @return the offset after its last character
     */
    int end(final int index) {
        return this.ends[index];
    }

    /**
     * Collects tokens and joins blanks.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Collector implements XiniTreeWalk.Visitor {

        /**
         * Type of each token so far.
         */
        @NotNull
        private IElementType @NotNull [] types = new IElementType[256];

        /**
         * End of each token so far.
         */
        private int @NotNull [] ends = new int[256];

        /**
         * Number of tokens so far.
         */
        private int size;

        /**
         * Offset after the last token.
         */
        private int offset;

        /**
         * Whether a blank may join the token before it.
         */
        private boolean joins;

        /**
         * Does nothing, because the tokens do not depend on the nodes.
         *
         * @param kind kind of the node
         */
        @Override
        public void enter(@NotNull final SyntaxKind kind) {
        }

        /**
         * Adds a token with its blanks and comments.
         *
         * @param token token of the tree
         */
        @Override
        public void token(@NotNull final GreenToken token) {
            this.addAll(token.leadingTrivia());
            this.add(token.kind(), token.tokenText().length());
            this.addAll(token.trailingTrivia());
        }

        /**
         * Does nothing, because the tokens do not depend on the nodes.
         */
        @Override
        public void leave() {
        }

        /**
         * Adds the blanks and comments on one side of a token.
         *
         * @param trivia blanks and comments in the order of the text
         */
        private void addAll(@NotNull final List<GreenTrivia> trivia) {
            for (final GreenTrivia piece : trivia) {
                this.add(piece.kind(), piece.text().length());
            }
        }

        /**
         * Adds a piece of text, or joins it to the blank before it.
         *
         * @param kind kind of the piece
         * @param length number of its characters
         */
        private void add(@NotNull final SyntaxKind kind, final int length) {
            if (length == 0) {
                this.joins = false;
                return;
            }
            this.offset += length;
            final IElementType type = XiniElementTypes.of(kind);
            final boolean blank = type == TokenType.WHITE_SPACE;
            if (blank && this.joins) {
                this.ends[this.size - 1] = this.offset;
                return;
            }
            if (this.size == this.ends.length) {
                this.types = Arrays.copyOf(this.types, this.size * 2);
                this.ends = Arrays.copyOf(this.ends, this.size * 2);
            }
            this.types[this.size] = type;
            this.ends[this.size] = this.offset;
            this.size++;
            this.joins = blank;
        }
    }
}
