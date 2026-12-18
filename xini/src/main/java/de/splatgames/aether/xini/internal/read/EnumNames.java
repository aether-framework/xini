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

package de.splatgames.aether.xini.internal.read;

import de.splatgames.aether.xini.internal.failure.Bounded;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Matches Java enum constant names under strict and lenient accessor rules.
 *
 * <p>Lenient matching is locale-free: only ASCII letters fold, hyphen equals underscore, and only ASCII space and tab
 * are stripped at the ends. Enumeration follows declaration order and stops collecting ambiguity details after two
 * names.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class EnumNames {

    /**
     * Maximum constants shown by a listing.
     */
    private static final int LISTING_LIMIT = 8;

    /**
     * Prevents construction of the static matcher.
     *
     * @throws AssertionError always
     */
    private EnumNames() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds a constant whose name equals the decoded text.
     *
     * @param <E> enum type
     * @param type enum class
     * @param text decoded text
     * @return the exact constant, or {@code null}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code type} is not an enum class
     */
    @Nullable
    public static <E extends Enum<E>> E exact(@NotNull final Class<E> type, @NotNull final String text) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(text, "text");
        final E[] constants = constants(type);
        for (final E constant : constants) {
            if (constant.name().equals(text)) {
                return constant;
            }
        }
        return null;
    }

    /**
     * Finds a unique lenient match, with exact spelling taking precedence.
     *
     * @param <E> enum type
     * @param type enum class
     * @param view scalar string view
     * @return constant or the first two ambiguous names
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code type} is not an enum class
     */
    @NotNull
    public static <E extends Enum<E>> Match<E> lenient(@NotNull final Class<E> type, @NotNull final String view) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(view, "view");
        final E[] constants = constants(type);
        for (final E constant : constants) {
            if (constant.name().equals(view)) {
                return new Match<>(constant, List.of());
            }
        }
        final String trimmed = trim(view);
        E match = null;
        final List<String> ambiguous = new ArrayList<>(2);
        for (final E constant : constants) {
            if (equalLenient(constant.name(), trimmed)) {
                if (match == null) {
                    match = constant;
                    ambiguous.add(Bounded.head(constant.name()));
                } else {
                    ambiguous.add(Bounded.head(constant.name()));
                    return new Match<>(null, ambiguous);
                }
            }
        }
        return new Match<>(match, List.of());
    }

    /**
     * Lists at most eight constant names in declaration order.
     *
     * @param type enum class
     * @return bounded comma-separated constant listing
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if {@code type} is not an enum class
     */
    @NotNull
    public static String listing(@NotNull final Class<? extends Enum<?>> type) {
        Objects.requireNonNull(type, "type");
        final Enum<?>[] constants = constants(type);
        final StringBuilder result = new StringBuilder();
        final int limit = Math.min(constants.length, LISTING_LIMIT);
        for (int index = 0; index < limit; index++) {
            if (index > 0) {
                result.append(", ");
            }
            result.append('`').append(Bounded.head(constants[index].name())).append('`');
        }
        if (constants.length > limit) {
            result.append(" and ").append(constants.length - limit).append(" more");
        }
        return result.toString();
    }

    /**
     * Reads and validates enum constants through allowed class metadata.
     *
     * @param <E> enum type
     * @param type enum class
     * @return declared constants
     * @throws IllegalArgumentException if the class has no enum constants
     */
    @NotNull
    private static <E extends Enum<?>> E[] constants(@NotNull final Class<E> type) {
        final E[] constants = type.getEnumConstants();
        if (constants == null) {
            throw new IllegalArgumentException("not an enum class: " + type.getName());
        }
        return constants;
    }

    /**
     * Strips ASCII spaces and tabs from both ends.
     *
     * @param text input text
     * @return stripped text
     */
    @NotNull
    private static String trim(@NotNull final String text) {
        int start = 0;
        int end = text.length();
        while (start < end && isBlank(text.charAt(start))) {
            start++;
        }
        while (end > start && isBlank(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end);
    }

    /**
     * Reports an ASCII blank.
     *
     * @param character character to inspect
     * @return whether it is space or tab
     */
    private static boolean isBlank(final char character) {
        return character == ' ' || character == '\t';
    }

    /**
     * Compares names after ASCII folding and hyphen normalization.
     *
     * @param left first text
     * @param right second text
     * @return whether their normalized units are equal
     */
    private static boolean equalLenient(@NotNull final String left, @NotNull final String right) {
        if (left.length() != right.length()) {
            return false;
        }
        for (int index = 0; index < left.length(); index++) {
            if (fold(left.charAt(index)) != fold(right.charAt(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Folds one ASCII name unit without locale-sensitive Unicode mappings.
     *
     * @param character input unit
     * @return normalized unit
     */
    private static char fold(final char character) {
        if (character == '-') {
            return '_';
        }
        return character >= 'A' && character <= 'Z' ? (char) (character + ('a' - 'A')) : character;
    }

    /**
     * Carries a unique constant or the names that made a match ambiguous.
     *
     * @param <E> enum type
     * @param constant unique constant, or null
     * @param ambiguous first two ambiguous names
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Match<E extends Enum<E>>(@Nullable E constant,
                                           @NotNull @Unmodifiable List<String> ambiguous) {
        /**
         * Copies ambiguity details.
         *
         * @throws NullPointerException if {@code ambiguous} or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Match {
            ambiguous = List.copyOf(Objects.requireNonNull(ambiguous, "ambiguous"));
        }
    }
}
