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
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Holds edited text and its sorted changes in unchanged-source coordinates.
 *
 * <p>The exact text and replacements may contain secret values. The bounded {@link #toString()} exposes only lengths
 * and a change count. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TreeEdits
 * @see TextChanges
 */
@ApiStatus.Internal
public final class EditedText {

    /**
     * Length of the unchanged source text.
     */
    private final int oldLength;

    /**
     * Exact edited text, which may contain confidential literals.
     */
    @NotNull
    private final String text;

    /**
     * Sorted unmerged changes in unchanged-source coordinates.
     */
    @NotNull
    private final List<TextChange> changes;

    /**
     * Stores one complete edit result after validating its length relation.
     *
     * @param oldLength unchanged source length
     * @param text exact edited text
     * @param changes sorted, non-overlapping changes
     * @throws NullPointerException if {@code text}, {@code changes}, or an element is {@code null}
     * @throws IllegalArgumentException if the source length or change list is invalid, or its computed new length does
     *                                  not equal {@code text.length()}
     */
    EditedText(final int oldLength, @NotNull final String text, @NotNull final List<TextChange> changes) {
        this.text = Objects.requireNonNull(text, "text");
        this.changes = List.copyOf(Objects.requireNonNull(changes, "changes"));
        final long expected = TextChanges.newLength(oldLength, this.changes);
        if (expected != this.text.length()) {
            throw new IllegalArgumentException("edited text length does not match the change list");
        }
        this.oldLength = oldLength;
    }

    /**
     * Returns the unchanged source length.
     *
     * @return non-negative UTF-16 length
     */
    @Contract(pure = true)
    public int oldLength() {
        return this.oldLength;
    }

    /**
     * Returns exact edited text.
     *
     * @return edited text, possibly containing confidential literals
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return this.text;
    }

    /**
     * Returns sorted changes without merging adjacent edits.
     *
     * @return the immutable change list in unchanged-source coordinates
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<TextChange> changes() {
        return this.changes;
    }

    /**
     * Reports whether no edit was applied.
     *
     * @return {@code true} exactly when the change list is empty
     */
    @Contract(pure = true)
    public boolean isUnchanged() {
        return this.changes.isEmpty();
    }

    /**
     * Maps an unchanged source offset into edited coordinates.
     *
     * @param oldOffset non-negative source offset
     * @return mapped offset, or {@code -1} strictly inside a replaced source range
     * @throws IllegalArgumentException if the offset is negative or mapping exceeds the integer range
     */
    @Contract(pure = true)
    public int mapOffset(final int oldOffset) {
        return TextChanges.mapOffset(this.changes, oldOffset);
    }

    /**
     * Returns source length, edited length and change count without any text.
     *
     * @return a bounded description safe for confidential edits
     */
    @NotNull
    @Override
    public String toString() {
        return "EditedText[oldLength=" + this.oldLength + ", newLength=" + this.text.length()
                + ", changes=" + this.changes.size() + ']';
    }
}
