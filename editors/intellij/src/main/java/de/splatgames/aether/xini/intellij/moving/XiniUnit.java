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
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * Something that moves as a whole and has its lines for itself: a declaration with its comments, or comments that
 * belong to nothing.
 *
 * <p>A section reaches to the comments that belong to the next header. A declaration that shares a line with other code
 * is no unit; the one around it is.
 *
 * @param container node the unit moves in: a section, a branch, a block or the file
 * @param node declaration, or {@code null} for comments that belong to nothing
 * @param first first comment, or the declaration when no comment belongs to it
 * @param last last leaf, a comment behind the code included
 * @param fixed whether the unit keeps its place and nothing passes it
 * @author Erik Pförtner
 * @since 0.2.0
 */
record XiniUnit(@NotNull ASTNode container, @Nullable ASTNode node, @NotNull ASTNode first, @NotNull ASTNode last,
                boolean fixed) {

    /**
     * Kinds that hold units and have no closing token, so that comments behind their last unit belong to them.
     */
    @NotNull
    private static final @Unmodifiable Set<XiniKind> OPEN_CONTAINERS = Collections.unmodifiableSet(EnumSet.of(
            XiniKind.ROOT_SECTION, XiniKind.SECTION, XiniKind.IF_BRANCH, XiniKind.ELIF_BRANCH,
            XiniKind.ELSE_BRANCH));

    /**
     * Kinds that hold units between tokens of their own.
     */
    @NotNull
    private static final @Unmodifiable Set<XiniKind> CLOSED_CONTAINERS = Collections.unmodifiableSet(EnumSet.of(
            XiniKind.FILE, XiniKind.BLOCK_EXPR, XiniKind.IMPL_DECL));

    /**
     * Kinds that stand in a container and stand for the container itself.
     */
    @NotNull
    private static final @Unmodifiable Set<XiniKind> HEADS = Collections.unmodifiableSet(EnumSet.of(
            XiniKind.SECTION_HEADER, XiniKind.IF_DIRECTIVE, XiniKind.ELIF_DIRECTIVE, XiniKind.ELSE_DIRECTIVE));

    /**
     * Directives that end a branch of a condition. A comment before one of them stays with what is in the branch.
     */
    @NotNull
    private static final @Unmodifiable Set<XiniKind> BRANCH_ENDS = Collections.unmodifiableSet(EnumSet.of(
            XiniKind.ELIF_DIRECTIVE, XiniKind.ELSE_DIRECTIVE, XiniKind.ENDIF_DIRECTIVE));

    /**
     * Returns the smallest unit with a leaf.
     *
     * @param leaf leaf that is not blank
     * @return the unit, or {@code null} when there is none
     */
    @Nullable
    static XiniUnit at(@NotNull final ASTNode leaf) {
        if (!XiniNodes.isComment(leaf)) {
            return above(leaf);
        }
        final XiniComments.Run run = XiniComments.around(leaf);
        if (!XiniNodes.startsLine(run.first())) {
            final ASTNode code = code(run.first(), false);
            return code == null ? null : above(code);
        }
        if (XiniNodes.kindOf(leaf) == XiniKind.INNER_DOC_LINE) {
            return new XiniUnit(leaf.getTreeParent(), null, run.first(), run.last(), true);
        }
        final ASTNode below = code(run.last(), true);
        final XiniUnit owner = below == null ? null : above(below);
        if (owner != null && owner.first() == run.first()) {
            return owner;
        }
        final ASTNode container = containerOf(run);
        if (container == null) {
            return above(leaf);
        }
        return hasOwnLines(run.first(), run.last())
                ? new XiniUnit(container, null, run.first(), run.last(), isTop(container))
                : above(container);
    }

    /**
     * Returns the smallest unit around a node.
     *
     * @param node leaf or composite
     * @return the unit, which can be that of the node itself, or {@code null} when there is none
     */
    @Nullable
    static XiniUnit above(@NotNull final ASTNode node) {
        ASTNode child = node;
        for (ASTNode parent = node.getTreeParent(); parent != null; parent = parent.getTreeParent()) {
            ProgressManager.checkCanceled();
            if (isContainer(parent) && child.getFirstChildNode() != null
                    && !HEADS.contains(XiniNodes.kindOf(child))) {
                final ASTNode first = XiniComments.first(child, false);
                final ASTNode last = lastOf(child);
                if (hasOwnLines(first, last)) {
                    return new XiniUnit(parent, child, first, last, !isMovable(child));
                }
            }
            child = parent;
        }
        return null;
    }

    /**
     * Returns the unit behind or before this one in the same container.
     *
     * @param down whether the one behind it is meant
     * @return the unit, or {@code null} at the end of the container and beside code that is no unit
     */
    @Nullable
    XiniUnit neighbour(final boolean down) {
        final ASTNode leaf = XiniNodes.visible(down ? this.last : this.first, down);
        XiniUnit unit = leaf == null ? null : at(leaf);
        while (unit != null && unit.container != this.container) {
            unit = above(unit.container);
        }
        return unit;
    }

    /**
     * Reports whether the unit is a section.
     *
     * @return {@code true} for a section with its header
     */
    boolean isSection() {
        return this.node != null && XiniNodes.kindOf(this.node) == XiniKind.SECTION;
    }

    /**
     * Reports whether code stands above the unit in its container.
     *
     * @return {@code false} when only comments come before it
     */
    boolean hasCodeAbove() {
        ASTNode node = code(this.first, false);
        while (node != null && node != this.container) {
            node = node.getTreeParent();
        }
        return node != null;
    }

    /**
     * Returns where the unit ends.
     *
     * @return the offset behind its last character
     */
    int end() {
        return this.last.getStartOffset() + this.last.getTextLength();
    }

    /**
     * Reports whether an expression that is written like a statement can be the value of a block.
     *
     * @param expression node of an expression
     * @return {@code false} for a loop that never has a value and an {@code if} without {@code else}
     */
    static boolean hasValue(@NotNull final ASTNode expression) {
        final XiniKind kind = XiniNodes.kindOf(expression);
        return kind != XiniKind.FOR_EXPR && kind != XiniKind.WHILE_EXPR
                && (kind != XiniKind.IF_EXPR || XiniNodes.child(expression, XiniKind.ELSE_ARM) != null);
    }

    /**
     * Reports whether a node in a container can move.
     *
     * @param node child of a container
     * @return {@code false} for the header, for definitions, for includes and for the value at the end of a block
     */
    private static boolean isMovable(@NotNull final ASTNode node) {
        return XiniNodes.DECLARATIONS.contains(XiniNodes.kindOf(node)) || !hasValue(node);
    }

    /**
     * Reports whether a node holds units.
     *
     * @param node composite
     * @return {@code true} for a container; the body of a function belongs to its block and is none
     */
    private static boolean isContainer(@NotNull final ASTNode node) {
        final XiniKind kind = XiniNodes.kindOf(node);
        return kind != null && (CLOSED_CONTAINERS.contains(kind) || isOpenContainer(node));
    }

    /**
     * Reports whether comments behind the last unit of a node belong to the node.
     *
     * @param node composite
     * @return {@code true} for a container without a closing token of its own
     */
    private static boolean isOpenContainer(@NotNull final ASTNode node) {
        final XiniKind kind = XiniNodes.kindOf(node);
        return kind != null && (OPEN_CONTAINERS.contains(kind)
                || kind == XiniKind.SCRIPT_BODY && hasScriptBody(node.getTreeParent()));
    }

    /**
     * Reports whether a node has the brackets around a script body.
     *
     * @param node composite
     * @return {@code true} for a script block and a computed value
     */
    private static boolean hasScriptBody(@NotNull final ASTNode node) {
        final XiniKind kind = XiniNodes.kindOf(node);
        return kind == XiniKind.SCRIPT_BLOCK || kind == XiniKind.COMPUTED_VALUE;
    }

    /**
     * Reports whether a node is the file. The tree has two such nodes, and comments at the start are in the outer one.
     *
     * @param node composite
     * @return {@code true} for the root of the tree and for the node below it
     */
    private static boolean isTop(@NotNull final ASTNode node) {
        return node.getTreeParent() == null || XiniNodes.kindOf(node) == XiniKind.FILE;
    }

    /**
     * Returns the container of comments that belong to nothing.
     *
     * <p>In the tree, comments before the first and behind the last unit stand outside the container.
     *
     * @param run comments on lines of their own
     * @return the container, or {@code null} inside a value or a declaration
     */
    @Nullable
    private static ASTNode containerOf(@NotNull final XiniComments.Run run) {
        final ASTNode parent = run.first().getTreeParent();
        for (ASTNode node = code(run.first(), false); node != null && node != parent; node = node.getTreeParent()) {
            if (isOpenContainer(node)) {
                return node;
            }
        }
        if (isTop(parent)) {
            ASTNode below = code(run.last(), true);
            while (below != null && XiniNodes.kindOf(below) != XiniKind.ROOT_SECTION) {
                below = below.getTreeParent();
            }
            return below == null ? parent : below;
        }
        if (hasScriptBody(parent)) {
            return XiniNodes.child(parent, XiniKind.SCRIPT_BODY);
        }
        return isContainer(parent) ? parent : null;
    }

    /**
     * Returns the last leaf of a node with everything that belongs to it.
     *
     * @param node child of a container
     * @return the leaf: a comment behind the code, or for a section the last comment above the next header's own
     */
    @NotNull
    private static ASTNode lastOf(@NotNull final ASTNode node) {
        ASTNode last = node;
        while (last.getLastChildNode() != null) {
            last = last.getLastChildNode();
        }
        if (last.getTextLength() == 0 || XiniNodes.isBlank(last)) {
            last = XiniNodes.visible(last, false);
        }
        for (ASTNode leaf = XiniNodes.next(last); leaf != null; leaf = XiniNodes.next(leaf)) {
            if (XiniNodes.isComment(leaf)) {
                last = leaf;
            } else if (!XiniNodes.isBlank(leaf) || XiniNodes.breaks(leaf) > 0) {
                break;
            }
        }
        if (XiniNodes.kindOf(node) != XiniKind.SECTION) {
            return last;
        }
        ASTNode leaf = XiniNodes.visible(last, true);
        while (leaf != null && XiniNodes.isComment(leaf) && XiniNodes.kindOf(leaf) != XiniKind.INNER_DOC_LINE) {
            ProgressManager.checkCanceled();
            final XiniComments.Run run = XiniComments.around(leaf);
            leaf = XiniNodes.visible(run.last(), true);
            // Comments that touch what follows belong to it, except before the end of the branch around the section.
            if (leaf != null && !BRANCH_ENDS.contains(XiniNodes.kindOf(leaf.getTreeParent()))
                    && XiniComments.first(leaf, false) == run.first()) {
                break;
            }
            last = run.last();
        }
        return last;
    }

    /**
     * Reports whether nothing else stands on the lines of a unit.
     *
     * @param first first node of the unit
     * @param last last leaf of the unit
     * @return {@code true} when a line begins before the first and ends behind the last
     */
    private static boolean hasOwnLines(@NotNull final ASTNode first, @NotNull final ASTNode last) {
        ASTNode after = XiniNodes.next(last);
        while (after != null && XiniNodes.isBlank(after) && XiniNodes.breaks(after) == 0) {
            after = XiniNodes.next(after);
        }
        return (after == null || XiniNodes.isBlank(after)) && XiniNodes.startsLine(first);
    }

    /**
     * Returns the next leaf of code.
     *
     * @param node leaf to start at
     * @param down whether to look behind the leaf instead of before it
     * @return the leaf, or {@code null} at the end of the file
     */
    @Nullable
    private static ASTNode code(@NotNull final ASTNode node, final boolean down) {
        ASTNode leaf = XiniNodes.visible(node, down);
        while (leaf != null && XiniNodes.isComment(leaf)) {
            ProgressManager.checkCanceled();
            leaf = XiniNodes.visible(leaf, down);
        }
        return leaf;
    }
}
