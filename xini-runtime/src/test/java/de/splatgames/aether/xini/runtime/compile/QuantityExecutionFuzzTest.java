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

package de.splatgames.aether.xini.runtime.compile;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs generated programs with quantity arithmetic, conversions and postfix units against a result computed with exact
 * integers and the factors of the units.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QuantityExecutionFuzzTest {

    /**
     * Number of fixed programs.
     */
    private static final int PROGRAMS = 500;

    /**
     * Number of fixed programs that compare the charge of a postfix unit with its written forms.
     */
    private static final int CHARGES = 150;

    /**
     * Least number of fixed programs that end in each way for each result type.
     */
    private static final int MIN_PER_END = 2;

    /**
     * Least number of results of successful programs that left their range under a wrapping or saturating operator.
     */
    private static final int MIN_LEFT = 10;

    /**
     * Upper bound of the steps the search for the least sufficient step limit starts from.
     */
    private static final long MOST_STEPS = 512L;

    @FuzzTest(maxDuration = "10s")
    @DisplayName("every program of the fuzzer computes the exact result or traps as the exact result demands")
    void computesFuzzedPrograms(@NotNull final FuzzedDataProvider data) {
        check(new QuantityGenerator(bound -> data.consumeInt(0, bound - 1)), "the fuzzer");
    }

    @Test
    @Timeout(value = 120, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("500 fixed programs compute the exact result, a fair share of them without a trap in every form")
    void computesFixedPrograms() {
        final Map<String, Integer> ends = new TreeMap<>();
        final Map<String, Integer> endsByType = new TreeMap<>();
        int wrapped = 0;
        int saturated = 0;
        final Map<QuantityGenerator.Form, Integer> succeeded = new EnumMap<>(QuantityGenerator.Form.class);
        final Set<QuantityGenerator.Type> types = EnumSet.noneOf(QuantityGenerator.Type.class);
        for (int seed = 0; seed < PROGRAMS; seed++) {
            final QuantityGenerator generator = new QuantityGenerator(new Random(seed)::nextInt);
            final QuantityGenerator.Known known = check(generator, "seed " + seed);
            final String end = known.code() == null ? "success" : known.code();
            ends.merge(end, 1, Integer::sum);
            endsByType.merge(known.type() + "/" + end, 1, Integer::sum);
            if (known.code() == null) {
                types.add(known.type());
                wrapped += generator.wrapped();
                saturated += generator.saturated();
                for (final QuantityGenerator.Form form : generator.forms()) {
                    succeeded.merge(form, 1, Integer::sum);
                }
            }
        }

        assertThat(ends).as("ends").containsOnlyKeys("success", QuantityGenerator.OVERFLOW,
                QuantityGenerator.DIVISION);
        assertThat(ends.get("success")).as("successes in %s", ends).isGreaterThan(PROGRAMS * 2 / 5);
        assertThat(ends.get(QuantityGenerator.OVERFLOW)).as("overflows in %s", ends).isGreaterThan(PROGRAMS / 20);
        assertThat(ends.get(QuantityGenerator.DIVISION)).as("divisions by zero in %s", ends)
                .isGreaterThan(PROGRAMS / 50);
        final List<String> keys = new ArrayList<>();
        for (final QuantityGenerator.Type type : QuantityGenerator.Type.values()) {
            for (final String end : List.of("success", QuantityGenerator.OVERFLOW, QuantityGenerator.DIVISION)) {
                keys.add(type + "/" + end);
            }
        }
        assertThat(endsByType).as("ends per result type").containsOnlyKeys(keys);
        assertThat(endsByType.values()).as("programs per result type and end in %s", endsByType)
                .allMatch(count -> count >= MIN_PER_END);
        assertThat(wrapped).as("results that really wrapped around in successful programs").isGreaterThan(MIN_LEFT);
        assertThat(saturated).as("results that were really clamped in successful programs")
                .isGreaterThan(MIN_LEFT);
        assertThat(types).as("result types of successes").containsExactlyInAnyOrder(QuantityGenerator.Type.values());
        assertThat(succeeded).as("forms in successful programs").containsOnlyKeys(QuantityGenerator.Form.values());
        assertThat(succeeded.values()).as("successful programs per form in %s", succeeded)
                .allMatch(count -> count >= PROGRAMS / 25);
    }

    @Test
    @Timeout(value = 120, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("a postfix unit that widens costs one step less than a written conversion, and as much as the call")
    void chargesPostfixUnitsLikeTheirForms() {
        int compared = 0;
        for (int seed = 0; seed < CHARGES; seed++) {
            final QuantityGenerator generator = new QuantityGenerator(new Random(seed)::nextInt);
            final boolean ticks = generator.below(4) != 0;
            final QuantityGenerator.Type type = ticks ? QuantityGenerator.Type.TICKS : QuantityGenerator.Type.HEALTH;
            final QuantityGenerator.Known receiver = ticks ? generator.receiver(type, 2)
                    : new QuantityGenerator.Known("a", QuantityGenerator.Type.INT,
                    generator.value(QuantityGenerator.Variable.I8), null);
            final int unit = generator.below(type.units.size());
            if (receiver.code() != null || type.under("", receiver.value()
                    .multiply(BigInteger.valueOf(type.factors.get(unit))), 0).code() != null) {
                continue;
            }
            final String name = type.units.get(unit);
            final String bindings = generator.bindings();
            final String implicit = receiver.postfix(name);
            final String written = receiver.postfix("to<" + type.base + ">()." + name);
            final String call = type.unitName + "::" + name + "(" + receiver.text() + ")";
            final long steps = leastSteps(bindings, implicit);
            assertThat(leastSteps(bindings, written) - steps).as("%s against %s", written, implicit).isEqualTo(1L);
            assertThat(leastSteps(bindings, call) - steps).as("%s against %s", call, implicit).isEqualTo(0L);
            compared++;
        }
        assertThat(compared).as("compared receivers").isGreaterThan(CHARGES / 2);
    }

    /**
     * Generates one program, runs it as an open and as a secret value and compares both with the exact result.
     *
     * @param generator unused generator
     * @param origin where its decisions come from
     * @return the generated expression with its exact result
     */
    @NotNull
    private static QuantityGenerator.Known check(@NotNull final QuantityGenerator generator,
                                                 @NotNull final String origin) {
        final QuantityGenerator.Known known = generator.expression();
        final String items = "fn t() -> " + known.type().unitName + " { " + generator.bindings() + known.text() + " }";
        final String description = origin + ": " + items + " = " + (known.code() == null ? known.value()
                : known.code());
        final Program program = Program.withUnits(QuantityGenerator.UNITS, items);
        assertThat(program.errors(List.of("t"))).as(description).isEmpty();
        final Evaluated open = evaluate(program, false);
        final Evaluated hidden = evaluate(program, true);
        if (known.code() != null) {
            assertThat(open.trap()).as(description).isNotNull();
            assertThat(open.trap().code().id()).as(description).isEqualTo(known.code());
            assertThat(hidden.trap()).as(description).isNotNull();
            assertThat(hidden.trap().code()).as(description).isEqualTo(open.trap().code());
            assertThat(hidden.trap().location()).as(description).isEqualTo(open.trap().location());
            assertThat(hidden.trap().trapMessage().toPlainString()).as(description)
                    .isEqualTo(open.trap().code().summary());
            assertThat(hidden.trap().getCause()).as(description).isNull();
            return known;
        }
        assertThat(open.trap()).as(description).isNull();
        assertThat(hidden.trap()).as(description).isNull();
        assertThat(show(open.value())).as(description).isEqualTo(expected(known));
        assertThat(show(hidden.value())).as(description).isEqualTo(expected(known));
        return known;
    }

    /**
     * Writes the exact result as {@link #show(XiniValue)} writes a value.
     *
     * @param known expression with a result
     * @return type and count of a quantity, the number of an integer, or the truth of a comparison
     */
    @NotNull
    private static String expected(@NotNull final QuantityGenerator.Known known) {
        final BigInteger value = known.value();
        assertThat(value).isNotNull();
        return switch (known.type()) {
            case TICKS, HEALTH, PX, BIG -> known.type().unitName + " " + value;
            case LONG, INT -> value.toString();
            case BOOLEAN -> Boolean.toString(value.signum() != 0);
        };
    }

    /**
     * Writes a value for a comparison with the exact result.
     *
     * @param value result of a run
     * @return type and count of a quantity, the number of an integer, or the truth of a comparison
     */
    @NotNull
    private static String show(@Nullable final XiniValue value) {
        if (value instanceof final XiniValue.Quantity quantity) {
            return quantity.value().type().name() + " " + quantity.value().toBigInteger();
        }
        if (value instanceof final XiniValue.Int number) {
            return number.value().toString();
        }
        if (value instanceof final XiniValue.Bool truth) {
            return Boolean.toString(truth.value());
        }
        return String.valueOf(value);
    }

    /**
     * Evaluates the function {@code t} as the body of a computed value.
     *
     * @param program program
     * @param secret whether the value is secret
     * @return its value or its trap
     */
    @NotNull
    private static Evaluated evaluate(@NotNull final Program program, final boolean secret) {
        try {
            return new Evaluated(ClosureBackend.create(program)
                    .compileBody(program.body("t"), "server.port", secret, false)
                    .evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT), null);
        } catch (final XiniTrap trap) {
            return new Evaluated(null, trap);
        }
    }

    /**
     * Finds the least step limit under which a body runs.
     *
     * @param bindings bindings before the body
     * @param expression expression the body evaluates and drops
     * @return least sufficient number of steps
     */
    private static long leastSteps(@NotNull final String bindings, @NotNull final String expression) {
        final Program program = Program.withUnits(QuantityGenerator.UNITS, "fn t() -> int { let one: int = 1;"
                + " let _ = one.to<long>(); " + bindings + "let _ = { " + expression + " }; 1 }");
        final CompiledScript script = program.compile();
        assertThat(runs(script, MOST_STEPS)).as("%s runs within %d steps", expression, MOST_STEPS).isTrue();
        long low = 0L;
        long high = MOST_STEPS;
        while (high - low > 1L) {
            final long middle = (low + high) >>> 1;
            if (runs(script, middle)) {
                high = middle;
            } else {
                low = middle;
            }
        }
        return high;
    }

    /**
     * Runs a script under a step limit.
     *
     * @param script script
     * @param steps step limit
     * @return whether it ran to its end
     */
    private static boolean runs(@NotNull final CompiledScript script, final long steps) {
        try {
            script.evaluate(ExecutionContext.builder().limits(ExecutionLimits.DEFAULTS.withMaxSteps(steps)).build(),
                    CompileSupport.ENVIRONMENT);
            return true;
        } catch (final StepLimitExceeded exceeded) {
            return false;
        }
    }

    /**
     * Value or trap of one run.
     *
     * @param value result, {@code null} after a trap
     * @param trap trap, {@code null} after a result
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Evaluated(@Nullable XiniValue value, @Nullable XiniTrap trap) {
    }
}
