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
import de.splatgames.aether.xini.model.type.XiniValueKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies complete bare-literal classification and canonical scalar printing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiteralClassifierTest {

    @Test
    @DisplayName("null classifier and printer arguments are rejected by name")
    void rejectsNull() {
        assertAll(
                () -> assertThatThrownBy(() -> LiteralClassifier.classify(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("text"),
                () -> assertThatThrownBy(() -> LiteralClassifier.print(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("value"));
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("literalRows")
    @DisplayName("literal corpus rows classify to their written expectations")
    void literalCorpus(@NotNull final String file, @NotNull final String source, @NotNull final String kind,
                       @NotNull final String type, @NotNull final String value, @NotNull final String findings) {
        final ClassifiedLiteral literal = LiteralClassifier.classify(source);
        final String actualType = literal.value() == null ? "-"
                : (literal.value().isAdaptable() ? "~" : "") + literal.value().type().name();

        assertAll(file + ": " + source,
                () -> assertThat(literal.text()).isEqualTo(source),
                () -> assertThat(literal.kind().name().toLowerCase(Locale.ROOT)).isEqualTo(kind),
                () -> assertThat(actualType).isEqualTo(type),
                () -> assertThat(corpusValue(literal.value())).isEqualTo(value),
                () -> assertThat(corpusFindings(literal.findings())).isEqualTo(findings));
        if (literal.value() != null) {
            assertThat(literal.value().text()).isEqualTo(source);
        }
    }

    @ParameterizedTest(name = "{0} classifies as {1}")
    @CsvSource(delimiter = '|', textBlock = """
            true|BOOLEAN|boolean|true
            0xFF_FF|INTEGER|int|65535
            9223372036854775808|INTEGER|u64|9223372036854775808
            -9223372036854775808|INTEGER|long|-9223372036854775808
            1.5F|FLOAT|float|1.5
            1e1_0|FLOAT|double|1.0E10
            30s|DURATION|duration|PT30S
            512MiB|SIZE|size|536870912
            P1Y2M3D|PERIOD|period|P1Y2M3D
            2026-10-06|TEMPORAL|date|2026-10-06
            12:30:15.250|TEMPORAL|time|12:30:15.250
            2026-10-06T12:30Z|TEMPORAL|offsetdatetime|2026-10-06T12:30Z
            """)
    @DisplayName("representative complete forms retain their type and value")
    void classifiesForms(@NotNull final String source, @NotNull final XiniValueKind kind,
                         @NotNull final String type, @NotNull final String value) {
        final ClassifiedLiteral literal = LiteralClassifier.classify(source);

        assertThat(literal.value()).isNotNull();
        final XiniValue classified = literal.value();
        assertAll(
                () -> assertThat(literal.kind()).isEqualTo(kind),
                () -> assertThat(classified).isNotNull().extracting(item -> item.type().name()).isEqualTo(type),
                () -> assertThat(classified).isNotNull().extracting(item -> item.toJava().toString()).isEqualTo(value),
                () -> assertThat(classified).isNotNull().extracting(XiniValue::text).isEqualTo(source));
    }

    @ParameterizedTest(name = "{0} reports {2}")
    @CsvSource(delimiter = '|', nullValues = "<null>", textBlock = """
            18446744073709551616|INTEGER|NUMBER_OUT_OF_RANGE|an integer|<null>
            30l|INTEGER|LOWERCASE_LONG_SUFFIX|<null>|<null>
            30d|FLOAT|DOUBLE_SUFFIX_LOOKS_LIKE_UNIT|<null>|30.0
            0.5ns|DURATION|FRACTIONAL_BASE_UNIT|nanoseconds|<null>
            2026-13-45|DATE|INVALID_DATE_TIME|date|<null>
            True|TEXT|NEAR_LITERAL|a boolean|true
            10mb|TEXT|NEAR_LITERAL|a size|10MB
            ; note|TEXT|COMMENT_LIKE_VALUE|<null>|;
            """)
    @DisplayName("range validation and lints return findings as values")
    void findings(@NotNull final String source, @NotNull final LiteralStyle.Form form,
                  @NotNull final LiteralFinding.Kind kind, @Nullable final String subject,
                  @Nullable final String detail) {
        final ClassifiedLiteral literal = LiteralClassifier.classify(source);

        assertThat(literal.findings()).containsExactly(new LiteralFinding(kind, subject, detail));
        assertThat(literal.style().form()).isEqualTo(form);
    }

    @ParameterizedTest(name = "{0} remains text")
    @CsvSource(value = {"017", "01.5", ".5", "5.", "1__0", "1min1h", "1.5h30min", "-1KB", "P1D1Y",
            "12:30:15.", "falſe", "1KB", "５"})
    @DisplayName("near misses and malformed complete forms remain text")
    void malformedIsText(@NotNull final String source) {
        final ClassifiedLiteral literal = LiteralClassifier.classify(source);

        assertThat(literal.isText()).isTrue();
    }

    @Test
    @DisplayName("integer float unit period and time styles retain source observations")
    void styleTable() {
        final LiteralStyle hexadecimal = LiteralClassifier.classify("0xFF_FF").style();
        final LiteralStyle mixed = LiteralClassifier.classify("0xFf").style();
        final LiteralStyle noLetters = LiteralClassifier.classify("0x10").style();
        final LiteralStyle lower = LiteralClassifier.classify("0x00ff").style();
        final LiteralStyle groupedFour = LiteralClassifier.classify("0xFF_FFFF").style();
        final LiteralStyle shortLeadingHexadecimal = LiteralClassifier.classify("0x1_FF").style();
        final LiteralStyle decimal = LiteralClassifier.classify("1_000_000L").style();
        final LiteralStyle ungroupedDecimal = LiteralClassifier.classify("1_0").style();
        final LiteralStyle ungroupedOctal = LiteralClassifier.classify("0o7_55").style();
        final LiteralStyle binary = LiteralClassifier.classify("0b10100101_10100101").style();
        final LiteralStyle shortLeadingBinary = LiteralClassifier.classify("0b1_0000").style();
        final LiteralStyle real = LiteralClassifier.classify("1.50e3F").style();
        final LiteralStyle groupedReal = LiteralClassifier.classify("1_000.5").style();
        final LiteralStyle duration = LiteralClassifier.classify("1h30min").style();
        final LiteralStyle singleDuration = LiteralClassifier.classify("1_500ms").style();
        final LiteralStyle fractionalDuration = LiteralClassifier.classify("1.5h").style();
        final LiteralStyle fractionalNanoseconds = LiteralClassifier.classify("0.5ns").style();
        final LiteralStyle size = LiteralClassifier.classify("512MiB").style();
        final LiteralStyle period = LiteralClassifier.classify("P1Y2M").style();
        final LiteralStyle time = LiteralClassifier.classify("12:30:15.250").style();
        final LiteralStyle offset = LiteralClassifier.classify("2026-10-06T12:30:00Z").style();
        final LiteralStyle numericOffset = LiteralClassifier.classify("2026-10-06T12:30+02:00").style();
        final LiteralStyle outOfRangeInteger = LiteralClassifier.classify("99999999999999999999").style();

        assertAll(
                () -> assertThat(hexadecimal.form()).isEqualTo(LiteralStyle.Form.INTEGER),
                () -> assertThat(hexadecimal.radix()).isEqualTo(16),
                () -> assertThat(hexadecimal.digitCount()).isEqualTo(4),
                () -> assertThat(hexadecimal.digitCase()).isEqualTo(LiteralStyle.LetterCase.UPPER),
                () -> assertThat(hexadecimal.groupSize()).isEqualTo(2),
                () -> assertThat(hexadecimal.hasSeparators()).isTrue(),
                () -> assertThat(mixed.digitCase()).isEqualTo(LiteralStyle.LetterCase.MIXED),
                () -> assertThat(noLetters.digitCase()).isEqualTo(LiteralStyle.LetterCase.NONE),
                () -> assertThat(lower.digitCase()).isEqualTo(LiteralStyle.LetterCase.LOWER),
                () -> assertThat(lower.groupSize()).isZero(),
                () -> assertThat(groupedFour.groupSize()).isEqualTo(4),
                () -> assertThat(groupedFour.hasSeparators()).isTrue(),
                () -> assertThat(shortLeadingHexadecimal.groupSize()).isEqualTo(2),
                () -> assertThat(decimal.digitCount()).isEqualTo(7),
                () -> assertThat(decimal.groupSize()).isEqualTo(3),
                () -> assertThat(decimal.suffix()).isEqualTo('L'),
                () -> assertThat(ungroupedDecimal.groupSize()).isZero(),
                () -> assertThat(ungroupedOctal.groupSize()).isZero(),
                () -> assertThat(binary.groupSize()).isEqualTo(8),
                () -> assertThat(shortLeadingBinary.groupSize()).isEqualTo(4),
                () -> assertThat(LiteralClassifier.classify("-5").style().isNegative()).isTrue(),
                () -> assertThat(LiteralClassifier.classify("+5").style().hasPlusSign()).isTrue(),
                () -> assertThat(real.form()).isEqualTo(LiteralStyle.Form.FLOAT),
                () -> assertThat(real.suffix()).isEqualTo('F'),
                () -> assertThat(real.hasFraction()).isTrue(),
                () -> assertThat(real.fractionDigits()).isEqualTo(2),
                () -> assertThat(real.hasExponent()).isTrue(),
                () -> assertThat(groupedReal.groupSize()).isEqualTo(3),
                () -> assertThat(duration.partCount()).isEqualTo(2),
                () -> assertThat(duration.unit()).isNull(),
                () -> assertThat(singleDuration.partCount()).isEqualTo(1),
                () -> assertThat(singleDuration.unit()).isEqualTo("ms"),
                () -> assertThat(singleDuration.groupSize()).isEqualTo(3),
                () -> assertThat(fractionalDuration.hasFraction()).isTrue(),
                () -> assertThat(fractionalDuration.fractionDigits()).isEqualTo(1),
                () -> assertThat(fractionalNanoseconds.partCount()).isEqualTo(1),
                () -> assertThat(fractionalNanoseconds.hasFraction()).isTrue(),
                () -> assertThat(size.form()).isEqualTo(LiteralStyle.Form.SIZE),
                () -> assertThat(size.unit()).isEqualTo("MiB"),
                () -> assertThat(period.partCount()).isEqualTo(2),
                () -> assertThat(LiteralClassifier.classify("12:30").style().hasSeconds()).isFalse(),
                () -> assertThat(time.hasSeconds()).isTrue(),
                () -> assertThat(time.fractionDigits()).isEqualTo(3),
                () -> assertThat(offset.form()).isEqualTo(LiteralStyle.Form.OFFSET_DATETIME),
                () -> assertThat(offset.hasSeconds()).isTrue(),
                () -> assertThat(offset.hasZuluOffset()).isTrue(),
                () -> assertThat(numericOffset.hasZuluOffset()).isFalse(),
                () -> assertThat(outOfRangeInteger.form()).isEqualTo(LiteralStyle.Form.INTEGER),
                () -> assertThat(outOfRangeInteger.digitCount()).isEqualTo(20),
                () -> assertThat(LiteralClassifier.classify("2026-13-45").style().form())
                        .isEqualTo(LiteralStyle.Form.DATE),
                () -> assertThat(LiteralClassifier.classify("hello").style()).isSameAs(LiteralStyle.TEXT),
                () -> assertThat(LiteralClassifier.classify("True").style()).isSameAs(LiteralStyle.TEXT));
    }

    @Test
    @DisplayName("canonical printing covers every scalar form and refuses contextual values")
    void printTable() {
        assertAll(
                () -> assertThat(LiteralClassifier.print(XiniValue.of(true))).isEqualTo("true"),
                () -> assertThat(LiteralClassifier.print(XiniValue.of(5))).isEqualTo("5"),
                () -> assertThat(LiteralClassifier.print(XiniValue.of(5L))).isEqualTo("5L"),
                () -> assertThat(LiteralClassifier.print(XiniValue.of(3_000_000_000L))).isEqualTo("3000000000"),
                () -> assertThat(LiteralClassifier.print(
                        XiniValue.of(new BigInteger("18446744073709551615"))))
                        .isEqualTo("18446744073709551615"),
                () -> assertThat(LiteralClassifier.print(XiniValue.of(1e10))).isEqualTo("1.0E10"),
                () -> assertThat(LiteralClassifier.print(XiniValue.of(-0.0))).isEqualTo("-0.0"),
                () -> assertThat(LiteralClassifier.print(XiniValue.of(Double.NaN))).isEqualTo("NaN"),
                () -> assertThat(LiteralClassifier.print(XiniValue.of(Float.NaN))).isEqualTo("NaN"),
                () -> assertThat(LiteralClassifier.print(XiniValue.of(Float.NEGATIVE_INFINITY)))
                        .isEqualTo("-Infinity"),
                () -> assertThat(LiteralClassifier.print(XiniValue.of(0.1f))).isEqualTo("0.1F"),
                () -> assertThat(LiteralClassifier.print(XiniValue.of(Duration.ofMinutes(90)))).isEqualTo("90min"),
                () -> assertThat(LiteralClassifier.print(XiniValue.ofSize(1536))).isEqualTo("1536B"),
                () -> assertThat(LiteralClassifier.print(XiniValue.of(Period.ofDays(Integer.MIN_VALUE))))
                        .isEqualTo("-P2147483648D"),
                () -> assertThat(LiteralClassifier.print(XiniValue.of(LocalTime.of(12, 30)))).isEqualTo("12:30"),
                () -> assertThat(LiteralClassifier.print(XiniValue.of("x"))).isNull(),
                () -> assertThat(LiteralClassifier.print(XiniValue.of(BigDecimal.ONE))).isNull(),
                () -> assertThat(LiteralClassifier.print(XiniValue.of(List.of(XiniValue.of(1))))).isNull(),
                () -> assertThat(LiteralClassifier.print(XiniValue.of(Map.of("x", XiniValue.of(1))))).isNull(),
                () -> assertThat(LiteralClassifier.print(XiniValue.secret(XiniValue.of(5)))).isNull());
    }

    @Test
    @DisplayName("canonical printing reads source-free scalar edge values back exactly")
    void printReadsBackSourceFreeScalarEdges() {
        assertAll(
                () -> assertPrintReadsBack(XiniValue.of(Float.MIN_VALUE)),
                () -> assertPrintReadsBack(XiniValue.of(Double.MIN_VALUE)),
                () -> assertPrintReadsBack(XiniValue.of(LocalTime.of(12, 30, 15, 123_456_789))),
                () -> assertPrintReadsBack(XiniValue.of(
                        OffsetDateTime.of(2026, 10, 6, 12, 30, 15, 123_456_789, ZoneOffset.ofHours(-5)))),
                () -> assertPrintReadsBack(XiniValue.of(
                        Period.of(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE))),
                () -> assertPrintReadsBack(XiniValue.of(Duration.ofNanos(Long.MIN_VALUE))));
    }

    @Test
    @DisplayName("a million-digit integer is classified on a 256 KiB stack")
    void longDigitRunOnASmallStack() {
        ProcessorTime.within(Duration.ofSeconds(10), 256 * 1_024L, () -> {
            final ClassifiedLiteral literal = LiteralClassifier.classify("9".repeat(1_000_000));
            assertThat(literal.style().form()).isEqualTo(LiteralStyle.Form.INTEGER);
            assertThat(literal.value()).isNull();
        });
    }

    @Test
    @DisplayName("a million-digit fraction is classified on a 256 KiB stack")
    void longFractionOnASmallStack() {
        ProcessorTime.within(Duration.ofSeconds(10), 256 * 1_024L, () -> {
            final ClassifiedLiteral literal = LiteralClassifier.classify("1." + "3".repeat(1_000_000));
            assertThat(literal.value()).isNotNull();
            assertThat(((XiniValue.Real) literal.value()).value()).isEqualTo(1.3333333333333333);
        });
    }

    @Test
    @DisplayName("binary32 is rounded once from validated decimal text")
    void floatIsRoundedOnce() {
        final XiniValue.Real value = (XiniValue.Real) LiteralClassifier
                .classify("1.00000017881393432617187499F").value();

        assertThat(value.value()).isEqualTo(1.0000001192092896);
    }

    @Test
    @DisplayName("signed extremes and unsigned magnitudes use exact integer ranges")
    void integerRangeEdges() {
        assertAll(
                () -> assertThat(LiteralClassifier.classify("-9223372036854775808").value()).isNotNull(),
                () -> assertThat(LiteralClassifier.classify("-9223372036854775809").value()).isNull(),
                () -> assertThat(LiteralClassifier.classify("0xFFFFFFFFFFFFFFFF").value()).isNotNull(),
                () -> assertThat(LiteralClassifier.classify("0xFFFFFFFFFFFFFFFFL").value()).isNull(),
                () -> assertThat(LiteralClassifier.classify("18446744073709551615").value())
                        .extracting(value -> ((XiniValue.Int) value).value())
                        .isEqualTo(new BigInteger("18446744073709551615")));
    }

    /**
     * Verifies the canonical printer's carrier and type round trip for a value without source text.
     *
     * @param value source-free scalar value to print
     */
    private static void assertPrintReadsBack(@NotNull final XiniValue value) {
        final @Nullable String printed = LiteralClassifier.print(value);
        assertThat(printed).isNotNull();
        if (printed == null) {
            throw new AssertionError("print must return a literal for a scalar value");
        }
        final @Nullable XiniValue read = LiteralClassifier.classify(printed).value();
        assertThat(read).isNotNull();
        if (read == null) {
            throw new AssertionError("printed literal must classify to a value");
        }
        assertAll(
                () -> assertThat(read.type()).isEqualTo(value.type()),
                () -> assertThat(read.toJava()).isEqualTo(value.toJava()));
    }

    /**
     * Reads every committed literal table into parameterized-test rows.
     *
     * @return table name and five decoded columns
     * @throws IOException if a committed table cannot be read
     */
    @NotNull
    private static Stream<Arguments> literalRows() throws IOException {
        final Path root = Path.of("src/test/resources/de/splatgames/aether/xini/model/value/literals");
        final String[] names = {"booleans.tsv", "integers.tsv", "floats.tsv", "durations.tsv", "periods.tsv",
                "sizes.tsv", "temporals.tsv", "text.tsv", "inference.tsv"};
        final List<Arguments> rows = new ArrayList<>();
        for (final String name : names) {
            final List<String> lines = Files.readAllLines(root.resolve(name), StandardCharsets.UTF_8);
            assertThat(lines).isNotEmpty();
            assertThat(lines.getFirst()).isEqualTo("source\tkind\ttype\tvalue\tfindings");
            for (int index = 1; index < lines.size(); index++) {
                final String[] cells = lines.get(index).split("\\t", -1);
                assertThat(cells).hasSize(5);
                rows.add(Arguments.of(name, decode(cells[0]), cells[1], cells[2], cells[3], cells[4]));
            }
        }
        return rows.stream();
    }

    /**
     * Converts one typed scalar to the table's literal value column.
     *
     * @param value typed value, or {@code null} for text
     * @return the corpus spelling
     */
    @NotNull
    @SuppressWarnings("JavaPeriodGetDays")
    private static String corpusValue(@Nullable final XiniValue value) {
        if (value == null) {
            return "-";
        }
        return switch (value) {
            case XiniValue.Bool item -> Boolean.toString(item.value());
            case XiniValue.Int item -> item.value().toString();
            case XiniValue.Real item -> Double.toString(item.value());
            case XiniValue.DurationValue item -> Long.toString(item.value().toNanos());
            case XiniValue.PeriodValue item -> item.value().getYears() + "," + item.value().getMonths() + ","
                    + item.value().getDays();
            case XiniValue.Size item -> item.bytes().toString();
            case XiniValue.Temporal item -> item.value().toString();
            default -> throw new IllegalStateException("non-scalar corpus value");
        };
    }

    /**
     * Renders findings in the literal-table notation.
     *
     * @param findings findings in order
     * @return the corpus spelling
     */
    @NotNull
    private static String corpusFindings(@NotNull final List<LiteralFinding> findings) {
        if (findings.isEmpty()) {
            return "-";
        }
        final LiteralFinding finding = findings.getFirst();
        if (finding.subject() == null && finding.detail() == null) {
            return finding.kind().name();
        }
        final String subject = finding.subject() == null ? "" : finding.subject();
        final String detail = finding.detail() == null ? "" : finding.detail();
        return finding.kind().name() + "(" + subject + (finding.detail() == null ? "" : "|" + detail) + ")";
    }

    /**
     * Decodes the compact source-cell escape notation.
     *
     * @param encoded source cell
     * @return decoded Java text
     */
    @NotNull
    private static String decode(@NotNull final String encoded) {
        if (encoded.equals("<empty>")) {
            return "";
        }
        final StringBuilder result = new StringBuilder(encoded.length());
        int index = 0;
        while (index < encoded.length()) {
            final char character = encoded.charAt(index);
            if (character != '\\') {
                result.append(character);
                index++;
            } else if (index + 1 < encoded.length() && encoded.charAt(index + 1) == 't') {
                result.append('\t');
                index += 2;
            } else if (index + 5 < encoded.length() && encoded.charAt(index + 1) == 'u') {
                result.append((char) Integer.parseInt(encoded.substring(index + 2, index + 6), 16));
                index += 6;
            } else if (index + 1 < encoded.length() && encoded.charAt(index + 1) == '\\') {
                result.append('\\');
                index += 2;
            } else {
                throw new IllegalArgumentException("malformed source cell escape");
            }
        }
        return result.toString();
    }
}
