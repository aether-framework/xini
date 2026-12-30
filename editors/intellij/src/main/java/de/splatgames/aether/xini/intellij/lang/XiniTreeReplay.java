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

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Plays the nodes of a tree with the ranges the parser gave them.
 *
 * <p>A node reaches from the start of its first token to the end of its last one, so the blanks and comments around it
 * stay outside. A token without a character counts for that range, although it is not played itself. A node without any
 * token is empty; it stands at the start of the token that follows inside the same surrounding node, otherwise at the
 * end of the token before it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniTreeTokens
 */
final class XiniTreeReplay implements XiniTreeWalk.Visitor {

    /**
     * Receiver of the nodes and tokens.
     */
    @NotNull
    private final Sink sink;

    /**
     * Beginnings and ends of nodes, the latter as {@code null}, whose offset is that of the next token.
     */
    @NotNull
    private final List<@Nullable SyntaxKind> waiting = new ArrayList<>();

    /**
     * Number of begun nodes in {@link #waiting} that have not ended there.
     */
    private int waitingOpen;

    /**
     * Offset after the last token and its blanks and comments.
     */
    private int offset;

    /**
     * End of the last token without the blanks and comments behind it.
     */
    private int lastEnd;

    /**
     * Creates the visitor of one tree.
     *
     * @param sink receiver of the nodes and tokens
     */
    private XiniTreeReplay(@NotNull final Sink sink) {
        this.sink = sink;
    }

    /**
     * Plays a tree.
     *
     * <p>The offsets the sink receives never decrease. Blanks, comments that belong to no node, and tokens without a
     * character are left out.
     *
     * @param root root of the tree
     * @param sink receiver of the nodes and tokens
     * @throws NullPointerException if an argument is {@code null}
     */
    static void play(@NotNull final SyntaxNode root, @NotNull final Sink sink) {
        final XiniTreeReplay replay = new XiniTreeReplay(sink);
        XiniTreeWalk.walk(root.green(), replay);
        replay.flush(replay.lastEnd);
    }

    /**
     * Remembers the beginning of a node until its first token is known.
     *
     * @param kind kind of the node
     */
    @Override
    public void enter(@NotNull final SyntaxKind kind) {
        this.waiting.add(kind);
        this.waitingOpen++;
    }

    /**
     * Plays a token after everything that begins or ends with it.
     *
     * @param token token with its blanks and comments
     */
    @Override
    public void token(@NotNull final GreenToken token) {
        final int start = this.offset + token.leadingLength();
        this.flush(start);
        this.offset += token.textLength();
        this.lastEnd = this.offset - token.trailingLength();
        if (this.lastEnd > start) {
            this.sink.token(token.kind());
        }
    }

    /**
     * Ends the node begun last, at once when it has a token.
     */
    @Override
    public void leave() {
        if (this.waitingOpen > 0) {
            this.waiting.add(null);
            this.waitingOpen--;
            return;
        }
        this.flush(this.lastEnd);
        this.sink.close(this.lastEnd);
    }

    /**
     * Plays the waiting beginnings and ends.
     *
     * @param position offset they all have
     */
    private void flush(final int position) {
        for (final SyntaxKind kind : this.waiting) {
            if (kind == null) {
                this.sink.close(position);
            } else {
                this.sink.open(kind, position);
            }
        }
        this.waiting.clear();
        this.waitingOpen = 0;
    }

    /**
     * Receives the nodes and tokens of a tree in the order of the text.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    interface Sink {

        /**
         * Begins a node.
         *
         * @param kind kind of the node
         * @param start offset of its first character
         */
        void open(@NotNull SyntaxKind kind, int start);

        /**
         * Adds the next token of the text to the node begun last.
         *
         * @param kind kind of the token
         */
        void token(@NotNull SyntaxKind kind);

        /**
         * Ends the node begun last.
         *
         * @param end offset after its last character
         */
        void close(int end);
    }
}
