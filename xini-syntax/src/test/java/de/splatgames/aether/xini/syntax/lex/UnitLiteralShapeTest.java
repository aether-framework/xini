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

package de.splatgames.aether.xini.syntax.lex;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies complete and prefix splitting of unit-shaped literal text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnitLiteralShapeTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("shapeCases")
    @DisplayName("complete legal shapes retain their parts and classification")
    void splitsCompleteShapes(@NotNull final String text,
                              @NotNull final UnitLiteralShape.Category category,
                              final int matchLength) {
        final UnitLiteralShape shape = UnitLiteralShape.split(text);
        assertAll(
                () -> assertThat(shape).isNotNull(),
                () -> assertThat(shape.text()).isEqualTo(text),
                () -> assertThat(shape.signed()).isEqualTo(text.startsWith("+") || text.startsWith("-")),
                () -> assertThat(shape.negative()).isEqualTo(text.startsWith("-")),
                () -> assertThat(shape.category()).isEqualTo(category),
                () -> assertThat(UnitLiteralShape.matchLength(text, 0, text.length())).isEqualTo(matchLength));
    }

    @Test
    @DisplayName("a multipart signed duration exposes exact text offsets")
    void exposesPartsAndOffsets() {
        final UnitLiteralShape shape = UnitLiteralShape.split("-1h30min");
        assertAll(
                () -> assertThat(shape.signed()).isTrue(),
                () -> assertThat(shape.negative()).isTrue(),
                () -> assertThat(shape.size()).isEqualTo(2),
                () -> assertThat(shape.amount(0)).isEqualTo("1"),
                () -> assertThat(shape.unit(0)).isEqualTo("h"),
                () -> assertThat(shape.amountStart(0)).isEqualTo(1),
                () -> assertThat(shape.unitStart(0)).isEqualTo(2),
                () -> assertThat(shape.unitEnd(0)).isEqualTo(3),
                () -> assertThat(shape.amount(1)).isEqualTo("30"),
                () -> assertThat(shape.unit(1)).isEqualTo("min"),
                () -> assertThat(shape.amountStart(1)).isEqualTo(3),
                () -> assertThat(shape.unitStart(1)).isEqualTo(5),
                () -> assertThat(shape.unitEnd(1)).isEqualTo(8),
                () -> assertThat(shape.hasFraction(0)).isFalse(),
                () -> assertThat(shape.category()).isEqualTo(UnitLiteralShape.Category.DURATION));
    }

    @Test
    @DisplayName("fractions and plus signs retain their written shape")
    void fractionsAndPlusSignsAreRetained() {
        final UnitLiteralShape shape = UnitLiteralShape.split("+1.0_5s");
        assertAll(
                () -> assertThat(shape.signed()).isTrue(),
                () -> assertThat(shape.negative()).isFalse(),
                () -> assertThat(shape.amount(0)).isEqualTo("1.0_5"),
                () -> assertThat(shape.hasFraction(0)).isTrue(),
                () -> assertThat(shape.amountStart(0)).isEqualTo(1));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidCases")
    @DisplayName("malformed complete spellings do not split")
    void rejectsMalformedCompleteShapes(@NotNull final String text, final int matchLength) {
        assertAll(
                () -> assertThat(UnitLiteralShape.split(text)).isNull(),
                () -> assertThat(UnitLiteralShape.matchLength(text, 0, text.length())).isEqualTo(matchLength));
    }

    @Test
    @DisplayName("letter runs split hexadecimal and exponent-shaped text into literal parts")
    void splitsLetterRunsWithoutClassifyingNumbers() {
        final UnitLiteralShape hexadecimal = UnitLiteralShape.split("0x1F");
        final UnitLiteralShape exponent = UnitLiteralShape.split("1e3s");
        assertAll(
                () -> assertThat(hexadecimal.size()).isEqualTo(2),
                () -> assertThat(hexadecimal.amount(0)).isEqualTo("0"),
                () -> assertThat(hexadecimal.unit(0)).isEqualTo("x"),
                () -> assertThat(hexadecimal.amount(1)).isEqualTo("1"),
                () -> assertThat(hexadecimal.unit(1)).isEqualTo("F"),
                () -> assertThat(exponent.size()).isEqualTo(2),
                () -> assertThat(exponent.amount(0)).isEqualTo("1"),
                () -> assertThat(exponent.unit(0)).isEqualTo("e"),
                () -> assertThat(exponent.amount(1)).isEqualTo("3"),
                () -> assertThat(exponent.unit(1)).isEqualTo("s"));
    }

    @Test
    @DisplayName("prefix matching is range bounded and validates its indices")
    void prefixMatchingUsesTheSelectedRange() {
        assertAll(
                () -> assertThat(UnitLiteralShape.matchLength("x30s;", 1, 4)).isEqualTo(3),
                () -> assertThatThrownBy(() -> UnitLiteralShape.matchLength("30s", -1, 3))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> UnitLiteralShape.matchLength("30s", 2, 1))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> UnitLiteralShape.matchLength("30s", 0, 4))
                        .isInstanceOf(IndexOutOfBoundsException.class));
    }

    @Test
    @DisplayName("the frozen unit sets are literal case-sensitive and unmodifiable")
    void unitSetsAreFrozen() {
        assertAll(
                () -> assertThat(UnitLiteralShape.DURATION_UNITS)
                        .containsExactly("h", "min", "s", "ms", "us", "ns"),
                () -> assertThat(UnitLiteralShape.SIZE_UNITS)
                        .containsExactly("B", "kB", "KB", "MB", "GB", "TB", "PB", "KiB", "MiB", "GiB", "TiB", "PiB"),
                () -> assertThat(UnitLiteralShape.isDurationUnit("min")).isTrue(),
                () -> assertThat(UnitLiteralShape.isDurationUnit("S")).isFalse(),
                () -> assertThat(UnitLiteralShape.isDurationUnit("Min")).isFalse(),
                () -> assertThat(UnitLiteralShape.isSizeUnit("KiB")).isTrue(),
                () -> assertThat(UnitLiteralShape.isSizeUnit("kb")).isFalse(),
                () -> assertThat(UnitLiteralShape.isSizeUnit("kB")).isTrue(),
                () -> assertThat(UnitLiteralShape.split("12kB").category()).isEqualTo(UnitLiteralShape.Category.SIZE),
                () -> assertThat(UnitLiteralShape.isSizeUnit("Kib")).isFalse(),
                () -> assertThatThrownBy(() -> UnitLiteralShape.DURATION_UNITS.add("d"))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> UnitLiteralShape.SIZE_UNITS.add("kB"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("public operations reject null and part access validates indices")
    void validatesApiArguments() {
        final UnitLiteralShape shape = UnitLiteralShape.split("30s");
        assertAll(
                () -> assertThatThrownBy(() -> UnitLiteralShape.split(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("text"),
                () -> assertThatThrownBy(() -> UnitLiteralShape.matchLength(null, 0, 0))
                        .isInstanceOf(NullPointerException.class).hasMessage("text"),
                () -> assertThatThrownBy(() -> UnitLiteralShape.isDurationUnit(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("name"),
                () -> assertThatThrownBy(() -> UnitLiteralShape.isSizeUnit(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("name"),
                () -> assertThatThrownBy(() -> shape.amount(-1)).isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> shape.unit(1)).isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> shape.hasFraction(1)).isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> shape.amountStart(1)).isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> shape.unitStart(1)).isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> shape.unitEnd(1)).isInstanceOf(IndexOutOfBoundsException.class));
    }

    @Test
    @DisplayName("splitting copies mutable character sequences")
    void splitCopiesItsInput() {
        final StringBuilder source = new StringBuilder("30s");
        final UnitLiteralShape shape = UnitLiteralShape.split(source);
        source.setCharAt(0, '4');
        assertThat(shape.text()).isEqualTo("30s");
    }

    @Test
    @DisplayName("equality hashes complete text while summaries disclose no lexeme")
    void valueMethodsPreserveEqualityAndRedactSummaries() {
        final UnitLiteralShape first = UnitLiteralShape.split("30s");
        final UnitLiteralShape equal = UnitLiteralShape.split("30s");
        final UnitLiteralShape different = UnitLiteralShape.split("40s");
        final String marker = "1".repeat(4_096) + "s";
        final UnitLiteralShape longShape = UnitLiteralShape.split(marker);
        assertAll(
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first.hashCode()).isNotEqualTo(different.hashCode()),
                () -> assertThat(first).hasToString("UnitLiteralShape[parts=1, category=DURATION]"),
                () -> assertThat(longShape.toString()).isEqualTo("UnitLiteralShape[parts=1, category=DURATION]"),
                () -> assertThat(longShape.toString()).doesNotContain(marker));
    }

    @Test
    @DisplayName("twenty thousand assembled legal shapes split into their exact parts")
    void assembledLegalShapesRoundTrip() {
        final Random random = new Random(0x58494E49L);
        for (int sample = 0; sample < 20_000; sample++) {
            final int sampleIndex = sample;
            final int count = 1 + random.nextInt(4);
            final StringBuilder text = new StringBuilder();
            final List<String> amounts = new ArrayList<>(count);
            final List<String> units = new ArrayList<>(count);
            if (random.nextBoolean()) {
                text.append(random.nextBoolean() ? '+' : '-');
            }
            for (int part = 0; part < count; part++) {
                final String amount = random.nextBoolean()
                        ? (1 + random.nextInt(9_999)) + "." + (1 + random.nextInt(999))
                        : Integer.toString(1 + random.nextInt(9_999));
                final String unit = List.of("h", "min", "s", "KB", "heart", "t").get(random.nextInt(6));
                amounts.add(amount);
                units.add(unit);
                text.append(amount).append(unit);
            }
            final String expected = text.toString();
            final UnitLiteralShape shape = UnitLiteralShape.split(expected);
            assertAll(
                    () -> assertThat(shape).as("sample %s", sampleIndex).isNotNull(),
                    () -> assertThat(shape.text()).as("sample %s", sampleIndex).isEqualTo(expected),
                    () -> assertThat(shape.size()).as("sample %s", sampleIndex).isEqualTo(count),
                    () -> assertThat(indexedAmounts(shape)).as("sample %s", sampleIndex).isEqualTo(amounts),
                    () -> assertThat(indexedUnits(shape)).as("sample %s", sampleIndex).isEqualTo(units),
                    () -> assertThat(UnitLiteralShape.split(expected.substring(0, expected.length() / 2) + "?"
                            + expected.substring(expected.length() / 2))).as("sample %s", sampleIndex).isNull());
        }
    }

    /**
     * Returns all part amounts through the public indexed accessor.
     *
     * @param shape split shape
     * @return amounts in source order
     */
    @NotNull
    private static List<String> indexedAmounts(@NotNull final UnitLiteralShape shape) {
        final List<String> amounts = new ArrayList<>(shape.size());
        for (int index = 0; index < shape.size(); index++) {
            amounts.add(shape.amount(index));
        }
        return amounts;
    }

    /**
     * Returns all part units through the public indexed accessor.
     *
     * @param shape split shape
     * @return units in source order
     */
    @NotNull
    private static List<String> indexedUnits(@NotNull final UnitLiteralShape shape) {
        final List<String> units = new ArrayList<>(shape.size());
        for (int index = 0; index < shape.size(); index++) {
            units.add(shape.unit(index));
        }
        return units;
    }

    /**
     * Supplies representative complete legal shapes and their unsigned prefix lengths.
     *
     * @return shape rows
     */
    @NotNull
    private static Stream<Arguments> shapeCases() {
        return Stream.of(
                Arguments.of("30s", UnitLiteralShape.Category.DURATION, 3),
                Arguments.of("1h30min", UnitLiteralShape.Category.DURATION, 7),
                Arguments.of("1min1h", UnitLiteralShape.Category.DURATION, 6),
                Arguments.of("-5min", UnitLiteralShape.Category.DURATION, 0),
                Arguments.of("-1_000t", UnitLiteralShape.Category.OTHER, 0),
                Arguments.of("0.5ns", UnitLiteralShape.Category.DURATION, 5),
                Arguments.of("30d", UnitLiteralShape.Category.SUFFIXED_NUMBER, 3),
                Arguments.of("42L", UnitLiteralShape.Category.SUFFIXED_NUMBER, 3),
                Arguments.of("1.5F", UnitLiteralShape.Category.SUFFIXED_NUMBER, 4),
                Arguments.of("512MiB", UnitLiteralShape.Category.SIZE, 6),
                Arguments.of("0B", UnitLiteralShape.Category.SIZE, 2),
                Arguments.of("-1KB", UnitLiteralShape.Category.SIZE, 0),
                Arguments.of("10MB5KB", UnitLiteralShape.Category.OTHER, 7),
                Arguments.of("1h10MB", UnitLiteralShape.Category.OTHER, 6),
                Arguments.of("10mb", UnitLiteralShape.Category.OTHER, 4),
                Arguments.of("1minute30sec", UnitLiteralShape.Category.OTHER, 12),
                Arguments.of("1.5minute10sec", UnitLiteralShape.Category.OTHER, 14),
                Arguments.of("30S", UnitLiteralShape.Category.OTHER, 3),
                Arguments.of("30sec", UnitLiteralShape.Category.OTHER, 5),
                Arguments.of("5m", UnitLiteralShape.Category.OTHER, 2),
                Arguments.of("60t", UnitLiteralShape.Category.OTHER, 3),
                Arguments.of("60T", UnitLiteralShape.Category.OTHER, 3),
                Arguments.of("2.5heart", UnitLiteralShape.Category.OTHER, 8),
                Arguments.of("9999999999999999999999h", UnitLiteralShape.Category.DURATION, 23),
                Arguments.of("0x1F", UnitLiteralShape.Category.OTHER, 4),
                Arguments.of("1e3s", UnitLiteralShape.Category.OTHER, 4));
    }

    /**
     * Supplies malformed complete shapes and their longest valid unsigned prefixes.
     *
     * @return malformed rows
     */
    @NotNull
    private static Stream<Arguments> invalidCases() {
        return Stream.of(
                Arguments.of("60", 0), Arguments.of("30 s", 0), Arguments.of("s", 0), Arguments.of("", 0),
                Arguments.of("-", 0), Arguments.of("--5s", 0), Arguments.of("1s ", 2), Arguments.of(" 1s", 0),
                Arguments.of("1h30", 2), Arguments.of("1e3", 2), Arguments.of("1s2", 2),
                Arguments.of("40t_x", 3), Arguments.of("40tä", 3), Arguments.of("007s", 0),
                Arguments.of("00s", 0), Arguments.of("0_1s", 0), Arguments.of("1__000t", 0),
                Arguments.of("_1t", 0), Arguments.of("1_t", 0), Arguments.of("1._5t", 0),
                Arguments.of("1.t", 0), Arguments.of("30.sec", 0), Arguments.of(".5t", 0),
                Arguments.of("1.5.2s", 0), Arguments.of("1٣s", 0), Arguments.of("１s", 0));
    }
}
