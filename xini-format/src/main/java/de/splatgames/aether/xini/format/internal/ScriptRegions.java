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

package de.splatgames.aether.xini.format.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Indexes structured script bodies, source line breaks and jointness-sensitive symbol shapes for one layout pass.
 *
 * <p>Construction walks the tree and the disjoint structured forms iteratively. Queries use sorted primitive arrays
 * and do not rescan syntax subtrees, keeping deeply nested script formatting bounded. Instances are immutable,
 * request-local and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
final class ScriptRegions {

    /**
     * Number of proportional construction steps between cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Sorted full starts of structured body nodes.
     */
    @NotNull
    private final int[] bodyStarts;

    /**
     * Greatest full body end at or before each matching {@link #bodyStarts} index.
     *
     * <p>The prefix maximum retains containment queries for nested forms after one nested body has ended.
     */
    @NotNull
    private final int[] bodyEnds;

    /**
     * Sorted full starts of the forms that own structured bodies.
     */
    @NotNull
    private final int[] ownerStarts;

    /**
     * Sorted full starts of bodies whose spaced symbol shape must remain verbatim.
     */
    @NotNull
    private final int[] symbolStarts;

    /**
     * Greatest full symbol-body end at or before each matching {@link #symbolStarts} index.
     */
    @NotNull
    private final int[] symbolEnds;

    /**
     * Sorted full starts of forms that own a symbol-shaped body.
     */
    @NotNull
    private final int[] symbolOwnerStarts;

    /**
     * Sorted full starts of interpolation nodes.
     */
    @NotNull
    private final int[] interpolationStarts;

    /**
     * Greatest full interpolation end at or before each matching {@link #interpolationStarts} index.
     *
     * <p>The prefix maximum makes containment independent of which nested interpolation starts last.
     */
    @NotNull
    private final int[] interpolationEnds;

    /**
     * Sorted full starts of interpolation nodes within text-block templates.
     */
    @NotNull
    private final int[] textBlockInterpolationStarts;

    /**
     * Greatest full text-block interpolation end at or before each matching start index.
     */
    @NotNull
    private final int[] textBlockInterpolationEnds;

    /**
     * Sorted full starts of every token in the parsed file.
     */
    @NotNull
    private final int[] tokenStarts;

    /**
     * Sorted token starts whose adjacent trivia includes the opening fragment of a split block comment.
     *
     * <p>The framework splits a multi-line block comment at its first line terminator. Formatting an enclosing form
     * verbatim retains the comment bytes and prevents the detached closing fragment from gaining indentation.
     */
    @NotNull
    private final int[] splitBlockCommentStarts;

    /**
     * Prefix count of source gaps containing a newline before each indexed token.
     */
    @NotNull
    private final int[] breaksBefore;

    /**
     * Stores completed primitive indexes.
     *
     * @param bodyStarts structured-body starts
     * @param bodyEnds prefix maximum structured-body ends
     * @param ownerStarts structured-form starts
     * @param symbolStarts symbol-shaped-body starts
     * @param symbolEnds prefix maximum symbol-shaped-body ends
     * @param symbolOwnerStarts symbol-shaped-form starts
     * @param interpolationStarts interpolation starts
     * @param interpolationEnds prefix maximum interpolation ends
     * @param textBlockInterpolationStarts text-block interpolation starts
     * @param textBlockInterpolationEnds prefix maximum text-block interpolation ends
     * @param tokenStarts parsed-file token starts
     * @param splitBlockCommentStarts starts beside split block comments
     * @param breaksBefore line-break prefix counts
     * @throws NullPointerException if an argument is {@code null}
     */
    private ScriptRegions(@NotNull final int[] bodyStarts, @NotNull final int[] bodyEnds,
                          @NotNull final int[] ownerStarts, @NotNull final int[] symbolStarts,
                          @NotNull final int[] symbolEnds, @NotNull final int[] symbolOwnerStarts,
                          @NotNull final int[] interpolationStarts, @NotNull final int[] interpolationEnds,
                          @NotNull final int[] textBlockInterpolationStarts,
                          @NotNull final int[] textBlockInterpolationEnds, @NotNull final int[] tokenStarts,
                          @NotNull final int[] splitBlockCommentStarts, @NotNull final int[] breaksBefore) {
        this.bodyStarts = Objects.requireNonNull(bodyStarts, "bodyStarts");
        this.bodyEnds = Objects.requireNonNull(bodyEnds, "bodyEnds");
        this.ownerStarts = Objects.requireNonNull(ownerStarts, "ownerStarts");
        this.symbolStarts = Objects.requireNonNull(symbolStarts, "symbolStarts");
        this.symbolEnds = Objects.requireNonNull(symbolEnds, "symbolEnds");
        this.symbolOwnerStarts = Objects.requireNonNull(symbolOwnerStarts, "symbolOwnerStarts");
        this.interpolationStarts = Objects.requireNonNull(interpolationStarts, "interpolationStarts");
        this.interpolationEnds = Objects.requireNonNull(interpolationEnds, "interpolationEnds");
        this.textBlockInterpolationStarts = Objects.requireNonNull(textBlockInterpolationStarts,
                "textBlockInterpolationStarts");
        this.textBlockInterpolationEnds = Objects.requireNonNull(textBlockInterpolationEnds,
                "textBlockInterpolationEnds");
        this.tokenStarts = Objects.requireNonNull(tokenStarts, "tokenStarts");
        this.splitBlockCommentStarts = Objects.requireNonNull(splitBlockCommentStarts, "splitBlockCommentStarts");
        this.breaksBefore = Objects.requireNonNull(breaksBefore, "breaksBefore");
    }

    /**
     * Builds all script layout indexes from one syntax root.
     *
     * <p>A form is structured only when its direct {@code SCRIPT_BODY} has a node child. Cancellation is checked before
     * traversal and at least once per 1,024 visited nodes, tokens or trivia pieces.
     *
     * @param root syntax-tree root
     * @param cancellation token checked during every proportional walk
     * @return a new immutable request-local index
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    static ScriptRegions of(@NotNull final SyntaxNode root, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();

        final ArrayList<Body> bodies = new ArrayList<>();
        final ArrayList<Integer> interpolationStarts = new ArrayList<>();
        final ArrayList<Integer> interpolationEnds = new ArrayList<>();
        final ArrayList<Integer> textBlockInterpolationStarts = new ArrayList<>();
        final ArrayList<Integer> textBlockInterpolationEnds = new ArrayList<>();
        int steps = 0;
        for (final SyntaxNode node : root.descendants()) {
            steps = poll(cancellation, steps);
            final XiniKind kind = XiniKind.of(node.kind());
            if (isScriptForm(kind)) {
                final SyntaxNode body = node.child(XiniKind.SCRIPT_BODY.kind());
                if (body != null && body.firstChild() != null) {
                    bodies.add(new Body(node, body));
                }
            }
            if (kind == XiniKind.INTERPOLATION) {
                interpolationStarts.add(node.fullRange().start());
                interpolationEnds.add(node.fullRange().end());
                if (isInTextBlock(node)) {
                    textBlockInterpolationStarts.add(node.fullRange().start());
                    textBlockInterpolationEnds.add(node.fullRange().end());
                }
            }
        }

        final int[] bodyStarts = new int[bodies.size()];
        final int[] bodyEnds = new int[bodies.size()];
        final int[] ownerStarts = new int[bodies.size()];
        final ArrayList<Integer> symbolStarts = new ArrayList<>();
        final ArrayList<Integer> symbolEnds = new ArrayList<>();
        final ArrayList<Integer> symbolOwnerStarts = new ArrayList<>();
        for (int index = 0; index < bodies.size(); index++) {
            steps = poll(cancellation, steps);
            final Body candidate = bodies.get(index);
            bodyStarts[index] = candidate.body().fullRange().start();
            bodyEnds[index] = candidate.body().fullRange().end();
            ownerStarts[index] = candidate.owner().fullRange().start();
            if (isSpacedSymbolBody(candidate.body(), cancellation)) {
                symbolStarts.add(bodyStarts[index]);
                symbolEnds.add(bodyEnds[index]);
                symbolOwnerStarts.add(ownerStarts[index]);
            }
        }

        final ArrayList<SyntaxToken> tokens = new ArrayList<>();
        final ArrayList<Integer> splitBlockCommentStarts = new ArrayList<>();
        for (final SyntaxToken token : root.descendantTokens()) {
            steps = poll(cancellation, steps);
            tokens.add(token);
            if (hasSplitBlockComment(token.trailingTrivia()) || hasSplitBlockComment(token.leadingTrivia())) {
                splitBlockCommentStarts.add(token.fullRange().start());
            }
        }
        final int[] tokenStarts = new int[tokens.size()];
        final int[] breaksBefore = new int[tokens.size()];
        SyntaxToken previous = null;
        int breakCount = 0;
        for (int index = 0; index < tokens.size(); index++) {
            steps = poll(cancellation, steps);
            final SyntaxToken token = tokens.get(index);
            tokenStarts[index] = token.fullRange().start();
            if (previous != null && gapHasBreak(previous, token, cancellation)) {
                breakCount++;
            }
            breaksBefore[index] = breakCount;
            previous = token;
        }
        cancellation.checkCancelled();
        return new ScriptRegions(bodyStarts, maximumEnds(bodyEnds, cancellation), ownerStarts,
                toArray(symbolStarts, cancellation), maximumEnds(toArray(symbolEnds, cancellation), cancellation),
                toArray(symbolOwnerStarts, cancellation), toArray(interpolationStarts, cancellation),
                maximumEnds(toArray(interpolationEnds, cancellation), cancellation),
                toArray(textBlockInterpolationStarts, cancellation),
                maximumEnds(toArray(textBlockInterpolationEnds, cancellation), cancellation), tokenStarts,
                toArray(splitBlockCommentStarts, cancellation), breaksBefore);
    }

    /**
     * Reports whether a node is a structured form, its body or a descendant of that body.
     *
     * @param node node to classify
     * @return {@code true} when script-specific layout owns the node
     * @throws NullPointerException if {@code node} is {@code null}
     */
    boolean isScriptNode(@NotNull final SyntaxNode node) {
        Objects.requireNonNull(node, "node");
        final XiniKind kind = XiniKind.of(node.kind());
        final int start = node.fullRange().start();
        if (isScriptForm(kind) && Arrays.binarySearch(this.ownerStarts, start) >= 0) {
            return true;
        }
        return containingRange(this.bodyStarts, this.bodyEnds, start, node.fullRange().end()) >= 0;
    }

    /**
     * Reports whether a node contains a source gap marked by newline trivia.
     *
     * <p>Line terminators inside token text, including text blocks and block comments, are deliberately ignored.
     *
     * @param node indexed script node to inspect
     * @return {@code true} when at least one gap between its first and last tokens has a source newline
     * @throws NullPointerException if {@code node} is {@code null}
     */
    boolean hasBreakInside(@NotNull final SyntaxNode node) {
        Objects.requireNonNull(node, "node");
        final IndexRange indexes = this.tokenIndexes(node.fullRange().start(), node.fullRange().end());
        return indexes != null && indexes.last() > indexes.first()
                && this.breaksBefore[indexes.last()] - this.breaksBefore[indexes.first()] > 0;
    }

    /**
     * Reports whether a node lies within an interpolation.
     *
     * @param node candidate script node
     * @return {@code true} when {@code node} lies in an interpolation range
     * @throws NullPointerException if {@code node} is {@code null}
     */
    boolean isInsideInterpolation(@NotNull final SyntaxNode node) {
        Objects.requireNonNull(node, "node");
        return containingRange(this.interpolationStarts, this.interpolationEnds,
                node.fullRange().start(), node.fullRange().end()) >= 0;
    }

    /**
     * Reports whether an interpolation occurs inside a triple-quoted text block.
     *
     * <p>Such an interpolation is emitted verbatim so physical lines that contribute to text-block indentation retain
     * their source spelling until the language defines whether they participate in indentation stripping.
     *
     * @param node candidate interpolation node
     * @return {@code true} when {@code node} is an interpolation in a text block
     * @throws NullPointerException if {@code node} is {@code null}
     */
    boolean isTextBlockInterpolation(@NotNull final SyntaxNode node) {
        Objects.requireNonNull(node, "node");
        if (XiniKind.of(node.kind()) != XiniKind.INTERPOLATION) {
            return false;
        }
        return containingRange(this.textBlockInterpolationStarts, this.textBlockInterpolationEnds,
                node.fullRange().start(), node.fullRange().end()) >= 0;
    }

    /**
     * Reports whether a node is the owner of, or lies inside, a spaced whole-body symbol shape.
     *
     * @param node node to classify
     * @return {@code true} when canonical dot spacing would change parser classification
     * @throws NullPointerException if {@code node} is {@code null}
     */
    boolean isSymbolShaped(@NotNull final SyntaxNode node) {
        Objects.requireNonNull(node, "node");
        final XiniKind kind = XiniKind.of(node.kind());
        final int start = node.fullRange().start();
        if (isScriptForm(kind) && Arrays.binarySearch(this.symbolOwnerStarts, start) >= 0) {
            return true;
        }
        return containingRange(this.symbolStarts, this.symbolEnds, start, node.fullRange().end()) >= 0;
    }

    /**
     * Reports whether a node encloses a block comment that the trivia policy split at a line terminator.
     *
     * <p>The query uses the comment-start index rather than inspecting the node's descendants. A formatter can retain
     * the smallest script form whose exact comment bytes cannot safely pass through ordinary comment placement.
     *
     * @param node candidate enclosing node
     * @return {@code true} when the node contains a split block comment
     * @throws NullPointerException if {@code node} is {@code null}
     */
    boolean hasSplitBlockComment(@NotNull final SyntaxNode node) {
        Objects.requireNonNull(node, "node");
        final int index = lowerBound(this.splitBlockCommentStarts, node.fullRange().start());
        return index < this.splitBlockCommentStarts.length
                && this.splitBlockCommentStarts[index] < node.fullRange().end();
    }

    /**
     * Reports whether the source gap between two direct elements contains newline trivia.
     *
     * @param left preceding direct element
     * @param right following direct element
     * @return {@code true} when the indexed boundary contains a line break
     * @throws NullPointerException if an argument is {@code null}
     */
    boolean hasBreakBetween(@NotNull final SyntaxElement left, @NotNull final SyntaxElement right) {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        final int leftIndex = this.lastTokenIndex(left.fullRange().start(), left.fullRange().end());
        final int rightIndex = this.firstTokenIndex(right.fullRange().start(), right.fullRange().end());
        return leftIndex >= 0 && rightIndex > leftIndex
                && this.breaksBefore[rightIndex] - this.breaksBefore[leftIndex] > 0;
    }

    /**
     * Locates first and last indexed tokens wholly represented by full offset bounds.
     *
     * @param start inclusive full element start
     * @param end exclusive full element end
     * @return token index bounds, or {@code null} for an empty or unindexed range
     */
    @Nullable
    private IndexRange tokenIndexes(final int start, final int end) {
        final int first = this.firstTokenIndex(start, end);
        final int last = this.lastTokenIndex(start, end);
        return first >= 0 && last >= first ? new IndexRange(first, last) : null;
    }

    /**
     * Locates the first indexed token whose full start lies inside full offset bounds.
     *
     * @param start inclusive full element start
     * @param end exclusive full element end
     * @return token index, or {@code -1} when absent
     */
    private int firstTokenIndex(final int start, final int end) {
        if (start >= end) {
            return -1;
        }
        final int index = lowerBound(this.tokenStarts, start);
        return index < this.tokenStarts.length && this.tokenStarts[index] < end ? index : -1;
    }

    /**
     * Locates the last indexed token whose full start lies inside full offset bounds.
     *
     * @param start inclusive full element start
     * @param end exclusive full element end
     * @return token index, or {@code -1} when absent
     */
    private int lastTokenIndex(final int start, final int end) {
        if (start >= end) {
            return -1;
        }
        final int index = lowerBound(this.tokenStarts, end) - 1;
        return index >= 0 && this.tokenStarts[index] >= start ? index : -1;
    }

    /**
     * Reports whether one body is a dotted word chain whose non-joint spelling needs preservation.
     *
     * <p>The predicate mirrors the shape gate in the parser rule {@code ExpressionRules.symbolBody}: a chain begins
     * with neither {@code self}, {@code super} nor {@code root}, and at least one word needs its special treatment.
     * The formatter additionally selects only a chain with a source gap around at least one dot, because a fully joint
     * chain is already canonical.
     *
     * @param body structured script body
     * @param cancellation token checked during the token walk
     * @return {@code true} for a spaced whole-body dotted symbol shape
     */
    private static boolean isSpacedSymbolBody(@NotNull final SyntaxNode body,
                                              @NotNull final Cancellation cancellation) {
        final ArrayList<SyntaxToken> tokens = new ArrayList<>();
        int steps = 0;
        for (final SyntaxToken token : body.descendantTokens()) {
            steps = poll(cancellation, steps);
            tokens.add(token);
        }
        if (tokens.size() < 3 || (tokens.size() & 1) == 0) {
            return false;
        }
        boolean spacedDot = false;
        boolean needsExemption = false;
        for (int index = 0; index < tokens.size(); index++) {
            steps = poll(cancellation, steps);
            final SyntaxToken token = tokens.get(index);
            final XiniKind kind = XiniKind.KINDS.require(token.kind());
            if ((index & 1) == 0) {
                if (!isSymbolWord(kind)) {
                    return false;
                }
                if (index == 0 && (kind == XiniKind.SELF || kind == XiniKind.SUPER || kind == XiniKind.ROOT)) {
                    return false;
                }
                needsExemption |= requiresSymbolExemption(kind, token.text());
            } else {
                if (kind != XiniKind.DOT) {
                    return false;
                }
                spacedDot |= !ScriptSpacing.sourceGapEmpty(tokens.get(index - 1), token)
                        || !ScriptSpacing.sourceGapEmpty(token, tokens.get(index + 1));
            }
        }
        return needsExemption && spacedDot;
    }

    /**
     * Reports whether the parser's whole-body symbol rule gives a word special treatment.
     *
     * <p>This restates the keyword and reserved-spelling check in {@code ExpressionRules.symbolBody}. It remains local
     * because that parser rule is private, while a shared syntax API would widen the formatter's module contract.
     *
     * @param kind token declaration
     * @param text exact token spelling
     * @return {@code true} when the word needs the parser's symbol exemption
     */
    private static boolean requiresSymbolExemption(@NotNull final XiniKind kind, @NotNull final String text) {
        if (kind != XiniKind.IDENT) {
            return true;
        }
        return switch (text) {
            case "trait", "where", "dyn", "mod", "static", "async", "await", "yield", "macro", "try",
                    "catch", "throw", "hook", "on", "action", "priv", "crate", "null", "nil", "var", "val",
                    "new", "class", "interface", "void", "ref", "move", "unsafe", "byte", "short" -> true;
            default -> false;
        };
    }

    /**
     * Tests whether one token can be a word in the parser's whole-body symbol shape.
     *
     * @param kind token declaration
     * @return {@code true} for an identifier or non-boolean script keyword
     */
    private static boolean isSymbolWord(@NotNull final XiniKind kind) {
        return kind == XiniKind.IDENT || (kind != XiniKind.TRUE && kind != XiniKind.FALSE
                && XiniKindSets.SCRIPT_KEYWORDS.contains(kind.kind()));
    }

    /**
     * Reports whether one node kind owns a script body at configuration level.
     *
     * @param kind mapped node kind, possibly {@code null}
     * @return {@code true} for computed values, function items, checks and script blocks
     */
    private static boolean isScriptForm(@Nullable final XiniKind kind) {
        return kind == XiniKind.COMPUTED_VALUE || kind == XiniKind.FN_ITEM
                || kind == XiniKind.CHECK_ITEM || kind == XiniKind.SCRIPT_BLOCK;
    }

    /**
     * Reports whether trivia contains the opening fragment of a block comment split at its first line terminator.
     *
     * @param trivia ordered trivia attached to one token
     * @return {@code true} when a block-comment fragment contains a line terminator without its closing delimiter
     */
    private static boolean hasSplitBlockComment(@NotNull final List<SyntaxTrivia> trivia) {
        for (final SyntaxTrivia piece : trivia) {
            if (XiniKind.of(piece.kind()) != XiniKind.BLOCK_COMMENT) {
                continue;
            }
            final String text = piece.text();
            if (!text.contains("*/") && (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether newline trivia occurs between two consecutive indexed tokens.
     *
     * @param left preceding token
     * @param right following token
     * @param cancellation token checked during trivia scans
     * @return {@code true} when either side carries newline trivia in the gap
     */
    private static boolean gapHasBreak(@NotNull final SyntaxToken left, @NotNull final SyntaxToken right,
                                       @NotNull final Cancellation cancellation) {
        for (final SyntaxTrivia trivia : left.trailingTrivia()) {
            cancellation.checkCancelled();
            if (XiniKind.of(trivia.kind()) == XiniKind.NEWLINE) {
                return true;
            }
        }
        for (final SyntaxTrivia trivia : right.leadingTrivia()) {
            cancellation.checkCancelled();
            if (XiniKind.of(trivia.kind()) == XiniKind.NEWLINE) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tests whether an interpolation's direct template owner starts with a text-block delimiter.
     *
     * @param interpolation interpolation node discovered during indexing
     * @return {@code true} when the direct template uses {@code \"\"\"}
     */
    private static boolean isInTextBlock(@NotNull final SyntaxNode interpolation) {
        final SyntaxNode parent = interpolation.parent();
        if (parent == null || XiniKind.of(parent.kind()) != XiniKind.TEMPLATE_EXPR) {
            return false;
        }
        for (final SyntaxElement element : parent.elements()) {
            if (element instanceof final SyntaxToken token && XiniKind.of(token.kind()) == XiniKind.TEMPLATE_START) {
                return token.text().equals("\"\"\"");
            }
        }
        return false;
    }

    /**
     * Finds the sorted full range that encloses offset bounds.
     *
     * @param starts sorted candidate starts
     * @param ends prefix maximum candidate ends at corresponding {@code starts} indexes
     * @param start inclusive queried start
     * @param end exclusive queried end
     * @return an enclosing range index, or {@code -1}
     */
    private static int containingRange(@NotNull final int[] starts, @NotNull final int[] ends,
                                       final int start, final int end) {
        final int candidate = upperBound(starts, start) - 1;
        return candidate >= 0 && end <= ends[candidate] ? candidate : -1;
    }

    /**
     * Returns the first index whose value is at least the target.
     *
     * @param values sorted values
     * @param target searched lower bound
     * @return insertion index in {@code [0, values.length]}
     */
    private static int lowerBound(@NotNull final int[] values, final int target) {
        int low = 0;
        int high = values.length;
        while (low < high) {
            final int middle = (low + high) >>> 1;
            if (values[middle] < target) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    /**
     * Returns the first index whose value is greater than the target.
     *
     * @param values sorted values
     * @param target searched upper bound
     * @return insertion index in {@code [0, values.length]}
     */
    private static int upperBound(@NotNull final int[] values, final int target) {
        int low = 0;
        int high = values.length;
        while (low < high) {
            final int middle = (low + high) >>> 1;
            if (values[middle] <= target) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    /**
     * Replaces each end with the greatest end at or before its sorted start.
     *
     * <p>Nested source ranges start in lexical order but can end in reverse order. The prefix maximum therefore answers
     * containment in logarithmic time without a backward scan through every enclosing range.
     *
     * @param ends mutable ends ordered by their corresponding starts
     * @param cancellation request cancellation token
     * @return the supplied array after in-place prefix maximum construction
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    private static int[] maximumEnds(@NotNull final int[] ends, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(ends, "ends");
        Objects.requireNonNull(cancellation, "cancellation");
        int maximum = Integer.MIN_VALUE;
        int steps = 0;
        for (int index = 0; index < ends.length; index++) {
            steps = poll(cancellation, steps);
            maximum = Math.max(maximum, ends[index]);
            ends[index] = maximum;
        }
        return ends;
    }

    /**
     * Converts a boxed integer list to its primitive ordered representation.
     *
     * @param values ordered boxed values
     * @param cancellation request cancellation token
     * @return a new primitive array
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    private static int[] toArray(@NotNull final List<Integer> values,
                                 @NotNull final Cancellation cancellation) {
        final int[] result = new int[values.size()];
        int steps = 0;
        for (int index = 0; index < values.size(); index++) {
            steps = poll(cancellation, steps);
            result[index] = values.get(index);
        }
        return result;
    }

    /**
     * Checks cancellation at a fixed construction cadence and advances the step count.
     *
     * @param cancellation request cancellation token
     * @param steps number of steps already completed since the last reset
     * @return advanced step count, reset after a poll
     */
    private static int poll(@NotNull final Cancellation cancellation, final int steps) {
        if (steps + 1 >= CANCELLATION_INTERVAL) {
            cancellation.checkCancelled();
            return 0;
        }
        return steps + 1;
    }

    /**
     * Retains one structured form and its direct body during index construction.
     *
     * @param owner form that owns the body
     * @param body structured direct body
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Body(@NotNull SyntaxNode owner, @NotNull SyntaxNode body) {
    }

    /**
     * Stores inclusive token indexes for one non-empty semantic range.
     *
     * @param first first represented token
     * @param last last represented token
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record IndexRange(int first, int last) {
    }
}
