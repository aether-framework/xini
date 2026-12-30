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

import java.math.BigInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies built-in unit tables and exact-unit selection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnitTableTest {

    @Test
    @DisplayName("duration factors are descending and end in nanoseconds")
    void durationFactors() {
        assertAll(
                () -> assertThat(UnitTable.DURATION.size()).isEqualTo(6),
                () -> assertThat(UnitTable.DURATION.name(0)).isEqualTo("h"),
                () -> assertThat(UnitTable.DURATION.factor(0)).isEqualTo(new BigInteger("3600000000000")),
                () -> assertThat(UnitTable.DURATION.name(5)).isEqualTo("ns"),
                () -> assertThat(UnitTable.DURATION.factor(5)).isEqualTo(BigInteger.ONE));
    }

    @Test
    @DisplayName("size factors contain binary and decimal units in descending order")
    void sizeFactors() {
        assertAll(
                () -> assertThat(UnitTable.SIZE.size()).isEqualTo(12),
                () -> assertThat(UnitTable.SIZE.factor(0)).isEqualTo(new BigInteger("1125899906842624")),
                () -> assertThat(UnitTable.SIZE.name(1)).isEqualTo("PB"),
                () -> assertThat(UnitTable.SIZE.name(8)).isEqualTo("KiB"),
                () -> assertThat(UnitTable.SIZE.name(9)).isEqualTo("kB"),
                () -> assertThat(UnitTable.SIZE.name(10)).isEqualTo("KB"),
                () -> assertThat(UnitTable.SIZE.factor(9)).isEqualTo(BigInteger.valueOf(1_000L)),
                () -> assertThat(UnitTable.SIZE.factor(10)).isEqualTo(BigInteger.valueOf(1_000L)),
                () -> assertThat(UnitTable.SIZE.name(11)).isEqualTo("B"));
    }

    @Test
    @DisplayName("case-exact unit lookup does not copy the candidate")
    void findsUnitIndex() {
        assertAll(
                () -> assertThat(UnitTable.DURATION.indexOf("min")).isEqualTo(1),
                () -> assertThat(UnitTable.DURATION.indexOf("MIN")).isEqualTo(-1),
                () -> assertThat(UnitTable.DURATION.indexOf("")).isEqualTo(-1),
                () -> assertThatThrownBy(() -> UnitTable.DURATION.indexOf(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("name"));
    }

    @Test
    @DisplayName("largest exact selection uses the base unit for zero and inexact amounts")
    void selectsLargestExact() {
        assertAll(
                () -> assertThat(UnitTable.DURATION.name(UnitTable.DURATION.largestExact(BigInteger.ZERO)))
                        .isEqualTo("ns"),
                () -> assertThat(UnitTable.DURATION.print(BigInteger.valueOf(60_000_000_000L))).isEqualTo("1min"),
                () -> assertThat(UnitTable.SIZE.print(BigInteger.valueOf(1536))).isEqualTo("1536B"),
                () -> assertThat(UnitTable.SIZE.print(BigInteger.valueOf(1024))).isEqualTo("1KiB"),
                () -> assertThat(UnitTable.SIZE.print(BigInteger.valueOf(1000))).isEqualTo("1kB"));
    }
}
