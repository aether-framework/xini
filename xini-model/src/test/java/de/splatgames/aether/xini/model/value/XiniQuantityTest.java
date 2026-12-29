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

import java.math.BigDecimal;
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
    @DisplayName("a quantity prints in the unit it was created or read with")
    void printsTheWrittenUnit() {
        final XiniType angle = angle();
        final XiniType mass = mass();
        final XiniType length = length();
        assertAll(
                () -> assertThat(XiniQuantity.of(angle, 90, "deg").text()).isEqualTo("90deg"),
                () -> assertThat(XiniQuantity.of(angle, 1, "deg").toString()).isEqualTo("1deg"),
                () -> assertThat(XiniQuantity.of(angle, 1, "deg").unit().name()).isEqualTo("deg"),
                () -> assertThat(XiniQuantity.parse(angle, "90deg").text()).isEqualTo("90deg"),
                () -> assertThat(XiniQuantity.of(mass, 2, "lb").text()).isEqualTo("2lb"),
                () -> assertThat(XiniQuantity.parse(mass, "2lb").text()).isEqualTo("2lb"),
                () -> assertThat(XiniQuantity.tryParse(mass, "1000g").text()).isEqualTo("1000g"),
                () -> assertThat(new XiniValue.Quantity(XiniQuantity.of(mass, 907_184_740L), "2lb").value().text())
                        .isEqualTo("2lb"),
                () -> assertThat(XiniQuantity.of(length, 1, "m").text()).isEqualTo("1m"),
                () -> assertThat(XiniQuantity.of(length, 10, "inch").text()).isEqualTo("10inch"),
                () -> assertThat(XiniQuantity.of(length, 254, "mm").text()).isEqualTo("254mm"),
                () -> assertThat(XiniQuantity.of(length, 0, "inch").text()).isEqualTo("0inch"),
                () -> assertThat(XiniQuantity.parse(length, "1ft2inch").text()).isEqualTo("1ft2inch"),
                () -> assertThat(XiniQuantity.parse(length, "1.5ft").text()).isEqualTo("1.5ft"),
                () -> assertThat(XiniQuantity.parse(mass, "1.50kg").text()).isEqualTo("1.5kg"),
                () -> assertThat(XiniQuantity.parse(length, "1m1inch").text()).isEqualTo("1m1inch"),
                () -> assertThat(new XiniValue.Quantity(XiniQuantity.of(length, 1_016_000_000L), "1ft2inch").value()
                        .text()).isEqualTo("3ft4inch"),
                () -> assertThat(new XiniValue.Quantity(XiniQuantity.of(length, 1_000_000_000L), "1ft").value()
                        .text()).isEqualTo("1m"));
    }

    @Test
    @DisplayName("a count without a written unit prints in the largest exact unit")
    void printsTheLargestExactUnitWithoutAWrittenOne() {
        final XiniType length = length();
        final XiniQuantity inches = XiniQuantity.of(length, 10, "inch");
        assertAll(
                () -> assertThat(XiniQuantity.of(mass(), 907_184_740L).text()).isEqualTo("2lb"),
                () -> assertThat(XiniQuantity.of(angle(), 324_000).text()).isEqualTo("90deg"),
                () -> assertThat(XiniQuantity.of(length, 254_000_000L).text()).isEqualTo("10inch"),
                () -> assertThat(inches.withCount(1_000_000_000L).text()).isEqualTo("1m"),
                () -> assertThat(XiniQuantity.of(length, 0).text()).isEqualTo("0nm"),
                () -> assertThat(inches).isEqualTo(XiniQuantity.of(length, 254, "mm"))
                        .hasSameHashCodeAs(XiniQuantity.of(length, 254, "mm")));
    }

    @Test
    @DisplayName("the amount is readable in the largest written unit, else exact in the unit of the text")
    void amountInOneUnit() {
        final XiniType length = length();
        final XiniType mass = mass();
        assertAll(
                () -> assertAmount(XiniQuantity.parse(length, "254mm"), "254", "mm"),
                () -> assertAmount(XiniQuantity.parse(mass, "1.5kg"), "1.5", "kg"),
                () -> assertAmount(XiniQuantity.parse(length, "1.5ft"), "1.5", "ft"),
                () -> assertAmount(XiniQuantity.parse(length, "1ft2inch"), "14", "inch"),
                () -> assertAmount(XiniQuantity.parse(ticks(), "1minute30sec"), "1.5", "minute"),
                () -> assertAmount(XiniQuantity.parse(length, "1m1inch"), "1025400000", "nm"),
                () -> assertAmount(XiniQuantity.parse(length, "1m1mm"), "1.001", "m"),
                () -> assertAmount(XiniQuantity.parse(mass, "1.2345kg"), "1.2345", "kg"),
                () -> assertAmount(XiniQuantity.parse(mass, "1.50kg"), "1.5", "kg"),
                () -> assertAmount(XiniQuantity.parse(ticks(), "0sec"), "0", "sec"),
                () -> assertAmount(XiniQuantity.parse(ticks(), "-1.5minute"), "-1.5", "minute"),
                () -> assertAmount(XiniQuantity.of(length, 10, "inch"), "10", "inch"),
                () -> assertAmount(new XiniValue.Quantity(XiniQuantity.of(mass, 1_500_000_000L), "1.5kg").value(),
                        "1.5", "kg"),
                () -> assertAmount(XiniQuantity.of(length, 254_000_000L), "10", "inch"),
                () -> assertAmount(XiniQuantity.of(length, 0), "0", "nm"),
                () -> assertAmount(XiniQuantity.of(ticks(), -5), "-5", "t"),
                () -> assertAmount(XiniQuantity.parse(length, "1.5ft").withCount(1_000_000_000L), "1", "m"));
    }

    @Test
    @DisplayName("the largest written unit with a readable amount wins, else the unit of the text")
    void amountFallsBackWhenTheDecimalDoesNotEnd() {
        final XiniType thirds = XiniType.quantity("Thirds", XiniType.LONG,
                List.of(XiniUnit.of("p", 1), XiniUnit.of("q", 3), XiniUnit.of("r", 10)));
        assertAll(
                () -> assertAmount(XiniQuantity.parse(thirds, "1r1q"), "1.3", "r"),
                () -> assertAmount(XiniQuantity.parse(thirds, "1r2p"), "1.2", "r"),
                () -> assertAmount(XiniQuantity.parse(thirds, "1r").withCount(1), "1", "p"),
                () -> assertAmount(XiniQuantity.parse(thirds, "1q"), "1", "q"),
                () -> assertAmount(XiniQuantity.parse(thirds, "1q").withCount(4), "4", "p"),
                () -> assertThat(XiniQuantity.parse(thirds, "1r1q").text()).isEqualTo("1r1q"),
                () -> assertThat(XiniQuantity.parse(thirds, "1q").withCount(4).text()).isEqualTo("4p"));
    }

    @Test
    @DisplayName("the amount of an unsigned 64-bit maximum keeps every digit")
    void amountOfUnsignedMaximum() {
        final XiniType type = XiniType.quantity("Count", XiniType.sized(64, false),
                List.of(XiniUnit.of("c", 1), XiniUnit.of("dozen", 12)));
        assertAmount(XiniQuantity.of(type, new BigInteger("18446744073709551615")), "18446744073709551615", "c");
    }

    @Test
    @DisplayName("the amount and the literal name the same unit for zero and for a compound with a zero part")
    void amountAndTextNameTheSameUnits() {
        final XiniType mass = mass();
        assertAll(
                () -> assertThat(XiniQuantity.parse(ticks(), "0minute0sec").text()).isEqualTo("0sec"),
                () -> assertAmount(XiniQuantity.parse(ticks(), "0minute0sec"), "0", "sec"),
                () -> assertAmount(XiniQuantity.parse(ticks(), "0minute"), "0", "minute"),
                () -> assertThat(XiniQuantity.parse(mass, "0kg0g").text()).isEqualTo("0g"),
                () -> assertAmount(XiniQuantity.parse(mass, "0kg0g"), "0", "g"),
                () -> assertThat(XiniQuantity.parse(mass, "1kg0g2mg").text()).isEqualTo("1kg2mg"),
                () -> assertAmount(XiniQuantity.parse(mass, "1kg0g2mg"), "1000002", "mg"),
                () -> assertAmount(XiniQuantity.parse(mass, "1kg2mg"), "1000002", "mg"),
                () -> assertThat(XiniQuantity.parse(mass, "0kg500g").text()).isEqualTo("500g"),
                () -> assertAmount(XiniQuantity.parse(mass, "0kg500g"), "500", "g"),
                () -> assertAmount(XiniQuantity.parse(mass, "1kg0g"), "1", "kg"),
                () -> assertAmount(XiniQuantity.parse(mass, "-1kg0g2mg"), "-1000002", "mg"));
    }

    @Test
    @DisplayName("a literal that is printed and read again has the same literal and the same amount")
    void theLiteralReadAgainGivesTheSameAmount() {
        final XiniType coarse = XiniType.quantity("Coarse", XiniType.LONG, List.of(XiniUnit.of("p", 1),
                XiniUnit.of("q", 3), XiniUnit.of("r", 10), XiniUnit.of("big", 100_000)));
        final List<String> masses = List.of("1kg0g2mg", "0kg0g", "0kg", "1.5kg", "1.2345kg", "1.50kg", "0.5kg",
                "0.0005kg", "1kg500g", "1kg0.5g", "1kg500.0000g", "1lb", "1lb1g", "-1kg0g2mg", "1_000kg", "0lb0ug",
                "2kg0g0mg0ug", "1g1ug", "1500.250g");
        final List<String> coarses = List.of("1big1.0000r", "1big0r1p", "1r1q", "1r2p", "0big0q", "1big0.3r",
                "1q1p", "0.1r", "1.00000big");
        assertAll(
                () -> assertThat(masses).allSatisfy(literal -> assertStable(mass(), literal)),
                () -> assertThat(coarses).allSatisfy(literal -> assertStable(coarse, literal)),
                () -> assertAmount(XiniQuantity.parse(coarse, "1big1.0000r"), "10001", "r"));
    }

    /**
     * Asserts that the literal of a parsed quantity reads back with the same literal and the same amount.
     */
    private static void assertStable(@NotNull final XiniType type, @NotNull final String literal) {
        final XiniQuantity first = XiniQuantity.parse(type, literal);
        final XiniQuantity again = XiniQuantity.parse(type, first.text());
        assertAll(literal,
                () -> assertThat(again).isEqualTo(first),
                () -> assertThat(again.text()).isEqualTo(first.text()),
                () -> assertThat(again.amount()).isEqualTo(first.amount()));
    }

    @Test
    @DisplayName("an amount strips trailing zeros, so equal numbers in one unit are equal amounts")
    void amountsAreEqualByNumber() {
        final XiniQuantity.Amount amount = new XiniQuantity.Amount(new BigDecimal("1.50"), "kg");
        assertAll(
                () -> assertThat(amount).isEqualTo(new XiniQuantity.Amount(new BigDecimal("1.5"), "kg"))
                        .hasSameHashCodeAs(new XiniQuantity.Amount(new BigDecimal("1.5"), "kg")),
                () -> assertThat(amount.value().scale()).isEqualTo(1),
                () -> assertThat(new XiniQuantity.Amount(new BigDecimal("2E+3"), "g").value().toString())
                        .isEqualTo("2000"),
                () -> assertThat(new XiniQuantity.Amount(new BigDecimal("0.000"), "g"))
                        .isEqualTo(new XiniQuantity.Amount(BigDecimal.ZERO, "g")),
                () -> assertThat(new XiniQuantity.Amount(new BigDecimal("0E+5"), "g").value().scale()).isZero(),
                () -> assertThat(amount).isNotEqualTo(new XiniQuantity.Amount(new BigDecimal("1.5"), "g")),
                () -> assertThat(amount).isNotEqualTo(new XiniQuantity.Amount(new BigDecimal("1.51"), "kg")),
                () -> assertThat(XiniQuantity.parse(mass(), "1.50kg").amount()).isEqualTo(amount),
                () -> assertThatNullPointerException().isThrownBy(() -> new XiniQuantity.Amount(null, "kg")),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new XiniQuantity.Amount(BigDecimal.ONE, null)));
    }

    /**
     * Asserts the plain amount and the unit name of a quantity.
     */
    private static void assertAmount(@NotNull final XiniQuantity quantity, @NotNull final String amount,
                                     @NotNull final String unit) {
        assertAll(
                () -> assertThat(quantity.amount().value().toPlainString()).isEqualTo(amount),
                () -> assertThat(quantity.amount().unit()).isEqualTo(unit));
    }

    @Test
    @DisplayName("a size keeps the unit it was written in")
    void sizesKeepTheirWrittenUnit() {
        assertAll(
                () -> assertThat(printed("1024KB")).isEqualTo("1024KB"),
                () -> assertThat(printed("1000KiB")).isEqualTo("1000KiB"),
                () -> assertThat(printed("1000MB")).isEqualTo("1000MB"),
                () -> assertThat(printed("0KB")).isEqualTo("0KB"),
                () -> assertThat(printed("0KiB")).isEqualTo("0KiB"),
                () -> assertThat(printed("1.5KiB")).isEqualTo("1.5KiB"),
                () -> assertThat(printed("1.50MB")).isEqualTo("1.5MB"),
                () -> assertThat(LiteralClassifier.print(XiniValue.ofSize(1_024))).isEqualTo("1KiB"),
                () -> assertThat(LiteralClassifier.print(XiniValue.ofSize(2_000))).isEqualTo("2kB"));
    }

    @Test
    @DisplayName("a size gives its amount in the written unit, or in the unit its text prints")
    void sizeAmounts() {
        assertAll(
                () -> assertSizeAmount(sized("10MB"), "10", "MB"),
                () -> assertSizeAmount(sized("1.5KiB"), "1.5", "KiB"),
                () -> assertSizeAmount(sized("1.50MB"), "1.5", "MB"),
                () -> assertSizeAmount(sized("0B"), "0", "B"),
                () -> assertSizeAmount(XiniValue.ofSize(2_000), "2", "kB"),
                () -> assertSizeAmount(XiniValue.ofSize(1_536), "1536", "B"),
                () -> assertSizeAmount(XiniValue.ofSize(Long.MAX_VALUE), "9223372036854775807", "B"));
    }

    /**
     * Classifies a size literal.
     */
    @NotNull
    private static XiniValue.Size sized(@NotNull final String literal) {
        return (XiniValue.Size) LiteralClassifier.classify(literal).value();
    }

    /**
     * Asserts the plain amount and the unit name of a size.
     */
    private static void assertSizeAmount(@NotNull final XiniValue.Size size, @NotNull final String amount,
                                         @NotNull final String unit) {
        assertAll(
                () -> assertThat(size.amount().value().toPlainString()).isEqualTo(amount),
                () -> assertThat(size.amount().unit()).isEqualTo(unit));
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

    /**
     * Returns an angle type whose units are not all multiples of each other.
     */
    @NotNull
    private static XiniType angle() {
        return XiniType.quantity("Angle", XiniType.LONG, List.of(XiniUnit.of("arcsec", 1),
                XiniUnit.of("arcmin", 60), XiniUnit.of("grad", 3_240), XiniUnit.of("deg", 3_600)));
    }

    /**
     * Returns a mass type with the pound beside the metric units.
     */
    @NotNull
    private static XiniType mass() {
        return XiniType.quantity("Mass", XiniType.LONG, List.of(XiniUnit.of("ug", 1), XiniUnit.of("mg", 1_000),
                XiniUnit.of("g", 1_000_000), XiniUnit.of("kg", 1_000_000_000),
                XiniUnit.of("lb", 453_592_370)));
    }

    /**
     * Returns a length type with metric and imperial units over nanometres.
     */
    @NotNull
    private static XiniType length() {
        return XiniType.quantity("Length", XiniType.LONG, List.of(XiniUnit.of("nm", 1),
                XiniUnit.of("mm", 1_000_000), XiniUnit.of("inch", 25_400_000), XiniUnit.of("ft", 304_800_000),
                XiniUnit.of("m", 1_000_000_000)));
    }
}
