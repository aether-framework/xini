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

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies bounded scans used by strict and lenient conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConversionTextsTest {

    @Test
    @DisplayName("text conversion helpers reject null arguments")
    void nullArguments() {
        final UnitLiteralShape shape = UnitLiteralShape.split("1s");

        assertThatThrownBy(() -> ConversionTexts.trimBlanks(null))
                .isInstanceOf(NullPointerException.class).hasMessage("text");
        assertThatThrownBy(() -> ConversionTexts.bool(null))
                .isInstanceOf(NullPointerException.class).hasMessage("text");
        assertThatThrownBy(() -> ConversionTexts.stripLeadingZeros(null))
                .isInstanceOf(NullPointerException.class).hasMessage("text");
        assertThatThrownBy(() -> ConversionTexts.bigInteger(null, 10))
                .isInstanceOf(NullPointerException.class).hasMessage("text");
        assertThatThrownBy(() -> ConversionTexts.decimal(null))
                .isInstanceOf(NullPointerException.class).hasMessage("text");
        assertThatThrownBy(() -> ConversionTexts.canonicalUnits(null, shape))
                .isInstanceOf(NullPointerException.class).hasMessage("literals");
        assertThatThrownBy(() -> ConversionTexts.canonicalUnits(UnitLiterals.DURATION, null))
                .isInstanceOf(NullPointerException.class).hasMessage("shape");
    }

    @Test
    @DisplayName("blank trimming removes only ASCII space and tab")
    void trimBlanks() {
        final String unchanged = " x\u0001";

        final String plain = "plain";

        assertThat(ConversionTexts.trimBlanks(" \t x\t ")).isEqualTo("x");
        assertThat(ConversionTexts.trimBlanks(unchanged)).isSameAs(unchanged);
        assertThat(ConversionTexts.trimBlanks("\u0001x\u0001")).isEqualTo("\u0001x\u0001");
        assertThat(ConversionTexts.trimBlanks(plain)).isSameAs(plain);
        assertThat(ConversionTexts.trimBlanks("")).isEmpty();
    }

    @Test
    @DisplayName("boolean decoding folds ASCII case only")
    void bool() {
        assertThat(ConversionTexts.bool("tRuE")).isTrue();
        assertThat(ConversionTexts.bool("YES")).isTrue();
        assertThat(ConversionTexts.bool("On")).isTrue();
        assertThat(ConversionTexts.bool("1")).isTrue();
        assertThat(ConversionTexts.bool("FALSE")).isFalse();
        assertThat(ConversionTexts.bool("No")).isFalse();
        assertThat(ConversionTexts.bool("oFf")).isFalse();
        assertThat(ConversionTexts.bool("0")).isFalse();
        assertThat(ConversionTexts.bool("falſe")).isNull();
        assertThat(ConversionTexts.bool("FALſE")).isNull();
        assertThat(ConversionTexts.bool("ｙｅｓ")).isNull();
        assertThat(ConversionTexts.bool("ΤRUE")).isNull();
        assertThat(ConversionTexts.bool("maybe")).isNull();
        assertThat(ConversionTexts.bool("y")).isNull();
        assertThat(ConversionTexts.bool("t")).isNull();
        assertThat(ConversionTexts.bool("")).isNull();
    }

    @Test
    @DisplayName("leading zero relaxation preserves decimal meaning")
    void stripLeadingZeros() {
        assertThat(ConversionTexts.stripLeadingZeros("007")).isEqualTo("7");
        assertThat(ConversionTexts.stripLeadingZeros("+007")).isEqualTo("+7");
        assertThat(ConversionTexts.stripLeadingZeros("-017")).isEqualTo("-17");
        assertThat(ConversionTexts.stripLeadingZeros("00")).isEqualTo("0");
        assertThat(ConversionTexts.stripLeadingZeros("00.5")).isEqualTo("0.5");
        assertThat(ConversionTexts.stripLeadingZeros("007L")).isEqualTo("7L");
        assertThat(ConversionTexts.stripLeadingZeros("0_1")).isEqualTo("0_1");
        assertThat(ConversionTexts.stripLeadingZeros("00_1")).isEqualTo("0_1");
        assertThat(ConversionTexts.stripLeadingZeros("00x1F")).isNull();
        final String zero = "0";
        final String decimal = "8080";
        final String radix = "0x0F";
        assertThat(ConversionTexts.stripLeadingZeros(zero)).isSameAs(zero);
        assertThat(ConversionTexts.stripLeadingZeros(decimal)).isSameAs(decimal);
        assertThat(ConversionTexts.stripLeadingZeros(radix)).isSameAs(radix);
    }

    @Test
    @DisplayName("arbitrary precision integer decoding enforces the digit bound")
    void bigInteger() {
        assertThat(ConversionTexts.bigInteger("123456789012345678901234567890", 10))
                .isEqualTo(new BigInteger("123456789012345678901234567890"));
        assertThat(ConversionTexts.bigInteger("-1_000_000_000_000_000_000_000", 10))
                .isEqualTo(new BigInteger("-1000000000000000000000"));
        assertThat(ConversionTexts.bigInteger("0xFFFFFFFFFFFFFFFFF", 16))
                .isEqualTo(new BigInteger("295147905179352825855"));
        assertThat(ConversionTexts.bigInteger("9".repeat(XiniConversion.MAX_NUMBER_DIGITS), 10)).isNotNull();
        assertThat(ConversionTexts.bigInteger("9".repeat(XiniConversion.MAX_NUMBER_DIGITS + 1), 10)).isNull();
        assertThat(ConversionTexts.bigInteger("", 16)).isNull();
        assertThat(ConversionTexts.bigInteger("0x", 16)).isNull();
        assertThat(ConversionTexts.bigInteger("123", 16)).isNull();
        assertThat(ConversionTexts.bigInteger("1", 3)).isNull();
    }

    @Test
    @DisplayName("decimal decoding preserves scale and bounds digits and exponent")
    void decimal() {
        assertThat(ConversionTexts.decimal("0.10")).isEqualTo(new BigDecimal("0.10"));
        assertThat(ConversionTexts.decimal("1e3")).isEqualTo(new BigDecimal("1E+3"));
        assertThat(ConversionTexts.decimal("8.50")).isEqualTo(new BigDecimal("8.50"));
        assertThat(ConversionTexts.decimal("1_0.2_5e1_0")).isEqualTo(new BigDecimal("1.025E+11"));
        assertThat(ConversionTexts.decimal("-0.0")).isEqualTo(new BigDecimal("0.0"));
        assertThat(ConversionTexts.decimal("1e0000000000000000000002")).isEqualTo(new BigDecimal("1E+2"));
        assertThat(ConversionTexts.decimal("1e999999999")).isEqualTo(new BigDecimal(BigInteger.ONE, -999_999_999));
        assertThat(ConversionTexts.decimal("1e1000000000")).isNull();
        assertThat(ConversionTexts.decimal(".5")).isNull();
        assertThat(ConversionTexts.decimal("1.")).isNull();
        assertThat(ConversionTexts.decimal("1__0")).isNull();
        assertThat(ConversionTexts.decimal("1._0")).isNull();
        assertThat(ConversionTexts.decimal("1e_2")).isNull();
        assertThat(ConversionTexts.decimal("9".repeat(XiniConversion.MAX_NUMBER_DIGITS))).isNotNull();
        assertThat(ConversionTexts.decimal("9".repeat(XiniConversion.MAX_NUMBER_DIGITS + 1))).isNull();
        assertThat(ConversionTexts.decimal("1e" + "0".repeat(1_000_000) + "2"))
                .isEqualTo(new BigDecimal("1E+2"));
    }

    @Test
    @DisplayName("unit canonicalization folds ASCII case and preserves offsets")
    void canonicalUnits() {
        final UnitLiteralShape seconds = UnitLiteralShape.split("30S");
        final UnitLiteralShape duration = UnitLiteralShape.split("1H30MIN");
        final UnitLiteralShape megabytes = UnitLiteralShape.split("10mb");
        final UnitLiteralShape size = UnitLiteralShape.split("4kib");
        final UnitLiteralShape kilobytes = UnitLiteralShape.split("1Kb");
        final UnitLiteralShape unknown = UnitLiteralShape.split("30x");
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
        final UnitLiteralShape quantity = UnitLiteralShape.split("2SEC");
        final UnitLiteralShape unchanged = UnitLiteralShape.split("30s");

        assertThat(ConversionTexts.canonicalUnits(UnitLiterals.DURATION, seconds)).isEqualTo("30s");
        assertThat(ConversionTexts.canonicalUnits(UnitLiterals.DURATION, duration)).isEqualTo("1h30min");
        assertThat(ConversionTexts.canonicalUnits(UnitLiterals.SIZE, megabytes)).isEqualTo("10MB");
        assertThat(ConversionTexts.canonicalUnits(UnitLiterals.SIZE, size)).isEqualTo("4KiB");
        assertThat(ConversionTexts.canonicalUnits(UnitLiterals.SIZE, kilobytes)).isEqualTo("1KB");
        assertThat(ConversionTexts.canonicalUnits(UnitLiterals.DURATION, unknown)).isNull();
        assertThat(ConversionTexts.canonicalUnits(UnitLiterals.of(ticks), quantity)).isEqualTo("2sec");
        assertThat(ConversionTexts.canonicalUnits(UnitLiterals.DURATION, unchanged)).isSameAs(unchanged.text());
    }
}
