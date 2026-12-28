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
import de.splatgames.aether.nodes.source.LineRemap;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceOrigin;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Builds source-map lineages in which every secret range is replaced by one fixed placeholder.
 *
 * <p>The placeholder is {@link XiniValue#MASK}, the same for every secret whatever its length, its line terminators or
 * its characters, so a masked source line tells neither how long a secret is nor how many lines it spans. A secret
 * that spans several lines becomes one placeholder on the line where it begins; a line remap then gives the lines
 * behind it the numbers they have in the real file. Offsets behind a placeholder move, and {@link MaskShift} translates
 * the spans of a diagnostic into the masked lineage.
 *
 * <p>The replay accepts only gap-free lineages made of root and included units. Every replayed id is checked. The
 * class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RenderMaps {

    /**
     * Prevents construction of the static masking utility.
     *
     * @throws AssertionError always
     */
    private RenderMaps() {
        throw new AssertionError("no instances");
    }

    /**
     * Holds a masked lineage and the shift of each masked unit.
     *
     * @param map masked lineage
     * @param shifts shift of each unit with at least one masked range
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Replay(@NotNull SourceMap map, @NotNull Map<SourceId, MaskShift> shifts) {

        /**
         * Copies the shifts.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Replay {
            Objects.requireNonNull(map, "map");
            shifts = Map.copyOf(shifts);
        }
    }

    /**
     * Replays one source lineage while replacing the supplied per-unit ranges.
     *
     * <p>Units without ranges retain the exact {@link SourceText} instance. A {@code null} result means that replay
     * could not rebuild the lineage and callers must not render source excerpts from the returned data.
     *
     * @param real complete real source lineage
     * @param ranges secret spans grouped by source id
     * @return the masked lineage, or {@code null} when replay is refused
     * @throws NullPointerException if an argument, key, list or span is {@code null}
     */
    @Nullable
    static Replay replay(@NotNull final SourceMap real, @NotNull final Map<SourceId, List<Span>> ranges) {
        return replay(real, ranges, Cancellation.NONE);
    }

    /**
     * Replays one source lineage with cooperative cancellation polling.
     *
     * @param real complete real source lineage
     * @param ranges secret spans grouped by source id
     * @param cancellation cooperative cancellation token
     * @return the masked lineage, or {@code null} when replay is refused
     * @throws NullPointerException if an argument, key, list or span is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    static Replay replay(@NotNull final SourceMap real,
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
        final Map<SourceId, MaskShift> shifts = new HashMap<>();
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
            final Masking masking = textRanges.isEmpty() ? null
                    : masking(sourceText.asString(), textRanges, cancellation);
            final SourceText replayText = masking == null || masking.shift() == null ? sourceText
                    : SourceText.of(sourceText.name(), masking.text(), sourceText.bomLength());
            final SourceUnit added;
            if (unit.origin() instanceof SourceOrigin.Root) {
                added = masked.addRoot(replayText, unit.resource());
            } else if (unit.origin() instanceof final SourceOrigin.Included included && unit.resource() != null) {
                final Span directive = included.directive();
                final MaskShift parent = shifts.get(directive.unit());
                added = masked.addIncluded(parent == null ? directive : parent.span(directive), replayText,
                        unit.resource());
            } else {
                return null;
            }
            if (!added.id().equals(unit.id()) || added.length() != replayText.length()) {
                return null;
            }
            final List<LineRemap> remaps = remaps(real.lineRemaps(unit.id()), sourceText, masking);
            if (remaps == null) {
                return null;
            }
            if (!remaps.isEmpty()) {
                masked.setLineRemaps(added.id(), remaps);
            }
            if (masking != null && masking.shift() != null) {
                shifts.put(unit.id(), masking.shift());
            }
        }
        return new Replay(masked, shifts);
    }

    /**
     * Returns the line remaps of a masked unit.
     *
     * <p>The remaps of a unit without a placeholder that spans lines are its real remaps, moved behind the placeholders
     * in front of them. A placeholder that stands for several lines adds a remap that gives the next line its real
     * number. Both together cannot be combined safely, so a unit with real remaps and such a placeholder is refused.
     *
     * @param real remaps of the real unit
     * @param text real text of the unit
     * @param masking masking of the unit, or {@code null} when nothing in it is masked
     * @return the remaps, or {@code null} when the unit is refused
     */
    @Nullable
    private static List<LineRemap> remaps(@NotNull final List<LineRemap> real, @NotNull final SourceText text,
                                          @Nullable final Masking masking) {
        final MaskShift shift = masking == null ? null : masking.shift();
        if (shift == null) {
            return real;
        }
        final List<LineRemap> collapsed = new ArrayList<>();
        final LineMap lines = text.lines();
        for (int index = 0; index < shift.count(); index++) {
            final int last = lines.lineOf(shift.realEnd(index));
            // the line behind the placeholder is the real line behind the end of the range, one-based
            if (last != lines.lineOf(shift.realStart(index))) {
                collapsed.add(new LineRemap(shift.start(shift.realStart(index)), last + 2, null));
            }
        }
        if (collapsed.isEmpty()) {
            final List<LineRemap> moved = new ArrayList<>(real.size());
            for (final LineRemap remap : real) {
                moved.add(new LineRemap(shift.start(remap.offset()), remap.presentedLine(), remap.presentedName()));
            }
            return moved;
        }
        return real.isEmpty() ? collapsed : null;
    }

    /**
     * Replaces half-open ranges with one fixed placeholder each.
     *
     * <p>A range endpoint inside a well-formed surrogate pair is widened to cover the pair. Empty ranges are ignored;
     * overlapping and touching ranges become one placeholder. The input text and range list are not retained.
     *
     * @param text source text to mask
     * @param ranges ranges in UTF-16 coordinates
     * @return the masked text
     * @throws NullPointerException if an argument or range is {@code null}
     * @throws IndexOutOfBoundsException if a range ends beyond the text
     */
    @NotNull
    public static String mask(@NotNull final String text, @NotNull final List<TextRange> ranges) {
        return masking(text, ranges, Cancellation.NONE).text();
    }

    /**
     * The result of masking one text.
     *
     * @param text masked text
     * @param shift offset translation, or {@code null} when no range was masked
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Masking(@NotNull String text, @Nullable MaskShift shift) {
    }

    /**
     * Masks ranges with cooperative cancellation polling.
     *
     * @param text source text to mask
     * @param ranges ranges in UTF-16 coordinates
     * @param cancellation cooperative cancellation token
     * @return the masked text and its offset translation
     * @throws NullPointerException if an argument or range is {@code null}
     * @throws IndexOutOfBoundsException if a range ends beyond the text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    private static Masking masking(@NotNull final String text, @NotNull final List<TextRange> ranges,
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
        if (merged.isEmpty()) {
            return new Masking(text, null);
        }
        final String placeholder = XiniValue.MASK;
        final int[] starts = new int[merged.size()];
        final int[] ends = new int[merged.size()];
        final int[] shown = new int[merged.size()];
        final StringBuilder result = new StringBuilder(text.length());
        int offset = 0;
        for (int index = 0; index < merged.size(); index++) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final TextRange range = merged.get(index);
            result.append(text, offset, range.start());
            starts[index] = range.start();
            ends[index] = range.end();
            shown[index] = result.length();
            result.append(placeholder);
            offset = range.end();
        }
        result.append(text, offset, text.length());
        return new Masking(result.toString(), new MaskShift(starts, ends, shown, placeholder.length()));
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
