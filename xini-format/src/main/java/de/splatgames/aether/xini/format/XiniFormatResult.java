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

package de.splatgames.aether.xini.format;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Reports formatter output, source edits, XINI diagnostics and the disposition of one request.
 *
 * <p>A refused result and an INI-level result always contain the input text and no edits. A formatted result contains
 * line-aligned, start-sorted, non-overlapping edits whose application transforms the input into {@link #text()}.
 * Diagnostics are ordered by source location, use only {@code XINI} primary codes, and never quote source text in their
 * messages. {@link #toString()} omits both output and diagnostic messages.
 *
 * <h2>Identity and thread safety</h2>
 * Results deliberately retain identity equality. Their strings and defensively copied lists are immutable, and
 * instances are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniFormatter
 */
public final class XiniFormatResult {

    /**
     * Complete formatted or preserved source text.
     */
    @NotNull
    private final String text;

    /**
     * Whether output differs from input.
     */
    private final boolean changed;

    /**
     * Disposition of the formatting request.
     */
    @NotNull
    private final Status status;

    /**
     * Language level used to parse and verify the source.
     */
    @NotNull
    private final XiniLevel level;

    /**
     * Frozen line-aligned edits in input coordinates.
     */
    @NotNull
    private final List<TextEdit> edits;

    /**
     * Frozen XINI diagnostics in location order.
     */
    @NotNull
    private final List<Diagnostic> diagnostics;

    /**
     * Captures one completed formatting request.
     *
     * @param text complete formatted or preserved text
     * @param status disposition of the request
     * @param level effective language level
     * @param edits line-aligned edits in input coordinates
     * @param diagnostics XINI diagnostics in location order
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalArgumentException if a non-formatted status carries edits
     */
    XiniFormatResult(@NotNull final String text, @NotNull final Status status, @NotNull final XiniLevel level,
                     @NotNull final List<TextEdit> edits, @NotNull final List<Diagnostic> diagnostics) {
        this.text = Objects.requireNonNull(text, "text");
        this.status = Objects.requireNonNull(status, "status");
        this.level = Objects.requireNonNull(level, "level");
        this.edits = List.copyOf(Objects.requireNonNull(edits, "edits"));
        this.diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        if (status != Status.FORMATTED && !this.edits.isEmpty()) {
            throw new IllegalArgumentException("only a formatted result can carry edits");
        }
        this.changed = status == Status.FORMATTED;
    }

    /**
     * Returns complete formatted text, or the unchanged input when formatting was kept or refused.
     *
     * @return the immutable complete output
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return this.text;
    }

    /**
     * Reports whether complete output differs from complete input.
     *
     * @return {@code true} exactly when {@link #status()} is {@link Status#FORMATTED}
     */
    @Contract(pure = true)
    public boolean changed() {
        return this.changed;
    }

    /**
     * Returns how the formatting request completed.
     *
     * @return the immutable disposition
     */
    @NotNull
    @Contract(pure = true)
    public Status status() {
        return this.status;
    }

    /**
     * Returns the effective level used to parse and verify the source.
     *
     * @return INI or XINI level
     */
    @NotNull
    @Contract(pure = true)
    public XiniLevel level() {
        return this.level;
    }

    /**
     * Returns line-aligned edits transforming input into {@link #text()}.
     *
     * <p>The list is empty for unchanged, kept and refused results. Edit spans use the source unit of the formatting
     * request and are sorted by start offset without overlap.
     *
     * @return an immutable edit list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<TextEdit> edits() {
        return this.edits;
    }

    /**
     * Returns formatter diagnostics in deterministic source-location order.
     *
     * <p>Every diagnostic has a primary code from the {@code XINI} code space. A causative framework code appears only
     * in a note, and no message contains source text.
     *
     * @return an immutable diagnostic list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Diagnostic> diagnostics() {
        return this.diagnostics;
    }

    /**
     * Reports whether verified formatter output is available or the input was intentionally kept.
     *
     * @return {@code false} exactly for {@link Status#REFUSED}
     */
    @Contract(pure = true)
    public boolean succeeded() {
        return this.status != Status.REFUSED;
    }

    /**
     * Returns status, change state, diagnostic count and output length without source or message text.
     *
     * @return a bounded source-text-free summary
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "XiniFormatResult[status=" + this.status
                + ", changed=" + this.changed
                + ", diagnostics=" + this.diagnostics.size()
                + ", length=" + this.text.length() + ']';
    }

    /**
     * Classifies how one formatter request completed.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Status {
        /**
         * Verified output differs from the input and edits are available.
         */
        FORMATTED,
        /**
         * Verified output is identical to the input.
         */
        UNCHANGED,
        /**
         * Policy retained an INI-level file without attempting layout changes.
         */
        INI_LEVEL_KEPT,
        /**
         * A safety check failed and the input was returned unchanged.
         */
        REFUSED
    }
}
