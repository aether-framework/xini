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

package de.splatgames.aether.xini.syntax.diagnostic;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.EditDistance;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.text.Normalizer;
import java.util.BitSet;
import java.util.Locale;
import java.util.Set;

/**
 * Finds the word {@code secret}, or one close to it, in the raw text of a file.
 *
 * <p>The parser and the model ask before they say where something stands in a file, so both take one answer.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public final class SecretWord {

    /**
     * Number of characters between cancellation polls while a text is searched.
     */
    private static final int TEXT_POLL_INTERVAL = 65_536;

    /**
     * The modifier whose presence is decided, in the folded form of the search.
     */
    private static final String SECRET = "secret";

    /**
     * Most edits by which a word may differ from {@link #SECRET} and still count.
     */
    private static final int MAX_EDITS = 2;

    /**
     * The words within {@link #MAX_EDITS} of {@link #SECRET} that do not count, because they are ordinary words of
     * configuration files and no plausible misspelling.
     */
    private static final Set<String> ORDINARY = Set.of("secure", "secured", "socket");

    /**
     * Prevents construction of the utility class.
     */
    private SecretWord() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns whether a text contains {@code secret} or a word close to it.
     *
     * <p>The text is read once, in two ways side by side: one takes only the characters of {@link #isIgnorable} as
     * unseen, the other all of {@link #isUnseen}. A separator or a private character ends a word in the first way and
     * may stand inside one in the second, and neither is right for every text, so a word found by either way counts.
     * Each word and each piece is compared with one short word, so the work grows with the length of the text and with
     * nothing else.
     *
     * @param text raw text of one file
     * @param cancellation cooperative cancellation token
     * @return whether the text holds such a word
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean mentioned(@NotNull final String text, @NotNull final Cancellation cancellation) {
        final Reading narrow = new Reading();
        final Reading wide = new Reading();
        int nextPoll = 0;
        int offset = 0;
        while (offset < text.length()) {
            if (offset >= nextPoll) {
                cancellation.checkCancelled();
                nextPoll = offset + TEXT_POLL_INTERVAL;
            }
            final int codePoint = text.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (narrow.read(codePoint, isIgnorable(codePoint)) || wide.read(codePoint, isUnseen(codePoint))) {
                return true;
            }
        }
        return narrow.holdsSecret() || wide.holdsSecret();
    }

    /**
     * Returns whether a character shows nothing and belongs to the word around it: an ignorable control or format
     * character, a combining mark, a Hangul filler or the replacement character of a broken byte.
     *
     * @param codePoint the character
     * @return whether the character is ignorable
     */
    private static boolean isIgnorable(final int codePoint) {
        final int type = Character.getType(codePoint);
        return Character.isIdentifierIgnorable(codePoint)
                || type == Character.NON_SPACING_MARK
                || type == Character.ENCLOSING_MARK
                || type == Character.COMBINING_SPACING_MARK
                || codePoint == 0x115F || codePoint == 0x1160 || codePoint == 0x3164 || codePoint == 0xFFA0
                || codePoint == 0xFFFD;
    }

    /**
     * Returns whether a reader does not see a character, so that it may stand inside a word or between two.
     *
     * <p>Seen are the letters, digits and other numbers, punctuation and symbols, every space that has a width, and
     * tab, line feed and carriage return. Every other character is unseen: the ignorable ones, any other control
     * character, a line or paragraph separator, or one that no font has to show as it is unassigned or private. A few
     * symbols are blank by design, which their category does not tell: the empty Braille pattern, the empty musical
     * note head and the object replacement character.
     *
     * @param codePoint the character
     * @return whether the character is unseen
     */
    private static boolean isUnseen(final int codePoint) {
        if (codePoint == '\t' || codePoint == '\n' || codePoint == '\r') {
            return false;
        }
        if (isIgnorable(codePoint)) {
            return true;
        }
        return switch (Character.getType(codePoint)) {
            case Character.CONTROL, Character.UNASSIGNED, Character.PRIVATE_USE, Character.SURROGATE,
                 Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> true;
            default -> codePoint == 0x2800 || codePoint == 0xFFFC || codePoint == 0x1D159;
        };
    }

    /**
     * Returns whether a folded word is {@code secret} or close to it.
     *
     * <p>Digits, hyphens and underscores around the letters are left out, because the lexer may split them from the
     * word. A longer name such as {@code client_secret} is a word of its own.
     *
     * @param word folded word, possibly empty
     * @return whether the word counts
     */
    private static boolean isClose(@NotNull final String word) {
        if (ORDINARY.contains(word)) {
            return false;
        }
        int start = 0;
        int end = word.length();
        while (start < end && !Character.isLetter(word.charAt(start))) {
            start++;
        }
        while (end > start && !Character.isLetter(word.charAt(end - 1))) {
            end--;
        }
        return Math.abs(end - start - SECRET.length()) <= MAX_EDITS
                && EditDistance.distance(word.substring(start, end), SECRET, MAX_EDITS) <= MAX_EDITS;
    }

    /**
     * Appends one character in lower case and in its compatibility form.
     *
     * <p>Each character is folded for itself: normalizing the whole text could reorder long runs of combining marks,
     * which takes more than linear time.
     *
     * @param word word being collected
     * @param codePoint character to append
     */
    private static void appendFolded(@NotNull final StringBuilder word, final int codePoint) {
        if (codePoint < 0x80) {
            word.append((char) Character.toLowerCase(codePoint));
        } else {
            word.append(Normalizer.normalize(Character.toString(codePoint), Normalizer.Form.NFKC)
                    .toLowerCase(Locale.ROOT));
        }
    }

    /**
     * One way of cutting a text into words, fed one character at a time.
     *
     * <p>A word is a run of letters and of the characters a name may hold. At an unseen character the word is tested
     * cut there and also carried on without it. A way of reading decides for each character whether it is unseen.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Reading {

        /**
         * Folded letters of the word so far.
         */
        @NotNull
        private final StringBuilder word = new StringBuilder();

        /**
         * Places in the word where a piece starts.
         */
        @NotNull
        private final BitSet pieces = new BitSet();

        /**
         * Start of the piece that follows the last unseen character.
         */
        private int piece;

        /**
         * Takes the next character of the text.
         *
         * @param codePoint the character
         * @param unseen whether this way of reading does not see it
         * @return whether a word or a piece that ends here counts
         */
        private boolean read(final int codePoint, final boolean unseen) {
            if (unseen) {
                if (isClose(this.word.substring(this.piece)) || this.endsWithSecret()) {
                    return true;
                }
                this.piece = this.word.length();
            } else if (codePoint == '-' || Character.isUnicodeIdentifierPart(codePoint)
                    || Character.isAlphabetic(codePoint)) {
                if (this.piece == this.word.length()) {
                    this.pieces.set(this.piece);
                }
                appendFolded(this.word, codePoint);
            } else if (!this.word.isEmpty()) {
                if (this.holdsSecret()) {
                    return true;
                }
                this.word.setLength(0);
                this.pieces.clear();
                this.piece = 0;
            }
            return false;
        }

        /**
         * Returns whether the word so far, its last piece or a run of its pieces counts.
         *
         * @return whether one of them is {@code secret} or close to it
         */
        private boolean holdsSecret() {
            return isClose(this.word.toString()) || isClose(this.word.substring(this.piece))
                    || this.endsWithSecret();
        }

        /**
         * Returns whether the end of the word, from the start of one of its pieces, is {@code secret} or close to it.
         *
         * <p>This finds the word where unseen characters stand inside it and behind it. Only the pieces that leave a
         * run of about the length of the modifier are looked at, so the work for one call does not grow with the word.
         *
         * @return whether such a run counts
         */
        private boolean endsWithSecret() {
            final int end = this.word.length();
            for (int start = Math.max(0, end - SECRET.length() - MAX_EDITS);
                 start <= end - SECRET.length() + MAX_EDITS; start++) {
                if (this.pieces.get(start) && isClose(this.word.substring(start))) {
                    return true;
                }
            }
            return false;
        }
    }
}
