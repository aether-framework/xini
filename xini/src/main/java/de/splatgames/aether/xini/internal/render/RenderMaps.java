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

package de.splatgames.aether.xini.internal.render;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceOrigin;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Builds source-map lineages whose secret ranges are replaced without changing source coordinates.
 *
 * <p>The replay accepts only gap-free lineages made of root and included units. Every replayed id and UTF-16 length is
 * checked. Masking preserves line terminators and substitutes one astral character for each covered well-formed
 * surrogate pair so both UTF-16 and code-point columns remain unchanged. The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RenderMaps {

    /**
     * Astral replacement character used for a covered surrogate pair.
     */
    public static final int ASTRAL_MASK = 0x1F7B6;

    /**
     * Prevents construction of the static masking utility.
     *
     * @throws AssertionError always
     */
    private RenderMaps() {
        throw new AssertionError("no instances");
    }

    /**
     * Replays one source lineage while replacing the supplied per-unit ranges.
     *
     * <p>Units without ranges retain the exact {@link SourceText} instance. A {@code null} result means that replay
     * could not preserve the lineage exactly and callers must not render source excerpts from the returned data.
     *
     * @param real complete real source lineage
     * @param ranges secret spans grouped by source id
     * @return a coordinate-equivalent masked lineage, or {@code null} when replay is refused
     * @throws NullPointerException if an argument, key, list or span is {@code null}
     */
    @Nullable
    public static SourceMap replay(@NotNull final SourceMap real,
                                   @NotNull final Map<SourceId, List<Span>> ranges) {
        return replay(real, ranges, Cancellation.NONE);
    }

    /**
     * Replays one source lineage with cooperative cancellation polling.
     *
     * @param real complete real source lineage
     * @param ranges secret spans grouped by source id
     * @param cancellation cooperative cancellation token
     * @return a coordinate-equivalent masked lineage, or {@code null} when replay is refused
     * @throws NullPointerException if an argument, key, list or span is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    static SourceMap replay(@NotNull final SourceMap real,
                            @NotNull final Map<SourceId, List<Span>> ranges,
                            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(real, "real");
        Objects.requireNonNull(ranges, "ranges");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<SourceUnit> units = real.units();
        if (units.size() != real.size()) {
            return null;
        }
        final Set<SourceId> live = new HashSet<>(units.size());
        for (final SourceUnit unit : units) {
            cancellation.checkCancelled();
            live.add(unit.id());
        }
        for (final Map.Entry<SourceId, List<Span>> entry : ranges.entrySet()) {
            cancellation.checkCancelled();
            final SourceId id = Objects.requireNonNull(entry.getKey(), "range source id");
            final List<Span> spans = Objects.requireNonNull(entry.getValue(), "ranges[" + id + ']');
            if (!live.contains(id)) {
                return null;
            }
            for (int index = 0; index < spans.size(); index++) {
                if ((index & 1_023) == 0) {
                    cancellation.checkCancelled();
                }
                final Span span = Objects.requireNonNull(spans.get(index), "ranges[" + id + "][" + index + ']');
                if (!span.unit().equals(id)) {
                    return null;
                }
            }
        }
        final SourceMap masked = SourceMap.create(real.limits());
        for (final SourceUnit unit : units) {
            cancellation.checkCancelled();
            final List<Span> spans = ranges.getOrDefault(unit.id(), List.of());
            final List<TextRange> textRanges = new ArrayList<>(spans.size());
            for (int index = 0; index < spans.size(); index++) {
                if ((index & 1_023) == 0) {
                    cancellation.checkCancelled();
                }
                final Span span = spans.get(index);
                if (span.end() > unit.length()) {
                    return null;
                }
                textRanges.add(span.range());
            }
            final SourceText sourceText = unit.text();
            final SourceText replayText = textRanges.isEmpty() ? sourceText
                    : SourceText.of(sourceText.name(), mask(sourceText.asString(), textRanges, cancellation),
                            sourceText.bomLength());
            final SourceUnit added;
            if (unit.origin() instanceof SourceOrigin.Root) {
                added = masked.addRoot(replayText, unit.resource());
            } else if (unit.origin() instanceof final SourceOrigin.Included included && unit.resource() != null) {
                added = masked.addIncluded(included.directive(), replayText, unit.resource());
            } else {
                return null;
            }
            if (!added.id().equals(unit.id()) || added.length() != unit.length()) {
                return null;
            }
            final List<de.splatgames.aether.nodes.source.LineRemap> remaps = real.lineRemaps(unit.id());
            if (!remaps.isEmpty()) {
                masked.setLineRemaps(added.id(), remaps);
            }
        }
        return masked;
    }

    /**
     * Masks half-open ranges without changing UTF-16 length, line terminators or code-point columns.
     *
     * <p>A range endpoint inside a well-formed surrogate pair is widened to cover the pair. Empty and overlapping
     * ranges are accepted. The input text and range list are not retained.
     *
     * @param text source text to mask
     * @param ranges ranges in UTF-16 coordinates
     * @return masked text of exactly the same UTF-16 length
     * @throws NullPointerException if an argument or range is {@code null}
     * @throws IndexOutOfBoundsException if a range ends beyond the text
     */
    @NotNull
    public static String mask(@NotNull final String text, @NotNull final List<TextRange> ranges) {
        return mask(text, ranges, Cancellation.NONE);
    }

    /**
     * Masks ranges with cooperative cancellation polling.
     *
     * @param text source text to mask
     * @param ranges ranges in UTF-16 coordinates
     * @param cancellation cooperative cancellation token
     * @return masked text of exactly the same UTF-16 length
     * @throws NullPointerException if an argument or range is {@code null}
     * @throws IndexOutOfBoundsException if a range ends beyond the text
     * @throws IllegalStateException if masking changes the UTF-16 length despite the coordinate-preserving algorithm
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static String mask(@NotNull final String text, @NotNull final List<TextRange> ranges,
                               @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(ranges, "ranges");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<TextRange> widened = new ArrayList<>(ranges.size());
        for (int index = 0; index < ranges.size(); index++) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final TextRange range = Objects.requireNonNull(ranges.get(index), "ranges[" + index + ']');
            if (range.end() > text.length()) {
                throw new IndexOutOfBoundsException(
                        "range end " + range.end() + " exceeds text length " + text.length());
            }
            int start = range.start();
            int end = range.end();
            if (start > 0 && start < text.length() && Character.isHighSurrogate(text.charAt(start - 1))
                    && Character.isLowSurrogate(text.charAt(start))) {
                start--;
            }
            if (end > 0 && end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))
                    && Character.isLowSurrogate(text.charAt(end))) {
                end++;
            }
            widened.add(TextRange.of(start, end));
        }
        widened.sort(Comparator.comparingInt(TextRange::start).thenComparingInt(TextRange::end));
        final List<TextRange> merged = merge(widened, cancellation);
        final StringBuilder result = new StringBuilder(text.length());
        int rangeIndex = 0;
        int offset = 0;
        int nextCancellationCheck = 0;
        while (offset < text.length()) {
            if (offset >= nextCancellationCheck) {
                cancellation.checkCancelled();
                nextCancellationCheck = offset > Integer.MAX_VALUE - 1_024
                        ? Integer.MAX_VALUE : offset + 1_024;
            }
            while (rangeIndex < merged.size() && merged.get(rangeIndex).end() <= offset) {
                rangeIndex++;
            }
            final boolean covered = rangeIndex < merged.size() && merged.get(rangeIndex).contains(offset);
            final char current = text.charAt(offset);
            if (!covered || current == '\r' || current == '\n') {
                result.append(current);
                offset++;
            } else if (Character.isHighSurrogate(current) && offset + 1 < text.length()
                    && merged.get(rangeIndex).contains(offset + 1)
                    && Character.isLowSurrogate(text.charAt(offset + 1))) {
                result.appendCodePoint(ASTRAL_MASK);
                offset += 2;
            } else {
                result.append('*');
                offset++;
            }
        }
        if (result.length() != text.length()) {
            throw new IllegalStateException("mask changed UTF-16 length");
        }
        return result.toString();
    }

    /**
     * Coalesces sorted overlapping and touching ranges.
     *
     * @param ranges sorted widened ranges
     * @param cancellation cooperative cancellation token
     * @return mutable-independent merged range sequence
     */
    @NotNull
    private static List<TextRange> merge(@NotNull final List<TextRange> ranges,
                                         @NotNull final Cancellation cancellation) {
        final List<TextRange> merged = new ArrayList<>(ranges.size());
        for (int index = 0; index < ranges.size(); index++) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final TextRange range = ranges.get(index);
            if (range.isEmpty()) {
                continue;
            }
            if (merged.isEmpty()) {
                merged.add(range);
                continue;
            }
            final int lastIndex = merged.size() - 1;
            final TextRange last = merged.get(lastIndex);
            if (range.start() <= last.end()) {
                merged.set(lastIndex, TextRange.of(last.start(), Math.max(last.end(), range.end())));
            } else {
                merged.add(range);
            }
        }
        return merged;
    }
}
