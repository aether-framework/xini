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

package de.splatgames.aether.xini.runtime.builtin;

import de.splatgames.aether.nodes.runtime.EvaluationCancelled;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Compares the linear search with a search that tries every place, and counts what it reads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextSearchTest {

    @Test
    @DisplayName("every place of a random text over two letters equals the one found by trying all")
    void agreesWithNaiveSearch() {
        final Random random = new Random(20_261_214L);
        for (int round = 0; round < 20_000; round++) {
            final String text = letters(random, random.nextInt(24));
            final String needle = letters(random, 1 + random.nextInt(6));
            final TextSearch search = new TextSearch(context(), needle);
            for (int from = 0; from <= text.length(); from++) {
                assertThat(search.next(context(), text, from)).as("%s in %s from %d", needle, text, from)
                        .isEqualTo(naive(text, needle, from));
            }
        }
    }

    @Test
    @DisplayName("a needle with characters above U+FFFF is found at the start of a character only")
    void findsSupplementaryCharacters() {
        final String text = "😁😀😀";
        final TextSearch search = new TextSearch(context(), "😀");
        assertThat(search.next(context(), text, 0)).isEqualTo(2);
        assertThat(search.next(context(), text, 4)).isEqualTo(4);
        assertThat(search.next(context(), text, 6)).isEqualTo(-1);
    }

    @Test
    @DisplayName("an unfriendly needle reads no unit of the text twice and compares at most twice per unit")
    void comparesLinearly() {
        final int length = 100_000;
        final String[] needles = {"a".repeat(999) + 'b', "ab".repeat(500) + 'c', 'b' + "a".repeat(999),
                "a".repeat(500) + 'b' + "a".repeat(499), "aab".repeat(333) + 'a'};
        final String[] texts = {"a".repeat(length), "ab".repeat(length / 2), "aab".repeat(length / 3),
                ("a".repeat(998) + 'b').repeat(length / 999)};
        for (final String pattern : needles) {
            for (final String content : texts) {
                final CountingText text = new CountingText(content);
                final CountingText needle = new CountingText(pattern);
                final TextSearch search = new TextSearch(context(), needle);
                int from = 0;
                while (from >= 0) {
                    final int found = search.next(context(), text, from);
                    from = found < 0 ? -1 : found + pattern.length();
                }
                assertThat(text.reads()).isLessThanOrEqualTo(content.length());
                assertThat(needle.reads()).isLessThanOrEqualTo(2L * content.length() + 3L * pattern.length());
            }
        }
    }

    @Test
    @DisplayName("a cancelled context stops the search and the preparation of a long needle")
    void observesCancellation() {
        final ExecutionContext cancelled = context();
        cancelled.cancel();
        final TextSearch search = new TextSearch(context(), "b");
        final String text = "a".repeat(100_000);
        assertThatExceptionOfType(EvaluationCancelled.class).isThrownBy(() -> search.next(cancelled, text, 0));
        final ExecutionContext other = context();
        other.cancel();
        assertThatExceptionOfType(EvaluationCancelled.class).isThrownBy(() -> new TextSearch(other, text));
    }

    /**
     * Searches by trying every place.
     *
     * @param text text to search
     * @param needle text to find
     * @param from first place
     * @return first match, or {@code -1}
     */
    private static int naive(@NotNull final String text, @NotNull final String needle, final int from) {
        for (int start = from; start + needle.length() <= text.length(); start++) {
            if (text.startsWith(needle, start)) {
                return start;
            }
        }
        return -1;
    }

    /**
     * Creates a random text over two letters.
     *
     * @param random source of randomness
     * @param length number of letters
     * @return the text
     */
    @NotNull
    private static String letters(@NotNull final Random random, final int length) {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < length; index++) {
            text.append(random.nextBoolean() ? 'a' : 'b');
        }
        return text.toString();
    }

    /**
     * Creates a context.
     *
     * @return fresh context with the default limits
     */
    @NotNull
    private static ExecutionContext context() {
        return ExecutionContext.create();
    }
}
