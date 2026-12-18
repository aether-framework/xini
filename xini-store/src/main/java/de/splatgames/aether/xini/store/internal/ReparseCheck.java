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

package de.splatgames.aether.xini.store.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * Compares token structure outside source ranges changed before a fresh parse.
 *
 * <p>The comparison ignores tokens touched in the unchanged tree and tokens wholly created by replacement images in
 * the edited tree. Every remaining token must retain mapped position, length, kind, its two enclosing kinds, ancestor
 * depth, enclosing entry and enclosing section. A replacement image can hide new tokens only below a value node that
 * begins in that image,
 * preventing a line break in a bare value from hiding a newly parsed entry. Both trees are traversed iteratively,
 * and cancellation is checked every 1,024 visited tokens.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TreeEdits
 */
@ApiStatus.Internal
public final class ReparseCheck {

    /**
     * Number of visited tokens between cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Prevents construction of the stateless namespace.
     */
    private ReparseCheck() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the first edited-text offset whose token structure differs outside changes.
     *
     * @param oldTree tree from which change coordinates were derived
     * @param newTree fresh parse of the edited text
     * @param changes sorted, non-overlapping changes in unchanged-source coordinates
     * @param cancellation cooperative cancellation token
     * @return {@code -1} when unchanged syntax agrees, otherwise the first edited-text mismatch offset
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalArgumentException if the change order is invalid or the edited tree length differs from the
     *                                  computed result length
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public static int firstMismatch(@NotNull final SyntaxTree oldTree, @NotNull final SyntaxTree newTree,
                                    @NotNull final List<TextChange> changes,
                                    @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(oldTree, "oldTree");
        Objects.requireNonNull(newTree, "newTree");
        Objects.requireNonNull(changes, "changes");
        Objects.requireNonNull(cancellation, "cancellation");
        final long expectedLength = TextChanges.newLength(oldTree.textLength(), changes);
        if (expectedLength != newTree.textLength()) {
            throw new IllegalArgumentException("new tree length " + newTree.textLength()
                    + " differs from computed length " + expectedLength);
        }

        final Counter counter = new Counter();
        final List<TokenShape> oldAll = tokens(oldTree, cancellation, counter, new OwnerMapper(changes));
        final List<TokenShape> newAll = tokens(newTree, cancellation, counter, null);
        final List<TokenShape> oldKept = filterOld(oldAll, oldTree.text(), changes);
        final List<Image> images = images(oldTree.text(), changes);
        final FilteredNew filteredNew = filterNew(newAll, images);
        final int structural = compare(oldKept, filteredNew.tokens(), changes);
        if (structural < 0) {
            return filteredNew.straddlingOffset();
        }
        if (filteredNew.straddlingOffset() < 0) {
            return structural;
        }
        return Math.min(structural, filteredNew.straddlingOffset());
    }

    /**
     * Traverses one tree with an explicit stack and captures non-zero-width tokens.
     *
     * @param tree tree to walk
     * @param cancellation cancellation token
     * @param counter shared token counter
     * @param ownerMapper maps old-tree owners, or {@code null} for raw new-tree owners
     * @return document-order token shapes
     */
    @NotNull
    private static List<TokenShape> tokens(@NotNull final SyntaxTree tree,
                                           @NotNull final Cancellation cancellation,
                                           @NotNull final Counter counter,
                                           @Nullable final OwnerMapper ownerMapper) {
        final List<TokenShape> result = new ArrayList<>();
        final Deque<WalkItem> pending = new ArrayDeque<>();
        pending.push(new WalkItem(tree.root(), 0, -1, -1, -1, -1));
        while (!pending.isEmpty()) {
            final WalkItem item = pending.pop();
            if (item.element() instanceof SyntaxNode node) {
                final boolean value = isValueNode(node);
                final XiniKind kind = XiniKind.of(node.kind());
                final int valueStart = value ? node.range().start() : item.valueStart();
                final int valueEnd = value ? node.range().end() : item.valueEnd();
                final int entryStart = kind == XiniKind.ENTRY
                        ? ownerStart(ownerMapper, node.range().start()) : item.entryStart();
                final int sectionStart = kind == XiniKind.SECTION
                        ? ownerStart(ownerMapper, node.range().start()) : item.sectionStart();
                for (int index = node.elementCount() - 1; index >= 0; index--) {
                    pending.push(new WalkItem(node.element(index), item.depth() + 1, valueStart, valueEnd,
                            entryStart, sectionStart));
                }
            } else if (item.element() instanceof SyntaxToken token) {
                counter.visited++;
                if (counter.visited % CANCELLATION_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                if (!token.range().isEmpty()) {
                    final SyntaxNode grandparent = token.parent().parent();
                    result.add(new TokenShape(token.range().start(), token.range().length(), token.kind(),
                            token.parent().kind(), grandparent == null ? null : grandparent.kind(), item.depth(),
                            item.valueStart(), item.valueEnd(), item.entryStart(), item.sectionStart()));
                }
            }
        }
        return result;
    }

    /**
     * Reports whether a node is a complete replaceable value form.
     *
     * @param node candidate node
     * @return whether its semantic range can be one replacement image
     */
    private static boolean isValueNode(@NotNull final SyntaxNode node) {
        final XiniKind kind = XiniKind.of(node.kind());
        return kind == XiniKind.PLAIN_VALUE || kind == XiniKind.STRING_VALUE || kind == XiniKind.LIST_VALUE
                || kind == XiniKind.MAP_VALUE || kind == XiniKind.COMPUTED_VALUE;
    }

    /**
     * Drops unchanged-tree tokens touched by a range or strictly containing an insertion.
     *
     * <p>An insertion before the final EOF character also drops that character's token. Its parser ownership may change
     * when lines are added before it although its source byte is retained.
     *
     * @param tokens document-order old tokens
     * @param source unchanged source text
     * @param changes ordered changes
     * @return unaffected tokens
     */
    @NotNull
    private static List<TokenShape> filterOld(@NotNull final List<TokenShape> tokens, @NotNull final String source,
                                              @NotNull final List<TextChange> changes) {
        final List<TokenShape> result = new ArrayList<>(tokens.size());
        int firstCandidate = 0;
        for (final TokenShape token : tokens) {
            while (firstCandidate < changes.size()
                    && changes.get(firstCandidate).end() <= token.start()
                    && !(isEofInsertion(source, changes.get(firstCandidate))
                    && changes.get(firstCandidate).offset() == token.start())) {
                firstCandidate++;
            }
            boolean touched = false;
            for (int index = firstCandidate; index < changes.size(); index++) {
                final TextChange change = changes.get(index);
                if (change.offset() >= token.end()) {
                    break;
                }
                if (change.isInsertion()) {
                    if ((token.start() < change.offset() && change.offset() < token.end())
                            || (isEofInsertion(source, change) && token.start() == change.offset())) {
                        touched = true;
                        break;
                    }
                } else if (token.start() < change.end() && change.offset() < token.end()) {
                    touched = true;
                    break;
                }
            }
            if (!touched) {
                result.add(token);
            }
        }
        return result;
    }

    /**
     * Computes edited-coordinate replacement images in list order.
     *
     * @param source unchanged source text
     * @param changes ordered changes
     * @return positive-width images in edited coordinates
     */
    @NotNull
    private static List<Image> images(@NotNull final String source, @NotNull final List<TextChange> changes) {
        final List<Image> result = new ArrayList<>();
        long delta = 0;
        for (final TextChange change : changes) {
            final int start = Math.toIntExact((long) change.offset() + delta);
            if (!change.replacement().isEmpty()) {
                final int trailingEof = isEofInsertion(source, change) ? 1 : 0;
                result.add(new Image(start, start + change.replacement().length() + trailingEof, change.isInsertion(),
                        change.isInsertion() && isLineInsertion(source, change.offset()),
                        change.replacement().indexOf('\n') >= 0 || change.replacement().indexOf('\r') >= 0));
            }
            delta += change.delta();
        }
        return result;
    }

    /**
     * Drops tokens wholly created inside replacement images and remembers the first straddling token.
     *
     * @param tokens document-order edited tokens
     * @param images positive-width replacement images
     * @return kept tokens and first straddling offset
     */
    @NotNull
    private static FilteredNew filterNew(@NotNull final List<TokenShape> tokens,
                                         @NotNull final List<Image> images) {
        final List<TokenShape> result = new ArrayList<>(tokens.size());
        int firstCandidate = 0;
        int straddling = -1;
        for (final TokenShape token : tokens) {
            while (firstCandidate < images.size() && images.get(firstCandidate).end() <= token.start()) {
                firstCandidate++;
            }
            boolean created = false;
            boolean overlaps = false;
            for (int index = firstCandidate; index < images.size(); index++) {
                final Image image = images.get(index);
                if (image.start() >= token.end()) {
                    break;
                }
                if (image.start() <= token.start() && token.end() <= image.end()) {
                    final boolean containedValue = token.valueStart() >= image.start()
                            && token.valueStart() < image.end();
                    if (image.lineInsertion() || (image.insertion()
                            && (!image.hasLineBreak() || containedValue))
                            || (!image.insertion() && containedValue)) {
                        created = true;
                        break;
                    }
                    overlaps = true;
                } else if (token.start() < image.end() && image.start() < token.end()) {
                    overlaps = true;
                }
            }
            if (!created) {
                result.add(token);
                if (overlaps && straddling < 0) {
                    straddling = token.start();
                }
            }
        }
        return new FilteredNew(List.copyOf(result), straddling);
    }

    /**
     * Reports whether an insertion occurs immediately before the source's final EOF character.
     *
     * @param source unchanged source text
     * @param change source-coordinate change
     * @return whether the insertion precedes a final EOF character
     */
    private static boolean isEofInsertion(@NotNull final String source, @NotNull final TextChange change) {
        return change.isInsertion() && change.offset() == source.length() - 1
                && !source.isEmpty() && source.charAt(change.offset()) == '\u001a';
    }

    /**
     * Recognizes a whole-line insertion from the unchanged source coordinate.
     *
     * @param source unchanged source text
     * @param offset insertion coordinate
     * @return whether the coordinate starts a line, follows a leading byte-order mark, follows the final source
     *         character, or precedes a final EOF character
     */
    private static boolean isLineInsertion(@NotNull final String source, final int offset) {
        if (offset == 0 || offset == source.length()) {
            return true;
        }
        if (offset < 0 || offset > source.length()) {
            return false;
        }
        if (offset == source.length() - 1 && source.charAt(offset) == '\u001a') {
            return true;
        }
        if (offset == 1 && source.charAt(0) == '﻿') {
            return true;
        }
        final char previous = source.charAt(offset - 1);
        return previous == '\n' || (previous == '\r' && source.charAt(offset) != '\n');
    }

    /**
     * Compares retained token streams while mapping old starts in one pass.
     *
     * @param oldTokens unaffected unchanged-tree tokens
     * @param newTokens unaffected edited-tree tokens
     * @param changes ordered changes
     * @return first mismatch offset, or negative one
     */
    private static int compare(@NotNull final List<TokenShape> oldTokens,
                               @NotNull final List<TokenShape> newTokens,
                               @NotNull final List<TextChange> changes) {
        int changeIndex = 0;
        long delta = 0;
        final int common = Math.min(oldTokens.size(), newTokens.size());
        for (int index = 0; index < common; index++) {
            final TokenShape oldToken = oldTokens.get(index);
            while (changeIndex < changes.size() && changes.get(changeIndex).end() <= oldToken.start()) {
                delta += changes.get(changeIndex).delta();
                changeIndex++;
            }
            final int mappedStart = Math.toIntExact((long) oldToken.start() + delta);
            final TokenShape newToken = newTokens.get(index);
            if (mappedStart != newToken.start()) {
                return Math.min(mappedStart, newToken.start());
            }
            if (oldToken.length() != newToken.length() || !oldToken.kind().equals(newToken.kind())
                    || !oldToken.parentKind().equals(newToken.parentKind())
                    || !Objects.equals(oldToken.grandparentKind(), newToken.grandparentKind())
                    || oldToken.depth() != newToken.depth()
                    || oldToken.entryStart() != newToken.entryStart()
                    || oldToken.sectionStart() != newToken.sectionStart()) {
                return newToken.start();
            }
        }
        if (newTokens.size() > common) {
            return newTokens.get(common).start();
        }
        if (oldTokens.size() > common) {
            final TokenShape oldToken = oldTokens.get(common);
            while (changeIndex < changes.size() && changes.get(changeIndex).end() <= oldToken.start()) {
                delta += changes.get(changeIndex).delta();
                changeIndex++;
            }
            return Math.toIntExact((long) oldToken.start() + delta);
        }
        return -1;
    }

    /**
     * Returns the raw new-tree start or maps an old-tree owner start through ordered changes.
     *
     * @param mapper old-tree mapper, or {@code null} for new-tree positions
     * @param start source owner start
     * @return edited or raw owner start
     */
    private static int ownerStart(@Nullable final OwnerMapper mapper, final int start) {
        return mapper == null ? start : mapper.map(start);
    }

    /**
     * Maps monotonically visited owner starts through one ordered change list.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OwnerMapper {

        /**
         * Source-coordinate changes traversed once.
         */
        @NotNull
        private final List<TextChange> changes;

        /**
         * First change not wholly before the most recently mapped owner.
         */
        private int index;

        /**
         * Total length difference of changes wholly before the current owner.
         */
        private long delta;

        /**
         * Starts a mapper over one validated ordered list.
         *
         * @param changes source-coordinate changes
         */
        private OwnerMapper(@NotNull final List<TextChange> changes) {
            this.changes = changes;
        }

        /**
         * Maps an owner start or marks it absent when a non-empty replacement straddles it.
         *
         * <p>A range beginning exactly at the owner keeps that owner at the replacement start. A single-line insertion
         * exactly at the owner start expands that owner with a new leading token and therefore does not move it. A
         * whole-line insertion at the same offset still moves it.
         *
         * @param start non-negative source owner start in monotone traversal order
         * @return corresponding edited start, or negative one for a removed owner
         */
        private int map(final int start) {
            while (this.index < this.changes.size()) {
                final TextChange before = this.changes.get(this.index);
                if (before.end() > start || (before.end() == start && before.isInsertion()
                        && before.replacement().indexOf('\n') < 0 && before.replacement().indexOf('\r') < 0)) {
                    break;
                }
                this.delta += before.delta();
                this.index++;
            }
            if (this.index < this.changes.size()) {
                final TextChange change = this.changes.get(this.index);
                if (!change.isInsertion() && change.offset() < start && start < change.end()) {
                    return -1;
                }
            }
            return Math.toIntExact((long) start + this.delta);
        }
    }

    /**
     * Holds one element and its number of ancestors during an iterative walk.
     *
     * @param element node or token to visit
     * @param depth number of ancestors
     * @param valueStart nearest value-node start, or negative one
     * @param valueEnd nearest value-node end, or negative one
     * @param entryStart enclosing entry start, mapped for the old tree, or negative one
     * @param sectionStart enclosing section start, mapped for the old tree, or negative one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record WalkItem(@NotNull SyntaxElement element, int depth, int valueStart, int valueEnd,
                            int entryStart, int sectionStart) {

        /**
         * Returns positions and depth without rendering the retained syntax element.
         *
         * @return bounded walk-item description
         */
        @NotNull
        @Override
        public String toString() {
            return "WalkItem[depth=" + this.depth + ", value=" + this.valueStart + ".." + this.valueEnd + ']';
        }
    }

    /**
     * Captures the structural facts compared for one token.
     *
     * @param start semantic token start
     * @param length positive semantic token length
     * @param kind token kind
     * @param parentKind direct parent-node kind
     * @param grandparentKind enclosing parent kind, or {@code null} at the root
     * @param depth number of ancestors
     * @param valueStart nearest value-node start, or negative one
     * @param valueEnd nearest value-node end, or negative one
     * @param entryStart enclosing entry start, mapped for the old tree, or negative one
     * @param sectionStart enclosing section start, mapped for the old tree, or negative one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TokenShape(int start, int length, @NotNull SyntaxKind kind,
                              @NotNull SyntaxKind parentKind, @Nullable SyntaxKind grandparentKind,
                              int depth, int valueStart, int valueEnd, int entryStart, int sectionStart) {
        /**
         * Returns the exclusive token end.
         *
         * @return start plus length
         */
        private int end() {
            return this.start + this.length;
        }
    }

    /**
     * Describes one positive-width replacement image in edited coordinates.
     *
     * @param start inclusive edited start
     * @param end exclusive edited end
     * @param insertion whether the source change has zero length
     * @param lineInsertion whether the image comes from a whole-line insertion
     * @param hasLineBreak whether a zero-width insertion introduces a line boundary
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Image(int start, int end, boolean insertion, boolean lineInsertion, boolean hasLineBreak) {
    }

    /**
     * Carries edited tokens and the first token that straddles a replacement boundary.
     *
     * @param tokens unaffected edited tokens
     * @param straddlingOffset first straddling token start, or negative one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FilteredNew(@NotNull List<TokenShape> tokens, int straddlingOffset) {
    }

    /**
     * Shares the cancellation interval across both tree walks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Counter {

        /**
         * Number of tokens encountered so far.
         */
        private int visited;
    }
}
