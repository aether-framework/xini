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

package de.splatgames.aether.xini.syntax.lex;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes the amount and unit parts of one unit-shaped lexeme.
 *
 * <p>A shape consists of an optional sign followed by one or more decimal amounts, each immediately followed by a
 * maximal ASCII letter run. Amount spellings preserve underscores and optional fractions. Splitting performs no range
 * check and does not decide whether a quantity type accepts the units. Integer and floating-point classification must
 * precede splitting: for example, {@code 0x1F} splits as {@code 0x} and {@code 1F}, while {@code 1e3s} splits as
 * {@code 1e} and {@code 3s}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=unitShape :
 * final UnitLiteralShape shape = UnitLiteralShape.split("1h30min");
 * if (shape == null) {
 *     throw new IllegalArgumentException("not a unit-shaped literal");
 * }
 * return shape.size() + ":" + shape.unit(1) + ":" + shape.category();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Performance</h2>
 * Splitting takes linear time, copies the supplied text and stores three UTF-16 offsets per part. Prefix matching takes
 * linear time without copying the text. The containing source-size limit bounds accepted lexemes.
 *
 * <p>Instances and the published unit lists are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class UnitLiteralShape {

    /**
     * Frozen duration unit names in classification order.
     */
    @NotNull
    public static final @Unmodifiable List<String> DURATION_UNITS = List.of("h", "min", "s", "ms", "us", "ns");

    /**
     * Frozen decimal and binary size unit names in classification order.
     */
    @NotNull
    public static final @Unmodifiable List<String> SIZE_UNITS = List.of(
            "B", "kB", "KB", "MB", "GB", "TB", "PB", "KiB", "MiB", "GiB", "TiB", "PiB");

    /**
     * Complete copied spelling, including an optional sign.
     */
    @NotNull
    private final String text;

    /**
     * Triples of amount start, unit start and unit end for every part.
     */
    private final int[] offsets;

    /**
     * Classification derived solely from unit names.
     */
    @NotNull
    private final Category category;

    /**
     * Creates one validated immutable shape.
     *
     * @param text copied complete spelling
     * @param offsets validated offset triples
     */
    private UnitLiteralShape(@NotNull final String text, @NotNull final int[] offsets) {
        this.text = text;
        this.offsets = offsets;
        this.category = this.classify();
    }

    /**
     * Splits a complete unit-shaped spelling.
     *
     * <p>The optional sign belongs to the shape but not to its first amount. The supplied character sequence is copied.
     * Content that does not match the complete grammar returns {@code null} and never throws.
     *
     * @param text complete candidate spelling
     * @return its immutable shape, or {@code null} when any character lies outside the grammar
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static UnitLiteralShape split(@NotNull final CharSequence text) {
        Objects.requireNonNull(text, "text");
        final String copy = text.toString();
        int start = 0;
        if (!copy.isEmpty() && (copy.charAt(0) == '+' || copy.charAt(0) == '-')) {
            start = 1;
        }
        if (start == copy.length()) {
            return null;
        }

        int count = 0;
        int position = start;
        while (position < copy.length()) {
            final int next = scanPart(copy, position, copy.length(), null, 0);
            if (next < 0) {
                return null;
            }
            count++;
            position = next;
        }
        if (count == 0) {
            return null;
        }

        final int[] offsets = new int[count * 3];
        position = start;
        for (int index = 0; index < count; index++) {
            position = scanPart(copy, position, copy.length(), offsets, index * 3);
        }
        return new UnitLiteralShape(copy, offsets);
    }

    /**
     * Returns the longest prefix made from complete unsigned amount-and-unit parts.
     *
     * <p>A sign is not accepted by this prefix form. A malformed first part yields zero; a malformed later part leaves
     * the end immediately behind the last complete part.
     *
     * @param text text containing the candidate range
     * @param start inclusive UTF-16 range start
     * @param end exclusive UTF-16 range end
     * @return length of the longest complete prefix, or zero when the first part is malformed
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= start <= end <= text.length()} does not hold
     */
    @Contract(pure = true)
    public static @Range(from = 0, to = Integer.MAX_VALUE) int matchLength(@NotNull final CharSequence text,
            @Range(from = 0, to = Integer.MAX_VALUE) final int start,
            @Range(from = 0, to = Integer.MAX_VALUE) final int end) {
        Objects.requireNonNull(text, "text");
        Objects.checkFromToIndex(start, end, text.length());
        int position = start;
        int accepted = start;
        while (position < end) {
            final int next = scanPart(text, position, end, null, 0);
            if (next < 0) {
                break;
            }
            accepted = next;
            position = next;
        }
        return accepted - start;
    }

    /**
     * Reports whether a name is one of the frozen, case-sensitive duration units.
     *
     * @param name candidate unit name
     * @return {@code true} exactly for {@code h}, {@code min}, {@code s}, {@code ms}, {@code us} or {@code ns}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isDurationUnit(@NotNull final CharSequence name) {
        return contains(DURATION_UNITS, Objects.requireNonNull(name, "name"));
    }

    /**
     * Reports whether a name is one of the frozen, case-sensitive size units.
     *
     * @param name candidate unit name
     * @return {@code true} exactly when {@code name} is in {@link #SIZE_UNITS}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isSizeUnit(@NotNull final CharSequence name) {
        return contains(SIZE_UNITS, Objects.requireNonNull(name, "name"));
    }

    /**
     * Returns the complete spelling copied during splitting.
     *
     * @return exact unit-shaped text, including an optional sign
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return this.text;
    }

    /**
     * Reports whether the spelling begins with either sign.
     *
     * @return {@code true} for a leading {@code +} or {@code -}
     */
    @Contract(pure = true)
    public boolean signed() {
        return this.text.charAt(0) == '+' || this.text.charAt(0) == '-';
    }

    /**
     * Reports whether the spelling begins with a minus sign.
     *
     * @return {@code true} for a leading {@code -}
     */
    @Contract(pure = true)
    public boolean negative() {
        return this.text.charAt(0) == '-';
    }

    /**
     * Returns the number of amount-and-unit parts.
     *
     * @return a positive part count
     */
    @Contract(pure = true)
    public @Range(from = 1, to = Integer.MAX_VALUE) int size() {
        return this.offsets.length / 3;
    }

    /**
     * Returns one amount exactly as written, including underscores and a fraction.
     *
     * @param index zero-based part index
     * @return exact amount spelling without a sign
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @NotNull
    @Contract(pure = true)
    public String amount(final int index) {
        final int offset = this.checkedOffset(index);
        return this.text.substring(this.offsets[offset], this.offsets[offset + 1]);
    }

    /**
     * Returns one maximal ASCII letter unit name.
     *
     * @param index zero-based part index
     * @return exact case-sensitive unit name
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @NotNull
    @Contract(pure = true)
    public String unit(final int index) {
        final int offset = this.checkedOffset(index);
        return this.text.substring(this.offsets[offset + 1], this.offsets[offset + 2]);
    }

    /**
     * Reports whether one amount contains a decimal point.
     *
     * @param index zero-based part index
     * @return {@code true} when the amount has a fraction
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Contract(pure = true)
    public boolean hasFraction(final int index) {
        final int offset = this.checkedOffset(index);
        return this.text.indexOf('.', this.offsets[offset], this.offsets[offset + 1]) >= 0;
    }

    /**
     * Returns one amount's inclusive UTF-16 start in {@link #text()}.
     *
     * @param index zero-based part index
     * @return amount start offset
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Contract(pure = true)
    public int amountStart(final int index) {
        return this.offsets[this.checkedOffset(index)];
    }

    /**
     * Returns one unit's inclusive UTF-16 start in {@link #text()}.
     *
     * @param index zero-based part index
     * @return unit start offset
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Contract(pure = true)
    public int unitStart(final int index) {
        return this.offsets[this.checkedOffset(index) + 1];
    }

    /**
     * Returns one unit's exclusive UTF-16 end in {@link #text()}.
     *
     * @param index zero-based part index
     * @return unit end offset
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Contract(pure = true)
    public int unitEnd(final int index) {
        return this.offsets[this.checkedOffset(index) + 2];
    }

    /**
     * Returns the unit-name classification of the complete shape.
     *
     * @return suffix, duration, size or other classification
     */
    @NotNull
    @Contract(pure = true)
    public Category category() {
        return this.category;
    }

    /**
     * Compares shapes by their complete source spelling.
     *
     * @param other candidate object
     * @return {@code true} when {@code other} is a shape with the same text
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof UnitLiteralShape shape && this.text.equals(shape.text));
    }

    /**
     * Hashes the complete source spelling used by equality.
     *
     * @return deterministic text hash
     */
    @Override
    public int hashCode() {
        return this.text.hashCode();
    }

    /**
     * Returns a bounded summary without the lexeme's contents.
     *
     * <p>The source spelling can originate from a secret value. Call {@link #text()} only where the caller is permitted
     * to reveal that spelling.
     *
     * @return part count and unit classification without source contents
     */
    @NotNull
    @Override
    public String toString() {
        return "UnitLiteralShape[parts=" + this.size() + ", category=" + this.category + "]";
    }

    /**
     * Converts a validated part index to its offset-triple index.
     *
     * @param index zero-based part index
     * @return offset-array index
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    private int checkedOffset(final int index) {
        return Objects.checkIndex(index, this.size()) * 3;
    }

    /**
     * Classifies the shape from its unit names in the specified precedence order.
     *
     * @return immutable category
     */
    @NotNull
    private Category classify() {
        if (this.size() == 1 && isSuffix(this.unit(0))) {
            return Category.SUFFIXED_NUMBER;
        }
        boolean duration = true;
        for (int index = 0; index < this.size(); index++) {
            if (!isDurationUnit(this.unit(index))) {
                duration = false;
                break;
            }
        }
        if (duration) {
            return Category.DURATION;
        }
        if (this.size() == 1 && isSizeUnit(this.unit(0))) {
            return Category.SIZE;
        }
        return Category.OTHER;
    }

    /**
     * Scans one unsigned amount and its maximal ASCII unit run.
     *
     * @param text source sequence
     * @param start inclusive amount start
     * @param end exclusive scan bound
     * @param offsets optional destination offset array
     * @param target first destination index when {@code offsets} is non-null
     * @return exclusive unit end, or {@code -1} when no complete part starts at {@code start}
     */
    private static int scanPart(@NotNull final CharSequence text, final int start, final int end,
                                @Nullable final int[] offsets, final int target) {
        int position = start;
        if (position >= end || !isAsciiDigit(text.charAt(position))) {
            return -1;
        }
        if (text.charAt(position) == '0') {
            position++;
            if (position < end && (isAsciiDigit(text.charAt(position)) || text.charAt(position) == '_')) {
                return -1;
            }
        } else {
            position = scanDigits(text, position, end);
            if (position < 0) {
                return -1;
            }
        }
        if (position < end && text.charAt(position) == '.') {
            if (position + 1 >= end || !isAsciiDigit(text.charAt(position + 1))) {
                return -1;
            }
            position = scanDigits(text, position + 1, end);
            if (position < 0) {
                return -1;
            }
        }
        final int unitStart = position;
        while (position < end && isAsciiLetter(text.charAt(position))) {
            position++;
        }
        if (position == unitStart) {
            return -1;
        }
        if (offsets != null) {
            offsets[target] = start;
            offsets[target + 1] = unitStart;
            offsets[target + 2] = position;
        }
        return position;
    }

    /**
     * Scans a non-empty digit run whose underscores occur singly between digits.
     *
     * @param text source sequence
     * @param start inclusive first digit
     * @param end exclusive scan bound
     * @return exclusive end, or {@code -1} for a trailing or doubled underscore
     */
    private static int scanDigits(@NotNull final CharSequence text, final int start, final int end) {
        int position = start;
        while (position < end && isAsciiDigit(text.charAt(position))) {
            position++;
            if (position < end && text.charAt(position) == '_') {
                if (position + 1 >= end || !isAsciiDigit(text.charAt(position + 1))) {
                    return -1;
                }
                position++;
            }
        }
        return position;
    }

    /**
     * Tests membership without allocating a candidate string.
     *
     * @param values fixed unit strings
     * @param candidate candidate character sequence
     * @return whether one value has identical characters
     */
    private static boolean contains(@NotNull final List<String> values, @NotNull final CharSequence candidate) {
        for (final String value : values) {
            if (contentEquals(value, candidate)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Compares a string and arbitrary character sequence by content.
     *
     * @param value expected string
     * @param candidate candidate sequence
     * @return whether lengths and characters agree
     */
    private static boolean contentEquals(@NotNull final String value, @NotNull final CharSequence candidate) {
        if (value.length() != candidate.length()) {
            return false;
        }
        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) != candidate.charAt(index)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Tests the six case-sensitive numeric suffix names.
     *
     * @param unit candidate unit
     * @return whether it is a numeric suffix
     */
    private static boolean isSuffix(@NotNull final String unit) {
        return unit.length() == 1 && "LlFfDd".indexOf(unit.charAt(0)) >= 0;
    }

    /**
     * Tests an ASCII decimal digit.
     *
     * @param character candidate UTF-16 unit
     * @return whether it is between {@code 0} and {@code 9}
     */
    private static boolean isAsciiDigit(final char character) {
        return character >= '0' && character <= '9';
    }

    /**
     * Tests an ASCII letter accepted in a unit name.
     *
     * @param character candidate UTF-16 unit
     * @return whether it is an upper-case or lower-case ASCII letter
     */
    private static boolean isAsciiLetter(final char character) {
        return (character >= 'A' && character <= 'Z') || (character >= 'a' && character <= 'z');
    }

    /**
     * Classifies a shape by the names of all its unit parts.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Category {

        /**
         * One part using a Java numeric suffix.
         */
        SUFFIXED_NUMBER,

        /**
         * One or more parts using only frozen duration units.
         */
        DURATION,

        /**
         * One part using a frozen size unit.
         */
        SIZE,

        /**
         * Every other valid amount-and-unit shape.
         */
        OTHER
    }
}
