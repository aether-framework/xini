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
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.host.HostCall;
import de.splatgames.aether.xini.runtime.host.HostFunction;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies how a compiled {@code host::name(..)} call hands its arguments over and takes the outcome back.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HostCallTest {

    /**
     * Result type and body of {@code t} for each declared result shape of {@code host::f()}.
     */
    @NotNull
    private static final Map<String, List<String>> SHAPES = Map.of(
            "int", List.of(" -> int", "\"\\{host::f()}\""),
            "int?", List.of(" -> int?", "match host::f() { Some(v) => \"Some \\{v}\", None => \"None\" }"),
            "unit", List.of("", "host::f(); \"()\""),
            "result", List.of(" -> Result<int, string>",
                    "match host::f() { Ok(v) => \"Ok \\{v}\", Err(e) => \"Err \\{e}\" }"),
            "unitResult", List.of(" -> Result<(), string>",
                    "match host::f() { Ok(_) => \"Ok ()\", Err(e) => \"Err \\{e}\" }"),
            "optionalResult", List.of(" -> Result<int?, string>", "match host::f() { Ok(Some(v)) => \"Ok Some \\{v}\","
                    + " Ok(None) => \"Ok None\", Err(e) => \"Err \\{e}\" }"));

    @Test
    @DisplayName("a host call hands the declared name and the arguments in parameter order to the function")
    void handsArgumentsOver() {
        final List<HostCall> calls = new ArrayList<>();
        final Program program = Program.of("extern fn f(a: int, b: string, c: boolean, d: double, e: int?) -> int;"
                + " fn t() -> int { host::f(1, \"x\", true, 2.5, None) + 1 }").withExterns();

        final XiniValue result = Hosts.run(program, "f", call -> {
            calls.add(call);
            return HostResult.of(XiniValue.of(41));
        });

        assertThat(result).isEqualTo(XiniValue.of(42));
        assertThat(calls).hasSize(1);
        final HostCall call = calls.getFirst();
        assertThat(call.functionName()).isEqualTo("f");
        assertThat(call.argumentCount()).isEqualTo(5);
        assertThat(call.argument(0)).isEqualTo(XiniValue.of(1));
        assertThat(call.argument(1)).isEqualTo(XiniValue.of("x"));
        assertThat(call.argument(2)).isEqualTo(XiniValue.of(true));
        assertThat(call.argument(3)).isEqualTo(XiniValue.of(2.5));
        assertThat(call.argument(4)).isNull();
        assertThat(call.toString()).doesNotContain("x", "2.5", "true");
    }

    @Test
    @DisplayName("a host call runs once per evaluation, in the order of the script, and its arguments run first")
    void runsInOrder() {
        final List<String> seen = new ArrayList<>();
        final Program program = Program.of("extern fn f(x: int) -> int;"
                + " fn t() -> int { host::f(host::f(1)) + host::f(10) }").withExterns();

        final XiniValue result = Hosts.run(program, "f", call -> {
            seen.add(Integer.toString(call.getInt(0)));
            return HostResult.of(XiniValue.of(call.getInt(0) * 2));
        });

        assertThat(result).isEqualTo(XiniValue.of(24));
        assertThat(seen).containsExactly("1", "2", "10");
    }

    @Test
    @DisplayName("a host call in a statement, a closure and a called function runs like one in a value")
    void compilesInEveryPosition() {
        final AtomicInteger count = new AtomicInteger();
        final HostFunction counting = _ -> {
            count.incrementAndGet();
            return HostResult.none();
        };
        final Program program = Program.of("extern fn tick();"
                + " fn g() { host::tick() } fn t() -> int { host::tick(); let f = || host::tick(); f(); g(); 3 }")
                .withExterns();

        assertThat(Hosts.run(program, "tick", counting)).isEqualTo(XiniValue.of(3));
        assertThat(count).hasValue(3);
    }

    @Test
    @DisplayName("a host call with an argument that leaves never calls the function, and its other arguments run")
    void neverReachedCall() {
        final AtomicInteger count = new AtomicInteger();
        final Program program = Program.of("extern fn f(x: int, y: int) -> int;"
                + " fn t() -> int { host::f(host::f(1, 2), return 7) }").withExterns();

        assertThat(Hosts.run(program, "f", _ -> {
            count.incrementAndGet();
            return HostResult.of(XiniValue.of(0));
        })).isEqualTo(XiniValue.of(7));
        assertThat(count).hasValue(1);
    }

    @ParameterizedTest(name = "{0} / {1}")
    @DisplayName("an outcome meets the declared result type by the fit table, cell by cell")
    @CsvSource(delimiter = '~', textBlock = """
            int            ~ value ~ 5
            int            ~ none  ~ !declared int, returned no value
            int            ~ error ~ !declared int, returned an error value
            int            ~ null  ~ !returned null
            int?           ~ value ~ Some 5
            int?           ~ none  ~ None
            int?           ~ error ~ !declared int?, returned an error value
            int?           ~ null  ~ !returned null
            unit           ~ value ~ !declared (), returned a value
            unit           ~ none  ~ ()
            unit           ~ error ~ !declared (), returned an error value
            unit           ~ null  ~ !returned null
            result         ~ value ~ Ok 5
            result         ~ none  ~ !declared Result<int, string>, returned no value
            result         ~ error ~ Err bad
            result         ~ null  ~ !returned null
            unitResult     ~ value ~ !declared Result<(), string>, returned a value
            unitResult     ~ none  ~ Ok ()
            unitResult     ~ error ~ Err bad
            unitResult     ~ null  ~ !returned null
            optionalResult ~ value ~ Ok Some 5
            optionalResult ~ none  ~ Ok None
            optionalResult ~ error ~ Err bad
            optionalResult ~ null  ~ !returned null
            """)
    void fitsByTable(@NotNull final String shape, @NotNull final String outcome, @NotNull final String expected) {
        final List<String> form = SHAPES.get(shape);
        final Program program = Program.of("extern fn f()" + form.get(0) + "; fn t() -> string { "
                + form.get(1) + " }").withExterns();
        final HostFunction function = _ -> switch (outcome) {
            case "value" -> HostResult.of(XiniValue.of(5));
            case "none" -> HostResult.none();
            case "error" -> HostResult.error(XiniValue.of("bad"));
            default -> null;
        };

        assertThat(show(program, function)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} / {1}")
    @DisplayName("a returned value of another type than the declared one fails and names both types")
    @CsvSource(delimiter = '~', textBlock = """
            long           ~ int    ~ declared long, returned a value of type int
            int            ~ string ~ declared int, returned a value of type string
            int?           ~ string ~ declared int, returned a value of type string
            List<int>      ~ string ~ declared List<int>, returned a value of type string
            """)
    void refusesOtherTypes(@NotNull final String declared, @NotNull final String returned,
                           @NotNull final String reason) {
        final Program program = Program.of("extern fn f() -> " + declared + "; fn t() -> int { let _ = host::f(); 0 }")
                .withExterns();
        final XiniValue value = returned.equals("int") ? XiniValue.of(5) : XiniValue.of("marker-other");

        final XiniTrap trap = Hosts.trap(program, "f", _ -> HostResult.of(value));

        assertThat(trap.trapMessage().toPlainString()).isEqualTo("host function `host::f` failed: " + reason);
    }

    @Test
    @DisplayName("an error value of another type than the declared error type fails")
    void refusesOtherErrorTypes() {
        final Program program = Program.of("extern fn f() -> Result<int, string>;"
                + " fn t() -> int { let _ = host::f(); 0 }").withExterns();

        final XiniTrap trap = Hosts.trap(program, "f", _ -> HostResult.error(XiniValue.of(5)));

        assertThat(trap.trapMessage().toPlainString())
                .isEqualTo("host function `host::f` failed: declared string, returned a value of type int");
    }

    @ParameterizedTest(name = "{0} {1}")
    @DisplayName("every type a host function can take comes back unchanged through an identity function")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            i8               ~ -5
            i16              ~ -300
            int              ~ 7
            long             ~ 1099511627776
            u8               ~ 200
            u16              ~ 60000
            u32              ~ 4000000000
            u64              ~ parse:18446744073709551615
            bigint           ~ host
            float            ~ 1.5
            double           ~ 2.25
            decimal          ~ 1.25
            boolean          ~ true
            char             ~ 120.to<u32>().to<char>()
            string           ~ "h\\u{e9}llo"
            path             ~ host
            uri              ~ host
            duration         ~ parse:30s
            size             ~ parse:2KB
            period           ~ host
            date             ~ host
            time             ~ host
            datetime         ~ host
            offsetdatetime   ~ host
            List<int>        ~ [1, 2, 3]
            Map<string, int> ~ ["a": 1, "b": 2]
            Point            ~ Point { x: 1, label: "p" }
            Color            ~ Color::Green
            List<Point>      ~ [Point { x: 1, label: "p" }, Point { x: 2, label: "q" }]
            int?             ~ Some(4)
            int?             ~ None
            """)
    void roundTrips(@NotNull final String type, @NotNull final String value) {
        final String expression;
        if (value.equals("host")) {
            expression = "host::src()";
        } else if (value.startsWith("parse:")) {
            expression = "match \"" + value.substring("parse:".length()) + "\".parse<" + type
                    + ">() { Ok(p) => p, Err(e) => fail(e) }";
        } else {
            expression = value;
        }
        final Program program = Program.of("struct Point { x: int, label: string } enum Color { Red, Green }"
                + " extern fn src() -> " + type + "; extern fn id(x: " + type + ") -> " + type + ";"
                + " fn t() -> boolean { let v: " + type + " = " + expression + "; host::id(v) == v }").withExterns();
        final ScriptPolicy policy = ScriptPolicy.allow()
                .function(Hosts.signature(program, "src"), _ -> HostResult.of(made(type)))
                .function(Hosts.signature(program, "id"), call -> {
                    final XiniValue argument = call.argument(0);
                    return argument == null ? HostResult.none() : HostResult.of(argument);
                })
                .build();

        assertThat(program.compile().evaluate(Hosts.context(policy, ExecutionLimits.DEFAULTS),
                CompileSupport.ENVIRONMENT)).isEqualTo(XiniValue.of(true));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a host call with a parameter or result of a quantity type compiles")
    @CsvSource(delimiter = '~', textBlock = """
            Ticks       ~ int
            List<Ticks> ~ int
            int         ~ Ticks
            int         ~ Result<Ticks?, string>
            """)
    void compilesQuantities(@NotNull final String parameter, @NotNull final String result) {
        final Program program = Program.withUnits("unit Ticks { tk = 1 }", "extern fn f(x: " + parameter + ") -> "
                + result + "; fn g(v: " + parameter + ") -> int { let _ = host::f(v); 0 } fn t() -> int { let h = g;"
                + " 0 }").withExterns();

        assertThat(program.compile().evaluate(Hosts.context(Hosts.policy(program, "f", _ -> HostResult.none()),
                ExecutionLimits.DEFAULTS), CompileSupport.ENVIRONMENT)).isEqualTo(XiniValue.of(0));
        assertThat(program.requests()).contains("host::f");
    }

    @Test
    @DisplayName("a source that answers no host signature refuses the call, as before")
    void refusesWithoutSignature() {
        final Program program = Program.of("extern fn f() -> int; fn t() -> int { host::f() }");

        final UnsupportedFormException refused = assertThatExceptionOfType(UnsupportedFormException.class)
                .isThrownBy(program::compile).actual();

        assertThat(refused.form()).isEqualTo("CallHost");
        assertThat(program.at(refused.span())).isEqualTo("host::f()");
    }

    /**
     * Makes a value of a type the script has no literal for.
     *
     * @param type name of the type
     * @return a value of that type
     */
    @NotNull
    private static XiniValue made(@NotNull final String type) {
        return switch (type) {
            case "bigint" -> new XiniValue.Int(new BigInteger("123456789012345678901234567890"), XiniType.BIGINT,
                    false, null);
            case "path" -> new XiniValue.Typed(XiniType.PATH, "/etc/app.conf", null);
            case "uri" -> new XiniValue.Typed(XiniType.URI, "https://example.org/a", null);
            case "period" -> XiniValue.of(Period.ofMonths(1));
            case "date" -> XiniValue.of(LocalDate.of(2026, 12, 16));
            case "time" -> XiniValue.of(LocalTime.of(10, 15, 30));
            case "datetime" -> XiniValue.of(LocalDateTime.of(2026, 12, 16, 10, 15, 30));
            case "offsetdatetime" -> XiniValue.of(OffsetDateTime.of(2026, 12, 16, 10, 15, 30, 0,
                    ZoneOffset.ofHours(1)));
            default -> XiniValue.of(0);
        };
    }

    /**
     * Runs {@code t} and renders its string result, or the code and message of its trap.
     *
     * @param program program
     * @param function implementation of {@code f}
     * @return the rendered outcome; a failure of {@code host::f} as an exclamation mark and its reason
     */
    @NotNull
    private static String show(@NotNull final Program program, @NotNull final HostFunction function) {
        try {
            return CompileSupport.show(Hosts.run(program, "f", function));
        } catch (final XiniTrap trap) {
            assertThat(trap.code().id()).isEqualTo("XINI3018");
            return trap.trapMessage().toPlainString().replace("host function `host::f` failed: ", "!");
        }
    }
}
