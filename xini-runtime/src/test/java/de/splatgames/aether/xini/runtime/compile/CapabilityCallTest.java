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

import de.splatgames.aether.nodes.runtime.CallDepthExceeded;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.nodes.runtime.capability.GuestRandom;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies the compiled calls of the clock, the random source and the environment.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CapabilityCallTest {

    /**
     * Declarations of the three capabilities, with the variables {@code A} and {@code B}.
     */
    @NotNull
    private static final String EXTERNS = "extern clock; extern random; extern env(\"A\"); extern env(\"B\");";

    /**
     * Text of a failure of the clock; it must never show.
     */
    @NotNull
    private static final String MARKER = "marker-clock-17";

    /**
     * Instant of the fixed clock.
     */
    @NotNull
    private static final Instant NOW = Instant.parse("2026-12-16T10:15:30Z");

    @Test
    @DisplayName("clock::now gives the instant at the offset UTC, whatever the zone of the clock")
    void readsTheClock() {
        final ScriptPolicy policy = ScriptPolicy.allow().clock(Clock.fixed(NOW, ZoneId.of("Europe/Berlin"))).build();

        assertThat(run("fn t() -> offsetdatetime { clock::now() }", policy))
                .isEqualTo(XiniValue.of(OffsetDateTime.of(2026, 12, 16, 10, 15, 30, 0, ZoneOffset.UTC)));
        assertThat(run("fn t() -> long { clock::unix_millis() }", policy)).isEqualTo(XiniValue.of(1_797_416_130_000L));
    }

    @ParameterizedTest(name = "{0} at {1}")
    @DisplayName("an instant without a value of the result type is XINI3018 named after the function")
    @CsvSource(textBlock = """
            now,         +1000000000-12-31T23:59:59.999999999Z
            unix_millis, +1000000000-12-31T23:59:59.999999999Z
            now,         +10000-01-01T00:00:00Z
            """)
    void refusesInstantsOutOfRange(@NotNull final String function, @NotNull final String instant) {
        final ScriptPolicy policy = ScriptPolicy.allow().clock(Clock.fixed(Instant.parse(instant), ZoneOffset.UTC))
                .build();
        final String type = "now".equals(function) ? "offsetdatetime" : "long";

        final XiniTrap trap = trap("fn t() -> " + type + " { clock::" + function + "() }", policy);

        assertThat(trap.code()).isEqualTo(XiniRuntimeCodes.HOST_FUNCTION_FAILED);
        assertThat(trap.trapMessage().toPlainString()).startsWith("host function `clock::" + function
                + "` failed: it threw java.");
    }

    @Test
    @DisplayName("a clock that throws is XINI3018 without its text, and keeps the exception as the cause")
    void reportsAFailingClock() {
        final IllegalStateException failure = new IllegalStateException(MARKER);
        final ScriptPolicy policy = ScriptPolicy.allow().clock(new Clock() {
            @NotNull
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @NotNull
            @Override
            public Clock withZone(@NotNull final ZoneId zone) {
                return this;
            }

            @NotNull
            @Override
            public Instant instant() {
                throw failure;
            }
        }).build();

        final XiniTrap trap = trap("fn t() -> long { clock::unix_millis() }", policy);

        assertThat(trap.code()).isEqualTo(XiniRuntimeCodes.HOST_FUNCTION_FAILED);
        assertThat(trap.trapMessage().toPlainString())
                .isEqualTo("host function `clock::unix_millis` failed: it threw java.lang.IllegalStateException");
        assertThat(trap.getCause()).isSameAs(failure);
        assertThat(List.of(trap.getMessage(), trap.toString(), trap.guestStack().toString()))
                .noneMatch(text -> text.contains(MARKER));
    }

    @Test
    @DisplayName("random draws equal those of the seeded stream of the framework")
    void drawsFromTheSeed() {
        final ScriptPolicy policy = ScriptPolicy.allow().random(42L).build();
        final GuestRandom direct = GuestRandom.seeded(42L);
        final long first = direct.nextLong();
        final long second = direct.nextLong();
        final GuestRandom bounded = GuestRandom.seeded(42L);
        final int below = bounded.nextInt(10);
        final int wide = bounded.nextInt(1_000_000);
        final double fraction = GuestRandom.seeded(42L).nextDouble();

        assertThat(first).isEqualTo(-4_767_286_540_954_276_203L);
        assertThat(run("fn t() -> List<long> { [random::next_long(), random::next_long()] }", policy))
                .isEqualTo(XiniValue.of(List.of(XiniValue.of(first), XiniValue.of(second))));
        assertThat(run("fn t() -> List<int> { [random::next_int(10), random::next_int(1000000)] }", policy))
                .isEqualTo(XiniValue.of(List.of(XiniValue.of(below), XiniValue.of(wide))));
        assertThat(run("fn t() -> double { random::next_double() }", policy)).isEqualTo(XiniValue.of(fraction));
    }

    @ParameterizedTest(name = "bound {0}")
    @DisplayName("random::next_int with a bound that is not positive is XINI3009 with a fixed text")
    @ValueSource(ints = {0, -3})
    void refusesBounds(final int bound) {
        final XiniTrap trap = trap("fn t() -> int { let b = " + bound + "; random::next_int(b) }",
                ScriptPolicy.allow().random(1L).build());

        assertThat(trap.code()).isEqualTo(XiniRuntimeCodes.EXPLICIT_FAILURE);
        assertThat(trap.trapMessage().toPlainString())
                .isEqualTo("random::next_int needs a positive bound, not " + bound);
    }

    @Test
    @DisplayName("env::get gives Some with the text of a granted variable and None for a missing one")
    void readsVariables() {
        final ScriptPolicy policy = ScriptPolicy.allow().environment(Map.of("A", "alpha")).build();

        assertThat(run("fn t() -> string { env::get(\"A\") ?? \"none\" }", policy)).isEqualTo(XiniValue.of("alpha"));
        assertThat(run("fn t() -> string { env::get(\"B\") ?? \"none\" }", policy)).isEqualTo(XiniValue.of("none"));
    }

    @Test
    @DisplayName("a variable longer than the length limit is XINI3013")
    void refusesLongVariables() {
        final ScriptPolicy policy = ScriptPolicy.allow()
                .environment(Map.of("A", "x".repeat(CompileSupport.MAX_LENGTH + 1))).build();

        final XiniTrap trap = trap("fn t() -> string { env::get(\"A\") ?? \"none\" }", policy);

        assertThat(trap.code()).isEqualTo(XiniRuntimeCodes.ALLOCATION_LIMIT);
    }

    @Test
    @DisplayName("a capability call costs a step, a call level and the weight of its value, like a host call")
    void chargesLikeAHostCall() {
        final ScriptPolicy policy = ScriptPolicy.allow().clock(Clock.fixed(NOW, ZoneOffset.UTC))
                .environment(Map.of("A", "alpha")).build();
        final CompiledScript millis = compile("fn t() -> long { clock::unix_millis() }");
        final ExecutionLimits exact = ExecutionLimits.DEFAULTS.withMaxSteps(1).withMaxAllocationUnits(1);

        final ExecutionContext context = Hosts.context(policy, exact);
        assertThat(millis.evaluate(context, CompileSupport.ENVIRONMENT)).isEqualTo(XiniValue.of(1_797_416_130_000L));
        assertThat(context.stepsUsed()).isEqualTo(1);
        assertThat(context.allocationUnitsUsed()).isEqualTo(1);
        assertThat(context.depth()).isZero();
        assertThatExceptionOfType(StepLimitExceeded.class).isThrownBy(() -> millis.evaluate(
                Hosts.context(policy, exact.withMaxSteps(0)), CompileSupport.ENVIRONMENT));

        final ExecutionContext some = Hosts.context(policy, ExecutionLimits.DEFAULTS);
        assertThat(compile("fn t() -> string? { env::get(\"A\") }").evaluate(some, CompileSupport.ENVIRONMENT))
                .isEqualTo(XiniValue.of("alpha"));
        assertThat(some.stepsUsed()).isEqualTo(1);
        assertThat(some.allocationUnitsUsed()).as("five units of text and two of Some").isEqualTo(7);

        final CompiledScript nested = compile("fn g() -> long { clock::unix_millis() } fn t() -> long { g() }");
        assertThat(nested.evaluate(Hosts.context(policy, ExecutionLimits.DEFAULTS.withMaxCallDepth(2)),
                CompileSupport.ENVIRONMENT)).isEqualTo(XiniValue.of(1_797_416_130_000L));
        assertThatExceptionOfType(CallDepthExceeded.class).isThrownBy(() -> nested.evaluate(
                Hosts.context(policy, ExecutionLimits.DEFAULTS.withMaxCallDepth(1)), CompileSupport.ENVIRONMENT));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a run that does not hold the capability fails with IllegalStateException, never with a value")
    @CsvSource(delimiter = '~', textBlock = """
            clock::now         ~ fn t() -> offsetdatetime { clock::now() }
            clock::unix_millis ~ fn t() -> long { clock::unix_millis() }
            random::next_long  ~ fn t() -> long { random::next_long() }
            random::next_int   ~ fn t() -> int { random::next_int(3) }
            env::get           ~ fn t() -> string? { env::get("A") }
            """)
    void refusesMissingCapabilities(@NotNull final String function, @NotNull final String items) {
        final CompiledScript script = compile(items);

        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> script.evaluate(
                Hosts.context(ScriptPolicy.allow().build(), ExecutionLimits.DEFAULTS), CompileSupport.ENVIRONMENT))
                .withMessageContaining(function);
    }

    @Test
    @DisplayName("a capability call with an argument that leaves does not read the capability")
    void leavesBeforeTheCall() {
        assertThat(run("fn t() -> int { random::next_int(return 5) }", ScriptPolicy.allow().build()))
                .isEqualTo(XiniValue.of(5));
    }

    /**
     * Compiles the function {@code t} of a block that declares the capabilities.
     *
     * @param items items after the declarations
     * @return the compiled script
     */
    @NotNull
    private static CompiledScript compile(@NotNull final String items) {
        return Program.of(EXTERNS + " " + items).compile();
    }

    /**
     * Runs the function {@code t} with the grants of a policy.
     *
     * @param items items after the declarations
     * @param policy grants of the run
     * @return the result
     */
    @Nullable
    private static XiniValue run(@NotNull final String items, @NotNull final ScriptPolicy policy) {
        return compile(items).evaluate(Hosts.context(policy, ExecutionLimits.DEFAULTS), CompileSupport.ENVIRONMENT);
    }

    /**
     * Runs the function {@code t} that ends with a trap.
     *
     * @param items items after the declarations
     * @param policy grants of the run
     * @return the trap
     */
    @NotNull
    private static XiniTrap trap(@NotNull final String items, @NotNull final ScriptPolicy policy) {
        return assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> run(items, policy)).actual();
    }
}
