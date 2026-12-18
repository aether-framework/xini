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

package de.splatgames.aether.xini.runtime.eval;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.ScriptStats;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.backend.ScriptEnvironment;
import de.splatgames.aether.xini.runtime.compile.Program;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.math.BigInteger;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static de.splatgames.aether.xini.runtime.eval.TestProgram.evaluate;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.failure;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.show;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs generated scripts through the executor.
 *
 * <p>The oracles: the checker accepts every program; a run ends with a value, with nothing or with a failure a script
 * can cause, and never with a defect, a deadline or an exception; its counters and the parts of its result stay within
 * the limits; a second run on another kind of thread ends equally and counts the same; the counted steps and units are
 * exactly what the script needs; every number lies inside its type; an expression over integers and truth values has
 * the result the generator has computed itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptExecutionFuzzTest {

    /**
     * Largest number of steps of a run.
     */
    private static final long STEPS = 2_000L;

    /**
     * Largest number of active calls of a run.
     */
    private static final int CALLS = 40;

    /**
     * Largest number of allocation units of a run.
     */
    private static final long UNITS = 20_000L;

    /**
     * Largest length of a string or collection.
     */
    private static final int LENGTH = 1_000;

    /**
     * Limits of a run.
     */
    @NotNull
    private static final ScriptLimits LIMITS = ScriptLimits.defaults().withMaxSteps(STEPS).withMaxCallDepth(CALLS)
            .withMaxAllocationUnits(UNITS).withMaxLength(LENGTH).withDeadline(Duration.ofSeconds(5L));

    /**
     * Codes a written program can end with: the traps of its forms and the counted limits. Every other code is a
     * defect, because no program converts, gives up or prints. {@code unwrap} on an absent value is {@code XINI3007},
     * and a negative count of {@code take} or {@code repeat} is {@code XINI3009}.
     */
    @NotNull
    private static final Set<String> CODES = Set.of("XINI3001", "XINI3002", "XINI3003", "XINI3004", "XINI3005",
            "XINI3007", "XINI3008", "XINI3009", "XINI3011", "XINI3012", "XINI3013");

    /**
     * Number of programs of the normal check.
     */
    private static final int PROGRAMS = 500;

    /**
     * Forms whose calls count as reached only when the function with built-in functions has run and given the result
     * the JDK collections give, because the text of a call does not show that it has been run.
     */
    @NotNull
    private static final Set<ScriptGenerator.Form> VERIFIED = EnumSet.of(ScriptGenerator.Form.LIST_SORTED,
            ScriptGenerator.Form.LIST_SUM, ScriptGenerator.Form.FUNCTION_BUILTIN, ScriptGenerator.Form.CHANGE_BUILTIN);

    /**
     * Processor time of all programs of the normal check, compilation included.
     */
    private static final long PROCESSOR_SECONDS = 10L;

    /**
     * Processor time of the threads.
     */
    @NotNull
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    @FuzzTest(maxDuration = "10s")
    @DisplayName("every accepted program of the fuzzer keeps the promises of the executor")
    void runsFuzzedPrograms(@NotNull final FuzzedDataProvider data) {
        new Run(new ScriptGenerator(new ScriptGenerator.FuzzedChoices(data)), "the fuzzer").check();
    }

    @Test
    @Timeout(value = 120, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("500 fixed programs reach every form, keep the promises and need few seconds of processor time")
    void runsFixedPrograms() {
        final Set<ScriptGenerator.Form> forms = EnumSet.noneOf(ScriptGenerator.Form.class);
        final Set<KnownBuiltin.Kind> kinds = EnumSet.noneOf(KnownBuiltin.Kind.class);
        final Map<String, Integer> ends = new TreeMap<>();
        final Map<String, Integer> known = new TreeMap<>();
        final long before = THREADS.getCurrentThreadCpuTime();
        long elsewhere = 0L;
        for (int seed = 0; seed < PROGRAMS; seed++) {
            final Run run = new Run(new ScriptGenerator(new ScriptGenerator.RandomChoices(new Random(seed))),
                    "seed " + seed);
            ends.merge(run.check(), 1, Integer::sum);
            known.merge(run.generator.known().type() + " " + run.generator.known().code(), 1, Integer::sum);
            forms.addAll(run.forms());
            kinds.addAll(run.verified);
            elsewhere += run.nanosElsewhere();
        }
        final long spent = THREADS.getCurrentThreadCpuTime() - before + elsewhere;

        forms.removeAll(VERIFIED);
        assertThat(forms).containsExactlyInAnyOrder(Stream.of(ScriptGenerator.Form.values())
                .filter(form -> !VERIFIED.contains(form)).toArray(ScriptGenerator.Form[]::new));
        assertThat(kinds).as("built-in functions run with the result of the JDK")
                .containsExactlyInAnyOrder(KnownBuiltin.Kind.values());
        assertThat(ends.get("success")).as("share of successes in %s", ends).isGreaterThan(PROGRAMS / 4);
        assertThat(ends).as("ends").containsOnlyKeys(Stream.concat(Stream.of("success"), CODES.stream()).toList());
        assertThat(known).as("known results").containsOnlyKeys("INT null", "INT XINI3001", "INT XINI3002", "I8 null",
                "I8 XINI3001", "I8 XINI3002", "BOOLEAN null", "BOOLEAN XINI3001", "BOOLEAN XINI3002");
        assertThat(Duration.ofNanos(spent)).isLessThan(Duration.ofSeconds(PROCESSOR_SECONDS));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("wrongBuiltins")
    @DisplayName("a built-in function that gives a wrong result turns the fixed programs red")
    void catchesWrongBuiltins(@NotNull final String name, @NotNull final UnaryOperator<String> mutation) {
        assertThatThrownBy(() -> {
            for (int seed = 0; seed < PROGRAMS; seed++) {
                new Run(new ScriptGenerator(new ScriptGenerator.RandomChoices(new Random(seed)), mutation),
                        "seed " + seed).check();
            }
        }).as(name).isInstanceOf(AssertionError.class).hasMessageContaining("known_builtin");
    }

    /**
     * Lists wrong functions: each puts a function of the same type in place of the one a body calls.
     *
     * @return name and change of the text of the body
     */
    @NotNull
    private static Stream<Arguments> wrongBuiltins() {
        return Stream.of(
                Arguments.of("sorted gives the elements in reverse",
                        (UnaryOperator<String>) text -> text.replace(".sorted()", ".reverse()")),
                Arguments.of("sum multiplies",
                        (UnaryOperator<String>) text -> text.replace(".sum()", ".product()")),
                Arguments.of("push puts the element in front",
                        (UnaryOperator<String>) text -> text.replace(".push(", ".insert(0, ")),
                Arguments.of("filter keeps nothing back",
                        (UnaryOperator<String>) text -> text.replace(".filter(", ".map(")
                                .replace("-> boolean {", "-> int {")));
    }

    /**
     * One generated program and its runs.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Run {

        /**
         * Generator of the program.
         */
        @NotNull
        private final ScriptGenerator generator;

        /**
         * Text of the program and where it comes from, for the message of a failure.
         */
        @NotNull
        private final String description;

        /**
         * The program as the source of one computed key.
         */
        @NotNull
        private final TestProgram source;

        /**
         * Processor time the script has used on other threads.
         */
        @NotNull
        private final AtomicLong elsewhere = new AtomicLong();

        /**
         * Kinds of built-in functions whose function has run and ended as the JDK collections compute it.
         */
        @NotNull
        private final Set<KnownBuiltin.Kind> verified = EnumSet.noneOf(KnownBuiltin.Kind.class);

        /**
         * Generates, checks and compiles a program.
         *
         * @param generator unused generator
         * @param origin where its decisions come from
         */
        Run(@NotNull final ScriptGenerator generator, @NotNull final String origin) {
            this.generator = generator;
            final String items = generator.program();
            this.description = origin + "\n" + items;
            assertThat(items.length()).as(this.description).isLessThanOrEqualTo(ScriptGenerator.MAX_TEXT);
            final Program program = Program.of(items);
            assertThat(program.errors(generator.functions())).as(this.description).isEmpty();
            try {
                final String fallible = generator.fallible();
                this.source = new TestProgram()
                        .key("a", new Measured(fallible == null ? program.compile()
                                : program.compileUnhandled(fallible), this.elsewhere))
                        .key("known", program.compile("known"))
                        .key("known_builtin", program.compile("known_builtin"));
            } catch (final RuntimeException defect) {
                throw new AssertionError("not compiled: " + this.description, defect);
            }
        }

        /**
         * Returns the forms of the program.
         *
         * @return forms that occur in its text
         */
        @NotNull
        Set<ScriptGenerator.Form> forms() {
            return this.generator.forms();
        }

        /**
         * Returns the processor time that the runs have used on other threads.
         *
         * @return number of nanoseconds
         */
        long nanosElsewhere() {
            return this.elsewhere.get();
        }

        /**
         * Runs the program several times and compares the outcomes.
         *
         * @return {@code success}, or the code of the failure
         */
        @NotNull
        String check() {
            this.requireKnown();
            this.requireKnownBuiltin();
            final ScriptOutcome outcome = this.run(LIMITS, false);
            final ScriptStats stats = outcome.stats();
            assertThat(stats.steps()).as("steps of %s", this.description).isLessThanOrEqualTo(STEPS);
            assertThat(stats.allocationUnits()).as("units of %s", this.description).isLessThanOrEqualTo(UNITS);
            assertThat(stats.maxCallDepth()).as("calls of %s", this.description).isLessThanOrEqualTo(CALLS);
            // Before the second run: a script that never ends keeps this thread, but only a worker in the first run.
            if (outcome instanceof ScriptOutcome.Trapped) {
                assertThat(show(outcome)).as("%s", this.description).isIn(CODES);
                this.requireEqual(outcome, this.run(LIMITS, true));
                return show(outcome);
            }
            assertThat(outcome).as("%s", this.description)
                    .isInstanceOfAny(ScriptOutcome.Value.class, ScriptOutcome.Nothing.class);
            this.requireEqual(outcome, this.run(LIMITS, true));
            final XiniValue value = outcome instanceof final ScriptOutcome.Value result ? result.value() : null;
            this.requireShape(value, this.generator.result());

            final long steps = stats.steps();
            this.requireEqual(outcome, this.run(LIMITS.withMaxSteps(Math.max(1L, steps)), false));
            if (steps > 1L) {
                assertThat(show(this.run(LIMITS.withMaxSteps(steps - 1L), false)))
                        .as("with one of %d steps less, %s", steps, this.description).isEqualTo("XINI3011");
            }
            // The result is weighed against the same limit, and a script can return what it has not built.
            final long units = Math.max(stats.allocationUnits(), weight(value));
            this.requireEqual(outcome, this.run(LIMITS.withMaxAllocationUnits(units), false));
            if (units > 1L) {
                assertThat(show(this.run(LIMITS.withMaxAllocationUnits(units - 1L), false)))
                        .as("with one of %d units less, %s", units, this.description).isEqualTo("XINI3013");
            }
            return "success";
        }

        /**
         * Requires that the function with a known result has exactly that result.
         */
        private void requireKnown() {
            final KnownExpression known = this.generator.known();
            final ScriptOutcome outcome;
            try (InProcessExecutor executor = InProcessExecutor.callerThread(this.source)) {
                outcome = executor.execute(evaluate("known").withLimits(LIMITS)).single();
            }
            if (known.code() != null) {
                assertThat(show(outcome)).as("%s", known).isEqualTo(known.code());
                return;
            }
            assertThat(outcome).as("%s", known).isInstanceOf(ScriptOutcome.Value.class);
            final XiniValue value = ((ScriptOutcome.Value) outcome).value();
            if (known.type() == KnownExpression.Type.BOOLEAN) {
                assertThat(((XiniValue.Bool) value).value()).as("%s", known).isEqualTo(known.value() == 1L);
            } else {
                assertThat(((XiniValue.Int) value).value()).as("%s", known)
                        .isEqualTo(BigInteger.valueOf(known.value()));
            }
        }

        /**
         * Requires that the function with built-in functions has the result the JDK collections give, and notes its
         * kinds only then.
         */
        private void requireKnownBuiltin() {
            final KnownBuiltin known = this.generator.knownBuiltin();
            final ScriptOutcome outcome;
            try (InProcessExecutor executor = InProcessExecutor.callerThread(this.source)) {
                outcome = executor.execute(evaluate("known_builtin").withLimits(LIMITS)).single();
            }
            if (known.code() != null) {
                assertThat(show(outcome)).as("known_builtin %s", known).isEqualTo(known.code());
            } else {
                assertThat(outcome).as("known_builtin %s", known).isInstanceOf(ScriptOutcome.Value.class);
                assertThat(((XiniValue.Int) ((ScriptOutcome.Value) outcome).value()).value())
                        .as("known_builtin %s", known).isEqualTo(BigInteger.valueOf(known.value()));
            }
            this.verified.addAll(known.kinds());
        }

        /**
         * Runs the program once.
         *
         * @param limits limits of the run
         * @param onCaller whether it runs on the calling thread
         * @return the outcome
         */
        @NotNull
        private ScriptOutcome run(@NotNull final ScriptLimits limits, final boolean onCaller) {
            try (InProcessExecutor executor = onCaller ? InProcessExecutor.callerThread(this.source)
                    : InProcessExecutor.create(this.source)) {
                return executor.execute(evaluate("a").withLimits(limits)).single();
            } catch (final RuntimeException defect) {
                throw new AssertionError("thrown for " + this.description, defect);
            }
        }

        /**
         * Requires that two runs ended equally and counted the same.
         *
         * @param expected outcome of the first run
         * @param actual outcome of another run
         */
        private void requireEqual(@NotNull final ScriptOutcome expected, @NotNull final ScriptOutcome actual) {
            assertThat(show(actual)).as("second run of %s", this.description).isEqualTo(show(expected));
            if (expected instanceof final ScriptOutcome.Value value) {
                assertThat(((ScriptOutcome.Value) actual).value()).as("second run of %s", this.description)
                        .isEqualTo(value.value());
            } else if (expected instanceof ScriptOutcome.Trapped) {
                assertThat(failure(actual)).as("second run of %s", this.description).isEqualTo(failure(expected));
            }
            assertThat(List.of(actual.stats().steps(), actual.stats().allocationUnits(),
                    (long) actual.stats().maxCallDepth()))
                    .as("steps, units and calls of the second run of %s", this.description)
                    .isEqualTo(List.of(expected.stats().steps(), expected.stats().allocationUnits(),
                            (long) expected.stats().maxCallDepth()));
        }

        /**
         * Requires that a value has its type, with every number inside it and every length within the limit.
         *
         * @param value value, or {@code null} for an absent one
         * @param type type the program declares
         */
        private void requireShape(@Nullable final XiniValue value, @NotNull final ScriptGenerator.Type type) {
            if (value == null) {
                assertThat(type.shape()).as("absent result of %s", this.description)
                        .isEqualTo(ScriptGenerator.Shape.OPTION);
                return;
            }
            final boolean fits = switch (type.shape()) {
                case INT -> value instanceof final XiniValue.Int number && within(number.value(),
                        Integer.MIN_VALUE, Integer.MAX_VALUE);
                case I8 -> value instanceof final XiniValue.Int number && within(number.value(), -128L, 127L);
                case FLOAT -> value instanceof final XiniValue.Real number
                        && Double.compare(number.value(), (float) number.value()) == 0;
                case BOOLEAN -> value instanceof XiniValue.Bool;
                case STRING -> value instanceof final XiniValue.Text text && text.value().length() <= LENGTH;
                case DURATION -> value instanceof final XiniValue.DurationValue time && within(
                        BigInteger.valueOf(time.value().getSeconds()).multiply(BigInteger.valueOf(1_000_000_000L))
                                .add(BigInteger.valueOf(time.value().getNano())), Long.MIN_VALUE, Long.MAX_VALUE);
                case LIST -> value instanceof final XiniValue.ListValue list && list.elements().size() <= LENGTH;
                case MAP -> value instanceof final XiniValue.MapValue map && map.entries().size() <= LENGTH;
                case OPTION -> true;
                case STRUCT -> value instanceof final XiniValue.Struct struct && struct.variant().equals("Pair")
                        && struct.fields().size() == 2;
                case ENUM -> value instanceof final XiniValue.Struct variant
                        && variant.fields().size() == switch (variant.variant()) {
                            case "Empty" -> 0;
                            case "Circle" -> 1;
                            case "Box" -> 2;
                            default -> -1;
                        };
                case TUPLE -> false;
            };
            assertThat(fits).as("%s as %s from %s", value, type.text(), this.description).isTrue();
            if (type.shape() == ScriptGenerator.Shape.OPTION) {
                this.requireShape(value, type.parts().getFirst());
            } else if (value instanceof final XiniValue.ListValue list) {
                list.elements().forEach(element -> this.requireShape(element, type.parts().getFirst()));
            } else if (value instanceof final XiniValue.MapValue map) {
                map.entries().values().forEach(element -> this.requireShape(element, type.parts().getFirst()));
            } else if (value instanceof final XiniValue.Struct struct && !struct.fields().isEmpty()) {
                this.requireShape(struct.fields().getFirst(), struct.variant().equals("Box")
                        ? ScriptGenerator.Type.I8 : ScriptGenerator.Type.INT);
                if (struct.fields().size() == 2) {
                    this.requireShape(struct.fields().getLast(), ScriptGenerator.Type.STRING);
                }
            }
        }

        /**
         * Reports whether a number lies in a range.
         *
         * @param number number
         * @param low smallest number of the range
         * @param high largest number of the range
         * @return whether it lies inside
         */
        private static boolean within(@NotNull final BigInteger number, final long low, final long high) {
            return number.compareTo(BigInteger.valueOf(low)) >= 0 && number.compareTo(BigInteger.valueOf(high)) <= 0;
        }

        /**
         * Counts what a result weighs: the UTF-16 units of its strings and one for everything else.
         *
         * @param value value, or {@code null} for an absent one
         * @return its weight, at least one
         */
        private static long weight(@Nullable final XiniValue value) {
            return switch (value) {
                case final XiniValue.Text text -> Math.max(1L, text.value().length());
                case final XiniValue.ListValue list -> 1L + list.elements().stream().mapToLong(Run::weight).sum();
                case final XiniValue.MapValue map -> 1L + map.entries().entrySet().stream()
                        .mapToLong(entry -> Math.max(1L, entry.getKey().length()) + weight(entry.getValue())).sum();
                case final XiniValue.Struct struct -> 1L + struct.fields().stream().mapToLong(Run::weight).sum();
                case null, default -> 1L;
            };
        }
    }

    /**
     * Script that measures the processor time it uses outside the thread that created it.
     *
     * @param script the script
     * @param nanos receives the time
     * @param home thread that measures itself
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Measured(@NotNull CompiledScript script, @NotNull AtomicLong nanos,
                            @NotNull Thread home) implements CompiledScript {

        /**
         * Creates the script of the current thread.
         *
         * @param script the script
         * @param nanos receives the time
         */
        Measured(@NotNull final CompiledScript script, @NotNull final AtomicLong nanos) {
            this(script, nanos, Thread.currentThread());
        }

        /**
         * Runs the script.
         *
         * @param context execution context
         * @param environment environment of the run
         * @return its value
         */
        @Nullable
        @Override
        public XiniValue evaluate(@NotNull final ExecutionContext context,
                                  @NotNull final ScriptEnvironment environment) {
            if (Thread.currentThread() == this.home) {
                return this.script.evaluate(context, environment);
            }
            final long before = THREADS.getCurrentThreadCpuTime();
            try {
                return this.script.evaluate(context, environment);
            } finally {
                this.nanos.addAndGet(THREADS.getCurrentThreadCpuTime() - before);
            }
        }

        /**
         * Returns the mark of the script.
         *
         * @return whether its value is secret
         */
        @Override
        public boolean isSecret() {
            return this.script.isSecret();
        }

        /**
         * Returns the mark of the script.
         *
         * @return whether its value is volatile
         */
        @Override
        public boolean isVolatile() {
            return this.script.isVolatile();
        }
    }
}
