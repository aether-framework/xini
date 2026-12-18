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
package de.splatgames.aether.xini.script.type;

import de.splatgames.aether.xini.model.type.XiniType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies function boundary result factories and checker bridges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FunctionResultTypeTest {

    @Test
    @DisplayName("factories expose four literal result shapes")
    void createsShapes() {
        final FunctionResultType value = FunctionResultType.of(XiniType.LONG);
        final FunctionResultType unit = FunctionResultType.unit();
        final FunctionResultType result = FunctionResultType.resultOf(XiniType.LONG, XiniType.STRING);
        final FunctionResultType unitResult = FunctionResultType.unitResultOf(XiniType.STRING);
        assertThat(List.of(value.name(), unit.name(), result.name(), unitResult.name()))
                .containsExactly("long", "()", "Result<long, string>", "Result<(), string>");
        assertThat(unit.valueType()).isNull();
        assertThat(result.valueType()).isEqualTo(XiniType.LONG);
        assertThat(unitResult.errorType()).isEqualTo(XiniType.STRING);
    }

    @Test
    @DisplayName("checker conversion round trips every result shape")
    void roundTripsCheckerTypes() {
        final List<FunctionResultType> results = List.of(FunctionResultType.of(XiniType.LONG),
                FunctionResultType.unit(), FunctionResultType.resultOf(XiniType.LONG.optional(), XiniType.STRING),
                FunctionResultType.unitResultOf(XiniType.STRING));
        for (final FunctionResultType result : results) {
            assertThat(FunctionResultType.from(result.toCheckType())).isEqualTo(result);
        }
        assertThat(FunctionResultType.from(CheckType.tupleOf(List.of(CheckType.INT, CheckType.INT)))).isNull();
        assertThat(FunctionResultType.from(CheckType.listOf(CheckType.optionalOf(CheckType.INT)))).isNull();
        assertThat(FunctionResultType.from(CheckType.resultOf(
                CheckType.listOf(CheckType.optionalOf(CheckType.INT)), CheckType.STRING))).isNull();
    }

    @Test
    @DisplayName("inner optional values and optional error types are rejected")
    void rejectsInvalidShapes() {
        assertThatIllegalArgumentException().isThrownBy(() -> FunctionResultType.of(
                XiniType.listOf(XiniType.INT.optional()))).withMessageContaining("optional inside a list");
        assertThatIllegalArgumentException().isThrownBy(() -> FunctionResultType.resultOf(
                XiniType.LONG, XiniType.STRING.optional())).withMessageContaining("cannot be optional");
    }

    @Test
    @DisplayName("unresolved names and same-named quantities remain host-passable")
    void acceptsUnresolvedAndSameNamedQuantities() {
        for (final String name : List.of("Value", "Section", "never", "Result", "self")) {
            assertThat(FunctionResultType.of(XiniType.named(name)).valueType()).isEqualTo(XiniType.named(name));
        }
        final List<de.splatgames.aether.xini.model.type.XiniUnit> units = List.of(
                de.splatgames.aether.xini.model.type.XiniUnit.of("t", 1));
        for (final XiniType quantity : List.of(XiniType.quantity("Result", XiniType.LONG, units),
                XiniType.quantity("self", XiniType.LONG, units))) {
            assertThat(FunctionResultType.of(quantity).valueType()).isEqualTo(quantity);
        }
        assertThat(FunctionResultType.from(CheckType.of(XiniType.named("Result")))).isNotNull();
    }

    @Test
    @DisplayName("different result shapes have different equality identities")
    void comparesShapes() {
        assertThat(List.of(FunctionResultType.of(XiniType.LONG),
                FunctionResultType.resultOf(XiniType.LONG, XiniType.STRING),
                FunctionResultType.unitResultOf(XiniType.STRING), FunctionResultType.unit()))
                .doesNotHaveDuplicates();
    }
}
