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

package de.splatgames.aether.xini.runtime.builtin;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import org.jetbrains.annotations.NotNull;

/**
 * Finds a text in other texts in linear time.
 *
 * <p>The search is the one of Knuth, Morris and Pratt. It reads every unit of the text once and never goes back, and it
 * compares at most two units of the needle per unit of the text. {@link String#indexOf(String)} may compare every unit
 * of the text with every unit of the needle, which the steps of a call do not pay for.
 *
 * <p>Texts hold no half of a surrogate pair, so a match never starts or ends inside a character.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TextSearch {

    /**
     * Mask of the positions at which the search looks for a cancelled context.
     */
    private static final int POLL_MASK = 4_096 - 1;

    /**
     * Text to find.
     */
    @NotNull
    private final CharSequence needle;

    /**
     * Length of the longest proper prefix that also ends the needle, for every end of the needle.
     */
    private final int[] borders;

    /**
     * Prepares the search for a needle.
     *
     * @param context active execution context
     * @param needle text to find, not empty
     * @throws IllegalArgumentException if the needle is empty
     */
    TextSearch(@NotNull final ExecutionContext context, @NotNull final CharSequence needle) {
        if (needle.isEmpty()) {
            throw new IllegalArgumentException("the needle is empty");
        }
        this.needle = needle;
        this.borders = new int[needle.length()];
        int matched = 0;
        for (int index = 1; index < needle.length(); index++) {
            if ((index & POLL_MASK) == 0) {
                context.checkpoint();
            }
            matched = this.advance(matched, needle.charAt(index));
            this.borders[index] = matched;
        }
    }

    /**
     * Finds the first match that starts at a position or behind it.
     *
     * @param context active execution context
     * @param text text to search
     * @param from first UTF-16 unit of the text to look at
     * @return first UTF-16 unit of the match, or {@code -1} if there is none
     */
    int next(@NotNull final ExecutionContext context, @NotNull final CharSequence text, final int from) {
        final int length = this.borders.length;
        int matched = 0;
        for (int index = from; index + length - matched <= text.length(); index++) {
            if ((index & POLL_MASK) == 0) {
                context.checkpoint();
            }
            matched = this.advance(matched, text.charAt(index));
            if (matched == length) {
                return index - length + 1;
            }
        }
        return -1;
    }

    /**
     * Adds one unit to a partial match.
     *
     * <p>Every comparison but the last one shortens the match, and only the last one makes it longer by one. So a walk
     * over n units compares at most 2n times.
     *
     * @param matched number of units of the needle that match so far
     * @param unit next unit
     * @return number of units that match with the next unit
     */
    private int advance(final int matched, final char unit) {
        int length = matched;
        while (this.needle.charAt(length) != unit) {
            if (length == 0) {
                return 0;
            }
            length = this.borders[length - 1];
        }
        return length + 1;
    }
}
