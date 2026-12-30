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

package de.splatgames.aether.xini.host;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.render.DiagnosticRenderer;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.internal.bridge.ShownCarrier;
import de.splatgames.aether.xini.internal.render.ShownDiagnostic;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Hands out the framework diagnostics behind facade diagnostics, and renders them with a renderer of the host.
 *
 * <p>The facade reports diagnostics as {@link XiniDiagnostic}s: in load, reload, save, edit and binding results, in
 * every {@link de.splatgames.aether.xini.exception.XiniException}, in the warnings of a snapshot. A tool that works
 * with Aether Nodes passes such a list here and receives the framework's {@link DiagnosticList} with codes, spans,
 * labels, notes and suggestions, or a rendering by its own {@link DiagnosticRenderer}.
 *
 * <h2>What the host sees</h2>
 * The framework diagnostics are the shown ones, never the originals: a message, label or note that would quote the
 * value of a {@code secret} key carries {@code ***} instead, exactly as in the facade's own rendering. A renderer of
 * the host receives the same masked source lines the facade renders: for a configuration whose secrets can be masked
 * in place the masked copy of its sources, for one without secrets its sources. When the facade renders a load
 * without source lines, because a secret might otherwise be shown, a host renderer gets an empty source map and
 * prints the locations as unknown sources, and the spans of such diagnostics point at the start of their unit. The
 * real sources of a secret-bearing load never leave the facade.
 *
 * <p>The spans of a masked load are offsets into that masked copy, in which each secret value is the placeholder
 * {@code ***} followed by one empty line for each line it spans; they are not offsets into the file. Line numbers
 * resolved through the masked copy are those of the file, columns are those of the file up to the first secret of a
 * line, and a span that touches a secret is empty at the start of its value. {@link #diagnostics(List)} returns the
 * same spans as {@link #render(List, DiagnosticRenderer)} renders.
 *
 * <h2>Contract</h2>
 * Only diagnostics that XINI created in this process are accepted. A diagnostic of another implementation, or one
 * that was serialised and read back, has no framework diagnostic behind it; either is a programming error and ends
 * the call with {@link IllegalArgumentException} before anything else happens. Every method keeps the order of the
 * list and accepts an empty list.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe. {@link #render(List, DiagnosticRenderer)} calls the renderer on the calling thread;
 * whether that is safe for a shared renderer is the renderer's contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniHostOptions
 */
@ApiStatus.Experimental
public final class XiniHost {

    /**
     * Prevents instances; every member is static.
     */
    private XiniHost() {
    }

    /**
     * Returns the framework diagnostics behind the diagnostics of a result, an exception or a snapshot.
     *
     * @param diagnostics facade diagnostics created by XINI in this process
     * @return the shown framework diagnostics in the same order, with the spans of a masked load in the coordinates of
     *         its masked sources and those of a report without source lines with every place at the start of its unit;
     *         empty for an empty list
     * @throws NullPointerException if {@code diagnostics} or an element is {@code null}
     * @throws IllegalArgumentException if an element did not come from XINI or was deserialised
     */
    @NotNull
    @Contract(pure = true)
    public static DiagnosticList diagnostics(@NotNull final List<XiniDiagnostic> diagnostics) {
        final List<ShownDiagnostic> shown = shown(diagnostics);
        final List<Diagnostic> result = new ArrayList<>(shown.size());
        for (final ShownDiagnostic diagnostic : shown) {
            // without sources an offset resolves to nothing and only tells how much text stands in front of it
            result.add(diagnostic.hostSources() == null ? withoutOffsets(diagnostic.shown()) : diagnostic.hostShown());
        }
        return DiagnosticList.of(result);
    }

    /**
     * Renders diagnostics with a renderer of the host.
     *
     * <p>Each diagnostic is rendered on its own against the source map described in the type comment, in list order,
     * and the renderings are joined as the renderer writes them, every one with its terminating line feed. When a
     * message is shortened because a file may contain a secret, the last diagnostic carries a note that says so, which
     * a renderer shows as it shows any note. An exception of the renderer propagates; an {@link java.io.IOException}
     * it reports arrives as {@link java.io.UncheckedIOException}.
     *
     * @param diagnostics facade diagnostics created by XINI in this process
     * @param renderer renderer of the host
     * @return the complete rendering, the empty string for an empty list
     * @throws NullPointerException if an argument or an element is {@code null}
     * @throws IllegalArgumentException if an element did not come from XINI or was deserialised
     */
    @NotNull
    @Blocking
    public static String render(@NotNull final List<XiniDiagnostic> diagnostics,
                                @NotNull final DiagnosticRenderer renderer) {
        final List<ShownDiagnostic> shown = shown(diagnostics);
        Objects.requireNonNull(renderer, "renderer");
        final String note = closingNote(diagnostics);
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < shown.size(); index++) {
            final ShownDiagnostic diagnostic = shown.get(index);
            final SourceMap sources = diagnostic.hostSources();
            final Diagnostic complete = note == null || index < shown.size() - 1 ? diagnostic.hostShown()
                    : diagnostic.hostShown().withNote(Note.note(note));
            // without sources an offset resolves to nothing and only tells how much text stands in front of it
            final Diagnostic rendered = sources == null ? withoutOffsets(complete) : complete;
            result.append(renderer.renderToString(DiagnosticList.of(List.of(rendered)),
                    sources == null ? SourceMap.create() : sources));
        }
        return result.toString();
    }

    /**
     * Returns a diagnostic whose labels all point at the start of their unit.
     *
     * @param diagnostic diagnostic that is rendered without sources
     * @return the diagnostic without offsets
     * @since 0.2.0
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    private static Diagnostic withoutOffsets(@NotNull final Diagnostic diagnostic) {
        final Diagnostic.Builder builder = Diagnostic.builder(diagnostic.code(), diagnostic.message());
        for (final Label label : diagnostic.labels()) {
            builder.label(atStart(label));
        }
        for (final Note note : diagnostic.notes()) {
            builder.child(Note.of(note.kind(), note.message(), note.labels().stream().map(XiniHost::atStart)
                    .toList()));
        }
        diagnostic.tags().forEach(builder::tag);
        builder.payload(diagnostic.payload());
        return builder.build().withSeverity(diagnostic.severity());
    }

    /**
     * Returns a label at the start of its unit.
     *
     * @param label label
     * @return the moved label
     * @since 0.2.0
     */
    @NotNull
    private static Label atStart(@NotNull final Label label) {
        return new Label(Span.of(label.span().unit(), 0, 0), label.message(), label.style());
    }

    /**
     * Returns the note that a report of these diagnostics ends with, for a host that renders them in its own form.
     *
     * <p>A load whose files may contain a {@code secret} value shows its messages shortened, and a report of such
     * diagnostics says so once, in a closing note. {@link #render(List, DiagnosticRenderer)} attaches this note to the
     * last diagnostic; a host that prints the diagnostics of {@link #diagnostics(List)} itself prints the note once
     * after them, or on the diagnostic it shows last. The text is English prose meant for a reader; its wording is not
     * part of the contract and a program must not parse it.
     *
     * @param diagnostics facade diagnostics created by XINI in this process
     * @return the text of the note, or {@code null} when no message of the list is shortened, which includes an empty
     *         list
     * @throws NullPointerException if {@code diagnostics} or an element is {@code null}
     * @throws IllegalArgumentException if an element did not come from XINI or was deserialised
     * @since 0.2.0
     */
    @Nullable
    @Contract(pure = true)
    public static String closingNote(@NotNull final List<XiniDiagnostic> diagnostics) {
        for (final ShownDiagnostic diagnostic : shown(diagnostics)) {
            if (diagnostic.note() != null) {
                return diagnostic.note();
            }
        }
        return null;
    }

    /**
     * Reads the internal projection behind every facade diagnostic.
     *
     * <p>Every element is checked before the caller does anything with the first one, so a refused list has no
     * partial effect.
     *
     * @param diagnostics facade diagnostics
     * @return the projections in list order
     * @throws NullPointerException if {@code diagnostics} or an element is {@code null}
     * @throws IllegalArgumentException if an element did not come from XINI or was deserialised
     */
    @NotNull
    private static List<ShownDiagnostic> shown(@NotNull final List<XiniDiagnostic> diagnostics) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        final List<ShownDiagnostic> result = new ArrayList<>(diagnostics.size());
        for (int index = 0; index < diagnostics.size(); index++) {
            final XiniDiagnostic diagnostic = Objects.requireNonNull(diagnostics.get(index),
                    "diagnostics[" + index + ']');
            final ShownDiagnostic shown = diagnostic instanceof final ShownCarrier carrier ? carrier.shown() : null;
            if (shown == null) {
                throw new IllegalArgumentException("diagnostics[" + index + "] did not come from XINI in this "
                        + "process, or it was deserialised; only XINI's own diagnostics have a framework diagnostic");
            }
            result.add(shown);
        }
        return result;
    }
}
