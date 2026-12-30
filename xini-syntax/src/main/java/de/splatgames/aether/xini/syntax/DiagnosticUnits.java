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

package de.splatgames.aether.xini.syntax;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Moves the diagnostics of a parse to another unit with the same text.
 *
 * <p>A parse names one unit only, so every span gets the id of the other unit and keeps its offsets.
 *
 * <h2>Thread safety</h2>
 * The helper is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class DiagnosticUnits {

    /**
     * Prevents construction of the static helper.
     */
    private DiagnosticUnits() {
        throw new AssertionError("no instances");
    }

    /**
     * Moves all diagnostics of a parse.
     *
     * @param diagnostics the diagnostics in their order
     * @param unit id of the other unit
     * @return the moved diagnostics in the same order
     */
    @NotNull
    static DiagnosticList moved(@NotNull final DiagnosticList diagnostics, @NotNull final SourceId unit) {
        if (diagnostics.isEmpty()) {
            return diagnostics;
        }
        final List<Diagnostic> moved = new ArrayList<>(diagnostics.size());
        for (final Diagnostic diagnostic : diagnostics) {
            moved.add(moved(diagnostic, unit));
        }
        return DiagnosticList.of(moved);
    }

    /**
     * Moves one diagnostic with everything that holds a span.
     *
     * @param diagnostic the diagnostic
     * @param unit id of the other unit
     * @return the moved diagnostic
     */
    @NotNull
    private static Diagnostic moved(@NotNull final Diagnostic diagnostic, @NotNull final SourceId unit) {
        final DiagnosticCode code = diagnostic.code();
        Diagnostic.Builder builder = Diagnostic.builder(diagnostic.severity(), diagnostic.message())
                .payload(diagnostic.payload());
        if (code != null) {
            builder = builder.code(code);
        }
        for (final Label label : diagnostic.labels()) {
            builder = builder.label(moved(label, unit));
        }
        for (final Note note : diagnostic.notes()) {
            builder = builder.child(Note.of(note.kind(), note.message(),
                    note.labels().stream().map(label -> moved(label, unit)).toList()));
        }
        for (final Suggestion suggestion : diagnostic.suggestions()) {
            builder = builder.suggest(Suggestion.of(suggestion.message(), suggestion.applicability(),
                    suggestion.edits().stream()
                            .map(edit -> new TextEdit(moved(edit.span(), unit), edit.replacement())).toList())
                    .withStyle(suggestion.style()));
        }
        for (final TraceFrame frame : diagnostic.trace()) {
            final Span span = frame.span();
            builder = builder.trace(new TraceFrame(frame.description(), span == null ? null : moved(span, unit)));
        }
        for (final DiagnosticTag tag : diagnostic.tags()) {
            builder = builder.tag(tag);
        }
        return builder.build().withSeverity(diagnostic.severity()).withCreationSite(diagnostic.creationSite());
    }

    /**
     * Moves one label.
     *
     * @param label the label
     * @param unit id of the other unit
     * @return the moved label
     */
    @NotNull
    private static Label moved(@NotNull final Label label, @NotNull final SourceId unit) {
        return new Label(moved(label.span(), unit), label.message(), label.style());
    }

    /**
     * Moves one span.
     *
     * @param span the span
     * @param unit id of the other unit
     * @return the span with the same offsets
     */
    @NotNull
    private static Span moved(@NotNull final Span span, @NotNull final SourceId unit) {
        return Span.of(unit, span.start(), span.end());
    }
}
