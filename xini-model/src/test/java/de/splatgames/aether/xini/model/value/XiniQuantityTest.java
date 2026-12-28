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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact quantity counts, unit conversion and canonical text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniQuantityTest {

    @Test
    @DisplayName("canonical text selects the largest exact unit and the base unit for zero")
    void selectsLargestExactUnit() {
        final XiniType ticks = ticks();
        assertAll(
                () -> assertThat(XiniQuantity.of(ticks, 1800).text()).isEqualTo("90sec"),
                () -> assertThat(XiniQuantity.of(ticks, 1200).text()).isEqualTo("1minute"),
                () -> assertThat(XiniQuantity.of(ticks, 0).text()).isEqualTo("0t"),
                () -> assertThat(XiniQuantity.of(ticks, -5).text()).isEqualTo("-5t"),
                () -> assertThat(XiniQuantity.of(ticks, -2400).text()).isEqualTo("-2minute"),
                () -> assertThat(XiniQuantity.of(ticks, 7).unit().name()).isEqualTo("t"));
    }

    @Test
    @DisplayName("canonical text stays in the unit family of the base unit")
    void staysInTheFamilyOfTheBaseUnit() {
        final XiniType length = XiniType.quantity("Length", XiniType.LONG, List.of(XiniUnit.of("nm", 1),
                XiniUnit.of("um", 1_000), XiniUnit.of("mm", 1_000_000), XiniUnit.of("cm", 10_000_000),
                XiniUnit.of("m", 1_000_000_000), XiniUnit.of("km", 1_000_000_000_000L),
                XiniUnit.of("inch", 25_400_000), XiniUnit.of("ft", 304_800_000),
                XiniUnit.of("yd", 914_400_000), XiniUnit.of("mi", 1_609_344_000_000L)));
        assertAll(
                () -> assertThat(XiniQuantity.of(length, 254, "mm").text()).isEqualTo("254mm"),
                () -> assertThat(XiniQuantity.of(length, 254, "mm").unit().name()).isEqualTo("mm"),
                () -> assertThat(XiniQuantity.of(length, 254, "mm").toString()).isEqualTo("254mm"),
                () -> assertThat(XiniQuantity.of(length, 3048, "mm").text()).isEqualTo("3048mm"),
                () -> assertThat(XiniQuantity.of(length, 1609344, "mm").text()).isEqualTo("1609344mm"),
                () -> assertThat(XiniQuantity.of(length, 10, "inch").text()).isEqualTo("254mm"),
                () -> assertThat(XiniQuantity.of(length, 2000, "m").text()).isEqualTo("2km"));
    }

    @Test
    @DisplayName("a size keeps the family of the unit it was written in")
    void sizesKeepTheirWrittenFamily() {
        assertAll(
                () -> assertThat(printed("1024KB")).isEqualTo("1024KB"),
                () -> assertThat(printed("2048KB")).isEqualTo("2048KB"),
                () -> assertThat(printed("1000KiB")).isEqualTo("1000KiB"),
                () -> assertThat(printed("1.5KiB")).isEqualTo("1536B"),
                () -> assertThat(printed("1000MB")).isEqualTo("1GB"),
                () -> assertThat(printed("1000B")).isEqualTo("1KB"),
                () -> assertThat(printed("1024B")).isEqualTo("1KiB"));
    }

    /**
     * Classifies a literal and prints its value again.
     */
    @NotNull
    private static String printed(@NotNull final String literal) {
        return LiteralClassifier.print(LiteralClassifier.classify(literal).value());
    }

    @Test
    @DisplayName("unit conversion truncates toward zero and tests exact divisibility")
    void convertsUnits() {
        final XiniQuantity quantity = XiniQuantity.of(ticks(), -70);
        assertAll(
                () -> assertThat(quantity.toUnit("sec")).isEqualTo(-3),
                () -> assertThat(quantity.isWholeIn("sec")).isFalse(),
                () -> assertThatThrownBy(() -> quantity.toUnit("hour"))
                        .hasMessage("hour is not a unit of Ticks"),
                () -> assertThatNullPointerException().isThrownBy(() -> quantity.toUnit(null)));
    }

    @Test
    @DisplayName("unsigned 64-bit quantities retain counts above signed long")
    void holdsUnsignedMaximum() {
        final XiniType type = XiniType.quantity("Count", XiniType.sized(64, false),
                List.of(XiniUnit.of("c", 1)));
        final BigInteger maximum = new BigInteger("18446744073709551615");
        final XiniQuantity quantity = XiniQuantity.of(type, maximum);
        assertAll(
                () -> assertThat(quantity.toBigInteger()).isEqualTo(maximum),
                () -> assertThatThrownBy(quantity::count).isInstanceOf(ArithmeticException.class),
                () -> assertThatThrownBy(() -> quantity.toUnit("c")).isInstanceOf(ArithmeticException.class),
                () -> assertThatThrownBy(() -> XiniQuantity.of(type, -1)).hasMessageContaining("out of range"));
    }

    @Test
    @DisplayName("factory range checks use arbitrary precision before multiplication")
    void checksRangeWithoutOverflow() {
        final XiniType signed = XiniType.quantity("Small", XiniType.sized(8, true),
                List.of(XiniUnit.of("u", 1)));
        assertAll(
                () -> assertThat(XiniQuantity.of(signed, 127).count()).isEqualTo(127),
                () -> assertThat(XiniQuantity.of(signed, -128).count()).isEqualTo(-128),
                () -> assertThatThrownBy(() -> XiniQuantity.of(signed, 128)).hasMessageContaining("out of range"),
                () -> assertThatThrownBy(() -> XiniQuantity.of(signed, -129)).hasMessageContaining("out of range"),
                () -> assertThatThrownBy(() -> XiniQuantity.of(ticks(), Long.MAX_VALUE, "sec"))
                        .hasMessageContaining("out of range"));
    }

    @Test
    @DisplayName("every sized integer quantity accepts both bounds and rejects one beyond")
    void checksEverySizedIntegerBound() {
        assertAll(
                () -> assertQuantityBounds(XiniType.sized(8, true), "-128", "127"),
                () -> assertQuantityBounds(XiniType.sized(16, true), "-32768", "32767"),
                () -> assertQuantityBounds(XiniType.sized(32, true), "-2147483648", "2147483647"),
                () -> assertQuantityBounds(XiniType.sized(64, true), "-9223372036854775808", "9223372036854775807"),
                () -> assertQuantityBounds(XiniType.sized(8, false), "0", "255"),
                () -> assertQuantityBounds(XiniType.sized(16, false), "0", "65535"),
                () -> assertQuantityBounds(XiniType.sized(32, false), "0", "4294967295"),
                () -> assertQuantityBounds(XiniType.sized(64, false), "0", "18446744073709551615"));
    }

    @Test
    @DisplayName("strict parsing accepts complete case-exact unit literals")
    void parsesUnitLiterals() {
        final XiniType ticks = ticks();
        assertAll(
                () -> assertThat(XiniQuantity.parse(ticks, "60t").count()).isEqualTo(60),
                () -> assertThat(XiniQuantity.parse(ticks, "1minute30sec").count()).isEqualTo(1_800),
                () -> assertThat(XiniQuantity.parse(ticks, "-1_000t").count()).isEqualTo(-1_000),
                () -> assertThat(XiniQuantity.parse(ticks.optional(), "0t").count()).isZero(),
                () -> assertThat(XiniQuantity.tryParse(ticks, "60t")).isEqualTo(XiniQuantity.of(ticks, 60)),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniQuantity.parse(null, "1t")),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniQuantity.parse(ticks, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniQuantity.tryParse(null, "1t")),
                () -> assertThatNullPointerException().isThrownBy(() -> XiniQuantity.tryParse(ticks, null)));
    }

    @Test
    @DisplayName("strict parsing rejects malformed unknown fractional and out-of-range literals")
    void rejectsInvalidUnitLiterals() {
        final XiniType ticks = ticks();
        final List<String> invalid = List.of("60T", "60", " 60t", "30sec1minute", "0.5t",
                "99999999999999999999t");
        for (final String literal : invalid) {
            assertThatThrownBy(() -> XiniQuantity.parse(ticks, literal))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(literal.trim());
            assertThat(XiniQuantity.tryParse(ticks, literal)).isNull();
        }
        assertAll(
                () -> assertThatThrownBy(() -> XiniQuantity.parse(XiniType.LONG, "1t"))
                        .isInstanceOf(IllegalArgumentException.class).hasMessage("long is not a quantity type"),
                () -> assertThatThrownBy(() -> XiniQuantity.tryParse(XiniType.LONG, "1t"))
                        .isInstanceOf(IllegalArgumentException.class).hasMessage("long is not a quantity type"));
    }

    @Test
    @DisplayName("canonical quantity text parses back to every representative count")
    void canonicalTextRoundTrips() {
        final XiniType ticks = ticks();
        for (final long count : new long[]{0L, 1L, 20L, 1_200L, -1L, Long.MIN_VALUE}) {
            final XiniQuantity quantity = XiniQuantity.of(ticks, count);
            assertThat(XiniQuantity.parse(ticks, quantity.text())).isEqualTo(quantity);
        }
    }

    @Test
    @DisplayName("optional quantity input is stored as its non-optional type")
    void removesOptionality() {
        assertThat(XiniQuantity.of(ticks().optional(), 5).type().isOptional()).isFalse();
    }

    @Test
    @DisplayName("equality uses type shape and exact count")
    void equalityUsesShape() {
        final XiniType reordered = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("minute", 1200), XiniUnit.of("sec", 20), XiniUnit.of("t", 1)));
        final XiniQuantity first = XiniQuantity.of(ticks(), 1800);
        final XiniQuantity second = XiniQuantity.of(reordered, 1800);
        assertAll(
                () -> assertThat(first).isEqualTo(second).hasSameHashCodeAs(second),
                () -> assertThat(first.hashCode()).isEqualTo(-773625934),
                () -> assertThat(first.withCount(1200).text()).isEqualTo("1minute"),
                () -> assertThat(first).hasToString("90sec"),
                () -> assertThat(first.hashCode()).isNotEqualTo(first.withCount(1200).hashCode()));
    }

    /**
     * Checks the inclusive quantity range of one sized integer base type.
     *
     * @param baseType the sized integer type
     * @param lower the inclusive lower bound
     * @param upper the inclusive upper bound
     */
    private static void assertQuantityBounds(@NotNull final XiniType baseType, @NotNull final String lower,
                                             @NotNull final String upper) {
        final XiniType type = XiniType.quantity("Measure", baseType, List.of(XiniUnit.of("u", 1)));
        final BigInteger minimum = new BigInteger(lower);
        final BigInteger maximum = new BigInteger(upper);
        assertAll(
                () -> assertThat(XiniQuantity.of(type, minimum).toBigInteger()).isEqualTo(minimum),
                () -> assertThat(XiniQuantity.of(type, maximum).toBigInteger()).isEqualTo(maximum),
                () -> assertThatThrownBy(() -> XiniQuantity.of(type, minimum.subtract(BigInteger.ONE)))
                        .hasMessageContaining("out of range"),
                () -> assertThatThrownBy(() -> XiniQuantity.of(type, maximum.add(BigInteger.ONE)))
                        .hasMessageContaining("out of range"));
    }

    /**
     * Creates the quantity fixture.
     *
     * @return the Ticks type
     */
    @NotNull
    private static XiniType ticks() {
        return XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20), XiniUnit.of("minute", 1200)));
    }
}
