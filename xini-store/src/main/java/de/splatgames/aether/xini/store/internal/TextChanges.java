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

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Applies and maps sorted, non-overlapping {@link TextChange} values.
 *
 * <p>Changes use coordinates of the unchanged source. Consecutive changes are ordered when the previous exclusive end
 * does not exceed the next start. Insertions may therefore share an offset and are applied in list order. Operations
 * are deterministic and the class has no state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EditedText
 */
@ApiStatus.Internal
public final class TextChanges {

    /**
     * Number of processed changes between cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Prevents construction of the stateless namespace.
     */
    private TextChanges() {
        throw new AssertionError("no instances");
    }

    /**
     * Applies changes without a cancellation request.
     *
     * @param text unchanged source text
     * @param changes sorted, non-overlapping changes in source coordinates
     * @return exact edited text
     * @throws NullPointerException if an argument or change is {@code null}
     * @throws IllegalArgumentException if the changes are unordered, overlap, exceed the text, split a surrogate pair
     *                                  or CRLF terminator, or produce a text longer than {@link Integer#MAX_VALUE}
     */
    @NotNull
    public static String apply(@NotNull final CharSequence text, @NotNull final List<TextChange> changes) {
        return apply(text, changes, Cancellation.NONE);
    }

    /**
     * Applies changes in one pass with bounded cancellation checks.
     *
     * <p>The result length is validated before its single exactly sized builder is allocated. Cancellation is checked
     * after every 1,024 changes and propagates without retaining a partial result.
     *
     * @param text unchanged source text
     * @param changes sorted, non-overlapping changes in source coordinates
     * @param cancellation cooperative cancellation token
     * @return exact edited text
     * @throws NullPointerException if an argument or change is {@code null}
     * @throws IllegalArgumentException if the changes are unordered, overlap, exceed the text, split a surrogate pair
     *                                  or CRLF terminator, or produce a text longer than {@link Integer#MAX_VALUE}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static String apply(@NotNull final CharSequence text, @NotNull final List<TextChange> changes,
                               @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(changes, "changes");
        Objects.requireNonNull(cancellation, "cancellation");
        final long length = checkedNewLength(text.length(), changes);
        if (length > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("edited text exceeds the maximum UTF-16 length");
        }
        if (changes.isEmpty()) {
            return text.toString();
        }
        final StringBuilder result = new StringBuilder((int) length);
        int copiedUntil = 0;
        for (int index = 0; index < changes.size(); index++) {
            if ((index + 1) % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final TextChange change = changes.get(index);
            if (change.end() > text.length()) {
                throw new IllegalArgumentException("change " + index + " ends at " + change.end()
                        + " behind text length " + text.length());
            }
            requireBoundary(text, change.offset(), index);
            requireBoundary(text, change.end(), index);
            result.append(text, copiedUntil, change.offset());
            result.append(change.replacement());
            copiedUntil = change.end();
        }
        result.append(text, copiedUntil, text.length());
        return result.toString();
    }

    /**
     * Computes the edited length while validating change order.
     *
     * @param oldLength non-negative source length
     * @param changes sorted, non-overlapping changes
     * @return edited length as a non-negative {@code long}
     * @throws NullPointerException if {@code changes} or an element is {@code null}
     * @throws IllegalArgumentException if {@code oldLength} is negative, changes are unordered or overlap, a change
     *                                  ends
     *                                  beyond {@code oldLength}, or arithmetic produces an invalid length
     */
    @Contract(pure = true)
    public static long newLength(final int oldLength, @NotNull final List<TextChange> changes) {
        if (oldLength < 0) {
            throw new IllegalArgumentException("oldLength must not be negative: " + oldLength);
        }
        return checkedNewLength(oldLength, Objects.requireNonNull(changes, "changes"));
    }

    /**
     * Maps an unchanged source offset into edited coordinates.
     *
     * <p>An insertion at the offset counts as preceding it. A source offset strictly inside a replaced range maps to
     * {@code -1}. The operation is linear in the number of changes.
     *
     * @param changes sorted, non-overlapping source changes
     * @param oldOffset non-negative source offset
     * @return mapped edited offset, or {@code -1} inside a replaced range
     * @throws NullPointerException if {@code changes} or an element is {@code null}
     * @throws IllegalArgumentException if the offset is negative, changes are unordered or overlap, or the mapped
     *                                  offset
     *                                  exceeds the integer range
     */
    @Contract(pure = true)
    public static int mapOffset(@NotNull final List<TextChange> changes, final int oldOffset) {
        Objects.requireNonNull(changes, "changes");
        if (oldOffset < 0) {
            throw new IllegalArgumentException("oldOffset must not be negative: " + oldOffset);
        }
        validateOrder(changes);
        long mapped = oldOffset;
        for (final TextChange change : changes) {
            if (change.offset() < oldOffset && oldOffset < change.end()) {
                return -1;
            }
            if (change.end() <= oldOffset) {
                mapped += change.delta();
            } else if (change.offset() > oldOffset) {
                break;
            }
        }
        if (mapped < 0 || mapped > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("mapped offset exceeds the UTF-16 range");
        }
        return (int) mapped;
    }

    /**
     * Computes a source-relative length after validating every change.
     *
     * @param oldLength source length
     * @param changes supplied changes
     * @return resulting length
     * @throws IllegalArgumentException if order, bounds or resulting length is invalid
     */
    private static long checkedNewLength(final int oldLength, @NotNull final List<TextChange> changes) {
        validateOrder(changes);
        long result = oldLength;
        for (int index = 0; index < changes.size(); index++) {
            final TextChange change = changes.get(index);
            if (change.end() > oldLength) {
                throw new IllegalArgumentException("change " + index + " ends at " + change.end()
                        + " behind text length " + oldLength);
            }
            result += change.delta();
        }
        if (result < 0) {
            throw new IllegalArgumentException("edited text length is negative");
        }
        return result;
    }

    /**
     * Validates source-coordinate ordering without reading replacement contents.
     *
     * @param changes candidate ordered list
     * @throws NullPointerException if an element is {@code null}
     * @throws IllegalArgumentException if a change starts before its predecessor ends
     */
    private static void validateOrder(@NotNull final List<TextChange> changes) {
        int previousEnd = 0;
        for (int index = 0; index < changes.size(); index++) {
            final TextChange change = Objects.requireNonNull(changes.get(index),
                    "changes contains null at index " + index);
            if (index > 0 && previousEnd > change.offset()) {
                throw new IllegalArgumentException("change " + index + " starts at " + change.offset()
                        + " before previous end " + previousEnd);
            }
            previousEnd = change.end();
        }
    }

    /**
     * Rejects a boundary that divides one indivisible source sequence.
     *
     * @param text source text
     * @param offset candidate boundary
     * @param changeIndex index used in a bounded failure message
     * @throws IllegalArgumentException if the boundary divides a surrogate pair or CRLF terminator
     */
    private static void requireBoundary(@NotNull final CharSequence text, final int offset, final int changeIndex) {
        if (offset <= 0 || offset >= text.length()) {
            return;
        }
        final char before = text.charAt(offset - 1);
        final char after = text.charAt(offset);
        if (Character.isHighSurrogate(before) && Character.isLowSurrogate(after)) {
            throw new IllegalArgumentException("change " + changeIndex + " has a boundary at " + offset
                    + " inside a surrogate pair");
        }
        if (before == '\r' && after == '\n') {
            throw new IllegalArgumentException("change " + changeIndex + " has a boundary at " + offset
                    + " inside a CRLF terminator");
        }
    }
}
