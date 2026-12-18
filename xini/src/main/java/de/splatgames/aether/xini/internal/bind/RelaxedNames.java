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

package de.splatgames.aether.xini.internal.bind;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/**
 * Derives exact, snake-case and kebab-case candidates for a Java component name.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RelaxedNames {

    /**
     * Prevents construction of the static name utility.
     *
     * @throws AssertionError always
     */
    private RelaxedNames() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns exact-only or deduplicated relaxed candidates in precedence order.
     *
     * <p>Words split at underscores, lower-or-digit to ASCII-upper transitions, and acronym-to-word transitions.
     * Only ASCII uppercase letters are folded; all non-ASCII code units remain unchanged.
     *
     * @param name non-empty Java component name
     * @param relaxed whether conventional spellings are included
     * @return one to three immutable candidate names
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     */
    @NotNull
    static List<String> candidates(@NotNull final String name, final boolean relaxed) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("name must not be empty");
        }
        if (!relaxed) {
            return List.of(name);
        }
        final List<String> words = new ArrayList<>();
        final StringBuilder word = new StringBuilder();
        for (int index = 0; index < name.length(); index++) {
            final char current = name.charAt(index);
            if (current == '_') {
                finish(words, word);
                continue;
            }
            final char previous = index == 0 ? 0 : name.charAt(index - 1);
            final char next = index + 1 == name.length() ? 0 : name.charAt(index + 1);
            final boolean lowerBoundary = asciiUpper(current) && (asciiLowercase(previous) || asciiDigit(previous));
            final boolean acronymBoundary = asciiUpper(previous) && asciiUpper(current) && asciiLowercase(next);
            if (word.length() > 0 && (lowerBoundary || acronymBoundary)) {
                finish(words, word);
            }
            word.append(asciiLower(current));
        }
        finish(words, word);
        final String snake = String.join("_", words);
        final String kebab = String.join("-", words);
        final LinkedHashSet<String> result = new LinkedHashSet<>();
        result.add(name);
        result.add(snake);
        result.add(kebab);
        return List.copyOf(result);
    }

    /**
     * Moves a non-empty accumulated word into the result.
     *
     * @param words result words
     * @param word current mutable word
     */
    private static void finish(@NotNull final List<String> words, @NotNull final StringBuilder word) {
        if (word.length() > 0) {
            words.add(word.toString());
            word.setLength(0);
        }
    }

    /**
     * Tests an ASCII uppercase letter.
     *
     * @param value code unit
     * @return whether it is between {@code A} and {@code Z}
     */
    private static boolean asciiUpper(final char value) {
        return value >= 'A' && value <= 'Z';
    }

    /**
     * Tests an ASCII lowercase letter.
     *
     * @param value code unit
     * @return whether it is between {@code a} and {@code z}
     */
    private static boolean asciiLowercase(final char value) {
        return value >= 'a' && value <= 'z';
    }

    /**
     * Tests an ASCII decimal digit.
     *
     * @param value code unit
     * @return whether it is between {@code 0} and {@code 9}
     */
    private static boolean asciiDigit(final char value) {
        return value >= '0' && value <= '9';
    }

    /**
     * Folds one ASCII uppercase letter to lowercase.
     *
     * @param value code unit
     * @return folded or unchanged code unit
     */
    private static char asciiLower(final char value) {
        return asciiUpper(value) ? (char) (value + ('a' - 'A')) : value;
    }
}
