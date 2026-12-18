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

package de.splatgames.aether.xini.model.value;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that the two number-form scanners accept only their complete grammar.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NumberFormsTest {

    @Test
    @DisplayName("integer scanner distinguishes its own shapes from other values")
    void integers() {
        assertAll(
                () -> assertThat(NumberForms.integer("0x1F")).isNotNull(),
                () -> assertThat(NumberForms.integer("-9223372036854775808")).isNotNull(),
                () -> assertThat(NumberForms.integer("30L")).isNotNull(),
                () -> assertThat(NumberForms.integer("01")).isNull(),
                () -> assertThat(NumberForms.integer("1.5")).isNull(),
                () -> assertThat(NumberForms.integer("P1D")).isNull(),
                () -> assertThat(NumberForms.integer("true")).isNull(),
                () -> assertThat(NumberForms.integer("1__0")).isNull());
    }

    @Test
    @DisplayName("real scanner distinguishes its own shapes from other values")
    void reals() {
        assertAll(
                () -> assertThat(NumberForms.real("1.5")).isNotNull(),
                () -> assertThat(NumberForms.real("1e3")).isNotNull(),
                () -> assertThat(NumberForms.real("NaN")).isNotNull(),
                () -> assertThat(NumberForms.real("1")).isNull(),
                () -> assertThat(NumberForms.real(".5")).isNull(),
                () -> assertThat(NumberForms.real("5.")).isNull(),
                () -> assertThat(NumberForms.real("InfinityD")).isNull(),
                () -> assertThat(NumberForms.real("1e_3")).isNull());
    }
}
