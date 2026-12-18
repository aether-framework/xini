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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable sorted built-in tables, duplicate detection and standard registration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BuiltinTableTest {

    /**
     * Shared cost used by table rows.
     */
    private static final BuiltinCost COST = new BuiltinCost(
            BuiltinCost.Steps.CONSTANT, BuiltinCost.Allocation.NONE);

    /**
     * Implementation shared by table rows.
     */
    private static final BuiltinBody BODY = (call, cost) -> new BuiltinCode.OfLong((frame, context) -> 0L);

    @Test
    @DisplayName("table rows sort by name and support constant-time exact lookup")
    void sortsAndFindsRows() {
        final BuiltinFunction second = new BuiltinFunction("b.x", COST, BODY);
        final BuiltinFunction first = new BuiltinFunction("a.y", COST, BODY);
        final BuiltinTable table = BuiltinTable.of(List.of(second, first));

        assertAll(
                () -> assertThat(table.functions()).extracting(BuiltinFunction::name)
                        .containsExactly("a.y", "b.x"),
                () -> assertThat(table.find("a.y")).isSameAs(first),
                () -> assertThat(table.find("absent.x")).isNull(),
                () -> assertThat(table.size()).isEqualTo(2),
                () -> assertThat(table).hasToString("BuiltinTable[size=2]"),
                () -> assertThatExceptionOfType(UnsupportedOperationException.class)
                        .isThrownBy(() -> table.functions().add(first)));
    }

    @Test
    @DisplayName("duplicate names and collections beyond the reviewed maximum are rejected")
    void rejectsInvalidTables() {
        final BuiltinFunction duplicate = new BuiltinFunction("a.x", COST, BODY);
        final List<BuiltinFunction> tooMany = new ArrayList<>();
        for (int index = 0; index <= BuiltinTable.MAX_FUNCTIONS; index++) {
            tooMany.add(new BuiltinFunction("a.f" + index, COST, BODY));
        }

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        BuiltinTable.of(List.of(duplicate, duplicate))).withMessageContaining("a.x"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> BuiltinTable.of(tooMany)));
    }

    @Test
    @DisplayName("the empty table is shared, and the standard table holds the registered functions in order")
    void sharesTables() {
        assertAll(
                () -> assertThat(BuiltinTable.standard()).isSameAs(BuiltinTable.standard()),
                () -> assertThat(BuiltinTable.standard().find("integer.checked_add")).isNotNull(),
                () -> assertThat(BuiltinTable.standard().find("no.such")).isNull(),
                () -> assertThat(BuiltinTable.standard().functions()).extracting(BuiltinFunction::name).isSorted()
                        .hasSizeGreaterThanOrEqualTo(96),
                () -> assertThat(BuiltinTable.of(List.of())).isSameAs(BuiltinTable.empty()),
                () -> assertThat(BuiltinTable.empty().size()).isZero(),
                () -> assertThat(BuiltinTable.empty()).isEqualTo(BuiltinTable.of(List.of()))
                        .hasSameHashCodeAs(BuiltinTable.of(List.of())));
    }
}
