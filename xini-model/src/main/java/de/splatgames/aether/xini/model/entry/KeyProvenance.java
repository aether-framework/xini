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

package de.splatgames.aether.xini.model.entry;

import de.splatgames.aether.xini.model.XiniOrigin;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Associates one declaration occurrence with its public origin and winner state.
 *
 * <p>The occurrence is the zero-based index among occurrences of the same path in rank order. The optional value is the
 * declaration value and may therefore be absent. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class KeyProvenance {

    /**
     * Model declaration.
     */
    @NotNull
    private final Declaration declaration;
    /**
     * Public defining site.
     */
    @NotNull
    private final XiniOrigin origin;
    /**
     * Index among same-path occurrences.
     */
    private final int occurrence;
    /**
     * Whether this occurrence supplies the resolved value.
     */
    private final boolean winner;

    /**
     * Creates one validated provenance value.
     *
     * @param declaration declaration
     * @param origin public origin
     * @param occurrence nonnegative occurrence index
     * @param winner winner flag
     * @throws NullPointerException if a reference is {@code null}
     * @throws IllegalArgumentException if {@code occurrence} is negative
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public KeyProvenance(@NotNull final Declaration declaration, @NotNull final XiniOrigin origin,
                  @Range(from = 0, to = Integer.MAX_VALUE) final int occurrence, final boolean winner) {
        this.declaration = Objects.requireNonNull(declaration, "declaration");
        this.origin = Objects.requireNonNull(origin, "origin");
        if (occurrence < 0) {
            throw new IllegalArgumentException("occurrence must be nonnegative: " + occurrence);
        }
        this.occurrence = occurrence;
        this.winner = winner;
    }

    /**
     * Returns the complete model declaration.
     *
     * @return the declaration
     */
    @NotNull
    public Declaration declaration() { return this.declaration; }
    /**
     * Returns the public defining site.
     *
     * @return the origin
     */
    @NotNull
    public XiniOrigin origin() { return this.origin; }
    /**
     * Returns the zero-based index among same-path occurrences.
     *
     * @return the occurrence index
     */
    public @Range(from = 0, to = Integer.MAX_VALUE) int occurrence() { return this.occurrence; }
    /**
     * Reports whether this occurrence supplies the resolved value.
     *
     * @return the winner flag
     */
    public boolean isWinner() { return this.winner; }
    /**
     * Returns the declaration value.
     *
     * @return the value, or {@code null} for no-value declarations
     */
    @Nullable
    public XiniValue value() { return this.declaration.value(); }

    /**
     * Compares declaration, origin, index and winner state.
     *
     * @param other value to compare
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final KeyProvenance that
                && this.occurrence == that.occurrence && this.winner == that.winner
                && this.declaration.equals(that.declaration) && this.origin.equals(that.origin));
    }

    /**
     * Hashes declaration and occurrence to separate repeated sites.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() { return 31 * this.declaration.hashCode() + this.occurrence; }

    /**
     * Returns origin, occurrence and winner state without a value.
     *
     * @return provenance summary
     */
    @NotNull
    @Override
    public String toString() {
        return "KeyProvenance[" + this.origin + ", #" + this.occurrence + (this.winner ? ", winner]" : "]");
    }
}
