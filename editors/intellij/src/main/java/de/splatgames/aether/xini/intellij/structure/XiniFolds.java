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

package de.splatgames.aether.xini.intellij.structure;

import com.intellij.lang.ASTNode;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.moving.XiniNodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Finds the parts of a XINI file that fold.
 *
 * <p>A part starts behind what has to stay readable, at the end of a line or at a bracket, so a folded section still
 * shows its header. It never starts at a comment, because an ordinary fold there takes the place of the rendered view
 * of a documentation comment. Two parts are nested or apart, and never the same.
 *
 * <p>The language server finds folds of its own for other editors, in its class {@code XiniFolding}. It does not look
 * into scripts and starts each fold at the first character.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniFolds {

    /**
     * Shown in place of whole lines.
     */
    @NotNull
    private static final String LINES = "...";

    /**
     * Shown in place of a block or a map.
     */
    @NotNull
    private static final String BRACES = "{...}";

    /**
     * Number of lines a file header may have without being folded.
     */
    private static final int HEADER_LINES = 3;

    /**
     * Order in which an outer part comes before those in it.
     */
    @NotNull
    private static final Comparator<Fold> OUTER_FIRST =
            Comparator.comparingInt(Fold::start).thenComparing(Comparator.comparingInt(Fold::end).reversed());

    /**
     * Text of the file.
     */
    @NotNull
    private final CharSequence text;

    /**
     * Offsets of all line ends in the text.
     */
    private final int @NotNull [] breaks;

    /**
     * Parts that belong to one node or to a run of includes.
     */
    @NotNull
    private final List<Fold> folds = new ArrayList<>();

    /**
     * Parts between the two directives of a region.
     */
    @NotNull
    private final List<Fold> regions = new ArrayList<>();

    /**
     * Starts a search.
     *
     * @param text text of the file
     */
    private XiniFolds(@NotNull final CharSequence text) {
        this.text = text;
        int count = 0;
        int[] found = new int[256];
        for (int offset = 0; offset < text.length(); offset++) {
            if (text.charAt(offset) == '\n') {
                if (count == found.length) {
                    ProgressManager.checkCanceled();
                    found = Arrays.copyOf(found, count * 2);
                }
                found[count++] = offset;
            }
        }
        this.breaks = Arrays.copyOf(found, count);
    }

    /**
     * Finds the parts of a file.
     *
     * @param file file to look at
     * @param text text of the editor
     * @return the parts by their start, an outer one before those in it; empty when the text is not that of the file
     */
    @NotNull
    static @Unmodifiable List<Fold> of(@NotNull final PsiFile file, @NotNull final CharSequence text) {
        final ASTNode root = file.getNode();
        if (root == null || root.getTextLength() != text.length()) {
            return List.of();
        }
        final XiniFolds search = new XiniFolds(text);
        search.collect(root);
        final List<Fold> nested = nested(search.folds);
        final List<Fold> all = new ArrayList<>(nested);
        all.addAll(uncrossed(search.regions, nested));
        return Collections.unmodifiableList(nested(all));
    }

    /**
     * Visits every node once, each before those in it, and collects the parts.
     *
     * @param root node of the file
     */
    private void collect(@NotNull final ASTNode root) {
        final ArrayDeque<ASTNode> opened = new ArrayDeque<>();
        ASTNode at = root;
        int offset = 0;
        int steps = 0;
        while (at != null) {
            if (++steps % 256 == 0) {
                ProgressManager.checkCanceled();
            }
            final XiniKind kind = XiniNodes.kindOf(at);
            if (kind == XiniKind.REGION_DIRECTIVE) {
                opened.push(at);
            } else if (kind == XiniKind.ENDREGION_DIRECTIVE && !opened.isEmpty()) {
                final ASTNode opening = opened.pop();
                this.add(this.regions, opening, this.lineEnd(end(opening)), offset + at.getTextLength(), LINES);
            } else if (kind != null) {
                this.visit(at, kind, offset);
            }
            if (at.getFirstChildNode() != null) {
                at = at.getFirstChildNode();
                continue;
            }
            offset += at.getTextLength();
            while (at != null && at.getTreeNext() == null) {
                at = at.getTreeParent();
            }
            at = at == null ? null : at.getTreeNext();
        }
    }

    /**
     * Adds the part of one node.
     *
     * @param node node to look at
     * @param kind kind of the node
     * @param start offset of the node
     */
    private void visit(@NotNull final ASTNode node, @NotNull final XiniKind kind, final int start) {
        final int end = start + node.getTextLength();
        switch (kind) {
            case SECTION -> this.behind(node, XiniKind.SECTION_HEADER, end);
            case IF_BRANCH -> this.behind(node, XiniKind.IF_DIRECTIVE, end);
            case ELIF_BRANCH -> this.behind(node, XiniKind.ELIF_DIRECTIVE, end);
            case ELSE_BRANCH -> this.behind(node, XiniKind.ELSE_DIRECTIVE, end);
            case HEADER -> {
                if (this.lines(start, end) > HEADER_LINES) {
                    this.add(this.folds, node, this.lineEnd(start), end, LINES);
                }
                this.includes(node);
            }
            case SCRIPT_BLOCK, STRUCT_DECL, ENUM_DECL, IMPL_DECL -> {
                final ASTNode brace = XiniNodes.child(node, XiniKind.L_BRACE);
                if (brace != null) {
                    this.add(this.folds, node, brace.getStartOffset(), end, BRACES);
                }
            }
            case UNIT_DECLARATION -> this.block(node, XiniNodes.child(node, XiniKind.UNIT_LIST));
            case FN_DECL -> this.block(node, XiniNodes.child(node, XiniKind.BLOCK_EXPR));
            case FN_ITEM, CHECK_ITEM -> {
                final ASTNode body = XiniNodes.child(node, XiniKind.SCRIPT_BODY);
                this.block(node, body == null ? null : XiniNodes.child(body, XiniKind.BLOCK_EXPR));
            }
            case COMPUTED_VALUE -> this.add(this.folds, node, start, end, "${...}");
            case LIST_VALUE -> this.add(this.folds, node, start, end, "[...]");
            case MAP_VALUE -> this.add(this.folds, node, start, end, BRACES);
            default -> {
                // Other nodes do not fold.
            }
        }
    }

    /**
     * Adds what follows the first line of a section or a branch.
     *
     * @param node section or branch
     * @param first kind of the header or the directive that opens it
     * @param end offset behind the node
     */
    private void behind(@NotNull final ASTNode node, @NotNull final XiniKind first, final int end) {
        final ASTNode opening = XiniNodes.child(node, first);
        if (opening != null) {
            this.add(this.folds, node, this.lineEnd(end(opening)), end, LINES);
        }
    }

    /**
     * Adds the block of a declaration.
     *
     * @param node declaration
     * @param block its braces with everything between them, or {@code null} when it has none
     */
    private void block(@NotNull final ASTNode node, @Nullable final ASTNode block) {
        if (block != null) {
            this.add(this.folds, node, block.getStartOffset(), end(block), BRACES);
        }
    }

    /**
     * Adds each run of two or more includes in the header.
     *
     * @param header node of the header
     */
    private void includes(@NotNull final ASTNode header) {
        ASTNode first = null;
        ASTNode last = null;
        ASTNode child = header.getFirstChildNode();
        while (child != null) {
            final XiniKind kind = XiniNodes.kindOf(child);
            if (kind == XiniKind.INCLUDE_DIRECTIVE) {
                first = first == null ? child : first;
                last = child;
            } else if (!XiniNodes.isBlank(child) && !XiniNodes.isComment(child)) {
                this.run(first, last);
                first = null;
            }
            child = child.getTreeNext();
        }
        this.run(first, last);
    }

    /**
     * Adds one run of includes.
     *
     * @param first first include, or {@code null} when there is no run
     * @param last last include
     */
    private void run(@Nullable final ASTNode first, @Nullable final ASTNode last) {
        if (first != null && last != null && first != last) {
            this.add(this.folds, first, this.lineEnd(end(first)), end(last), LINES);
        }
    }

    /**
     * Adds a part when it covers more than one line.
     *
     * @param to list that receives the part
     * @param node node the part belongs to
     * @param start offset of the first hidden character
     * @param end offset behind the last hidden character
     * @param placeholder text shown instead
     */
    private void add(@NotNull final List<Fold> to, @NotNull final ASTNode node, final int start, final int end,
                     @NotNull final String placeholder) {
        if (this.lineEnd(start) < end) {
            to.add(new Fold(node.getPsi(), start, end, placeholder));
        }
    }

    /**
     * Returns the end of a line.
     *
     * @param offset offset in the line
     * @return the offset of its line end, or the length of the text in the last line
     */
    private int lineEnd(final int offset) {
        final int index = this.breakAt(offset);
        return index < this.breaks.length ? this.breaks[index] : this.text.length();
    }

    /**
     * Counts the lines of a range.
     *
     * @param start offset of its first character
     * @param end offset behind its last character
     * @return the number of lines the range touches
     */
    private int lines(final int start, final int end) {
        return this.breakAt(end) - this.breakAt(start) + 1;
    }

    /**
     * Finds the first line end at or behind an offset.
     *
     * @param offset offset in the text
     * @return position in the list of line ends, its length when there is none
     */
    private int breakAt(final int offset) {
        final int index = Arrays.binarySearch(this.breaks, offset);
        return index < 0 ? -index - 1 : index;
    }

    /**
     * Returns the offset behind a node.
     *
     * @param node node of the file
     * @return the offset
     */
    private static int end(@NotNull final ASTNode node) {
        return node.getStartOffset() + node.getTextLength();
    }

    /**
     * Keeps the parts that lie in or beside all those kept before. Of two equal ones the outer node's stays.
     *
     * @param folds parts, of equal ones the outer node's first
     * @return the parts by their start, an outer one before those in it
     */
    @NotNull
    private static List<Fold> nested(@NotNull final List<Fold> folds) {
        final List<Fold> sorted = new ArrayList<>(folds);
        sorted.sort(OUTER_FIRST);
        final List<Fold> kept = new ArrayList<>(sorted.size());
        final ArrayDeque<Fold> around = new ArrayDeque<>();
        for (final Fold fold : sorted) {
            while (!around.isEmpty() && around.element().end() <= fold.start()) {
                around.pop();
            }
            final Fold outer = around.peek();
            if (outer == null || fold.end() <= outer.end()
                    && (fold.start() != outer.start() || fold.end() != outer.end())) {
                kept.add(fold);
                around.push(fold);
            }
        }
        return kept;
    }

    /**
     * Drops the regions that start in a part and end outside of it, or the other way round.
     *
     * @param regions regions, nested or apart among themselves
     * @param folds other parts, nested or apart, by their start
     * @return the regions that cross no other part
     */
    @NotNull
    private static List<Fold> uncrossed(@NotNull final List<Fold> regions, @NotNull final List<Fold> folds) {
        if (regions.isEmpty()) {
            return regions;
        }
        final int[] offsets = regions.stream()
                .flatMapToInt((@NotNull final Fold region) -> Arrays.stream(new int[]{region.start(), region.end()}))
                .sorted()
                .toArray();
        final Fold[] around = new Fold[offsets.length];
        final ArrayDeque<Fold> open = new ArrayDeque<>();
        int next = 0;
        for (int position = 0; position < offsets.length; position++) {
            final int offset = offsets[position];
            while (next < folds.size() && folds.get(next).start() < offset) {
                final Fold fold = folds.get(next++);
                while (!open.isEmpty() && open.element().end() <= fold.start()) {
                    open.pop();
                }
                open.push(fold);
            }
            while (!open.isEmpty() && open.element().end() <= offset) {
                open.pop();
            }
            around[position] = open.peek();
        }
        final List<Fold> kept = new ArrayList<>();
        for (final Fold region : regions) {
            final Fold atStart = around[Arrays.binarySearch(offsets, region.start())];
            final Fold atEnd = around[Arrays.binarySearch(offsets, region.end())];
            if ((atStart == null || region.end() <= atStart.end())
                    && (atEnd == null || atEnd.start() <= region.start())) {
                kept.add(region);
            }
        }
        return kept;
    }

    /**
     * One part that folds.
     *
     * @param element element the part belongs to
     * @param start offset of the first hidden character
     * @param end offset behind the last hidden character
     * @param placeholder text shown instead
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Fold(@NotNull PsiElement element, int start, int end, @NotNull String placeholder) {

        /**
         * Returns the range and the placeholder, without the text of the file.
         *
         * @return a short description
         */
        @Override
        @NotNull
        public String toString() {
            return this.start + ".." + this.end + " " + this.placeholder;
        }
    }
}
