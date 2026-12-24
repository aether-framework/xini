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
import com.intellij.openapi.util.text.StringUtil;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Steps through the tree of a XINI file, leaf by leaf.
 *
 * <p>Neighbours are found by leaves and not by siblings, because a comment stands outside a node when it comes before
 * the first or behind the last token of it. Every step is a loop, so a deep tree needs no deep stack.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniNodes {

    /**
     * Kinds that stand on lines of their own and that a user sees as one thing: keys, sections, items and statements.
     */
    @NotNull
    static final @Unmodifiable Set<XiniKind> DECLARATIONS = Collections.unmodifiableSet(EnumSet.of(
            XiniKind.ENTRY, XiniKind.SECTION, XiniKind.FN_ITEM, XiniKind.CHECK_ITEM, XiniKind.SCRIPT_BLOCK,
            XiniKind.UNIT_DECLARATION, XiniKind.CONDITIONAL_GROUP, XiniKind.ERROR_DIRECTIVE,
            XiniKind.WARNING_DIRECTIVE, XiniKind.REGION_DIRECTIVE, XiniKind.ENDREGION_DIRECTIVE, XiniKind.FN_DECL,
            XiniKind.STRUCT_DECL, XiniKind.ENUM_DECL, XiniKind.CONST_DECL, XiniKind.TYPE_ALIAS_DECL,
            XiniKind.IMPL_DECL, XiniKind.USE_DECL, XiniKind.EXTERN_FN_DECL, XiniKind.EXTERN_CAPABILITY_DECL,
            XiniKind.LET_STMT, XiniKind.ASSIGN_STMT, XiniKind.EXPR_STMT, XiniKind.EMPTY_STMT));

    /**
     * Opening token of each closing one.
     */
    @NotNull
    static final @Unmodifiable Map<XiniKind, XiniKind> OPENING = Map.of(
            XiniKind.R_BRACKET, XiniKind.L_BRACKET,
            XiniKind.R_PAREN, XiniKind.L_PAREN,
            XiniKind.R_BRACE, XiniKind.L_BRACE,
            XiniKind.GT, XiniKind.LT,
            XiniKind.SCRIPT_CLOSE, XiniKind.SCRIPT_OPEN,
            XiniKind.INTERPOLATION_CLOSE, XiniKind.INTERPOLATION_OPEN,
            XiniKind.TEMPLATE_END, XiniKind.TEMPLATE_START);

    /**
     * Prevents instances of a class with static members only.
     */
    private XiniNodes() {
    }

    /**
     * Returns the kind of a node.
     *
     * @param node node of any tree
     * @return the kind, or {@code null} for white space, for the file itself and for a node of another language
     */
    @Nullable
    public static XiniKind kindOf(@NotNull final ASTNode node) {
        final SyntaxKind kind = XiniElementTypes.kindOf(node.getElementType());
        return kind == null ? null : XiniKind.of(kind);
    }

    /**
     * Reports whether a node is a comment.
     *
     * @param node node to look at
     * @return {@code true} for a comment, also for one with documentation
     */
    public static boolean isComment(@NotNull final ASTNode node) {
        return XiniElementTypes.COMMENTS.contains(node.getElementType());
    }

    /**
     * Reports whether a node is white space.
     *
     * @param node node to look at
     * @return {@code true} for blanks, line ends and a byte order mark
     */
    public static boolean isBlank(@NotNull final ASTNode node) {
        return XiniElementTypes.WHITE_SPACE.contains(node.getElementType());
    }

    /**
     * Returns how many quotes stand on each side of a string.
     *
     * @param leaf leaf that may be a string
     * @return 1 for a string, 3 for a text block and 0 for everything else
     */
    static int quotes(@NotNull final ASTNode leaf) {
        final XiniKind kind = kindOf(leaf);
        if (kind == XiniKind.STRING || kind == XiniKind.RAW_STRING) {
            return 1;
        }
        return kind == XiniKind.TEXT_BLOCK || kind == XiniKind.RAW_TEXT_BLOCK ? 3 : 0;
    }

    /**
     * Reports whether a leaf has its end. A text block or a block comment without one reaches to the end of the file.
     *
     * @param leaf leaf to look at
     * @return {@code false} for a string without its last quotes and a block comment without its last characters
     */
    static boolean isClosed(@NotNull final ASTNode leaf) {
        final CharSequence text = leaf.getChars();
        if (kindOf(leaf) == XiniKind.BLOCK_COMMENT) {
            return StringUtil.endsWith(text, "*/");
        }
        final int quotes = quotes(leaf);
        final int length = text.length();
        return length >= 2 * quotes
                && StringUtil.equals(text.subSequence(0, quotes), text.subSequence(length - quotes, length));
    }

    /**
     * Counts the line ends in white space.
     *
     * @param blank node of white space
     * @return the number, at most 2, which stands for all greater ones
     */
    static int breaks(@NotNull final ASTNode blank) {
        final CharSequence text = blank.getChars();
        int count = 0;
        for (int index = 0; index < text.length() && count < 2; index++) {
            if (text.charAt(index) == '\n') {
                count++;
            }
        }
        return count;
    }

    /**
     * Returns the leaf behind a node.
     *
     * @param node leaf or composite
     * @return the next leaf with text, or {@code null} at the end of the file
     */
    @Nullable
    static ASTNode next(@NotNull final ASTNode node) {
        ASTNode at = node;
        do {
            while (at.getTreeNext() == null) {
                at = at.getTreeParent();
                if (at == null) {
                    return null;
                }
            }
            at = at.getTreeNext();
            while (at.getFirstChildNode() != null) {
                at = at.getFirstChildNode();
            }
        } while (at.getTextLength() == 0);
        return at;
    }

    /**
     * Returns the leaf before a node.
     *
     * @param node leaf or composite
     * @return the previous leaf with text, or {@code null} at the start of the file
     */
    @Nullable
    static ASTNode previous(@NotNull final ASTNode node) {
        ASTNode at = node;
        do {
            while (at.getTreePrev() == null) {
                at = at.getTreeParent();
                if (at == null) {
                    return null;
                }
            }
            at = at.getTreePrev();
            while (at.getLastChildNode() != null) {
                at = at.getLastChildNode();
            }
        } while (at.getTextLength() == 0);
        return at;
    }

    /**
     * Returns the next leaf that is not blank.
     *
     * @param node leaf or composite
     * @param down whether to look behind the node instead of before it
     * @return code or a comment, or {@code null} at the end of the file
     */
    @Nullable
    static ASTNode visible(@NotNull final ASTNode node, final boolean down) {
        ASTNode leaf = down ? next(node) : previous(node);
        while (leaf != null && isBlank(leaf)) {
            leaf = down ? next(leaf) : previous(leaf);
        }
        return leaf;
    }

    /**
     * Returns the first child of a kind.
     *
     * @param node composite
     * @param kind kind of the child
     * @return the child, or {@code null} when there is none
     */
    @Nullable
    public static ASTNode child(@NotNull final ASTNode node, @NotNull final XiniKind kind) {
        ASTNode child = node.getFirstChildNode();
        while (child != null && kindOf(child) != kind) {
            child = child.getTreeNext();
        }
        return child;
    }

    /**
     * Reports whether only blanks stand before a node on its line.
     *
     * @param node leaf or composite
     * @return {@code true} at the start of a line or of the file
     */
    static boolean startsLine(@NotNull final ASTNode node) {
        ASTNode before = previous(node);
        while (before != null && isBlank(before)) {
            if (breaks(before) > 0) {
                return true;
            }
            before = previous(before);
        }
        return before == null;
    }
}
