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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.lsp.internal.SecretSyntax;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Tells which ranges of one file a navigation response must not start from or point into.
 *
 * <p>The masked ranges come from the model and cover every secret value position the model found. When the model
 * reports them incomplete and the file holds a {@code secret} modifier anywhere, every value range of the file is
 * opaque, because an uncovered secret value could lie in any of them. Key names and section paths stay visible: the
 * model never masks them, and a recovered key whose name could be a value is dropped by the index on its own.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SecretView {

    /**
     * Tokens walked between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Masked offsets as start and end pairs, ascending and disjoint.
     */
    private final int[] masked;

    /**
     * Whether every value range of the file is opaque.
     */
    private final boolean valuesOpaque;

    /**
     * Creates a view from masked ranges of one file.
     *
     * @param masked masked ranges of the file, in any order
     * @param complete whether the ranges cover every secret value position
     * @param secretToken whether the file holds a {@code secret} modifier token
     * @throws NullPointerException if {@code masked} is {@code null} or holds {@code null}
     */
    SecretView(@NotNull final List<Span> masked, final boolean complete, final boolean secretToken) {
        Objects.requireNonNull(masked, "masked");
        final List<int[]> pairs = new ArrayList<>(masked.size());
        for (final Span span : masked) {
            Objects.requireNonNull(span, "span");
            pairs.add(new int[] {span.start(), span.end()});
        }
        this.masked = merge(pairs);
        this.valuesOpaque = !complete && secretToken;
    }

    /**
     * Builds the view of one file the model read.
     *
     * @param entries the model's entries of the file
     * @param document the parsed file
     * @param cancellation request cancellation, polled while the tokens are walked
     * @return the file's view
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static SecretView of(@NotNull final FileEntries entries, @NotNull final XiniDocument document,
                         @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(entries, "entries");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(cancellation, "cancellation");
        final SourceId unit = document.unit().id();
        final List<Span> own = new ArrayList<>();
        for (final Span span : entries.maskedRanges()) {
            if (span.unit().equals(unit)) {
                own.add(span);
            }
        }
        for (final TextRange range : SecretSyntax.valueRanges(document.syntax().root(), cancellation)) {
            own.add(Span.of(unit, range));
        }
        final boolean complete = entries.maskedRangesComplete();
        return new SecretView(own, complete, !complete && hasSecretToken(document, cancellation));
    }

    /**
     * Builds the view of a file the model could not read, from its syntax tree alone.
     *
     * <p>The syntax tree finds every secret value by its modifiers, also in entries that recovery left malformed, so
     * only those ranges are opaque; the other values of the file stay visible. A file of the plain INI level has no
     * {@code secret} modifier in its tree and so no such range.
     *
     * @param unit the source unit of the file
     * @param root the root of the file's syntax tree
     * @param cancellation request cancellation, polled while the tree is walked
     * @return the file's view
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static SecretView ofSyntax(@NotNull final SourceId unit, @NotNull final SyntaxNode root,
                               @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<Span> own = new ArrayList<>();
        for (final TextRange range : SecretSyntax.valueRanges(root, cancellation)) {
            own.add(Span.of(unit, range));
        }
        return new SecretView(own, true, false);
    }

    /**
     * Reports whether a range overlaps a masked range.
     *
     * <p>An empty range overlaps a masked range that strictly contains its position.
     *
     * @param start inclusive start offset
     * @param end exclusive end offset
     * @return {@code true} when a response must not show or point into the range
     */
    boolean opaque(final int start, final int end) {
        return overlaps(this.masked, start, end);
    }

    /**
     * Returns the masked ranges.
     *
     * @return start and end offsets, ascending and disjoint, as a copy
     * @since 0.2.0
     */
    int @NotNull [] ranges() {
        return this.masked.clone();
    }

    /**
     * Reports whether the masked ranges cover every secret value.
     *
     * @return {@code false} when every value range of the file is opaque
     * @since 0.2.0
     */
    boolean isComplete() {
        return !this.valuesOpaque;
    }

    /**
     * Sorts ranges and merges those that overlap, so a lookup is a binary search.
     *
     * @param ranges start and end pairs in any order
     * @return the merged ranges as start and end offsets, ascending and disjoint; ranges that only touch stay apart
     */
    static int @NotNull [] merge(@NotNull final List<int[]> ranges) {
        final List<int[]> sorted = new ArrayList<>(ranges);
        sorted.sort(Comparator.<int[]>comparingInt(range -> range[0]).thenComparingInt(range -> range[1]));
        final int[] merged = new int[sorted.size() * 2];
        int count = 0;
        for (final int[] range : sorted) {
            if (count > 0 && range[0] < merged[count - 1]) {
                merged[count - 1] = Math.max(merged[count - 1], range[1]);
            } else {
                merged[count++] = range[0];
                merged[count++] = range[1];
            }
        }
        return Arrays.copyOf(merged, count);
    }

    /**
     * Reports whether a range overlaps one of merged ranges.
     *
     * <p>An empty range overlaps a range that strictly contains its position.
     *
     * @param merged ranges from {@link #merge(List)}
     * @param start inclusive start offset
     * @param end exclusive end offset
     * @return whether the range overlaps one of them
     */
    static boolean overlaps(@NotNull final int[] merged, final int start, final int end) {
        int low = 0;
        int high = merged.length / 2 - 1;
        int candidate = -1;
        while (low <= high) {
            final int middle = (low + high) >>> 1;
            if (merged[middle * 2] < Math.max(end, start + 1)) {
                candidate = middle;
                low = middle + 1;
            } else {
                high = middle - 1;
            }
        }
        for (int index = candidate; index >= 0; index--) {
            final int maskStart = merged[index * 2];
            final int maskEnd = merged[index * 2 + 1];
            if ((start < maskEnd && maskStart < end) || (start == end && maskStart < start && start < maskEnd)) {
                return true;
            }
            if (maskEnd <= start) {
                return false;
            }
        }
        return false;
    }

    /**
     * Reports whether a value range of the file is opaque.
     *
     * @param start inclusive start offset of the value
     * @param end exclusive end offset of the value
     * @return {@code true} when the value must not be shown or navigated from
     */
    boolean valueOpaque(final int start, final int end) {
        return this.valuesOpaque || this.opaque(start, end);
    }

    /**
     * Reports whether a document holds a {@code secret} modifier token.
     *
     * @param document the parsed file
     * @param cancellation request cancellation
     * @return whether a token of that kind or spelling exists
     */
    private static boolean hasSecretToken(@NotNull final XiniDocument document,
                                          @NotNull final Cancellation cancellation) {
        return hasSecretToken(document.syntax().root(), cancellation);
    }

    /**
     * Reports whether a syntax tree holds a {@code secret} modifier token.
     *
     * @param root the root of the tree
     * @param cancellation request cancellation
     * @return whether a token of that kind or spelling exists
     */
    private static boolean hasSecretToken(@NotNull final SyntaxNode root,
                                          @NotNull final Cancellation cancellation) {
        int count = 0;
        for (final SyntaxToken token : root.descendantTokens()) {
            if (++count % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            if (token.kind() == XiniKind.SECRET.kind() || "secret".equals(token.text())) {
                return true;
            }
        }
        return false;
    }
}
