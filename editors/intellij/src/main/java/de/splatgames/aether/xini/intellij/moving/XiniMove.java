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
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Decides what <em>Move Statement Up</em> and <em>Move Statement Down</em> do at a place of a XINI file.
 *
 * <p>A unit changes places with its neighbour in the same container. It stays where a move would change what the file
 * means as data: a key never leaves its section, and two parts with the same key, a definition or half a region never
 * pass each other. A blank line passes a whole unit or nothing. In a file with a value or block without its closing
 * bracket, a unit also stays where a move would change which lines that value or block holds.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniUnit
 */
final class XiniMove {

    /**
     * Prevents instances of a class with static members only.
     */
    private XiniMove() {
    }

    /**
     * Decides about one move.
     *
     * <p>Several selections move together as one block when the units they touch are the same or neighbours in one
     * container; otherwise nothing happens.
     *
     * @param file XINI file with a tree that fits the text
     * @param text text of the file
     * @param selections the selection of each caret, empty at the caret, in the order of the carets and at least one;
     *                   a selection that ends at the start of a line does not mean that line
     * @param down whether to move down instead of up
     * @return what happens
     */
    @NotNull
    static Plan plan(@NotNull final PsiFile file, @NotNull final CharSequence text,
                     @NotNull final List<TextRange> selections, final boolean down) {
        final Plan plan = planUnits(file, text, selections, down);
        return plan instanceof final Swap swap && !keepsUnclosed(file, text, swap) ? Stay.INSTANCE : plan;
    }

    /**
     * Decides about one move from the units alone, as {@link #plan(PsiFile, CharSequence, List, boolean)} does before
     * it looks at what the parser makes of the result.
     *
     * @param file XINI file with a tree that fits the text
     * @param text text of the file
     * @param selections the selection of each caret, as for {@code plan}
     * @param down whether to move down instead of up
     * @return what happens
     */
    @NotNull
    private static Plan planUnits(@NotNull final PsiFile file, @NotNull final CharSequence text,
                                  @NotNull final List<TextRange> selections, final boolean down) {
        final List<Span> spans = new ArrayList<>();
        for (final TextRange selection : selections) {
            ProgressManager.checkCanceled();
            final int start = StringUtil.lastIndexOf(text, '\n', 0, selection.getStartOffset()) + 1;
            final int inside = !selection.isEmpty() && text.charAt(selection.getEndOffset() - 1) == '\n'
                    ? selection.getEndOffset() - 1 : selection.getEndOffset();
            final int lineEnd = StringUtil.indexOf(text, '\n', inside);
            final int end = lineEnd < 0 ? text.length() : lineEnd;
            final ASTNode firstLeaf = visibleLeaf(file, start, end, true);
            final ASTNode lastLeaf = visibleLeaf(file, start, end, false);
            if (firstLeaf == null || lastLeaf == null) {
                return selections.size() == 1 ? planBlank(file, text, start, end, down) : Stay.INSTANCE;
            }
            final Span span = span(firstLeaf, lastLeaf);
            if (span != null) {
                spans.add(span);
            }
        }
        if (spans.size() < selections.size()) {
            return spans.isEmpty() ? Lines.INSTANCE : Stay.INSTANCE;
        }
        final Span block = joined(spans);
        return block == null ? Stay.INSTANCE : plan(text, block.first(), block.last(), down);
    }

    /**
     * Reports whether every value and block without its closing bracket holds the same lines after a swap.
     *
     * <p>Where such a form ends depends on the lines that follow it, also on lines that do not touch it, so the text
     * after the swap is parsed and compared.
     *
     * @param file file with a tree that fits the text
     * @param text text of the file
     * @param swap lines that are to change places
     * @return {@code true} when no bracket is open or the open forms hold what they held
     */
    private static boolean keepsUnclosed(@NotNull final PsiFile file, @NotNull final CharSequence text,
                                         @NotNull final Swap swap) {
        final List<String> before = unclosedForms(file);
        if (before.isEmpty()) {
            return true;
        }
        final PsiFile after = PsiFileFactory.getInstance(file.getProject())
                .createFileFromText(file.getName(), file.getLanguage(), swapped(text, swap));
        return after != null && before.equals(unclosedForms(after));
    }

    /**
     * Describes the values and blocks of a file that lack a closing bracket. A section header is not meant.
     *
     * @param file file to look at
     * @return for each of them its kind and its lines in sorted order, the whole list sorted
     */
    @NotNull
    private static List<String> unclosedForms(@NotNull final PsiFile file) {
        final List<String> forms = new ArrayList<>();
        final Deque<ASTNode> open = new ArrayDeque<>(List.of(file.getNode()));
        while (!open.isEmpty()) {
            ProgressManager.checkCanceled();
            final ASTNode node = open.removeLast();
            if (XiniNodes.kindOf(node) != XiniKind.SECTION_HEADER && openBracket(node) != null) {
                forms.add(XiniNodes.kindOf(node) + node.getText().lines().sorted()
                        .collect(Collectors.joining("\n", "\n", "")));
            }
            for (ASTNode child = node.getFirstChildNode(); child != null; child = child.getTreeNext()) {
                open.add(child);
            }
        }
        Collections.sort(forms);
        return forms;
    }

    /**
     * Returns a text with the lines of a swap changed around.
     *
     * @param text text of the file
     * @param swap lines to change around
     * @return the text after the move
     */
    @NotNull
    private static String swapped(@NotNull final CharSequence text, @NotNull final Swap swap) {
        final boolean down = swap.first() < swap.second();
        final int upper = down ? swap.first() : swap.second();
        final int upperEnd = down ? swap.firstEnd() : swap.secondEnd();
        final int lower = down ? swap.second() : swap.first();
        final int lowerEnd = down ? swap.secondEnd() : swap.firstEnd();
        final List<String> lines = List.of(text.toString().split("\n", -1));
        final List<String> moved = new ArrayList<>(lines.subList(0, upper));
        moved.addAll(lines.subList(lower, lowerEnd));
        moved.addAll(lines.subList(upperEnd, lower));
        moved.addAll(lines.subList(upper, upperEnd));
        moved.addAll(lines.subList(lowerEnd, lines.size()));
        return String.join("\n", moved);
    }

    /**
     * Returns the units from one leaf to another, both in the same container.
     *
     * @param firstLeaf first leaf that is meant
     * @param lastLeaf last leaf that is meant
     * @return the units, or {@code null} where the platform has to move lines
     */
    @Nullable
    private static Span span(@NotNull final ASTNode firstLeaf, @NotNull final ASTNode lastLeaf) {
        if (isBroken(firstLeaf) || isBroken(lastLeaf)) {
            return null;
        }
        XiniUnit first = XiniUnit.at(firstLeaf);
        XiniUnit last = XiniUnit.at(lastLeaf);
        while (first != null && last != null && first.container() != last.container()) {
            if (depth(first.container()) >= depth(last.container())) {
                first = XiniUnit.above(first.container());
            } else {
                last = XiniUnit.above(last.container());
            }
        }
        return first == null || last == null ? null : new Span(first, last);
    }

    /**
     * Returns the one block that several spans make up.
     *
     * @param spans spans in the order of the file, at least one
     * @return the block, or {@code null} when they are in different containers or code stands between them
     */
    @Nullable
    private static Span joined(@NotNull final List<Span> spans) {
        Span block = spans.getFirst();
        for (final Span span : spans.subList(1, spans.size())) {
            ProgressManager.checkCanceled();
            if (span.first().container() != block.first().container()) {
                return null;
            }
            if (span.first().first().getStartOffset() >= block.last().end()) {
                final XiniUnit next = block.last().neighbour(true);
                if (next == null || next.first() != span.first().first()) {
                    return null;
                }
            }
            if (span.last().end() > block.last().end()) {
                block = new Span(block.first(), span.last());
            }
        }
        return block;
    }

    /**
     * Decides about the move of blank lines.
     *
     * <p>Blank lines pass the whole unit beside them. They stay where that unit holds them, where a comment would
     * start or stop to belong to a declaration, below a value or block without its closing bracket, and at the edges of
     * the file.
     *
     * @param file file with the lines
     * @param text text of the file
     * @param start start of the first blank line
     * @param end end of the last blank line, at its line break
     * @param down whether to move down
     * @return a swap, or {@link Stay}
     */
    @NotNull
    private static Plan planBlank(@NotNull final PsiFile file, @NotNull final CharSequence text, final int start,
                                  final int end, final boolean down) {
        final PsiElement blank = end >= text.length() ? null : file.findElementAt(start);
        if (blank == null) {
            return Stay.INSTANCE;
        }
        final ASTNode above = XiniNodes.visible(blank.getNode(), false);
        final ASTNode below = XiniNodes.visible(blank.getNode(), true);
        final ASTNode near = down ? below : above;
        final XiniUnit unit = near == null || above != null && isBroken(above) || below != null && isBroken(below)
                ? null : XiniUnit.at(near);
        if (unit == null || (down ? unit.first().getStartOffset() <= end : unit.end() > start)
                || XiniContents.of(unit.first(), unit.end()).broken()
                || unclosed(XiniUnit.code(down ? blank.getNode() : unit.first(), false), unit.first()) != null
                // A file has to begin with its version line, if it has one.
                || !down && unit.node() != null && XiniNodes.kindOf(unit.node()) == XiniKind.HEADER
                // Behind a last line without a break, the blank line would be that break and so be gone.
                || down && unit.end() == text.length()) {
            return Stay.INSTANCE;
        }
        final ASTNode upper = down ? above : unit.last();
        final ASTNode lower = down ? unit.first() : below;
        final boolean meet = upper != null && lower != null && (down
                ? line(text, upper.getStartOffset() + upper.getTextLength()) == line(text, start) - 1
                : line(text, lower.getStartOffset()) == line(text, end) + 1);
        if (meet && XiniNodes.isComment(upper) && XiniNodes.kindOf(upper) != XiniKind.INNER_DOC_LINE
                && XiniNodes.startsLine(upper)) {
            return Stay.INSTANCE;
        }
        final int blankLine = line(text, start);
        final int blankEnd = line(text, end) + 1;
        final int unitLine = line(text, unit.first().getStartOffset());
        final int unitEnd = line(text, unit.end()) + 1;
        return down ? new Swap(blankLine, blankEnd, unitLine, unitEnd)
                : new Swap(unitLine, unitEnd, blankLine, blankEnd);
    }

    /**
     * Decides about the move of units that stand one behind the other.
     *
     * @param text text of the file
     * @param first first unit
     * @param last last unit in the same container, which may be the first
     * @param down whether to move down
     * @return what happens
     */
    @NotNull
    private static Plan plan(@NotNull final CharSequence text, @NotNull final XiniUnit first,
                             @NotNull final XiniUnit last, final boolean down) {
        final XiniContents moved = XiniContents.of(first.first(), last.end());
        final ASTNode beside = XiniNodes.visible(down ? last.last() : first.first(), down);
        if (moved.broken() || beside != null && isBroken(beside)) {
            return Lines.INSTANCE;
        }
        final XiniUnit partner = (down ? last : first).neighbour(down);
        if (partner == null || !movesAsOne(first, last) || partner.fixed()
                || partner.isSection() != first.isSection()) {
            return Stay.INSTANCE;
        }
        final XiniContents passed = XiniContents.of(partner.first(), partner.end());
        final XiniUnit upper = down ? last : partner;
        final XiniUnit lower = down ? partner : first;
        final ASTNode between = XiniNodes.next(upper.last());
        if (passed.broken() || between != null
                && XiniContents.of(between, lower.first().getStartOffset()).broken()) {
            return Lines.INSTANCE;
        }
        final boolean single = first.first() == last.first();
        if (moved.ordered() || passed.ordered() || moved.sharesName(passed)
                || mixesSections(first, moved, partner, passed)
                || !keepsRegions(single ? first : null, moved, partner, passed)
                || becomesValue(upper, down ? partner : last)
                || joinsHeader(down ? first : partner, lower)
                || extendsUnclosed(down ? first : partner, upper, lower, down ? partner : last)) {
            return Stay.INSTANCE;
        }
        return new Swap(line(text, first.first().getStartOffset()), line(text, last.end()) + 1,
                line(text, partner.first().getStartOffset()), line(text, partner.end()) + 1);
    }

    /**
     * Reports whether all units from one to another can move together.
     *
     * @param first first unit
     * @param last last unit
     * @return {@code false} when one of them is fixed or keys and sections are mixed
     */
    private static boolean movesAsOne(@NotNull final XiniUnit first, @NotNull final XiniUnit last) {
        XiniUnit unit = first;
        while (unit != null && !unit.fixed() && unit.isSection() == first.isSection()) {
            ProgressManager.checkCanceled();
            if (unit.first() == last.first()) {
                return true;
            }
            unit = unit.neighbour(true);
        }
        return false;
    }

    /**
     * Reports whether code would end up in another section, because a condition with sections passes it.
     *
     * @param first first unit that moves
     * @param moved contents of all that move
     * @param partner unit that is passed
     * @param passed contents of that unit
     * @return {@code true} when the section of a key below would depend on the condition
     */
    private static boolean mixesSections(@NotNull final XiniUnit first, @NotNull final XiniContents moved,
                                         @NotNull final XiniUnit partner, @NotNull final XiniContents passed) {
        return !first.isSection() && first.node() != null && partner.node() != null
                && (moved.sections() || passed.sections());
    }

    /**
     * Reports whether every region keeps its start before its end and what it holds in it.
     *
     * @param single unit that moves, or {@code null} when there are several
     * @param moved contents of all that move
     * @param partner unit that is passed
     * @param passed contents of that unit
     * @return {@code true} when both parts have whole regions, or a single line of a region passes code without one
     */
    private static boolean keepsRegions(@Nullable final XiniUnit single, @NotNull final XiniContents moved,
                                        @NotNull final XiniUnit partner, @NotNull final XiniContents passed) {
        return moved.whole() && passed.whole()
                || single != null && isRegionLine(single) && !passed.regions()
                || isRegionLine(partner) && !moved.regions();
    }

    /**
     * Reports whether a unit is the start or the end of a region.
     *
     * @param unit unit to look at
     * @return {@code true} for a line with {@code #region} or {@code #endregion}
     */
    private static boolean isRegionLine(@NotNull final XiniUnit unit) {
        final XiniKind kind = unit.node() == null ? null : XiniNodes.kindOf(unit.node());
        return kind == XiniKind.REGION_DIRECTIVE || kind == XiniKind.ENDREGION_DIRECTIVE;
    }

    /**
     * Reports whether a statement without a semicolon would become the value of its block.
     *
     * @param upper unit that comes to stand below
     * @param lower last unit that comes to stand above
     * @return {@code true} when the upper unit ends in a brace, can have a value and would be the last of its block
     */
    private static boolean becomesValue(@NotNull final XiniUnit upper, @NotNull final XiniUnit lower) {
        final ASTNode statement = upper.node();
        return statement != null && XiniNodes.kindOf(statement) == XiniKind.EXPR_STMT
                && XiniNodes.child(statement, XiniKind.SEMI) == null
                && XiniUnit.hasValue(statement.getFirstChildNode())
                && lower.node() != null && lower.neighbour(true) == null;
    }

    /**
     * Reports whether a directive or a condition without code would become part of the header, which it could not leave
     * again.
     *
     * @param upper first unit that comes to stand below
     * @param lower unit that comes to stand above
     * @return {@code true} for a unit without code that would be the first one behind the header
     */
    private static boolean joinsHeader(@NotNull final XiniUnit upper, @NotNull final XiniUnit lower) {
        return lower.node() != null && XiniNodes.kindOf(upper.container()) == XiniKind.ROOT_SECTION
                && !upper.hasCodeAbove() && !XiniContents.of(lower.first(), lower.end()).code();
    }

    /**
     * Returns the first or last leaf on some lines that is not blank.
     *
     * @param file file with the lines
     * @param start start of the first line
     * @param end end of the last line
     * @param first whether the first leaf is meant instead of the last
     * @return the leaf, or {@code null} when the lines are blank
     */
    @Nullable
    private static ASTNode visibleLeaf(@NotNull final PsiFile file, final int start, final int end,
                                       final boolean first) {
        final PsiElement element = file.findElementAt(first || start == end ? start : end - 1);
        ASTNode leaf = element == null ? null : element.getNode();
        if (leaf != null && XiniNodes.isBlank(leaf)) {
            leaf = XiniNodes.visible(leaf, first);
        }
        return leaf == null || leaf.getStartOffset() > end || leaf.getStartOffset() + leaf.getTextLength() <= start
                ? null : leaf;
    }

    /**
     * Reports whether the parser put a leaf into an error.
     *
     * @param leaf leaf to look at
     * @return {@code true} when a node around it is an error
     */
    private static boolean isBroken(@NotNull final ASTNode leaf) {
        for (ASTNode node = leaf; node != null; node = node.getTreeParent()) {
            if (XiniNodes.kindOf(node) == XiniKind.ERROR) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a value or block without its closing bracket would take in code that comes to stand below it.
     *
     * @param upperFirst first unit that comes to stand below
     * @param upperLast last unit that comes to stand below
     * @param lowerFirst first unit that comes to stand above
     * @param lowerLast last unit that comes to stand above
     * @return {@code true} when a condition or code further to the right comes below something without its closing
     *         bracket
     */
    private static boolean extendsUnclosed(@NotNull final XiniUnit upperFirst, @NotNull final XiniUnit upperLast,
                                           @NotNull final XiniUnit lowerFirst, @NotNull final XiniUnit lowerLast) {
        final ASTNode upperCode = firstCode(upperFirst.first(), upperLast.end());
        final ASTNode lowerCode = firstCode(lowerFirst.first(), lowerLast.end());
        // A comment is part of no value, so passing one changes nothing about what follows what.
        return upperCode != null && lowerCode != null
                && (takesIn(XiniUnit.code(upperFirst.first(), false), upperFirst.first(), lowerCode)
                || takesIn(lastCode(lowerLast), XiniNodes.next(lowerLast.last()), upperCode)
                || takesIn(lastCode(upperLast), XiniNodes.next(upperLast.last()),
                        XiniUnit.code(lowerLast.last(), true)));
    }

    /**
     * Reports whether something without its closing bracket would go on in the code that comes to stand below it.
     *
     * @param upper last code above, or {@code null} at the start of the file
     * @param lower leaf that stands behind it now, or {@code null} at the end of the file
     * @param code first leaf of the code that comes to stand below, or {@code null} for the end of the file
     * @return {@code true} for a condition and for code further to the right than the line with the opening bracket
     */
    private static boolean takesIn(@Nullable final ASTNode upper, @Nullable final ASTNode lower,
                                   @Nullable final ASTNode code) {
        final ASTNode open = code == null ? null : unclosed(upper, lower);
        return open != null && (startsCondition(code) || indent(code) > indent(open));
    }

    /**
     * Returns the first leaf of code from a leaf on.
     *
     * @param first leaf to start with
     * @param end where to stop
     * @return the leaf, or {@code null} when only comments stand there
     */
    @Nullable
    private static ASTNode firstCode(@NotNull final ASTNode first, final int end) {
        final ASTNode leaf = XiniNodes.isComment(first) ? XiniUnit.code(first, true) : first;
        return leaf == null || leaf.getStartOffset() >= end ? null : leaf;
    }

    /**
     * Returns the last leaf of code up to the end of a unit.
     *
     * @param unit unit with code in it
     * @return the leaf, or {@code null} when there is none
     */
    @Nullable
    private static ASTNode lastCode(@NotNull final XiniUnit unit) {
        return XiniNodes.isComment(unit.last()) ? XiniUnit.code(unit.last(), false) : unit.last();
    }

    /**
     * Reports whether a conditional group starts with a leaf.
     *
     * @param leaf leaf of code
     * @return {@code true} for the first leaf of a group
     */
    private static boolean startsCondition(@NotNull final ASTNode leaf) {
        ASTNode node = leaf;
        while (node != null && node.getStartOffset() == leaf.getStartOffset()) {
            if (XiniNodes.kindOf(node) == XiniKind.CONDITIONAL_GROUP) {
                return true;
            }
            node = node.getTreeParent();
        }
        return false;
    }

    /**
     * Counts the characters before the first one on the line of a node that is not blank.
     *
     * @param node node of the tree
     * @return the number of blanks and tabs
     */
    private static int indent(@NotNull final ASTNode node) {
        final CharSequence text = node.getPsi().getContainingFile().getNode().getChars();
        int start = node.getStartOffset();
        while (start > 0 && text.charAt(start - 1) != '\n') {
            start--;
        }
        int end = start;
        while (end < text.length() && (text.charAt(end) == ' ' || text.charAt(end) == '\t')) {
            end++;
        }
        return end - start;
    }

    /**
     * Returns what ends between two leaves without its closing bracket, so that only the parser's guess says where it
     * ends. A section header is not meant: it ends with its line, with or without the bracket.
     *
     * @param upper last code above, or {@code null} at the start of the file
     * @param lower leaf below, or {@code null} at the end of the file
     * @return the innermost opening bracket around the upper leaf without a closing one, or {@code null}
     */
    @Nullable
    private static ASTNode unclosed(@Nullable final ASTNode upper, @Nullable final ASTNode lower) {
        ASTNode node = upper == null ? null : upper.getTreeParent();
        while (node != null && (lower == null
                || node.getStartOffset() + node.getTextLength() <= lower.getStartOffset())) {
            final ASTNode open = XiniNodes.kindOf(node) == XiniKind.SECTION_HEADER ? null : openBracket(node);
            if (open != null) {
                return open;
            }
            node = node.getTreeParent();
        }
        return null;
    }

    /**
     * Returns the first opening bracket of a node that has more of them than closing ones.
     *
     * @param node composite
     * @return the bracket, or {@code null} when every bracket is closed
     */
    @Nullable
    static ASTNode openBracket(@NotNull final ASTNode node) {
        int brackets = 0;
        ASTNode first = null;
        for (ASTNode child = node.getFirstChildNode(); child != null; child = child.getTreeNext()) {
            ProgressManager.checkCanceled();
            final XiniKind kind = XiniNodes.kindOf(child);
            // As an operator, "<" and ">" need no partner.
            if (kind == null || kind == XiniKind.LT || kind == XiniKind.GT) {
                continue;
            }
            if (XiniNodes.OPENING.containsValue(kind)) {
                brackets++;
                first = first == null ? child : first;
            } else if (XiniNodes.OPENING.containsKey(kind)) {
                brackets--;
            }
        }
        return brackets > 0 ? first : null;
    }

    /**
     * Counts the nodes around a node.
     *
     * @param node node of the tree
     * @return the number, 0 for the root
     */
    private static int depth(@NotNull final ASTNode node) {
        int depth = 0;
        for (ASTNode parent = node.getTreeParent(); parent != null; parent = parent.getTreeParent()) {
            depth++;
        }
        return depth;
    }

    /**
     * Returns the line of an offset.
     *
     * @param text text of the file
     * @param offset offset in the text
     * @return the line, counted from 0
     */
    private static int line(@NotNull final CharSequence text, final int offset) {
        return StringUtil.countChars(text, '\n', 0, offset, false);
    }

    /**
     * Units that stand one behind the other in one container.
     *
     * @param first first unit
     * @param last last unit, which may be the first
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Span(@NotNull XiniUnit first, @NotNull XiniUnit last) {
    }

    /**
     * What happens.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    sealed interface Plan permits Swap, Stay, Lines {
    }

    /**
     * Two groups of lines change places, and the lines between them stay. Ends are exclusive.
     *
     * @param first first line that moves
     * @param firstEnd line behind the last one that moves
     * @param second first line that is passed
     * @param secondEnd line behind the last one that is passed
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Swap(int first, int firstEnd, int second, int secondEnd) implements Plan {
    }

    /**
     * Nothing happens.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    enum Stay implements Plan {

        /**
         * The only value.
         */
        INSTANCE
    }

    /**
     * The platform moves the line, as in a text file.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    enum Lines implements Plan {

        /**
         * The only value.
         */
        INSTANCE
    }
}
