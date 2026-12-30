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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies charged ordered maps, key validation, replacement and bounded missing-key traps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniMapTest {

    @Test
    @DisplayName("repeated keys replace values at their first position while every pair is charged")
    void replacesRepeatedKeys() {
        final ExecutionContext context = context(100L);
        final XiniMap map = XiniMap.of(context, 8, List.of("a", "a"), List.of(1L, 2L));

        assertAll(
                () -> assertThat(context.allocationUnitsUsed()).isEqualTo(5L),
                () -> assertThat(map.size()).isEqualTo(1),
                () -> assertThat(map.get("a")).isEqualTo(2L),
                () -> assertThat(map.keys()).containsExactly("a"),
                () -> assertThat(map.values()).containsExactly(2L),
                () -> assertThat(map.containsKey("a")).isTrue(),
                () -> assertThat(map.containsKey("b")).isFalse(),
                () -> assertThatExceptionOfType(UnsupportedOperationException.class)
                        .isThrownBy(() -> map.keys().add("b")),
                () -> assertThat(map).hasToString("XiniMap[size=1]"));
    }

    @Test
    @DisplayName("map key carriers exclude floats composites and payload enum variants")
    void rejectsInvalidKeys() {
        final ExecutionContext context = context(100L);
        final XiniType type = XiniType.named("Mode");
        final XiniVariant struct = XiniVariant.struct(context, type, List.of());
        final XiniVariant payloadVariant = XiniVariant.variant(context, type, 0, "One", List.of(1L));

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        XiniMap.of(context, 2, List.of(1.0d), List.of(1L))),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        XiniMap.of(context, 2, List.of(struct), List.of(1L))),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        XiniMap.of(context, 2, List.of(payloadVariant), List.of(1L))));
    }

    @Test
    @DisplayName("missing keys use canonical bounded displays")
    void trapsMissingKeys() {
        final ExecutionContext context = context(1_000L);
        final XiniMap strings = XiniMap.of(context, 8, List.of("a"), List.of(1L));
        final XiniMap empty = XiniMap.empty();
        final XiniTrap text = catchThrowableOfType(
                XiniTrap.class, () -> strings.at(context, "b", XiniType.STRING));
        final XiniTrap unsigned = catchThrowableOfType(
                XiniTrap.class, () -> empty.at(context, -1L, IntegerKind.U64.type()));
        final String longKey = "x".repeat(300);
        final XiniTrap bounded = catchThrowableOfType(
                XiniTrap.class, () -> empty.at(context, longKey, XiniType.STRING));
        final String pairAtBoundary = "x".repeat(62) + "😀" + "y".repeat(300);
        final XiniTrap pairBounded = catchThrowableOfType(
                XiniTrap.class, () -> empty.at(context, pairAtBoundary, XiniType.STRING));

        assertAll(
                () -> assertThat(text.code()).isSameAs(XiniRuntimeCodes.KEY_NOT_IN_MAP),
                () -> assertThat(text.trapMessage().toPlainString()).isEqualTo("key `\"b\"` is not in the map"),
                () -> assertThat(unsigned.trapMessage().toPlainString())
                        .isEqualTo("key `18446744073709551615` is not in the map"),
                () -> assertThat(bounded.trapMessage().toPlainString()).contains("...")
                        .doesNotContain(longKey),
                () -> assertThat(pairBounded.trapMessage().toPlainString())
                        .contains("x".repeat(62) + "...")
                        .doesNotContain("😀"));
    }

    @Test
    @DisplayName("Java equality and hash are insertion-order sensitive and payload-free")
    void retainsEntryOrder() {
        final ExecutionContext context = context(100L);
        final XiniMap first = XiniMap.of(context, 4, List.of("a", "b"), List.of(1L, 2L));
        final XiniMap second = XiniMap.of(context, 4, List.of("b", "a"), List.of(2L, 1L));
        final XiniMap marker = XiniMap.of(context, 2, List.of("s3cr3t"), List.of("s3cr3t"));

        assertAll(
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.hashCode()).isNotEqualTo(second.hashCode()),
                () -> assertThat(first.weight()).isEqualTo(5L),
                () -> assertThat(first.depth()).isEqualTo(1),
                () -> assertThat(marker.toString()).doesNotContain("s3cr3t"),
                () -> assertThat(XiniMap.empty()).isSameAs(XiniMap.empty()));
    }

    @Test
    @DisplayName("one hundred thousand nested maps compare without Java recursion")
    void comparesDeepMapsIteratively() {
        final ExecutionContext context = context(700_000L);
        XiniMap left = XiniMap.empty();
        XiniMap right = XiniMap.empty();
        for (int depth = 0; depth < 100_000; depth++) {
            left = XiniMap.of(context, 1, List.of("x"), List.of(left));
            right = XiniMap.of(context, 1, List.of("x"), List.of(right));
        }
        final XiniMap deepLeft = left;
        final XiniMap deepRight = right;

        assertAll(
                () -> assertThat(deepLeft.depth()).isEqualTo(100_001),
                () -> assertThat(deepLeft.weight()).isEqualTo(200_001L),
                () -> assertThat(deepLeft).isEqualTo(deepRight).hasSameHashCodeAs(deepRight));
    }

    @Test
    @DisplayName("random changes match a linked hash map and leave every older version as it was")
    void changesLikeALinkedHashMap() {
        final ExecutionContext context = context(0L);
        final Random random = new Random(42L);
        final Map<Object, Object> model = new LinkedHashMap<>();
        final List<XiniMap> versions = new ArrayList<>();
        final List<Map<Object, Object>> expected = new ArrayList<>();
        XiniMap map = XiniMap.empty();
        for (int step = 0; step < 400; step++) {
            versions.add(map);
            expected.add(new LinkedHashMap<>(model));
            final Object key = collidingKey(random.nextInt(128));
            if (random.nextInt(3) == 0) {
                // a removed key that comes back goes to the end
                final XiniMap before = map;
                map = map.without(context, key);
                if (model.remove(key) == null) {
                    assertThat(map).isSameAs(before);
                }
                assertThat(map.containsKey(key)).isFalse();
            } else {
                model.put(key, (long) step);
                map = map.with(context, 128, key, (long) step);
            }
            assertBuiltAtOnce(map, model);
            for (int version = 0; version < versions.size(); version++) {
                assertEntries(versions.get(version), expected.get(version));
            }
        }
        assertThat(context.allocationUnitsUsed()).isZero();
    }

    @Test
    @DisplayName("of two keys with one hash, removing one keeps the other, and an absent key changes nothing")
    void removesOneOfTwoCollidingKeys() {
        final ExecutionContext context = context(0L);
        final XiniMap map = XiniMap.adopt(new Object[]{"Aa", "BB", "c"}, new Object[]{1L, 2L, 3L});
        final XiniMap withoutFirst = map.without(context, "Aa");
        final XiniMap withoutSecond = map.without(context, new String(new char[]{'B', 'B'}));

        assertAll(
                () -> assertThat("Aa".hashCode()).isEqualTo("BB".hashCode()),
                () -> assertThat(withoutFirst.keys()).containsExactly("BB", "c"),
                () -> assertThat(withoutFirst.get("BB")).isEqualTo(2L),
                () -> assertThat(withoutFirst.containsKey("Aa")).isFalse(),
                () -> assertThat(withoutSecond.keys()).containsExactly("Aa", "c"),
                () -> assertThat(withoutSecond.get("Aa")).isEqualTo(1L),
                () -> assertThat(withoutSecond.get("c")).isEqualTo(3L),
                () -> assertThat(withoutSecond.containsKey("BB")).isFalse(),
                () -> assertThat(map.without(context, "Ab")).isSameAs(map),
                () -> assertThat(map.keys()).containsExactly("Aa", "BB", "c"),
                () -> assertThat(map.without(context, "Aa").without(context, "BB").without(context, "c"))
                        .isEqualTo(XiniMap.empty()),
                () -> assertThatNullPointerException().isThrownBy(() -> map.without(context, null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> map.without(context, 1.5D)));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 31, 32, 33, 1_023, 1_024, 1_025})
    @DisplayName("removing any key of a map around a storage boundary equals a map built anew, also changed again")
    void removesAtStorageBoundaries(final int size) {
        final ExecutionContext context = context(0L);
        final Map<Object, Object> original = new LinkedHashMap<>();
        for (long key = 0L; key < size; key++) {
            original.put(key * 31L, "v" + key);
        }
        final XiniMap built = XiniMap.adopt(original.keySet().toArray(), original.values().toArray());
        for (final int position : new int[]{0, 1, 31, 32, 33, 1_023, size / 2, size - 1}) {
            if (position >= size) {
                continue;
            }
            final Object key = position * 31L;
            final Map<Object, Object> model = new LinkedHashMap<>(original);
            model.remove(key);
            final XiniMap removed = built.without(context, key);
            assertBuiltAtOnce(removed, model);
            assertThat(removed.containsKey(key)).isFalse();
            assertThat(removed.get(key)).isNull();
            model.put(key, "back");
            assertBuiltAtOnce(removed.with(context, 2_000, key, "back"), model);
            if (size > 1) {
                final Object first = model.keySet().iterator().next();
                model.put(first, "again");
                assertBuiltAtOnce(removed.with(context, 2_000, key, "back").with(context, 2_000, first, "again"),
                        model);
            }
        }
        assertEntries(built, original);
        assertThat(context.allocationUnitsUsed()).isZero();
    }

    @ParameterizedTest(name = "{0} keys")
    @ValueSource(ints = {1, 16, 128})
    @DisplayName("finding a key among colliding ones with a common prefix costs a few comparisons with an equal key")
    void findsCollidingKeysForAFewComparisons(final int count) {
        final String prefix = "x".repeat(1_000_000);
        final Object[] keys = new Object[count];
        final Object[] wanted = new Object[count];
        for (int number = 0; number < count; number++) {
            keys[number] = prefix + collidingKey(number);
            wanted[number] = prefix + collidingKey(number);
        }
        final XiniMap map = XiniMap.adopt(keys, keys);
        final ExecutionContext context = context(0L);

        final long comparing = cost(() -> {
            for (int number = 0; number < count; number++) {
                assertThat(keys[number].equals(wanted[number])).isTrue();
            }
        });
        final long reading = cost(() -> {
            for (int number = 0; number < count; number++) {
                assertThat(map.at(context, wanted[number], XiniType.STRING)).isSameAs(keys[number]);
            }
        });

        // a linear search among 128 keys would take 64 comparisons on average
        assertThat(reading).as("time of the reads, compared with %s ns", comparing).isLessThan(24L * comparing);
    }

    @Test
    @DisplayName("an overwritten key keeps its place and a removed key returns at the end")
    void keepsInsertionOrder() {
        final ExecutionContext context = context(0L);
        final XiniMap map = XiniMap.adopt(new Object[]{"a", "b", "c"}, new Object[]{1L, 2L, 3L});
        final XiniMap overwritten = map.with(context, 3, "a", 9L);
        final XiniMap returned = XiniMap.adopt(new Object[]{"b", "c"}, new Object[]{2L, 3L})
                .with(context, 3, "a", 1L);

        assertAll(
                () -> assertThat(overwritten.keys()).containsExactly("a", "b", "c"),
                () -> assertThat(overwritten.values()).containsExactly(9L, 2L, 3L),
                () -> assertThat(returned.keys()).containsExactly("b", "c", "a"),
                () -> assertThat(returned.values()).containsExactly(2L, 3L, 1L),
                () -> assertThat(map.values()).containsExactly(1L, 2L, 3L));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 31, 32, 33, 1_023, 1_024, 1_025, 32_768})
    @DisplayName("maps around every size at which the storage grows change like a linked hash map")
    void changesAtStorageBoundaries(final int size) {
        final ExecutionContext context = context(0L);
        final Map<Object, Object> model = new LinkedHashMap<>();
        for (long key = 0L; key < size; key++) {
            model.put(key * 31L, "v");
        }
        final Map<Object, Object> original = new LinkedHashMap<>(model);
        final XiniMap built = XiniMap.adopt(model.keySet().toArray(), model.values().toArray());
        XiniMap map = built;
        for (long key = 0L; key < 5L; key++) {
            map = map.with(context, 40_000, -key - 1L, key).with(context, 40_000, key * 31L, "w");
            model.put(-key - 1L, key);
            model.put(key * 31L, "w");
            assertBuiltAtOnce(map, model);
        }
        assertEntries(built, original);
    }

    @Test
    @DisplayName("a repeated key among many takes its last value at its first position")
    void mergesRepeatedCollidingKeys() {
        final ExecutionContext context = context(100L);
        final XiniMap map = XiniMap.of(context, 8, List.of("BB", "Aa", "x", "BB", "Aa", "BB"),
                List.of(1L, 2L, 3L, 4L, 5L, 6L));

        assertAll(
                () -> assertThat(map.keys()).containsExactly("BB", "Aa", "x"),
                () -> assertThat(map.values()).containsExactly(6L, 5L, 3L),
                () -> assertThat(map.get("Aa")).isEqualTo(5L),
                () -> assertThat(context.allocationUnitsUsed()).isEqualTo(13L));
    }

    @Test
    @DisplayName("every kind of key is found, also between keys of equal hash")
    void findsEveryKindOfKey() {
        final ExecutionContext context = context(1_000L);
        final XiniType type = XiniType.named("Mode");
        final XiniVariant first = XiniVariant.variant(context, type, 0, "Aa", List.of());
        final XiniVariant second = XiniVariant.variant(context, type, 0, "BB", List.of());
        final XiniVariant other = XiniVariant.variant(context, XiniType.named("Other"), 0, "Aa", List.of());
        final XiniMap map = XiniMap.empty().with(context, 9, first, 1L).with(context, 9, second, 2L)
                .with(context, 9, true, 3L).with(context, 9, 1231L, 4L).with(context, 9, 0L, 5L)
                .with(context, 9, -1L, 6L).with(context, 9, other, 7L);

        assertAll(
                () -> assertThat(first).hasSameHashCodeAs(second),
                () -> assertThat(map.size()).isEqualTo(7),
                () -> assertThat(map.get(XiniVariant.variant(context, type, 0, "Aa", List.of()))).isEqualTo(1L),
                () -> assertThat(map.get(second)).isEqualTo(2L),
                () -> assertThat(map.get(true)).isEqualTo(3L),
                () -> assertThat(map.get(1231L)).isEqualTo(4L),
                () -> assertThat(map.get(0L)).isEqualTo(5L),
                () -> assertThat(map.get(-1L)).isEqualTo(6L),
                () -> assertThat(map.get(other)).isEqualTo(7L),
                () -> assertThat(map.containsKey(false)).isFalse());
    }

    @Test
    @DisplayName("a full map replaces a key but adds none, and null and invalid keys are refused")
    void refusesInvalidChanges() {
        final ExecutionContext context = context(0L);
        final XiniMap map = XiniMap.adopt(new Object[]{"a", "b"}, new Object[]{1L, 2L});
        final XiniTrap length = catchThrowableOfType(XiniTrap.class, () -> map.with(context, 2, "c", 3L));

        assertAll(
                () -> assertThat(map.with(context, 2, "b", 3L).values()).containsExactly(1L, 3L),
                () -> assertThat(length.code()).isSameAs(XiniRuntimeCodes.ALLOCATION_LIMIT),
                () -> assertThat(length.trapMessage().toPlainString())
                        .contains("a map of 3 entries is longer than the length limit of 2"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> map.with(context, 0, "a", 1L)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> map.with(context, 3, 1.0d, 1L)),
                () -> assertThatNullPointerException().isThrownBy(() -> map.with(null, 3, "a", 1L)),
                () -> assertThatNullPointerException().isThrownBy(() -> map.with(context, 3, null, 1L)),
                () -> assertThatNullPointerException().isThrownBy(() -> map.with(context, 3, "a", null)));
    }

    @Test
    @DisplayName("weight and depth of a map fall when a large value is replaced")
    void recomputesMetadata() {
        final ExecutionContext context = context(1_000L);
        XiniList shared = XiniList.of(context, 2, List.of(1L));
        for (int level = 0; level < 70; level++) {
            shared = XiniList.of(context, 2, List.of(shared, shared));
        }
        final XiniMap saturated = XiniMap.adopt(new Object[]{"key", "b"}, new Object[]{shared, 2L});
        final XiniMap small = saturated.with(context, 2, "key", "four");

        assertAll(
                () -> assertThat(saturated.weight()).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(saturated.depth()).isEqualTo(72),
                () -> assertThat(small.weight()).isEqualTo(10L),
                () -> assertThat(small.depth()).isEqualTo(1));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 31, 32, 33, 1_023, 1_024, 1_025})
    @DisplayName("a map with other values equals the map built anew, finds every key and changes like it")
    void replacesValuesAtStorageBoundaries(final int size) {
        final ExecutionContext context = context(0L);
        final Map<Object, Object> model = new LinkedHashMap<>();
        for (long key = 0L; key < size; key++) {
            model.put(collidingKey((int) (key % 128L)) + key, key);
        }
        final XiniMap built = XiniMap.adopt(model.keySet().toArray(), model.values().toArray());
        final List<Object> values = new ArrayList<>();
        for (final Map.Entry<Object, Object> entry : model.entrySet()) {
            values.add("w" + entry.getValue());
            entry.setValue("w" + entry.getValue());
        }
        final XiniMap replaced = built.withValues(context, values);

        assertBuiltAtOnce(replaced, model);
        model.put("new", 1L);
        assertBuiltAtOnce(replaced.with(context, 40_000, "new", 1L), model);
        assertThat(context.allocationUnitsUsed()).isZero();
        assertThatIllegalArgumentException().isThrownBy(() -> built.withValues(context, List.of(1L, 2L, 3L,
                4L).subList(0, Math.min(4, size + 1))));
    }

    /**
     * Compares a changed map with one built from the same entries in one go, and with the entries themselves.
     *
     * @param map changed map
     * @param model expected entries in order
     */
    private static void assertBuiltAtOnce(@NotNull final XiniMap map, @NotNull final Map<Object, Object> model) {
        final XiniMap built = XiniMap.adopt(model.keySet().toArray(), model.values().toArray());
        assertEntries(map, model);
        assertThat(map).isEqualTo(built).hasSameHashCodeAs(built);
        assertThat(map.weight()).isEqualTo(built.weight());
        assertThat(map.depth()).isEqualTo(built.depth());
    }

    /**
     * Compares entries, their order and the lookup of every key.
     *
     * @param map map to read
     * @param model expected entries in order
     */
    private static void assertEntries(@NotNull final XiniMap map, @NotNull final Map<Object, Object> model) {
        assertThat(map.size()).isEqualTo(model.size());
        assertThat(map.keys()).isEqualTo(List.copyOf(model.keySet()));
        assertThat(map.values()).isEqualTo(List.copyOf(model.values()));
        for (final Map.Entry<Object, Object> entry : model.entrySet()) {
            if (!entry.getValue().equals(map.get(entry.getKey()))) {
                throw new AssertionError("wrong value for " + entry.getKey());
            }
        }
    }

    /**
     * Creates one of 128 strings of equal hash.
     *
     * @param number number of the string
     * @return seven pairs of letters, each {@code Aa} or {@code BB}
     */
    @NotNull
    private static String collidingKey(final int number) {
        final StringBuilder key = new StringBuilder();
        for (int bit = 0; bit < 7; bit++) {
            key.append((number >>> bit & 1) == 0 ? "Aa" : "BB");
        }
        return key.toString();
    }

    /**
     * Measures the processor time of an operation on the current thread.
     *
     * <p>The clock of a thread may advance by about 16 milliseconds at once. The operation is therefore run at least
     * ten times and until the runs together span half a second, and the cost is their mean. The elapsed time is not
     * used, so that two costs compare by one clock.
     *
     * @param operation operation to run
     * @return nanoseconds of one run, at least one
     * @throws AssertionError if the processor time does not advance
     */
    private static long cost(@NotNull final Runnable operation) {
        final ThreadMXBean threads = ManagementFactory.getThreadMXBean();
        final long before = threads.getCurrentThreadCpuTime();
        long spent = 0L;
        int runs = 0;
        while (runs < 10 || spent < 500_000_000L) {
            assertThat(runs).as("runs until %s ns of processor time", spent).isLessThan(100_000);
            operation.run();
            spent = threads.getCurrentThreadCpuTime() - before;
            runs++;
        }
        return Math.max(1L, spent / runs);
    }

    /**
     * Creates a context with one allocation-unit budget.
     *
     * @param allocationUnits allocation budget
     * @return fresh context
     */
    @NotNull
    private static ExecutionContext context(final long allocationUnits) {
        return ExecutionContext.builder()
                .limits(ExecutionLimits.DEFAULTS.withMaxAllocationUnits(allocationUnits))
                .build();
    }
}
