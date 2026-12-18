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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.GuestFrame;
import de.splatgames.aether.nodes.runtime.GuestStackTrace;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.diagnostic.XiniRuntimeCodes;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.host.HostCall;
import de.splatgames.aether.xini.runtime.host.HostFunction;
import de.splatgames.aether.xini.runtime.host.HostResult;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies that a failing host function ends the script with {@code XINI3018} and shows nothing the host wrote.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HostFailureTest {

    /**
     * Text the host functions put into their exceptions and values; it must never show.
     */
    @NotNull
    private static final String MARKER = "marker-7f3a";

    /**
     * Items of every program: a host function called from a script function.
     */
    @NotNull
    private static final String ITEMS = "extern fn boom(x: string) -> int; fn ask(s: string) -> int { host::boom(s) }";

    @Test
    @DisplayName("a host function that throws fails with the class of the exception and never its message")
    void filtersThrownExceptions() {
        final IllegalStateException thrown = new IllegalStateException(MARKER);
        final Program program = Program.of(ITEMS + " fn t() -> int { ask(\"" + MARKER + "\") + 1 }").withExterns();

        final XiniTrap trap = Hosts.trap(program, "boom", _ -> {
            throw thrown;
        });

        assertThat(trap.code()).isEqualTo(XiniRuntimeCodes.HOST_FUNCTION_FAILED);
        assertThat(trap.trapMessage().toPlainString())
                .isEqualTo("host function `host::boom` failed: it threw java.lang.IllegalStateException");
        assertThat(program.at(trap.location())).isEqualTo("host::boom(s)");
        assertThat(trap.guestStack().frames().stream().map(GuestFrame::functionName))
                .containsExactly("host::boom", "ask", "<main>");
        assertThat(trap.getCause()).isSameAs(thrown);
        assertThat(List.of(trap.getMessage(), trap.toString(), trap.trapMessage().toPlainString(),
                trap.guestStack().toString())).noneMatch(text -> text.contains(MARKER));
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("any exception of a host function is the same failure, also a trap or an abort it made itself")
    @CsvSource(delimiter = '~', textBlock = """
            npe   ~ java.lang.NullPointerException
            trap  ~ de.splatgames.aether.xini.runtime.diagnostic.XiniTrap
            iae   ~ java.lang.IllegalArgumentException
            sneak ~ java.io.IOException
            """)
    void filtersEveryException(@NotNull final String kind, @NotNull final String type) {
        final Program program = Program.of(ITEMS + " fn t() -> int { ask(\"a\") }").withExterns();
        final HostFunction function = _ -> {
            switch (kind) {
                case "npe" -> throw new NullPointerException(MARKER);
                case "trap" -> throw new XiniTrap(XiniRuntimeCodes.EXPLICIT_FAILURE,
                        XiniRuntimeCodes.EXPLICIT_FAILURE.message(Arg.text("message", MARKER)),
                        GuestStackTrace.empty());
                case "iae" -> throw new IllegalArgumentException(MARKER);
                default -> throw sneaky(new IOException(MARKER));
            }
        };

        final XiniTrap trap = Hosts.trap(program, "boom", function);

        assertThat(trap.code()).isEqualTo(XiniRuntimeCodes.HOST_FUNCTION_FAILED);
        assertThat(trap.trapMessage().toPlainString()).isEqualTo("host function `host::boom` failed: it threw " + type);
        assertThat(trap.getCause()).isNotNull();
    }

    @Test
    @DisplayName("a returned value that does not fit never shows, whatever it holds")
    void filtersWrongValues() {
        final Program program = Program.of(ITEMS + " fn t() -> int { ask(\"a\") }").withExterns();

        final XiniTrap trap = Hosts.trap(program, "boom", _ -> HostResult.of(XiniValue.of(MARKER)));

        assertThat(trap.trapMessage().toPlainString())
                .isEqualTo("host function `host::boom` failed: declared int, returned a value of type string");
        assertThat(trap.getCause()).isNull();
    }

    @Test
    @DisplayName("in a secret body the failure shows the summary only and carries no cause, only its class name")
    void hidesInSecretBodies() {
        final Program program = Program.of(ITEMS + " fn t() -> int { ask(\"a\") }").withExterns();
        final CompiledScript open = ClosureBackend.create(program).compileBody(program.body("t"), "s", false, false);
        final CompiledScript secret = ClosureBackend.create(program).compileBody(program.body("t"), "s", true, false);
        final HostFunction failing = _ -> {
            throw new IllegalStateException(MARKER);
        };

        final XiniTrap shown = assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> open.evaluate(
                Hosts.context(Hosts.policy(program, "boom", failing), ExecutionLimits.DEFAULTS),
                CompileSupport.ENVIRONMENT)).actual();
        final XiniTrap hidden = assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> secret.evaluate(
                Hosts.context(Hosts.policy(program, "boom", failing), ExecutionLimits.DEFAULTS),
                CompileSupport.ENVIRONMENT)).actual();

        assertThat(shown.trapMessage().toPlainString()).contains("java.lang.IllegalStateException");
        assertThat(hidden.trapMessage().toPlainString()).isEqualTo("host function failed");
        assertThat(hidden.location()).isEqualTo(shown.location());
        assertThat(hidden.guestStack()).isEqualTo(shown.guestStack());
        assertThat(hidden.getCause()).isNull();
        assertThat(hidden.hostCauseType()).isEqualTo("java.lang.IllegalStateException");
        assertThat(shown.getCause()).isInstanceOf(IllegalStateException.class);
        final java.io.StringWriter printed = new java.io.StringWriter();
        hidden.printStackTrace(new java.io.PrintWriter(printed));
        assertThat(printed.toString()).doesNotContain(MARKER).doesNotContain("IllegalStateException");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a getter of the call that does not fit the argument fails inside the host, so the call fails")
    @CsvSource(delimiter = '~', textBlock = """
            int of a string     ~ string ~ "x"           ~ int
            int out of range    ~ long   ~ 1099511627776 ~ int
            index out of range  ~ int    ~ 1             ~ index
            boolean of an int   ~ int    ~ 1             ~ boolean
            None                ~ int?   ~ None          ~ long
            """)
    void failsOnGetters(@NotNull final String name, @NotNull final String type, @NotNull final String argument,
                        @NotNull final String getter) {
        final Program program = Program.of("extern fn g(x: " + type + ") -> int; fn t() -> int { host::g("
                + argument + ") }").withExterns();
        final HostFunction function = call -> HostResult.of(XiniValue.of(switch (getter) {
            case "int" -> call.getInt(0);
            case "index" -> call.getInt(1);
            case "boolean" -> call.getBoolean(0) ? 1 : 0;
            default -> (int) call.getLong(0);
        }));

        final XiniTrap trap = Hosts.trap(program, "g", function);

        assertThat(trap.trapMessage().toPlainString())
                .isEqualTo("host function `host::g` failed: it threw java.lang.IllegalArgumentException");
    }

    @Test
    @DisplayName("the getters of a call convert by the conversion table")
    void convertsInGetters() {
        final Program program = Program.of("extern fn g(a: u8, b: long, c: float, d: string, e: boolean) -> string;"
                + " fn t() -> string { host::g(200, 5, 1.5, \"s\", true) }").withExterns();
        final HostFunction function = (final HostCall call) -> HostResult.of(XiniValue.of(call.getInt(0) + "/"
                + call.getLong(1) + "/" + call.getDouble(2) + "/" + call.getString(3) + "/" + call.getBoolean(4)
                + "/" + call.getString(0) + "/" + call.getDouble(1)));

        assertThat(Hosts.run(program, "g", function)).isEqualTo(XiniValue.of("200/5/1.5/s/true/200/5.0"));
    }

    @Test
    @DisplayName("a run that does not hold the function is a defect of the wiring, never a value or a trap")
    void refusesMissingBindings() {
        final Program program = Program.of(ITEMS + " fn t() -> int { ask(\"a\") }").withExterns();
        final CompiledScript script = program.compile();

        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> script.evaluate(
                ExecutionContext.create(), CompileSupport.ENVIRONMENT));
        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> script.evaluate(
                Hosts.context(Hosts.policy("other", 1, _ -> HostResult.none()), ExecutionLimits.DEFAULTS),
                CompileSupport.ENVIRONMENT));
        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> script.evaluate(
                Hosts.context(Hosts.policy("boom", 2, _ -> HostResult.none()), ExecutionLimits.DEFAULTS),
                CompileSupport.ENVIRONMENT));
    }

    /**
     * Throws a checked exception through code that does not declare it.
     *
     * @param exception exception to throw
     * @param <E> type the compiler sees
     * @return never
     * @throws E always
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <E extends Exception> RuntimeException sneaky(@NotNull final Exception exception) throws E {
        throw (E) exception;
    }
}
