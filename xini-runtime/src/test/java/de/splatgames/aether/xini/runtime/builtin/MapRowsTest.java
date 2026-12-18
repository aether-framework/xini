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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.XiniList;
import de.splatgames.aether.xini.runtime.value.XiniMap;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies the methods of maps and the methods that change a list or a map, for receivers of several storage nodes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MapRowsTest {

    /**
     * Type of a list of {@code int}.
     */
    @NotNull
    private static final CheckType INTS = CheckType.listOf(CheckType.INT);

    /**
     * Type of a map from {@code int} to {@code int}.
     */
    @NotNull
    private static final CheckType TABLE = CheckType.mapOf(CheckType.INT, CheckType.INT);

    @ParameterizedTest(name = "{0} of {1}")
    @DisplayName("a receiver with several storage nodes costs its exact steps and units and stays as it was")
    @CsvSource(textBlock = """
            Map.len,         33, 1, 0
            Map.keys,        33, 34, 34
            Map.values,      33, 34, 34
            Map.entries,     33, 34, 133
            Map.merge,       33, 67, 67
            Map.insert,      33, 1, 16
            Map.remove,      33, 34, 65
            List.push,       33, 1, 16
            List.insert,     33, 34, 49
            List.remove,     33, 33, 48
            Map.len,       1025, 1, 0
            Map.keys,      1025, 1026, 1026
            Map.values,    1025, 1026, 1026
            Map.entries,   1025, 1026, 4101
            Map.merge,     1025, 2051, 2051
            Map.insert,    1025, 1, 16
            Map.remove,    1025, 1026, 2049
            List.push,     1025, 1, 16
            List.insert,   1025, 1026, 1041
            List.remove,   1025, 1025, 1040
            """)
    void chargesLargeReceivers(@NotNull final String name, final int size, final long steps, final long units) {
        final Object receiver = name.startsWith("Map") ? table(size) : list(size);
        final ExecutionContext context = context(steps, units);
        final TestCall call = call(name, receiver);

        call.execute(link(name, call), context);

        assertThat(context.stepsUsed()).isEqualTo(steps);
        assertThat(context.allocationUnitsUsed()).isEqualTo(units);
        assertThat(receiver).isEqualTo(name.startsWith("Map") ? table(size) : list(size));
        assertThatExceptionOfType(StepLimitExceeded.class).isThrownBy(() -> call.execute(link(name, call),
                context(steps - 1L, units)));
    }

    @Test
    @DisplayName("a large map merges in the order of its keys, then the new keys of the other map in their order")
    void mergesLargeMaps() {
        final XiniMap left = table(1_025);
        final XiniMap right = XiniMap.of(ExecutionContext.create(), 2_000, List.of(2_000L, 5L, 1_999L),
                List.of(-1L, -2L, -3L));
        final TestCall call = new TestCall(List.of(TABLE, TABLE), List.of(left, right), null, 2_000);

        final XiniMap merged = (XiniMap) call.execute(link("Map.merge", call), ExecutionContext.create());

        assertThat(merged.size()).isEqualTo(1_027);
        assertThat(merged.keys().subList(0, 6)).containsExactly(0L, 1L, 2L, 3L, 4L, 5L);
        assertThat(merged.keys().subList(1_024, 1_027)).containsExactly(1_024L, 2_000L, 1_999L);
        assertThat(merged.get(5L)).isEqualTo(-2L);
        assertThat(merged.get(4L)).isEqualTo(4L);
    }

    @Test
    @DisplayName("a merge of 2^14 keys per side costs one step per entry, the work of its linear pass")
    void chargesMergesOfLargeMapsByTheirWork() {
        final int size = 1 << 14;
        final XiniMap left = table(size);
        final XiniMap right = XiniMap.of(ExecutionContext.create(), 2 * size,
                LongStream.range(size / 2, size / 2 + size).boxed().toList(),
                LongStream.range(size / 2, size / 2 + size).boxed().toList());
        final TestCall call = new TestCall(List.of(TABLE, TABLE), List.of(left, right), null, 2 * size);
        final ExecutionContext context = context(1L + 2L * size, 4L * size);

        final XiniMap merged = (XiniMap) call.execute(link("Map.merge", call), context);

        assertThat(context.stepsUsed()).isEqualTo(1L + 2L * size);
        assertThat(merged.size()).isEqualTo(size + size / 2);
        assertThat(merged.get((long) size + 5L)).isEqualTo((long) size + 5L);
        assertThatExceptionOfType(StepLimitExceeded.class).isThrownBy(() -> call.execute(link("Map.merge", call),
                context(2L * size, 4L * size)));
    }

    @Test
    @DisplayName("a merge of keys that share one hash charges every unit its comparisons read, both maps' keys")
    void chargesEqualHashKeysByTheirLength() {
        final int blocks = 10;
        final List<String> all = collidingKeys(blocks);
        final List<String> first = all.subList(0, 3 * all.size() / 4);
        final List<String> second = all.subList(all.size() / 2, all.size());
        final CheckType type = CheckType.mapOf(CheckType.STRING, CheckType.INT);
        final XiniMap left = XiniMap.of(ExecutionContext.create(), all.size(), first, first.stream()
                .map(key -> 1L).toList());
        final XiniMap right = XiniMap.of(ExecutionContext.create(), all.size(), second, second.stream()
                .map(key -> 2L).toList());
        final TestCall call = new TestCall(List.of(type, type), List.of(left, right), null, all.size());
        final long units = (long) blocks * 2L * (first.size() + second.size());
        final ExecutionContext context = context(1_000_000L, 1_000_000L);

        final XiniMap merged = (XiniMap) call.execute(link("Map.merge", call), context);

        assertThat(context.stepsUsed()).isEqualTo(1L + first.size() + second.size() + units);
        assertThat(merged.size()).isEqualTo(all.size());
        assertThat(merged.keys()).startsWith(first.toArray()).endsWith(all.get(all.size() - 1));
        assertThat(merged.get(all.get(0))).isEqualTo(1L);
        assertThat(merged.get(all.get(all.size() / 2))).isEqualTo(2L);
        assertThat(merged.get(all.get(all.size() - 1))).isEqualTo(2L);
    }

    @Test
    @DisplayName("a merge equals the map of the pairs written one after the other, for keys of every overlap")
    void mergesLikeTheWrittenPairs() {
        final Random random = new Random(7L);
        for (int round = 0; round < 300; round++) {
            final List<Long> leftKeys = distinct(random, random.nextInt(40));
            final List<Long> rightKeys = distinct(random, random.nextInt(40));
            final XiniMap left = XiniMap.of(ExecutionContext.create(), 100, leftKeys, leftKeys.stream()
                    .map(key -> key * 10L).toList());
            final XiniMap right = XiniMap.of(ExecutionContext.create(), 100, rightKeys, rightKeys.stream()
                    .map(key -> key * 10L + 1L).toList());
            final TestCall call = new TestCall(List.of(TABLE, TABLE), List.of(left, right), null, 100);
            final List<Object> keys = new ArrayList<>(left.keys());
            keys.addAll(right.keys());
            final List<Object> values = new ArrayList<>(left.values());
            values.addAll(right.values());

            final XiniMap merged = (XiniMap) call.execute(link("Map.merge", call), ExecutionContext.create());

            final XiniMap expected = XiniMap.of(ExecutionContext.create(), 200, keys, values);
            assertThat(merged).isEqualTo(expected);
            assertThat(merged.keys()).isEqualTo(expected.keys());
            for (final Object key : expected.keys()) {
                assertThat(merged.get(key)).isEqualTo(expected.get(key));
                assertThat(merged.containsKey(key)).isTrue();
            }
            assertThat(merged.containsKey(-1L)).isFalse();
            final XiniMap grown = merged.with(ExecutionContext.create(), 200, 1_000L, 5L);
            assertThat(grown.get(1_000L)).isEqualTo(5L);
            assertThat(grown.size()).isEqualTo(merged.size() + 1);
        }
    }

    @Test
    @DisplayName("a result longer than the limit is refused before anything is charged or built")
    void limitsResults() {
        final TestCall push = new TestCall(List.of(INTS, CheckType.INT), List.of(list(3), 9L), null, 3);
        final TestCall insert = new TestCall(List.of(TABLE, CheckType.INT, CheckType.INT),
                List.of(table(3), 7L, 9L), null, 3);
        final TestCall replace = new TestCall(List.of(TABLE, CheckType.INT, CheckType.INT),
                List.of(table(3), 2L, 9L), null, 3);
        final TestCall merge = new TestCall(List.of(TABLE, TABLE), List.of(table(3), single(7L)), null, 3);

        for (final String[] attempt : new String[][]{{"List.push", "1"}, {"Map.insert", "1"}, {"Map.merge", "5"}}) {
            final TestCall call = switch (attempt[0]) {
                case "List.push" -> push;
                case "Map.insert" -> insert;
                default -> merge;
            };
            final ExecutionContext context = context(100L, 100L);
            assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> call.execute(link(attempt[0], call), context))
                    .satisfies(trap -> assertThat(trap.code()).isSameAs(XiniRuntimeCodes.ALLOCATION_LIMIT))
                    .satisfies(trap -> assertThat(trap.location()).isEqualTo(TestCall.SPAN));
            assertThat(context.stepsUsed()).as(attempt[0]).isEqualTo(Long.parseLong(attempt[1]));
            assertThat(context.allocationUnitsUsed()).as(attempt[0]).isZero();
        }
        assertThat(((XiniMap) replace.execute(link("Map.insert", replace), ExecutionContext.create())).get(2L))
                .isEqualTo(9L);
    }

    @Test
    @DisplayName("a string key that equals one of the map but is another object is found and charged")
    void findsEqualKeys() {
        final CheckType type = CheckType.mapOf(CheckType.STRING, CheckType.INT);
        final XiniMap map = XiniMap.of(ExecutionContext.create(), 10, List.of("port"), List.of(80L));
        final String key = new String(new char[]{'p', 'o', 'r', 't'});
        final ExecutionContext context = context(100L, 100L);
        final TestCall get = new TestCall(List.of(type, CheckType.STRING), List.of(map, key), null, 10);
        final TestCall remove = new TestCall(List.of(type, CheckType.STRING), List.of(map, key), null, 10);

        assertThat(get.execute(link("Map.get", get), context)).isEqualTo(XiniVariant.some(context, 80L));
        assertThat(((XiniMap) remove.execute(link("Map.remove", remove), context)).isEmpty()).isTrue();
        assertThat(context.stepsUsed()).isEqualTo(5L + 6L);
        assertThat(map.get("port")).isEqualTo(80L);
    }

    /**
     * Creates the call of a function on a receiver; the further arguments are the key or index 0 and the value 9.
     *
     * @param name name of the function
     * @param receiver list or map
     * @return the call
     */
    @NotNull
    private static TestCall call(@NotNull final String name, @NotNull final Object receiver) {
        final CheckType type = receiver instanceof XiniMap ? TABLE : INTS;
        final List<CheckType> types = new ArrayList<>(List.of(type));
        final List<Object> values = new ArrayList<>(List.of(receiver));
        switch (name) {
            case "Map.merge" -> {
                types.add(type);
                values.add(receiver);
            }
            case "List.push" -> {
                types.add(CheckType.INT);
                values.add(9L);
            }
            case "Map.insert", "List.insert" -> {
                types.addAll(List.of(CheckType.INT, CheckType.INT));
                values.addAll(List.of(0L, 9L));
            }
            case "Map.remove", "List.remove" -> {
                types.add(CheckType.INT);
                values.add(0L);
            }
            default -> {
                // the other functions take the receiver alone
            }
        }
        return new TestCall(types, values, null, TestCall.MAX_LENGTH);
    }

    /**
     * Creates keys of one hash: every way to write {@code Aa} or {@code BB} as each of some blocks.
     *
     * @param blocks number of blocks
     * @return {@code 2^blocks} different strings of the length {@code 2 * blocks}
     */
    @NotNull
    private static List<String> collidingKeys(final int blocks) {
        final List<String> keys = new ArrayList<>();
        for (int bits = 0; bits < 1 << blocks; bits++) {
            final StringBuilder key = new StringBuilder();
            for (int block = 0; block < blocks; block++) {
                key.append((bits >> block & 1) == 0 ? "Aa" : "BB");
            }
            keys.add(key.toString());
        }
        return keys;
    }

    /**
     * Chooses distinct numbers below one hundred in a random order.
     *
     * @param random source of the numbers
     * @param count number of keys
     * @return the keys
     */
    @NotNull
    private static List<Long> distinct(@NotNull final Random random, final int count) {
        final List<Long> numbers = new ArrayList<>(LongStream.range(0L, 60L).boxed().toList());
        Collections.shuffle(numbers, random);
        return new ArrayList<>(numbers.subList(0, count));
    }

    /**
     * Links a function of the standard table.
     *
     * @param name name of the function
     * @param call call site
     * @return compiled call
     */
    @NotNull
    private static BuiltinCode link(@NotNull final String name, @NotNull final TestCall call) {
        return Objects.requireNonNull(BuiltinTable.standard().find(name), name).link(call);
    }

    /**
     * Creates the list of the numbers from zero.
     *
     * @param size number of elements
     * @return the list
     */
    @NotNull
    private static XiniList list(final int size) {
        return XiniList.of(ExecutionContext.create(), TestCall.MAX_LENGTH, LongStream.range(0L, size).boxed().toList());
    }

    /**
     * Creates the map from each number from zero to itself.
     *
     * @param size number of entries
     * @return the map
     */
    @NotNull
    private static XiniMap table(final int size) {
        final List<Long> numbers = LongStream.range(0L, size).boxed().toList();
        return XiniMap.of(ExecutionContext.create(), TestCall.MAX_LENGTH, numbers, numbers);
    }

    /**
     * Creates a map of one entry from a number to itself.
     *
     * @param key the number
     * @return the map
     */
    @NotNull
    private static XiniMap single(final long key) {
        return XiniMap.of(ExecutionContext.create(), TestCall.MAX_LENGTH, List.of(key), List.of(key));
    }

    /**
     * Creates a context with limits for steps and units.
     *
     * @param steps step limit
     * @param units allocation limit, at least one
     * @return fresh context
     */
    @NotNull
    private static ExecutionContext context(final long steps, final long units) {
        return ExecutionContext.builder().limits(ExecutionLimits.DEFAULTS.withMaxSteps(steps)
                .withMaxAllocationUnits(Math.max(1L, units))).build();
    }
}
