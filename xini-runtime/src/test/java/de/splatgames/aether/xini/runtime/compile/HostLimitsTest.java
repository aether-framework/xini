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

import de.splatgames.aether.nodes.runtime.AllocationLimitExceeded;
import de.splatgames.aether.nodes.runtime.CallDepthExceeded;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.host.HostFunction;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies what a host call charges, in which order, and which returned values the run refuses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HostLimitsTest {

    /**
     * Number of calls of the function {@link #counting()} returns.
     */
    @NotNull
    private final AtomicInteger calls = new AtomicInteger();

    @Test
    @DisplayName("a host call costs one step and the weights of its argument and result; one less refuses it")
    void chargesStepsAndUnits() {
        final Program program = Program.of("extern fn f(x: int) -> string; fn t() -> string { host::f(7) }")
                .withExterns();
        final CompiledScript script = program.compile();
        final ScriptPolicy policy = Hosts.policy(program, "f", this.counting());
        final ExecutionLimits exact = ExecutionLimits.DEFAULTS.withMaxSteps(1).withMaxAllocationUnits(5);

        final ExecutionContext context = Hosts.context(policy, exact);
        assertThat(script.evaluate(context, CompileSupport.ENVIRONMENT)).isEqualTo(XiniValue.of("abcd"));
        assertThat(context.stepsUsed()).isEqualTo(1);
        assertThat(context.allocationUnitsUsed()).isEqualTo(5);
        assertThat(context.depth()).isZero();
        assertThat(this.calls).hasValue(1);

        assertThatExceptionOfType(StepLimitExceeded.class).isThrownBy(() -> script.evaluate(
                Hosts.context(policy, exact.withMaxSteps(0)), CompileSupport.ENVIRONMENT));
        assertThat(this.calls).as("not invoked without its step").hasValue(1);

        assertThatExceptionOfType(AllocationLimitExceeded.class).isThrownBy(() -> script.evaluate(
                Hosts.context(policy, exact.withMaxAllocationUnits(4)), CompileSupport.ENVIRONMENT));
    }

    @Test
    @DisplayName("an argument the run cannot pay for stops the call before the function runs")
    void chargesArgumentsFirst() {
        final Program program = Program.of("extern fn f(x: string) -> string;"
                + " fn t() -> string { host::f(\"0123456789\") }").withExterns();

        final XiniTrap trap = assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> program.compile().evaluate(
                Hosts.context(Hosts.policy(program, "f", this.counting()),
                        ExecutionLimits.DEFAULTS.withMaxAllocationUnits(9)), CompileSupport.ENVIRONMENT)).actual();

        assertThat(trap.code()).isEqualTo(XiniRuntimeCodes.ALLOCATION_LIMIT);
        assertThat(program.at(trap.location())).isEqualTo("host::f(\"0123456789\")");
        assertThat(this.calls).hasValue(0);
    }

    @Test
    @DisplayName("a host call at the call depth limit stops before the function runs")
    void stopsAtDepth() {
        final Program program = Program.of("extern fn f(x: int) -> string; fn g() -> string { host::f(1) }"
                + " fn t() -> string { g() }").withExterns();
        final ScriptPolicy policy = Hosts.policy(program, "f", this.counting());

        final ExecutionContext passing = Hosts.context(policy, ExecutionLimits.DEFAULTS.withMaxCallDepth(2));
        assertThat(program.compile().evaluate(passing, CompileSupport.ENVIRONMENT)).isEqualTo(XiniValue.of("abcd"));
        assertThatExceptionOfType(CallDepthExceeded.class).isThrownBy(() -> program.compile().evaluate(
                Hosts.context(policy, ExecutionLimits.DEFAULTS.withMaxCallDepth(1)), CompileSupport.ENVIRONMENT));
        assertThat(this.calls).hasValue(1);
    }

    @Test
    @DisplayName("Some, Ok and Err around a returned value cost what the script pays for them")
    void chargesWrappers() {
        for (final List<Object> row : List.<List<Object>>of(List.of("int", 1L), List.of("int?", 3L),
                List.of("Result<int, string>", 3L), List.of("Result<int?, string>", 5L))) {
            final Program program = Program.of("extern fn f() -> " + row.get(0) + ";"
                    + " fn t() -> int { let _ = host::f(); 0 }").withExterns();
            final ExecutionContext context = Hosts.context(Hosts.policy(program, "f",
                    _ -> HostResult.of(XiniValue.of(1))), ExecutionLimits.DEFAULTS);

            assertThat(program.compile().evaluate(context, CompileSupport.ENVIRONMENT)).isEqualTo(XiniValue.of(0));
            assertThat(context.allocationUnitsUsed()).as(row.get(0).toString()).isEqualTo(row.get(1));
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a returned string, list or map longer than the length limit is refused with XINI3013")
    @CsvSource(delimiter = '~', textBlock = """
            string           ~ string
            list             ~ List<int>
            map              ~ Map<string, int>
            map key          ~ Map<string, int>
            nested string    ~ List<string>
            """)
    void refusesLongValues(@NotNull final String shape, @NotNull final String type) {
        final int over = CompileSupport.MAX_LENGTH + 1;
        final XiniValue value = switch (shape) {
            case "string" -> XiniValue.of("a".repeat(over));
            case "list" -> XiniValue.of(Collections.nCopies(over, XiniValue.of(1)));
            case "map" -> {
                final Map<String, XiniValue> entries = new LinkedHashMap<>();
                for (int index = 0; index < over; index++) {
                    entries.put(Integer.toString(index), XiniValue.of(1));
                }
                yield XiniValue.of(entries);
            }
            case "map key" -> XiniValue.of(Map.of("k".repeat(over), XiniValue.of(1)));
            default -> XiniValue.of(List.of(XiniValue.of("a"), XiniValue.of("a".repeat(over))));
        };
        final Program program = Program.of("extern fn f() -> " + type + "; fn t() -> int { let _ = host::f(); 0 }")
                .withExterns();

        final XiniTrap trap = Hosts.trap(program, "f", _ -> HostResult.of(value));

        assertThat(trap.code()).isEqualTo(XiniRuntimeCodes.ALLOCATION_LIMIT);
        assertThat(program.at(trap.location())).isEqualTo("host::f()");
    }

    @Test
    @DisplayName("a returned value exactly at the length limit passes")
    void acceptsValuesAtTheLimit() {
        final Program program = Program.of("extern fn f() -> string; fn t() -> int { host::f().len() }")
                .withExterns();

        assertThat(Hosts.run(program, "f", _ -> HostResult.of(XiniValue.of("a".repeat(CompileSupport.MAX_LENGTH)))))
                .isEqualTo(XiniValue.of(CompileSupport.MAX_LENGTH));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a returned number of more than 4,096 digits is refused; one of 4,096 digits passes")
    @CsvSource(delimiter = '~', textBlock = """
            bigint 4096 digits       ~ bigint  ~ true
            bigint 4097 digits       ~ bigint  ~ false
            negative bigint 4097     ~ bigint  ~ false
            decimal 4096 digits      ~ decimal ~ true
            decimal 4097 digits      ~ decimal ~ false
            decimal 1E+4096          ~ decimal ~ false
            decimal 1E+4095          ~ decimal ~ true
            decimal scale 4096       ~ decimal ~ false
            decimal scale 4095       ~ decimal ~ true
            """)
    void boundsDigits(@NotNull final String name, @NotNull final String type, final boolean accepted) {
        final BigInteger nines = BigInteger.TEN.pow(4096).subtract(BigInteger.ONE);
        final XiniValue value = switch (name) {
            case "bigint 4096 digits" -> bigint(nines);
            case "bigint 4097 digits" -> bigint(nines.add(BigInteger.ONE));
            case "negative bigint 4097" -> bigint(nines.add(BigInteger.ONE).negate());
            case "decimal 4096 digits" -> XiniValue.of(new BigDecimal(nines, 2));
            case "decimal 4097 digits" -> XiniValue.of(new BigDecimal(nines.add(BigInteger.ONE), 2));
            case "decimal 1E+4096" -> XiniValue.of(new BigDecimal(BigInteger.ONE, -4096));
            case "decimal 1E+4095" -> XiniValue.of(new BigDecimal(BigInteger.ONE, -4095));
            case "decimal scale 4096" -> XiniValue.of(new BigDecimal(BigInteger.ONE, 4096));
            default -> XiniValue.of(new BigDecimal(BigInteger.ONE, 4095));
        };
        final Program program = Program.of("extern fn f() -> " + type + "; fn t() -> int { let _ = host::f(); 1 }")
                .withExterns();
        final HostFunction function = _ -> HostResult.of(value);

        if (accepted) {
            assertThat(Hosts.run(program, "f", function)).isEqualTo(XiniValue.of(1));
        } else {
            assertThat(Hosts.trap(program, "f", function).trapMessage().toPlainString())
                    .isEqualTo("host function `host::f` failed: returned a number of more than 4,096 digits");
        }
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    @DisplayName("a returned number of a million digits is refused without building its text")
    void refusesHugeNumbersQuickly() {
        final BigInteger huge = BigInteger.ONE.shiftLeft(3_400_000);
        for (final XiniValue value : List.of(bigint(huge), XiniValue.of(new BigDecimal(huge, 7)),
                XiniValue.of(new BigDecimal(BigInteger.ONE, Integer.MIN_VALUE + 1)),
                XiniValue.of(new BigDecimal(BigInteger.ONE, Integer.MAX_VALUE)))) {
            final String type = value.type().name();
            final Program program = Program.of("extern fn f() -> " + type + "; fn t() -> int { let _ = host::f(); 1 }")
                    .withExterns();

            assertThat(Hosts.trap(program, "f", _ -> HostResult.of(value)).trapMessage().toPlainString())
                    .endsWith("returned a number of more than 4,096 digits");
        }
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    @DisplayName("a returned value that shares its parts 60 levels deep is refused quickly")
    void refusesSharedValuesQuickly() {
        XiniValue value = XiniValue.of(1);
        final StringBuilder type = new StringBuilder("int");
        for (int level = 0; level < 60; level++) {
            value = XiniValue.of(List.of(value, value));
            type.insert(0, "List<").append('>');
        }
        final XiniValue shared = value;
        final List<String> seen = new ArrayList<>();
        final Program program = Program.of("extern fn f() -> " + type + "; fn t() -> int { let _ = host::f(); 1 }")
                .withExterns();

        assertThatExceptionOfType(AllocationLimitExceeded.class).isThrownBy(() -> Hosts.run(program, "f", _ -> {
            seen.add("called");
            return HostResult.of(shared);
        }));
        assertThat(seen).hasSize(1);
    }

    /**
     * Creates a {@code bigint} value.
     *
     * @param value the number
     * @return the model value
     */
    @NotNull
    private static XiniValue bigint(@NotNull final BigInteger value) {
        return new XiniValue.Int(value, XiniType.BIGINT, false, null);
    }

    /**
     * Returns a function that returns {@code "abcd"} and counts its calls.
     *
     * @return the function
     */
    @NotNull
    private HostFunction counting() {
        return _ -> {
            this.calls.incrementAndGet();
            return HostResult.of(XiniValue.of("abcd"));
        };
    }
}
