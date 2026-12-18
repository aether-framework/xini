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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.Arrays;
import java.util.Comparator;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies the sort against the one of the JDK, its stability and its bound.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MergeSortTest {

    @Test
    @DisplayName("values with equal keys keep their order, for every size up to 200")
    void sortsStably() {
        final Random random = new Random(4_711L);
        final Comparator<Object> byTens = Comparator.comparingInt(value -> (Integer) value / 10);
        for (int size = 0; size <= 200; size++) {
            final Object[] values = random.ints(size, 0, 100).boxed().toArray();
            final Object[] expected = values.clone();
            Arrays.sort(expected, byTens);

            final int[] comparisons = new int[1];
            final Object[] sorted = MergeSort.sort(ExecutionContext.builder().build(), values, (left, right) -> {
                comparisons[0]++;
                return byTens.compare(left, right);
            });

            assertThat(sorted).as("size " + size).containsExactly(expected);
            assertThat((long) comparisons[0]).as("size " + size)
                    .isLessThan(BuiltinCost.Steps.SORT.charge(size));
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("a cancelled context ends the sort in the middle")
    void observesCancellation() {
        final ExecutionContext context = ExecutionContext.builder().build();
        final int[] comparisons = new int[1];
        assertThatExceptionOfType(EvaluationCancelled.class).isThrownBy(() -> MergeSort.sort(context,
                new Random(1L).ints(100_000).boxed().toArray(), (left, right) -> {
                    if (++comparisons[0] == 50_000) {
                        context.cancel();
                    }
                    return Integer.compare((Integer) left, (Integer) right);
                }));
        assertThat(comparisons[0]).isBetween(50_000, 54_096);
    }
}
