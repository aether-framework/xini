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
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Infers entry and section spacing from neighboring syntax.
 *
 * <p>An insertion first copies the nearest usable direct entry above it. Otherwise the most frequent file-wide layout
 * wins, with the first occurrence breaking a tie, and the conventional style is the final fallback. File-wide walking
 * is iterative. The class has no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LineStyle
 */
@ApiStatus.Internal
public final class StyleInference {

    /**
     * Number of entered nodes between cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Prevents construction of the stateless namespace.
     */
    private StyleInference() {
        throw new AssertionError("no instances");
    }

    /**
     * Reads the layout of one complete entry line.
     *
     * <p>Unsupported profile whitespace is normalized to one ordinary blank. An unterminated entry uses
     * {@code defaultLineEnding}; an empty value copies the spacing before its delimiter.
     *
     * @param entry an {@code ENTRY} node
     * @param defaultLineEnding LF, CRLF or lone CR used for an unterminated entry
     * @return the entry style, or {@code null} without a delimiter or complete line
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code entry} has another kind or the default terminator is unsupported
     */
    @Nullable
    public static LineStyle ofEntry(@NotNull final SyntaxNode entry, @NotNull final String defaultLineEnding) {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(defaultLineEnding, "defaultLineEnding");
        LineStyle.requireLineEnding(defaultLineEnding);
        if (XiniKind.of(entry.kind()) != XiniKind.ENTRY) {
            throw new IllegalArgumentException("expected ENTRY, got " + entry.kind().name());
        }
        final EntryView view = new EntryView(entry);
        final SyntaxToken delimiter = view.delimiter();
        if (delimiter == null) {
            return null;
        }
        final ItemExtent extent = ItemExtent.of(entry);
        if (!extent.isLineItem() || delimiter.text().isEmpty()) {
            return null;
        }
        final SyntaxToken previous = delimiter.previousToken();
        final String before = horizontalBetween(previous, delimiter);
        final String after = view.value() == null ? before : horizontalAfter(delimiter);
        final String ending = extent.hasTerminator() ? extent.terminator() : defaultLineEnding;
        return LineStyle.of(normalizeHorizontal(extent.indentation()), before, delimiter.text().charAt(0), after,
                ending);
    }

    /**
     * Chooses a style for a new direct child line.
     *
     * <p>The nearest usable direct entry whose semantic end does not exceed {@code beforeOffset} wins. The fallback
     * walk
     * visits every entry in document order and checks cancellation every 1,024 nodes.
     *
     * @param container node that will directly contain the inserted line
     * @param beforeOffset insertion offset in the owning tree
     * @param defaultLineEnding LF, CRLF or lone CR from the file image
     * @param cancellation cooperative cancellation token
     * @return inferred style, never {@code null}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the offset is outside the owning tree, the container kind is unsupported, or
     *                                  the default terminator is unsupported
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static LineStyle forInsertion(@NotNull final SyntaxNode container, final int beforeOffset,
                                         @NotNull final String defaultLineEnding,
                                         @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(container, "container");
        Objects.requireNonNull(defaultLineEnding, "defaultLineEnding");
        Objects.requireNonNull(cancellation, "cancellation");
        LineStyle.requireLineEnding(defaultLineEnding);
        requireContainer(container);
        if (beforeOffset < 0 || beforeOffset > container.tree().textLength()) {
            throw new IllegalArgumentException("beforeOffset is outside the owning tree: " + beforeOffset);
        }
        final LineStyle direct = directStyle(container, beforeOffset, defaultLineEnding);
        return direct == null ? fallbackForInsertion(container.tree(), defaultLineEnding, cancellation) : direct;
    }

    /**
     * Chooses a style for a new direct child line using a caller-cached file-wide fallback.
     *
     * <p>The supplied fallback avoids repeating an input-wide walk when a batch adds several lines to containers
     * without direct entries. A usable direct entry still takes precedence over that fallback.
     *
     * @param container node that will directly contain the inserted line
     * @param beforeOffset insertion offset in the owning tree
     * @param defaultLineEnding LF, CRLF or lone CR from the file image
     * @param fallbackStyle file-wide fallback inferred before this call
     * @param cancellation cooperative cancellation token
     * @return inferred style, never {@code null}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the offset is outside the owning tree, the container kind is unsupported, or
     *                                  the default terminator is unsupported
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static LineStyle forInsertion(@NotNull final SyntaxNode container, final int beforeOffset,
                                         @NotNull final String defaultLineEnding,
                                         @NotNull final LineStyle fallbackStyle,
                                         @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(container, "container");
        Objects.requireNonNull(defaultLineEnding, "defaultLineEnding");
        Objects.requireNonNull(fallbackStyle, "fallbackStyle");
        Objects.requireNonNull(cancellation, "cancellation");
        LineStyle.requireLineEnding(defaultLineEnding);
        requireContainer(container);
        if (beforeOffset < 0 || beforeOffset > container.tree().textLength()) {
            throw new IllegalArgumentException("beforeOffset is outside the owning tree: " + beforeOffset);
        }
        final LineStyle direct = directStyle(container, beforeOffset, defaultLineEnding);
        return direct == null ? fallbackStyle.withLineEnding(defaultLineEnding) : direct;
    }

    /**
     * Infers the file-wide fallback layout for insertions with no usable direct entry.
     *
     * <p>The walk visits each entry once in document order, making the result suitable for a caller that inserts
     * several lines into containers without direct entries. The first most-frequent style breaks ties.
     *
     * @param tree parsed file tree
     * @param defaultLineEnding LF, CRLF or lone CR used for unterminated entries
     * @param cancellation cooperative cancellation token
     * @return the most frequent style, or the conventional style when no entry supplies one
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the default terminator is unsupported
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static LineStyle fallbackForInsertion(@NotNull final SyntaxTree tree,
                                                 @NotNull final String defaultLineEnding,
                                                 @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(defaultLineEnding, "defaultLineEnding");
        Objects.requireNonNull(cancellation, "cancellation");
        LineStyle.requireLineEnding(defaultLineEnding);
        final Map<LineStyle, Integer> counts = new LinkedHashMap<>();
        final Deque<SyntaxNode> pending = new ArrayDeque<>();
        pending.push(tree.root());
        int visited = 0;
        while (!pending.isEmpty()) {
            final SyntaxNode node = pending.pop();
            visited++;
            if (visited % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            if (XiniKind.of(node.kind()) == XiniKind.ENTRY) {
                final LineStyle observed = ofEntry(node, defaultLineEnding);
                if (observed != null) {
                    final LineStyle key = observed.withLineEnding(defaultLineEnding);
                    counts.put(key, counts.getOrDefault(key, 0) + 1);
                }
            }
            for (int index = node.elementCount() - 1; index >= 0; index--) {
                final SyntaxElement element = node.element(index);
                if (element instanceof SyntaxNode child) {
                    pending.push(child);
                }
            }
        }
        LineStyle selected = null;
        int maximum = 0;
        for (final Map.Entry<LineStyle, Integer> entry : counts.entrySet()) {
            if (entry.getValue() > maximum) {
                selected = entry.getKey();
                maximum = entry.getValue();
            }
        }
        return selected == null ? LineStyle.standard(defaultLineEnding) : selected;
    }

    /**
     * Finds the nearest usable entry that is a direct preceding child of one container.
     *
     * @param container direct parent of the requested insertion
     * @param beforeOffset insertion offset in the owning tree
     * @param defaultLineEnding terminator for an unterminated source line
     * @return copied direct-entry style, or {@code null} when no direct entry supplies one
     */
    @Nullable
    private static LineStyle directStyle(@NotNull final SyntaxNode container, final int beforeOffset,
                                         @NotNull final String defaultLineEnding) {
        final List<SyntaxNode> direct = container.children();
        for (int index = direct.size() - 1; index >= 0; index--) {
            final SyntaxNode child = direct.get(index);
            if (XiniKind.of(child.kind()) == XiniKind.ENTRY && child.range().end() <= beforeOffset) {
                final LineStyle style = ofEntry(child, defaultLineEnding);
                if (style != null) {
                    return style;
                }
            }
        }
        return null;
    }

    /**
     * Infers the blank-line gap before a section appended to a file.
     *
     * <p>The result copies at most two blank lines above the last direct section header. A non-empty file without a
     * section uses one; an empty or byte-order-mark-only file uses zero. The walk covers direct root children only.
     *
     * @param tree parsed file tree
     * @return zero, one or two blank lines
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    @Range(from = 0, to = 2)
    public static int blankLinesBeforeNewSection(@NotNull final SyntaxTree tree) {
        Objects.requireNonNull(tree, "tree");
        SyntaxNode lastSection = null;
        for (final SyntaxNode child : tree.root().children()) {
            if (XiniKind.of(child.kind()) == XiniKind.SECTION) {
                lastSection = child;
            }
        }
        if (lastSection == null) {
            return isEmptyOrMark(tree) ? 0 : 1;
        }
        final SyntaxNode header = lastSection.child(XiniKind.SECTION_HEADER.kind());
        if (header == null) {
            return 1;
        }
        final SyntaxToken first = header.firstToken();
        if (first == null || first.previousToken() == null) {
            return 1;
        }
        return Math.min(2, ItemExtent.of(header).blankLinesAbove());
    }

    /**
     * Collects horizontal trivia between two significant tokens.
     *
     * @param previous token before the delimiter, or {@code null}
     * @param delimiter delimiter token
     * @return exact blanks and tabs, or one blank when another whitespace character occurs
     */
    @NotNull
    private static String horizontalBetween(@Nullable final SyntaxToken previous,
                                            @NotNull final SyntaxToken delimiter) {
        final StringBuilder result = new StringBuilder();
        if (previous != null) {
            appendWhitespace(result, previous.trailingTrivia());
        }
        appendWhitespace(result, delimiter.leadingTrivia());
        return normalizeHorizontal(result);
    }

    /**
     * Collects the delimiter's trailing whitespace before a value.
     *
     * @param delimiter delimiter token
     * @return exact blanks and tabs, or one blank when another whitespace character occurs
     */
    @NotNull
    private static String horizontalAfter(@NotNull final SyntaxToken delimiter) {
        final StringBuilder result = new StringBuilder();
        appendWhitespace(result, delimiter.trailingTrivia());
        return normalizeHorizontal(result);
    }

    /**
     * Appends only pieces classified as whitespace.
     *
     * @param result destination
     * @param trivia positioned trivia in source order
     */
    private static void appendWhitespace(@NotNull final StringBuilder result,
                                         @NotNull final List<SyntaxTrivia> trivia) {
        for (final SyntaxTrivia piece : trivia) {
            if (piece.kind().equals(XiniKind.WHITESPACE.kind())) {
                result.append(piece.text());
            }
        }
    }

    /**
     * Replaces a profile-specific horizontal run with one portable blank.
     *
     * @param text collected whitespace
     * @return exact text when it contains blanks and tabs only, otherwise one blank
     */
    @NotNull
    private static String normalizeHorizontal(@NotNull final CharSequence text) {
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character != ' ' && character != '\t') {
                return " ";
            }
        }
        return text.toString();
    }

    /**
     * Rejects nodes that cannot directly contain inserted configuration lines.
     *
     * @param container candidate container
     * @throws IllegalArgumentException if the kind is unsupported
     */
    private static void requireContainer(@NotNull final SyntaxNode container) {
        final XiniKind kind = XiniKind.of(container.kind());
        if (kind != XiniKind.FILE && kind != XiniKind.ROOT_SECTION && kind != XiniKind.SECTION
                && (kind == null || !XiniKindSets.CONDITIONAL_BRANCHES.contains(kind.kind()))) {
            throw new IllegalArgumentException("unsupported insertion container " + container.kind().name());
        }
    }

    /**
     * Recognizes a file whose exact text is empty or one byte-order mark.
     *
     * @param tree parsed tree
     * @return whether no body character exists
     */
    private static boolean isEmptyOrMark(@NotNull final SyntaxTree tree) {
        if (tree.textLength() == 0) {
            return true;
        }
        if (tree.textLength() != 1) {
            return false;
        }
        final SyntaxToken first = tree.root().firstToken();
        return first != null && first.leadingTrivia().size() == 1
                && first.leadingTrivia().getFirst().kind().equals(XiniKind.BYTE_ORDER_MARK.kind());
    }
}
