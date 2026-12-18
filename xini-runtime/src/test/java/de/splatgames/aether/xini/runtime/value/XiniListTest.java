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
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies charged immutable lists, script indexing and iterative structural operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniListTest {

    @Test
    @DisplayName("factory charges before copying and exposes an immutable ordered view")
    void createsChargedList() {
        final ExecutionContext context = context(100L);
        final XiniList list = XiniList.of(context, 4, List.of(1L, 2L, 3L, 4L));
        final XiniList nested = XiniList.adopt(new Object[]{
                XiniList.adopt(new Object[]{1L}), XiniList.adopt(new Object[]{2L})});

        assertAll(
                () -> assertThat(context.allocationUnitsUsed()).isEqualTo(5L),
                () -> assertThat(list.size()).isEqualTo(4),
                () -> assertThat(list.isEmpty()).isFalse(),
                () -> assertThat(list.get(2)).isEqualTo(3L),
                () -> assertThat(list.asList()).containsExactly(1L, 2L, 3L, 4L),
                () -> assertThatExceptionOfType(UnsupportedOperationException.class)
                        .isThrownBy(() -> list.asList().add(5L)),
                () -> assertThat(list.weight()).isEqualTo(5L),
                () -> assertThat(list.depth()).isEqualTo(1),
                () -> assertThat(nested.weight()).isEqualTo(5L),
                () -> assertThat(nested.depth()).isEqualTo(2),
                () -> assertThat(list).hasToString("XiniList[size=4]"));
    }

    @Test
    @DisplayName("length and script index failures are language traps")
    void trapsGuestFailures() {
        final ExecutionContext context = context(100L);
        final XiniTrap length = catchThrowableOfType(XiniTrap.class,
                () -> XiniList.of(context, 4, List.of(1L, 2L, 3L, 4L, 5L)));
        final XiniList list = XiniList.of(context, 3, List.of(1L, 2L, 3L));
        final XiniTrap low = catchThrowableOfType(XiniTrap.class, () -> list.at(context, -1L));
        final XiniTrap high = catchThrowableOfType(XiniTrap.class, () -> list.at(context, 3L));

        assertAll(
                () -> assertThat(length.code()).isSameAs(XiniRuntimeCodes.ALLOCATION_LIMIT),
                () -> assertThat(low.trapMessage().toPlainString()).isEqualTo("index -1 out of range for length 3"),
                () -> assertThat(high.trapMessage().toPlainString()).isEqualTo("index 3 out of range for length 3"),
                () -> assertThat(list.at(context, 1L)).isEqualTo(2L));
    }

    @Test
    @DisplayName("Java equality follows Double.equals and string forms reveal no elements")
    void appliesJavaEquality() {
        final ExecutionContext context = context(100L);
        final XiniList nanLeft = XiniList.of(context, 2, List.of(Double.NaN));
        final XiniList nanRight = XiniList.of(context, 2, List.of(Double.NaN));
        final XiniList positiveZero = XiniList.of(context, 2, List.of(0.0d));
        final XiniList negativeZero = XiniList.of(context, 2, List.of(-0.0d));
        final XiniList secretMarker = XiniList.of(context, 2, List.of("s3cr3t"));

        assertAll(
                () -> assertThat(nanLeft).isEqualTo(nanRight).hasSameHashCodeAs(nanRight),
                () -> assertThat(positiveZero).isNotEqualTo(negativeZero),
                () -> assertThat(secretMarker.toString()).doesNotContain("s3cr3t"),
                () -> assertThat(XiniList.empty()).isSameAs(XiniList.empty()),
                () -> assertThat(XiniList.empty().weight()).isEqualTo(1L),
                () -> assertThat(XiniList.empty().depth()).isEqualTo(1));
    }

    @Test
    @DisplayName("ordered hashes distinguish values and successive nesting depths")
    void distributesHashes() {
        final ExecutionContext context = context(1_000L);
        final Set<Integer> hashes = new HashSet<>();
        XiniList nested = XiniList.empty();
        for (int depth = 1; depth <= 200; depth++) {
            nested = XiniList.of(context, 1, List.of(nested));
            hashes.add(nested.hashCode());
        }
        final XiniList forward = XiniList.of(context, 2, List.of(1L, 2L));
        final XiniList reverse = XiniList.of(context, 2, List.of(2L, 1L));

        assertAll(
                () -> assertThat(hashes).hasSize(200),
                () -> assertThat(forward.hashCode()).isNotEqualTo(reverse.hashCode()));
    }

    @Test
    @DisplayName("one hundred thousand nested lists compare without Java recursion")
    void comparesDeepListsIteratively() {
        final ExecutionContext context = context(500_000L);
        XiniList left = XiniList.empty();
        XiniList right = XiniList.empty();
        for (int depth = 0; depth < 100_000; depth++) {
            left = XiniList.of(context, 1, List.of(left));
            right = XiniList.of(context, 1, List.of(right));
        }
        final XiniList deepLeft = left;
        final XiniList deepRight = right;

        assertAll(
                () -> assertThat(deepLeft.depth()).isEqualTo(100_001),
                () -> assertThat(deepLeft.weight()).isEqualTo(100_001L),
                () -> assertThat(deepLeft).isEqualTo(deepRight).hasSameHashCodeAs(deepRight));
    }

    @Test
    @DisplayName("random changes match an array list and leave every older version as it was")
    void changesLikeAnArrayList() {
        final ExecutionContext context = context(0L);
        final Random random = new Random(42L);
        final List<Object> model = new ArrayList<>();
        final List<XiniList> versions = new ArrayList<>();
        final List<List<Object>> expected = new ArrayList<>();
        XiniList list = XiniList.empty();
        for (int step = 0; step < 400; step++) {
            versions.add(list);
            expected.add(List.copyOf(model));
            final Object value = carrier(random);
            if (model.isEmpty() || random.nextInt(3) > 0) {
                model.add(value);
                list = list.plus(context, 1_000, value);
            } else {
                final int index = random.nextInt(model.size());
                model.set(index, value);
                list = list.with(context, index, value);
            }
            assertBuiltAtOnce(list, model);
            for (int version = 0; version < versions.size(); version++) {
                assertThat(versions.get(version).asList()).isEqualTo(expected.get(version));
            }
        }
        assertThat(context.allocationUnitsUsed()).isZero();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 31, 32, 33, 1_023, 1_024, 1_025, 32_767, 32_768, 32_769})
    @DisplayName("lists around every size at which the storage grows change like an array list")
    void changesAtStorageBoundaries(final int size) {
        final ExecutionContext context = context(0L);
        final List<Object> model = new ArrayList<>();
        for (long value = 0L; value < size; value++) {
            model.add(value);
        }
        final List<Object> original = List.copyOf(model);
        final XiniList built = XiniList.adopt(model.toArray());
        XiniList list = built;
        for (int step = 0; step < 35; step++) {
            list = list.plus(context, 40_000, "new " + step);
            model.add("new " + step);
            if (step < 3) {
                assertBuiltAtOnce(list, model);
            }
        }
        for (final int index : new int[]{0, 31, 32, size - 1, size, size + 34}) {
            if (index >= 0 && index < model.size()) {
                list = list.with(context, index, -(long) index);
                model.set(index, -(long) index);
                assertBuiltAtOnce(list, model);
            }
        }
        assertThat(built.asList()).isEqualTo(original);
    }

    @Test
    @DisplayName("weight and depth fall when a large part is replaced and leave saturation again")
    void recomputesMetadata() {
        final ExecutionContext context = context(1_000L);
        XiniList shared = XiniList.of(context, 2, List.of(1L));
        for (int level = 0; level < 70; level++) {
            shared = XiniList.of(context, 2, List.of(shared, shared));
        }
        XiniList list = XiniList.empty();
        for (int index = 0; index < 40; index++) {
            list = list.plus(context, 40, 7L);
        }
        final XiniList saturated = list.with(context, 3L, shared).with(context, 39L, shared);
        final XiniList one = saturated.with(context, 3L, "four");
        final XiniList none = one.with(context, 39L, 8L);

        assertAll(
                () -> assertThat(saturated.weight()).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(saturated.depth()).isEqualTo(72),
                () -> assertThat(one.weight()).isEqualTo(Long.MAX_VALUE),
                () -> assertThat(one.depth()).isEqualTo(72),
                () -> assertThat(none.weight()).isEqualTo(44L),
                () -> assertThat(none.depth()).isEqualTo(1));
    }

    @Test
    @DisplayName("changes outside the list, above the length limit and with null are refused")
    void refusesInvalidChanges() {
        final ExecutionContext context = context(0L);
        final XiniList list = XiniList.adopt(new Object[]{1L, 2L, 3L});
        final XiniTrap low = catchThrowableOfType(XiniTrap.class, () -> list.with(context, -1L, 9L));
        final XiniTrap high = catchThrowableOfType(XiniTrap.class, () -> list.with(context, 3L, 9L));
        final XiniTrap wrapped = catchThrowableOfType(XiniTrap.class, () -> list.with(context, 1L << 32, 9L));
        final XiniTrap length = catchThrowableOfType(XiniTrap.class, () -> list.plus(context, 3, 9L));

        assertAll(
                () -> assertThat(low.trapMessage().toPlainString()).isEqualTo("index -1 out of range for length 3"),
                () -> assertThat(high.code()).isSameAs(XiniRuntimeCodes.INDEX_OUT_OF_RANGE),
                () -> assertThat(wrapped.trapMessage().toPlainString())
                        .isEqualTo("index 4294967296 out of range for length 3"),
                () -> assertThat(length.code()).isSameAs(XiniRuntimeCodes.ALLOCATION_LIMIT),
                () -> assertThat(length.trapMessage().toPlainString())
                        .contains("a list of 4 elements is longer than the length limit of 3"),
                () -> assertThat(list.plus(context, 4, 9L).asList()).containsExactly(1L, 2L, 3L, 9L),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> list.plus(context, 0, 9L)),
                () -> assertThatNullPointerException().isThrownBy(() -> list.with(null, 0L, 9L)),
                () -> assertThatNullPointerException().isThrownBy(() -> list.with(context, 0L, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> list.plus(null, 4, 9L)),
                () -> assertThatNullPointerException().isThrownBy(() -> list.plus(context, 4, null)));
    }

    @Test
    @DisplayName("random insertions and removals match an array list and leave every older version as it was")
    void splicesLikeAnArrayList() {
        final ExecutionContext context = context(0L);
        final Random random = new Random(1_729L);
        final List<Object> model = new ArrayList<>();
        final List<XiniList> versions = new ArrayList<>();
        final List<List<Object>> expected = new ArrayList<>();
        XiniList list = XiniList.empty();
        for (int step = 0; step < 1_500; step++) {
            versions.add(list);
            expected.add(List.copyOf(model));
            final Object value = carrier(random);
            final int choice = random.nextInt(6);
            if (model.isEmpty() || choice < 3) {
                final int index = random.nextInt(model.size() + 1);
                model.add(index, value);
                list = list.inserted(context, 2_000, index, value);
            } else if (choice < 5) {
                final int index = random.nextInt(model.size());
                model.remove(index);
                list = list.removed(context, index);
            } else {
                final int index = random.nextInt(model.size());
                model.set(index, value);
                list = list.with(context, index, value);
            }
            assertBuiltAtOnce(list, model);
        }
        for (int version = 0; version < versions.size(); version++) {
            assertThat(versions.get(version).asList()).isEqualTo(expected.get(version));
        }
        assertThat(context.allocationUnitsUsed()).isZero();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 31, 32, 33, 63, 64, 65, 1_023, 1_024, 1_025, 32_768, 32_769})
    @DisplayName("an insertion or a removal at any place of a list around a storage boundary equals a list built anew")
    void splicesAtStorageBoundaries(final int size) {
        final ExecutionContext context = context(0L);
        final List<Object> original = new ArrayList<>();
        for (long value = 0L; value < size; value++) {
            original.add(value);
        }
        final XiniList built = XiniList.adopt(original.toArray());
        for (final int index : new int[]{0, 1, 31, 32, 33, 1_023, 1_024, size / 2, size - 1, size}) {
            if (index < 0 || index > size) {
                continue;
            }
            final List<Object> longer = new ArrayList<>(original);
            longer.add(index, "new");
            final XiniList inserted = built.inserted(context, 40_000, index, "new");
            assertBuiltAtOnce(inserted, longer);
            assertFollowsUp(context, inserted, longer);
            if (index < size) {
                final List<Object> shorter = new ArrayList<>(original);
                shorter.remove(index);
                final XiniList removed = built.removed(context, index);
                assertBuiltAtOnce(removed, shorter);
                assertFollowsUp(context, removed, shorter);
            }
        }
        assertThat(built.asList()).isEqualTo(original);
        assertThat(context.allocationUnitsUsed()).isZero();
    }

    @Test
    @DisplayName("insertions and removals outside the list, above the length limit and with null are refused")
    void refusesInvalidSplices() {
        final ExecutionContext context = context(0L);
        final XiniList list = XiniList.adopt(new Object[]{1L, 2L, 3L});
        final XiniTrap low = catchThrowableOfType(XiniTrap.class, () -> list.inserted(context, 10, -1L, 9L));
        final XiniTrap high = catchThrowableOfType(XiniTrap.class, () -> list.inserted(context, 10, 4L, 9L));
        final XiniTrap wrapped = catchThrowableOfType(XiniTrap.class,
                () -> list.inserted(context, 10, (1L << 32) + 1L, 9L));
        final XiniTrap length = catchThrowableOfType(XiniTrap.class, () -> list.inserted(context, 3, 0L, 9L));
        final XiniTrap gone = catchThrowableOfType(XiniTrap.class, () -> list.removed(context, 3L));
        final XiniTrap negative = catchThrowableOfType(XiniTrap.class, () -> list.removed(context, -1L));

        assertAll(
                () -> assertThat(low.trapMessage().toPlainString()).isEqualTo("index -1 out of range for length 3"),
                () -> assertThat(high.trapMessage().toPlainString()).isEqualTo("index 4 out of range for length 3"),
                () -> assertThat(wrapped.trapMessage().toPlainString())
                        .isEqualTo("index 4294967297 out of range for length 3"),
                () -> assertThat(length.code()).isSameAs(XiniRuntimeCodes.ALLOCATION_LIMIT),
                () -> assertThat(gone.trapMessage().toPlainString()).isEqualTo("index 3 out of range for length 3"),
                () -> assertThat(negative.code()).isSameAs(XiniRuntimeCodes.INDEX_OUT_OF_RANGE),
                () -> assertThat(list.inserted(context, 4, 3L, 9L).asList()).containsExactly(1L, 2L, 3L, 9L),
                () -> assertThat(list.removed(context, 0L).removed(context, 0L).removed(context, 0L))
                        .isEqualTo(XiniList.empty()),
                () -> assertThatNullPointerException().isThrownBy(() -> list.inserted(null, 4, 0L, 9L)),
                () -> assertThatNullPointerException().isThrownBy(() -> list.inserted(context, 4, 0L, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> list.removed(null, 0L)));
        assertThat(list.asList()).containsExactly(1L, 2L, 3L);
    }

    @Test
    @DisplayName("hashes of long decimals agree with equality without reading all digits")
    void hashesUnboundedNumbers() {
        final XiniValue first = new XiniValue.Decimal(new BigDecimal("1.50"), null);
        final XiniValue same = new XiniValue.Decimal(new BigDecimal("1.50"), null);
        final XiniValue scaled = new XiniValue.Decimal(new BigDecimal("1.5"), null);
        final XiniValue integer = new XiniValue.Int(BigInteger.TEN.pow(50), XiniType.BIGINT, false, null);
        final XiniValue sameInteger = new XiniValue.Int(BigInteger.TEN.pow(50), XiniType.BIGINT, false, null);

        assertAll(
                () -> assertThat(XiniList.adopt(new Object[]{first}))
                        .isEqualTo(XiniList.adopt(new Object[]{same}))
                        .hasSameHashCodeAs(XiniList.adopt(new Object[]{same}))
                        .isNotEqualTo(XiniList.adopt(new Object[]{scaled}))
                        .doesNotHaveSameHashCodeAs(XiniList.adopt(new Object[]{scaled})),
                () -> assertThat(XiniList.adopt(new Object[]{integer}))
                        .isEqualTo(XiniList.adopt(new Object[]{sameInteger}))
                        .hasSameHashCodeAs(XiniList.adopt(new Object[]{sameInteger})));
    }

    /**
     * Compares a changed list with one built from the same elements in one go, and with the elements themselves.
     *
     * @param list changed list
     * @param model expected elements
     */
    private static void assertBuiltAtOnce(@NotNull final XiniList list, @NotNull final List<Object> model) {
        final XiniList built = XiniList.adopt(model.toArray());
        assertThat(list.size()).isEqualTo(model.size());
        assertThat(list.asList()).isEqualTo(model);
        assertThat(list).isEqualTo(built).hasSameHashCodeAs(built);
        assertThat(list.weight()).isEqualTo(built.weight());
        assertThat(list.depth()).isEqualTo(built.depth());
    }

    /**
     * Requires that a changed list takes a further replacement and a further element like a list built anew.
     *
     * @param context active execution context
     * @param list changed list
     * @param model its elements
     */
    private static void assertFollowsUp(@NotNull final ExecutionContext context, @NotNull final XiniList list,
                                        @NotNull final List<Object> model) {
        final List<Object> next = new ArrayList<>(model);
        next.add("end");
        final XiniList longer = list.plus(context, 40_000, "end");
        assertBuiltAtOnce(longer, next);
        next.set(0, "start");
        assertBuiltAtOnce(longer.with(context, 0L, "start"), next);
    }

    /**
     * Creates a number, a text or a small list.
     *
     * @param random source of randomness
     * @return a carrier
     */
    @NotNull
    private static Object carrier(@NotNull final Random random) {
        return switch (random.nextInt(3)) {
            case 0 -> random.nextLong(100L);
            case 1 -> "t".repeat(random.nextInt(5));
            default -> XiniList.adopt(new Object[]{random.nextLong(100L), "x"});
        };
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
