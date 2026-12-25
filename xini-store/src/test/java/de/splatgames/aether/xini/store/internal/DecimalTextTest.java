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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.math.BigInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that a decimal is written in a short text that names the same number with the same scale.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class DecimalTextTest {

    @ParameterizedTest(name = "{0} E{1}")
    @CsvSource({
            "15,          -1,          1.5,                   1.5",
            "250,         -2,          2.50,                  2.50",
            "1000,        0,           1000,                  1000",
            "1,           3,           1E+3,                  1000",
            "0,           5,           0E+5,                  0",
            "-1250,       28,          -1.250E+31,            -1.250E+31",
            "1,           17,          1E+17,                 100000000000000000",
            "1,           18,          1E+18,                 1000000000000000000",
            "-1,          18,          -1E+18,                -1000000000000000000",
            "123,         16,          1.23E+18,              1230000000000000000",
            "1,           19,          1E+19,                 10000000000000000000",
            "18,          18,          1.8E+19,               18000000000000000000",
            "-1,          19,          -1E+19,                -1E+19",
            "19,          18,          1.9E+19,               1.9E+19",
            "1,           20,          1E+20,                 1E+20",
            "0,           18,          0E+18,                 0",
            "0,           999999999,   0E+999999999,          0",
            "18446744073709551615, 0,  18446744073709551615,  18446744073709551615",
            "1,           -18,         0.000000000000000001,  0.000000000000000001",
            "1,           -19,         1E-19,                 1E-19",
            "1,           999999999,   1E+999999999,          1E+999999999",
            "-1250,       999999997,   -12.50E+999999999,     -12.50E+999999999",
            "1,           -999999999,  1E-999999999,          1E-999999999",
            "12,          -1000000003, 0.0012E-999999999,     0.0012E-999999999",
            "0,           -999999999,  0E-999999999,          0E-999999999"
    })
    @DisplayName("a decimal is written with its scale, and with an exponent instead of many zeros")
    void writesDecimals(@NotNull final BigInteger digits, final int exponent, @NotNull final String exact,
                        @NotNull final String readable) {
        final BigDecimal value = new BigDecimal(digits, -exponent);

        assertAll(
                () -> assertThat(DecimalText.exact(value)).isEqualTo(exact),
                () -> assertThat(DecimalText.readable(value)).isEqualTo(readable),
                () -> assertThat(new BigDecimal(exact)).isEqualTo(value));
    }

    @Test
    @DisplayName("a decimal that no literal can hold has a short text all the same")
    void shortTextBeyondTheReader() {
        assertAll(
                () -> assertThat(DecimalText.exact(new BigDecimal("1E+2000000000"))).isEqualTo("1E+2000000000"),
                () -> assertThat(DecimalText.exact(new BigDecimal("1E-2000000000"))).isEqualTo("1E-2000000000"),
                () -> assertThat(DecimalText.readable(new BigDecimal("1E+2000000000"))).isEqualTo("1E+2000000000"),
                () -> assertThat(DecimalText.readable(new BigDecimal("0E+2000000000"))).isEqualTo("0"));
    }
}
