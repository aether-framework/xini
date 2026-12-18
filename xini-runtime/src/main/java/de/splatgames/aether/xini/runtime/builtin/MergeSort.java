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
import org.jetbrains.annotations.NotNull;

import java.util.Comparator;

/**
 * Sorts values stably with a bounded number of comparisons that does not depend on their order.
 *
 * <p>The sort merges runs of 1, 2, 4 and so on elements from the bottom up. A level compares less than once per element
 * and there are {@code ceil(log2 n)} levels, so the caller can charge the work before it starts. The sort of the JDK
 * gives no such bound and cannot be cancelled: this one polls within every level.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MergeSort {

    /**
     * Mask of the element index between two cancellation polls.
     */
    private static final int POLL_MASK = 4_096 - 1;

    /**
     * Prevents construction of the container.
     *
     * @throws AssertionError always
     */
    private MergeSort() {
        throw new AssertionError("no instances");
    }

    /**
     * Sorts values.
     *
     * <p>Both arrays are overwritten, and one of them is the result.
     *
     * @param context active execution context, polled for cancellation
     * @param values values to sort, exclusively owned
     * @param order total order of the values
     * @return array with the values in ascending order, equal ones in their former order
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    @NotNull
    static Object[] sort(@NotNull final ExecutionContext context, @NotNull final Object[] values,
                         @NotNull final Comparator<Object> order) {
        Object[] source = values;
        Object[] target = new Object[values.length];
        // a long cannot overflow when it passes the largest array length
        for (long width = 1L; width < values.length; width *= 2L) {
            for (long from = 0L; from < values.length; from += 2L * width) {
                final int middle = (int) Math.min(from + width, values.length);
                final int end = (int) Math.min(from + 2L * width, values.length);
                merge(context, source, target, (int) from, middle, end, order);
            }
            final Object[] merged = target;
            target = source;
            source = merged;
        }
        return source;
    }

    /**
     * Merges two neighbouring sorted runs.
     *
     * @param context active execution context
     * @param source array with both runs
     * @param target array that receives the merged run at the same place
     * @param from start of the first run
     * @param middle end of the first and start of the second run
     * @param end end of the second run
     * @param order total order of the values
     */
    private static void merge(@NotNull final ExecutionContext context, @NotNull final Object[] source,
                              @NotNull final Object[] target, final int from, final int middle, final int end,
                              @NotNull final Comparator<Object> order) {
        int left = from;
        int right = middle;
        for (int index = from; index < end; index++) {
            if ((index & POLL_MASK) == 0) {
                context.checkpoint();
            }
            // the left run wins a tie, which keeps the sort stable
            final boolean first = right >= end || left < middle && order.compare(source[left], source[right]) <= 0;
            target[index] = first ? source[left++] : source[right++];
        }
    }
}
