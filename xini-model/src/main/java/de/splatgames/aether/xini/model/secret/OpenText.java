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

package de.splatgames.aether.xini.model.secret;

import org.jetbrains.annotations.NotNull;

/**
 * Decides whether a part of a line leaves a quote or a bracket open.
 *
 * <p>The part is no source of the language: it is the rest of a comment, of a text or of a bare value, and nobody knows
 * which rules its writer had in mind. So it is read in two ways, and it leaves something open when either says so. The
 * first counts each quote and each bracket for itself. The second reads quoted texts from the left and looks for
 * brackets only outside of them. {@code """ a "b} is open only by the second, {@code ' "a'"} only by the first.
 *
 * <p>An apostrophe between two letters is no quote. A closing bracket without an opening one opens nothing and closes
 * nothing that follows it.
 *
 * <h2>Thread safety</h2>
 * Confined to one call.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class OpenText {

    /**
     * Opening brackets, each at the index of its closing one.
     */
    private static final String OPENING = "([{";

    /**
     * Closing brackets.
     */
    private static final String CLOSING = ")]}";

    /**
     * Open brackets of each kind.
     */
    private final int @NotNull [] depths = new int[OPENING.length()];

    /**
     * Creates a reading without an open bracket.
     */
    private OpenText() {
    }

    /**
     * Returns whether a part of a text leaves a quote or a bracket open.
     *
     * @param text text that holds the part
     * @param start start of the part
     * @param end end of the part
     * @return whether something stays open at the end
     */
    static boolean in(@NotNull final String text, final int start, final int end) {
        return counted(text, start, end) || read(text, start, end);
    }

    /**
     * Counts every quote and every bracket.
     *
     * @param text text that holds the part
     * @param start start of the part
     * @param end end of the part
     * @return whether a kind of quote appears an odd number of times, or a bracket stays open
     */
    private static boolean counted(@NotNull final String text, final int start, final int end) {
        final OpenText brackets = new OpenText();
        boolean doubled = false;
        boolean single = false;
        for (int index = start; index < end; index++) {
            if (text.charAt(index) == '"') {
                doubled = !doubled;
            } else if (isSingleQuote(text, index)) {
                single = !single;
            } else {
                brackets.take(text.charAt(index));
            }
        }
        return doubled || single || brackets.isOpen();
    }

    /**
     * Reads quoted texts from the left and the brackets between them.
     *
     * @param text text that holds the part
     * @param start start of the part
     * @param end end of the part
     * @return whether the part ends inside a quoted text or a bracket
     */
    private static boolean read(@NotNull final String text, final int start, final int end) {
        final OpenText brackets = new OpenText();
        String closing = "";
        int index = start;
        while (index < end) {
            final char current = text.charAt(index);
            if (!closing.isEmpty()) {
                if (index + closing.length() <= end && text.startsWith(closing, index)) {
                    index += closing.length();
                    closing = "";
                } else {
                    index += current == '\\' && closing.charAt(0) == '"' ? 2 : 1;
                }
            } else if (current == '"' || isSingleQuote(text, index)) {
                final String triple = String.valueOf(current).repeat(3);
                closing = index + 3 <= end && text.startsWith(triple, index) ? triple : String.valueOf(current);
                index += closing.length();
            } else {
                brackets.take(current);
                index++;
            }
        }
        return !closing.isEmpty() || brackets.isOpen();
    }

    /**
     * Returns whether a character is a single quote and no apostrophe.
     *
     * @param text text that holds the character
     * @param index index of the character
     * @return whether it is a {@code '} that does not stand between two letters
     */
    private static boolean isSingleQuote(@NotNull final String text, final int index) {
        return text.charAt(index) == '\'' && !(index > 0 && index + 1 < text.length()
                && Character.isLetter(text.charAt(index - 1)) && Character.isLetter(text.charAt(index + 1)));
    }

    /**
     * Counts one character when it is a bracket.
     *
     * @param character next character
     */
    private void take(final char character) {
        final int opened = OPENING.indexOf(character);
        final int closed = CLOSING.indexOf(character);
        if (opened >= 0) {
            this.depths[opened]++;
        } else if (closed >= 0 && this.depths[closed] > 0) {
            this.depths[closed]--;
        }
    }

    /**
     * Returns whether a bracket is open.
     *
     * @return whether one kind was opened more often than closed
     */
    private boolean isOpen() {
        for (final int depth : this.depths) {
            if (depth > 0) {
                return true;
            }
        }
        return false;
    }
}
