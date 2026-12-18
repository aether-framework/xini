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
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.Values;
import de.splatgames.aether.xini.runtime.value.XiniList;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the methods of lists for lists with more than one storage node and for elements of every form.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ListRowsTest {

    /**
     * Type of a list of {@code int}.
     */
    @NotNull
    private static final CheckType INTS = CheckType.listOf(CheckType.INT);

    @ParameterizedTest(name = "{0} of {1}")
    @DisplayName("a list with several storage nodes costs its exact steps and units")
    @CsvSource(textBlock = """
            len,         33, 1, 0
            reverse,     33, 34, 34
            enumerate,   33, 34, 133
            sum,         33, 34, 0
            min,         33, 34, 2
            sorted,      33, 199, 34
            len,       1025, 1, 0
            reverse,   1025, 1026, 1026
            enumerate, 1025, 1026, 4101
            sum,       1025, 1026, 0
            max,       1025, 1026, 2
            sorted,    1025, 11276, 1026
            """)
    void chargesLargeLists(@NotNull final String name, final int size, final long steps, final long units) {
        for (final List<Long> order : List.of(numbers(size), numbers(size).reversed())) {
            final ExecutionContext context = context(steps);
            TestCall.run(link(name, TestCall.of(INTS, list(order))), context);
            assertThat(context.stepsUsed()).isEqualTo(steps);
            assertThat(context.allocationUnitsUsed()).isEqualTo(units);
            assertThatExceptionOfType(StepLimitExceeded.class).isThrownBy(() -> TestCall.run(
                    link(name, TestCall.of(INTS, list(order))), context(steps - 1L)));
        }
    }

    @Test
    @DisplayName("parts of a large list hold the right elements")
    void cutsLargeLists() {
        final XiniList list = list(numbers(1_025));
        assertThat(elements("slice", INTS, list, 31L, 34L)).containsExactly(31L, 32L, 33L);
        assertThat(elements("take", INTS, list, 1_000L)).isEqualTo(numbers(1_000));
        assertThat(elements("skip", INTS, list, 1_023L)).containsExactly(1_023L, 1_024L);
        assertThat(elements("concat", INTS, list, list)).hasSize(2_050).containsSubsequence(1_024L, 0L, 1L);
        assertThat(elements("sorted", INTS, list(numbers(1_025).reversed()))).isEqualTo(numbers(1_025));
        assertThat(list.asList()).isEqualTo(numbers(1_025));
    }

    @Test
    @DisplayName("a list of tuples, lists or units is searched and reversed like any other")
    void acceptsComposites() {
        final ExecutionContext context = ExecutionContext.builder().build();
        final CheckType pair = CheckType.tupleOf(List.of(CheckType.INT, CheckType.STRING));
        final XiniVariant one = XiniVariant.tuple(context, List.of(1L, "a"));
        final XiniVariant two = XiniVariant.tuple(context, List.of(1L, "b"));
        final XiniList pairs = XiniList.of(context, 10, List.of(one, two));
        assertThat(search(pair, pairs, XiniVariant.tuple(context, List.of(1L, "b")))).isEqualTo(1L);
        assertThat(search(INTS, XiniList.of(context, 10, List.of(list(List.of()), list(List.of(1L)))),
                list(List.of(1L)))).isEqualTo(1L);
        assertThat(search(CheckType.UNIT, XiniList.of(context, 10, List.of(XiniVariant.unit())),
                XiniVariant.unit())).isEqualTo(0L);
        assertThat(elements("reverse", CheckType.listOf(pair), pairs)).containsExactly(two, one);
    }

    @Test
    @DisplayName("integers that are no plain numbers have the order of their type")
    void ordersOtherIntegers() {
        for (final CheckType type : List.of(CheckType.of(XiniType.CHAR), CheckType.of(XiniType.DURATION),
                CheckType.of(XiniType.SIZE))) {
            assertThat(elements("sorted", CheckType.listOf(type), list(List.of(5L, 9L, 1L)))).as(type.name())
                    .containsExactly(1L, 5L, 9L);
        }
    }

    @Test
    @DisplayName("a result longer than the limit is refused before it is built and charges no unit")
    void limitsResults() {
        for (final TestCall call : List.of(
                new TestCall(List.of(INTS, INTS), List.of(list(numbers(6)), list(numbers(5))), null, 10),
                new TestCall(List.of(CheckType.listOf(CheckType.STRING), CheckType.STRING),
                        List.of(XiniList.of(context(100L), 10, List.of("aaaa", "bbbb")), "---"), null, 10))) {
            final ExecutionContext context = context(100L);
            final String name = call.type(1).equals(INTS) ? "concat" : "join";
            assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> TestCall.run(link(name, call), context))
                    .satisfies(trap -> assertThat(trap.code().id()).isEqualTo("XINI3013"));
            assertThat(context.allocationUnitsUsed()).isZero();
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("a walk and a sort observe a cancelled context")
    void observesCancellation() {
        for (final String name : List.of("sorted", "reverse", "sum", "max", "enumerate")) {
            final ExecutionContext context = ExecutionContext.builder().build();
            final BuiltinCode code = link(name, TestCall.of(INTS, list(Collections.nCopies(100_000, 0L))));
            context.cancel();
            assertThatExceptionOfType(EvaluationCancelled.class).as(name)
                    .isThrownBy(() -> TestCall.run(code, context));
        }
    }

    @Test
    @DisplayName("the uncharged order and the charged copy cost nothing, and pairs need lists of one size")
    void chargesNothingTwice() {
        final ExecutionContext context = context(1L);
        assertThat(Values.compareCharged(context, XiniType.STRING, "abc", "abd")).isEqualTo(-1);
        assertThat(Values.compareCharged(context, XiniType.STRING, "\uFFFD", "\uD83D\uDE00")).isEqualTo(-1);
        assertThat(Values.compareCharged(context, XiniType.STRING, "ab", "a")).isEqualTo(1);
        assertThat(XiniList.ofCharged(context, List.of("a", "b")).asList()).isEqualTo(List.of("a", "b"));
        assertThat(context.stepsUsed()).isZero();
        assertThat(context.allocationUnitsUsed()).isZero();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> XiniList.pairs(context, 10, List.of(1L), List.of()));
        assertThatNullPointerException().isThrownBy(() -> XiniList.ofCharged(context, Arrays.asList("a", null)));
    }

    /**
     * Runs {@code index_of} on a list that has the value.
     *
     * @param element type of the elements
     * @param list receiver
     * @param value value to find
     * @return its index
     */
    @NotNull
    private static Object search(@NotNull final CheckType element, @NotNull final XiniList list,
                                 @NotNull final Object value) {
        return ((XiniVariant) TestCall.run("List.index_of", new TestCall(List.of(CheckType.listOf(element), element),
                List.of(list, value), null, TestCall.MAX_LENGTH))).field(0);
    }

    /**
     * Runs a method that returns a list.
     *
     * @param name name of the method
     * @param type type of the receiver
     * @param values receiver, and arguments that are lists of its type or {@code int}
     * @return elements of the result
     */
    @NotNull
    private static List<Object> elements(@NotNull final String name, @NotNull final CheckType type,
                                         @NotNull final Object... values) {
        final List<CheckType> types = List.of(values).stream()
                .map(value -> value instanceof XiniList ? type : CheckType.INT).toList();
        final XiniList result = (XiniList) TestCall.run("List." + name,
                new TestCall(types, List.of(values), null, TestCall.MAX_LENGTH));
        return List.copyOf(result.asList());
    }

    /**
     * Links a method of lists.
     *
     * @param name name without the type
     * @param call call site
     * @return code of the call
     */
    @NotNull
    private static BuiltinCode link(@NotNull final String name, @NotNull final TestCall call) {
        return Objects.requireNonNull(BuiltinTable.standard().find("List." + name), name).link(call);
    }

    /**
     * Returns the numbers from zero.
     *
     * @param size number of numbers
     * @return ascending numbers
     */
    @NotNull
    private static List<Long> numbers(final int size) {
        return LongStream.range(0L, size).boxed().toList();
    }

    /**
     * Creates a list as a script holds it.
     *
     * @param elements elements
     * @return the list
     */
    @NotNull
    private static XiniList list(@NotNull final List<Long> elements) {
        return XiniList.of(ExecutionContext.builder().build(), TestCall.MAX_LENGTH, elements);
    }

    /**
     * Creates a context with a step limit.
     *
     * @param steps step limit
     * @return fresh context
     */
    @NotNull
    private static ExecutionContext context(final long steps) {
        return ExecutionContext.builder().limits(ExecutionLimits.DEFAULTS.withMaxSteps(steps)).build();
    }
}
