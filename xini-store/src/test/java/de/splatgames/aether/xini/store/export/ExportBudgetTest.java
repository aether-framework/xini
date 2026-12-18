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

package de.splatgames.aether.xini.store.export;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the output budget and the JSON string charge.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExportBudgetTest {

    @Test
    @DisplayName("charges up to the limit pass and the next character aborts")
    void limitBoundary() {
        final ExportBudget budget = new ExportBudget(10);
        budget.charge(4);
        budget.charge(6);
        assertThatThrownBy(() -> budget.charge(1)).isInstanceOf(ExportBudget.Exceeded.class)
                .hasMessage(null).hasNoCause();
    }

    @Test
    @DisplayName("the abort carries no stack trace")
    void abortIsStackless() {
        final ExportBudget budget = new ExportBudget(1);
        try {
            budget.charge(2);
        } catch (final ExportBudget.Exceeded exceeded) {
            assertThat(exceeded.getStackTrace()).isEmpty();
            return;
        }
        throw new AssertionError("the charge must abort");
    }

    @Test
    @DisplayName("a charge larger than the int range does not overflow")
    void largeChargesDoNotOverflow() {
        final ExportBudget budget = new ExportBudget(Integer.MAX_VALUE);
        budget.charge(Integer.MAX_VALUE);
        assertThatThrownBy(() -> budget.charge(Integer.MAX_VALUE)).isInstanceOf(ExportBudget.Exceeded.class);
    }

    @Test
    @DisplayName("a JSON string is charged with its quotes and the exact escape of each character")
    void jsonStringLength() {
        assertAll(
                () -> assertThat(ExportBudget.jsonStringLength("")).isEqualTo(2),
                () -> assertThat(ExportBudget.jsonStringLength("abc")).isEqualTo(5),
                () -> assertThat(ExportBudget.jsonStringLength("a\"b\\")).isEqualTo(8),
                () -> assertThat(ExportBudget.jsonStringLength("\b\f\n\r\t")).isEqualTo(12),
                () -> assertThat(ExportBudget.jsonStringLength("\u0001")).isEqualTo(8),
                () -> assertThat(ExportBudget.jsonStringLength("😀")).isEqualTo(4),
                () -> assertThat(ExportBudget.jsonStringLength("\uD83D")).isEqualTo(8),
                () -> assertThat(ExportBudget.jsonStringLength("\uDE00x")).isEqualTo(9),
                () -> assertThat(ExportBudget.jsonStringLength(" \u007F")).isEqualTo(4));
    }
}
