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

package de.splatgames.aether.xini.syntax.internal;

import de.splatgames.aether.nodes.diagnostic.EditDistance;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Recognizes the closed set of directive names reserved by language version 1.
 *
 * <p>The scanner applies the same immediate-name boundary used for the marker by {@link MarkerScan}. Recognition and
 * near-miss classification inspect at most thirteen word characters, followed by the blank run needed for the comment
 * guard. Results are indexes into the canonical declaration order exposed by {@link #spelling(int)}.
 *
 * <p>The type is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MarkerScan
 */
@ApiStatus.Internal
public final class DirectiveNames {

    /**
     * Indicates that no directive name matched.
     */
    public static final int NONE = -1;

    /**
     * Largest word run inspected before an input is classified as an ordinary comment.
     */
    private static final int WORD_LIMIT = 13;

    /**
     * Canonical language-version-1 spellings without their number sign.
     */
    @NotNull
    private static final String[] SPELLINGS = {
            "xini", "module", "include", "include?", "scripts", "define", "undef", "if", "ifdef", "ifndef",
            "elif", "else", "endif", "error", "warning", "region", "endregion", "elifdef", "elifndef", "open",
            "pragma", "once", "require", "schema", "strict", "feature", "preview", "unsafe"
    };

    /**
     * Number of canonical names that have a function in language version 1; every later name is reserved but never
     * offered as a near-miss suggestion.
     */
    private static final int FUNCTION_COUNT = 17;

    /**
     * Prevents construction of the stateless table.
     */
    private DirectiveNames() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the number of reserved directive names.
     *
     * @return {@code 28}
     */
    @Contract(pure = true)
    public static int count() {
        return SPELLINGS.length;
    }

    /**
     * Returns one canonical spelling without its leading number sign.
     *
     * @param index canonical declaration index
     * @return the spelling at {@code index}
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code 0..27}
     */
    @NotNull
    @Contract(pure = true)
    public static String spelling(final int index) {
        return SPELLINGS[index];
    }

    /**
     * Reports whether a reserved name has a function in language version 1.
     *
     * @param index canonical declaration index
     * @return {@code true} for indexes {@code 0..16}
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code 0..27}
     */
    @Contract(pure = true)
    public static boolean hasFunction(final int index) {
        if (index < 0 || index >= SPELLINGS.length) {
            throw new IndexOutOfBoundsException("directive index: " + index);
        }
        return index < FUNCTION_COUNT;
    }

    /**
     * Reports whether a name belongs to a directive that begins, divides or ends a conditional group.
     *
     * @param index canonical declaration index, or {@link #NONE}
     * @return {@code true} for {@code if}, {@code ifdef}, {@code ifndef}, {@code elif}, {@code else}, {@code endif},
     *         {@code elifdef} and {@code elifndef}
     * @since 0.2.0
     */
    @Contract(pure = true)
    public static boolean isConditional(final int index) {
        return index >= 7 && index <= 12 || index == 17 || index == 18;
    }

    /**
     * Reports whether a name belongs to a directive that begins another branch of a conditional group or ends it.
     *
     * @param index canonical declaration index, or {@link #NONE}
     * @return {@code true} for {@code elif}, {@code else}, {@code endif}, {@code elifdef} and {@code elifndef}
     * @since 0.2.0
     */
    @Contract(pure = true)
    public static boolean isBranchOrCloser(final int index) {
        return isConditional(index) && !(index >= 7 && index <= 9);
    }

    /**
     * Reports whether a name has no effect on the meaning of a file, so that its line may stand anywhere as a comment.
     *
     * @param index canonical declaration index, or {@link #NONE}
     * @return {@code true} for {@code region} and {@code endregion}
     * @since 0.2.0
     */
    @Contract(pure = true)
    public static boolean isFoldingMark(final int index) {
        return index == 15 || index == 16;
    }

    /**
     * Recognizes a directive name immediately behind a number sign.
     *
     * <p>The name must use canonical case, end at the line boundary or before a blank or opening parenthesis, and must
     * not be followed after blanks by equals or colon. The optional include question mark is part of its name.
     *
     * @param text complete source text or another containing character sequence
     * @param hash offset of the number sign
     * @param end exclusive physical-line end
     * @return canonical name index, or {@link #NONE}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= hash < end <= text.length()} does not hold
     * @throws IllegalArgumentException if {@code text.charAt(hash)} is not a number sign
     */
    @Contract(pure = true)
    public static int recognize(@NotNull final CharSequence text, final int hash, final int end) {
        validate(text, hash, end);
        final Scan scan = scan(text, hash, end);
        if (scan.tooLong() || scan.wordEnd() == hash + 1) {
            return NONE;
        }
        final int exact = exact(text, hash + 1, scan.wordEnd(), end);
        if (exact == NONE) {
            return NONE;
        }
        final int nameEnd = adjustedEnd(exact, scan.wordEnd());
        if (nameEnd > end || !matchesOptionalQuestion(text, exact, scan.wordEnd(), end)) {
            return NONE;
        }
        if (nameEnd < end && !isBlank(text.charAt(nameEnd)) && text.charAt(nameEnd) != '(') {
            return NONE;
        }
        return guarded(text, nameEnd, end) ? exact : NONE;
    }

    /**
     * Classifies a directive-like comment that failed exact recognition.
     *
     * <p>Classification order is illegal name ending, ASCII case variant, established alias, then edit distance one
     * from the first canonical name of at least four letters. A recognized directive is never a near miss.
     *
     * @param text complete source text or another containing character sequence
     * @param hash offset of the number sign
     * @param end exclusive physical-line end
     * @return suggested canonical name index, or {@link #NONE}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= hash < end <= text.length()} does not hold
     * @throws IllegalArgumentException if {@code text.charAt(hash)} is not a number sign
     */
    @Contract(pure = true)
    public static int nearMiss(@NotNull final CharSequence text, final int hash, final int end) {
        validate(text, hash, end);
        if (recognize(text, hash, end) != NONE) {
            return NONE;
        }
        final Scan scan = scan(text, hash, end);
        if (scan.tooLong() || scan.wordEnd() == hash + 1) {
            return NONE;
        }
        final String word = text.subSequence(hash + 1, scan.wordEnd()).toString();
        final int exact = exact(text, hash + 1, scan.wordEnd(), end);
        final int nameEnd = exact == 3 ? scan.wordEnd() + 1 : scan.wordEnd();
        if (exact != NONE && !hasFunction(exact)) {
            return NONE;
        }
        if (exact != NONE) {
            if (nameEnd == end || isBlank(text.charAt(nameEnd)) || text.charAt(nameEnd) == '('
                    || text.charAt(nameEnd) == '=' || text.charAt(nameEnd) == ':') {
                return NONE;
            }
            return exact;
        }
        if (!guarded(text, scan.wordEnd(), end)) {
            return NONE;
        }
        for (int index = 0; index < FUNCTION_COUNT; index++) {
            final String spelling = SPELLINGS[index];
            if (spelling.indexOf('?') < 0 && asciiCaseEquals(word, spelling)) {
                return index;
            }
        }
        final int alias = switch (word) {
            case "elseif", "elsif" -> 10;
            case "end", "fi" -> 12;
            case "import" -> 2;
            case "undefine" -> 6;
            case "ifdefined" -> 8;
            default -> NONE;
        };
        if (alias != NONE) {
            return alias;
        }
        for (int index = 0; index < FUNCTION_COUNT; index++) {
            final String spelling = SPELLINGS[index];
            if (spelling.length() >= 4 && spelling.indexOf('?') < 0
                    && EditDistance.distance(word, spelling, 1) == 1) {
                return index;
            }
        }
        return NONE;
    }

    /**
     * Returns the end of a {@code #experimental} line start, the old spelling of a feature request.
     *
     * <p>From language version 1.1 the lexer warns on such a line and names {@code #feature}, because the stage word
     * {@code experimental} belongs behind that directive. The word must be written in lower case and end at a blank
     * or the line end, and the comment guard applies as for every near miss.
     *
     * @param text complete source text or another containing character sequence
     * @param hash offset of the number sign
     * @param end exclusive physical-line end
     * @return offset behind the word, or {@link #NONE} when the line does not start with {@code #experimental}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= hash < end <= text.length()} does not hold
     * @throws IllegalArgumentException if {@code text.charAt(hash)} is not a number sign
     * @since 0.2.0
     */
    @Contract(pure = true)
    public static int featureAliasEnd(@NotNull final CharSequence text, final int hash, final int end) {
        validate(text, hash, end);
        final Scan scan = scan(text, hash, end);
        final int wordEnd = scan.wordEnd();
        if (scan.tooLong() || !"experimental".contentEquals(text.subSequence(hash + 1, wordEnd))
                || wordEnd < end && !isBlank(text.charAt(wordEnd)) || !guarded(text, wordEnd, end)) {
            return NONE;
        }
        return wordEnd;
    }

    /**
     * Returns the exclusive source end of the near-miss word that would receive a warning.
     *
     * @param text complete source text or another containing character sequence
     * @param hash offset of the number sign
     * @param end exclusive physical-line end
     * @return offset behind the classified word, or {@code hash + 1} when no near miss exists
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= hash < end <= text.length()} does not hold
     * @throws IllegalArgumentException if {@code text.charAt(hash)} is not a number sign
     */
    @Contract(pure = true)
    public static int nearMissEnd(@NotNull final CharSequence text, final int hash, final int end) {
        final int match = nearMiss(text, hash, end);
        if (match == NONE) {
            return hash + 1;
        }
        final Scan scan = scan(text, hash, end);
        return match == 3 && scan.wordEnd() < end && text.charAt(scan.wordEnd()) == '?'
                ? scan.wordEnd() + 1 : scan.wordEnd();
    }

    /**
     * Validates the source interval shared by every scan.
     *
     * @param text containing character sequence
     * @param hash proposed number-sign offset
     * @param end exclusive line end
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if the interval is invalid
     * @throws IllegalArgumentException if the offset does not hold a number sign
     */
    private static void validate(@NotNull final CharSequence text, final int hash, final int end) {
        Objects.requireNonNull(text, "text");
        if (hash < 0 || hash >= end || end > text.length()) {
            throw new IndexOutOfBoundsException("directive interval: " + hash + ".." + end);
        }
        if (text.charAt(hash) != '#') {
            throw new IllegalArgumentException("hash offset does not name `#`: " + hash);
        }
    }

    /**
     * Scans the bounded ASCII word immediately behind a number sign.
     *
     * @param text containing text
     * @param hash number-sign offset
     * @param end exclusive line end
     * @return bounded scan result
     */
    @NotNull
    private static Scan scan(@NotNull final CharSequence text, final int hash, final int end) {
        int position = hash + 1;
        int count = 0;
        while (position < end && isWord(text.charAt(position))) {
            if (count == WORD_LIMIT) {
                return new Scan(position, true);
            }
            position++;
            count++;
        }
        return new Scan(position, false);
    }

    /**
     * Finds an exact canonical word, including the optional include question mark.
     *
     * @param text containing text
     * @param start first word unit
     * @param wordEnd end of the ASCII word
     * @param end exclusive line end
     * @return canonical index or {@link #NONE}
     */
    private static int exact(@NotNull final CharSequence text, final int start, final int wordEnd, final int end) {
        final String word = text.subSequence(start, wordEnd).toString();
        if (word.equals("include") && wordEnd < end && text.charAt(wordEnd) == '?') {
            return 3;
        }
        return exactWord(word);
    }

    /**
     * Finds an exact canonical spelling without the optional punctuation case.
     *
     * @param word complete ASCII word
     * @return canonical index or {@link #NONE}
     */
    private static int exactWord(@NotNull final String word) {
        for (int index = 0; index < SPELLINGS.length; index++) {
            if (SPELLINGS[index].equals(word)) {
                return index;
            }
        }
        return NONE;
    }

    /**
     * Returns the name end after including optional punctuation.
     *
     * @param index canonical name index
     * @param wordEnd end of the ASCII word
     * @return exclusive name end
     */
    private static int adjustedEnd(final int index, final int wordEnd) {
        return index == 3 ? wordEnd + 1 : wordEnd;
    }

    /**
     * Confirms that the optional punctuation required by the selected spelling exists.
     *
     * @param text containing text
     * @param index canonical name index
     * @param wordEnd end of the ASCII word
     * @param end exclusive line end
     * @return whether the spelling and punctuation agree
     */
    private static boolean matchesOptionalQuestion(@NotNull final CharSequence text, final int index,
                                                   final int wordEnd, final int end) {
        return index != 3 || (wordEnd < end && text.charAt(wordEnd) == '?');
    }

    /**
     * Applies the equals-and-colon comment guard after skipping XINI blanks.
     *
     * @param text containing text
     * @param position offset behind the name
     * @param end exclusive line end
     * @return whether the text is not guarded as an ordinary comment
     */
    private static boolean guarded(@NotNull final CharSequence text, final int position, final int end) {
        int next = position;
        while (next < end && isBlank(text.charAt(next))) {
            next++;
        }
        return next == end || (text.charAt(next) != '=' && text.charAt(next) != ':');
    }

    /**
     * Compares one word with canonical spelling using ASCII upper-case folding only.
     *
     * @param word source word
     * @param spelling canonical lower-case spelling
     * @return whether only ASCII case differs
     */
    private static boolean asciiCaseEquals(@NotNull final String word, @NotNull final String spelling) {
        if (word.length() != spelling.length()) {
            return false;
        }
        for (int index = 0; index < word.length(); index++) {
            char unit = word.charAt(index);
            if (unit >= 'A' && unit <= 'Z') {
                unit = (char) (unit + ('a' - 'A'));
            }
            if (unit != spelling.charAt(index)) {
                return false;
            }
        }
        return !word.equals(spelling);
    }

    /**
     * Tests one ASCII directive-word unit.
     *
     * @param unit UTF-16 unit
     * @return whether the unit is an ASCII letter, digit or underscore
     */
    private static boolean isWord(final char unit) {
        return (unit >= 'a' && unit <= 'z') || (unit >= 'A' && unit <= 'Z')
                || (unit >= '0' && unit <= '9') || unit == '_';
    }

    /**
     * Tests one XINI blank unit.
     *
     * @param unit UTF-16 unit
     * @return whether the unit is space or tab
     */
    private static boolean isBlank(final char unit) {
        return unit == ' ' || unit == '\t';
    }

    /**
     * Holds the end and overflow state of one bounded word scan.
     *
     * @param wordEnd exclusive end reached by the bounded scan
     * @param tooLong whether another word unit exists beyond the limit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Scan(int wordEnd, boolean tooLong) {
    }
}
