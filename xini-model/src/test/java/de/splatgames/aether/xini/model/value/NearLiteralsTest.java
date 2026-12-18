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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded ASCII-only near-literal suggestions and their precedence.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NearLiteralsTest {

    @Test
    @DisplayName("case-only respellings are suggested only when the result has a value")
    void suggestions() {
        assertAll(
                () -> assertThat(NearLiterals.find("True")).isEqualTo(near("a boolean", "true")),
                () -> assertThat(NearLiterals.find("NAN")).isEqualTo(near("a double", "NaN")),
                () -> assertThat(NearLiterals.find("0X1F")).isEqualTo(near("an integer", "0x1F")),
                () -> assertThat(NearLiterals.find("30S")).isEqualTo(near("a duration", "30s")),
                () -> assertThat(NearLiterals.find("10mb")).isEqualTo(near("a size", "10MB")),
                () -> assertThat(NearLiterals.find("p1y2m")).isEqualTo(near("a period", "P1Y2M")),
                () -> assertThat(NearLiterals.find("2026-10-06t12:30"))
                        .isEqualTo(near("a date and time", "2026-10-06T12:30")),
                () -> assertThat(NearLiterals.find("2026-13-45t12:30")).isNull());
    }

    @Test
    @DisplayName("ASCII folding excludes Unicode lookalikes and suggestions longer than 64 units")
    void boundsAndAlphabet() {
        final String atLimit = "0X" + "0".repeat(61) + "1";
        final String overLimit = "0X" + "0".repeat(62) + "1";

        assertAll(
                () -> assertThat(atLimit).hasSize(64),
                () -> assertThat(NearLiterals.find(atLimit)).isNotNull(),
                () -> assertThat(NearLiterals.find(overLimit)).isNull(),
                () -> assertThat(NearLiterals.find("falſe")).isNull(),
                () -> assertThat(NearLiterals.find("1KB")).isNull());
    }

    @Test
    @DisplayName("uppercase radix prefix wins over a unit-shaped correction")
    void precedence() {
        assertAll(
                () -> assertThat(NearLiterals.find("0B1")).isEqualTo(near("an integer", "0b1")),
                () -> assertThat(NearLiterals.find("0b")).isEqualTo(near("a size", "0B")));
    }

    /**
     * Creates one expected near-literal finding.
     *
     * @param subject category words
     * @param detail suggested spelling
     * @return expected finding
     */
    @NotNull
    private static LiteralFinding near(@NotNull final String subject, @NotNull final String detail) {
        return new LiteralFinding(LiteralFinding.Kind.NEAR_LITERAL, subject, detail);
    }
}
