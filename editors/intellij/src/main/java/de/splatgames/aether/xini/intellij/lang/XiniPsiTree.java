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

import com.intellij.lang.ASTNode;
import com.intellij.lang.PsiBuilder;
import com.intellij.lang.WhitespacesAndCommentsBinder;
import com.intellij.psi.tree.IElementType;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Builds the platform's tree from a tree of the parser.
 *
 * <p>The platform moves the edges of a node over the blanks and comments beside them. Each edge therefore says how many
 * of them it wants behind itself, unless the platform's choice is the parser's already.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniTreeReplay
 */
final class XiniPsiTree implements XiniTreeReplay.Sink {

    /**
     * Builder that has the tokens of the same tree.
     */
    @NotNull
    private final PsiBuilder builder;

    /**
     * Tokens of the tree.
     */
    @NotNull
    private final XiniTreeTokens tokens;

    /**
     * Nodes that have not ended.
     */
    @NotNull
    private final Deque<Open> open = new ArrayDeque<>();

    /**
     * Position of the first token that starts at the last edge or behind it.
     */
    private int edge;

    /**
     * Position of the first token from {@link #edge} on that is neither white space nor a comment.
     */
    private int solid;

    /**
     * Creates the receiver of one tree.
     *
     * @param builder builder that has the tokens of the tree
     * @param tokens tokens of the tree
     */
    private XiniPsiTree(@NotNull final PsiBuilder builder, @NotNull final XiniTreeTokens tokens) {
        this.builder = builder;
        this.tokens = tokens;
    }

    /**
     * Builds the tree of a file.
     *
     * <p>The root of the parser and the blanks and comments around it lie inside one more node, which carries them to
     * the file.
     *
     * @param builder builder at its first token, whose tokens are {@code tokens}
     * @param root root of the parser's tree
     * @param tokens tokens of the same tree
     * @param file type of the surrounding node
     * @return the surrounding node
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static ASTNode build(@NotNull final PsiBuilder builder, @NotNull final SyntaxNode root,
                         @NotNull final XiniTreeTokens tokens, @NotNull final IElementType file) {
        final PsiBuilder.Marker surrounding = builder.mark();
        XiniTreeReplay.play(root, new XiniPsiTree(builder, tokens));
        while (!builder.eof()) {
            builder.advanceLexer();
        }
        surrounding.done(file);
        return builder.getTreeBuilt();
    }

    /**
     * Begins a node.
     *
     * @param kind kind of the node
     * @param start offset of its first character
     */
    @Override
    public void open(@NotNull final SyntaxKind kind, final int start) {
        this.moveTo(start);
        this.open.push(new Open(this.builder.mark(), kind, this.solid == this.edge ? null : this.behind()));
    }

    /**
     * Adds a token, unless the platform adds it by itself because it is a comment or white space.
     *
     * @param kind kind of the token
     */
    @Override
    public void token(@NotNull final SyntaxKind kind) {
        if (!XiniElementTypes.isBetweenTokens(XiniElementTypes.of(kind))) {
            this.builder.advanceLexer();
        }
    }

    /**
     * Ends the node begun last.
     *
     * @param end offset after its last character
     */
    @Override
    public void close(final int end) {
        this.moveTo(end);
        final Open node = this.open.pop();
        node.marker().done(XiniElementTypes.of(node.kind()));
        final boolean usual = this.edge == 0
                || !XiniElementTypes.isBetweenTokens(this.tokens.type(this.edge - 1));
        if (node.left() != null || !usual) {
            node.marker().setCustomEdgeTokenBinders(node.left(), usual ? null : this.behind());
        }
    }

    /**
     * Moves to the tokens at an edge.
     *
     * @param offset offset of the edge, never before the last one
     */
    private void moveTo(final int offset) {
        while (this.tokens.start(this.edge) < offset) {
            this.edge++;
        }
        this.solid = Math.max(this.solid, this.edge);
        while (this.solid < this.tokens.size()
                && XiniElementTypes.isBetweenTokens(this.tokens.type(this.solid))) {
            this.solid++;
        }
    }

    /**
     * Describes the current edge by what lies between it and the next token.
     *
     * @return a binder that leaves the same number of blanks and comments behind the edge
     */
    @NotNull
    private WhitespacesAndCommentsBinder behind() {
        return new Behind(this.solid - this.edge);
    }

    /**
     * A node that has not ended.
     *
     * @param marker beginning of the node in the builder
     * @param kind kind of the node
     * @param left binder of its beginning, or {@code null} when it begins with a token as usual
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Open(@NotNull PsiBuilder.Marker marker, @NotNull SyntaxKind kind,
                        @Nullable WhitespacesAndCommentsBinder left) {
    }

    /**
     * Leaves a number of blanks and comments behind an edge.
     *
     * @param count number of blanks and comments between the edge and the next token
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Behind(int count) implements WhitespacesAndCommentsBinder {

        /**
         * Places the edge.
         *
         * @param between types of the blanks and comments the edge may move over; the last one touches the next token
         * @param atStreamEdge whether the text begins or ends here, not used
         * @param texts texts of the blanks and comments, not used
         * @return the number of blanks and comments before the edge
         */
        @Override
        public int getEdgePosition(@NotNull final List<? extends IElementType> between, final boolean atStreamEdge,
                                   @NotNull final TokenTextGetter texts) {
            return Math.max(0, between.size() - this.count);
        }
    }
}
