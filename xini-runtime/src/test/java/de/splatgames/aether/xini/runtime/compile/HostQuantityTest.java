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

import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.host.HostCall;
import de.splatgames.aether.xini.runtime.host.HostFunction;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.value.VariantTypes;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies that a quantity crosses the boundary of a host call as a quantity of its declared type, and that a host
 * sees the resolved types of its call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HostQuantityTest {

    /**
     * Unit declarations of every program.
     */
    @NotNull
    private static final String UNITS = """
            unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
            unit Health: int { hp = 1, heart = 2hp }
            unit Px: u16 { px = 1, tile = 16px }
            unit Big: u64 { b = 1 }
            """;

    /**
     * Declarations of the host functions and structs every program has.
     */
    @NotNull
    private static final String EXTERNS = "struct Tile { at: Px } struct Pair { t: Ticks, b: Big }"
            + " extern fn delay(t: Ticks, n: long) -> Ticks; extern fn heal(h: Health) -> Health;";

    /**
     * Text a secret body hands to the host; the trap of that body must not show it.
     */
    @NotNull
    private static final String MARKER = "markerNine";

    @Test
    @DisplayName("a host function sees the resolved type of each parameter and the declared result")
    void presentsTypes() {
        final Program program = program("fn t() -> Ticks { host::delay(30sec, 1) }");
        final List<HostCall> calls = new ArrayList<>();
        final XiniType ticks = ticks(program);

        Hosts.run(program, "delay", call -> {
            calls.add(call);
            return HostResult.of(XiniValue.of(XiniQuantity.of(ticks, 1)));
        });

        final HostCall call = calls.getFirst();
        assertThat(call.parameterType(0)).isEqualTo(ticks);
        assertThat(call.parameterType(0)).isNotEqualTo(XiniType.named("Ticks"));
        assertThat(call.parameterType(0).units()).isNotEmpty();
        assertThat(call.parameterType(1)).isEqualTo(XiniType.LONG);
        assertThat(call.resultType()).isEqualTo(FunctionResultType.of(ticks));
        assertThat(call.resultType()).isEqualTo(program.hostSignature("delay").result());
        assertThatIllegalArgumentException().isThrownBy(() -> call.parameterType(2));
        assertThatIllegalArgumentException().isThrownBy(() -> call.parameterType(-1));
    }

    @Test
    @DisplayName("a quantity argument is read as the quantity, and as its count by the integer getters")
    void readsQuantities() {
        final Program program = program("fn t() -> Ticks { host::delay(30sec, 1) }");
        final XiniType ticks = ticks(program);
        final List<Object> seen = new ArrayList<>();

        final XiniValue result = Hosts.run(program, "delay", call -> {
            seen.add(call.getQuantity(0));
            seen.add(call.getLong(0));
            seen.add(call.getInt(0));
            seen.add(call.getDouble(0));
            seen.add(call.argument(0));
            return HostResult.of(XiniValue.of(call.getQuantity(0)));
        });

        assertThat(seen).containsExactly(XiniQuantity.of(ticks, 600), 600L, 600, 600.0d,
                XiniValue.of(XiniQuantity.of(ticks, 600)));
        assertThat(result).isEqualTo(XiniValue.of(XiniQuantity.of(ticks, 600)));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("reading an argument that is no quantity as a quantity fails the call with XINI3018")
    @CsvSource(delimiter = '~', textBlock = """
            long argument ~ 1
            out of range  ~ 2
            below range   ~ -1
            """)
    void refusesOtherArguments(@NotNull final String name, final int index) {
        final Program program = program("fn t() -> Ticks { host::delay(30sec, 1) }");

        final XiniTrap trap = Hosts.trap(program, "delay", call -> HostResult.of(XiniValue.of(
                call.getQuantity(index))));

        assertThat(trap.code().id()).isEqualTo("XINI3018");
        assertThat(trap.trapMessage().toPlainString()).isEqualTo("host function `host::delay` failed: it threw"
                + " java.lang.IllegalArgumentException");
        assertThat(trap.getCause()).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a None argument of an optional quantity parameter is no quantity")
    void refusesNone() {
        final Program program = program("extern fn maybe(t: Ticks?) -> int; fn t() -> int { host::maybe(None) }");
        final List<String> failures = new ArrayList<>();

        final XiniValue result = Hosts.run(program, "maybe", call -> {
            try {
                call.getQuantity(0);
            } catch (final IllegalArgumentException refused) {
                failures.add(refused.getMessage());
            }
            return HostResult.of(XiniValue.of(1));
        });

        assertThat(result).isEqualTo(XiniValue.of(1));
        assertThat(failures).containsExactly("argument 0 is None, not a quantity");
    }

    @Test
    @DisplayName("a returned quantity of the declared type is the value of the call")
    void returnsQuantities() {
        final Program program = program("fn t() -> Ticks { host::delay(1t, 1) }");
        final XiniType ticks = ticks(program);

        assertThat(Hosts.run(program, "delay", _ -> HostResult.of(XiniValue.of(XiniQuantity.of(ticks, 5)))))
                .isEqualTo(XiniValue.of(XiniQuantity.of(ticks, 5)));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a returned value of another type than the declared quantity fails the call with XINI3018")
    @CsvSource(delimiter = '~', textBlock = """
            Health ~ declared Ticks, returned a value of type Health
            int    ~ declared Ticks, returned a value of type int
            text   ~ declared Ticks, returned a value of type string
            """)
    void refusesOtherResults(@NotNull final String returned, @NotNull final String reason) {
        final Program program = program("fn t() -> Ticks { host::delay(1t, 1) }");
        final XiniType health = program.hostSignature("heal").parameters().getFirst();
        final XiniValue value = switch (returned) {
            case "Health" -> XiniValue.of(XiniQuantity.of(health, 5));
            case "int" -> XiniValue.of(5);
            default -> XiniValue.of("5t");
        };

        final XiniTrap trap = Hosts.trap(program, "delay", _ -> HostResult.of(value));

        assertThat(trap.code().id()).isEqualTo("XINI3018");
        assertThat(trap.trapMessage().toPlainString()).isEqualTo("host function `host::delay` failed: " + reason);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a quantity inside a composite crosses as argument and as result as a quantity of its exact type")
    @CsvSource(delimiter = '~', textBlock = """
            Some       ~ Ticks?           ~ Some(30sec)
            None       ~ Ticks?           ~ None
            list       ~ List<Ticks>      ~ [1t, 1minute]
            map        ~ Map<string, Ticks> ~ ["a": 2sec]
            struct     ~ Tile             ~ Tile { at: 65535px }
            pair       ~ Pair             ~ Pair { t: 3t, b: 18446744073709551615b }
            big list   ~ List<Big>        ~ [18446744073709551615b, 0b]
            """)
    void crossesInComposites(@NotNull final String name, @NotNull final String type,
                             @NotNull final String literal) {
        final Program program = program("extern fn id(v: " + type + ") -> " + type + "; fn t() -> " + type
                + " { host::id(" + literal + ") }");
        final XiniType ticks = ticks(program);
        final XiniType px = layoutType(program, "Tile", 0);
        final XiniType big = layoutType(program, "Pair", 1);
        final List<XiniValue> arguments = new ArrayList<>();

        final XiniValue result = Hosts.run(program, "id", call -> {
            arguments.add(call.argument(0));
            final XiniValue argument = call.argument(0);
            return argument == null ? HostResult.none() : HostResult.of(argument);
        });

        final XiniValue expected = switch (name) {
            case "Some" -> XiniValue.of(XiniQuantity.of(ticks, 600));
            case "None" -> null;
            case "list" -> XiniValue.of(List.of(XiniValue.of(XiniQuantity.of(ticks, 1)),
                    XiniValue.of(XiniQuantity.of(ticks, 1_200))));
            case "map" -> XiniValue.of(Map.of("a", XiniValue.of(XiniQuantity.of(ticks, 40))));
            case "struct" -> new XiniValue.Struct(XiniType.named("Tile"), "Tile",
                    List.of(XiniValue.of(XiniQuantity.of(px, 65_535))));
            case "pair" -> new XiniValue.Struct(XiniType.named("Pair"), "Pair",
                    List.of(XiniValue.of(XiniQuantity.of(ticks, 3)), XiniValue.of(XiniQuantity.of(big,
                            BigInteger.TWO.pow(64).subtract(BigInteger.ONE)))));
            default -> XiniValue.of(List.of(XiniValue.of(XiniQuantity.of(big,
                    BigInteger.TWO.pow(64).subtract(BigInteger.ONE))), XiniValue.of(XiniQuantity.of(big, 0))));
        };
        assertThat(arguments).hasSize(1);
        assertThat(arguments.getFirst()).isEqualTo(expected);
        assertThat(result).isEqualTo(expected);
    }

    @Test
    @DisplayName("a quantity crosses inside an Ok of a declared Result")
    void crossesInResults() {
        final Program program = program("extern fn r() -> Result<Ticks, string>;"
                + " fn t() -> Ticks { match host::r() { Ok(v) => v, Err(_) => 0t } }");
        final XiniType ticks = ticks(program);

        assertThat(Hosts.run(program, "r", _ -> HostResult.of(XiniValue.of(XiniQuantity.of(ticks, 7)))))
                .isEqualTo(XiniValue.of(XiniQuantity.of(ticks, 7)));
    }

    @Test
    @DisplayName("a secret body hands the host its quantity unmasked, and its failure of the call is masked")
    void keepsSecretsForTheHost() {
        final Program program = program("fn t() -> Ticks { let v = \"" + MARKER + "\"; host::delay(30sec, 1) }");
        final XiniType ticks = ticks(program);
        final CompiledScript open = ClosureBackend.create(program).compileBody(program.body("t"), "s", false, false);
        final CompiledScript secret = ClosureBackend.create(program).compileBody(program.body("t"), "s", true, false);
        final List<XiniQuantity> seen = new ArrayList<>();
        final HostFunction reading = call -> {
            seen.add(call.getQuantity(0));
            return HostResult.of(XiniValue.of(call.getQuantity(0)));
        };
        final HostFunction failing = call -> HostResult.of(XiniValue.of(call.getQuantity(1)));

        final XiniValue value = secret.evaluate(Hosts.context(Hosts.policy(program, "delay", reading),
                ExecutionLimits.DEFAULTS), CompileSupport.ENVIRONMENT);
        final XiniTrap shown = assertThatExceptionOfType(XiniTrap.class)
                .isThrownBy(() -> open.evaluate(Hosts.context(Hosts.policy(program, "delay", failing),
                        ExecutionLimits.DEFAULTS), CompileSupport.ENVIRONMENT)).actual();
        final XiniTrap hidden = assertThatExceptionOfType(XiniTrap.class)
                .isThrownBy(() -> secret.evaluate(Hosts.context(Hosts.policy(program, "delay", failing),
                        ExecutionLimits.DEFAULTS), CompileSupport.ENVIRONMENT)).actual();

        assertThat(seen).containsExactly(XiniQuantity.of(ticks, 600));
        assertThat(value).isEqualTo(XiniValue.of(XiniQuantity.of(ticks, 600)));
        assertThat(shown.trapMessage().toPlainString()).contains("host::delay");
        assertThat(hidden.code().id()).isEqualTo("XINI3018");
        assertThat(hidden.trapMessage().toPlainString()).isEqualTo(hidden.code().summary());
        assertThat(hidden.trapMessage().toPlainString()).doesNotContain(MARKER, "delay", "600");
        assertThat(hidden.location()).isEqualTo(shown.location());
    }

    /**
     * Loads a program with the units and the externs, and requires that it has no error.
     *
     * @param items further items of the script block, with the function {@code t}
     * @return the program, whose host calls compile
     */
    @NotNull
    private static Program program(@NotNull final String items) {
        final Program program = Program.withUnits(UNITS, EXTERNS + " " + items).withExterns();
        assertThat(program.errors(List.of("t"))).isEmpty();
        return program;
    }

    /**
     * Returns the key type of {@code Ticks}, as the checker resolves it.
     *
     * @param program program with the extern {@code delay}
     * @return the structural type of {@code Ticks}
     */
    @NotNull
    private static XiniType ticks(@NotNull final Program program) {
        final XiniType type = program.declaredSignature("delay").parameterTypes().getFirst().toKeyType();
        assertThat(type).isNotNull();
        return type;
    }

    /**
     * Returns the key type of one field of a struct.
     *
     * @param program program that declares the struct
     * @param struct name of the struct
     * @param field position of the field
     * @return the field type
     */
    @NotNull
    private static XiniType layoutType(@NotNull final Program program, @NotNull final String struct,
                                       final int field) {
        final VariantTypes.Layout layout = program.variants().layout(XiniType.named(struct), struct);
        assertThat(layout).isNotNull();
        return layout.fieldTypes().get(field);
    }
}
