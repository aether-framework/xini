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

package de.splatgames.aether.xini.internal.view;

import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.internal.bridge.ShownCarrier;
import de.splatgames.aether.xini.internal.render.ShownDiagnostic;
import de.splatgames.aether.xini.read.XiniRender;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Implements the serializable scalar facade view of one safely projected diagnostic.
 *
 * <p>The internal projection reference is transient. All public behavior after deserialization uses the retained
 * scalar values, making instances immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DiagnosticView implements XiniDiagnostic, ShownCarrier, Serializable {

    /**
     * Serialization version of the representation that carries the end of the span and the help.
     */
    @Serial
    private static final long serialVersionUID = 2L;

    /**
     * Stable XINI identifier.
     */
    @NotNull
    private final String code;

    /**
     * Public severity.
     */
    @NotNull
    private final Severity severity;

    /**
     * Plain one-line message.
     */
    @NotNull
    private final String message;

    /**
     * Presented source name, or {@code null}.
     */
    @Nullable
    private final String file;

    /**
     * Full source name as the load named it, or {@code null}.
     */
    @Nullable
    private final String resource;

    /**
     * One-based line, or zero.
     */
    private final int line;

    /**
     * One-based code-point column, or zero.
     */
    private final int column;

    /**
     * One-based line where the primary span ends.
     */
    private final int endLine;

    /**
     * One-based code-point column where the primary span ends, exclusive.
     */
    private final int endColumn;

    /**
     * Help of the diagnostic, or {@code null}.
     */
    @Nullable
    private final String help;

    /**
     * Plain safe rendering block.
     */
    @NotNull
    private final String block;

    /**
     * Terminator-free source line of the annotated rendering, or {@code null}.
     */
    @Nullable
    private final String sourceLine;

    /**
     * Note that closes a report with this diagnostic, or {@code null}.
     *
     * @since 0.2.0
     */
    @Nullable
    private final String note;

    /**
     * Live internal rendering projection, absent after deserialization.
     */
    @Nullable
    private final transient ShownDiagnostic shown;

    /**
     * Copies one internal projection into serializable facade values.
     *
     * @param shown safe internal projection
     * @throws NullPointerException if {@code shown} is {@code null}
     */
    public DiagnosticView(@NotNull final ShownDiagnostic shown) {
        this.shown = Objects.requireNonNull(shown, "shown");
        this.code = shown.code();
        this.severity = severity(shown.severity());
        this.message = shown.message();
        this.file = shown.file();
        this.resource = shown.resource();
        this.line = shown.line();
        this.column = shown.column();
        this.endLine = shown.endLine();
        this.endColumn = shown.endColumn();
        this.help = shown.help();
        this.block = shown.block();
        this.sourceLine = shown.sourceLine();
        this.note = shown.note();
    }

    /**
     * Copies internal projections into immutable facade views.
     *
     * @param shown safe internal projections
     * @return immutable facade diagnostics in the same order
     * @throws NullPointerException if {@code shown} or an element is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<XiniDiagnostic> views(@NotNull final List<ShownDiagnostic> shown) {
        Objects.requireNonNull(shown, "shown");
        final List<XiniDiagnostic> views = new ArrayList<>(shown.size());
        for (final ShownDiagnostic diagnostic : shown) {
            views.add(new DiagnosticView(diagnostic));
        }
        return List.copyOf(views);
    }

    /**
     * Renders facade diagnostics through a live plan or their stored plain blocks.
     *
     * @param diagnostics facade diagnostics
     * @param plan live rendering plan, or {@code null} after deserialization
     * @param humanBlocks whether stored blocks use human-layout blank-line separation
     * @param options render options
     * @return complete rendering without a trailing line feed
     * @throws NullPointerException if a required argument or element is {@code null}
     * @throws IllegalStateException if a live plan receives a stored diagnostic without its internal projection
     */
    @NotNull
    public static String render(@NotNull final List<XiniDiagnostic> diagnostics,
                         @Nullable final RenderPlan plan,
                         final boolean humanBlocks,
                         @NotNull final XiniRender options) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(options, "options");
        if (plan != null) {
            final List<ShownDiagnostic> shown = new ArrayList<>(diagnostics.size());
            for (int index = 0; index < diagnostics.size(); index++) {
                final XiniDiagnostic diagnostic = Objects.requireNonNull(
                        diagnostics.get(index), "diagnostics[" + index + ']');
                if (!(diagnostic instanceof final DiagnosticView view) || view.shown == null) {
                    throw new IllegalStateException("a live render plan requires live diagnostic views");
                }
                shown.add(view.shown);
            }
            return plan.render(shown, options.isTerminal(), options.maxDiagnostics());
        }
        final int count = Math.min(diagnostics.size(), options.maxDiagnostics());
        final StringBuilder result = new StringBuilder();
        String note = null;
        for (int index = 0; index < count; index++) {
            if (index > 0) {
                result.append(humanBlocks ? "\n\n" : "\n");
            }
            final XiniDiagnostic diagnostic =
                    Objects.requireNonNull(diagnostics.get(index), "diagnostics[" + index + ']');
            result.append(diagnostic.render());
            if (note == null && diagnostic instanceof final DiagnosticView view) {
                note = view.note;
            }
        }
        return RenderPlan.close(result.toString(), "diagnostic", diagnostics.size() - count, note);
    }

    /**
     * Returns the stable code identifier.
     *
     * @return XINI code
     */
    @NotNull
    @Override
    public String code() {
        return this.code;
    }

    /**
     * Returns the public severity.
     *
     * @return mapped severity
     */
    @NotNull
    @Override
    public Severity severity() {
        return this.severity;
    }

    /**
     * Returns the one-line message.
     *
     * @return plain message
     */
    @NotNull
    @Override
    public String message() {
        return this.message;
    }

    /**
     * Returns the presented source name.
     *
     * @return bounded source name, or {@code null}
     */
    @Nullable
    @Override
    public String file() {
        return this.file;
    }

    /**
     * Returns the full source name.
     *
     * @return the name as the load gave it, never cut, or {@code null}
     */
    @Nullable
    @Override
    public String resource() {
        return this.resource;
    }

    /**
     * Returns the one-based line.
     *
     * @return positive line, or zero
     */
    @Override
    public int line() {
        return this.line;
    }

    /**
     * Returns the one-based code-point column.
     *
     * @return positive column, or zero
     */
    @Override
    public int column() {
        return this.column;
    }

    /**
     * Returns the source line of the annotated rendering.
     *
     * @return terminator-free line, or {@code null} when the plan printed no source excerpt
     */
    @Nullable
    @Override
    public String sourceLine() {
        return this.sourceLine;
    }

    /**
     * Returns the one-based line where the primary span ends.
     *
     * @return line at or after the start line, or zero
     */
    @Override
    public int endLine() {
        return this.endLine;
    }

    /**
     * Returns the one-based code-point column where the primary span ends, exclusive.
     *
     * @return positive column, or zero
     */
    @Override
    public int endColumn() {
        return this.endColumn;
    }

    /**
     * Returns the help of the diagnostic.
     *
     * @return help text, or {@code null}
     */
    @Nullable
    @Override
    public String help() {
        return this.help;
    }

    /**
     * Returns the stored safe rendering block.
     *
     * @return plain block without a trailing line feed
     */
    @NotNull
    @Override
    public String render() {
        return this.block;
    }

    /**
     * Returns the live internal projection when available.
     *
     * @return internal projection, or {@code null} after deserialization
     */
    @Nullable
    @Override
    public ShownDiagnostic shown() {
        return this.shown;
    }

    /**
     * Compares all retained facade values structurally.
     *
     * @param other candidate value
     * @return {@code true} when every retained value is equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final DiagnosticView view
                && this.line == view.line
                && this.column == view.column
                && this.endLine == view.endLine
                && this.endColumn == view.endColumn
                && Objects.equals(this.help, view.help)
                && this.code.equals(view.code)
                && this.severity == view.severity
                && this.message.equals(view.message)
                && Objects.equals(this.file, view.file)
                && Objects.equals(this.resource, view.resource)
                && this.block.equals(view.block)
                && Objects.equals(this.sourceLine, view.sourceLine)
                && Objects.equals(this.note, view.note));
    }

    /**
     * Hashes all retained facade values.
     *
     * @return structural hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.code, this.severity, this.message, this.file, this.resource, this.line, this.column,
                this.endLine, this.endColumn, this.help, this.block, this.sourceLine, this.note);
    }

    /**
     * Reads one view and refuses a location that does not describe a span.
     *
     * <p>A located view has positive coordinates and ends at or after its start; a locationless one has all
     * coordinates zero. A stream that says otherwise was not written by a diagnostic view.
     *
     * @param input stream being read
     * @throws IOException if the stream cannot be read
     * @throws ClassNotFoundException if a class of the stream is missing
     * @throws InvalidObjectException if the coordinates are inconsistent
     */
    @Serial
    private void readObject(@NotNull final ObjectInputStream input) throws IOException, ClassNotFoundException {
        input.defaultReadObject();
        final boolean located = this.file != null;
        final boolean valid = this.line >= 0 && this.column >= 0 && this.endLine >= 0 && this.endColumn >= 0
                && (located
                ? this.line > 0 && this.column > 0 && this.endLine > 0 && this.endColumn > 0
                && (this.endLine > this.line || (this.endLine == this.line && this.endColumn >= this.column))
                : this.line == 0 && this.column == 0 && this.endLine == 0 && this.endColumn == 0);
        if (!valid) {
            throw new InvalidObjectException("the end of a diagnostic's span lies before its start");
        }
    }

    /**
     * Returns the compact diagnostic summary without source contents.
     *
     * @return one-line severity, code, message and optional location
     */
    @NotNull
    @Override
    public String toString() {
        final String location = this.file == null ? ""
                : " (" + this.file + ':' + this.line + ':' + this.column + ')';
        return label(this.severity) + '[' + this.code + "]: " + this.message + location;
    }

    /**
     * Maps a framework severity to the closed facade classification.
     *
     * @param severity framework severity
     * @return facade severity
     */
    @NotNull
    private static Severity severity(@NotNull final de.splatgames.aether.nodes.diagnostic.Severity severity) {
        return switch (severity) {
            case ERROR -> Severity.ERROR;
            case WARNING -> Severity.WARNING;
            case INFO, HINT -> Severity.NOTE;
            case BUG -> Severity.BUG;
        };
    }

    /**
     * Returns the stable lower-case summary label.
     *
     * @param severity facade severity
     * @return header label
     */
    @NotNull
    private static String label(@NotNull final Severity severity) {
        return switch (severity) {
            case ERROR -> "error";
            case WARNING -> "warning";
            case NOTE -> "note";
            case BUG -> "internal error";
        };
    }
}
