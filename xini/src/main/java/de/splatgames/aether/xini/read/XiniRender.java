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

package de.splatgames.aether.xini.read;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Selects presentation and output bounds for facade diagnostic rendering.
 *
 * <p>Plain rendering is deterministic ASCII without colour at width 100. Terminal rendering resolves terminal width,
 * glyph and colour capabilities when rendering begins. Source safety is fixed by the operation's rendering plan and
 * cannot be weakened by these options. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniRender {

    /**
     * Default maximum number of rendered diagnostics.
     *
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public static final int DEFAULT_MAX_DIAGNOSTICS = 10_000;

    /**
     * Shared default plain options.
     */
    @NotNull
    private static final XiniRender PLAIN = new XiniRender(false, DEFAULT_MAX_DIAGNOSTICS);

    /**
     * Shared default terminal options.
     */
    @NotNull
    private static final XiniRender TERMINAL = new XiniRender(true, DEFAULT_MAX_DIAGNOSTICS);

    /**
     * Whether terminal capabilities are resolved at render time.
     */
    private final boolean terminal;

    /**
     * Maximum diagnostic blocks to render.
     */
    private final int maxDiagnostics;

    /**
     * Stores validated immutable options.
     *
     * @param terminal terminal-sensitive rendering flag
     * @param maxDiagnostics maximum diagnostic blocks
     * @throws IllegalArgumentException if {@code maxDiagnostics} is outside {@code [1, 10000]}
     */
    private XiniRender(final boolean terminal, final int maxDiagnostics) {
        if (maxDiagnostics < 1 || maxDiagnostics > DEFAULT_MAX_DIAGNOSTICS) {
            throw new IllegalArgumentException(
                    "maxDiagnostics must be between 1 and 10000: " + maxDiagnostics);
        }
        this.terminal = terminal;
        this.maxDiagnostics = maxDiagnostics;
    }

    /**
     * Returns deterministic plain rendering options.
     *
     * @return shared plain options with a 10,000-diagnostic maximum
     */
    @NotNull
    @Contract(pure = true)
    public static XiniRender plain() {
        return PLAIN;
    }

    /**
     * Returns terminal-sensitive rendering options.
     *
     * @return shared terminal options with a 10,000-diagnostic maximum
     */
    @NotNull
    @Contract(pure = true)
    public static XiniRender terminal() {
        return TERMINAL;
    }

    /**
     * Returns an independent copy with another finite diagnostic maximum.
     *
     * @param maximum maximum diagnostic blocks to render
     * @return a new option value preserving the presentation style
     * @throws IllegalArgumentException if {@code maximum} is outside {@code [1, 10000]}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public XiniRender withMaxDiagnostics(
            @Range(from = 1, to = DEFAULT_MAX_DIAGNOSTICS) final int maximum) {
        return new XiniRender(this.terminal, maximum);
    }

    /**
     * Returns the finite diagnostic block maximum.
     *
     * @return a value from one through 10,000
     */
    public @Range(from = 1, to = DEFAULT_MAX_DIAGNOSTICS) int maxDiagnostics() {
        return this.maxDiagnostics;
    }

    /**
     * Reports whether terminal capabilities are requested.
     *
     * @return {@code true} for terminal-sensitive rendering
     */
    public boolean isTerminal() {
        return this.terminal;
    }

    /**
     * Compares presentation style and diagnostic maximum.
     *
     * @param other candidate value
     * @return {@code true} when both options are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final XiniRender render
                && this.terminal == render.terminal
                && this.maxDiagnostics == render.maxDiagnostics);
    }

    /**
     * Hashes presentation style and diagnostic maximum.
     *
     * @return structural hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.terminal, this.maxDiagnostics);
    }

    /**
     * Returns a stable content-free option summary.
     *
     * @return style and diagnostic maximum
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniRender[" + (this.terminal ? "terminal" : "plain") + ", max " + this.maxDiagnostics + ']';
    }
}
