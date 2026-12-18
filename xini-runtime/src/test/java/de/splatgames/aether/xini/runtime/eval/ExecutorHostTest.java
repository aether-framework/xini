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

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.host.HostFunction;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static de.splatgames.aether.xini.runtime.eval.TestProgram.evaluate;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.failure;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.path;
import static de.splatgames.aether.xini.runtime.eval.TestProgram.show;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies host functions and capabilities through the executor: grants, volatility, arguments and errors of the host.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class ExecutorHostTest {

    /**
     * Declarations of every capability and of the host function {@code f}.
     */
    @NotNull
    private static final String EXTERNS = "extern clock; extern random; extern env(\"A\"); extern fn f() -> int;";

    /**
     * Number of calls of the host function.
     */
    @NotNull
    private final AtomicInteger calls = new AtomicInteger();

    @Test
    @DisplayName("a policy grants the clock, the random source, the environment and the functions to every run")
    void grantsThePolicy() {
        final TestProgram program = this.everyKind();
        final ScriptPolicy policy = ScriptPolicy.allow()
                .clock(Clock.fixed(Instant.parse("2026-12-16T10:15:30Z"), ZoneOffset.UTC)).random(7L)
                .environment(Map.of("A", "alpha")).function(signature(), this.counting()).build();

        try (InProcessExecutor executor = InProcessExecutor.create(program, policy)) {
            final ExecutionResponse response = executor.execute(evaluate("clock", "random", "env", "host"));

            assertThat(show(response.outcome(0))).isEqualTo("1797416130000");
            assertThat(response.outcome(1)).isInstanceOf(ScriptOutcome.Value.class);
            assertThat(show(response.outcome(2))).isEqualTo("alpha");
            assertThat(show(response.outcome(3))).isEqualTo("4");
        }
        assertThat(this.calls).hasValue(1);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a run without the grant a compiled call needs is XINI3026, never a value")
    @CsvSource(textBlock = """
            clock
            random
            env
            host
            """)
    void refusesMissingGrants(@NotNull final String key) {
        final TestProgram program = this.everyKind();

        try (InProcessExecutor bare = InProcessExecutor.create(program);
             InProcessExecutor empty = InProcessExecutor.create(program, ScriptPolicy.allow().build())) {
            assertThat(show(bare.execute(evaluate(key)).single())).isEqualTo("XINI3026");
            assertThat(show(empty.execute(evaluate(key)).single())).isEqualTo("XINI3026");
        }
        assertThat(this.calls).hasValue(0);
    }

    @Test
    @DisplayName("a call of a volatile function is volatile and not memoisable; one of another function is memoisable")
    void marksVolatileCalls() {
        final TestProgram program = new TestProgram()
                .function("steady", TestProgram.compiledFunction("fn t(x: int) -> int { x + 1 }"), false)
                .function("moving", TestProgram.compiledFunction("fn t(x: int) -> int { x + 1 }"), false)
                .volatileFunction("moving");

        try (InProcessExecutor executor = InProcessExecutor.create(program, ScriptPolicy.allow().build())) {
            final ScriptOutcome steady = executor.execute(call("steady", XiniValue.of(1))).single();
            final ScriptOutcome moving = executor.execute(call("moving", XiniValue.of(1))).single();

            assertThat(show(steady)).isEqualTo("2");
            assertThat(steady.isVolatile()).isFalse();
            assertThat(steady.isMemoisable()).isTrue();
            assertThat(show(moving)).isEqualTo("2");
            assertThat(moving.isVolatile()).isTrue();
            assertThat(moving.isMemoisable()).isFalse();
        }
    }

    @Test
    @DisplayName("an argument that converts without loss takes the type of its parameter")
    void adaptsArguments() {
        final TestProgram program = new TestProgram()
                .function("wide", TestProgram.compiledFunction("fn t(x: long) -> long { x * 2 }"), false)
                .function("real", TestProgram.compiledFunction("fn t(x: double) -> double { x / 2.0 }"), false)
                .function("list", TestProgram.compiledFunction("fn t(x: List<long>) -> long { x[1] }"), false);

        try (InProcessExecutor executor = InProcessExecutor.create(program)) {
            assertThat(show(executor.execute(call("wide", XiniValue.of(5))).single())).isEqualTo("10");
            assertThat(show(executor.execute(call("real", XiniValue.of(3))).single())).isEqualTo("1.5");
            assertThat(show(executor.execute(call("list",
                    XiniValue.of(List.of(XiniValue.of(4), XiniValue.of(9))))).single())).isEqualTo("9");
        }
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("an argument that does not fit its parameter is refused before any script runs")
    @CsvSource(delimiter = '~', textBlock = """
            300 to u8          ~ fn t(x: u8) -> int { 1 }
            text to int        ~ fn t(x: int) -> int { 1 }
            quantity to long   ~ fn t(x: long) -> int { 1 }
            1.5 to int         ~ fn t(x: int) -> int { 1 }
            list of text       ~ fn t(x: List<int>) -> int { 1 }
            """)
    void refusesMisfitArguments(@NotNull final String name, @NotNull final String function) {
        final XiniValue argument = switch (name) {
            case "300 to u8" -> XiniValue.of(300);
            case "text to int" -> XiniValue.of("5");
            case "quantity to long" -> XiniValue.of(XiniQuantity.of(mass(), 40));
            case "1.5 to int" -> XiniValue.of(1.5);
            default -> XiniValue.of(List.of(XiniValue.of("1")));
        };
        final TestProgram program = new TestProgram().function("f", TestProgram.compiledFunction(function), false);

        try (InProcessExecutor executor = InProcessExecutor.create(program)) {
            assertThatIllegalArgumentException().isThrownBy(() -> executor.execute(call("f", argument)))
                    .withMessageStartingWith("argument 1 of the type ")
                    .withMessageEndingWith(" of the function f");
        }
        assertThat(program.opened()).isZero();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a struct or enum argument of another variant, field count or field type is refused before any run")
    @CsvSource(delimiter = '~', textBlock = """
            another variant of a struct ~ Point
            too few fields              ~ Point
            too many fields             ~ Point
            field of another type       ~ Point
            unknown enum variant        ~ Color
            payload on a bare variant   ~ Color
            wrong payload type          ~ Color
            struct for an enum          ~ Color
            enum for a struct           ~ Point
            bad element of a list       ~ List<Point>
            """)
    void refusesMisshapenVariants(@NotNull final String name, @NotNull final String parameter) {
        final XiniType point = XiniType.named("Point");
        final XiniType color = XiniType.named("Color");
        final XiniValue good = new XiniValue.Struct(point, "Point", List.of(XiniValue.of(3), XiniValue.of("a")));
        final XiniValue argument = switch (name) {
            case "another variant of a struct" ->
                    new XiniValue.Struct(point, "Other", List.of(XiniValue.of(3), XiniValue.of("a")));
            case "too few fields" -> new XiniValue.Struct(point, "Point", List.of(XiniValue.of(3)));
            case "too many fields" -> new XiniValue.Struct(point, "Point",
                    List.of(XiniValue.of(3), XiniValue.of("a"), XiniValue.of(1)));
            case "field of another type" ->
                    new XiniValue.Struct(point, "Point", List.of(XiniValue.of("s"), XiniValue.of("a")));
            case "unknown enum variant" -> new XiniValue.Struct(color, "Nope", List.of());
            case "payload on a bare variant" -> new XiniValue.Struct(color, "Red", List.of(XiniValue.of(1)));
            case "wrong payload type" -> new XiniValue.Struct(color, "Mixed", List.of(XiniValue.of("x")));
            case "struct for an enum" -> good;
            case "enum for a struct" -> new XiniValue.Struct(point, "Red", List.of());
            default -> XiniValue.of(List.of(good, new XiniValue.Struct(point, "Point", List.of(XiniValue.of(3)))));
        };
        final String function = "struct Point { x: int, label: string } enum Color { Red, Mixed(int) }"
                + " fn t(v: " + parameter + ") -> int { 1 }";
        final TestProgram program = new TestProgram().function("f", TestProgram.compiledFunction(function), false);

        try (InProcessExecutor executor = InProcessExecutor.create(program)) {
            assertThatIllegalArgumentException().isThrownBy(() -> executor.execute(call("f", argument)));
        }
        assertThat(program.opened()).isZero();
    }

    @Test
    @DisplayName("a struct or enum argument that fits its declaration runs")
    void acceptsFittingVariants() {
        final XiniType point = XiniType.named("Point");
        final String items = "struct Point { x: int, label: string } enum Color { Red, Mixed(int) }";
        final TestProgram program = new TestProgram()
                .function("p", TestProgram.compiledFunction(items + " fn t(v: Point) -> int { v.x }"), false)
                .function("c", TestProgram.compiledFunction(items
                        + " fn t(v: Color) -> int { match v { Color::Red => 0, Color::Mixed(n) => n } }"), false);

        try (InProcessExecutor executor = InProcessExecutor.create(program)) {
            assertThat(show(executor.execute(call("p", new XiniValue.Struct(point, "Point",
                    List.of(XiniValue.of(3), XiniValue.of("a"))))).single())).isEqualTo("3");
            assertThat(show(executor.execute(call("c", new XiniValue.Struct(XiniType.named("Color"), "Mixed",
                    List.of(XiniValue.of(8))))).single())).isEqualTo("8");
        }
    }

    @Test
    @DisplayName("an optional parameter takes the value inside its type or null for None; others refuse null")
    void takesSomeAndNone() {
        final TestProgram program = new TestProgram()
                .function("f", TestProgram.compiledFunction("fn t(x: int?) -> int { x ?? 9 }"), false)
                .function("g", TestProgram.compiledFunction("fn t(x: int) -> int { x }"), false);

        try (InProcessExecutor executor = InProcessExecutor.create(program)) {
            assertThat(show(executor.execute(call("f", XiniValue.of(4))).single())).isEqualTo("4");
            assertThat(show(executor.execute(ExecutionRequest.call(path("f"),
                    java.util.Arrays.asList((XiniValue) null))).single())).isEqualTo("9");
            assertThatIllegalArgumentException().isThrownBy(() -> executor.execute(ExecutionRequest.call(path("g"),
                    java.util.Arrays.asList((XiniValue) null))));
        }
    }

    @Test
    @DisplayName("a quantity takes no bare count and no text, and its own type passes unchanged")
    void keepsQuantitiesApart() {
        final List<CheckType> quantity = List.of(CheckType.of(mass()));
        final XiniValue tons = XiniValue.of(XiniQuantity.of(mass(), 40));

        assertThatIllegalArgumentException().isThrownBy(() -> CallArguments.adapt(path("f"), quantity,
                List.of(XiniValue.of("40t")))).withMessage("argument 1 of the type string does not fit the parameter"
                + " of the type Mass of the function f");
        assertThatIllegalArgumentException().isThrownBy(() -> CallArguments.adapt(path("f"), quantity,
                List.of(XiniValue.of(40))));
        assertThatIllegalArgumentException().isThrownBy(() -> CallArguments.adapt(path("f"), List.of(CheckType.LONG),
                List.of(tons)));
        assertThat(CallArguments.adapt(path("f"), quantity, List.of(tons))).containsExactly(tons);
    }

    @Test
    @DisplayName("an assertion error of a host function is XINI3026 and not memoisable; the next key runs")
    void reportsErrorsOfTheHost() {
        final TestProgram program = new TestProgram()
                .key("broken", TestProgram.hosted("extern fn f() -> int; fn t() -> int { host::f() }", false))
                .key("good", TestProgram.compiled("fn t() -> int { 3 }"));
        final ScriptPolicy policy = ScriptPolicy.allow().function(signature(), _ -> {
            throw new AssertionError("marker-host-error");
        }).build();

        try (InProcessExecutor executor = InProcessExecutor.create(program, policy)) {
            final ExecutionResponse response = executor.execute(evaluate("broken", "good"));

            assertThat(show(response.outcome(0))).isEqualTo("XINI3026");
            assertThat(response.outcome(0).isMemoisable()).isFalse();
            assertThat(failure(response.outcome(0)).message()).doesNotContain("marker-host-error");
            assertThat(show(response.outcome(1))).isEqualTo("3");
        }
    }

    @Test
    @DisplayName("a host function out of memory reaches the caller; one out of stack is XINI3017")
    void passesVirtualMachineErrors() {
        final OutOfMemoryError prepared = new OutOfMemoryError("prepared");
        final TestProgram program = new TestProgram()
                .key("host", TestProgram.hosted("extern fn f() -> int; fn t() -> int { host::f() }", false));
        final ScriptPolicy memory = ScriptPolicy.allow().function(signature(), _ -> {
            throw prepared;
        }).build();
        final ScriptPolicy stack = ScriptPolicy.allow().function(signature(),
                _ -> HostResult.of(XiniValue.of(endless(0)))).build();

        try (InProcessExecutor executor = InProcessExecutor.create(program, memory)) {
            assertThatThrownBy(() -> executor.execute(evaluate("host"))).isSameAs(prepared);
        }
        try (InProcessExecutor executor = InProcessExecutor.create(program, stack)) {
            assertThat(show(executor.execute(evaluate("host")).single())).isEqualTo("XINI3017");
        }
    }

    /**
     * Returns a program with one key for every kind of grant.
     *
     * @return the program
     */
    @NotNull
    private TestProgram everyKind() {
        return new TestProgram()
                .key("clock", TestProgram.hosted(EXTERNS + " fn t() -> long { clock::unix_millis() }", false))
                .key("random", TestProgram.hosted(EXTERNS + " fn t() -> long { random::next_long() }", false))
                .key("env", TestProgram.hosted(EXTERNS + " fn t() -> string { env::get(\"A\") ?? \"none\" }", false))
                .key("host", TestProgram.hosted(EXTERNS + " fn t() -> int { host::f() }", false));
    }

    /**
     * Returns a host function that counts its calls and answers {@code 4}.
     *
     * @return the function
     */
    @NotNull
    private HostFunction counting() {
        return _ -> {
            this.calls.incrementAndGet();
            return HostResult.of(XiniValue.of(4));
        };
    }

    /**
     * Returns the signature of the host function {@code f} without parameters.
     *
     * @return the signature
     */
    @NotNull
    private static HostSignature signature() {
        return HostSignature.of("f", FunctionResultType.of(XiniType.INT));
    }

    /**
     * Returns a quantity type with the unit {@code t}.
     *
     * @return the type
     */
    @NotNull
    private static XiniType mass() {
        return XiniType.quantity("Mass", XiniType.LONG, List.of(XiniUnit.of("t", 1L)));
    }

    /**
     * Creates a call request with one argument.
     *
     * @param name dotted name of the function
     * @param argument the argument
     * @return the request
     */
    @NotNull
    private static ExecutionRequest call(@NotNull final String name, @NotNull final XiniValue argument) {
        return ExecutionRequest.call(path(name), List.of(argument));
    }

    /**
     * Calls itself until the stack is used up.
     *
     * @param depth number of active calls
     * @return never anything
     */
    @SuppressWarnings("InfiniteRecursion")
    private static int endless(final int depth) {
        return endless(depth + 1) + 1;
    }
}
