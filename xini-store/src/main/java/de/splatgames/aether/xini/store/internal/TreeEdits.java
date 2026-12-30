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
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.model.value.StringLiterals;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.value.ComputedValueView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.value.ListValueView;
import de.splatgames.aether.xini.syntax.view.value.MapValueView;
import de.splatgames.aether.xini.syntax.view.value.PlainValueView;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import de.splatgames.aether.xini.syntax.view.value.ValueView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Records one conflict-checked batch of text edits over an immutable syntax tree.
 *
 * <p>Targets are restricted to entries and section headers. Malformed shapes that cannot be edited return
 * {@code false}; foreign trees, wrong target kinds, conflicting edits and use after a successful finish are caller
 * errors. Replacement and inserted text is never included in descriptions or exception messages. An empty replacement
 * preserves an XINI same-line comment as a comment-only line rather than allowing it to become the entry value.
 *
 * <h2>Lifecycle and thread safety</h2>
 * A batch is confined to one thread and is not thread-safe. A successful {@link #finish()} closes it for recording and
 * finishing. A cancelled or otherwise failed finish leaves it usable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EditedText
 */
@ApiStatus.Internal
public final class TreeEdits {

    /**
     * Maximum number of recorded changes in one batch.
     */
    public static final int MAX_CHANGES = 1_048_576;

    /**
     * Number of processed edits between cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Tree whose coordinates and cursor identity the batch accepts.
     */
    @NotNull
    private final SyntaxTree tree;

    /**
     * Full immutable source materialized once for terminal-character detection and finishing.
     */
    @NotNull
    private final String source;

    /**
     * Full source length cached so recording work never materializes tree text.
     */
    private final int textLength;

    /**
     * End before a trailing end-of-file character, computed from cached source once.
     */
    private final int logicalEnd;

    /**
     * Whether the first source character is a byte-order mark.
     */
    private final boolean hasLeadingByteOrderMark;

    /**
     * Non-empty source ranges keyed by their start.
     */
    @NotNull
    private final NavigableMap<Integer, RecordedRange> ranges = new TreeMap<>();

    /**
     * Insertions grouped by offset and retained in recording order.
     */
    @NotNull
    private final NavigableMap<Integer, List<RecordedInsertion>> insertions = new TreeMap<>();

    /**
     * Entries that already have a recorded value replacement.
     */
    @NotNull
    private final Set<SyntaxNode> replacedEntries = new LinkedHashSet<>();

    /**
     * Entry and header nodes with a recorded removal.
     */
    @NotNull
    private final Set<SyntaxNode> removedItems = new LinkedHashSet<>();

    /**
     * Total number of recorded changes.
     */
    private int size;

    /**
     * Monotone order assigned to recorded changes.
     */
    private int nextOrder;

    /**
     * Whether a finish completed successfully.
     */
    private boolean finished;

    /**
     * Starts an empty batch over one tree.
     *
     * @param tree immutable tree to edit
     */
    private TreeEdits(@NotNull final SyntaxTree tree) {
        this.tree = tree;
        this.source = tree.text();
        this.textLength = this.source.length();
        this.logicalEnd = logicalEnd(this.source);
        this.hasLeadingByteOrderMark = hasLeadingByteOrderMark(tree);
    }

    /**
     * Creates an empty batch over one syntax tree.
     *
     * @param tree immutable tree whose source coordinates edits use
     * @return a new unfinished batch
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static TreeEdits on(@NotNull final SyntaxTree tree) {
        return new TreeEdits(Objects.requireNonNull(tree, "tree"));
    }

    /**
     * Finds where a first root entry belongs behind a parsed header and the documentation of the file.
     *
     * @param tree parsed file tree
     * @return the end of the last line that documents the file when such a line follows the last directive; otherwise
     *         the header's complete end, the end of an initial byte-order mark, or zero
     * @throws NullPointerException if {@code tree} is {@code null}
     */
    @Contract(pure = true)
    public static int startOfBody(@NotNull final SyntaxTree tree) {
        Objects.requireNonNull(tree, "tree");
        final SyntaxNode header = tree.root().child(XiniKind.HEADER.kind());
        final SyntaxToken last = header == null ? null : header.lastToken();
        final SyntaxToken first = last == null ? tree.root().firstToken() : last.nextToken();
        if (first != null) {
            final int documented = endOfFileDocumentation(first);
            if (documented >= 0) {
                return documented;
            }
        }
        if (header != null) {
            return header.fullRange().end();
        }
        if (first != null && !first.leadingTrivia().isEmpty()) {
            final SyntaxTrivia trivia = first.leadingTrivia().getFirst();
            if (trivia.kind().equals(XiniKind.BYTE_ORDER_MARK.kind()) && trivia.range().start() == 0) {
                return trivia.range().end();
            }
        }
        return 0;
    }

    /**
     * Finds the end of the last line before a token that documents the file.
     *
     * @param token first token behind the header
     * @return the offset behind the line, or {@code -1} when no such line exists
     * @since 0.2.0
     */
    private static int endOfFileDocumentation(@NotNull final SyntaxToken token) {
        int result = -1;
        boolean open = false;
        for (final SyntaxTrivia piece : token.leadingTrivia()) {
            if (piece.kind().equals(XiniKind.INNER_DOC_LINE.kind())) {
                result = piece.range().end();
                open = true;
            } else if (open && piece.kind().equals(XiniKind.NEWLINE.kind())) {
                result = piece.range().end();
                open = false;
            }
        }
        return result;
    }

    /**
     * Replaces one entry value without supplying a style for an entry that has no delimiter.
     *
     * @param entry target {@code ENTRY} node of the owning tree
     * @param literal exact replacement literal
     * @return {@code true} when recorded or already equal; {@code false} for a malformed or delimiter-less shape
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the node is foreign or has another kind
     * @throws IllegalStateException if the batch is finished, full, conflicting, or already replaces the entry
     */
    public boolean replaceValue(@NotNull final SyntaxNode entry, @NotNull final String literal) {
        return this.replaceValueInternal(entry, literal, null);
    }

    /**
     * Replaces one entry value and can add a delimiter to an entry that has none.
     *
     * <p>At INI level the delimiter and the value follow the key. At XINI level they follow the type annotation, so
     * {@code k: int? ; c} becomes {@code k: int? = 5 ; c}. An XINI-level entry with neither delimiter nor type is
     * malformed and is refused.
     *
     * @param entry target {@code ENTRY} node of the owning tree
     * @param literal exact replacement literal
     * @param style style used only when the entry lacks a delimiter
     * @return {@code true} when recorded or already equal; {@code false} for a malformed XINI-level shape
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the node is foreign or has another kind
     * @throws IllegalStateException if the batch is finished, full, conflicting, or already replaces the entry
     */
    public boolean replaceValue(@NotNull final SyntaxNode entry, @NotNull final String literal,
                                @NotNull final LineStyle style) {
        Objects.requireNonNull(style, "style");
        return this.replaceValueInternal(entry, literal, style);
    }

    /**
     * Replaces a range confined to one entry or section-header line.
     *
     * <p>An insertion at the item's physical line start is ordered after whole-line insertions at the same source
     * offset; another insertion is ordered before them. Non-empty source ranges participate in ordinary overlap
     * checks.
     *
     * @param item target entry or section header of the owning tree
     * @param offset absolute UTF-16 source offset
     * @param length number of source units to replace
     * @param replacement exact replacement without a line terminator
     * @return {@code true} when recorded or already equal; {@code false} when the item does not own one complete line
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if the node is foreign or has another kind, the range leaves the item's line,
     *                                  the length is negative or the replacement contains CR or LF
     * @throws IllegalStateException if the batch is finished, full or conflicting
     */
    public boolean replaceInLine(@NotNull final SyntaxNode item, final int offset, final int length,
                                 @NotNull final String replacement) {
        this.requireRecording();
        this.requireNode(item, true);
        Objects.requireNonNull(replacement, "replacement");
        if (replacement.indexOf('\n') >= 0 || replacement.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("replacement contains a line terminator");
        }
        if (length < 0) {
            throw new IllegalArgumentException("length must not be negative: " + length);
        }
        final ItemExtent extent = ItemExtent.of(item);
        if (!extent.isLineItem()) {
            return false;
        }
        if (offset < extent.lineStart() || offset > extent.terminatorStart()
                || length > extent.terminatorStart() - offset) {
            throw new IllegalArgumentException("range " + offset + ".." + ((long) offset + length)
                    + " leaves item line " + extent.lineStart() + ".." + extent.terminatorStart());
        }
        if (length == 0) {
            if (replacement.isEmpty()) {
                return true;
            }
            final InsertionKind kind = offset == extent.lineStart()
                    ? InsertionKind.LEADING : InsertionKind.IN_LINE;
            this.recordDirectInsertion(offset, replacement, kind);
            return true;
        }
        this.recordRange(TextChange.of(offset, length, replacement), item, false);
        return true;
    }

    /**
     * Replaces the directly attached comment block of one entry or section header.
     *
     * <p>Each supplied string is a complete rendered comment line without a terminator. A new block is a leading
     * insertion at the item's line start; an existing block is replaced as one source range. A leading byte-order mark
     * is outside both forms. Documentation lines of the block are kept unchanged below the supplied lines.
     *
     * @param item target entry or section header of the owning tree
     * @param lines complete comment lines without terminators
     * @param lineEnding LF, CRLF or lone CR
     * @return {@code true} when recorded, already equal or both old and new blocks are empty; {@code false} when the
     *         item does not own one complete line
     * @throws NullPointerException if an argument or line is {@code null}
     * @throws IllegalArgumentException if a line contains CR or LF or the requested terminator is unsupported
     * @throws IllegalStateException if the batch is finished, full or conflicting
     */
    public boolean replaceComments(@NotNull final SyntaxNode item, @NotNull final List<String> lines,
                                   @NotNull final String lineEnding) {
        this.requireRecording();
        this.requireNode(item, true);
        final List<String> copied = copyLines(lines, lineEnding);
        final ItemExtent extent = ItemExtent.of(item);
        if (!extent.isLineItem()) {
            return false;
        }
        final StringBuilder replacement = new StringBuilder();
        for (final String line : copied) {
            replacement.append(line).append(lineEnding);
        }
        replacement.append(extent.documentation());
        final int start = extent.attachedStart();
        final int length = extent.lineStart() - start;
        if (length == 0 && replacement.isEmpty()) {
            return true;
        }
        final String rendered = replacement.toString();
        if (length == rendered.length() && this.source.regionMatches(start, rendered, 0, rendered.length())) {
            return true;
        }
        if (length == 0) {
            this.recordDirectInsertion(start, rendered, InsertionKind.LEADING);
        } else {
            this.recordRange(TextChange.of(start, length, rendered), item, false);
        }
        return true;
    }

    /**
     * Removes one complete entry or section-header line according to its comment mode.
     *
     * @param item target entry or section header of the owning tree
     * @param mode comments removed with the item
     * @return {@code true} when recorded; {@code false} when the malformed item does not own a line
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the node is foreign or has another kind
     * @throws IllegalStateException if the batch is finished, full or conflicting
     */
    public boolean remove(@NotNull final SyntaxNode item, @NotNull final CommentRemoval mode) {
        this.requireRecording();
        Objects.requireNonNull(mode, "mode");
        this.requireNode(item, true);
        if (this.replacedEntries.contains(item)) {
            throw replacementConflict(item);
        }
        final TextChange change = ItemExtent.of(item).removal(mode);
        if (change == null) {
            return false;
        }
        this.recordRange(change, item, true);
        this.removedItems.add(item);
        return true;
    }

    /**
     * Records whole lines directly after an entry or section-header line.
     *
     * @param item line item after which insertion occurs
     * @param lines line contents without terminators; an empty string is a blank line
     * @param lineEnding LF, CRLF or lone CR
     * @return {@code true} when recorded or {@code lines} is empty; {@code false} when the target does not own a line
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalArgumentException if the node is foreign, has another kind, a line contains a terminator, or the
     *                                  requested terminator is unsupported
     * @throws IllegalStateException if the batch is finished, full or conflicting
     */
    public boolean insertAfter(@NotNull final SyntaxNode item, @NotNull final List<String> lines,
                               @NotNull final String lineEnding) {
        this.requireRecording();
        this.requireNode(item, true);
        final List<String> copied = copyLines(lines, lineEnding);
        if (copied.isEmpty()) {
            return true;
        }
        final ItemExtent extent = ItemExtent.of(item);
        if (!extent.isLineItem()) {
            return false;
        }
        final int offset = extent.lineEnd() == this.textLength ? this.logicalEnd : extent.lineEnd();
        this.recordInsertion(offset, copied, lineEnding);
        return true;
    }

    /**
     * Records whole lines at one existing line start or at the text end.
     *
     * <p>Offset zero is refused when a leading byte-order mark occupies it, so inserted text never precedes that mark.
     * A requested source end is placed before a trailing end-of-file character.
     *
     * @param offset insertion offset in unchanged-source coordinates
     * @param lines line contents without terminators; an empty string is a blank line
     * @param lineEnding LF, CRLF or lone CR
     * @return {@code true} when recorded or {@code lines} is empty; {@code false} when {@code offset} is not a line
     *         start
     * @throws NullPointerException if a list, line or line ending is {@code null}
     * @throws IllegalArgumentException if the offset is outside the source, a line contains a terminator, or the
     *                                  requested terminator is unsupported
     * @throws IllegalStateException if the batch is finished, full or conflicting
     */
    public boolean insertAt(final int offset, @NotNull final List<String> lines,
                            @NotNull final String lineEnding) {
        this.requireRecording();
        if (offset < 0 || offset > this.textLength) {
            throw new IllegalArgumentException("offset is outside the source: " + offset);
        }
        final List<String> copied = copyLines(lines, lineEnding);
        if (copied.isEmpty()) {
            return true;
        }
        if (!this.isLineStart(offset)) {
            return false;
        }
        final int insertionOffset = offset == this.textLength ? this.logicalEnd : offset;
        this.recordInsertion(insertionOffset, copied, lineEnding);
        return true;
    }

    /**
     * Records whole lines at the logical text end, before a trailing end-of-file character.
     *
     * @param lines line contents without terminators; an empty string is a blank line
     * @param lineEnding LF, CRLF or lone CR
     * @return {@code true} when recorded or {@code lines} is empty
     * @throws NullPointerException if a list, line or line ending is {@code null}
     * @throws IllegalArgumentException if a line contains a terminator or the requested terminator is unsupported
     * @throws IllegalStateException if the batch is finished, full or conflicting
     */
    public boolean append(@NotNull final List<String> lines, @NotNull final String lineEnding) {
        this.requireRecording();
        final List<String> copied = copyLines(lines, lineEnding);
        if (copied.isEmpty()) {
            return true;
        }
        this.recordInsertion(this.logicalEnd, copied, lineEnding);
        return true;
    }

    /**
     * Reports whether no change has been recorded.
     *
     * @return {@code true} when {@link #size()} is zero
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.size == 0;
    }

    /**
     * Returns the number of recorded replacements, removals and insertion calls.
     *
     * @return a value from zero through {@link #MAX_CHANGES}
     */
    @Contract(pure = true)
    public int size() {
        return this.size;
    }

    /**
     * Applies the batch without a cancellation request.
     *
     * @return edited text and sorted source changes
     * @throws IllegalStateException if the batch already finished or a removed section header retains a body item
     */
    @NotNull
    @CheckReturnValue
    public EditedText finish() {
        return this.finish(Cancellation.NONE);
    }

    /**
     * Validates and applies the batch with bounded cancellation checks.
     *
     * <p>Changes are sorted stably. An in-line or value insertion precedes a whole-line insertion at the same start,
     * which precedes a leading insertion and then a non-empty range. Insertions in one category preserve recording
     * order. A failed or cancelled call leaves the batch unfinished and usable.
     *
     * @param cancellation cooperative cancellation token
     * @return edited text and sorted source changes
     * @throws NullPointerException if {@code cancellation} is {@code null}
     * @throws IllegalStateException if the batch already finished or a removed section header retains a body item
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    public EditedText finish(@NotNull final Cancellation cancellation) {
        this.requireRecording();
        Objects.requireNonNull(cancellation, "cancellation");
        this.checkRemovedHeaders(cancellation);
        final String source = this.source;
        final List<FinalChange> pending = new ArrayList<>(this.size);
        int processed = 0;
        for (final RecordedRange range : this.ranges.values()) {
            processed++;
            if (processed % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final InsertionKind kind = range.change().isInsertion() ? InsertionKind.IN_LINE : null;
            pending.add(new FinalChange(range.change(), range.order(), kind));
        }
        for (final Map.Entry<Integer, List<RecordedInsertion>> group : this.insertions.entrySet()) {
            final List<RecordedInsertion> sameOffset = group.getValue();
            for (int index = 0; index < sameOffset.size(); index++) {
                processed++;
                if (processed % CANCELLATION_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                final RecordedInsertion insertion = sameOffset.get(index);
                final boolean followsWholeLine = hasPriorWholeLineInsertion(sameOffset, index);
                final String replacement = insertion.kind() == InsertionKind.WHOLE_LINE
                        ? this.materializeInsertion(source, insertion, followsWholeLine) : insertion.replacement();
                pending.add(new FinalChange(TextChange.of(insertion.offset(), 0, replacement), insertion.order(),
                        insertion.kind()));
            }
        }
        pending.sort(Comparator.comparingInt((FinalChange item) -> item.change().offset())
                .thenComparingInt(TreeEdits::changePriority)
                .thenComparingInt(FinalChange::order));
        final List<FinalChange> seamSafe = preserveLineBoundaries(source, pending, cancellation);
        final List<TextChange> changes = new ArrayList<>(seamSafe.size());
        for (final FinalChange item : seamSafe) {
            changes.add(item.change());
        }
        final List<TextChange> immutable = List.copyOf(changes);
        final String edited = TextChanges.apply(source, immutable, cancellation);
        final EditedText result = new EditedText(source.length(), edited, immutable);
        this.finished = true;
        return result;
    }

    /**
     * Returns the recorded count and lifecycle state without any changed text.
     *
     * @return a bounded description safe for confidential edits
     */
    @NotNull
    @Override
    public String toString() {
        return "TreeEdits[changes=" + this.size + (this.finished ? ", finished]" : "]");
    }

    /**
     * Implements both value-replacement forms.
     *
     * @param entry target entry
     * @param literal exact replacement
     * @param style optional delimiter style
     * @return whether the shape was editable
     * @throws NullPointerException if {@code literal} is {@code null}
     */
    private boolean replaceValueInternal(@NotNull final SyntaxNode entry, @NotNull final String literal,
                                         @org.jetbrains.annotations.Nullable final LineStyle style) {
        this.requireRecording();
        Objects.requireNonNull(literal, "literal");
        this.requireNode(entry, false);
        if (this.replacedEntries.contains(entry)) {
            throw replacementConflict(entry);
        }
        if (this.removedItems.contains(entry)) {
            throw removalConflict(entry);
        }
        final EntryView view = new EntryView(entry);
        final ValueView value = view.value();
        if (value != null) {
            final SyntaxNode valueNode = value.syntax();
            if (valueNode.textEquals(literal)) {
                return true;
            }
            if (!isIntactValue(value)) {
                return false;
            }
            final SyntaxToken delimiter = view.delimiter();
            if (delimiter == null) {
                return false;
            }
            final int start = literal.isEmpty() ? delimiter.range().end() : valueNode.range().start();
            final ItemExtent extent = literal.isEmpty() ? ItemExtent.of(entry) : null;
            final boolean keepsComment = extent != null && extent.hasSameLineComment();
            final int end = keepsComment ? extent.commentStart() : valueNode.range().end();
            final String replacement = keepsComment
                    ? (extent.terminator().isEmpty() ? "\n" : extent.terminator()) : literal;
            final TextChange change = TextChange.of(start, end - start, replacement);
            this.recordReplacement(entry, change);
            return true;
        }
        final SyntaxToken delimiter = view.delimiter();
        if (delimiter != null) {
            if (literal.isEmpty()) {
                return true;
            }
            int offset = delimiter.range().end();
            for (final SyntaxTrivia piece : delimiter.trailingTrivia()) {
                if (!piece.kind().equals(XiniKind.WHITESPACE.kind())) {
                    break;
                }
                offset = piece.range().end();
            }
            final String replacement = offset > delimiter.range().end()
                    ? literal : whitespaceBefore(delimiter) + literal;
            this.recordReplacement(entry, TextChange.of(offset, 0, replacement));
            return true;
        }
        if (style == null || view.keyToken() == null && view.type() == null || !ItemExtent.of(entry).isLineItem()) {
            return false;
        }
        this.recordReplacement(entry, TextChange.of(entry.range().end(), 0, style.delimiterAndValue(literal)));
        return true;
    }

    /**
     * Orders insertion categories and then non-empty ranges at one offset.
     *
     * @param change materialized source change
     * @return stable category used after the source offset
     */
    private static int changePriority(@NotNull final FinalChange change) {
        if (!change.change().isInsertion()) {
            return 3;
        }
        return switch (Objects.requireNonNull(change.insertionKind(), "insertionKind")) {
            case IN_LINE -> 0;
            case WHOLE_LINE -> 1;
            case LEADING -> 2;
        };
    }

    /**
     * Preserves independently parsed CR and LF terminators that meet across recorded edit seams.
     *
     * <p>A source CR and a source or replacement LF are separate line terminators before surgery when a change lies
     * between them. A literal concatenation would reinterpret them as one CRLF and lose the intervening blank line.
     * The additional CR belongs to the replacement image, so every unchanged source character remains unchanged.
     *
     * @param source materialized unchanged source
     * @param changes sorted materialized changes
     * @param cancellation cooperative cancellation token
     * @return changes whose replacement images preserve every independent line terminator
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static List<FinalChange> preserveLineBoundaries(@NotNull final String source,
                                                             @NotNull final List<FinalChange> changes,
                                                             @NotNull final Cancellation cancellation) {
        final List<FinalChange> result = new ArrayList<>(changes.size());
        int copiedUntil = 0;
        char last = 0;
        boolean hasLast = false;
        for (int index = 0; index < changes.size(); index++) {
            if ((index + 1) % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final FinalChange item = changes.get(index);
            final TextChange change = item.change();
            if (copiedUntil < change.offset()) {
                if (hasLast && last == '\r' && source.charAt(copiedUntil) == '\n') {
                    appendCarriageReturn(result);
                }
                last = source.charAt(change.offset() - 1);
                hasLast = true;
            }
            String replacement = change.replacement();
            if (hasLast && last == '\r' && !replacement.isEmpty() && replacement.charAt(0) == '\n') {
                replacement = '\r' + replacement;
            }
            final FinalChange safe = replacement.equals(change.replacement()) ? item
                    : new FinalChange(TextChange.of(change.offset(), change.length(), replacement), item.order(),
                    item.insertionKind());
            result.add(safe);
            if (!replacement.isEmpty()) {
                last = replacement.charAt(replacement.length() - 1);
                hasLast = true;
            }
            copiedUntil = change.end();
        }
        if (copiedUntil < source.length() && hasLast && last == '\r' && source.charAt(copiedUntil) == '\n') {
            appendCarriageReturn(result);
        }
        return List.copyOf(result);
    }

    /**
     * Makes the preceding replacement own the extra terminator that separates two independent line endings.
     *
     * @param changes completed changes in output order
     */
    private static void appendCarriageReturn(@NotNull final List<FinalChange> changes) {
        final int previousIndex = changes.size() - 1;
        final FinalChange previous = changes.get(previousIndex);
        final TextChange change = previous.change();
        changes.set(previousIndex, new FinalChange(
                TextChange.of(change.offset(), change.length(), change.replacement() + '\r'), previous.order(),
                previous.insertionKind()));
    }

    /**
     * Records a range as the sole value replacement of one entry.
     *
     * @param entry replaced entry
     * @param change source change
     * @throws IllegalStateException if the entry already has a replacement
     */
    private void recordReplacement(@NotNull final SyntaxNode entry, @NotNull final TextChange change) {
        if (this.replacedEntries.contains(entry)) {
            throw replacementConflict(entry);
        }
        this.recordRange(change, entry, false);
        this.replacedEntries.add(entry);
    }

    /**
     * Creates the bounded failure for an edit of an entry already scheduled for removal.
     *
     * @param entry removed entry
     * @return conflict naming only the entry range
     */
    @NotNull
    private static IllegalStateException removalConflict(@NotNull final SyntaxNode entry) {
        return new IllegalStateException("entry at " + entry.range().start() + ".." + entry.range().end()
                + " already has a removal");
    }

    /**
     * Creates the bounded failure for a second replacement of one entry.
     *
     * @param entry already replaced entry
     * @return conflict naming only the entry range
     */
    @NotNull
    private static IllegalStateException replacementConflict(@NotNull final SyntaxNode entry) {
        return new IllegalStateException("entry at " + entry.range().start() + ".." + entry.range().end()
                + " already has a value replacement");
    }

    /**
     * Records one non-empty source range after symmetric conflict checks.
     *
     * @param change source range change
     * @param target target node
     * @param removal whether the change removes the target line
     * @throws IllegalStateException if the batch is full or the range conflicts with a recorded change
     */
    private void recordRange(@NotNull final TextChange change, @NotNull final SyntaxNode target,
                             final boolean removal) {
        this.requireCapacity();
        final Map.Entry<Integer, RecordedRange> floor = this.ranges.floorEntry(change.offset());
        if (floor != null && overlaps(floor.getValue().change(), change)) {
            throw conflict(change.offset(), change.end(), floor.getValue().change());
        }
        final Map.Entry<Integer, RecordedRange> ceiling = this.ranges.ceilingEntry(change.offset());
        if (ceiling != null && overlaps(ceiling.getValue().change(), change)) {
            throw conflict(change.offset(), change.end(), ceiling.getValue().change());
        }
        final Map.Entry<Integer, List<RecordedInsertion>> inside = this.insertions.higherEntry(change.offset());
        if (inside != null && inside.getKey() < change.end()) {
            throw new IllegalStateException("range " + change.offset() + ".." + change.end()
                    + " strictly contains insertion offset " + inside.getKey());
        }
        final int order = this.nextOrder++;
        this.ranges.put(change.offset(), new RecordedRange(change, target, removal, order));
        this.size++;
    }

    /**
     * Records one insertion after range-conflict checks.
     *
     * @param offset source offset
     * @param lines copied lines
     * @param lineEnding validated terminator
     * @throws IllegalStateException if the batch is full or the offset conflicts with a recorded range
     */
    private void recordInsertion(final int offset, @NotNull final List<String> lines,
                                 @NotNull final String lineEnding) {
        this.requireCapacity();
        final Map.Entry<Integer, RecordedRange> floor = this.ranges.lowerEntry(offset);
        if (floor != null && offset < floor.getValue().change().end()) {
            throw new IllegalStateException("insertion offset " + offset + " lies strictly inside range "
                    + floor.getValue().change().offset() + ".." + floor.getValue().change().end());
        }
        this.insertions.computeIfAbsent(offset, ignored -> new ArrayList<>())
                .add(new RecordedInsertion(offset, lines, lineEnding, null, InsertionKind.WHOLE_LINE,
                        this.nextOrder++));
        this.size++;
    }

    /**
     * Records an exact in-line or leading insertion after range-conflict checks.
     *
     * @param offset source offset
     * @param replacement exact non-empty replacement
     * @param kind in-line or leading category
     * @throws IllegalArgumentException if {@code kind} is {@link InsertionKind#WHOLE_LINE}
     * @throws IllegalStateException if the batch is full or the offset conflicts with a recorded range
     */
    private void recordDirectInsertion(final int offset, @NotNull final String replacement,
                                       @NotNull final InsertionKind kind) {
        if (kind == InsertionKind.WHOLE_LINE) {
            throw new IllegalArgumentException("a direct insertion cannot be a whole-line insertion");
        }
        this.requireCapacity();
        final Map.Entry<Integer, RecordedRange> floor = this.ranges.lowerEntry(offset);
        if (floor != null && offset < floor.getValue().change().end()) {
            throw new IllegalStateException("insertion offset " + offset + " lies strictly inside range "
                    + floor.getValue().change().offset() + ".." + floor.getValue().change().end());
        }
        this.insertions.computeIfAbsent(offset, ignored -> new ArrayList<>())
                .add(new RecordedInsertion(offset, null, null, replacement, kind, this.nextOrder++));
        this.size++;
    }

    /**
     * Reports whether an earlier insertion in one same-offset group is a whole-line insertion.
     *
     * @param group same-offset insertions in recording order
     * @param before exclusive index to inspect
     * @return whether materializing the insertion at {@code before} follows a whole-line insertion
     */
    private static boolean hasPriorWholeLineInsertion(@NotNull final List<RecordedInsertion> group,
                                                       final int before) {
        for (int index = 0; index < before; index++) {
            if (group.get(index).kind() == InsertionKind.WHOLE_LINE) {
                return true;
            }
        }
        return false;
    }

    /**
     * Materializes one insertion according to the unchanged file-ending policy and recorded removals.
     *
     * @param source unchanged text
     * @param insertion recorded insertion
     * @param followsInsertion whether another insertion at this offset precedes it
     * @return exact replacement text
     */
    @NotNull
    private String materializeInsertion(@NotNull final String source,
                                        @NotNull final RecordedInsertion insertion,
                                        final boolean followsInsertion) {
        final List<String> lines = Objects.requireNonNull(insertion.lines(), "insertion.lines");
        final String lineEnding = Objects.requireNonNull(insertion.lineEnding(), "insertion.lineEnding");
        final int end = logicalEnd(source);
        final boolean atEnd = insertion.offset() == end;
        final boolean emptyOrMark = end == 0 || (end == 1 && source.charAt(0) == '﻿');
        final boolean unterminated = atEnd && !emptyOrMark && !endsInTerminator(source, end);
        boolean removedUnterminatedLine = false;
        if (unterminated) {
            final Map.Entry<Integer, RecordedRange> last = this.ranges.lastEntry();
            removedUnterminatedLine = last != null && last.getValue().change().isDeletion()
                    && last.getValue().change().end() == end
                    && isLineStart(source, last.getValue().change().offset());
        }
        final StringBuilder result = new StringBuilder();
        if (unterminated && (!removedUnterminatedLine || followsInsertion)) {
            result.append(lineEnding);
        }
        for (int index = 0; index < lines.size(); index++) {
            if (index > 0) {
                result.append(lineEnding);
            }
            result.append(lines.get(index));
        }
        if (!unterminated) {
            result.append(lineEnding);
        }
        return result.toString();
    }

    /**
     * Checks that every removed section header also removes all body nodes.
     *
     * @param cancellation cooperative cancellation token
     * @throws IllegalStateException if a removed header leaves any non-header child node
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private void checkRemovedHeaders(@NotNull final Cancellation cancellation) {
        int visited = 0;
        for (final SyntaxNode item : this.removedItems) {
            visited++;
            if (visited % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            if (XiniKind.of(item.kind()) != XiniKind.SECTION_HEADER) {
                continue;
            }
            final SyntaxNode section = item.parent();
            if (section == null || XiniKind.of(section.kind()) != XiniKind.SECTION) {
                throw headerBodyFailure(item);
            }
            for (final SyntaxNode child : section.children()) {
                visited++;
                if (visited % CANCELLATION_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                if (child.equals(item)) {
                    continue;
                }
                if (XiniKind.of(child.kind()) != XiniKind.ENTRY || !this.removedItems.contains(child)) {
                    throw headerBodyFailure(item);
                }
            }
        }
    }

    /**
     * Creates a bounded removed-header failure.
     *
     * @param header removed header
     * @return lifecycle failure naming only its range
     */
    @NotNull
    private static IllegalStateException headerBodyFailure(@NotNull final SyntaxNode header) {
        return new IllegalStateException("section header removed while its body remains at "
                + header.range().start() + ".." + header.range().end());
    }

    /**
     * Ensures that recording or finishing remains legal.
     *
     * @throws IllegalStateException after a successful finish
     */
    private void requireRecording() {
        if (this.finished) {
            throw new IllegalStateException("the edit batch has finished");
        }
    }

    /**
     * Ensures that another change fits the batch limit.
     *
     * @throws IllegalStateException at {@link #MAX_CHANGES}
     */
    private void requireCapacity() {
        if (this.size >= MAX_CHANGES) {
            throw new IllegalStateException("the edit batch already holds " + MAX_CHANGES + " changes");
        }
    }

    /**
     * Validates target ownership and accepted kind.
     *
     * @param node candidate target
     * @param headerAllowed whether a section header is accepted
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws IllegalArgumentException for a foreign tree or unsupported kind
     */
    @SuppressWarnings("ReferenceEquality")
    private void requireNode(@NotNull final SyntaxNode node, final boolean headerAllowed) {
        Objects.requireNonNull(node, "node");
        if (node.tree() != this.tree) {
            throw new IllegalArgumentException("target node belongs to another syntax tree");
        }
        final XiniKind kind = XiniKind.of(node.kind());
        if (kind != XiniKind.ENTRY && !(headerAllowed && kind == XiniKind.SECTION_HEADER)) {
            throw new IllegalArgumentException("unsupported target kind " + node.kind().name() + " at "
                    + node.range().start() + ".." + node.range().end());
        }
    }

    /**
     * Checks whether an offset is a recognized line start without materializing whole-tree text.
     *
     * @param offset source offset
     * @return whether insertion at the offset is line-aligned or at text end
     */
    private boolean isLineStart(final int offset) {
        if (offset == this.textLength) {
            return true;
        }
        if (offset == 0) {
            return !this.hasLeadingByteOrderMark;
        }
        final SyntaxToken token = this.tree.root().tokenAtOffset(offset).preferRight();
        if (token == null || isInsideValue(token, offset)) {
            return false;
        }
        for (final SyntaxTrivia piece : token.leadingTrivia()) {
            if ((piece.kind().equals(XiniKind.NEWLINE.kind())
                    || piece.kind().equals(XiniKind.BYTE_ORDER_MARK.kind())) && piece.range().end() == offset) {
                return true;
            }
        }
        for (final SyntaxTrivia piece : token.trailingTrivia()) {
            if (piece.kind().equals(XiniKind.NEWLINE.kind()) && piece.range().end() == offset) {
                return true;
            }
        }
        final SyntaxToken previous = token.previousToken();
        if (previous != null) {
            for (final SyntaxTrivia piece : previous.trailingTrivia()) {
                if (piece.kind().equals(XiniKind.NEWLINE.kind()) && piece.range().end() == offset) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Tests whether a token boundary is strictly inside a replaceable value node.
     *
     * @param token token touching the candidate boundary
     * @param offset candidate boundary
     * @return whether inserting at the boundary would split a value
     */
    private static boolean isInsideValue(@NotNull final SyntaxToken token, final int offset) {
        for (SyntaxNode node = token.parent(); node != null; node = node.parent()) {
            if (isValueNode(node) && node.range().start() < offset && offset < node.range().end()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tests whether a node holds one complete XINI or INI value form.
     *
     * @param node candidate syntax node
     * @return whether the node's range is a value range
     */
    private static boolean isValueNode(@NotNull final SyntaxNode node) {
        final XiniKind kind = XiniKind.of(node.kind());
        return kind == XiniKind.PLAIN_VALUE || kind == XiniKind.STRING_VALUE || kind == XiniKind.LIST_VALUE
                || kind == XiniKind.MAP_VALUE || kind == XiniKind.COMPUTED_VALUE;
    }

    /**
     * Tests whether one parsed value is bounded to its own source range.
     *
     * @param value parsed value view
     * @return whether replacement cannot consume following lines through an unclosed form
     * @throws NullPointerException if {@code value} is {@code null}
     */
    public static boolean isIntactValue(@NotNull final ValueView value) {
        if (value.syntax().containsError()) {
            return false;
        }
        return switch (value) {
            case PlainValueView ignored -> true;
            case StringValueView string -> string.form() != null
                    && StringLiterals.isClosed(string.form(), string.rawText());
            case ListValueView list -> list.isClosed();
            case MapValueView map -> map.isClosed();
            case ComputedValueView computed -> computed.isClosed();
        };
    }

    /**
     * Reads whitespace directly in front of a delimiter.
     *
     * @param delimiter delimiter token
     * @return exact whitespace pieces, which contain no value text
     */
    @NotNull
    private static String whitespaceBefore(@NotNull final SyntaxToken delimiter) {
        final StringBuilder result = new StringBuilder();
        final SyntaxToken previous = delimiter.previousToken();
        if (previous != null) {
            appendWhitespace(result, previous.trailingTrivia());
        }
        appendWhitespace(result, delimiter.leadingTrivia());
        return result.toString();
    }

    /**
     * Appends whitespace trivia in source order.
     *
     * @param result destination
     * @param trivia source trivia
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
     * Copies and validates caller-controlled insertion lines.
     *
     * @param lines candidate line list
     * @param lineEnding requested terminator
     * @return immutable copied lines
     * @throws NullPointerException if the list, a line or terminator is {@code null}
     * @throws IllegalArgumentException if a line holds CR or LF, or the terminator is unsupported
     */
    @NotNull
    private static List<String> copyLines(@NotNull final List<String> lines,
                                          @NotNull final String lineEnding) {
        Objects.requireNonNull(lines, "lines");
        LineStyle.requireLineEnding(Objects.requireNonNull(lineEnding, "lineEnding"));
        final List<String> copied = new ArrayList<>(lines.size());
        for (int index = 0; index < lines.size(); index++) {
            final String line = Objects.requireNonNull(lines.get(index), "lines contains null at index " + index);
            if (line.indexOf('\n') >= 0 || line.indexOf('\r') >= 0) {
                throw new IllegalArgumentException("line " + index + " contains a line terminator");
            }
            copied.add(line);
        }
        return List.copyOf(copied);
    }

    /**
     * Tests whether two non-empty source ranges share a character.
     *
     * @param left first range
     * @param right second range
     * @return whether their half-open ranges overlap
     */
    private static boolean overlaps(@NotNull final TextChange left, @NotNull final TextChange right) {
        return left.offset() < right.end() && right.offset() < left.end();
    }

    /**
     * Builds a bounded conflict exception from offsets only.
     *
     * @param start new range start
     * @param end new range end
     * @param existing conflicting range
     * @return conflict exception
     */
    @NotNull
    private static IllegalStateException conflict(final int start, final int end,
                                                  @NotNull final TextChange existing) {
        return new IllegalStateException("range " + start + ".." + end + " overlaps range "
                + existing.offset() + ".." + existing.end());
    }

    /**
     * Tests whether the first token owns a byte-order mark at the source beginning.
     *
     * @param tree source tree
     * @return whether offset zero is occupied by a byte-order mark
     */
    private static boolean hasLeadingByteOrderMark(@NotNull final SyntaxTree tree) {
        final SyntaxToken first = tree.root().firstToken();
        if (first == null || first.leadingTrivia().isEmpty()) {
            return false;
        }
        final SyntaxTrivia leading = first.leadingTrivia().getFirst();
        return leading.kind().equals(XiniKind.BYTE_ORDER_MARK.kind()) && leading.range().start() == 0;
    }

    /**
     * Finds the logical end before a terminal end-of-file character in materialized source text.
     *
     * @param text source text
     * @return source length excluding one trailing end-of-file character
     */
    private static int logicalEnd(@NotNull final String text) {
        return !text.isEmpty() && text.charAt(text.length() - 1) == '\u001a' ? text.length() - 1 : text.length();
    }

    /**
     * Tests whether source text ends at an offset with a supported terminator.
     *
     * @param text source text
     * @param end exclusive source end
     * @return whether the unit before {@code end} is LF or CR
     */
    private static boolean endsInTerminator(@NotNull final String text, final int end) {
        final char last = text.charAt(end - 1);
        return last == '\n' || last == '\r';
    }

    /**
     * Tests a line start in materialized unchanged text.
     *
     * @param text unchanged text
     * @param offset candidate offset
     * @return whether the offset is zero, behind a leading mark, or behind a complete terminator
     */
    private static boolean isLineStart(@NotNull final String text, final int offset) {
        if (offset == 0 || (offset == 1 && !text.isEmpty() && text.charAt(0) == '﻿')) {
            return true;
        }
        if (offset <= 0 || offset > text.length()) {
            return false;
        }
        final char previous = text.charAt(offset - 1);
        if (previous == '\n') {
            return true;
        }
        return previous == '\r' && (offset == text.length() || text.charAt(offset) != '\n');
    }

    /**
     * Holds one non-empty range and its recording metadata.
     *
     * @param change recorded source change
     * @param target target syntax node
     * @param removal whether it removes the target line
     * @param order stable recording order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RecordedRange(@NotNull TextChange change, @NotNull SyntaxNode target,
                                 boolean removal, int order) {

        /**
         * Returns source metadata without rendering the retained tree node.
         *
         * @return bounded range description
         */
        @NotNull
        @Override
        public String toString() {
            return "RecordedRange[change=" + this.change + ", removal=" + this.removal
                    + ", order=" + this.order + ']';
        }
    }

    /**
     * Orders the three kinds of zero-width source changes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum InsertionKind {
        /**
         * A value or in-line insertion that belongs before a whole inserted line.
         */
        IN_LINE,
        /**
         * One or more complete source lines.
         */
        WHOLE_LINE,
        /**
         * Trivia that must stay directly in front of the original line.
         */
        LEADING
    }

    /**
     * Holds one deferred whole-line or exact insertion.
     *
     * @param offset source offset
     * @param lines immutable line contents for a whole-line insertion, otherwise {@code null}
     * @param lineEnding exact terminator for a whole-line insertion, otherwise {@code null}
     * @param replacement exact direct replacement for an in-line or leading insertion, otherwise {@code null}
     * @param kind insertion category
     * @param order stable recording order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RecordedInsertion(int offset, @Nullable List<String> lines,
                                     @Nullable String lineEnding, @Nullable String replacement,
                                     @NotNull InsertionKind kind, int order) {

        /**
         * Returns coordinates and lengths without rendering inserted text.
         *
         * @return bounded insertion description
         */
        @NotNull
        @Override
        public String toString() {
            final int lineCount = this.lines == null ? 0 : this.lines.size();
            final int replacementLength = this.replacement == null ? 0 : this.replacement.length();
            return "RecordedInsertion[offset=" + this.offset + ", kind=" + this.kind + ", lines=" + lineCount
                    + ", replacementLength=" + replacementLength + ", order=" + this.order + ']';
        }
    }

    /**
     * Pairs one materialized change with stable recording order.
     *
     * @param change materialized source change
     * @param order stable recording order
     * @param insertionKind insertion category, or {@code null} for a non-empty range
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FinalChange(@NotNull TextChange change, int order,
                               @Nullable InsertionKind insertionKind) {
    }
}
