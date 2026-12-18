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

package de.splatgames.aether.xini.runtime.value;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the key index stays balanced for every order of insertion, also when all keys have the same hash.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KeyIndexTest {

    /**
     * Number of keys, all of one hash.
     */
    private static final int KEYS = 8_192;

    @ParameterizedTest
    @EnumSource(Order.class)
    @DisplayName("8,192 keys of equal hash need at most 18 comparisons, in whatever order they arrive")
    void staysBalanced(@NotNull final Order order) {
        final List<String> keys = order.arrange();
        KeyIndex root = null;
        for (int position = 0; position < KEYS; position++) {
            root = KeyIndex.plus(root, keys.get(position), position);
        }

        assertThat(keys).allMatch(key -> key.hashCode() == keys.getFirst().hashCode());
        // 1.45 * log2(8194) is 18.8
        assertThat(KeyIndex.height(root)).isBetween(14, 18);
        for (int position = 0; position < KEYS; position++) {
            assertThat(KeyIndex.find(root, keys.get(position))).isEqualTo(position);
        }
        assertThat(KeyIndex.find(root, "Aa")).isEqualTo(-1);
    }

    @ParameterizedTest
    @EnumSource(Order.class)
    @DisplayName("an index built at once has the smallest height and finds every key")
    void buildsBalanced(@NotNull final Order order) {
        final List<String> keys = order.arrange();
        final KeyIndex root = KeyIndex.of(KeyIndex.sorted(keys.toArray()));

        assertThat(KeyIndex.height(root)).isEqualTo(14);
        for (int position = 0; position < KEYS; position++) {
            assertThat(KeyIndex.find(root, keys.get(position))).isEqualTo(position);
        }
    }

    /**
     * Names the orders in which the keys arrive.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Order {
        /**
         * Smallest key first.
         */
        ASCENDING,
        /**
         * Largest key first.
         */
        DESCENDING,
        /**
         * Smallest and largest remaining key in turns.
         */
        ALTERNATING,
        /**
         * No order, from a fixed seed.
         */
        SHUFFLED;

        /**
         * Returns the keys in this order.
         *
         * @return 8,192 distinct strings of equal hash
         */
        @NotNull
        private List<String> arrange() {
            final String[] keys = new String[KEYS];
            for (int number = 0; number < KEYS; number++) {
                final StringBuilder key = new StringBuilder();
                for (int bit = 12; bit >= 0; bit--) {
                    key.append((number >>> bit & 1) == 0 ? "Aa" : "BB");
                }
                final int place = switch (this) {
                    case ASCENDING, SHUFFLED -> number;
                    case DESCENDING -> KEYS - 1 - number;
                    case ALTERNATING -> number < KEYS / 2 ? 2 * number : 2 * (KEYS - 1 - number) + 1;
                };
                keys[place] = key.toString();
            }
            final List<String> arranged = Arrays.asList(keys);
            if (this == SHUFFLED) {
                Collections.shuffle(arranged, new Random(42L));
            }
            return arranged;
        }
    }
}
