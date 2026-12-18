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

package de.splatgames.aether.xini.store.export;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

/**
 * The outcome of an export: the exported text, or the diagnostics that refused it.
 *
 * <p>An export that is refused produces no text at all, not even a part of it. A refused result carries at least one
 * diagnostic of severity {@link Severity#ERROR}; every diagnostic of the export carries a code of the {@code XINI4100}
 * to {@code XINI4106} block and names key paths, counts and limits, never a value.
 *
 * <p>{@link #toString()} prints the state and the length or the codes, never the text: the text of an export made with
 * {@link XiniExport.Secrets#REVEAL} holds secret values.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniExporter
 * @see ExportSink
 */
@ApiStatus.Experimental
public final class ExportResult {

    /**
     * The text, or {@code null} when refused.
     */
    @Nullable
    private final String text;

    /**
     * The diagnostics; empty when written.
     */
    @NotNull
    private final List<Diagnostic> diagnostics;

    /**
     * Creates one result.
     *
     * @param text the text, or {@code null}
     * @param diagnostics the diagnostics
     */
    private ExportResult(@Nullable final String text, @NotNull final List<Diagnostic> diagnostics) {
        this.text = text;
        this.diagnostics = diagnostics;
    }

    /**
     * Creates the result of a successful export.
     *
     * @param text the exported text
     * @return a written result without diagnostics
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static ExportResult written(@NotNull final String text) {
        return new ExportResult(Objects.requireNonNull(text, "text"), List.of());
    }

    /**
     * Creates the result of a refused export.
     *
     * @param diagnostics the reasons; at least one of them an error
     * @return a refused result
     * @throws NullPointerException if {@code diagnostics} or an element is {@code null}
     * @throws IllegalArgumentException if {@code diagnostics} holds no diagnostic of severity
     *         {@link Severity#ERROR}
     */
    @NotNull
    @Contract("_ -> new")
    public static ExportResult refused(@NotNull final List<Diagnostic> diagnostics) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        final List<Diagnostic> copy = List.copyOf(diagnostics);
        boolean hasError = false;
        for (final Diagnostic diagnostic : copy) {
            if (diagnostic.severity() == Severity.ERROR) {
                hasError = true;
                break;
            }
        }
        if (!hasError) {
            throw new IllegalArgumentException("a refused export needs at least one error diagnostic");
        }
        return new ExportResult(null, copy);
    }

    /**
     * Reports whether the export produced text.
     *
     * @return {@code true} when written, {@code false} when refused
     */
    @Contract(pure = true)
    public boolean isWritten() {
        return this.text != null;
    }

    /**
     * Returns the exported text.
     *
     * <p>The text uses {@code \n} line endings and ends with exactly one line feed. It holds secret values when the
     * export was made with {@link XiniExport.Secrets#REVEAL}.
     *
     * @return the text
     * @throws IllegalStateException if the export was refused
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        if (this.text == null) {
            throw new IllegalStateException("the export was refused: " + this.codes());
        }
        return this.text;
    }

    /**
     * Returns the exported text as UTF-8.
     *
     * @return a new array holding the UTF-8 encoding of {@link #text()}
     * @throws IllegalStateException if the export was refused
     */
    public byte @NotNull [] utf8() {
        return this.text().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Returns the diagnostics of the export.
     *
     * @return the diagnostics in the order of the keys they concern; empty when written
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Diagnostic> diagnostics() {
        return this.diagnostics;
    }

    /**
     * Joins the codes of the diagnostics.
     *
     * @return the codes in order, separated by commas
     */
    @NotNull
    private String codes() {
        final StringBuilder out = new StringBuilder();
        for (final Diagnostic diagnostic : this.diagnostics) {
            if (!out.isEmpty()) {
                out.append(", ");
            }
            out.append(diagnostic.code().id());
        }
        return out.toString();
    }

    /**
     * Describes the state of the result.
     *
     * @return {@code ExportResult[written, length=n]} or {@code ExportResult[refused, codes]}, never the text
     */
    @NotNull
    @Override
    public String toString() {
        if (this.text != null) {
            return "ExportResult[written, length=" + this.text.length() + ']';
        }
        return "ExportResult[refused, " + this.codes() + ']';
    }
}
