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

package de.splatgames.aether.xini.store.internal;

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the deliberately closed Java carrier conversion set.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JavaValuesTest {

    @Test
    @DisplayName("every accepted Java carrier converts to a model value")
    void convertsAcceptedCarriers() {
        final XiniType quantityType = XiniType.quantity("Measure", XiniType.LONG,
                List.of(XiniUnit.of("u", 1)));
        final XiniQuantity quantity = XiniQuantity.of(quantityType, 7);
        final XiniValue existing = XiniValue.of("existing");
        final List<Object> carriers = List.of("text", true, (byte) 1, (short) 2, 3, 4L, 1.5F, 2.5D,
                BigInteger.TEN, new BigDecimal("1.25"), Duration.ofSeconds(2), Period.ofDays(3), quantity,
                LocalDate.of(2026, 10, 14), LocalTime.of(12, 30), LocalDateTime.of(2026, 10, 14, 12, 30),
                OffsetDateTime.of(2026, 10, 14, 12, 30, 0, 0, ZoneOffset.UTC));

        assertAll(
                () -> assertThat(JavaValues.toValue(existing)).isSameAs(existing),
                () -> assertThat(carriers).allSatisfy(carrier -> assertThat(JavaValues.toValue(carrier)).isNotNull()));
    }

    @Test
    @DisplayName("unsupported carriers are rejected without rendering them")
    void rejectsUnsupportedCarriersWithoutRenderingThem() {
        final Object unsupported = new ExplosiveDescription();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> JavaValues.toValue(null))
                        .withMessage("value"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JavaValues.toValue(unsupported))
                        .withMessageContaining(unsupported.getClass().getName()));
    }

    /**
     * Unsupported carrier whose description must never be requested.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ExplosiveDescription {

        /**
         * Fails when conversion accidentally renders the value.
         *
         * @return no value
         */
        @NotNull
        @Override
        public String toString() {
            throw new AssertionError("must not render");
        }
    }
}
