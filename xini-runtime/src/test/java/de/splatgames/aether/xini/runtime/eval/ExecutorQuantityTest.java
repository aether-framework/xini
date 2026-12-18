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

import de.splatgames.aether.nodes.runtime.Evaluator;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.compile.ClosureBackend;
import de.splatgames.aether.xini.runtime.compile.Program;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigInteger;
import java.time.Duration;
import java.util.List;

import static de.splatgames.aether.xini.runtime.eval.TestProgram.path;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies that a quantity leaves a called function as a quantity of its declared type, and that a call from Java
 * passes a quantity parameter only an equal quantity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecutorQuantityTest {

    /**
     * Unit declarations of every program.
     */
    @NotNull
    private static final String UNITS = """
            unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
            unit Health: int { hp = 1, heart = 2hp }
            """;

    /**
     * Functions of every program.
     */
    @NotNull
    private static final String ITEMS = "fn t() -> Ticks { 30sec } fn f(t: Ticks) -> Ticks { t }"
            + " fn n(v: long) -> long { v } fn h(v: Health) -> Health { v }";

    /**
     * Evaluator of the tests.
     */
    @NotNull
    private final Evaluator evaluator = Evaluator.builder().maxThreads(1).unresponsiveGrace(Duration.ofSeconds(30))
            .build();

    /**
     * Program of the tests, without errors.
     */
    @NotNull
    private final Program source = program();

    @AfterEach
    void closeEvaluator() {
        this.evaluator.close();
    }

    @Test
    @DisplayName("a function result of a quantity type is a quantity value of that type")
    void returnsQuantities() {
        final XiniValue expected = XiniValue.of(XiniQuantity.of(this.ticks(), BigInteger.valueOf(600)));

        final ScriptOutcome outcome = this.call("t");

        assertThat(outcome).isInstanceOf(ScriptOutcome.Value.class);
        final XiniValue value = ((ScriptOutcome.Value) outcome).value();
        assertThat(value).isEqualTo(expected);
        assertThat(value.text()).isEqualTo(expected.text());
    }

    @Test
    @DisplayName("a call passes an equal quantity to a quantity parameter")
    void passesEqualQuantities() {
        final XiniValue argument = XiniValue.of(XiniQuantity.of(this.ticks(), 40));

        final ScriptOutcome outcome = this.call("f", argument);

        assertThat(((ScriptOutcome.Value) outcome).value()).isEqualTo(argument);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("a call refuses another value for a quantity parameter, and a quantity for an integer one")
    @CsvSource(delimiter = '~', textBlock = """
            int for Ticks    ~ f
            text for Ticks   ~ f
            Health for Ticks ~ f
            Ticks for long   ~ n
            Ticks for Health ~ h
            """)
    void refusesOtherArguments(@NotNull final String name, @NotNull final String function) {
        final XiniType health = this.parameterType("h");
        final XiniValue argument = switch (name) {
            case "int for Ticks" -> XiniValue.of(40);
            case "text for Ticks" -> XiniValue.of("40t");
            case "Health for Ticks" -> XiniValue.of(XiniQuantity.of(health, 40));
            default -> XiniValue.of(XiniQuantity.of(this.ticks(), 40));
        };
        final TestProgram program = this.functions();

        try (InProcessExecutor executor = InProcessExecutor.create(program, this.evaluator)) {
            assertThatIllegalArgumentException().isThrownBy(() -> executor.execute(ExecutionRequest.call(
                    path(function), List.of(argument))));
        }
        assertThat(program.opened()).isZero();
    }

    /**
     * Loads the program and requires that it has no error.
     *
     * @return the program
     */
    @NotNull
    private static Program program() {
        final Program program = Program.withUnits(UNITS, ITEMS);
        assertThat(program.errors(List.of("t", "f", "n", "h"))).isEmpty();
        return program;
    }

    /**
     * Returns the key type of {@code Ticks}, as the checker resolves it.
     *
     * @return the structural type
     */
    @NotNull
    private XiniType ticks() {
        return this.parameterType("f");
    }

    /**
     * Returns the key type of the parameter of a function.
     *
     * @param function name of a function with one parameter
     * @return the key type
     */
    @NotNull
    private XiniType parameterType(@NotNull final String function) {
        final XiniType type = this.compiled(function).signature().parameterTypes().getFirst().toKeyType();
        assertThat(type).isNotNull();
        return type;
    }

    /**
     * Compiles one function of the program.
     *
     * @param name name of the function
     * @return the compiled function
     */
    @NotNull
    private CompiledFunction compiled(@NotNull final String name) {
        return ClosureBackend.create(this.source).compileFunction(this.source.item(name));
    }

    /**
     * Registers every function of the program.
     *
     * @return the scripts
     */
    @NotNull
    private TestProgram functions() {
        return new TestProgram().function("t", this.compiled("t"), false).function("f", this.compiled("f"), false)
                .function("n", this.compiled("n"), false).function("h", this.compiled("h"), false);
    }

    /**
     * Calls one function.
     *
     * @param name name of the function
     * @param arguments arguments of the call
     * @return the outcome
     */
    @NotNull
    private ScriptOutcome call(@NotNull final String name, @NotNull final XiniValue... arguments) {
        try (InProcessExecutor executor = InProcessExecutor.create(this.functions(), this.evaluator)) {
            final ExecutionResponse response = executor.execute(ExecutionRequest.call(path(name),
                    List.of(arguments)));
            return response.single();
        }
    }
}
