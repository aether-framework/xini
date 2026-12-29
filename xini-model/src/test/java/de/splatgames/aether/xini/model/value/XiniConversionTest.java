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

import de.splatgames.aether.xini.model.support.ProcessorTime;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the strict conversion lattice, lenient grammar and masked outcomes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniConversionTest {

    @ParameterizedTest(name = "{0} declared {1} as {2} is {3}")
    @MethodSource("strictRows")
    @DisplayName("strict conversion matches every scalar lattice cell")
    void strictMatrix(@NotNull final String source, @NotNull final String declared,
                      @NotNull final String requested, @NotNull final String expected) {
        final XiniValue value = stored(source, declared);
        final XiniType type = java.util.Objects.requireNonNull(XiniType.builtIn(requested), "requested type");

        assertThat(render(XiniConversion.convert(value, type))).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} declared {1} as {2}: strict {3}, lenient {4}")
    @MethodSource("lenientRows")
    @DisplayName("lenient conversion matches the committed scalar grammar table")
    void lenientMatrix(@NotNull final String source, @NotNull final String declared,
                       @NotNull final String requested, @NotNull final String strict,
                       @NotNull final String lenient) {
        final XiniValue value = stored(source.replace("\\t", "\t"), declared);
        final XiniType type = java.util.Objects.requireNonNull(XiniType.builtIn(requested), "requested type");

        assertAll(
                () -> assertThat(render(XiniConversion.convert(value, type))).isEqualTo(strict),
                () -> assertThat(render(XiniConversion.convertLenient(value, type))).isEqualTo(lenient));
    }

    @Test
    @DisplayName("strict matrix has every cell and lenient conversion preserves every success")
    void strictMatrixShapeAndLenientSuperset() throws IOException {
        final List<String[]> rows;
        try (final Stream<String[]> stream = strictRows()) {
            rows = stream.toList();
        }

        assertThat(rows).hasSize(19 * 24);
        for (final String[] row : rows) {
            final String expected = row[3];
            if (!expected.equals("M") && !expected.equals("R")) {
                final XiniValue value = stored(row[0], row[1]);
                final XiniType type = java.util.Objects.requireNonNull(XiniType.builtIn(row[2]), "requested type");
                assertThat(XiniConversion.convertLenient(value, type))
                        .as("lenient conversion of %s as %s", row[0], row[2])
                        .isEqualTo(XiniConversion.convert(value, type));
            }
        }
    }

    @Test
    @DisplayName("conversion rejects null arguments with their parameter names")
    void nullArguments() {
        assertAll(
                () -> assertThatThrownBy(() -> XiniConversion.convert(null, XiniType.INT))
                        .isInstanceOf(NullPointerException.class).hasMessage("value"),
                () -> assertThatThrownBy(() -> XiniConversion.convert(XiniValue.of(1), null))
                        .isInstanceOf(NullPointerException.class).hasMessage("requested"),
                () -> assertThatThrownBy(() -> XiniConversion.convertLenient(null, XiniType.INT))
                        .isInstanceOf(NullPointerException.class).hasMessage("value"),
                () -> assertThatThrownBy(() -> XiniConversion.convertLenient(XiniValue.of(1), null))
                        .isInstanceOf(NullPointerException.class).hasMessage("requested"));
    }

    @Test
    @DisplayName("integer conversion fits every width and preserves prescribed carriers")
    void fitBoundaries() {
        assertAll(
                () -> assertConverted(integer("-128"), XiniType.sized(8, true), Integer.valueOf(-128)),
                () -> assertRange(integer("-129"), XiniType.sized(8, true)),
                () -> assertConverted(integer("127"), XiniType.sized(8, true), Integer.valueOf(127)),
                () -> assertRange(integer("128"), XiniType.sized(8, true)),
                () -> assertConverted(integer("-32768"), XiniType.sized(16, true), Integer.valueOf(-32_768)),
                () -> assertRange(integer("-32769"), XiniType.sized(16, true)),
                () -> assertConverted(integer("32767"), XiniType.sized(16, true), Integer.valueOf(32_767)),
                () -> assertRange(integer("32768"), XiniType.sized(16, true)),
                () -> assertConverted(integer("-2147483648"), XiniType.INT, Integer.MIN_VALUE),
                () -> assertRange(integer("-2147483649"), XiniType.INT),
                () -> assertConverted(integer("2147483647"), XiniType.INT, Integer.MAX_VALUE),
                () -> assertRange(integer("2147483648"), XiniType.INT),
                () -> assertConverted(integer("-9223372036854775808"), XiniType.LONG, Long.MIN_VALUE),
                () -> assertRange(integer("-9223372036854775809"), XiniType.LONG),
                () -> assertConverted(integer("9223372036854775807"), XiniType.LONG, Long.MAX_VALUE),
                () -> assertRange(integer("9223372036854775808"), XiniType.LONG),
                () -> assertConverted(integer("0"), XiniType.sized(8, false), Integer.valueOf(0)),
                () -> assertRange(integer("-1"), XiniType.sized(8, false)),
                () -> assertConverted(integer("255"), XiniType.sized(8, false), Integer.valueOf(255)),
                () -> assertRange(integer("256"), XiniType.sized(8, false)),
                () -> assertConverted(integer("65535"), XiniType.sized(16, false), Integer.valueOf(65_535)),
                () -> assertRange(integer("65536"), XiniType.sized(16, false)),
                () -> assertConverted(integer("4294967295"), XiniType.sized(32, false), Long.valueOf(4_294_967_295L)),
                () -> assertRange(integer("4294967296"), XiniType.sized(32, false)),
                () -> assertConverted(integer("18446744073709551615"), XiniType.sized(64, false),
                        new BigInteger("18446744073709551615")),
                () -> assertRange(integer("18446744073709551616"), XiniType.sized(64, false)),
                () -> assertConverted(integer("8080"), XiniType.INT.optional(), Integer.valueOf(8080)));
    }

    @Test
    @DisplayName("integer to binary conversion requires exact finite representation")
    void exactBoundaries() {
        final BigInteger twoTo1023 = BigInteger.ONE.shiftLeft(1_023);
        final BigInteger twoTo1024 = BigInteger.ONE.shiftLeft(1_024);
        final BigInteger twoTo127 = BigInteger.ONE.shiftLeft(127);
        final BigInteger twoTo128 = BigInteger.ONE.shiftLeft(128);

        assertAll(
                () -> assertConverted(integer("9007199254740992"), XiniType.DOUBLE, 9.007199254740992E15),
                () -> assertRange(integer("9007199254740993"), XiniType.DOUBLE),
                () -> assertConverted(integer("9007199254740994"), XiniType.DOUBLE, 9.007199254740994E15),
                () -> assertConverted(integer(Long.toString(Long.MIN_VALUE)), XiniType.DOUBLE,
                        Double.valueOf((double) Long.MIN_VALUE)),
                () -> assertRange(integer(Long.toString(Long.MAX_VALUE)), XiniType.DOUBLE),
                () -> assertRange(integer("18446744073709551615"), XiniType.DOUBLE),
                () -> assertConverted(integer(twoTo128.toString()), XiniType.DOUBLE, twoTo128.doubleValue()),
                () -> assertConverted(integer(twoTo1023.toString()), XiniType.DOUBLE, twoTo1023.doubleValue()),
                () -> assertRange(integer(twoTo1024.toString()), XiniType.DOUBLE),
                () -> assertConverted(integer("16777216"), XiniType.FLOAT, 1.6777216E7f),
                () -> assertRange(integer("16777217"), XiniType.FLOAT),
                () -> assertConverted(integer(twoTo127.toString()), XiniType.FLOAT, twoTo127.floatValue()),
                () -> assertRange(integer(twoTo128.toString()), XiniType.FLOAT),
                () -> assertThat(Double.doubleToRawLongBits((Double) converted(integer("-0"), XiniType.DOUBLE)))
                        .isZero());
    }

    @Test
    @DisplayName("adaptable real conversion rounds once from validated source text")
    void roundBoundaries() {
        final XiniValue.Real halfway = new XiniValue.Real(1.0000001788139343, XiniType.DOUBLE, true,
                "1.00000017881393432617187499");
        final XiniValue.Real underflow = (XiniValue.Real) classified("1e-50");
        final XiniValue.Real overflow = (XiniValue.Real) classified("1e39");
        final XiniValue.Real negativeZero = (XiniValue.Real) classified("-0.0");

        assertAll(
                () -> assertConverted(halfway, XiniType.FLOAT, 1.0000001f),
                () -> assertRange(underflow, XiniType.FLOAT),
                () -> assertRange(overflow, XiniType.FLOAT),
                () -> assertConverted(classified("0.1"), XiniType.FLOAT, 0.1f),
                () -> assertThat(Float.floatToRawIntBits((Float) converted(negativeZero, XiniType.FLOAT)))
                        .isEqualTo(Float.floatToRawIntBits(-0.0f)),
                () -> assertThat(XiniConversion.convert(XiniValue.of(0.1), XiniType.FLOAT))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertConverted(XiniValue.of(1.5f), XiniType.DOUBLE, 1.5),
                () -> assertConverted(classified("NaN"), XiniType.FLOAT, Float.NaN),
                () -> assertThat(XiniConversion.convert(classified("NaN"), XiniType.DECIMAL))
                        .isInstanceOf(XiniConversion.Mismatch.class));
    }

    @Test
    @DisplayName("non-finite reals preserve their declared strict width")
    void nonFiniteWidths() {
        assertAll(
                () -> assertThat(XiniConversion.convert(XiniValue.of(Double.NaN), XiniType.FLOAT))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertConverted(XiniValue.of(Float.NaN), XiniType.DOUBLE, Double.NaN),
                () -> assertThat(XiniConversion.convert(XiniValue.of(Double.POSITIVE_INFINITY), XiniType.FLOAT))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertConverted(XiniValue.of(Float.POSITIVE_INFINITY), XiniType.DOUBLE,
                        Double.POSITIVE_INFINITY),
                () -> assertThat(XiniConversion.convert(XiniValue.of(Double.NEGATIVE_INFINITY), XiniType.FLOAT))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertConverted(XiniValue.of(Float.NEGATIVE_INFINITY), XiniType.DOUBLE,
                        Double.NEGATIVE_INFINITY));
    }

    @Test
    @DisplayName("decimal conversion keeps the written digits, also for a suffixed or declared width")
    void decimals() {
        final XiniValue adaptable = classified("0.10");
        final XiniValue fixedDouble = classified("0.1D");
        final XiniValue fixedFloat = XiniValue.of(0.1f);
        final XiniValue.Real adaptableFloat = new XiniValue.Real((double) 0.1f, XiniType.FLOAT, true, "0.1");
        final XiniValue.Decimal decimal = new XiniValue.Decimal(new BigDecimal("19.90"), "19.90");

        assertAll(
                () -> assertConverted(adaptable, XiniType.DECIMAL, new BigDecimal("0.10")),
                () -> assertConverted(fixedDouble, XiniType.DECIMAL, new BigDecimal("0.1")),
                () -> assertConverted(fixedFloat, XiniType.DECIMAL, new BigDecimal("0.1")),
                () -> assertConverted(classified("0.1F"), XiniType.DECIMAL, new BigDecimal("0.1")),
                () -> assertConverted(classified("-1_000.50d"), XiniType.DECIMAL, new BigDecimal("-1000.50")),
                () -> assertConverted(XiniValue.of(0.1D), XiniType.DECIMAL, new BigDecimal("0.1")),
                () -> assertConverted(new XiniValue.Real((double) 0.1f, XiniType.FLOAT, false, "0.1"),
                        XiniType.DECIMAL, new BigDecimal("0.1")),
                () -> assertConverted(new XiniValue.Real(0.1, XiniType.DOUBLE, false, "0.10"), XiniType.DECIMAL,
                        new BigDecimal("0.10")),
                () -> assertConverted(new XiniValue.Real(5.0, XiniType.DOUBLE, false, "5"), XiniType.DECIMAL,
                        new BigDecimal("5")),
                () -> assertConverted(new XiniValue.Real(16.0, XiniType.DOUBLE, false, "0x10"), XiniType.DECIMAL,
                        new BigDecimal("16")),
                () -> assertConverted(adaptableFloat, XiniType.DECIMAL, new BigDecimal("0.1")),
                () -> assertConverted(decimal, XiniType.DOUBLE, 19.9),
                () -> assertConverted(new XiniValue.Decimal(new BigDecimal("0.00"), null), XiniType.DOUBLE, 0.0),
                () -> assertRange(new XiniValue.Decimal(new BigDecimal("1e400"), null), XiniType.DOUBLE),
                () -> assertRange(new XiniValue.Decimal(new BigDecimal("1e-400"), null), XiniType.DOUBLE),
                () -> assertRange(new XiniValue.Decimal(new BigDecimal(BigInteger.ONE, -999_999_999), null),
                        XiniType.DOUBLE),
                () -> assertConverted(classified("0xFF"), XiniType.DECIMAL, new BigDecimal("255")),
                () -> assertThat(XiniConversion.convert(decimal, XiniType.FLOAT))
                        .isInstanceOf(XiniConversion.Mismatch.class));
    }

    @Test
    @DisplayName("invalid retained real source text falls back to the stored value")
    void unvalidatedSourceText() {
        final XiniValue.Real symbol = new XiniValue.Real(0.5, XiniType.DOUBLE, true, "${HALF}");
        final XiniValue.Real different = new XiniValue.Real(0.5, XiniType.DOUBLE, true, "0.75");

        assertAll(
                () -> assertConverted(symbol, XiniType.DECIMAL, new BigDecimal("0.5")),
                () -> assertConverted(different, XiniType.DECIMAL, new BigDecimal("0.5")),
                () -> assertConverted(symbol, XiniType.FLOAT, 0.5f));
    }

    @Test
    @DisplayName("lenient conversion reads retained scalar spelling and preserves source-free fixed widths")
    void lenientConversionUsesScalarStringViews() {
        final XiniValue.Int alternateInteger = new XiniValue.Int(BigInteger.valueOf(300), XiniType.INT, true, "7");
        final XiniValue.Real alternateReal = new XiniValue.Real(1e39, XiniType.DOUBLE, true, "0.5");
        final XiniValue.Int symbolRange = new XiniValue.Int(BigInteger.valueOf(300), XiniType.INT, true, "${N}");
        final XiniValue.Int symbolBoolean = new XiniValue.Int(BigInteger.ONE, XiniType.INT, true, "${ONE}");
        final XiniValue.Int leadingZero = new XiniValue.Int(BigInteger.ONE, XiniType.INT, true, "01");
        final XiniValue.Real fixedDouble = new XiniValue.Real(1.5, XiniType.DOUBLE, false, "1.5D");
        final XiniValue.Real fixedDoubleSymbol = new XiniValue.Real(1.5, XiniType.DOUBLE, false, "${X}");
        final XiniValue.Int surrogate = new XiniValue.Int(BigInteger.valueOf(300), XiniType.INT, true, "\uD800");

        assertAll(
                () -> assertConvertedLenient(alternateInteger, XiniType.sized(8, false), Integer.valueOf(7)),
                () -> assertConvertedLenient(alternateReal, XiniType.FLOAT, 0.5f),
                () -> assertThat(XiniConversion.convertLenient(symbolRange, XiniType.sized(8, false)))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertThat(XiniConversion.convertLenient(symbolBoolean, XiniType.BOOLEAN))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertThat(XiniConversion.convertLenient(leadingZero, XiniType.BOOLEAN))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertThat(XiniConversion.convertLenient(surrogate, XiniType.CHAR))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertThat(XiniConversion.convertLenient(fixedDouble, XiniType.FLOAT))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertThat(XiniConversion.convertLenient(fixedDoubleSymbol, XiniType.FLOAT))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertThat(XiniConversion.convertLenient(XiniValue.of(1.5), XiniType.FLOAT))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertThat(XiniConversion.convertLenient(XiniValue.of(Double.NaN), XiniType.FLOAT))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertThat(XiniConversion.convertLenient(XiniValue.of(1L), XiniType.BOOLEAN))
                        .isInstanceOf(XiniConversion.Unparsable.class));
    }

    @Test
    @DisplayName("text character typed and temporal values follow their exact strict rows")
    void textTypedAndTemporal() {
        final XiniValue emoji = XiniValue.of("\uD83D\uDE00");
        final XiniValue combining = XiniValue.of("e\u0301");
        final XiniValue.Typed path = new XiniValue.Typed(XiniType.PATH, "C:\\x", "\"C:\\\\x\"");
        final XiniValue date = XiniValue.of(LocalDate.of(2026, 10, 6));
        final XiniValue time = XiniValue.of(LocalTime.of(12, 30));
        final XiniValue dateTime = XiniValue.of(LocalDateTime.of(2026, 10, 6, 12, 30));
        final XiniValue offsetDateTime = XiniValue.of(OffsetDateTime.parse("2026-10-06T12:30:15Z"));

        assertAll(
                () -> assertConverted(emoji, XiniType.CHAR, "\uD83D\uDE00"),
                () -> assertThat(XiniConversion.convert(combining, XiniType.CHAR))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertThat(XiniConversion.convert(XiniValue.of(""), XiniType.CHAR))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertConverted(XiniValue.ofChar(','), XiniType.STRING, ","),
                () -> assertConverted(path, XiniType.STRING, "C:\\x"),
                () -> assertConverted(path, XiniType.PATH, "C:\\x"),
                () -> assertThat(XiniConversion.convert(path, XiniType.URI))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertConverted(date, XiniType.DATE, LocalDate.of(2026, 10, 6)),
                () -> assertConverted(time, XiniType.TIME, LocalTime.of(12, 30)),
                () -> assertConverted(dateTime, XiniType.DATETIME,
                        LocalDateTime.of(2026, 10, 6, 12, 30)),
                () -> assertConverted(offsetDateTime, XiniType.OFFSET_DATETIME,
                        OffsetDateTime.parse("2026-10-06T12:30:15Z")),
                () -> assertThat(XiniConversion.convert(date, XiniType.DATETIME))
                        .isInstanceOf(XiniConversion.Mismatch.class));
    }

    @Test
    @DisplayName("duration period size and struct values preserve their nominal strict kinds")
    void unitScalarsAndStructs() {
        final XiniValue duration = classified("30s");
        final XiniValue period = classified("P1D");
        final XiniValue size = classified("512MiB");
        final XiniType pair = XiniType.named("Pair");
        final XiniValue.Struct struct = new XiniValue.Struct(pair, "Pair", List.of(XiniValue.of(1)));

        assertAll(
                () -> assertConverted(duration, XiniType.DURATION, Duration.ofSeconds(30)),
                () -> assertThat(XiniConversion.convert(duration, XiniType.SIZE))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertConverted(period, XiniType.PERIOD, Period.ofDays(1)),
                () -> assertConverted(size, XiniType.SIZE, Long.valueOf(536_870_912L)),
                () -> assertThat(XiniConversion.convert(size, XiniType.LONG))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertConverted(struct, pair, struct),
                () -> assertConverted(struct, XiniType.STRING, struct.text()),
                () -> assertThat(XiniConversion.convert(struct, XiniType.named("Other")))
                        .isInstanceOf(XiniConversion.Mismatch.class));
    }

    @Test
    @DisplayName("composites convert iteratively in source order and identify first failure")
    void composites() {
        final XiniValue.ListValue list = new XiniValue.ListValue(List.of(classified("1"), classified("300")),
                XiniType.listOf(XiniType.INT), null);
        final LinkedHashMap<String, XiniValue> values = new LinkedHashMap<>();
        values.put("b", classified("2"));
        values.put("a", classified("1"));
        final XiniValue.MapValue map = new XiniValue.MapValue(values, XiniType.mapOf(XiniType.INT), null);
        final XiniConversion.OutOfRange failure = (XiniConversion.OutOfRange) XiniConversion.convert(list,
                XiniType.listOf(XiniType.sized(8, false)));
        final Object convertedMap = converted(map, XiniType.mapOf(XiniType.LONG));
        final XiniValue.ListValue empty = new XiniValue.ListValue(List.of(),
                XiniType.listOf(XiniType.STRING), null);

        assertAll(
                () -> assertThat(failure.at()).isEqualTo("[1]"),
                () -> assertThat(failure.value()).isSameAs(list.elements().get(1)),
                () -> assertThat(failure.requested()).isEqualTo(XiniType.sized(8, false)),
                () -> assertThat(convertedMap).isEqualTo(Map.of("b", 2L, "a", 1L)),
                () -> assertThat(new ArrayList<>(((Map<?, ?>) convertedMap).keySet()))
                        .isEqualTo(List.of("b", "a")),
                () -> assertThatThrownBy(() -> ((Map<?, ?>) convertedMap).clear())
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(converted(empty, XiniType.listOf(XiniType.INT))).isEqualTo(List.of()),
                () -> assertThat(converted(list, XiniType.listOf(XiniType.INT.optional())))
                        .isEqualTo(List.of(1, 300)),
                () -> assertThat(XiniConversion.convert(list, XiniType.mapOf(XiniType.INT)))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertThat(XiniConversion.convert(map, XiniType.listOf(XiniType.INT)))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertThat(XiniConversion.convert(XiniValue.of(1), XiniType.listOf(XiniType.INT)))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertConverted(list, XiniType.STRING, list.text()));
    }

    @Test
    @DisplayName("failure outcomes name the non-optional requested type")
    void failuresNameNonOptionalTypes() {
        final XiniType byteType = XiniType.sized(8, false);
        final XiniValue.Int tooLarge = new XiniValue.Int(BigInteger.valueOf(300), XiniType.INT, true, "300");
        final XiniValue.Secret secret = XiniValue.secret(tooLarge);
        final XiniValue.ListValue list = new XiniValue.ListValue(List.of(tooLarge),
                XiniType.listOf(XiniType.INT), null);
        final XiniConversion.OutOfRange direct = (XiniConversion.OutOfRange) XiniConversion.convert(tooLarge,
                byteType.optional());
        final XiniConversion.OutOfRange remasked = (XiniConversion.OutOfRange) SecretPayloads.convert(secret,
                byteType.optional());
        final XiniConversion.OutOfRange element = (XiniConversion.OutOfRange) XiniConversion.convert(list,
                XiniType.listOf(byteType.optional()));

        assertAll(
                () -> assertThat(direct.requested()).isEqualTo(byteType),
                () -> assertThat(remasked.requested()).isEqualTo(byteType),
                () -> assertThat(element.requested()).isEqualTo(byteType));
    }

    @Test
    @DisplayName("nested composite failures build bounded outer-to-inner positions")
    void nestedPositions() {
        final XiniValue.ListValue innerGood = new XiniValue.ListValue(List.of(classified("1")),
                XiniType.listOf(XiniType.INT), null);
        final XiniValue.ListValue innerBad = new XiniValue.ListValue(List.of(classified("2"), classified("300")),
                XiniType.listOf(XiniType.INT), null);
        final XiniValue.ListValue outer = new XiniValue.ListValue(List.of(innerGood, innerBad),
                XiniType.listOf(innerGood.type()), null);
        final XiniConversion.OutOfRange failure = (XiniConversion.OutOfRange) XiniConversion.convert(outer,
                XiniType.listOf(XiniType.listOf(XiniType.sized(8, false))));
        final String surrogateKey = "a".repeat(63) + "\uD83D\uDE00" + "tail";
        final String sixtyFourUnitKey = "b".repeat(64);
        final String sixtyFiveUnitKey = "c".repeat(65);
        final String hundredUnitKey = "d".repeat(100);
        final XiniValue.MapValue surrogateMap = new XiniValue.MapValue(Map.of(surrogateKey, classified("300")),
                XiniType.mapOf(XiniType.INT), null);
        final XiniValue.MapValue boundaryMap = new XiniValue.MapValue(Map.of(sixtyFourUnitKey, classified("300")),
                XiniType.mapOf(XiniType.INT), null);
        final XiniValue.MapValue overBoundaryMap = new XiniValue.MapValue(Map.of(sixtyFiveUnitKey, classified("300")),
                XiniType.mapOf(XiniType.INT), null);
        final XiniValue.MapValue longMap = new XiniValue.MapValue(Map.of(hundredUnitKey, classified("300")),
                XiniType.mapOf(XiniType.INT), null);
        final XiniType byteType = XiniType.sized(8, false);
        final XiniConversion.OutOfRange surrogateFailure = (XiniConversion.OutOfRange) XiniConversion.convert(
                surrogateMap, XiniType.mapOf(byteType));
        final XiniConversion.OutOfRange boundaryFailure = (XiniConversion.OutOfRange) XiniConversion.convert(
                boundaryMap, XiniType.mapOf(byteType));
        final XiniConversion.OutOfRange overBoundaryFailure = (XiniConversion.OutOfRange) XiniConversion.convert(
                overBoundaryMap, XiniType.mapOf(byteType));
        final XiniConversion.OutOfRange longFailure = (XiniConversion.OutOfRange) XiniConversion.convert(longMap,
                XiniType.mapOf(byteType));

        assertAll(
                () -> assertThat(failure.at()).isEqualTo("[1][1]"),
                () -> assertThat(surrogateFailure.at()).isEqualTo("[\"" + "a".repeat(63) + "...\"]"),
                () -> assertThat(boundaryFailure.at()).isEqualTo("[\"" + "b".repeat(64) + "\"]"),
                () -> assertThat(overBoundaryFailure.at()).isEqualTo("[\"" + "c".repeat(64) + "...\"]"),
                () -> assertThat(longFailure.at()).isEqualTo("[\"" + "d".repeat(64) + "...\"]"));
    }

    @Test
    @DisplayName("a maximum-depth composite converts on a small stack")
    void deepNestingOnASmallStack() {
        ProcessorTime.within(Duration.ofSeconds(10), 256 * 1_024L, () -> {
            XiniValue value = XiniValue.of(1);
            XiniValue bad = classified("300");
            XiniType badRequested = XiniType.sized(8, false);
            for (int depth = 0; depth < XiniValue.MAX_DEPTH; depth++) {
                value = new XiniValue.ListValue(List.of(value), XiniType.listOf(value.type()), null);
                bad = new XiniValue.ListValue(List.of(bad), XiniType.listOf(bad.type()), null);
                badRequested = XiniType.listOf(badRequested);
            }
            assertThat(XiniConversion.convert(value, value.type())).isInstanceOf(XiniConversion.Converted.class);
            final XiniConversion.OutOfRange range = (XiniConversion.OutOfRange) XiniConversion.convert(bad,
                    badRequested);
            assertThat(range.at()).isEqualTo("[0]".repeat(XiniValue.MAX_DEPTH));
        });
    }

    @Test
    @DisplayName("scripts never convert and secret failures expose no payload position")
    void scriptsAndSecrets() {
        final XiniValue.Script script = new XiniValue.Script(ScriptText.of("marker", "test.xini", 1, 1));
        final String marker = "QZJXQZJXQZJX";
        final XiniValue.Secret text = XiniValue.secret(XiniValue.of(marker));
        final XiniValue.Secret number = XiniValue.secret(integer("300"));
        final XiniConversion.Outcome scriptString = XiniConversion.convert(script, XiniType.STRING);
        final XiniConversion.Outcome success = SecretPayloads.convert(text, XiniType.STRING);
        final XiniConversion.Outcome lenientSuccess = SecretPayloads.convertLenient(text, XiniType.STRING);
        final XiniConversion.Unparsable lenientFailure = (XiniConversion.Unparsable) SecretPayloads.convertLenient(text,
                XiniType.BOOLEAN);
        final XiniConversion.OutOfRange failed = (XiniConversion.OutOfRange) SecretPayloads.convert(number,
                XiniType.sized(8, false));
        final XiniValue.MapValue nestedMap = new XiniValue.MapValue(Map.of(marker, classified("300")),
                XiniType.mapOf(XiniType.INT), null);
        final XiniValue.Secret nested = XiniValue.secret(nestedMap);
        final XiniConversion.OutOfRange nestedFailure = (XiniConversion.OutOfRange) SecretPayloads.convert(nested,
                XiniType.mapOf(XiniType.sized(8, false)));

        assertAll(
                () -> assertThat(scriptString).isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertThat(XiniConversion.convertLenient(script, XiniType.INT))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertThat(XiniConversion.convert(script, XiniType.listOf(XiniType.STRING)))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertThat(XiniConversion.convertLenient(script, XiniType.listOf(XiniType.STRING)))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertThat(((XiniConversion.Converted) success).value()).isEqualTo(marker),
                () -> assertThat(((XiniConversion.Converted) lenientSuccess).value()).isEqualTo(marker),
                () -> assertThat(success.toString()).isEqualTo("Converted[String]"),
                () -> assertThat(lenientFailure.value()).isSameAs(text),
                () -> assertThat(lenientFailure.at()).isEmpty(),
                () -> assertThat(lenientFailure.toString()).doesNotContain(marker),
                () -> assertThat(failed.value()).isSameAs(number),
                () -> assertThat(failed.at()).isEmpty(),
                () -> assertThat(nestedFailure.value()).isSameAs(nested),
                () -> assertThat(nestedFailure.at()).isEmpty(),
                () -> assertThat(nestedFailure.toString()).doesNotContain(marker));
        for (int index = 0; index <= marker.length() - 4; index++) {
            final String window = marker.substring(index, index + 4);
            assertThat(lenientFailure.toString()).doesNotContain(window);
            assertThat(nestedFailure.toString()).doesNotContain(window);
        }
    }

    @Test
    @DisplayName("lenient booleans numbers units temporals and characters use the narrow grammar")
    void lenientScalars() {
        assertAll(
                () -> assertConvertedLenient(XiniValue.of(" Yes\t"), XiniType.BOOLEAN, true),
                () -> assertConvertedLenient(XiniValue.of(1), XiniType.BOOLEAN, true),
                () -> assertConvertedLenient(XiniValue.of("007"), XiniType.INT, Integer.valueOf(7)),
                () -> assertConvertedLenient(XiniValue.of("08.50"), XiniType.DECIMAL, new BigDecimal("8.50")),
                () -> assertConvertedLenient(XiniValue.of("30S"), XiniType.DURATION, Duration.ofSeconds(30)),
                () -> assertConvertedLenient(XiniValue.of("2024-01-02"), XiniType.DATE,
                        LocalDate.of(2024, 1, 2)),
                () -> assertConvertedLenient(XiniValue.of(" x "), XiniType.CHAR, "x"),
                () -> assertThat(XiniConversion.convertLenient(XiniValue.of("30"), XiniType.DURATION))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertThat(XiniConversion.convertLenient(XiniValue.of(".5"), XiniType.DOUBLE))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertThat(XiniConversion.convertLenient(XiniValue.of("00x1F"), XiniType.INT))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertThat(XiniConversion.convertLenient(classified("1L"), XiniType.BOOLEAN))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertThat(XiniConversion.convertLenient(XiniValue.of("falſe"), XiniType.BOOLEAN))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertThat(XiniConversion.convertLenient(XiniValue.of(" 8080"), XiniType.INT))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertConvertedLenient(XiniValue.of("1.5H"), XiniType.DURATION, Duration.ofMinutes(90)),
                () -> assertThat(XiniConversion.convertLenient(XiniValue.of("0.5ns"), XiniType.DURATION))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertConvertedLenient(XiniValue.of("1kB"), XiniType.SIZE, Long.valueOf(1_000)),
                () -> assertThat(XiniConversion.convertLenient(XiniValue.of("10KB"), XiniType.SIZE))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertConvertedLenient(XiniValue.of("P1D"), XiniType.PERIOD, Period.ofDays(1)),
                () -> assertThat(XiniConversion.convertLenient(XiniValue.of("P99999999999Y"), XiniType.PERIOD))
                        .isInstanceOf(XiniConversion.OutOfRange.class));
    }

    @Test
    @DisplayName("lenient lists and maps convert held values and never split text")
    void lenientComposites() {
        final XiniValue.ListValue values = new XiniValue.ListValue(
                List.of(XiniValue.of("yes"), XiniValue.of("On"), XiniValue.of("0")),
                XiniType.listOf(XiniType.STRING), null);
        final Object converted = convertedLenient(values, XiniType.listOf(XiniType.BOOLEAN));
        final XiniValue.ListValue bad = new XiniValue.ListValue(List.of(XiniValue.of("yes"), XiniValue.of("maybe")),
                XiniType.listOf(XiniType.STRING), null);
        final XiniConversion.Unparsable failure = (XiniConversion.Unparsable) XiniConversion.convertLenient(bad,
                XiniType.listOf(XiniType.BOOLEAN));
        final LinkedHashMap<String, XiniValue> mapValues = new LinkedHashMap<>();
        mapValues.put("enabled", XiniValue.of("yes"));
        mapValues.put("disabled", XiniValue.of("0"));
        final XiniValue.MapValue map = new XiniValue.MapValue(mapValues, XiniType.mapOf(XiniType.STRING), null);
        final Object convertedMap = convertedLenient(map, XiniType.mapOf(XiniType.BOOLEAN));

        assertAll(
                () -> assertThat(converted).isEqualTo(List.of(true, true, false)),
                () -> assertThat(convertedMap).isEqualTo(Map.of("enabled", true, "disabled", false)),
                () -> assertThat(new ArrayList<>(((Map<?, ?>) convertedMap).keySet()))
                        .isEqualTo(List.of("enabled", "disabled")),
                () -> assertThatThrownBy(() -> ((Map<?, ?>) convertedMap).clear())
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(failure.at()).isEqualTo("[1]"),
                () -> assertThat(XiniConversion.convertLenient(XiniValue.of("a,b,c"),
                        XiniType.listOf(XiniType.STRING))).isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertThat(XiniConversion.convertLenient(values, XiniType.INT))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertConvertedLenient(XiniValue.of(" "), XiniType.CHAR, " "));
    }

    @Test
    @DisplayName("quantity conversion is nominal strictly and supports lenient counts and units")
    void quantities() {
        final XiniType ticks = ticks();
        final XiniType reordered = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("sec", 20), XiniUnit.of("t", 1)));
        final XiniType other = XiniType.quantity("OtherTicks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
        final XiniType small = XiniType.quantity("SmallTicks", XiniType.sized(8, false),
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 100)));
        final XiniValue quantity = XiniValue.of(XiniQuantity.of(ticks, 60));
        final XiniValue large = XiniValue.of(XiniQuantity.of(ticks, 3_000_000_000L));

        assertAll(
                () -> assertConverted(quantity, reordered, XiniQuantity.of(ticks, 60)),
                () -> assertThat(XiniConversion.convert(quantity, other))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertConvertedLenient(quantity, other, XiniQuantity.of(other, 60)),
                () -> assertThat(XiniConversion.convert(quantity, XiniType.LONG))
                        .isInstanceOf(XiniConversion.Mismatch.class),
                () -> assertConvertedLenient(quantity, XiniType.LONG, Long.valueOf(60)),
                () -> assertConvertedLenient(quantity, XiniType.INT, Integer.valueOf(60)),
                () -> assertConvertedLenient(quantity, XiniType.BIGINT, BigInteger.valueOf(60)),
                () -> assertRangeLenient(large, XiniType.INT),
                () -> assertThat(XiniConversion.convertLenient(quantity, XiniType.DOUBLE))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertConvertedLenient(XiniValue.of("2SEC"), ticks, XiniQuantity.of(ticks, 40)),
                () -> assertConvertedLenient(XiniValue.of(" 2sec "), ticks, XiniQuantity.of(ticks, 40)),
                () -> assertThat(XiniConversion.convertLenient(XiniValue.of("40"), ticks))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertThat(XiniConversion.convertLenient(XiniValue.of("40t"), XiniType.LONG))
                        .isInstanceOf(XiniConversion.Unparsable.class),
                () -> assertThat(XiniConversion.convertLenient(XiniValue.of("3sec"), small))
                        .isInstanceOf(XiniConversion.OutOfRange.class));
    }

    @Test
    @DisplayName("built-in unit names that agree under ASCII case folding name the same amount")
    void builtInUnitNamesAreUniqueWithoutCase() {
        int sharedSpellings = 0;
        for (final UnitLiterals literals : List.of(UnitLiterals.DURATION, UnitLiterals.SIZE)) {
            for (int first = 0; first < literals.units().size(); first++) {
                for (int second = first + 1; second < literals.units().size(); second++) {
                    final String firstName = literals.units().get(first);
                    final String secondName = literals.units().get(second);
                    if (asciiFold(firstName).equals(asciiFold(secondName))) {
                        sharedSpellings++;
                        assertThat(literals.factor(firstName)).as("%s and %s", firstName, secondName)
                                .isEqualTo(literals.factor(secondName));
                    }
                }
            }
        }
        assertThat(sharedSpellings).as("only kB and KB share a folded spelling").isEqualTo(1);
    }

    @Test
    @DisplayName("number digit limit accepts its boundary and rejects one more")
    void digitBound() {
        final String atLimit = "9".repeat(XiniConversion.MAX_NUMBER_DIGITS);
        final String overLimit = atLimit + "9";
        final String realAtLimit = "1." + "0".repeat(XiniConversion.MAX_NUMBER_DIGITS - 1);
        final String realOverLimit = realAtLimit + "0";
        ProcessorTime.within(Duration.ofSeconds(10), 256 * 1_024L, () -> {
            final XiniValue enormous = XiniValue.of("9".repeat(1_000_000));
            assertRangeLenient(enormous, XiniType.BIGINT);
            assertRangeLenient(enormous, XiniType.LONG);
            assertRangeLenient(enormous, XiniType.DOUBLE);
            assertRangeLenient(enormous, XiniType.DECIMAL);
        });

        assertAll(
                () -> assertThat(XiniConversion.convertLenient(XiniValue.of(atLimit), XiniType.BIGINT))
                        .isInstanceOf(XiniConversion.Converted.class),
                () -> assertRangeLenient(XiniValue.of(overLimit), XiniType.BIGINT),
                () -> assertThat(XiniConversion.convertLenient(XiniValue.of(atLimit), XiniType.DECIMAL))
                        .isInstanceOf(XiniConversion.Converted.class),
                () -> assertRangeLenient(XiniValue.of(overLimit), XiniType.DECIMAL),
                () -> assertThat(XiniConversion.convert(
                        new XiniValue.Real(1.0, XiniType.DOUBLE, true, realAtLimit), XiniType.DECIMAL))
                        .isInstanceOf(XiniConversion.Converted.class),
                () -> assertRange(new XiniValue.Real(1.0, XiniType.DOUBLE, true, realOverLimit), XiniType.DECIMAL),
                () -> assertConverted(new XiniValue.Real(1.0, XiniType.DOUBLE, true, realOverLimit),
                        XiniType.DOUBLE, 1.0));
    }

    @Test
    @DisplayName("outcome records validate components and mask converted rendering")
    void outcomeRecords() {
        final XiniValue value = XiniValue.of(1);
        final XiniConversion.Mismatch mismatch = new XiniConversion.Mismatch(value, XiniType.STRING, "");

        assertAll(
                () -> assertThat(mismatch.found()).isEqualTo(XiniType.INT),
                () -> assertThat(new XiniConversion.Converted(8080L).toString()).isEqualTo("Converted[Long]"),
                () -> assertThat(new XiniConversion.Converted(Double.NaN))
                        .isEqualTo(new XiniConversion.Converted(Double.NaN)),
                () -> assertThatThrownBy(() -> new XiniConversion.Converted(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("value"),
                () -> assertThatThrownBy(() -> new XiniConversion.Mismatch(null, XiniType.INT, ""))
                        .isInstanceOf(NullPointerException.class).hasMessage("value"),
                () -> assertThatThrownBy(() -> new XiniConversion.Mismatch(value, null, ""))
                        .isInstanceOf(NullPointerException.class).hasMessage("requested"),
                () -> assertThatThrownBy(() -> new XiniConversion.Mismatch(value, XiniType.INT, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("at"),
                () -> assertThatThrownBy(() -> new XiniConversion.OutOfRange(null, XiniType.INT, ""))
                        .isInstanceOf(NullPointerException.class).hasMessage("value"),
                () -> assertThatThrownBy(() -> new XiniConversion.OutOfRange(value, null, ""))
                        .isInstanceOf(NullPointerException.class).hasMessage("requested"),
                () -> assertThatThrownBy(() -> new XiniConversion.OutOfRange(value, XiniType.INT, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("at"),
                () -> assertThatThrownBy(() -> new XiniConversion.Unparsable(null, XiniType.INT, ""))
                        .isInstanceOf(NullPointerException.class).hasMessage("value"),
                () -> assertThatThrownBy(() -> new XiniConversion.Unparsable(value, null, ""))
                        .isInstanceOf(NullPointerException.class).hasMessage("requested"),
                () -> assertThatThrownBy(() -> new XiniConversion.Unparsable(value, XiniType.INT, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("at"));
    }

    /**
     * Supplies the complete strict conversion matrix.
     *
     * @return rows of source, declaration, requested type and expectation
     * @throws IOException if the committed table cannot be read
     */
    @NotNull
    private static Stream<String[]> strictRows() throws IOException {
        return table("strict.tsv", 5);
    }

    /**
     * Supplies the lenient conversion grammar matrix.
     *
     * @return rows of source, declaration, requested type and two expectations
     * @throws IOException if the committed table cannot be read
     */
    @NotNull
    private static Stream<String[]> lenientRows() throws IOException {
        return table("lenient.tsv", 6);
    }

    /**
     * Reads one tab-separated conversion table after its header.
     *
     * @param name resource file name
     * @param columns expected field count plus one display slot
     * @return parsed rows
     * @throws IOException if the table cannot be read
     * @throws IllegalStateException if a row has another field count
     */
    @NotNull
    private static Stream<String[]> table(@NotNull final String name, final int columns) throws IOException {
        final Path path = Path.of("src/test/resources/de/splatgames/aether/xini/model/value/conversion", name);
        final List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        final List<String[]> rows = new ArrayList<>(lines.size() - 1);
        for (int index = 1; index < lines.size(); index++) {
            final String[] fields = lines.get(index).split("\t", -1);
            if (fields.length != columns - 1) {
                throw new IllegalStateException("conversion table row " + (index + 1) + " has " + fields.length
                        + " fields, expected " + (columns - 1));
            }
            rows.add(fields);
        }
        return rows.stream();
    }

    /**
     * Builds a stored value according to a matrix declaration marker.
     *
     * @param source source text or decoded quoted content
     * @param declared declaration marker or type name
     * @return stored value
     * @throws IllegalArgumentException if the declaration marker is unsupported
     */
    @NotNull
    private static XiniValue stored(@NotNull final String source, @NotNull final String declared) {
        return switch (declared) {
            case "-" -> {
                final XiniValue value = LiteralClassifier.classify(source).value();
                yield value == null ? new XiniValue.Text(source, XiniType.STRING, source) : value;
            }
            case "\"" -> new XiniValue.Text(source, XiniType.STRING, "\"" + source + "\"");
            case "decimal" -> new XiniValue.Decimal(new BigDecimal(source), source);
            case "path" -> new XiniValue.Typed(XiniType.PATH, source, source);
            default -> throw new IllegalArgumentException("unsupported declaration " + declared);
        };
    }

    /**
     * Renders an outcome in the literal matrix vocabulary.
     *
     * @param outcome conversion outcome
     * @return carrier, mismatch, range or unparsable marker
     */
    @NotNull
    private static String render(@NotNull final XiniConversion.Outcome outcome) {
        return switch (outcome) {
            case XiniConversion.Converted converted -> converted.value().getClass().getSimpleName()
                    + ":" + converted.value();
            case XiniConversion.Mismatch ignored -> "M";
            case XiniConversion.OutOfRange ignored -> "R";
            case XiniConversion.Unparsable ignored -> "U";
        };
    }

    /**
     * Returns a classified numeric value.
     *
     * @param text literal text
     * @return typed classified value
     */
    @NotNull
    private static XiniValue classified(@NotNull final String text) {
        return java.util.Objects.requireNonNull(LiteralClassifier.classify(text).value(), "classified value");
    }

    /**
     * Builds an arbitrary-precision integer carrier from decimal text.
     *
     * @param text signed decimal text
     * @return fixed bigint value
     */
    @NotNull
    private static XiniValue.Int integer(@NotNull final String text) {
        return new XiniValue.Int(new BigInteger(text), XiniType.BIGINT, false, text);
    }

    /**
     * Returns the converted carrier or fails the test through a cast.
     *
     * @param value stored value
     * @param type requested type
     * @return converted carrier
     */
    @NotNull
    private static Object converted(@NotNull final XiniValue value, @NotNull final XiniType type) {
        return ((XiniConversion.Converted) XiniConversion.convert(value, type)).value();
    }

    /**
     * Returns the leniently converted carrier or fails the test through a cast.
     *
     * @param value stored value
     * @param type requested type
     * @return converted carrier
     */
    @NotNull
    private static Object convertedLenient(@NotNull final XiniValue value, @NotNull final XiniType type) {
        return ((XiniConversion.Converted) XiniConversion.convertLenient(value, type)).value();
    }

    /**
     * Asserts one strict converted carrier.
     *
     * @param value stored value
     * @param type requested type
     * @param expected literal expected carrier
     */
    private static void assertConverted(@NotNull final XiniValue value, @NotNull final XiniType type,
                                        @NotNull final Object expected) {
        assertThat(converted(value, type)).isEqualTo(expected);
    }

    /**
     * Asserts one lenient converted carrier.
     *
     * @param value stored value
     * @param type requested type
     * @param expected literal expected carrier
     */
    private static void assertConvertedLenient(@NotNull final XiniValue value, @NotNull final XiniType type,
                                               @NotNull final Object expected) {
        assertThat(convertedLenient(value, type)).isEqualTo(expected);
    }

    /**
     * Asserts one strict range failure.
     *
     * @param value stored value
     * @param type requested type
     */
    private static void assertRange(@NotNull final XiniValue value, @NotNull final XiniType type) {
        assertThat(XiniConversion.convert(value, type)).isInstanceOf(XiniConversion.OutOfRange.class);
    }

    /**
     * Asserts one lenient range failure.
     *
     * @param value stored value
     * @param type requested type
     */
    private static void assertRangeLenient(@NotNull final XiniValue value, @NotNull final XiniType type) {
        assertThat(XiniConversion.convertLenient(value, type)).isInstanceOf(XiniConversion.OutOfRange.class);
    }

    /**
     * Folds upper-case ASCII letters for unit-name uniqueness checks.
     *
     * @param text text to fold
     * @return text with only ASCII upper-case letters changed
     */
    @NotNull
    private static String asciiFold(@NotNull final String text) {
        final StringBuilder result = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            result.append(character >= 'A' && character <= 'Z' ? (char) (character + ('a' - 'A')) : character);
        }
        return result.toString();
    }

    /**
     * Creates the quantity type shared by quantity tests.
     *
     * @return a signed-long ticks type
     */
    @NotNull
    private static XiniType ticks() {
        return XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
    }
}
