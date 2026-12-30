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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.structure.FoldingKind;
import de.splatgames.aether.nodes.ide.structure.FoldingProvider;
import de.splatgames.aether.nodes.ide.structure.FoldingRange;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Computes structural folds from a lossless XINI parse tree.
 *
 * <p>The provider folds multi-line sections, conditionals, script forms, unit declarations, headers, include runs and
 * matched source regions. Semantic node ranges exclude attached comments, blank lines and trailing line breaks. Regions
 * pair across syntax containers in document order. Unmatched boundaries produce no region fold. Returned folds carry no
 * collapsed text and therefore expose no source value. The implementation is iterative, linear and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class XiniFolding implements FoldingProvider {

    /**
     * Number of traversed elements between cancellation polls.
     */
    private static final int POLL_INTERVAL = 256;

    /**
     * Shared immutable provider instance.
     */
    @NotNull
    public static final XiniFolding INSTANCE = new XiniFolding();

    /**
     * Creates the shared stateless provider.
     */
    private XiniFolding() {
    }

    /**
     * Computes every multi-line candidate fold for host sorting and de-duplication.
     *
     * @param context active request context
     * @return immutable fold list with no collapsed text
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public List<FoldingRange> folding(@NotNull final FeatureContext context) {
        final FeatureContext checked = Objects.requireNonNull(context, "context");
        final String text = checked.text().asString();
        final Poller poller = new Poller(checked.cancellation());
        final List<FoldingRange> ranges = new ArrayList<>();
        final ArrayDeque<SyntaxNode> nodes = new ArrayDeque<>();
        final ArrayDeque<SyntaxNode> regions = new ArrayDeque<>();
        final LibraryDocument library = LibraryDocument.of(checked);
        nodes.push(library == null ? checked.syntax().tree().root() : library.root());

        while (!nodes.isEmpty()) {
            poller.step();
            final SyntaxNode node = nodes.pop();
            final XiniKind kind = XiniKind.of(node.kind());
            if (kind != null) {
                switch (kind) {
                    case SECTION, CONDITIONAL_GROUP, IF_BRANCH, ELIF_BRANCH, ELSE_BRANCH,
                            UNIT_DECLARATION, SCRIPT_BLOCK, FN_ITEM, CHECK_ITEM, COMPUTED_VALUE,
                            FN_DECL, STRUCT_DECL, ENUM_DECL, IMPL_DECL ->
                            addIfMultiline(ranges, node.range(), FoldingKind.OTHER, text);
                    case HEADER -> {
                        if (physicalLineCount(node.range(), text) > 3) {
                            addIfMultiline(ranges, node.range(), FoldingKind.OTHER, text);
                        }
                        addIncludeRuns(ranges, node, text, poller);
                    }
                    case REGION_DIRECTIVE -> regions.push(node);
                    case ENDREGION_DIRECTIVE -> {
                        if (!regions.isEmpty()) {
                            final SyntaxNode opening = regions.pop();
                            final TextRange paired = TextRange.of(
                                    opening.range().start(), Math.max(opening.range().start(), node.range().end()));
                            addIfMultiline(ranges, paired, FoldingKind.REGION, text);
                        }
                    }
                    default -> {
                    }
                }
            }
            pushChildren(nodes, node, poller);
        }
        return List.copyOf(ranges);
    }

    /**
     * Appends direct node children in reverse order for pre-order traversal.
     *
     * @param stack traversal stack
     * @param node node whose children are appended
     * @param poller bounded cancellation poller
     */
    private static void pushChildren(@NotNull final ArrayDeque<SyntaxNode> stack,
                                     @NotNull final SyntaxNode node,
                                     @NotNull final Poller poller) {
        for (int index = node.elementCount() - 1; index >= 0; index--) {
            poller.step();
            final SyntaxElement element = node.element(index);
            if (element instanceof SyntaxNode child) {
                stack.push(child);
            }
        }
    }

    /**
     * Finds consecutive direct include nodes and appends runs of at least two.
     *
     * @param ranges destination fold list
     * @param header header node to inspect
     * @param text complete source text
     * @param poller bounded cancellation poller
     */
    private static void addIncludeRuns(@NotNull final List<FoldingRange> ranges,
                                       @NotNull final SyntaxNode header,
                                       @NotNull final String text,
                                       @NotNull final Poller poller) {
        SyntaxNode first = null;
        SyntaxNode last = null;
        int count = 0;
        for (int index = 0; index < header.elementCount(); index++) {
            poller.step();
            final SyntaxElement element = header.element(index);
            if (!(element instanceof SyntaxNode child)) {
                continue;
            }
            if (child.kind().equals(XiniKind.INCLUDE_DIRECTIVE.kind())) {
                if (first == null) {
                    first = child;
                }
                last = child;
                count++;
            } else {
                addIncludeRun(ranges, first, last, count, text);
                first = null;
                last = null;
                count = 0;
            }
        }
        addIncludeRun(ranges, first, last, count, text);
    }

    /**
     * Appends one complete include run when it contains at least two directives.
     *
     * @param ranges destination fold list
     * @param first first include, or {@code null}
     * @param last last include, or {@code null}
     * @param count number of includes in the run
     * @param text complete source text
     */
    private static void addIncludeRun(@NotNull final List<FoldingRange> ranges,
                                      @Nullable final SyntaxNode first,
                                      @Nullable final SyntaxNode last,
                                      final int count,
                                      @NotNull final String text) {
        if (count >= 2 && first != null && last != null) {
            addIfMultiline(ranges, TextRange.of(first.range().start(), last.range().end()),
                    FoldingKind.IMPORTS, text);
        }
    }

    /**
     * Appends a clamped range only when it contains a physical line terminator.
     *
     * @param ranges destination fold list
     * @param range candidate semantic range
     * @param kind fold category
     * @param text complete source text
     */
    private static void addIfMultiline(@NotNull final List<FoldingRange> ranges,
                                       @NotNull final TextRange range,
                                       @NotNull final FoldingKind kind,
                                       @NotNull final String text) {
        final TextRange clamped = clamp(range, text.length());
        if (containsPhysicalLineBreak(clamped, text)) {
            ranges.add(new FoldingRange(clamped.start(), clamped.end(), kind, null));
        }
    }

    /**
     * Clamps both endpoints to one document length.
     *
     * @param range candidate range
     * @param length document length
     * @return range contained by {@code 0..length}
     */
    @NotNull
    private static TextRange clamp(@NotNull final TextRange range, final int length) {
        final int start = Math.min(Math.max(0, range.start()), length);
        final int end = Math.min(Math.max(start, range.end()), length);
        return TextRange.of(start, end);
    }

    /**
     * Reports whether a range contains CR or LF, excluding other Unicode line separators.
     *
     * @param range clamped source range
     * @param text complete source text
     * @return whether a physical line break occurs in the range
     */
    private static boolean containsPhysicalLineBreak(@NotNull final TextRange range,
                                                     @NotNull final String text) {
        for (int offset = range.start(); offset < range.end(); offset++) {
            final char character = text.charAt(offset);
            if (character == '\n' || character == '\r') {
                return true;
            }
        }
        return false;
    }

    /**
     * Counts physical source lines while treating CRLF as one terminator.
     *
     * @param range clamped or tree-derived source range
     * @param text complete source text
     * @return one plus the number of CR, LF or CRLF terminators
     */
    private static int physicalLineCount(@NotNull final TextRange range,
                                         @NotNull final String text) {
        final TextRange clamped = clamp(range, text.length());
        int lines = 1;
        for (int offset = clamped.start(); offset < clamped.end(); offset++) {
            final char character = text.charAt(offset);
            if (character == '\r') {
                lines++;
                if (offset + 1 < clamped.end() && text.charAt(offset + 1) == '\n') {
                    offset++;
                }
            } else if (character == '\n') {
                lines++;
            }
        }
        return lines;
    }

    /**
     * Polls one cancellation token at a fixed traversal cadence.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Poller {

        /**
         * Request cancellation token.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Number of traversal steps observed so far.
         */
        private int steps;

        /**
         * Starts a poller and checks cancellation on its first step.
         *
         * @param cancellation request cancellation token
         */
        private Poller(@NotNull final Cancellation cancellation) {
            this.cancellation = cancellation;
        }

        /**
         * Records one bounded unit of work and polls when the cadence is reached.
         */
        private void step() {
            if (this.steps % POLL_INTERVAL == 0) {
                this.cancellation.checkCancelled();
            }
            this.steps++;
        }
    }
}
