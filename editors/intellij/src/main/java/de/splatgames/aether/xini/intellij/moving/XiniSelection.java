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
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Lists the steps a growing selection takes at one element.
 *
 * <p>The platform asks for each element from the caret up to the file and goes to the smallest range that holds more
 * than the selection, so the answer for one element says nothing about those around it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniComments
 */
final class XiniSelection {

    /**
     * Opening token of each closing one.
     */
    @NotNull
    private static final @Unmodifiable Map<XiniKind, XiniKind> OPENING = Map.of(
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
    private XiniSelection() {
    }

    /**
     * Returns the steps of an element.
     *
     * @param element element of a XINI file
     * @return the ranges from the smallest to the largest, each inside the next; none for white space
     */
    @NotNull
    static @Unmodifiable List<TextRange> of(@NotNull final PsiElement element) {
        final ASTNode node = element.getNode();
        if (node == null || node.getTextLength() == 0 || XiniNodes.isBlank(node)) {
            return List.of();
        }
        final List<TextRange> ranges = new ArrayList<>();
        if (XiniNodes.isComment(node)) {
            final XiniComments.Run run = XiniComments.around(node);
            add(ranges, node.getStartOffset(), end(node));
            add(ranges, run.first().getStartOffset(), end(run.last()));
        } else if (node.getFirstChildNode() == null) {
            addString(ranges, node);
        } else {
            addBrackets(ranges, node);
            add(ranges, node.getStartOffset(), end(node));
            if (XiniNodes.DECLARATIONS.contains(XiniNodes.kindOf(node))) {
                add(ranges, XiniComments.startWithComments(element), end(node));
            }
        }
        return List.copyOf(ranges);
    }

    /**
     * Adds the text of a string and the string with its quotes.
     *
     * @param ranges list to add to
     * @param leaf leaf that may be a string
     */
    private static void addString(@NotNull final List<TextRange> ranges, @NotNull final ASTNode leaf) {
        final XiniKind kind = XiniNodes.kindOf(leaf);
        final int quotes;
        if (kind == XiniKind.STRING || kind == XiniKind.RAW_STRING) {
            quotes = 1;
        } else if (kind == XiniKind.TEXT_BLOCK || kind == XiniKind.RAW_TEXT_BLOCK) {
            quotes = 3;
        } else {
            return;
        }
        final CharSequence text = leaf.getChars();
        final int length = text.length();
        // A string that is still being written may lack its last quotes.
        final boolean closed = length >= 2 * quotes
                && text.subSequence(0, quotes).equals(text.subSequence(length - quotes, length));
        if (closed) {
            add(ranges, leaf.getStartOffset() + quotes, end(leaf) - quotes);
        }
        add(ranges, leaf.getStartOffset(), end(leaf));
    }

    /**
     * Adds what stands between the brackets of a node, and the same with the brackets.
     *
     * @param ranges list to add to
     * @param node composite; its brackets are the last child and the opening one that belongs to it
     */
    private static void addBrackets(@NotNull final List<TextRange> ranges, @NotNull final ASTNode node) {
        final ASTNode close = node.getLastChildNode();
        final XiniKind closing = XiniNodes.kindOf(close);
        final XiniKind opening = closing == null ? null : OPENING.get(closing);
        final ASTNode open = opening == null ? null : child(node, opening);
        if (open == null) {
            return;
        }
        ASTNode first = open.getTreeNext();
        while (first != close && XiniNodes.isBlank(first)) {
            first = first.getTreeNext();
        }
        ASTNode last = close.getTreePrev();
        while (last != open && XiniNodes.isBlank(last)) {
            last = last.getTreePrev();
        }
        if (first != close) {
            add(ranges, first.getStartOffset(), end(last));
        }
        add(ranges, open.getStartOffset(), end(close));
    }

    /**
     * Returns the first child of a kind.
     *
     * @param node composite
     * @param kind kind of the child
     * @return the child, or {@code null} when there is none
     */
    @Nullable
    private static ASTNode child(@NotNull final ASTNode node, @NotNull final XiniKind kind) {
        ASTNode child = node.getFirstChildNode();
        while (child != null && XiniNodes.kindOf(child) != kind) {
            child = child.getTreeNext();
        }
        return child;
    }

    /**
     * Returns where a node ends.
     *
     * @param node node of the tree
     * @return the offset behind its last character
     */
    private static int end(@NotNull final ASTNode node) {
        return node.getStartOffset() + node.getTextLength();
    }

    /**
     * Adds a range that is not empty and differs from the one before it.
     *
     * @param ranges list to add to
     * @param start start of the range
     * @param end end of the range
     */
    private static void add(@NotNull final List<TextRange> ranges, final int start, final int end) {
        final TextRange range = new TextRange(start, end);
        if (!range.isEmpty() && (ranges.isEmpty() || !ranges.getLast().equals(range))) {
            ranges.add(range);
        }
    }
}
