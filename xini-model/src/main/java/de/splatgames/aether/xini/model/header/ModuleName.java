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

package de.splatgames.aether.xini.model.header;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Represents a validated module name exactly as a XINI file declares it.
 *
 * <h2>Contract</h2>
 * A name has one through 16 dot-separated parts and at most 255 UTF-16 units. A part begins with an ASCII letter or
 * underscore and continues with ASCII letters, digits or underscores. The first part cannot equal {@code xini} under
 * ASCII case folding. Input is never trimmed, case-folded for identity, or Unicode-normalized; every non-ASCII unit is
 * rejected.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=moduleName :
 * final ModuleName.Violation violation = ModuleName.check("app-base");
 * final String name = ModuleName.of("app.base").text();
 * return violation + " " + name;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class ModuleName implements Comparable<ModuleName> {

    /**
     * Maximum number of dot-separated parts.
     */
    public static final int MAX_PARTS = 16;

    /**
     * Maximum name length in UTF-16 units.
     */
    public static final int MAX_LENGTH = 255;

    /**
     * Exact validated spelling.
     */
    @NotNull
    private final String text;

    /**
     * ASCII-lower-case spelling used only for collision lookup.
     */
    @NotNull
    private final String folded;

    /**
     * Number of dot-separated parts.
     */
    private final int partCount;

    /**
     * Stores text that has already passed {@link #check(String)}.
     *
     * @param text validated exact spelling
     */
    private ModuleName(@NotNull final String text) {
        this.text = text;
        this.folded = foldAscii(text);
        int parts = 1;
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) == '.') {
                parts++;
            }
        }
        this.partCount = parts;
    }

    /**
     * Creates a module name from its exact validated spelling.
     *
     * @param text candidate spelling, without quotes or surrounding whitespace
     * @return a new module name retaining {@code text}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@link #check(String)} returns a violation
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ModuleName of(@NotNull final String text) {
        final Violation violation = check(text);
        if (violation != null) {
            throw new IllegalArgumentException("invalid module name: " + violation.reason());
        }
        return new ModuleName(text);
    }

    /**
     * Creates a module name for a lookup, accepting the reserved namespace of the standard library.
     *
     * <p>Only a module of the standard library declares a name in the {@code xini} namespace, but a user file names
     * such a module to reach its members, as in {@code xini.units::Length}.
     *
     * @param text candidate spelling, without quotes or surrounding whitespace
     * @return a new module name, or {@code null} when the spelling violates anything but the reserved namespace
     * @throws NullPointerException if {@code text} is {@code null}
     * @since 0.2.0
     */
    @ApiStatus.Internal
    @Nullable
    @Contract(pure = true)
    public static ModuleName lookup(@NotNull final String text) {
        final Violation violation = check(text);
        return violation == null || violation == Violation.RESERVED ? new ModuleName(text) : null;
    }

    /**
     * Checks a candidate against the complete bounded module-name grammar.
     *
     * <p>Checks run in a stable order: empty, length, the first invalid character or part shape, part count, then the
     * reserved namespace. A result of {@code null} means that {@link #of(String)} accepts the same text.
     *
     * @param text candidate spelling as written
     * @return the first violation, or {@code null} when valid
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static Violation check(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            return Violation.EMPTY;
        }
        if (text.length() > MAX_LENGTH) {
            return Violation.TOO_LONG;
        }
        int parts = 1;
        for (int index = 0; index < text.length(); index++) {
            final char unit = text.charAt(index);
            if (unit == '.') {
                if (index == 0 || text.charAt(index - 1) == '.') {
                    return Violation.EMPTY_PART;
                }
                parts++;
                continue;
            }
            final boolean letter = (unit >= 'A' && unit <= 'Z') || (unit >= 'a' && unit <= 'z');
            final boolean digit = unit >= '0' && unit <= '9';
            if (!letter && !digit && unit != '_') {
                return Violation.INVALID_CHARACTER;
            }
            if (digit && (index == 0 || text.charAt(index - 1) == '.')) {
                return Violation.LEADING_DIGIT;
            }
        }
        if (text.charAt(text.length() - 1) == '.') {
            return Violation.EMPTY_PART;
        }
        if (parts > MAX_PARTS) {
            return Violation.TOO_MANY_PARTS;
        }
        final int firstEnd = text.indexOf('.');
        final int length = firstEnd < 0 ? text.length() : firstEnd;
        if (length == 4 && lowerAscii(text.charAt(0)) == 'x' && lowerAscii(text.charAt(1)) == 'i'
                && lowerAscii(text.charAt(2)) == 'n' && lowerAscii(text.charAt(3)) == 'i') {
            return Violation.RESERVED;
        }
        return null;
    }

    /**
     * Returns the exact spelling retained without normalization.
     *
     * @return the original validated string
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return this.text;
    }

    /**
     * Returns the number of nonempty dot-separated parts.
     *
     * @return a value from one through {@link #MAX_PARTS}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = MAX_PARTS) int partCount() {
        return this.partCount;
    }

    /**
     * Reports whether two valid spellings differ only in ASCII letter case.
     *
     * @param other name to compare
     * @return whether the spellings are unequal but their hand-folded ASCII forms are equal
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Contract(pure = true)
    public boolean differsOnlyByCase(@NotNull final ModuleName other) {
        Objects.requireNonNull(other, "other");
        return this.text.length() == other.text.length() && !this.text.equals(other.text)
                && this.folded.equals(other.folded);
    }

    /**
     * Returns the cached ASCII-folded form for collision indexing.
     *
     * @return lower-case ASCII spelling
     */
    @NotNull
    @Contract(pure = true)
    String folded() {
        return this.folded;
    }

    /**
     * Orders names by the UTF-16 code-unit order of their exact spellings.
     *
     * @param other name to compare
     * @return a negative value, zero, or a positive value according to {@link String#compareTo(String)}
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    public int compareTo(@NotNull final ModuleName other) {
        Objects.requireNonNull(other, "other");
        return this.text.compareTo(other.text);
    }

    /**
     * Compares the exact validated spelling.
     *
     * @param other value to compare
     * @return whether both values retain the same code units
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ModuleName that && this.text.equals(that.text));
    }

    /**
     * Hashes the exact spelling.
     *
     * @return the deterministic string hash
     */
    @Override
    public int hashCode() {
        return this.text.hashCode();
    }

    /**
     * Returns the exact validated spelling.
     *
     * @return the module name without adornment
     */
    @NotNull
    @Override
    public String toString() {
        return this.text;
    }

    /**
     * Folds only ASCII upper-case letters without locale or Unicode case mappings.
     *
     * @param value text to fold
     * @return text with {@code A} through {@code Z} changed to lower case
     */
    @NotNull
    private static String foldAscii(@NotNull final String value) {
        final char[] units = value.toCharArray();
        for (int index = 0; index < units.length; index++) {
            units[index] = lowerAscii(units[index]);
        }
        return new String(units);
    }

    /**
     * Folds one ASCII upper-case letter and leaves every other unit unchanged.
     *
     * @param unit UTF-16 unit
     * @return ASCII-lower-case unit or the unchanged input
     */
    private static char lowerAscii(final char unit) {
        return unit >= 'A' && unit <= 'Z' ? (char) (unit + ('a' - 'A')) : unit;
    }

    /**
     * Classifies the first reason a candidate module name is invalid.
     *
     * <p>The declaration order is the validation order used by {@link ModuleName#check(String)}. Values are immutable
     * and thread-safe.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Violation {

        /**
         * The candidate contains no UTF-16 units.
         */
        EMPTY("it is empty"),

        /**
         * The candidate exceeds {@link ModuleName#MAX_LENGTH} UTF-16 units.
         */
        TOO_LONG("it is longer than 255 characters"),

        /**
         * A unit lies outside the ASCII name alphabet and full stop separator.
         */
        INVALID_CHARACTER("only ASCII letters, digits and `_` are allowed"),

        /**
         * A leading, trailing or repeated full stop creates an empty part.
         */
        EMPTY_PART("a part is empty"),

        /**
         * A part begins with an ASCII digit.
         */
        LEADING_DIGIT("a part starts with a digit"),

        /**
         * The name exceeds {@link ModuleName#MAX_PARTS} parts.
         */
        TOO_MANY_PARTS("it has more than 16 parts"),

        /**
         * The first part is the reserved {@code xini} namespace under ASCII folding.
         */
        RESERVED("the namespace `xini` is reserved");

        /**
         * Stable diagnostic phrase.
         */
        @NotNull
        private final String reason;

        /**
         * Stores one stable diagnostic phrase.
         *
         * @param reason lower-case reason phrase
         */
        Violation(@NotNull final String reason) {
            this.reason = reason;
        }

        /**
         * Returns the stable lower-case diagnostic phrase.
         *
         * @return reason without a closing full stop
         */
        @NotNull
        @Contract(pure = true)
        public String reason() {
            return this.reason;
        }
    }
}
