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

package de.splatgames.aether.xini.model.internal.condition;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalBranchView;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalDirectiveView;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalGroupView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Identifies parse-diagnostic regions whose severity depends on later branch evaluation.
 *
 * <p>Only outer branch bodies are retained because each covers all nested conditional content. The same predicate is
 * used while assembling a graph and while forwarding diagnostics from active-items evaluation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ConditionalRegions {

    /**
     * Empty reusable range list.
     */
    @NotNull
    private static final List<TextRange> EMPTY = List.of();

    /**
     * Source unit shared by every retained range.
     */
    @NotNull
    private final SourceId unit;
    /**
     * Ascending outer branch-body ranges.
     */
    @NotNull
    private final List<TextRange> ranges;

    /**
     * Stores one immutable region index.
     *
     * @param document owning document
     * @param ranges ascending branch-body ranges
     */
    private ConditionalRegions(@NotNull final XiniDocument document, @NotNull final List<TextRange> ranges) {
        this.unit = document.unit().id();
        this.ranges = ranges;
    }

    /**
     * Builds outer conditional regions with an iterative syntax walk.
     *
     * @param document parsed document
     * @param cancellation cooperative token
     * @return immutable region index, empty outside XINI level or without a file view
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static ConditionalRegions of(@NotNull final XiniDocument document,
                                 @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(cancellation, "cancellation");
        if (document.level() != XiniLevel.XINI || document.view() == null) {
            return new ConditionalRegions(document, EMPTY);
        }
        final List<TextRange> ranges = new ArrayList<>();
        final ArrayDeque<Frame> stack = new ArrayDeque<>();
        stack.push(new Frame(document.syntax().root()));
        int visited = 0;
        while (!stack.isEmpty()) {
            if ((visited & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final Frame frame = stack.peek();
            if (frame.next == frame.node.elementCount()) {
                stack.pop();
                continue;
            }
            final SyntaxElement element = frame.node.element(frame.next);
            frame.next++;
            visited++;
            if (!(element instanceof final SyntaxNode child)) {
                continue;
            }
            final XiniKind kind = XiniKind.of(child.kind());
            if (kind == XiniKind.CONDITIONAL_GROUP) {
                final ConditionalGroupView group = new ConditionalGroupView(child);
                final List<ConditionalBranchView> branches = group.branches();
                for (int index = 0; index < branches.size(); index++) {
                    if ((visited & 1_023) == 0) {
                        cancellation.checkCancelled();
                    }
                    final ConditionalBranchView branch = branches.get(index);
                    ranges.add(TextRange.of(bodyStart(document, branch, branch.directive(), cancellation),
                            bodyEnd(branch)));
                    visited++;
                }
                continue;
            }
            if (kind == XiniKind.HEADER || kind == XiniKind.ROOT_SECTION || kind == XiniKind.SECTION
                    || kind == XiniKind.FILE) {
                stack.push(new Frame(child));
            }
        }
        return new ConditionalRegions(document, List.copyOf(ranges));
    }

    /**
     * Finds the first offset after a branch directive's physical line terminator.
     *
     * <p>The syntax node for a directive ends before its newline token. Treating that token as branch content would
     * withhold a diagnostic emitted at the end of the directive line and could demote an invalid condition itself.
     *
     * @param document source document
     * @param branch conditional branch
     * @param directive branch directive, or {@code null} after recovery
     * @param cancellation cooperative token
     * @return branch-content start, or the branch start after recovery
     * @throws NullPointerException if {@code document}, {@code branch}, or {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    static int bodyStart(@NotNull final XiniDocument document, @NotNull final ConditionalBranchView branch,
                         @Nullable final ConditionalDirectiveView directive, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(branch, "branch");
        Objects.requireNonNull(cancellation, "cancellation");
        if (directive == null) {
            return branch.syntax().range().start();
        }
        final String text = document.unit().text().asString();
        final int end = bodyEnd(branch);
        final int start = directive.syntax().range().end();
        for (int offset = start; offset < end; offset++) {
            if (((offset - start) & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final char character = text.charAt(offset);
            if (character == '\n') {
                return offset + 1;
            }
            if (character == '\r') {
                return offset + 1 < end && text.charAt(offset + 1) == '\n' ? offset + 2 : offset + 1;
            }
        }
        return end;
    }

    /**
     * Finds the end of a branch body including the documentation lines before its closing directive.
     *
     * <p>Such lines document nothing and belong to the token of the next directive, so the branch node ends before
     * them. Other comments there stay outside the body.
     *
     * @param branch conditional branch
     * @return end of the last documentation line before the next directive, or the end of the branch node without one
     * @since 0.2.0
     */
    static int bodyEnd(@NotNull final ConditionalBranchView branch) {
        final SyntaxNode node = branch.syntax();
        int end = node.range().end();
        final SyntaxToken last = node.lastToken();
        final SyntaxToken next = last == null ? null : last.nextToken();
        if (next == null) {
            return end;
        }
        for (final SyntaxTrivia trivia : next.leadingTrivia()) {
            final XiniKind kind = XiniKind.of(trivia.kind());
            if (kind == XiniKind.DOC_LINE || kind == XiniKind.INNER_DOC_LINE) {
                end = Math.max(end, trivia.range().end());
            }
        }
        return end;
    }

    /**
     * Reports whether a diagnostic anchor lies in an outer conditional branch body.
     *
     * @param diagnostic parse diagnostic
     * @return whether active-items evaluation must forward or demote it
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     */
    public boolean withholds(@NotNull final Diagnostic diagnostic) {
        final Span anchor = Objects.requireNonNull(diagnostic, "diagnostic").anchorSpan();
        if (anchor == null || !anchor.unit().equals(this.unit)) {
            return false;
        }
        final int offset = anchor.start();
        int low = 0;
        int high = this.ranges.size() - 1;
        while (low <= high) {
            final int middle = (low + high) >>> 1;
            final TextRange range = this.ranges.get(middle);
            if (offset < range.start()) {
                high = middle - 1;
            } else if (offset >= range.end()) {
                low = middle + 1;
            } else {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether no conditional branch body was found.
     *
     * @return whether the range index is empty
     */
    boolean isEmpty() {
        return this.ranges.isEmpty();
    }

    /**
     * Holds one iterative child index.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {
        /**
         * Container node.
         */
        @NotNull
        private final SyntaxNode node;
        /**
         * Next child index.
         */
        private int next;

        /**
         * Creates a frame at its first child.
         *
         * @param node container node
         */
        private Frame(@NotNull final SyntaxNode node) {
            this.node = node;
        }
    }
}
