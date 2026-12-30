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

import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Splits the source extent and attached trivia of one entry or section header.
 *
 * <p>Offsets use the owning tree's UTF-16 coordinates. A leading byte-order mark is never carried by a removable
 * extent. Instances retain only offsets, indentation, a terminator, the attached comment lines and the target kind;
 * value text is never retained.
 *
 * <p>A documentation comment at the data level belongs to its item alone: above another item it would document that
 * one, and above nothing it is an error. So the documentation lines of the attached block leave with the item whatever
 * happens to the other comments. Documentation of the file belongs to no item and ends an attached block.
 *
 * <p>The type is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CommentRemoval
 */
@ApiStatus.Internal
public final class ItemExtent {

    /**
     * Accepted target kind used only in a bounded description.
     */
    @NotNull
    private final XiniKind kind;

    /**
     * Whether the target occupies complete source lines.
     */
    private final boolean lineItem;

    /**
     * Start behind a leading byte-order mark.
     */
    private final int carriedStart;

    /**
     * Start of directly attached comment lines.
     */
    private final int attachedStart;

    /**
     * Start of the item's own line before indentation.
     */
    private final int lineStart;

    /**
     * Semantic target start.
     */
    private final int start;

    /**
     * Semantic target end.
     */
    private final int end;

    /**
     * Same-line comment start, or negative one.
     */
    private final int commentStart;

    /**
     * Same-line comment end, or negative one.
     */
    private final int commentEnd;

    /**
     * Terminator start, equal to line end when absent.
     */
    private final int terminatorStart;

    /**
     * Complete target end.
     */
    private final int lineEnd;

    /**
     * Number of directly preceding blank lines.
     */
    private final int blankLinesAbove;

    /**
     * Exact horizontal indentation.
     */
    @NotNull
    private final String indentation;

    /**
     * Exact line terminator, or the empty string.
     */
    @NotNull
    private final String terminator;

    /**
     * Start of the first documentation line of the attached block, or the item's line start without one.
     *
     * @since 0.2.0
     */
    private final int documentationStart;

    /**
     * Documentation lines of the attached block with their terminators, or the empty string.
     *
     * @since 0.2.0
     */
    @NotNull
    private final String documentation;

    /**
     * Other comment lines of the attached block from its first documentation line on, with their terminators.
     *
     * @since 0.2.0
     */
    @NotNull
    private final String plainComments;

    /**
     * Stores a completed split.
     *
     * @param kind accepted target kind
     * @param lineItem whether the target owns complete lines
     * @param carriedStart start behind a mark
     * @param attachedStart attached-comment start
     * @param lineStart own-line start
     * @param start semantic start
     * @param end semantic end
     * @param commentStart same-line comment start
     * @param commentEnd same-line comment end
     * @param terminatorStart line-terminator start
     * @param lineEnd complete end
     * @param blankLinesAbove directly preceding blank-line count
     * @param indentation exact horizontal indentation
     * @param terminator exact line terminator
     * @param documentationStart start of the first attached documentation line
     * @param documentation attached documentation lines
     * @param plainComments other attached lines behind that start
     */
    private ItemExtent(@NotNull final XiniKind kind, final boolean lineItem, final int carriedStart,
                       final int attachedStart, final int lineStart, final int start, final int end,
                       final int commentStart, final int commentEnd, final int terminatorStart, final int lineEnd,
                       final int blankLinesAbove, @NotNull final String indentation,
                       @NotNull final String terminator, final int documentationStart,
                       @NotNull final String documentation, @NotNull final String plainComments) {
        this.kind = kind;
        this.lineItem = lineItem;
        this.carriedStart = carriedStart;
        this.attachedStart = attachedStart;
        this.lineStart = lineStart;
        this.start = start;
        this.end = end;
        this.commentStart = commentStart;
        this.commentEnd = commentEnd;
        this.terminatorStart = terminatorStart;
        this.lineEnd = lineEnd;
        this.blankLinesAbove = blankLinesAbove;
        this.indentation = indentation;
        this.terminator = terminator;
        this.documentationStart = documentationStart;
        this.documentation = documentation;
        this.plainComments = plainComments;
    }

    /**
     * Splits one entry or section header into item and trivia extents.
     *
     * <p>The operation is linear in trivia attached to the first and last token and inspects the following token only
     * to
     * recognize an unterminated final line.
     *
     * @param item entry or section-header node
     * @return a new immutable extent, including a non-line result for malformed shape
     * @throws NullPointerException if {@code item} is {@code null}
     * @throws IllegalArgumentException if the node has another or foreign kind
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ItemExtent of(@NotNull final SyntaxNode item) {
        Objects.requireNonNull(item, "item");
        final XiniKind kind = XiniKind.of(item.kind());
        if (kind != XiniKind.ENTRY && kind != XiniKind.SECTION_HEADER) {
            final TextRange range = item.range();
            throw new IllegalArgumentException("expected ENTRY or SECTION_HEADER, got " + item.kind().name()
                    + " at " + range.start() + ".." + range.end());
        }
        final TextRange fullRange = item.fullRange();
        final TextRange range = item.range();
        final SyntaxToken first = item.firstToken();
        final SyntaxToken last = item.lastToken();
        if (first == null || last == null) {
            final int offset = fullRange.start();
            return new ItemExtent(kind, false, offset, offset, offset, offset, offset,
                    -1, -1, offset, offset, 0, "", "", offset, "", "");
        }

        final Leading leading = splitLeading(first, fullRange.start());
        final Trailing trailing = splitTrailing(last, fullRange.end());
        final boolean beginsLine = beginsLine(first, leading, fullRange.start());
        final boolean endsLine = !trailing.terminator().isEmpty() || endsAtFile(last);
        final boolean lineItem = leading.indentationOnly() && beginsLine && endsLine;
        return new ItemExtent(kind, lineItem, leading.carriedStart(), leading.attachedStart(), leading.lineStart(),
                range.start(), range.end(), trailing.commentStart(), trailing.commentEnd(),
                trailing.terminatorStart(), fullRange.end(), leading.blankLinesAbove(),
                leading.indentation(), trailing.terminator(), leading.documentationStart(),
                leading.documentation(), leading.plainComments());
    }

    /**
     * Reports whether the item owns complete source lines and can be removed or followed by inserted lines.
     *
     * @return {@code true} when both line boundaries are structurally intact
     */
    @Contract(pure = true)
    public boolean isLineItem() {
        return this.lineItem;
    }

    /**
     * Returns the complete carried-trivia start behind any byte-order mark.
     *
     * @return non-negative source offset
     */
    @Contract(pure = true)
    public int carriedStart() {
        return this.carriedStart;
    }

    /**
     * Returns the first directly attached comment-line start.
     *
     * @return comment-block start, or {@link #lineStart()} without an attached block
     */
    @Contract(pure = true)
    public int attachedStart() {
        return this.attachedStart;
    }

    /**
     * Returns the item's line start before indentation.
     *
     * @return source offset after the preceding line terminator
     */
    @Contract(pure = true)
    public int lineStart() {
        return this.lineStart;
    }

    /**
     * Returns the semantic item start after indentation and leading trivia.
     *
     * @return {@code item.range().start()}
     */
    @Contract(pure = true)
    public int start() {
        return this.start;
    }

    /**
     * Returns the semantic item end before trailing trivia.
     *
     * @return {@code item.range().end()}
     */
    @Contract(pure = true)
    public int end() {
        return this.end;
    }

    /**
     * Returns the start of a same-line XINI comment.
     *
     * @return comment start, or {@code -1} when none exists
     */
    @Contract(pure = true)
    public int commentStart() {
        return this.commentStart;
    }

    /**
     * Returns the exclusive end of a same-line XINI comment.
     *
     * @return comment end, or {@code -1} when none exists
     */
    @Contract(pure = true)
    public int commentEnd() {
        return this.commentEnd;
    }

    /**
     * Returns the line-terminator start.
     *
     * @return terminator start, or {@link #lineEnd()} on an unterminated line
     */
    @Contract(pure = true)
    public int terminatorStart() {
        return this.terminatorStart;
    }

    /**
     * Returns the complete item end behind its line terminator when present.
     *
     * @return {@code item.fullRange().end()}
     */
    @Contract(pure = true)
    public int lineEnd() {
        return this.lineEnd;
    }

    /**
     * Reports whether the item ends in LF, CRLF or lone CR.
     *
     * @return {@code true} when {@link #terminator()} is non-empty
     */
    @Contract(pure = true)
    public boolean hasTerminator() {
        return !this.terminator.isEmpty();
    }

    /**
     * Reports whether one or more comment lines are attached directly above the item.
     *
     * @return {@code true} when {@link #attachedStart()} precedes {@link #lineStart()}
     */
    @Contract(pure = true)
    public boolean hasAttachedComments() {
        return this.attachedStart < this.lineStart;
    }

    /**
     * Returns the documentation lines of the attached block, each with its indentation and its terminator.
     *
     * <p>The text may repeat the value of a secret item, so it goes back into the file and nowhere else.
     *
     * @return exact lines in source order, or the empty string
     * @since 0.2.0
     */
    @NotNull
    @Contract(pure = true)
    public String documentation() {
        return this.documentation;
    }

    /**
     * Reports whether trailing trivia contains a same-line comment.
     *
     * @return {@code true} when comment offsets are present
     */
    @Contract(pure = true)
    public boolean hasSameLineComment() {
        return this.commentStart >= 0;
    }

    /**
     * Returns directly preceding blank lines before any attached comment block.
     *
     * @return non-negative blank-line count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int blankLinesAbove() {
        return this.blankLinesAbove;
    }

    /**
     * Returns exact blanks and tabs before the item's first token.
     *
     * @return indentation, or the malformed line tail when {@link #isLineItem()} is false
     */
    @NotNull
    @Contract(pure = true)
    public String indentation() {
        return this.indentation;
    }

    /**
     * Returns the exact line terminator.
     *
     * @return {@code ""}, {@code "\n"}, {@code "\r\n"}, or {@code "\r"}
     */
    @NotNull
    @Contract(pure = true)
    public String terminator() {
        return this.terminator;
    }

    /**
     * Creates the deletion selected by a comment-retention mode.
     *
     * <p>Attached documentation lines leave in every mode. The other comment lines between them and the item are the
     * replacement text of a mode that keeps comments.
     *
     * @param mode retention mode
     * @return source change, or {@code null} when the malformed item does not own a complete line
     * @throws NullPointerException if {@code mode} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public TextChange removal(@NotNull final CommentRemoval mode) {
        Objects.requireNonNull(mode, "mode");
        if (!this.lineItem) {
            return null;
        }
        final int removalStart;
        final int removalEnd;
        String kept = this.plainComments;
        switch (mode) {
            case ATTACHED -> {
                removalStart = this.attachedStart;
                removalEnd = this.lineEnd;
                kept = "";
            }
            case SAME_LINE -> {
                removalStart = this.documentationStart;
                removalEnd = this.lineEnd;
            }
            case NONE -> {
                removalEnd = this.hasSameLineComment() ? this.commentStart : this.lineEnd;
                if (this.hasSameLineComment() && this.documentation.isEmpty()) {
                    removalStart = this.start;
                } else {
                    removalStart = this.documentationStart;
                    kept = this.hasSameLineComment() ? kept + this.indentation : kept;
                }
            }
            default -> throw new AssertionError(mode);
        }
        if (removalStart == removalEnd) {
            return null;
        }
        return TextChange.of(removalStart, removalEnd - removalStart, kept);
    }

    /**
     * Returns the target kind and source offsets without retained trivia text.
     *
     * @return a bounded source-text-free description
     */
    @NotNull
    @Override
    public String toString() {
        return "ItemExtent[kind=" + this.kind + ", carried=" + this.carriedStart + ", attached="
                + this.attachedStart + ", line=" + this.lineStart + ".." + this.lineEnd + ", item="
                + this.start + ".." + this.end + ", comment=" + this.commentStart + ".." + this.commentEnd + ']';
    }

    /**
     * Splits complete leading-trivia lines from the final indentation tail.
     *
     * @param first first item token
     * @param fullStart complete item start
     * @return completed leading split
     */
    @NotNull
    private static Leading splitLeading(@NotNull final SyntaxToken first, final int fullStart) {
        final List<SyntaxTrivia> trivia = first.leadingTrivia();
        int index = 0;
        int carriedStart = fullStart;
        if (!trivia.isEmpty() && isKind(trivia.getFirst(), XiniKind.BYTE_ORDER_MARK)) {
            carriedStart = trivia.getFirst().range().end();
            index = 1;
        }
        final List<TriviaLine> lines = new ArrayList<>();
        int lineStart = carriedStart;
        boolean blank = true;
        boolean comment = false;
        boolean barrier = false;
        boolean documentation = false;
        final StringBuilder text = new StringBuilder();
        for (; index < trivia.size(); index++) {
            final SyntaxTrivia piece = trivia.get(index);
            text.append(piece.text());
            if (isKind(piece, XiniKind.NEWLINE)) {
                final LineKind lineKind = barrier ? LineKind.BARRIER : comment ? LineKind.COMMENT
                        : blank ? LineKind.BLANK : LineKind.BARRIER;
                lines.add(new TriviaLine(lineStart, piece.range().end(), lineKind,
                        documentation, text.toString()));
                lineStart = piece.range().end();
                blank = true;
                comment = false;
                barrier = false;
                documentation = false;
                text.setLength(0);
            } else if (isKind(piece, XiniKind.WHITESPACE)) {
                // Horizontal blanks preserve the current line category.
            } else if (isComment(piece)) {
                blank = false;
                comment = true;
                documentation |= isKind(piece, XiniKind.DOC_LINE);
            } else {
                blank = false;
                barrier = true;
            }
        }
        final StringBuilder indentation = new StringBuilder();
        boolean indentationOnly = true;
        for (final SyntaxTrivia piece : trivia) {
            if (piece.range().start() >= lineStart) {
                indentation.append(piece.text());
                if (!isKind(piece, XiniKind.WHITESPACE)) {
                    indentationOnly = false;
                }
            }
        }
        int attachedStart = lineStart;
        int documentationStart = lineStart;
        int lineIndex = lines.size() - 1;
        while (lineIndex >= 0 && lines.get(lineIndex).kind() == LineKind.COMMENT) {
            attachedStart = lines.get(lineIndex).start();
            documentationStart = lines.get(lineIndex).documentation() ? attachedStart : documentationStart;
            lineIndex--;
        }
        final StringBuilder documented = new StringBuilder();
        final StringBuilder plain = new StringBuilder();
        for (final TriviaLine line : lines.subList(lineIndex + 1, lines.size())) {
            if (line.start() >= documentationStart) {
                (line.documentation() ? documented : plain).append(line.text());
            }
        }
        int blankLinesAbove = 0;
        while (lineIndex >= 0 && lines.get(lineIndex).kind() == LineKind.BLANK) {
            blankLinesAbove++;
            lineIndex--;
        }
        return new Leading(carriedStart, attachedStart, lineStart, blankLinesAbove,
                indentation.toString(), indentationOnly, !lines.isEmpty(), documentationStart,
                documented.toString(), plain.toString());
    }

    /**
     * Splits a same-line comment and final terminator from trailing trivia.
     *
     * @param last last item token
     * @param fullEnd complete item end
     * @return completed trailing split
     */
    @NotNull
    private static Trailing splitTrailing(@NotNull final SyntaxToken last, final int fullEnd) {
        int commentStart = -1;
        int commentEnd = -1;
        int terminatorStart = fullEnd;
        String terminator = "";
        for (final SyntaxTrivia piece : last.trailingTrivia()) {
            if (isComment(piece)) {
                if (commentStart < 0) {
                    commentStart = piece.range().start();
                }
                commentEnd = piece.range().end();
            } else if (isKind(piece, XiniKind.NEWLINE)) {
                terminatorStart = piece.range().start();
                terminator = piece.text();
            }
        }
        return new Trailing(commentStart, commentEnd, terminatorStart, terminator);
    }

    /**
     * Determines whether leading structure places the first token at a line start.
     *
     * @param first first item token
     * @param leading completed leading split
     * @param fullStart complete item start
     * @return whether the own line has a left boundary
     */
    private static boolean beginsLine(@NotNull final SyntaxToken first, @NotNull final Leading leading,
                                      final int fullStart) {
        if (leading.lineStart() == 0 || leading.hasCompleteLine()
                || (fullStart == 0 && leading.lineStart() == leading.carriedStart())) {
            return true;
        }
        final SyntaxToken previous = first.previousToken();
        if (previous == null) {
            return false;
        }
        final List<SyntaxTrivia> trailing = previous.trailingTrivia();
        return !trailing.isEmpty() && isKind(trailing.getLast(), XiniKind.NEWLINE);
    }

    /**
     * Determines whether an unterminated item is followed only by an optional EOF character and EOF token.
     *
     * @param last last item token
     * @return whether no significant text follows on the line
     */
    private static boolean endsAtFile(@NotNull final SyntaxToken last) {
        final SyntaxToken next = last.nextToken();
        if (next == null) {
            return true;
        }
        if (XiniKind.of(next.kind()) != XiniKind.EOF) {
            return false;
        }
        for (final SyntaxTrivia piece : next.leadingTrivia()) {
            if (!isKind(piece, XiniKind.EOF_CHARACTER)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Tests a trivia piece against one XINI kind.
     *
     * @param piece trivia piece
     * @param kind expected kind
     * @return whether the registered kinds are equal
     */
    private static boolean isKind(@NotNull final SyntaxTrivia piece, @NotNull final XiniKind kind) {
        return piece.kind().equals(kind.kind());
    }

    /**
     * Tests whether a trivia piece is a comment that can belong to an item, so documentation of the file is none.
     *
     * @param piece trivia piece
     * @return whether the piece is a comment of an item
     */
    private static boolean isComment(@NotNull final SyntaxTrivia piece) {
        return XiniKindSets.COMMENTS.registry().equals(piece.kind().registry())
                && XiniKindSets.COMMENTS.contains(piece.kind()) && !isKind(piece, XiniKind.INNER_DOC_LINE);
    }

    /**
     * Names one complete leading-trivia line.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum LineKind {
        /**
         * A line containing only horizontal whitespace.
         */
        BLANK,
        /**
         * A line containing comments and optional horizontal whitespace.
         */
        COMMENT,
        /**
         * A line containing another trivia category.
         */
        BARRIER
    }

    /**
     * Retains the source start and classification of one complete leading line.
     *
     * @param start inclusive line start
     * @param end exclusive line end
     * @param kind line classification
     * @param documentation whether the line documents the item below it
     * @param text exact line with its terminator
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TriviaLine(int start, int end, @NotNull LineKind kind, boolean documentation,
                              @NotNull String text) {
    }

    /**
     * Carries the result of a leading-trivia split.
     *
     * @param carriedStart start behind a byte-order mark
     * @param attachedStart attached-comment start
     * @param lineStart own-line start
     * @param blankLinesAbove directly preceding blank-line count
     * @param indentation exact final trivia tail
     * @param indentationOnly whether that tail contains only horizontal whitespace
     * @param hasCompleteLine whether leading trivia contains a line terminator
     * @param documentationStart start of the first attached documentation line
     * @param documentation attached documentation lines
     * @param plainComments other attached lines behind that start
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Leading(int carriedStart, int attachedStart, int lineStart, int blankLinesAbove,
                           @NotNull String indentation, boolean indentationOnly, boolean hasCompleteLine,
                           int documentationStart, @NotNull String documentation, @NotNull String plainComments) {
    }

    /**
     * Carries the result of a trailing-trivia split.
     *
     * @param commentStart same-line comment start
     * @param commentEnd same-line comment end
     * @param terminatorStart terminator start or complete end
     * @param terminator exact terminator or empty text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Trailing(int commentStart, int commentEnd, int terminatorStart,
                            @NotNull String terminator) {
    }
}
