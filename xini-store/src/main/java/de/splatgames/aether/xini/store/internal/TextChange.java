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

package de.splatgames.aether.xini.store.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes one replacement in UTF-16 coordinates of an unchanged source text.
 *
 * <p>The replacement text is retained but omitted from {@link #toString()}, because it may spell a secret value.
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextChanges
 */
@ApiStatus.Internal
public final class TextChange {

    /**
     * Inclusive start in the source text.
     */
    private final int offset;

    /**
     * Number of source UTF-16 units replaced.
     */
    private final int length;

    /**
     * Replacement text, which may contain confidential data.
     */
    @NotNull
    private final String replacement;

    /**
     * Stores one validated replacement.
     *
     * @param offset inclusive source offset
     * @param length number of replaced source units
     * @param replacement replacement text
     */
    private TextChange(final int offset, final int length, @NotNull final String replacement) {
        this.offset = offset;
        this.length = length;
        this.replacement = replacement;
    }

    /**
     * Creates one non-empty source change.
     *
     * @param offset inclusive UTF-16 source offset
     * @param length number of source units replaced
     * @param replacement replacement text, possibly empty
     * @return a new immutable change
     * @throws NullPointerException if {@code replacement} is {@code null}
     * @throws IllegalArgumentException if either number is negative, the end overflows, or both changed spans are empty
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static TextChange of(@Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                @Range(from = 0, to = Integer.MAX_VALUE) final int length,
                                @NotNull final String replacement) {
        Objects.requireNonNull(replacement, "replacement");
        if (offset < 0) {
            throw new IllegalArgumentException("offset must not be negative: " + offset);
        }
        if (length < 0) {
            throw new IllegalArgumentException("length must not be negative: " + length);
        }
        if ((long) offset + length > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("offset plus length exceeds the UTF-16 range");
        }
        if (length == 0 && replacement.isEmpty()) {
            throw new IllegalArgumentException("a change must insert, delete, or replace text");
        }
        return new TextChange(offset, length, replacement);
    }

    /**
     * Returns the inclusive source start.
     *
     * @return the non-negative UTF-16 offset
     */
    @Contract(pure = true)
    public int offset() {
        return this.offset;
    }

    /**
     * Returns the number of source units replaced.
     *
     * @return the non-negative UTF-16 length
     */
    @Contract(pure = true)
    public int length() {
        return this.length;
    }

    /**
     * Returns the exclusive source end.
     *
     * @return {@link #offset()} plus {@link #length()}
     */
    @Contract(pure = true)
    public int end() {
        return this.offset + this.length;
    }

    /**
     * Returns the exact replacement text.
     *
     * @return the retained replacement, possibly empty and possibly confidential
     */
    @NotNull
    @Contract(pure = true)
    public String replacement() {
        return this.replacement;
    }

    /**
     * Reports whether no source character is replaced.
     *
     * @return {@code true} exactly when the source length is zero
     */
    @Contract(pure = true)
    public boolean isInsertion() {
        return this.length == 0;
    }

    /**
     * Reports whether the replacement contributes no character.
     *
     * @return {@code true} exactly when the replacement is empty
     */
    @Contract(pure = true)
    public boolean isDeletion() {
        return this.replacement.isEmpty();
    }

    /**
     * Returns the change in text length.
     *
     * @return replacement length minus source length
     */
    @Contract(pure = true)
    public int delta() {
        return this.replacement.length() - this.length;
    }

    /**
     * Compares source coordinates and exact replacement text.
     *
     * @param other candidate value
     * @return {@code true} when all three properties are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof TextChange change
                && this.offset == change.offset && this.length == change.length
                && this.replacement.equals(change.replacement));
    }

    /**
     * Returns the deterministic structural hash.
     *
     * @return hash of source offset, source length and replacement text
     */
    @Override
    public int hashCode() {
        return 31 * (31 * this.offset + this.length) + this.replacement.hashCode();
    }

    /**
     * Returns coordinates and replacement length without replacement text.
     *
     * @return a bounded description safe for confidential replacement text
     */
    @NotNull
    @Override
    public String toString() {
        return "TextChange[offset=" + this.offset + ", length=" + this.length
                + ", replacement=" + this.replacement.length() + " chars]";
    }
}
