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

package de.splatgames.aether.xini.intellij.moving;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiElement;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;

/**
 * Says which comments belong together, and which belong to a declaration.
 *
 * <p>Comments on lines of their own belong together while no blank line stands between them. They belong to the
 * declaration below them when no blank line stands before it either, whatever character they begin with. The comments
 * that document the whole file, {@code //!}, are a group of their own and belong to no declaration. A comment behind
 * code on the same line belongs to that line.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniComments {

    /**
     * Prevents instances of a class with static members only.
     */
    private XiniComments() {
    }

    /**
     * Returns where a declaration starts together with the comments that belong to it.
     *
     * @param declaration element of a declaration
     * @return the start of the first comment that touches it from above, or the start of the declaration
     */
    static int startWithComments(@NotNull final PsiElement declaration) {
        return first(declaration.getNode(), false).getStartOffset();
    }

    /**
     * Returns all comments that belong together with one of them.
     *
     * @param comment comment
     * @return the group, which is the comment alone when it stands behind code
     */
    @NotNull
    static Run around(@NotNull final ASTNode comment) {
        final boolean inner = XiniNodes.kindOf(comment) == XiniKind.INNER_DOC_LINE;
        final ASTNode first = first(comment, inner);
        if (first == comment && !XiniNodes.startsLine(comment)) {
            return new Run(comment, comment);
        }
        ASTNode last = comment;
        int breaks = 0;
        for (ASTNode leaf = XiniNodes.next(comment); leaf != null; leaf = XiniNodes.next(leaf)) {
            ProgressManager.checkCanceled();
            if (XiniNodes.isBlank(leaf)) {
                breaks += XiniNodes.breaks(leaf);
            } else if (breaks < 2 && belongs(leaf, inner)) {
                last = leaf;
                breaks = 0;
            } else {
                break;
            }
        }
        return new Run(first, last);
    }

    /**
     * Returns the first comment above a node that belongs to it.
     *
     * @param node comment or declaration
     * @param inner whether the comments that document the file are looked for, instead of all others
     * @return the comment, or the node when no comment belongs to it
     */
    @NotNull
    static ASTNode first(@NotNull final ASTNode node, final boolean inner) {
        ASTNode first = node;
        int breaks = 0;
        for (ASTNode leaf = XiniNodes.previous(node); leaf != null; leaf = XiniNodes.previous(leaf)) {
            ProgressManager.checkCanceled();
            if (XiniNodes.isBlank(leaf)) {
                breaks += XiniNodes.breaks(leaf);
            } else if (breaks < 2 && belongs(leaf, inner)) {
                breaks = 0;
                // Until a line begins with a comment, it may stand behind code.
                if (XiniNodes.startsLine(leaf)) {
                    first = leaf;
                }
            } else {
                break;
            }
        }
        return first;
    }

    /**
     * Reports whether a leaf is a comment of one of the two groups.
     *
     * @param leaf leaf to look at
     * @param inner whether the group documents the file
     * @return {@code true} for a comment of the group
     */
    private static boolean belongs(@NotNull final ASTNode leaf, final boolean inner) {
        return XiniNodes.isComment(leaf) && (XiniNodes.kindOf(leaf) == XiniKind.INNER_DOC_LINE) == inner;
    }

    /**
     * Comments that belong together.
     *
     * @param first first comment
     * @param last last comment, which may be the first
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Run(@NotNull ASTNode first, @NotNull ASTNode last) {
    }
}
