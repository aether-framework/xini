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
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies the built-in methods that take a function on receivers of several storage nodes, with functions of the
 * host that count their calls.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FunctionRowsTest {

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
    @DisplayName("a long receiver costs exact steps and units, calls once per element and gives the expected result")
    @CsvSource(textBlock = """
            List.map,             0,    1,    1
            List.map,             1,    3,    2
            List.map,             33,   67,   34
            List.map,             1025, 2051, 1026
            List.filter,          33,   67,   18
            List.filter,          1025, 2051, 514
            List.flat_map,        33,   133,  67
            List.flat_map,        1025, 4101, 2051
            List.fold,            33,   67,   0
            List.fold,            1025, 2051, 0
            List.any,             33,   3,    0
            List.all,             1025, 2051, 0
            List.find,            1025, 3,    2
            List.sorted_by_key,   33,   265,  34
            List.sorted_by_key,   1025, 13326, 1026
            Map.map_values,       33,   67,   67
            Map.map_values,       1025, 2051, 2051
            Map.filter,           33,   67,   35
            Map.filter,           1025, 2051, 1027
            """)
    void walksLongReceivers(@NotNull final String name, final int size, final long steps, final long units) {
        final List<Long> elements = LongStream.range(0L, size).map(index -> size - index).boxed().toList();
        final AtomicLong calls = new AtomicLong();
        final ExecutionContext context = context(steps, units);
        final Object result = run(name.startsWith("Map") ? mapCall(name, elements, calls)
                : listCall(name, elements, calls), context, name);

        assertThat(context.stepsUsed()).isEqualTo(steps);
        assertThat(context.allocationUnitsUsed()).isEqualTo(units);
        assertThat(result).isEqualTo(reference(name, elements));
        assertThat(calls.get()).isEqualTo(name.endsWith("any") || name.endsWith("find") ? Math.min(size, 1) : size);
        final AtomicLong again = new AtomicLong();
        assertThatExceptionOfType(StepLimitExceeded.class).isThrownBy(() -> run(name.startsWith("Map")
                ? mapCall(name, elements, again) : listCall(name, elements, again), context(steps - 1L, units),
                name));
    }

    @Test
    @DisplayName("sorted_by_key is stable, puts NaN last and -0.0 before 0.0, and charges the same for every order")
    void sortsByKeyStably() {
        final Random random = new Random(20_261_216L);
        for (int size = 0; size <= 200; size++) {
            final List<Long> elements = new ArrayList<>();
            for (int index = 0; index < size; index++) {
                elements.add((long) random.nextInt(Math.max(1, size / 4)));
            }
            final List<Double> keys = List.of(Double.NaN, -0.0D, 0.0D, 1.5D, -3.0D);
            final GuestFunction key = (context, arguments) -> {
                context.step(1L);
                return keys.get((int) ((Long) arguments[0] % keys.size()));
            };
            final List<Object> expected = new ArrayList<>(elements);
            expected.sort(Comparator.comparing(element -> keys.get((int) ((Long) element % keys.size())),
                    Double::compare));
            final List<Long> reversed = new ArrayList<>(elements);
            Collections.reverse(reversed);
            final List<Long> ordered = new ArrayList<>(elements);
            ordered.sort(null);
            long charged = -1L;
            for (final List<Long> input : List.of(elements, reversed, ordered)) {
                final ExecutionContext context = ExecutionContext.create();
                final TestCall call = new TestCall(List.of(INTS, CheckType.functionOf(List.of(CheckType.INT),
                        CheckType.DOUBLE)), List.of(list(input), key), null, TestCall.MAX_LENGTH, INTS);
                final Object result = run(call, context, "List.sorted_by_key");
                if (input == elements) {
                    assertThat(((XiniList) result).asList()).as("size %d", size).isEqualTo(expected);
                }
                assertThat(charged == -1L || charged == context.stepsUsed()).as("size %d", size).isTrue();
                charged = context.stepsUsed();
            }
        }
    }

    @Test
    @DisplayName("a long run of calls observes a cancelled context")
    void observesCancellation() {
        final ExecutionContext context = ExecutionContext.create();
        final GuestFunction cancelling = (running, arguments) -> {
            if ((Long) arguments[0] == 5_000L) {
                running.cancel();
            }
            return arguments[0];
        };
        final List<Long> elements = LongStream.range(0L, 20_000L).boxed().toList();
        final TestCall call = new TestCall(List.of(INTS, CheckType.functionOf(List.of(CheckType.INT), CheckType.INT)),
                List.of(list(elements), cancelling), null, TestCall.MAX_LENGTH, INTS);

        assertThatExceptionOfType(EvaluationCancelled.class)
                .isThrownBy(() -> run(call, context, "List.map"));
        assertThat(context.stepsUsed()).isLessThan(9_000L);
    }

    @Test
    @DisplayName("flat_map stops at the length limit before it copies the inner list that crosses it")
    void limitsFlatMap() {
        final GuestFunction pair = (context, arguments) -> list(List.of((Long) arguments[0], (Long) arguments[0]));
        final TestCall call = new TestCall(List.of(INTS, CheckType.functionOf(List.of(CheckType.INT), INTS)),
                List.of(list(List.of(1L, 2L)), pair), null, 3, INTS);
        final ExecutionContext context = ExecutionContext.create();

        assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> run(call, context, "List.flat_map"))
                .satisfies(trap -> {
                    assertThat(trap.code().id()).isEqualTo("XINI3013");
                    assertThat(trap.location()).isEqualTo(TestCall.SPAN);
                });
        assertThat(context.stepsUsed()).isEqualTo(5L);
        assertThat(context.allocationUnitsUsed()).isZero();
    }

    @Test
    @DisplayName("an absent value and an error are passed on as the same object, without a call")
    void passesTheOtherSideOn() {
        final GuestFunction never = (context, arguments) -> {
            throw new AssertionError("called");
        };
        final CheckType outcome = CheckType.resultOf(CheckType.INT, CheckType.INT);
        final CheckType optional = CheckType.optionalOf(CheckType.INT);
        final XiniVariant error = XiniVariant.err(ExecutionContext.create(), 7L);
        final XiniVariant success = XiniVariant.ok(ExecutionContext.create(), 1L);
        for (final String name : List.of("Result.map", "Result.and_then", "Result.map_err", "Option.map",
                "Option.and_then")) {
            final CheckType receiver = name.startsWith("Option") ? optional : outcome;
            final CheckType function = CheckType.functionOf(List.of(CheckType.INT),
                    name.endsWith("and_then") ? receiver : CheckType.INT);
            final Object passed = name.startsWith("Option") ? XiniVariant.none()
                    : name.endsWith("map_err") ? success : error;
            final ExecutionContext context = ExecutionContext.create();
            assertThat(run(new TestCall(List.of(receiver, function), List.of(passed, never), null,
                    TestCall.MAX_LENGTH, receiver), context, name)).as(name).isSameAs(passed);
            assertThat(context.stepsUsed()).as(name).isEqualTo(1L);
            assertThat(context.allocationUnitsUsed()).as(name).isZero();
        }
    }

    /**
     * Links and runs one call of a function of the standard table.
     *
     * @param call the call
     * @param context context to charge
     * @param name name of the function
     * @return the result
     */
    @NotNull
    private static Object run(@NotNull final TestCall call, @NotNull final ExecutionContext context,
                              @NotNull final String name) {
        final BuiltinFunction function = Objects.requireNonNull(BuiltinTable.standard().find(name), name);
        return call.execute(function.link(call), context);
    }

    /**
     * Creates the call of a method of a list with a function of the host.
     *
     * @param name name of the method
     * @param elements elements of the receiver
     * @param calls counter of the calls of the function
     * @return the call
     */
    @NotNull
    private static TestCall listCall(@NotNull final String name, @NotNull final List<Long> elements,
                                     @NotNull final AtomicLong calls) {
        final XiniList receiver = list(elements);
        return switch (name) {
            case "List.fold" -> new TestCall(List.of(INTS, CheckType.INT, CheckType.functionOf(
                    List.of(CheckType.INT, CheckType.INT), CheckType.INT)), List.of(receiver, 0L,
                    counted(calls, arguments -> (Long) arguments[0] + (Long) arguments[1])), null,
                    TestCall.MAX_LENGTH, CheckType.INT);
            case "List.flat_map" -> new TestCall(List.of(INTS, CheckType.functionOf(List.of(CheckType.INT), INTS)),
                    List.of(receiver, counted(calls, arguments -> list(List.of((Long) arguments[0],
                            (Long) arguments[0])))), null, TestCall.MAX_LENGTH, INTS);
            case "List.filter", "List.any", "List.all", "List.find" -> new TestCall(List.of(INTS,
                    CheckType.functionOf(List.of(CheckType.INT), CheckType.BOOLEAN)), List.of(receiver,
                    counted(calls, arguments -> name.endsWith("all") || (Long) arguments[0] % 2L == 1L)), null,
                    TestCall.MAX_LENGTH, null);
            default -> new TestCall(List.of(INTS, CheckType.functionOf(List.of(CheckType.INT), CheckType.INT)),
                    List.of(receiver, counted(calls, arguments -> -(Long) arguments[0])), null, TestCall.MAX_LENGTH,
                    INTS);
        };
    }

    /**
     * Creates the call of a method of a map from each element to its double with a function of the host.
     *
     * @param name name of the method
     * @param elements keys of the receiver
     * @param calls counter of the calls of the function
     * @return the call
     */
    @NotNull
    private static TestCall mapCall(@NotNull final String name, @NotNull final List<Long> elements,
                                    @NotNull final AtomicLong calls) {
        final XiniMap receiver = map(elements);
        if ("Map.filter".equals(name)) {
            return new TestCall(List.of(TABLE, CheckType.functionOf(List.of(CheckType.INT, CheckType.INT),
                    CheckType.BOOLEAN)), List.of(receiver, counted(calls, arguments -> (Long) arguments[0] % 2L == 1L
                    && (Long) arguments[1] == 2L * (Long) arguments[0])), null, TestCall.MAX_LENGTH, TABLE);
        }
        return new TestCall(List.of(TABLE, CheckType.functionOf(List.of(CheckType.INT), CheckType.INT)),
                List.of(receiver, counted(calls, arguments -> (Long) arguments[0] + 1L)), null, TestCall.MAX_LENGTH,
                TABLE);
    }

    /**
     * Computes the result of a method with the collections of Java.
     *
     * @param name name of the method
     * @param elements elements of the receiver, or its keys
     * @return the expected result
     */
    @NotNull
    private static Object reference(@NotNull final String name, @NotNull final List<Long> elements) {
        return switch (name) {
            case "List.map" -> list(elements.stream().map(element -> -element).toList());
            case "List.filter" -> list(elements.stream().filter(element -> element % 2L == 1L).toList());
            case "List.flat_map" -> list(elements.stream().flatMap(element -> List.of(element, element).stream())
                    .toList());
            case "List.fold" -> elements.stream().mapToLong(Long::longValue).sum();
            case "List.any" -> elements.stream().anyMatch(element -> element % 2L == 1L);
            case "List.all" -> true;
            case "List.find" -> elements.stream().filter(element -> element % 2L == 1L).findFirst()
                    .<Object>map(element -> XiniVariant.some(ExecutionContext.create(), element))
                    .orElse(XiniVariant.none());
            case "List.sorted_by_key" -> list(elements.stream().sorted(Comparator.comparing(
                    (Function<Long, Long>) element -> -element)).toList());
            case "Map.map_values" -> {
                final List<Long> values = elements.stream().map(element -> 2L * element + 1L).toList();
                yield XiniMap.of(ExecutionContext.create(), TestCall.MAX_LENGTH, elements, values);
            }
            default -> {
                final List<Long> kept = elements.stream().filter(element -> element % 2L == 1L).toList();
                yield XiniMap.of(ExecutionContext.create(), TestCall.MAX_LENGTH, kept,
                        kept.stream().map(element -> 2L * element).toList());
            }
        };
    }

    /**
     * Wraps a computation as a function that charges one step per call and counts its calls.
     *
     * @param calls counter of the calls
     * @param body computes the result of the boxed arguments
     * @return the function
     */
    @NotNull
    private static GuestFunction counted(@NotNull final AtomicLong calls,
                                         @NotNull final Function<Object[], Object> body) {
        return (context, arguments) -> {
            calls.incrementAndGet();
            context.step(1L);
            return Objects.requireNonNull(body.apply(arguments));
        };
    }

    /**
     * Creates a list without a charge.
     *
     * @param elements its elements
     * @return the list
     */
    @NotNull
    private static XiniList list(@NotNull final List<Long> elements) {
        return XiniList.of(ExecutionContext.create(), TestCall.MAX_LENGTH, elements);
    }

    /**
     * Creates a map from each key to its double without a charge.
     *
     * @param keys its keys
     * @return the map
     */
    @NotNull
    private static XiniMap map(@NotNull final List<Long> keys) {
        return XiniMap.of(ExecutionContext.create(), TestCall.MAX_LENGTH, keys,
                keys.stream().map(key -> 2L * key).toList());
    }

    /**
     * Creates a context with limits for steps and units.
     *
     * @param steps step limit
     * @param units allocation limit
     * @return fresh context
     */
    @NotNull
    private static ExecutionContext context(final long steps, final long units) {
        return ExecutionContext.builder().limits(ExecutionLimits.DEFAULTS.withMaxSteps(steps)
                .withMaxAllocationUnits(Math.max(1L, units))).build();
    }
}
