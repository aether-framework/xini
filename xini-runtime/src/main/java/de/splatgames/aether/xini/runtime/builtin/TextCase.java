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
import de.splatgames.aether.nodes.runtime.determinism.GuestText;
import de.splatgames.aether.xini.runtime.value.Charges;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Maps texts to upper and lower case in linear time.
 *
 * <p>The mapping of the JDK copies the whole text again for a character that grows and looks at the whole text for a
 * capital sigma, so its time grows with the square of the length. Here a text is mapped in short pieces, and a sigma is
 * decided by its neighbours as Unicode defines it: it ends a word if a letter with a case stands in front of it and
 * none behind it, where marks, modifiers and some punctuation between them are skipped. No other character looks at its
 * neighbours when no language is given.
 *
 * <p>A text is walked twice. The first walk adds up the length, which is charged, and the second one builds the result.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TextCase {

    /**
     * Largest number of UTF-16 units the JDK maps at once. The JDK copies its result for every letter that grows, so
     * the work for a piece follows the square of this number.
     */
    private static final int PIECE = 32;

    /**
     * Mask of the number of steps after which a walk looks for a cancelled context.
     */
    private static final int POLL_MASK = 1_024 - 1;

    /**
     * Capital sigma, the only letter whose lower case depends on its neighbours.
     */
    private static final char SIGMA = 'Σ';

    /**
     * Punctuation that does not separate letters, in addition to the marks and modifiers.
     */
    private static final String SKIPPED = "'.:··՟״‘’․‧︓﹒﹕"
            + "＇．：";

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private TextCase() {
        throw new AssertionError("no instances");
    }

    /**
     * Maps a text to upper case and charges the result before it is built.
     *
     * @param context active execution context
     * @param text text to map
     * @param maxLength largest number of UTF-16 units of the result
     * @return text in upper case
     */
    @NotNull
    static String upper(@NotNull final ExecutionContext context, @NotNull final String text, final int maxLength) {
        return map(context, text, maxLength, true);
    }

    /**
     * Maps a text to lower case and charges the result before it is built.
     *
     * @param context active execution context
     * @param text text to map
     * @param maxLength largest number of UTF-16 units of the result
     * @return text in lower case
     */
    @NotNull
    static String lower(@NotNull final ExecutionContext context, @NotNull final String text, final int maxLength) {
        return map(context, text, maxLength, false);
    }

    /**
     * Maps a text.
     *
     * @param context active execution context
     * @param text text to map
     * @param maxLength largest number of UTF-16 units of the result
     * @param upper whether the result is in upper case
     * @return mapped text
     */
    @NotNull
    private static String map(@NotNull final ExecutionContext context, @NotNull final String text, final int maxLength,
                              final boolean upper) {
        final long length = walk(context, text, upper, null);
        Charges.string(context, length, maxLength);
        final StringBuilder result = new StringBuilder((int) length);
        walk(context, text, upper, result);
        return result.toString();
    }

    /**
     * Maps a text piece by piece.
     *
     * @param context active execution context
     * @param text text to map
     * @param upper whether the result is in upper case
     * @param result receiver of the pieces, or {@code null} if only the length is wanted
     * @return length of the result in UTF-16 units
     */
    private static long walk(@NotNull final ExecutionContext context, @NotNull final String text, final boolean upper,
                             @Nullable final StringBuilder result) {
        long length = 0L;
        int pieces = 0;
        int at = 0;
        while (at < text.length()) {
            if ((pieces++ & POLL_MASK) == 0) {
                context.checkpoint();
            }
            final String piece;
            if (!upper && text.charAt(at) == SIGMA) {
                piece = endsWord(context, text, at) ? "ς" : "σ";
                at++;
            } else {
                final int end = pieceEnd(text, at, upper);
                final String part = text.substring(at, end);
                piece = upper ? GuestText.upperCase(part) : GuestText.lowerCase(part);
                at = end;
            }
            length += piece.length();
            if (result != null) {
                result.append(piece);
            }
        }
        return length;
    }

    /**
     * Finds the end of the piece that starts at a position.
     *
     * @param text text to map
     * @param start first unit of the piece
     * @param upper whether the result is in upper case, where a sigma is a letter like the others
     * @return end of the piece, never between the halves of a pair
     */
    private static int pieceEnd(@NotNull final String text, final int start, final boolean upper) {
        final int limit = Math.min(text.length(), start + PIECE);
        final int sigma = upper ? -1 : text.indexOf(SIGMA, start, limit);
        if (sigma >= 0) {
            return sigma;
        }
        return limit < text.length() && Character.isHighSurrogate(text.charAt(limit - 1)) ? limit - 1 : limit;
    }

    /**
     * Reports whether a capital sigma ends a word.
     *
     * <p>A sigma has a case itself, so both walks end at the next one. All walks of a text together pass every
     * character at most twice.
     *
     * @param context active execution context
     * @param text text with the sigma
     * @param at position of the sigma
     * @return {@code true} if a letter with a case stands in front of it and none behind it
     */
    private static boolean endsWord(@NotNull final ExecutionContext context, @NotNull final String text, final int at) {
        int before = at;
        boolean follows = false;
        while (before > 0) {
            final int point = text.codePointBefore(before);
            before -= Character.charCount(point);
            poll(context, before);
            if (isCased(point)) {
                follows = true;
                break;
            }
            if (!isSkipped(point)) {
                break;
            }
        }
        int after = at + 1;
        while (follows && after < text.length()) {
            final int point = text.codePointAt(after);
            after += Character.charCount(point);
            poll(context, after);
            if (isCased(point)) {
                return false;
            }
            if (!isSkipped(point)) {
                break;
            }
        }
        return follows;
    }

    /**
     * Looks for a cancelled context at some positions of a walk.
     *
     * @param context active execution context
     * @param position position of the walk
     */
    private static void poll(@NotNull final ExecutionContext context, final int position) {
        if ((position & POLL_MASK) == 0) {
            context.checkpoint();
        }
    }

    /**
     * Reports whether a character has a case.
     *
     * @param point code point
     * @return {@code true} for a letter in upper, lower or title case
     */
    private static boolean isCased(final int point) {
        return Character.isLowerCase(point) || Character.isUpperCase(point) || Character.isTitleCase(point);
    }

    /**
     * Reports whether a character between two letters does not separate them.
     *
     * @param point code point
     * @return {@code true} for marks, modifiers, format characters and some punctuation
     */
    private static boolean isSkipped(final int point) {
        return switch (Character.getType(point)) {
            case Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.FORMAT, Character.MODIFIER_LETTER,
                 Character.MODIFIER_SYMBOL -> true;
            default -> SKIPPED.indexOf(point) >= 0;
        };
    }
}
