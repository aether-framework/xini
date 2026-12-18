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
package de.splatgames.aether.xini.isolation.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Moves the spans of a worker's diagnostic from the worker's own load into the sources of its task.
 *
 * <p>A span carries only the index of its source within one source map. The worker's load reads the received texts
 * into a map of its own, while the protocol maps spans by the sources of the task; an index of the one map would name
 * another file in the other. Every label therefore moves to the task source of the same file at the same offsets, and
 * a label whose file the task does not hold is dropped. Suggestions and trace frames are dropped: they name edits and
 * frames of the worker's process, not of the host's files.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class GuestDiagnostics {

    /**
     * Prevents instances; every member is static.
     */
    private GuestDiagnostics() {
    }

    /**
     * Rebuilds a diagnostic with its spans in the task's sources.
     *
     * @param diagnostic the diagnostic of the worker's load
     * @param units task sources by the source of the worker's load that holds the same file
     * @return the relocated diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static Diagnostic relocate(@NotNull final Diagnostic diagnostic,
                                      @NotNull final Map<SourceId, SourceUnit> units) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        Objects.requireNonNull(units, "units");
        Diagnostic.Builder builder = Diagnostic.builder(diagnostic.severity(), diagnostic.message())
                .code(diagnostic.code())
                .payload(diagnostic.payload());
        for (final Label label : diagnostic.labels()) {
            final Label moved = move(label, units);
            if (moved != null) {
                builder = builder.label(moved);
            }
        }
        for (final Note note : diagnostic.notes()) {
            final List<Label> labels = new ArrayList<>(note.labels().size());
            for (final Label label : note.labels()) {
                final Label moved = move(label, units);
                if (moved != null) {
                    labels.add(moved);
                }
            }
            builder = builder.child(Note.of(note.kind(), note.message(), labels));
        }
        for (final DiagnosticTag tag : diagnostic.tags()) {
            builder = builder.tag(tag);
        }
        return builder.build();
    }

    /**
     * Moves one label.
     *
     * @param label the label of the worker's load
     * @param units task sources by worker source
     * @return the moved label, or {@code null} when the task holds no such file or the span does not fit
     */
    @Nullable
    private static Label move(@NotNull final Label label, @NotNull final Map<SourceId, SourceUnit> units) {
        final Span span = label.span();
        final SourceUnit unit = units.get(span.unit());
        if (unit == null || span.end() > unit.length()) {
            return null;
        }
        return new Label(unit.span(span.start(), span.end()), label.message(), label.style());
    }
}
