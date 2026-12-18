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

package de.splatgames.aether.xini.runtime.builtin;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.script.type.CheckType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the closed ASCII built-in name grammar and record state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BuiltinFunctionTest {

    /**
     * Constant no-allocation cost used by name tests.
     */
    private static final BuiltinCost COST = new BuiltinCost(
            BuiltinCost.Steps.CONSTANT, BuiltinCost.Allocation.NONE);

    /**
     * Implementation that returns the number of steps its cost gives it.
     */
    private static final BuiltinBody BODY = (call, cost) -> {
        final long steps = cost.steps().charge(0L);
        return new BuiltinCode.OfLong((frame, context) -> steps);
    };

    @Test
    @DisplayName("two ASCII identifier segments and the exact length boundary are accepted")
    void acceptsValidNames() {
        final BuiltinFunction function = new BuiltinFunction("string.len", COST, BODY);
        final String boundary = "a." + "b".repeat(62);

        assertAll(
                () -> assertThat(function.name()).isEqualTo("string.len"),
                () -> assertThat(function.cost()).isSameAs(COST),
                () -> assertThat(new BuiltinFunction("prelude.min", COST, BODY).name()).isEqualTo("prelude.min"),
                () -> assertThat(new BuiltinFunction("List.push", COST, BODY).name()).isEqualTo("List.push"),
                () -> assertThat(new BuiltinFunction(boundary, COST, BODY).name()).hasSize(64));
    }

    @Test
    @DisplayName("missing extra malformed non-ASCII and overlong segments are rejected")
    void rejectsInvalidNames() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new BuiltinFunction("len", COST, BODY)),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        new BuiltinFunction("string len", COST, BODY)),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        new BuiltinFunction("string.len.x", COST, BODY)),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        new BuiltinFunction("string.", COST, BODY)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new BuiltinFunction(".len", COST, BODY)),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        new BuiltinFunction("strïng.len", COST, BODY)),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        new BuiltinFunction("a." + "b".repeat(63), COST, BODY)),
                () -> assertThatNullPointerException().isThrownBy(() -> new BuiltinFunction(null, COST, BODY)),
                () -> assertThatNullPointerException().isThrownBy(() -> new BuiltinFunction("a.b", null, BODY)),
                () -> assertThatNullPointerException().isThrownBy(() -> new BuiltinFunction("a.b", COST, null)));
    }

    @Test
    @DisplayName("linking hands the call and the cost to the implementation, which has to return code")
    void linksCalls() {
        final TestCall call = TestCall.of(CheckType.INT, 5L);
        final BuiltinFunction function = new BuiltinFunction("a.b", COST, BODY);

        assertAll(
                () -> assertThat(TestCall.run(function.link(call), ExecutionContext.builder().build()))
                        .isEqualTo(1L),
                () -> assertThatNullPointerException().isThrownBy(() -> function.link(null)),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        new BuiltinFunction("a.b", COST, (site, cost) -> null).link(call)));
    }
}
