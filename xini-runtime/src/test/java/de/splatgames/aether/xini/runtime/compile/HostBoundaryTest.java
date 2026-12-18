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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.ScriptText;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.host.HostFunction;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies what may cross the boundary of a host call: the registration has to be the declared signature, a quantity
 * crosses inside a struct or an enum, and a value of the wrong shape is refused with a reason that names what differs
 * and shows nothing the host wrote.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HostBoundaryTest {

    /**
     * Text the host puts into its values; it must never show.
     */
    @NotNull
    private static final String MARKER = "markerSeven";

    /**
     * Declarations of every program.
     */
    @NotNull
    private static final String ITEMS = "struct Point { x: int, label: string } enum Color { Red, Mixed(int) }"
            + " struct Box { t: Ticks } enum Pack { Tick(Ticks), Nil }"
            + " extern fn q(x: Ticks) -> int; extern fn a(x: Box) -> int; extern fn pa(x: Pack) -> int;"
            + " extern fn rb() -> Box; extern fn rp() -> Pack; extern fn rpt() -> Point; extern fn rc() -> Color;"
            + " extern fn rl() -> List<Point>;"
            + " fn ta(b: Box) -> int { host::a(b) } fn tp(p: Pack) -> int { host::pa(p) }"
            + " fn rbOnly() -> int { let _ = host::rb(); 0 } fn rpOnly() -> int { let _ = host::rp(); 0 }"
            + " fn rptOnly() -> int { let _ = host::rpt(); 0 } fn rcOnly() -> int { let _ = host::rc(); 0 }"
            + " fn rlOnly() -> int { let _ = host::rl(); 0 } fn t() -> int { 0 }"
            + " fn rbCount() -> long { host::rb().t.count() }"
            + " fn rpCount() -> long { match host::rp() { Pack::Tick(v) => v.count(), Pack::Nil => 0 } }";

    /**
     * Number of calls of the host functions.
     */
    @NotNull
    private final AtomicInteger calls = new AtomicInteger();

    @ParameterizedTest(name = "{0}")
    @DisplayName("a registration that is not the declared signature is never invoked")
    @CsvSource(delimiter = '~', textBlock = """
            another parameter type ~ int
            another result type    ~ string
            another arity          ~ two
            """)
    void refusesOtherRegistrations(@NotNull final String name, @NotNull final String variant) {
        final Program program = Program.of("extern fn f(x: string) -> int; fn t() -> int { host::f(\"a\") }")
                .withExterns();
        final HostSignature registered = switch (variant) {
            case "int" -> HostSignature.of("f", FunctionResultType.of(XiniType.INT), XiniType.INT);
            case "string" -> HostSignature.of("f", FunctionResultType.of(XiniType.STRING), XiniType.STRING);
            default -> HostSignature.of("f", FunctionResultType.of(XiniType.INT), XiniType.STRING, XiniType.STRING);
        };
        final HostFunction function = _ -> {
            this.calls.incrementAndGet();
            return HostResult.of(XiniValue.of(1));
        };
        final ScriptPolicy policy = ScriptPolicy.allow().function(registered, function).build();

        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> program.compile().evaluate(
                Hosts.context(policy, ExecutionLimits.DEFAULTS), CompileSupport.ENVIRONMENT));
        assertThat(this.calls).hasValue(0);
    }

    @Test
    @DisplayName("the registration that equals the declared signature is invoked")
    void invokesTheDeclaredSignature() {
        final Program program = Program.of("extern fn f(x: string) -> int; fn t() -> int { host::f(\"a\") }")
                .withExterns();

        assertThat(Hosts.run(program, "f", _ -> HostResult.of(XiniValue.of(5)))).isEqualTo(XiniValue.of(5));
        assertThat(Hosts.policy(program, "f", _ -> HostResult.none()).functions().find("f").signature())
                .isEqualTo(HostSignature.of("f", FunctionResultType.of(XiniType.INT), XiniType.STRING));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a quantity inside a struct or an enum payload crosses, as argument and as result")
    @CsvSource(delimiter = '~', textBlock = """
            struct argument ~ ta
            enum argument   ~ tp
            struct result   ~ rb
            enum result     ~ rp
            """)
    void passesQuantitiesInside(@NotNull final String name, @NotNull final String function) {
        final Program program = Program.withUnits("unit Ticks { tk = 1 }", ITEMS).withExterns();
        final XiniType ticks = program.hostSignature("q").parameters().getFirst();
        final XiniValue count = XiniValue.of(XiniQuantity.of(ticks, 5));
        final XiniValue box = new XiniValue.Struct(XiniType.named("Box"), "Box", List.of(count));
        final XiniValue pack = new XiniValue.Struct(XiniType.named("Pack"), "Tick", List.of(count));
        final List<XiniValue> seen = new ArrayList<>();
        final HostFunction host = call -> {
            this.calls.incrementAndGet();
            seen.add(call.argumentCount() == 0 ? XiniValue.of(0) : call.argument(0));
            return HostResult.of(switch (function) {
                case "rb" -> box;
                case "rp" -> pack;
                default -> XiniValue.of(1);
            });
        };
        final ScriptPolicy policy = ScriptPolicy.allow()
                .function(program.hostSignature("a"), host).function(program.hostSignature("pa"), host)
                .function(program.hostSignature("rb"), host).function(program.hostSignature("rp"), host)
                .build();
        final ExecutionContext context = Hosts.context(policy, ExecutionLimits.DEFAULTS);

        final Object result = switch (function) {
            case "ta" -> call(program, "ta", context, box);
            case "tp" -> call(program, "tp", context, pack);
            case "rb" -> call(program, "rbOnly", context);
            default -> call(program, "rpOnly", context);
        };

        assertThat(this.calls).hasValue(1);
        assertThat(seen).containsExactly(switch (function) {
            case "ta" -> box;
            case "tp" -> pack;
            default -> XiniValue.of(0);
        });
        assertThat(result).isNotNull();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a quantity returned inside a struct or an enum payload arrives with its count, and one of another"
            + " type is refused")
    @CsvSource(delimiter = '~', textBlock = """
            struct result ~ rb
            enum result   ~ rp
            """)
    void returnsTheDeclaredQuantityInside(@NotNull final String name, @NotNull final String function) {
        final Program program = Program.withUnits("unit Ticks { tk = 1 }", ITEMS).withExterns();
        final XiniType ticks = program.hostSignature("q").parameters().getFirst();
        final XiniType other = XiniType.quantity("Ticks", ticks.baseType(),
                List.of(XiniUnit.of("tk", 1), XiniUnit.of("sec", 20)));
        assertThat(other).isNotEqualTo(ticks);

        assertThat(returnedCount(program, function, XiniQuantity.of(ticks, 5))).isEqualTo(5L);
        assertThat(returnedCount(program, function, XiniQuantity.of(ticks, 7))).isEqualTo(7L);
        final XiniTrap trap = assertThatExceptionOfType(XiniTrap.class).isThrownBy(
                () -> returnedCount(program, function, XiniQuantity.of(other, 5))).actual();
        assertThat(trap.trapMessage().toPlainString()).startsWith("host function `host::" + function + "` failed: ");
    }

    /**
     * Runs a function that calls the host function {@code rb} or {@code rp}, which returns one quantity in a payload.
     *
     * @param program program
     * @param function {@code rb} or {@code rp}
     * @param quantity quantity the host returns
     * @return the count the script reads from the payload
     */
    @NotNull
    private static long returnedCount(@NotNull final Program program, @NotNull final String function,
                                        @NotNull final XiniQuantity quantity) {
        final XiniValue count = XiniValue.of(quantity);
        final XiniValue value = "rb".equals(function)
                ? new XiniValue.Struct(XiniType.named("Box"), "Box", List.of(count))
                : new XiniValue.Struct(XiniType.named("Pack"), "Tick", List.of(count));
        final HostFunction host = _ -> HostResult.of(value);
        final ScriptPolicy policy = ScriptPolicy.allow().function(program.hostSignature(function), host).build();
        final CallOutcome.Value outcome = (CallOutcome.Value) call(program, function + "Count",
                Hosts.context(policy, ExecutionLimits.DEFAULTS));
        return ((XiniValue.Int) outcome.value()).value().longValue();
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a result of the wrong shape names what differs, never the type twice and never host text")
    @CsvSource(delimiter = '~', textBlock = """
            wrong variant of a struct ~ rpt ~ declared Point, returned a value of the wrong variant
            fewer fields              ~ rpt ~ declared Point, returned 1 fields where 2 are declared
            more fields               ~ rpt ~ declared Point, returned 3 fields where 2 are declared
            field of another type     ~ rpt ~ declared Point, returned a field of type string where int is declared
            unknown enum variant      ~ rc  ~ declared Color, returned a value of the wrong variant
            payload on a bare variant ~ rc  ~ declared Color, returned 1 fields where 0 are declared
            wrong payload type        ~ rc  ~ declared Color, returned a field of type string where int is declared
            bad element of a list     ~ rl  ~ declared List<Point>, returned a value of the wrong variant
            """)
    void namesWhatDiffers(@NotNull final String name, @NotNull final String function,
                          @NotNull final String reason) {
        final Program program = Program.withUnits("unit Ticks { tk = 1 }", ITEMS).withExterns();
        final XiniType point = XiniType.named("Point");
        final XiniType color = XiniType.named("Color");
        final XiniValue good = new XiniValue.Struct(point, "Point", List.of(XiniValue.of(1), XiniValue.of(MARKER)));
        final XiniValue value = switch (name) {
            case "wrong variant of a struct" -> new XiniValue.Struct(point, "Other" + MARKER,
                    List.of(XiniValue.of(1), XiniValue.of(MARKER)));
            case "fewer fields" -> new XiniValue.Struct(point, "Point", List.of(XiniValue.of(1)));
            case "more fields" -> new XiniValue.Struct(point, "Point",
                    List.of(XiniValue.of(1), XiniValue.of(MARKER), XiniValue.of(2)));
            case "field of another type" -> new XiniValue.Struct(point, "Point",
                    List.of(XiniValue.of(MARKER), XiniValue.of(MARKER)));
            case "unknown enum variant" -> new XiniValue.Struct(color, "No" + MARKER, List.of());
            case "payload on a bare variant" -> new XiniValue.Struct(color, "Red", List.of(XiniValue.of(1)));
            case "wrong payload type" -> new XiniValue.Struct(color, "Mixed", List.of(XiniValue.of(MARKER)));
            default -> XiniValue.of(List.of(good, new XiniValue.Struct(point, "Other" + MARKER,
                    List.of(XiniValue.of(1), XiniValue.of(MARKER)))));
        };
        final HostFunction host = _ -> HostResult.of(value);
        final ScriptPolicy policy = ScriptPolicy.allow()
                .function(program.hostSignature(function), host).build();

        final ExecutionContext context = Hosts.context(policy, ExecutionLimits.DEFAULTS);
        final XiniTrap trap = assertThatExceptionOfType(XiniTrap.class)
                .isThrownBy(() -> call(program, function + "Only", context)).actual();

        assertThat(trap.trapMessage().toPlainString()).isEqualTo("host function `host::" + function + "` failed: "
                + reason);
        assertThat(trap.trapMessage().toPlainString()).doesNotContain(MARKER);
    }

    @Test
    @DisplayName("a secret or a script inside a value cannot be built, so a host cannot return one, and nothing shows")
    void refusesNestedSpecials() {
        final XiniType point = XiniType.named("Point");
        final XiniValue secret = XiniValue.secret(XiniValue.of(MARKER));
        final XiniValue script = new XiniValue.Script(ScriptText.of(MARKER, "f.xini", 1, 1));

        for (final XiniValue special : List.of(secret, script)) {
            assertThatIllegalArgumentException().isThrownBy(() -> HostResult.of(special))
                    .satisfies(refused -> assertThat(refused.getMessage()).doesNotContain(MARKER));
            assertThatIllegalArgumentException().isThrownBy(() -> HostResult.error(special))
                    .satisfies(refused -> assertThat(refused.getMessage()).doesNotContain(MARKER));
            assertThatIllegalArgumentException().isThrownBy(() -> new XiniValue.Struct(point, "Point",
                            List.of(special, XiniValue.of(1))))
                    .satisfies(refused -> assertThat(refused.getMessage()).doesNotContain(MARKER));
            assertThatIllegalArgumentException().isThrownBy(() -> XiniValue.of(List.of(special)))
                    .satisfies(refused -> assertThat(refused.getMessage()).doesNotContain(MARKER));
        }
    }

    /**
     * Calls a function of the program and returns what it gives.
     *
     * @param program program
     * @param name name of the function
     * @param context context of the run
     * @param arguments arguments of the call
     * @return the outcome, unused
     */
    @NotNull
    private static Object call(@NotNull final Program program, @NotNull final String name,
                               @NotNull final ExecutionContext context, @NotNull final XiniValue... arguments) {
        final CompiledFunction function = ClosureBackend.create(program).compileFunction(program.item(name));
        return function.call(context, CompileSupport.ENVIRONMENT, List.of(arguments));
    }
}
