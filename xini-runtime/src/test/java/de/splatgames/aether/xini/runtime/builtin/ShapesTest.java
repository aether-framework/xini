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
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * Verifies what the code of every call has in common: the order of the arguments, the charge and the place of a trap.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ShapesTest {

    /**
     * Location an argument gives to its own trap.
     */
    private static final Span INNER = Span.of(SourceId.of(1), 12, 14);

    /**
     * Number of arguments, then the shape, for every argument carrier; the operation always traps.
     */
    private static final Map<String, BiFunction<BuiltinCall, BuiltinCost, BuiltinCode>> SHAPES = Map.ofEntries(
            Map.entry("long 1 toLong", (call, cost) -> Shapes.longToLong(call, cost, (context, a) -> {
                throw trap(context);
            })),
            Map.entry("long 2 toLong", (call, cost) -> Shapes.longsToLong(call, cost, (context, a, b) -> {
                throw trap(context);
            })),
            Map.entry("long 3 toLong", (call, cost) -> Shapes.longRangeToLong(call, cost, (context, a, b, c) -> {
                throw trap(context);
            })),
            Map.entry("long 1 toDouble", (call, cost) -> Shapes.longToDouble(call, cost, (context, a) -> {
                throw trap(context);
            })),
            Map.entry("long 1 toBoolean", (call, cost) -> Shapes.longToBoolean(call, cost, (context, a) -> {
                throw trap(context);
            })),
            Map.entry("long 1 toOptional", (call, cost) -> Shapes.longToOptional(call, cost, (context, a) -> {
                throw trap(context);
            })),
            Map.entry("long 2 toOptional", (call, cost) -> Shapes.longsToOptional(call, cost, (context, a, b) -> {
                throw trap(context);
            })),
            Map.entry("long 2 toText", (call, cost) -> Shapes.longsToText(call, cost, (context, a, b) -> {
                throw trap(context);
            })),
            Map.entry("double 1 toDouble", (call, cost) -> Shapes.doubleToDouble(call, cost, (context, a) -> {
                throw trap(context);
            })),
            Map.entry("double 2 toDouble", (call, cost) -> Shapes.doublesToDouble(call, cost, (context, a, b) -> {
                throw trap(context);
            })),
            Map.entry("double 3 toDouble", (call, cost) -> Shapes.doubleRangeToDouble(call, cost,
                    (context, a, b, c) -> {
                        throw trap(context);
                    })),
            Map.entry("double 1 toLong", (call, cost) -> Shapes.doubleToLong(call, cost, (context, a) -> {
                throw trap(context);
            })),
            Map.entry("double 1 toBoolean", (call, cost) -> Shapes.doubleToBoolean(call, cost, (context, a) -> {
                throw trap(context);
            })),
            Map.entry("double 1 toOptional", (call, cost) -> Shapes.doubleToOptional(call, cost, (context, a) -> {
                throw trap(context);
            })),
            Map.entry("object 1 toLong", (call, cost) -> Shapes.objectToLong(call, cost, (context, a) -> {
                throw trap(context);
            })),
            Map.entry("object 1 toObject", (call, cost) -> Shapes.objectToObject(call, cost, (context, a) -> {
                throw trap(context);
            })),
            Map.entry("object 2 toObject", (call, cost) -> Shapes.objectsToObject(call, cost, (context, a, b) -> {
                throw trap(context);
            })),
            Map.entry("object 3 toObject", (call, cost) -> Shapes.objectRangeToObject(call, cost,
                    (context, a, b, c) -> {
                        throw trap(context);
                    })));

    @Test
    @DisplayName("every shape runs its arguments once from left to right and gives its trap the place of the call")
    void runsArgumentsInOrder() {
        SHAPES.forEach((name, shape) -> {
            final int count = count(name);
            final TestCall call = call(name, Collections.nCopies(count, value(name)));
            final BuiltinCode code = shape.apply(call, Shapes.CONSTANT);
            assertThat(call.compiled()).as(name).isEqualTo(List.of(0, 1, 2).subList(0, count));
            assertThat(call.ran()).as(name).isEmpty();

            final XiniTrap trap = catchThrowableOfType(XiniTrap.class, () -> TestCall.run(code, context(1L)));
            assertThat(trap.location()).as(name).isEqualTo(TestCall.SPAN);
            assertThat(call.ran()).as(name).isEqualTo(List.of(0, 1, 2).subList(0, count));
        });
    }

    @Test
    @DisplayName("a trap inside an argument keeps its place, and nothing after it runs or is charged")
    void keepsPlaceOfInnerTrap() {
        SHAPES.forEach((name, shape) -> {
            for (int failing = 0; failing < count(name); failing++) {
                final ExecutionContext context = context(1L);
                final XiniTrap located = trap(context).at(INNER);
                final List<Object> values = new ArrayList<>(Collections.nCopies(count(name), value(name)));
                values.set(failing, located);
                final TestCall call = call(name, values);
                final BuiltinCode code = shape.apply(call, Shapes.CONSTANT);

                assertThat(catchThrowableOfType(XiniTrap.class, () -> TestCall.run(code, context)))
                        .as(name).isSameAs(located);
                assertThat(call.ran()).as(name).hasSize(failing + 1);
                assertThat(context.stepsUsed()).as(name).isZero();
            }
        });
    }

    @Test
    @DisplayName("a trap inside an argument without a place does not get the place of the call")
    void leavesUnlocatedInnerTrap() {
        SHAPES.forEach((name, shape) -> {
            final ExecutionContext context = context(1L);
            final XiniTrap unlocated = trap(context);
            final TestCall call = call(name, Collections.nCopies(count(name), unlocated));
            final BuiltinCode code = shape.apply(call, Shapes.CONSTANT);
            assertThat(catchThrowableOfType(XiniTrap.class, () -> TestCall.run(code, context)))
                    .as(name).isSameAs(unlocated);
        });
    }

    @Test
    @DisplayName("the step is charged after the arguments and before the work")
    void chargesBeforeWork() {
        SHAPES.forEach((name, shape) -> {
            final TestCall call = call(name, Collections.nCopies(count(name), value(name)));
            final BuiltinCode code = shape.apply(call, Shapes.CONSTANT);
            assertThatExceptionOfType(StepLimitExceeded.class).as(name)
                    .isThrownBy(() -> TestCall.run(code, context(0L)));
            assertThat(call.ran()).as(name).hasSize(count(name));
        });
    }

    @Test
    @DisplayName("every shape refuses a call with another number of arguments")
    void refusesWrongCount() {
        SHAPES.forEach((name, shape) -> {
            final TestCall call = call(name, Collections.nCopies(count(name) + 1, value(name)));
            assertThatIllegalArgumentException().as(name).isThrownBy(() -> shape.apply(call, Shapes.CONSTANT));
        });
    }

    @Test
    @DisplayName("an absent result is the shared None and costs nothing, a present one costs two units")
    void chargesOptionalResults() {
        final ExecutionContext context = context(2L);
        final Object absent = TestCall.run(Shapes.longToOptional(
                TestCall.of(CheckType.INT, 1L), Shapes.OPTIONAL, (active, value) -> null), context);
        assertThat(absent).isSameAs(XiniVariant.none());
        assertThat(context.allocationUnitsUsed()).isZero();

        final Object present = TestCall.run(Shapes.longToOptional(
                TestCall.of(CheckType.INT, 1L), Shapes.OPTIONAL, (active, value) -> value + 1L), context);
        assertThat(((XiniVariant) present).field(0)).isEqualTo(2L);
        assertThat(context.allocationUnitsUsed()).isEqualTo(2L);
    }

    @Test
    @DisplayName("a string longer than the limit traps at the call")
    void limitsStrings() {
        final TestCall call = new TestCall(List.of(CheckType.INT, CheckType.INT), List.of(1L, 2L), null, 3);
        assertThat(TestCall.run(Shapes.longsToText(call, Shapes.CONSTANT, (context, a, b) -> "abc"), context(1L)))
                .isEqualTo("abc");
        final XiniTrap trap = catchThrowableOfType(XiniTrap.class, () -> TestCall.run(
                Shapes.longsToText(call, Shapes.CONSTANT, (context, a, b) -> "abcd"), context(1L)));
        assertThat(trap.code()).isEqualTo(XiniRuntimeCodes.ALLOCATION_LIMIT);
        assertThat(trap.location()).isEqualTo(TestCall.SPAN);
    }

    @Test
    @DisplayName("a missing type argument and a type without values of a scalar are refused")
    void refusesTypes() {
        final TestCall call = TestCall.of(CheckType.UNIT, XiniVariant.unit());
        assertThatIllegalArgumentException().isThrownBy(() -> Shapes.target(call));
        assertThatIllegalArgumentException().isThrownBy(() -> Shapes.atom(call, 0));
    }

    /**
     * Returns the number of arguments of a shape.
     *
     * @param name name of the shape
     * @return argument count
     */
    private static int count(@NotNull final String name) {
        return Integer.parseInt(name.split(" ")[1]);
    }

    /**
     * Returns a value of the argument type of a shape.
     *
     * @param name name of the shape
     * @return the value
     */
    @NotNull
    private static Object value(@NotNull final String name) {
        return switch (name.split(" ")[0]) {
            case "long" -> 1L;
            case "double" -> 1.0;
            default -> "a";
        };
    }

    /**
     * Creates a call with arguments that fit a shape.
     *
     * @param name name of the shape
     * @param values values of the arguments
     * @return the call
     */
    @NotNull
    private static TestCall call(@NotNull final String name, @NotNull final List<Object> values) {
        return TestCall.of(switch (name.split(" ")[0]) {
            case "long" -> CheckType.INT;
            case "double" -> CheckType.DOUBLE;
            default -> CheckType.STRING;
        }, values.toArray());
    }

    /**
     * Creates a trap without a location.
     *
     * @param context active execution context
     * @return the trap
     */
    @NotNull
    private static XiniTrap trap(@NotNull final ExecutionContext context) {
        return Shapes.failure(context, "failed");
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
