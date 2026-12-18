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

package de.splatgames.aether.xini.syntax.profile;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Describes the lexical knobs of an INI loader profile.
 *
 * <p>Blank characters are trimmed in key and value positions. A line whose first non-blank character is a comment
 * starter is a comment. When inline comments are enabled, a starter following at least one blank and occurring after
 * the first value character begins a comment. An entry splits at the first delimiter on its line.
 *
 * <p>Quote stripping removes one equal enclosing {@code '} or {@code "} pair from a value of at least two
 * characters and changes nothing else. Continuation joins a non-blank line indented deeper than the first line of the
 * current entry. A section name ends at the first or at the last {@code ]} of its line; what stands behind that
 * bracket does not belong to the name. LF, CRLF and lone CR are profile-independent line terminators.
 *
 * <p>Each character set is sorted by ascending UTF-16 code unit, contains no duplicates or surrogates and is disjoint
 * from the other sets. Values are immutable and thread-safe.
 *
 * @param blankCharacters non-empty sorted characters trimmed in key and value positions
 * @param commentStarters sorted characters that can start a comment; may be empty
 * @param inlineComments whether comment starters can start comments behind value text
 * @param delimiters non-empty sorted entry delimiters
 * @param stripQuotes whether one equal enclosing quote pair is removed
 * @param continuation whether a non-blank line indented deeper than the first line of the current entry continues that
 *         entry's value; applied by the parser
 * @param sectionEndsAtFirstBracket whether a section name ends at the first {@code ]} of its line rather than at the
 *         last one
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public record LexicalRules(@NotNull String blankCharacters,
                           @NotNull String commentStarters,
                           boolean inlineComments,
                           @NotNull String delimiters,
                           boolean stripQuotes,
                           boolean continuation,
                           boolean sectionEndsAtFirstBracket) {

    /**
     * Validates the sorted, disjoint BMP character sets.
     *
     * @throws NullPointerException if a string component is {@code null}
     * @throws IllegalArgumentException if blanks or delimiters are empty; a set contains LF, CR or a surrogate; a set
     *         is not strictly ascending; or a character occurs in two sets
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LexicalRules {
        Objects.requireNonNull(blankCharacters, "blankCharacters");
        Objects.requireNonNull(commentStarters, "commentStarters");
        Objects.requireNonNull(delimiters, "delimiters");
        if (blankCharacters.isEmpty()) {
            throw new IllegalArgumentException("blankCharacters must not be empty");
        }
        if (delimiters.isEmpty()) {
            throw new IllegalArgumentException("delimiters must not be empty");
        }
        requireValidSet("blankCharacters", blankCharacters);
        requireValidSet("commentStarters", commentStarters);
        requireValidSet("delimiters", delimiters);
        requireDisjoint("blankCharacters", blankCharacters, "commentStarters", commentStarters);
        requireDisjoint("blankCharacters", blankCharacters, "delimiters", delimiters);
        requireDisjoint("commentStarters", commentStarters, "delimiters", delimiters);
    }

    /**
     * Reports whether a code point is a configured blank character.
     *
     * @param codePoint any integer code point candidate
     * @return {@code true} exactly for a member of {@link #blankCharacters()}
     */
    @Contract(pure = true)
    public boolean isBlank(final int codePoint) {
        return contains(this.blankCharacters, codePoint);
    }

    /**
     * Reports whether a code point is a configured comment starter.
     *
     * @param codePoint any integer code point candidate
     * @return {@code true} exactly for a member of {@link #commentStarters()}
     */
    @Contract(pure = true)
    public boolean isCommentStart(final int codePoint) {
        return contains(this.commentStarters, codePoint);
    }

    /**
     * Reports whether a code point is a configured entry delimiter.
     *
     * @param codePoint any integer code point candidate
     * @return {@code true} exactly for a member of {@link #delimiters()}
     */
    @Contract(pure = true)
    public boolean isDelimiter(final int codePoint) {
        return contains(this.delimiters, codePoint);
    }

    /**
     * Tests BMP membership without truncating an arbitrary integer to a character.
     *
     * @param characters sorted character set
     * @param codePoint candidate integer
     * @return {@code true} when the candidate is a BMP member
     */
    @Contract(pure = true)
    private static boolean contains(@NotNull final String characters, final int codePoint) {
        return codePoint >= Character.MIN_VALUE
                && codePoint <= Character.MAX_VALUE
                && characters.indexOf(codePoint) >= 0;
    }

    /**
     * Validates one character set's ordering and forbidden code units.
     *
     * @param name component name used in failures
     * @param characters character set to validate
     * @throws IllegalArgumentException if a forbidden or non-ascending code unit occurs
     */
    private static void requireValidSet(@NotNull final String name, @NotNull final String characters) {
        int previous = -1;
        for (int index = 0; index < characters.length(); index++) {
            final char current = characters.charAt(index);
            if (current == '\n' || current == '\r' || Character.isSurrogate(current)) {
                throw new IllegalArgumentException(name + " contains a forbidden character at index " + index);
            }
            if (current <= previous) {
                throw new IllegalArgumentException(name + " must be in strictly ascending order");
            }
            previous = current;
        }
    }

    /**
     * Rejects a character shared by two sets.
     *
     * @param leftName first component name
     * @param left first character set
     * @param rightName second component name
     * @param right second character set
     * @throws IllegalArgumentException if a character occurs in both sets
     */
    private static void requireDisjoint(@NotNull final String leftName,
                                        @NotNull final String left,
                                        @NotNull final String rightName,
                                        @NotNull final String right) {
        for (int index = 0; index < left.length(); index++) {
            final char candidate = left.charAt(index);
            if (right.indexOf(candidate) >= 0) {
                throw new IllegalArgumentException(leftName + " and " + rightName + " must be disjoint");
            }
        }
    }
}
