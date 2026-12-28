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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Translates offsets of one real unit into the masked unit in which each secret range became one fixed placeholder.
 *
 * <p>An offset in front of every range stays where it is. An offset behind a range moves by the difference between the
 * length of the range and the length of what replaced it: the placeholder and one line feed for each line break of the
 * range. A span that starts inside a range starts at the placeholder, and one that ends inside a range ends behind the
 * placeholder, so a caret under a secret stands under the placeholder. Instances are immutable and thread-safe.
 *
 * <p>{@link HiddenPlaces#of} rebuilds a diagnostic with moved spans in the same way; both copies walk labels, notes,
 * suggestions and trace frames, and a change to the parts of a diagnostic belongs in both. A suggestion with an edit
 * that reaches into a secret is left out, as its edit would replace the placeholder and not the secret.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class MaskShift {

    /**
     * Real start of each masked range, ascending.
     */
    private final int @NotNull [] starts;

    /**
     * Real exclusive end of each masked range.
     */
    private final int @NotNull [] ends;

    /**
     * Masked start of the placeholder of each range.
     */
    private final int @NotNull [] shown;

    /**
     * Masked length of each range: the placeholder and the line feeds behind it.
     */
    private final int @NotNull [] widths;

    /**
     * Stores the ranges of one unit.
     *
     * @param starts real starts, ascending and disjoint with {@code ends}
     * @param ends real exclusive ends
     * @param shown masked placeholder starts
     * @param widths masked length of each range, the placeholder first
     */
    MaskShift(@NotNull final int @NotNull [] starts, @NotNull final int @NotNull [] ends,
              @NotNull final int @NotNull [] shown, @NotNull final int @NotNull [] widths) {
        this.starts = starts.clone();
        this.ends = ends.clone();
        this.shown = shown.clone();
        this.widths = widths.clone();
    }

    /**
     * Returns the number of masked ranges.
     *
     * @return the count, at least one for a shift that {@link RenderMaps} created
     */
    @Contract(pure = true)
    int count() {
        return this.starts.length;
    }

    /**
     * Returns the real start of one masked range.
     *
     * @param index index of the range
     * @return its real start
     */
    @Contract(pure = true)
    int realStart(final int index) {
        return this.starts[index];
    }

    /**
     * Returns the real exclusive end of one masked range.
     *
     * @param index index of the range
     * @return its real end
     */
    @Contract(pure = true)
    int realEnd(final int index) {
        return this.ends[index];
    }

    /**
     * Returns where a span start is shown.
     *
     * @param offset real offset
     * @return the masked offset; the start of the placeholder for an offset inside a range
     */
    @Contract(pure = true)
    int start(final int offset) {
        final int range = this.last(offset, true);
        if (range < 0) {
            return offset;
        }
        return offset < this.ends[range] ? this.shown[range] : offset - this.ends[range] + this.shown[range]
                + this.widths[range];
    }

    /**
     * Returns where a span end is shown.
     *
     * @param offset real offset
     * @return the masked offset; the end of the placeholder for an offset inside a range
     */
    @Contract(pure = true)
    int end(final int offset) {
        final int range = this.last(offset, false);
        if (range < 0) {
            return offset;
        }
        return offset <= this.ends[range] ? this.shown[range] + XiniValue.MASK.length()
                : offset - this.ends[range] + this.shown[range] + this.widths[range];
    }

    /**
     * Returns where a span is shown.
     *
     * @param span real span of this unit
     * @return the masked span, never turned round
     */
    @NotNull
    Span span(@NotNull final Span span) {
        final int start = this.start(span.start());
        return Span.of(span.unit(), start, Math.max(start, this.end(span.end())));
    }

    /**
     * Returns the last range that begins in front of an offset.
     *
     * @param offset real offset
     * @param inclusive whether a range that begins at the offset counts
     * @return index of the range, or {@code -1}
     */
    @Contract(pure = true)
    private int last(final int offset, final boolean inclusive) {
        final int found = Arrays.binarySearch(this.starts, offset);
        if (found >= 0) {
            return inclusive ? found : found - 1;
        }
        return -found - 2;
    }

    /**
     * Rebuilds a diagnostic whose spans point into masked units.
     *
     * @param source diagnostic in real coordinates
     * @param shifts shift of each masked unit; units without one keep their offsets
     * @return the diagnostic in masked coordinates, or {@code source} itself when no unit is shifted
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    static Diagnostic of(@NotNull final Diagnostic source, @NotNull final Map<SourceId, MaskShift> shifts) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(shifts, "shifts");
        if (shifts.isEmpty()) {
            return source;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(source.code(), source.message());
        for (final Label label : source.labels()) {
            builder.label(moved(label, shifts));
        }
        for (final Note note : source.notes()) {
            final List<Label> labels = new ArrayList<>(note.labels().size());
            for (final Label label : note.labels()) {
                labels.add(moved(label, shifts));
            }
            builder.child(Note.of(note.kind(), note.message(), labels));
        }
        for (final Suggestion suggestion : source.suggestions()) {
            if (suggestion.edits().stream().anyMatch(edit -> touches(edit.span(), shifts))) {
                continue;
            }
            final List<TextEdit> edits = new ArrayList<>(suggestion.edits().size());
            for (final TextEdit edit : suggestion.edits()) {
                edits.add(new TextEdit(moved(edit.span(), shifts), edit.replacement()));
            }
            builder.suggest(Suggestion.of(suggestion.message(), suggestion.applicability(), edits)
                    .withStyle(suggestion.style()));
        }
        for (final TraceFrame frame : source.trace()) {
            final Span span = frame.span();
            builder.trace(new TraceFrame(frame.description(), span == null ? null : moved(span, shifts)));
        }
        source.tags().forEach(builder::tag);
        builder.payload(source.payload());
        return builder.build().withSeverity(source.severity()).withCreationSite(source.creationSite());
    }

    /**
     * Tells whether a span reaches into a masked range of its unit.
     *
     * @param span real span
     * @param shifts shift of each masked unit
     * @return {@code true} when the span overlaps a range
     */
    private static boolean touches(@NotNull final Span span, @NotNull final Map<SourceId, MaskShift> shifts) {
        final MaskShift shift = shifts.get(span.unit());
        if (shift == null) {
            return false;
        }
        for (int index = 0; index < shift.starts.length; index++) {
            final int start = shift.starts[index];
            final int end = shift.ends[index];
            if (span.start() < end && span.end() > start) {
                return true;
            }
        }
        return false;
    }

    /**
     * Moves one label.
     *
     * @param label real label
     * @param shifts shift of each masked unit
     * @return the label in masked coordinates
     */
    @NotNull
    private static Label moved(@NotNull final Label label, @NotNull final Map<SourceId, MaskShift> shifts) {
        return new Label(moved(label.span(), shifts), label.message(), label.style());
    }

    /**
     * Moves one span.
     *
     * @param span real span
     * @param shifts shift of each masked unit
     * @return the span in masked coordinates
     */
    @NotNull
    private static Span moved(@NotNull final Span span, @NotNull final Map<SourceId, MaskShift> shifts) {
        final MaskShift shift = shifts.get(span.unit());
        return shift == null ? span : shift.span(span);
    }
}
