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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.EditDistance;
import org.jetbrains.annotations.NotNull;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

/**
 * Finds the words of a raw text that are {@code secret} or close to it.
 *
 * <p>A word is a run of letters and of the characters a name may hold. Letters are compared without case and in their
 * compatibility form. A character that a reader does not see neither joins nor parts words for certain, so every run
 * between two such characters counts as well, with the unseen characters inside it left out: in {@code my},
 * {@code sec}, {@code ret} and {@code password} with an unseen character between each two, {@code sec} and {@code ret}
 * make one hit.
 *
 * <p>The text is read once. At each end of a run only the few starts can matter that leave a run about as long as the
 * word, so the work grows with the length of the text and with nothing else.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class SecretWords {

    /**
     * Number of characters between cancellation polls.
     */
    private static final int POLL_INTERVAL = 65_536;

    /**
     * The searched word in its folded form.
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
    private SecretWords() {
        throw new AssertionError("no instances");
    }

    /**
     * Receives the words that count.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @FunctionalInterface
    interface Sink {

        /**
         * Takes one word. Words can overlap, and one can be reported twice.
         *
         * @param start offset of its first letter in the text
         * @param end offset behind its last letter
         * @return whether the search goes on
         */
        boolean accept(final int start, final int end);
    }

    /**
     * Searches a text.
     *
     * @param text raw text of one file
     * @param cancellation cooperative cancellation token
     * @param sink receiver of the words in the order of their ends
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    static void search(@NotNull final String text, @NotNull final Cancellation cancellation,
                       @NotNull final Sink sink) {
        final Word word = new Word(text);
        int nextPoll = 0;
        int offset = 0;
        while (offset < text.length()) {
            if (offset >= nextPoll) {
                cancellation.checkCancelled();
                nextPoll = offset + POLL_INTERVAL;
            }
            final int codePoint = text.codePointAt(offset);
            if (isUnseen(codePoint)) {
                if (!word.report(sink)) {
                    return;
                }
                word.cut();
            } else if (codePoint == '-' || Character.isUnicodeIdentifierPart(codePoint)
                    || Character.isAlphabetic(codePoint)) {
                word.append(codePoint, offset);
            } else {
                if (!word.report(sink)) {
                    return;
                }
                word.clear();
            }
            offset += Character.charCount(codePoint);
        }
        word.report(sink);
    }

    /**
     * Returns whether a reader does not see a character, so that it may stand inside a word or between two.
     *
     * <p>These are the control characters other than white space, the format characters, the combining marks, the
     * Hangul fillers and the replacement character of a broken byte.
     *
     * @param codePoint the character
     * @return whether the character is unseen
     */
    private static boolean isUnseen(final int codePoint) {
        final int type = Character.getType(codePoint);
        return Character.isIdentifierIgnorable(codePoint)
                || type == Character.NON_SPACING_MARK
                || type == Character.ENCLOSING_MARK
                || type == Character.COMBINING_SPACING_MARK
                || codePoint == 0x115F || codePoint == 0x1160 || codePoint == 0x3164 || codePoint == 0xFFA0
                || codePoint == 0xFFFD;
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
     * The word being read, folded and without its unseen characters.
     *
     * <p>Digits, hyphens and underscores around the letters of a run are left out, because the lexer may split them
     * from the word. A longer name such as {@code client_secret} is a word of its own.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Word {

        /**
         * Marks a letter that starts no run.
         */
        private static final byte INSIDE = 0;

        /**
         * Marks the first letter of a run that starts with it.
         */
        private static final byte START = 1;

        /**
         * Marks the first letter of a run that has other characters in front of it.
         */
        private static final byte PADDED_START = 2;

        /**
         * Text that is searched.
         */
        @NotNull
        private final String text;

        /**
         * Folded characters of the word.
         */
        @NotNull
        private final StringBuilder letters = new StringBuilder();

        /**
         * Offset in the text for each folded character.
         */
        private int @NotNull [] origins = new int[64];

        /**
         * Kind of run start for each folded character.
         */
        private byte @NotNull [] starts = new byte[64];

        /**
         * Index at which the earliest run without a letter so far starts, or {@code -1} when each run has one.
         */
        private int open;

        /**
         * Index behind the last letter.
         */
        private int lettersEnd;

        /**
         * Creates an empty word.
         *
         * @param text text that is searched
         */
        private Word(@NotNull final String text) {
            this.text = text;
        }

        /**
         * Appends one character.
         *
         * @param codePoint character of the text
         * @param offset its offset
         */
        private void append(final int codePoint, final int offset) {
            int index = this.letters.length();
            appendFolded(this.letters, codePoint);
            if (this.letters.length() > this.origins.length) {
                final int capacity = Math.max(this.letters.length(), this.origins.length * 2);
                this.origins = Arrays.copyOf(this.origins, capacity);
                this.starts = Arrays.copyOf(this.starts, capacity);
            }
            for (; index < this.letters.length(); index++) {
                this.origins[index] = offset;
                this.starts[index] = INSIDE;
                if (Character.isLetter(this.letters.charAt(index))) {
                    if (this.open >= 0) {
                        this.starts[index] = index > this.open ? PADDED_START : START;
                        this.open = -1;
                    }
                    this.lettersEnd = index + 1;
                }
            }
        }

        /**
         * Lets a run start at the end of the word.
         */
        private void cut() {
            if (this.open < 0) {
                this.open = this.letters.length();
            }
        }

        /**
         * Empties the word.
         */
        private void clear() {
            this.letters.setLength(0);
            this.open = 0;
            this.lettersEnd = 0;
        }

        /**
         * Reports each run that ends here and counts.
         *
         * @param sink receiver of the runs
         * @return whether the search goes on
         */
        private boolean report(@NotNull final Sink sink) {
            for (int length = SECRET.length() - MAX_EDITS; length <= SECRET.length() + MAX_EDITS; length++) {
                final int first = this.lettersEnd - length;
                if (first < 0) {
                    return true;
                }
                if (this.starts[first] == INSIDE) {
                    continue;
                }
                final String run = this.letters.substring(first, this.lettersEnd);
                final boolean bare = this.starts[first] == START && this.lettersEnd == this.letters.length();
                if (!(bare && ORDINARY.contains(run)) && EditDistance.distance(run, SECRET, MAX_EDITS) <= MAX_EDITS) {
                    final int last = this.origins[this.lettersEnd - 1];
                    if (!sink.accept(this.origins[first], last + Character.charCount(this.text.codePointAt(last)))) {
                        return false;
                    }
                }
            }
            return true;
        }
    }
}
