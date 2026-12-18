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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes totality, determinism and the strict-superset property of lenient conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniConversionFuzzTest {

    /**
     * Maximum text length inspected by one fuzz invocation.
     */
    private static final int MAX_LENGTH = 4_096;
    /**
     * Grammar-oriented input alphabet.
     */
    @NotNull
    private static final String ALPHABET = "0123456789_+-.:eEdDfFlLxobTZPYMWhminsuKGiBtruefalsYESONA ";
    /**
     * Built-in target types selected by the first byte.
     */
    @NotNull
    private static final List<XiniType> TYPES = List.of(
            XiniType.BOOLEAN, XiniType.sized(8, true), XiniType.sized(16, true), XiniType.INT, XiniType.LONG,
            XiniType.sized(8, false), XiniType.sized(16, false), XiniType.sized(32, false),
            XiniType.sized(64, false), XiniType.BIGINT, XiniType.FLOAT, XiniType.DOUBLE, XiniType.DECIMAL,
            XiniType.CHAR, XiniType.STRING, XiniType.DURATION, XiniType.PERIOD, XiniType.SIZE, XiniType.DATE,
            XiniType.TIME, XiniType.DATETIME, XiniType.OFFSET_DATETIME, XiniType.PATH, XiniType.URI);

    @FuzzTest
    @DisplayName("lenient conversion is total deterministic and a strict superset")
    void lenientIsTotalAndASuperset(@NotNull final byte[] data) {
        final XiniType requested = TYPES.get(data.length == 0 ? 0 : Byte.toUnsignedInt(data[0]) % TYPES.size());
        check(structured(data, 1), requested);
        check(cap(new String(data, Math.min(1, data.length), Math.max(0, data.length - 1),
                StandardCharsets.UTF_8)), requested);
    }

    @FuzzTest
    @DisplayName("lenient signed decimal integers agree with a primitive reference")
    void leniencyAgreesWithAReference(@NotNull final byte[] data) {
        final String source = decimalText(data);
        final long expected = Long.parseLong(source);
        final XiniConversion.Outcome outcome = XiniConversion.convertLenient(XiniValue.of(source), XiniType.LONG);

        assertThat(outcome).isEqualTo(new XiniConversion.Converted(expected));
    }

    @Test
    @DisplayName("committed decimal seeds reach unsigned signed and plus-prefixed leading-zero inputs")
    void decimalSeedsReachTheirNamedShapes() throws IOException {
        final Path root = Path.of("src/test/resources/de/splatgames/aether/xini/model/value/"
                + "XiniConversionFuzzTestInputs/leniencyAgreesWithAReference");
        final byte[] zeros = Files.readAllBytes(root.resolve("zeros"));
        final byte[] signedZeros = Files.readAllBytes(root.resolve("signed-zeros"));
        final byte[] plain = Files.readAllBytes(root.resolve("plain"));
        final byte[] plusZeros = Files.readAllBytes(root.resolve("plus-zeros"));

        assertAll(
                () -> assertThat(decimalText(zeros)).isEqualTo("000000"),
                () -> assertThat(decimalText(signedZeros)).isEqualTo("-000000"),
                () -> assertThat(decimalText(plain)).isEqualTo("123456789"),
                () -> assertThat(decimalText(plusZeros)).isEqualTo("+000000"));
    }

    /**
     * Checks conversion invariants for one bounded text value.
     *
     * @param source candidate text
     * @param requested target type
     */
    private static void check(@NotNull final String source, @NotNull final XiniType requested) {
        final ClassifiedLiteral literal = LiteralClassifier.classify(source);
        final XiniValue value = literal.value() == null ? XiniValue.of(source) : literal.value();
        final XiniConversion.Outcome strict = XiniConversion.convert(value, requested);
        final XiniConversion.Outcome lenient = XiniConversion.convertLenient(value, requested);

        assertThat(strict).isNotInstanceOf(XiniConversion.Unparsable.class);
        assertThat(XiniConversion.convertLenient(value, requested)).isEqualTo(lenient);
        if (strict instanceof XiniConversion.Converted) {
            assertThat(lenient).isEqualTo(strict);
        }
        if (lenient instanceof XiniConversion.Converted converted) {
            assertThat(converted.value()).isInstanceOf(carrier(requested));
        }
    }

    /**
     * Returns the Java carrier class prescribed for one built-in target type.
     *
     * @param type requested built-in type
     * @return expected carrier class
     */
    @NotNull
    private static Class<?> carrier(@NotNull final XiniType type) {
        if (type.equals(XiniType.BOOLEAN)) {
            return Boolean.class;
        }
        if (type.kind() == de.splatgames.aether.xini.model.type.XiniValueKind.INTEGER) {
            if (type.equals(XiniType.LONG) || type.equals(XiniType.sized(32, false))) {
                return Long.class;
            }
            if (type.equals(XiniType.BIGINT) || type.equals(XiniType.sized(64, false))) {
                return BigInteger.class;
            }
            return Integer.class;
        }
        if (type.equals(XiniType.FLOAT)) {
            return Float.class;
        }
        if (type.equals(XiniType.DOUBLE)) {
            return Double.class;
        }
        if (type.equals(XiniType.DECIMAL)) {
            return java.math.BigDecimal.class;
        }
        if (type.equals(XiniType.DURATION)) {
            return java.time.Duration.class;
        }
        if (type.equals(XiniType.PERIOD)) {
            return java.time.Period.class;
        }
        if (type.equals(XiniType.SIZE)) {
            return Long.class;
        }
        if (type.equals(XiniType.DATE)) {
            return java.time.LocalDate.class;
        }
        if (type.equals(XiniType.TIME)) {
            return java.time.LocalTime.class;
        }
        if (type.equals(XiniType.DATETIME)) {
            return java.time.LocalDateTime.class;
        }
        if (type.equals(XiniType.OFFSET_DATETIME)) {
            return java.time.OffsetDateTime.class;
        }
        return String.class;
    }

    /**
     * Maps fuzz bytes through the grammar-oriented alphabet.
     *
     * @param data arbitrary bytes
     * @param start first byte used as text
     * @return bounded structured text
     */
    @NotNull
    private static String structured(@NotNull final byte[] data, final int start) {
        final int length = Math.min(Math.max(0, data.length - start), MAX_LENGTH);
        final StringBuilder result = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            result.append(ALPHABET.charAt(Byte.toUnsignedInt(data[start + index]) % ALPHABET.length()));
        }
        return result.toString();
    }

    /**
     * Builds a parseable signed decimal value of at most eighteen digits.
     *
     * @param data arbitrary bytes
     * @return primitive-parseable decimal text
     */
    @NotNull
    private static String decimalText(@NotNull final byte[] data) {
        final int digits = Math.max(1, Math.min(18, data.length));
        final StringBuilder result = new StringBuilder(digits + 1);
        if (data.length > 0 && (Byte.toUnsignedInt(data[0]) & 0xc0) == 0x40) {
            result.append('-');
        } else if (data.length > 0 && (Byte.toUnsignedInt(data[0]) & 0xc0) == 0x80) {
            result.append('+');
        }
        result.append(data.length == 0 ? '0' : (char) ('0' + Byte.toUnsignedInt(data[0]) % 9));
        for (int index = 1; index < digits; index++) {
            result.append((char) ('0' + Byte.toUnsignedInt(data[index]) % 10));
        }
        return result.toString();
    }

    /**
     * Bounds UTF-8 text without splitting a surrogate pair.
     *
     * @param text decoded text
     * @return text of at most {@link #MAX_LENGTH} UTF-16 units
     */
    @NotNull
    private static String cap(@NotNull final String text) {
        if (text.length() <= MAX_LENGTH) {
            return text;
        }
        final int end = Character.isHighSurrogate(text.charAt(MAX_LENGTH - 1)) ? MAX_LENGTH - 1 : MAX_LENGTH;
        return text.substring(0, end);
    }
}
