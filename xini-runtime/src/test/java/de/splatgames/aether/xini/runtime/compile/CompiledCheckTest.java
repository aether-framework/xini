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
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests the compilation of a check, whose body gives a verdict: {@code true} and {@code Ok(())} pass as the boolean
 * {@code true}, {@code false} and {@code Err} trap with {@code XINI3022} at the body, and a secret check shows nothing
 * it computed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CompiledCheckTest {

    @Test
    @DisplayName("true and Ok(()) pass as the boolean true")
    void passes() {
        assertAll(
                () -> assertThat(verdict("bool", "1 < 2")).isEqualTo(XiniValue.of(true)),
                () -> assertThat(verdict("Result<(), string>", "Ok(())")).isEqualTo(XiniValue.of(true)));
    }

    @Test
    @DisplayName("false traps with XINI3022 and the message that the check is false, at the body")
    void falseTraps() {
        final CompileSupport.Checked checked = CompileSupport.check("", "bool", "2 < 1");
        final XiniTrap trap = trap(checked, false);

        assertAll(
                () -> assertThat(trap.code().id()).isEqualTo("XINI3022"),
                () -> assertThat(trap.trapMessage().toPlainString())
                        .isEqualTo("check `s.c` failed: the check is false"),
                () -> assertThat(trap.location()).isNotNull(),
                () -> assertThat(checked.at(trap.location())).isEqualTo("{\n2 < 1\n}"));
    }

    @Test
    @DisplayName("Err traps with XINI3022 and the text of the error")
    void errTraps() {
        final XiniTrap trap = trap(CompileSupport.check("", "Result<(), string>", "Err(\"four\")"), false);

        assertAll(
                () -> assertThat(trap.code().id()).isEqualTo("XINI3022"),
                () -> assertThat(trap.trapMessage().toPlainString()).isEqualTo("check `s.c` failed: four"));
    }

    @Test
    @DisplayName("any other trap leaves the check as it is")
    void otherTrapsStay() {
        final XiniTrap trap = trap(CompileSupport.check("", "bool", "let z = 0; 1 / z == 0"), false);

        assertThat(trap.code().id()).isEqualTo("XINI3002");
    }

    @Test
    @DisplayName("a secret check shows the summary of the code only: two secrets give equal traps")
    void masksSecrets() {
        final XiniTrap first = trap(CompileSupport.check("", "Result<(), string>", "Err(\"hunter2\")"), true);
        final XiniTrap second = trap(CompileSupport.check("", "Result<(), string>", "Err(\"swordfish\")"), true);
        final XiniTrap open = trap(CompileSupport.check("", "Result<(), string>", "Err(\"hunter2\")"), false);

        assertAll(
                () -> assertThat(first.code().id()).isEqualTo("XINI3022"),
                () -> assertThat(first.trapMessage().toPlainString()).isEqualTo("check failed"),
                () -> assertThat(second.getMessage()).isEqualTo(first.getMessage()),
                () -> assertThat(first.toString()).doesNotContain("hunter2"),
                () -> assertThat(second.toString()).doesNotContain("swordfish"),
                () -> assertThat(open.trapMessage().toPlainString()).as("positive control").contains("hunter2"));
    }

    @Test
    @DisplayName("a body that is neither bool nor Result<(), E> is no check")
    void refusesOtherTypes() {
        final ClosureBackend backend = ClosureBackend.create(CompileSupport.source(Map.of()));

        assertAll(
                () -> assertThatExceptionOfType(IllegalArgumentException.class)
                        .isThrownBy(() -> backend.compileCheck(CompileSupport.check("", "int", "1").body(), "s.c",
                                false))
                        .withMessage("a check cannot have the type int"),
                () -> assertThatExceptionOfType(IllegalArgumentException.class)
                        .isThrownBy(() -> backend.compileCheck(
                                CompileSupport.check("", "Result<int, string>", "Ok(1)").body(), "s.c", false))
                        .withMessageStartingWith("a check cannot have the type "));
    }

    /**
     * Compiles a check named {@code s.c} and evaluates it.
     *
     * @param type result type as written in source
     * @param body text between the braces
     * @return the verdict
     */
    @NotNull
    private static XiniValue verdict(@NotNull final String type, @NotNull final String body) {
        final CompiledScript script = compile(CompileSupport.check("", type, body), false);
        final XiniValue value = script.evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT);
        assertThat(value).isNotNull();
        return value;
    }

    /**
     * Compiles a check named {@code s.c} that must trap and evaluates it.
     *
     * @param checked the checked body
     * @param secret whether the check is secret
     * @return the trap
     */
    @NotNull
    private static XiniTrap trap(@NotNull final CompileSupport.Checked checked, final boolean secret) {
        final CompiledScript script = compile(checked, secret);
        return assertThatExceptionOfType(XiniTrap.class)
                .isThrownBy(() -> script.evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT))
                .actual();
    }

    /**
     * Compiles a check named {@code s.c}.
     *
     * @param checked the checked body
     * @param secret whether the check is secret
     * @return the compiled check
     */
    @NotNull
    private static CompiledScript compile(@NotNull final CompileSupport.Checked checked, final boolean secret) {
        return ClosureBackend.create(CompileSupport.source(Map.of())).compileCheck(checked.body(), "s.c", secret);
    }
}
