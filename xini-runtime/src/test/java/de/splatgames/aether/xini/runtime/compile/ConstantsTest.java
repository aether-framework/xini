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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies that a constant whose type no key can have is compiled, evaluated once and read by the bodies that name it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConstantsTest {

    /**
     * Two constants, one naming the other, and functions that read them.
     */
    @NotNull
    private static final String ITEMS = "const BASE: int = 2; const PAIR: (int, int) = (BASE, 3);"
            + " fn t() -> int { PAIR.0 * 10 + PAIR.1 } fn u() -> int { let (a, b) = PAIR; a + b }";

    @Test
    @DisplayName("a tuple constant compiles, charges its tuple once, and every body reads it for free")
    void readsTupleConstant() {
        final Program program = Program.of(ITEMS).define("BASE", XiniValue.of(2));
        final CompiledConstant pair = ClosureBackend.create(program).compileConstant(program.constantBody("PAIR"));
        final ExecutionContext context = ExecutionContext.create();
        final Object carrier = pair.evaluate(context, CompileSupport.ENVIRONMENT);

        assertThat(context.allocationUnitsUsed()).as("one tuple of two elements").isEqualTo(3L);
        assertThat(context.stepsUsed()).isZero();
        program.carry("PAIR", carrier);
        program.requireCharges("23", 0, 0);
        assertThat(CompileSupport.show(program.compile("u").evaluate(ExecutionContext.create(),
                CompileSupport.ENVIRONMENT))).isEqualTo("5");
        assertThat(pair).hasToString("CompiledConstant[closure]");
    }

    @Test
    @DisplayName("a scalar constant may also come as its run-time value, and that value wins")
    void prefersTheCarrier() {
        final Program program = Program.of(ITEMS).define("BASE", XiniValue.of(2));
        final Object base = ClosureBackend.create(program).compileConstant(program.constantBody("BASE"))
                .evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT);
        program.carry("BASE", base).define("BASE", XiniValue.of(7));
        final Object pair = ClosureBackend.create(program).compileConstant(program.constantBody("PAIR"))
                .evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT);

        assertThat(CompileSupport.show(program.carry("PAIR", pair).compile("t").evaluate(ExecutionContext.create(),
                CompileSupport.ENVIRONMENT))).isEqualTo("23");
    }

    @Test
    @DisplayName("without its run-time value a tuple constant stays refused")
    void refusesWithoutCarrier() {
        final Program program = Program.of(ITEMS).define("BASE", XiniValue.of(2));

        assertThat(assertThatExceptionOfType(UnsupportedFormException.class).isThrownBy(program::compile).actual()
                .form()).isEqualTo("Constant");
    }
}
