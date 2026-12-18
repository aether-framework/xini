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

import java.time.Period;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies complete period and date-time shape recognition and field validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TemporalFormsTest {

    @Test
    @DisplayName("period scanner accepts ordered components and signed minimum values")
    void periods() {
        final ClassifiedLiteral minimum = TemporalForms.period("-P2147483648D");

        assertAll(
                () -> assertThat(TemporalForms.period("P1Y2M3W4D")).isNotNull(),
                () -> assertThat(minimum).isNotNull(),
                () -> assertThat(minimum.value()).extracting(value -> ((XiniValue.PeriodValue) value).value())
                        .isEqualTo(Period.ofDays(Integer.MIN_VALUE)),
                () -> assertThat(TemporalForms.period("P2147483648D").value()).isNull(),
                () -> assertThat(TemporalForms.period("P1D1Y")).isNull(),
                () -> assertThat(TemporalForms.period("P1Y1Y")).isNull(),
                () -> assertThat(TemporalForms.period("P01Y")).isNull(),
                () -> assertThat(TemporalForms.period("PT1H")).isNull());
    }

    @Test
    @DisplayName("temporal scanner separates malformed shapes from invalid fields")
    void temporalValues() {
        assertAll(
                () -> assertThat(TemporalForms.temporal("2000-02-29").value()).isNotNull(),
                () -> assertThat(TemporalForms.temporal("1900-02-29").value()).isNull(),
                () -> assertThat(TemporalForms.temporal("12:30:15.5").value()).isNotNull(),
                () -> assertThat(TemporalForms.temporal("24:00").value()).isNull(),
                () -> assertThat(TemporalForms.temporal("2026-10-06T12:30+18:00").value()).isNotNull(),
                () -> assertThat(TemporalForms.temporal("2026-10-06T12:30+18:01").value()).isNull(),
                () -> assertThat(TemporalForms.temporal("12:30:15.")).isNull(),
                () -> assertThat(TemporalForms.temporal("12:30Z")).isNull(),
                () -> assertThat(TemporalForms.temporal("2026-10-06 12:30")).isNull());
    }
}
