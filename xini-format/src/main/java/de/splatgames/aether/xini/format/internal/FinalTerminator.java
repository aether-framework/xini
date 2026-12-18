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

package de.splatgames.aether.xini.format.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Protects unterminated token forms from absorbing a formatter-added final line terminator.
 *
 * <p>The last UTF-16 unit is located in token or trivia coordinates. Text blocks, error tokens and block-style comments
 * that cover it keep the exact end of input; every other non-empty formatted file may receive the canonical final
 * terminator. An unterminated script region that reaches the end of input keeps the exact end too: it is reported
 * differently once a terminator follows it. Operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class FinalTerminator {

    /**
     * Prevents construction of the stateless operation container.
     *
     * @throws AssertionError always
     */
    private FinalTerminator() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports whether a root layout may end with a generated line terminator.
     *
     * @param tree lossless input tree
     * @param cancellation token checked while locating the last represented unit
     * @return {@code false} only when an unterminated sensitive token or comment covers the final unit
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @Contract(pure = true)
    public static boolean allows(@NotNull final SyntaxTree tree, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(cancellation, "cancellation");
        final int length = tree.textLength();
        if (length == 0) {
            return false;
        }
        SyntaxToken token = tree.root().lastToken();
        while (token != null) {
            cancellation.checkCancelled();
            final SyntaxKind covering = coveringKind(token, length);
            if (covering != null) {
                final XiniKind kind = XiniKind.of(covering);
                return !unclosedAtEnd(tree, cancellation)
                        && kind != XiniKind.TEXT_BLOCK
                        && kind != XiniKind.RAW_TEXT_BLOCK
                        && kind != XiniKind.ERROR_TOKEN
                        && kind != XiniKind.BLOCK_COMMENT
                        && kind != XiniKind.DOC_COMMENT;
            }
            token = token.previousToken();
        }
        return true;
    }

    /**
     * Reports whether an unterminated computed value ends at the end of input.
     *
     * <p>The walk follows the last child of each node down the right edge of the tree, so it visits one node per level
     * and polls cancellation for each.
     *
     * <p>A computed value whose last token is not the closing bracket is an unterminated script region; the parser
     * reports it by diagnostic only, and a generated terminator behind it would change that diagnostic.
     *
     * @param tree lossless input tree
     * @param cancellation token checked on every level
     * @return {@code true} when an unclosed computed value on the right edge ends at the text length
     */
    @Contract(pure = true)
    private static boolean unclosedAtEnd(@NotNull final SyntaxTree tree, @NotNull final Cancellation cancellation) {
        final int length = tree.textLength();
        SyntaxNode node = tree.root();
        while (node != null) {
            cancellation.checkCancelled();
            final XiniKind kind = XiniKind.of(node.kind());
            if (node.range().end() == length && unclosedComputed(node, kind)) {
                return true;
            }
            SyntaxNode next = null;
            for (int index = node.elementCount() - 1; index >= 0 && next == null; index--) {
                if (node.element(index) instanceof final SyntaxNode child) {
                    next = child;
                }
            }
            node = next;
        }
        return false;
    }

    /**
     * Reports whether a node is a computed value that does not end with its closing bracket.
     *
     * @param node node to inspect
     * @param kind kind of the node
     * @return {@code true} for a computed value whose region is not closed
     */
    @Contract(pure = true)
    private static boolean unclosedComputed(@NotNull final SyntaxNode node, @NotNull final XiniKind kind) {
        if (kind != XiniKind.COMPUTED_VALUE) {
            return false;
        }
        final SyntaxToken last = node.lastToken();
        return last == null || XiniKind.of(last.kind()) != XiniKind.SCRIPT_CLOSE;
    }

    /**
     * Finds the kind of a token or one of its trivia pieces that covers the final input unit.
     *
     * @param token token to inspect
     * @param length complete text length
     * @return covering kind, or {@code null} when this token ends earlier
     */
    @Nullable
    @Contract(pure = true)
    private static SyntaxKind coveringKind(@NotNull final SyntaxToken token, final int length) {
        final List<SyntaxTrivia> trailing = token.trailingTrivia();
        for (int index = trailing.size() - 1; index >= 0; index--) {
            final SyntaxTrivia trivia = trailing.get(index);
            if (coversLast(trivia.range(), length)) {
                return trivia.kind();
            }
        }
        if (coversLast(token.range(), length)) {
            return token.kind();
        }
        final List<SyntaxTrivia> leading = token.leadingTrivia();
        for (int index = leading.size() - 1; index >= 0; index--) {
            final SyntaxTrivia trivia = leading.get(index);
            if (coversLast(trivia.range(), length)) {
                return trivia.kind();
            }
        }
        return null;
    }

    /**
     * Reports whether a non-empty range includes the final UTF-16 unit.
     *
     * @param range candidate range
     * @param length complete text length
     * @return {@code true} when {@code length - 1} lies in the range
     */
    @Contract(pure = true)
    private static boolean coversLast(@NotNull final TextRange range, final int length) {
        return range.start() < length && range.end() == length;
    }
}
