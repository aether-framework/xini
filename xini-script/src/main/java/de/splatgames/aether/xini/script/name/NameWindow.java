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

package de.splatgames.aether.xini.script.name;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;

/**
 * Many names, arranged so that the ones spelled almost like a wrong name are found without comparing all of them.
 *
 * <p>A name with a typing mistake shares its beginning or its end with the name that was meant, so the neighbours of
 * the wrong name in the order of the names and in the order of the reversed names are the ones to compare. A list that
 * is not longer than one search looks at is compared as a whole.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class NameWindow {

    /**
     * Neighbours taken on each side of the wrong name in each of the two orders.
     */
    private static final int REACH = NearNames.MAX_CANDIDATES / 4;

    /**
     * The symbols in the order in which they are given out.
     */
    @NotNull private final List<XiniSymbol> symbols;
    /**
     * The names in their order, each with the position of its symbol.
     */
    @NotNull private final Order forward;
    /**
     * The reversed names in their order, each with the position of its symbol.
     */
    @NotNull private final Order backward;

    /**
     * Arranges the names of symbols.
     *
     * @param symbols the symbols, the most likely ones first
     * @throws NullPointerException if {@code symbols} is {@code null}
     */
    NameWindow(@NotNull final List<XiniSymbol> symbols) {
        this.symbols = List.copyOf(symbols);
        final boolean small = this.symbols.size() <= NearNames.MAX_CANDIDATES;
        this.forward = Order.of(small ? List.of() : this.symbols, name -> name);
        this.backward = Order.of(small ? List.of() : this.symbols, NameWindow::reversed);
    }

    /**
     * Returns the symbols whose names can be what a wrong name stands for.
     *
     * @param name the wrong name, normalised
     * @return at most {@value NearNames#MAX_CANDIDATES} symbols, in the order in which they were given
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Unmodifiable List<XiniSymbol> near(@NotNull final String name) {
        if (this.symbols.size() <= NearNames.MAX_CANDIDATES) {
            return this.symbols;
        }
        final BitSet picked = new BitSet(this.symbols.size());
        this.forward.pick(name, picked);
        this.backward.pick(reversed(name), picked);
        final List<XiniSymbol> near = new ArrayList<>(picked.cardinality());
        for (int index = picked.nextSetBit(0); index >= 0; index = picked.nextSetBit(index + 1)) {
            near.add(this.symbols.get(index));
        }
        return List.copyOf(near);
    }

    /**
     * Reverses a name.
     *
     * @param name the name
     * @return its characters from the last to the first
     */
    @NotNull
    private static String reversed(@NotNull final String name) {
        return new StringBuilder(name).reverse().toString();
    }

    /**
     * Names in one order.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Order {

        /**
         * The keys in their order.
         */
        @NotNull private final String[] keys;
        /**
         * The position of the symbol of each key.
         */
        @NotNull private final int[] positions;

        /**
         * Stores a sorted order.
         *
         * @param keys the keys in their order
         * @param positions the position of the symbol of each key
         */
        private Order(@NotNull final String[] keys, @NotNull final int[] positions) {
            this.keys = keys;
            this.positions = positions;
        }

        /**
         * Sorts the names of symbols.
         *
         * @param symbols the symbols
         * @param key what a name is sorted by
         * @return the order
         */
        @NotNull
        private static Order of(@NotNull final List<XiniSymbol> symbols,
                                @NotNull final UnaryOperator<String> key) {
            final String[] unsorted = symbols.stream().map(symbol -> key.apply(symbol.name().text()))
                    .toArray(String[]::new);
            final int[] positions = IntStream.range(0, unsorted.length).boxed()
                    .sorted(Comparator.comparing(index -> unsorted[index]))
                    .mapToInt(Integer::intValue).toArray();
            return new Order(Arrays.stream(positions).mapToObj(index -> unsorted[index]).toArray(String[]::new),
                    positions);
        }

        /**
         * Marks the neighbours of a key.
         *
         * @param key the key of the wrong name
         * @param picked receives the positions of the symbols
         */
        private void pick(@NotNull final String key, @NotNull final BitSet picked) {
            final int found = Arrays.binarySearch(this.keys, key);
            final int at = found >= 0 ? found : -found - 1;
            for (int index = Math.max(0, at - REACH); index < Math.min(this.keys.length, at + REACH); index++) {
                picked.set(this.positions[index]);
            }
        }
    }
}
