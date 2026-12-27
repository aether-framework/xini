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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Checks the spellings of feature names, release lines and releases.
 *
 * <p>A feature name is {@code area "." word}: the area starts with a lower-case ASCII letter and continues with letters
 * and digits, the word continues with letters, digits and underscores, and the whole name has at most
 * {@value #MAX_NAME_LENGTH} characters. A release line is two numbers joined by a dot and a release three; a number is
 * {@code 0} or starts with a non-zero digit. The parser and the feature table share these checks so that a name the
 * table accepts is exactly a name a {@code #feature} line can write. Each check reads its argument once.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class FeatureNames {

    /**
     * Longest feature name in characters.
     */
    public static final int MAX_NAME_LENGTH = 64;

    /**
     * Longest number of a release line that is still compared numerically; longer numbers are rejected.
     */
    private static final int MAX_NUMBER_DIGITS = 9;

    /**
     * Prevents instances of the static utility.
     */
    private FeatureNames() {
        throw new AssertionError("no instances");
    }

    /**
     * Reports whether a text is a feature name.
     *
     * @param text candidate name
     * @return {@code true} when the text matches {@code area "." word} within the length limit
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isName(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final int length = text.length();
        if (length < 3 || length > MAX_NAME_LENGTH || !isLower(text.charAt(0))) {
            return false;
        }
        int index = 1;
        while (index < length && (isLower(text.charAt(index)) || isDigit(text.charAt(index)))) {
            index++;
        }
        if (index >= length - 1 || text.charAt(index) != '.' || !isLower(text.charAt(index + 1))) {
            return false;
        }
        index += 2;
        while (index < length) {
            final char unit = text.charAt(index);
            if (!isLower(unit) && !isDigit(unit) && unit != '_') {
                return false;
            }
            index++;
        }
        return true;
    }

    /**
     * Reports whether a text is a release line such as {@code 0.3}.
     *
     * @param text candidate release line
     * @return {@code true} for two numbers joined by one dot
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isReleaseLine(@NotNull final String text) {
        return numbers(Objects.requireNonNull(text, "text")) == 2;
    }

    /**
     * Reports whether a text is a release such as {@code 0.3.1}.
     *
     * @param text candidate release
     * @return {@code true} for three numbers joined by dots
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isRelease(@NotNull final String text) {
        return numbers(Objects.requireNonNull(text, "text")) == 3;
    }

    /**
     * Compares two release lines numerically.
     *
     * @param left first release line
     * @param right second release line
     * @return a negative number, zero or a positive number as {@code left} is older than, equal to or newer than
     *         {@code right}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if an argument is not a release line
     */
    @Contract(pure = true)
    public static int compareLines(@NotNull final String left, @NotNull final String right) {
        final long leftValue = value(Objects.requireNonNull(left, "left"));
        final long rightValue = value(Objects.requireNonNull(right, "right"));
        return Long.compare(leftValue, rightValue);
    }

    /**
     * Returns the major number of a release line or language version.
     *
     * @param line release line or language version such as {@code 1.1}
     * @return the number before the dot
     * @throws NullPointerException if {@code line} is {@code null}
     * @throws IllegalArgumentException if {@code line} is not two numbers joined by a dot
     */
    @Contract(pure = true)
    public static int major(@NotNull final String line) {
        return (int) (value(Objects.requireNonNull(line, "line")) >>> 32);
    }

    /**
     * Returns the minor number of a release line or language version.
     *
     * @param line release line or language version such as {@code 1.1}
     * @return the number after the dot
     * @throws NullPointerException if {@code line} is {@code null}
     * @throws IllegalArgumentException if {@code line} is not two numbers joined by a dot
     */
    @Contract(pure = true)
    public static int minor(@NotNull final String line) {
        return (int) (value(Objects.requireNonNull(line, "line")) & 0xFFFF_FFFFL);
    }

    /**
     * Packs a release line into one comparable number, the major number in the upper half.
     *
     * @param line release line
     * @return packed major and minor number
     * @throws IllegalArgumentException if {@code line} is not a release line
     */
    private static long value(@NotNull final String line) {
        if (!isReleaseLine(line)) {
            throw new IllegalArgumentException("not a release line: " + line);
        }
        final int dot = line.indexOf('.');
        return (Long.parseLong(line.substring(0, dot)) << 32) | Long.parseLong(line.substring(dot + 1));
    }

    /**
     * Counts the dot-separated numbers of a text.
     *
     * @param text candidate text
     * @return number of numbers, or {@code -1} when the text is not a dot-separated list of numbers
     */
    private static int numbers(@NotNull final String text) {
        final int length = text.length();
        int count = 0;
        int index = 0;
        while (index < length) {
            final int start = index;
            while (index < length && isDigit(text.charAt(index))) {
                index++;
            }
            final int digits = index - start;
            if (digits == 0 || digits > MAX_NUMBER_DIGITS || digits > 1 && text.charAt(start) == '0') {
                return -1;
            }
            count++;
            if (index < length) {
                if (text.charAt(index) != '.' || index == length - 1) {
                    return -1;
                }
                index++;
            }
        }
        return count == 0 ? -1 : count;
    }

    /**
     * Tests a lower-case ASCII letter.
     *
     * @param unit UTF-16 unit
     * @return whether the unit is {@code a} to {@code z}
     */
    private static boolean isLower(final char unit) {
        return unit >= 'a' && unit <= 'z';
    }

    /**
     * Tests an ASCII digit.
     *
     * @param unit UTF-16 unit
     * @return whether the unit is {@code 0} to {@code 9}
     */
    private static boolean isDigit(final char unit) {
        return unit >= '0' && unit <= '9';
    }
}
