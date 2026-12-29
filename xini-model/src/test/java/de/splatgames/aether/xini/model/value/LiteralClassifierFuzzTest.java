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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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
 * Fuzzes total classification and exact unit print/read properties with committed structural seeds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiteralClassifierFuzzTest {

    /**
     * Maximum UTF-16 units inspected in one invocation.
     */
    private static final int MAX_LENGTH = 4_096;
    /**
     * Grammar-oriented alphabet used by the structured classifier target.
     */
    @NotNull
    private static final String ALPHABET = "0123456789_+-.:eEdDfFlLxobXOBTZPYMWhminsuKGiBtruealNIy ;#";

    @FuzzTest
    @DisplayName("classification is total and printed scalar values read back")
    void classifyIsTotalAndMatchesTheReference(@NotNull final byte[] data) {
        checkClassification(structured(data));
    }

    @FuzzTest
    @DisplayName("classification is total on arbitrary UTF-8 and UTF-16 text")
    void classifyIsTotalOnArbitraryText(@NotNull final byte[] data) {
        final String utf8 = cap(new String(data, StandardCharsets.UTF_8));
        checkClassification(utf8);
        final int units = Math.min(data.length / 2, MAX_LENGTH);
        final StringBuilder utf16 = new StringBuilder(units);
        for (int index = 0; index < units; index++) {
            final int high = Byte.toUnsignedInt(data[index * 2]);
            final int low = Byte.toUnsignedInt(data[index * 2 + 1]);
            utf16.append((char) (high << 8 | low));
        }
        checkClassification(utf16.toString());
    }

    @FuzzTest
    @DisplayName("unit printers produce one exact part that reads back")
    void unitLiteralsPrintReadsBack(@NotNull final byte[] data) {
        final boolean size = data.length > 0 && (data[0] & 1) != 0;
        long bits = 0;
        for (int index = 1; index < Math.min(9, data.length); index++) {
            bits = bits << 8 | Byte.toUnsignedLong(data[index]);
        }
        final UnitLiterals literals = size ? UnitLiterals.SIZE : UnitLiterals.DURATION;
        final long count = size && bits < 0 ? -(bits + 1) : bits;
        final BigInteger exactCount = BigInteger.valueOf(count);
        final String printed = literals.print(exactCount);
        final UnitLiterals.Evaluation evaluation = literals.evaluate(printed);
        final de.splatgames.aether.xini.syntax.lex.UnitLiteralShape shape =
                de.splatgames.aether.xini.syntax.lex.UnitLiteralShape.split(printed);
        final String[] units = size
                ? new String[]{"PiB", "PB", "TiB", "TB", "GiB", "GB", "MiB", "MB", "KiB", "kB", "B"}
                : new String[]{"h", "min", "s", "ms", "us", "ns"};
        final long[] factors = size
                ? new long[]{1_125_899_906_842_624L, 1_000_000_000_000_000L, 1_099_511_627_776L,
                        1_000_000_000_000L, 1_073_741_824L, 1_000_000_000L, 1_048_576L, 1_000_000L,
                        1_024L, 1_000L, 1L}
                : new long[]{3_600_000_000_000L, 60_000_000_000L, 1_000_000_000L, 1_000_000L, 1_000L, 1L};

        assertAll(
                () -> assertThat(evaluation.outcome()).isEqualTo(UnitLiterals.Outcome.VALUE),
                () -> assertThat(evaluation.count()).isEqualTo(exactCount),
                () -> assertThat(shape).isNotNull(),
                () -> assertThat(shape).isNotNull().extracting(
                        de.splatgames.aether.xini.syntax.lex.UnitLiteralShape::size).isEqualTo(1),
                () -> assertThat(shape).isNotNull().matches(item -> !item.hasFraction(0)),
                () -> assertThat(printed).doesNotContain("."));
        final int printedUnit = List.of(units).indexOf(shape.unit(0));
        for (int index = 0; index < units.length; index++) {
            final BigInteger factor = BigInteger.valueOf(factors[index]);
            final boolean divisible = exactCount.remainder(factor).signum() == 0;
            final String inUnit = literals.print(exactCount, units[index]);
            assertThat(inUnit != null).isEqualTo(divisible);
            if (inUnit != null) {
                assertThat(literals.evaluate(inUnit).count()).isEqualTo(exactCount);
            }
            if (exactCount.signum() != 0 && index < printedUnit) {
                assertThat(divisible).isFalse();
            }
        }
    }

    @FuzzTest
    @DisplayName("compound durations sum the six units exactly")
    void compoundDurationsSumUp(@NotNull final byte[] data) {
        final String[] units = {"h", "min", "s", "ms", "us", "ns"};
        final long[] factors = {3_600_000_000_000L, 60_000_000_000L, 1_000_000_000L, 1_000_000L, 1_000L, 1L};
        final boolean negative = data.length > 12 && (data[12] & 1) != 0;
        final StringBuilder text = new StringBuilder(negative ? "-" : "");
        long expected = 0;
        for (int index = 0; index < units.length; index++) {
            final int high = index * 2 < data.length ? Byte.toUnsignedInt(data[index * 2]) : 0;
            final int low = index * 2 + 1 < data.length ? Byte.toUnsignedInt(data[index * 2 + 1]) : 0;
            final int amount = (high << 8 | low) % 1_000;
            if (amount != 0) {
                text.append(amount).append(units[index]);
                expected += amount * factors[index];
            }
        }
        if (text.length() == (negative ? 1 : 0)) {
            text.append("0ns");
        }
        if (negative) {
            expected = -expected;
        }
        final UnitLiterals.Evaluation evaluation = UnitLiterals.DURATION.evaluate(text);

        assertThat(evaluation.count()).isEqualTo(BigInteger.valueOf(expected));
    }

    @Test
    @DisplayName("named structural seeds reach the intended literal forms")
    void seedsReachTheirShapes() throws IOException {
        final Path inputRoot = Path.of("src/test/resources/de/splatgames/aether/xini/model/value",
                "LiteralClassifierFuzzTestInputs");
        final Path classificationRoot = inputRoot.resolve("classifyIsTotalAndMatchesTheReference");
        final Path unitRoot = inputRoot.resolve("unitLiteralsPrintReadsBack");
        final Path compoundRoot = inputRoot.resolve("compoundDurationsSumUp");

        assertAll(
                () -> assertThat(seedForm(classificationRoot, "empty")).isEqualTo(LiteralStyle.Form.TEXT),
                () -> assertThat(seedForm(classificationRoot, "hex-grouped")).isEqualTo(LiteralStyle.Form.INTEGER),
                () -> assertThat(seedForm(classificationRoot, "long-min")).isEqualTo(LiteralStyle.Form.INTEGER),
                () -> assertThat(seedForm(classificationRoot, "float-suffix")).isEqualTo(LiteralStyle.Form.FLOAT),
                () -> assertThat(seedForm(classificationRoot, "duration-compound"))
                        .isEqualTo(LiteralStyle.Form.DURATION),
                () -> assertThat(seedForm(classificationRoot, "size-binary")).isEqualTo(LiteralStyle.Form.SIZE),
                () -> assertThat(seedForm(classificationRoot, "period")).isEqualTo(LiteralStyle.Form.PERIOD),
                () -> assertThat(seedForm(classificationRoot, "offset-datetime"))
                        .isEqualTo(LiteralStyle.Form.OFFSET_DATETIME),
                () -> assertThat(seedForm(classificationRoot, "near-boolean")).isEqualTo(LiteralStyle.Form.TEXT),
                () -> assertThat(seedForm(classificationRoot, "out-of-range")).isEqualTo(LiteralStyle.Form.INTEGER),
                () -> assertThat(unitSeedUsesSize(unitRoot, "duration-min")).isFalse(),
                () -> assertThat(unitSeedCount(unitRoot, "duration-min")).isEqualTo(BigInteger.valueOf(Long.MIN_VALUE)),
                () -> assertThat(unitSeedUsesSize(unitRoot, "size-max")).isTrue(),
                () -> assertThat(unitSeedCount(unitRoot, "size-max")).isEqualTo(BigInteger.valueOf(Long.MAX_VALUE)),
                () -> assertThat(unitSeedUsesSize(unitRoot, "zero")).isTrue(),
                () -> assertThat(unitSeedCount(unitRoot, "zero")).isZero(),
                () -> assertThat(compoundSeedCount(compoundRoot, "all-six"))
                        .isEqualTo(BigInteger.valueOf(3_723_004_005_006L)),
                () -> assertThat(compoundSeedCount(compoundRoot, "signed"))
                        .isEqualTo(BigInteger.valueOf(-3_723_004_005_006L)));
    }

    /**
     * Maps arbitrary bytes through the grammar-oriented alphabet.
     *
     * @param data arbitrary bytes
     * @return bounded structured text
     */
    @NotNull
    private static String structured(@NotNull final byte[] data) {
        final int length = Math.min(data.length, MAX_LENGTH);
        final StringBuilder source = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            source.append(ALPHABET.charAt(Byte.toUnsignedInt(data[index]) % ALPHABET.length()));
        }
        return source.toString();
    }

    /**
     * Decodes and classifies one structured seed.
     *
     * @param root seed directory
     * @param name seed name
     * @return reached literal form
     * @throws IOException if the seed cannot be read
     */
    @NotNull
    private static LiteralStyle.Form seedForm(@NotNull final Path root, @NotNull final String name) throws IOException {
        return LiteralClassifier.classify(structured(Files.readAllBytes(root.resolve(name)))).style().form();
    }

    /**
     * Reports whether the unit-printer seed selects the size table.
     *
     * @param root target seed directory
     * @param name seed name
     * @return whether the target selects {@link UnitLiterals#SIZE}
     * @throws IOException if the seed cannot be read
     */
    private static boolean unitSeedUsesSize(@NotNull final Path root, @NotNull final String name) throws IOException {
        final byte[] data = Files.readAllBytes(root.resolve(name));
        return data.length > 0 && (data[0] & 1) != 0;
    }

    /**
     * Decodes the count supplied to the unit-printer fuzz target.
     *
     * @param root target seed directory
     * @param name seed name
     * @return decoded target count
     * @throws IOException if the seed cannot be read
     */
    @NotNull
    private static BigInteger unitSeedCount(@NotNull final Path root, @NotNull final String name) throws IOException {
        final byte[] data = Files.readAllBytes(root.resolve(name));
        final boolean size = data.length > 0 && (data[0] & 1) != 0;
        long bits = 0;
        for (int index = 1; index < Math.min(9, data.length); index++) {
            bits = bits << 8 | Byte.toUnsignedLong(data[index]);
        }
        return BigInteger.valueOf(size && bits < 0 ? -(bits + 1) : bits);
    }

    /**
     * Decodes the total supplied to the compound-duration fuzz target.
     *
     * @param root target seed directory
     * @param name seed name
     * @return decoded duration total in nanoseconds
     * @throws IOException if the seed cannot be read
     */
    @NotNull
    private static BigInteger compoundSeedCount(@NotNull final Path root,
                                                @NotNull final String name) throws IOException {
        final byte[] data = Files.readAllBytes(root.resolve(name));
        final long[] factors = {3_600_000_000_000L, 60_000_000_000L, 1_000_000_000L, 1_000_000L, 1_000L, 1L};
        long expected = 0;
        for (int index = 0; index < factors.length; index++) {
            final int high = index * 2 < data.length ? Byte.toUnsignedInt(data[index * 2]) : 0;
            final int low = index * 2 + 1 < data.length ? Byte.toUnsignedInt(data[index * 2 + 1]) : 0;
            expected += ((high << 8 | low) % 1_000) * factors[index];
        }
        if (data.length > 12 && (data[12] & 1) != 0) {
            expected = -expected;
        }
        return BigInteger.valueOf(expected);
    }

    /**
     * Checks result invariants and a canonical print/read cycle.
     *
     * @param source bounded source text
     */
    private static void checkClassification(@NotNull final String source) {
        final ClassifiedLiteral literal = LiteralClassifier.classify(source);
        assertThat(literal.text()).isEqualTo(source);
        assertThat(literal.style().form()).isEqualTo(referenceForm(source));
        assertThat(literal.findings()).hasSizeLessThanOrEqualTo(1);
        if (literal.style().form() == LiteralStyle.Form.INTEGER) {
            final BigInteger expected = referenceIntegerValue(source);
            if (expected == null) {
                assertThat(literal.value()).isNull();
            } else {
                assertThat(literal.value()).isInstanceOf(XiniValue.Int.class);
                assertThat(((XiniValue.Int) literal.value()).value()).isEqualTo(expected);
            }
        }
        if (literal.value() == null) {
            assertThat(literal.isText()).isTrue();
            return;
        }
        final XiniValue value = literal.value();
        assertThat(value).isNotNull();
        assertThat(value.sourceText()).isEqualTo(source);
        assertThat(value.text()).isEqualTo(source);
        final @Nullable String printed = LiteralClassifier.print(value);
        assertThat(printed).isNotNull();
        if (printed == null) {
            throw new AssertionError("print must return a literal for every classified scalar");
        }
        final XiniValue read = LiteralClassifier.classify(printed).value();
        assertThat(read).isNotNull();
        assertThat(sameCarrier(value, read)).isTrue();
        final boolean floatSpecial = value instanceof XiniValue.Real real
                && real.type().equals(de.splatgames.aether.xini.model.type.XiniType.FLOAT)
                && !Double.isFinite(real.value());
        if (!floatSpecial) {
            assertThat(read.type()).isEqualTo(value.type());
        }
        assertThat(LiteralClassifier.print(read)).isEqualTo(printed);
    }

    /**
     * Classifies grammar shape independently with character loops only.
     *
     * @param text complete candidate text
     * @return the first complete grammar form
     */
    @NotNull
    private static LiteralStyle.Form referenceForm(@NotNull final String text) {
        if (text.equals("true") || text.equals("false")) {
            return LiteralStyle.Form.BOOLEAN;
        }
        if (integerShape(text)) {
            return LiteralStyle.Form.INTEGER;
        }
        if (realShape(text)) {
            return LiteralStyle.Form.FLOAT;
        }
        final LiteralStyle.Form unit = unitForm(text);
        if (unit != LiteralStyle.Form.TEXT) {
            return unit;
        }
        if (periodShape(text)) {
            return LiteralStyle.Form.PERIOD;
        }
        return temporalForm(text);
    }

    /**
     * Recognizes the complete integer grammar without decoding a value.
     *
     * @param text candidate text
     * @return whether the integer grammar matches
     */
    private static boolean integerShape(@NotNull final String text) {
        int start = signEnd(text);
        if (start >= text.length()) {
            return false;
        }
        int radix = 10;
        if (start + 1 < text.length() && text.charAt(start) == '0') {
            final char prefix = text.charAt(start + 1);
            if (prefix == 'x' || prefix == 'o' || prefix == 'b') {
                radix = prefix == 'x' ? 16 : prefix == 'o' ? 8 : 2;
                start += 2;
            }
        }
        int end = text.length();
        if (end > start && (text.charAt(end - 1) == 'L' || text.charAt(end - 1) == 'l')) {
            end--;
        }
        if (start >= end || !digitRun(text, start, end, radix)) {
            return false;
        }
        return radix != 10 || text.charAt(start) != '0' || digitCount(text, start, end) == 1;
    }

    /**
     * Decodes an integer shape with independent arbitrary-precision arithmetic.
     *
     * @param text validated integer shape
     * @return its inferred value, or {@code null} when it is outside the permitted range
     */
    @Nullable
    private static BigInteger referenceIntegerValue(@NotNull final String text) {
        int start = signEnd(text);
        int radix = 10;
        if (start + 1 < text.length() && text.charAt(start) == '0') {
            final char prefix = text.charAt(start + 1);
            if (prefix == 'x' || prefix == 'o' || prefix == 'b') {
                radix = prefix == 'x' ? 16 : prefix == 'o' ? 8 : 2;
                start += 2;
            }
        }
        int end = text.length();
        final boolean fixedLong = text.charAt(end - 1) == 'L' || text.charAt(end - 1) == 'l';
        if (fixedLong) {
            end--;
        }
        BigInteger magnitude = BigInteger.ZERO;
        for (int index = start; index < end; index++) {
            final char character = text.charAt(index);
            if (character != '_') {
                magnitude = magnitude.multiply(BigInteger.valueOf(radix))
                        .add(BigInteger.valueOf(asciiDigit(character)));
            }
        }
        final BigInteger value = !text.isEmpty() && text.charAt(0) == '-' ? magnitude.negate() : magnitude;
        final BigInteger minimum = BigInteger.valueOf(Long.MIN_VALUE);
        final BigInteger maximum = fixedLong ? BigInteger.valueOf(Long.MAX_VALUE)
                : BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE);
        return value.compareTo(minimum) < 0 || value.compareTo(maximum) > 0 ? null : value;
    }

    /**
     * Recognizes the complete floating-point grammar without decoding a value.
     *
     * @param text candidate text
     * @return whether the floating-point grammar matches
     */
    private static boolean realShape(@NotNull final String text) {
        final int start = signEnd(text);
        if (start >= text.length()) {
            return false;
        }
        if (text.equals("NaN") || text.equals("Infinity") || text.equals("+Infinity")
                || text.equals("-Infinity")) {
            return true;
        }
        int end = text.length();
        boolean suffix = false;
        final char last = text.charAt(end - 1);
        if (last == 'F' || last == 'f' || last == 'D' || last == 'd') {
            suffix = true;
            end--;
        }
        final int integerEnd = decimalEnd(text, start, end);
        if (integerEnd <= start || (text.charAt(start) == '0' && digitCount(text, start, integerEnd) != 1)) {
            return false;
        }
        int position = integerEnd;
        boolean fraction = false;
        if (position < end && text.charAt(position) == '.') {
            fraction = true;
            position = decimalEnd(text, position + 1, end);
            if (position < 0) {
                return false;
            }
        }
        boolean exponent = false;
        if (position < end && (text.charAt(position) == 'e' || text.charAt(position) == 'E')) {
            exponent = true;
            position++;
            if (position < end && (text.charAt(position) == '+' || text.charAt(position) == '-')) {
                position++;
            }
            position = decimalEnd(text, position, end);
            if (position < 0) {
                return false;
            }
        }
        return position == end && (fraction || exponent || suffix);
    }

    /**
     * Recognizes semantically ordered built-in unit forms.
     *
     * @param text candidate text
     * @return duration, size, or text form
     */
    @NotNull
    private static LiteralStyle.Form unitForm(@NotNull final String text) {
        final int sign = signEnd(text);
        int position = sign;
        int parts = 0;
        int previousDuration = -1;
        boolean duration = true;
        boolean size = sign == 0;
        boolean earlierFraction = false;
        while (position < text.length()) {
            final int amountStart = position;
            position = decimalEnd(text, position, text.length());
            if (position <= amountStart || (text.charAt(amountStart) == '0'
                    && digitCount(text, amountStart, position) != 1)) {
                return LiteralStyle.Form.TEXT;
            }
            boolean fraction = false;
            if (position < text.length() && text.charAt(position) == '.') {
                fraction = true;
                final int fractionStart = position + 1;
                position = decimalEnd(text, fractionStart, text.length());
                if (position <= fractionStart) {
                    return LiteralStyle.Form.TEXT;
                }
            }
            final int unitStart = position;
            while (position < text.length() && asciiLetter(text.charAt(position))) {
                position++;
            }
            if (position == unitStart) {
                return LiteralStyle.Form.TEXT;
            }
            final String name = text.substring(unitStart, position);
            final int durationIndex = List.of("h", "min", "s", "ms", "us", "ns").indexOf(name);
            duration &= durationIndex >= 0 && (parts == 0 || durationIndex > previousDuration) && !earlierFraction;
            previousDuration = durationIndex;
            size &= parts == 0 && List.of("B", "kB", "KB", "MB", "GB", "TB", "PB",
                    "KiB", "MiB", "GiB", "TiB", "PiB").contains(name);
            earlierFraction |= fraction;
            parts++;
        }
        if (parts == 0) {
            return LiteralStyle.Form.TEXT;
        }
        if (duration) {
            return LiteralStyle.Form.DURATION;
        }
        return size && parts == 1 ? LiteralStyle.Form.SIZE : LiteralStyle.Form.TEXT;
    }

    /**
     * Recognizes ordered calendar-period components without decoding them.
     *
     * @param text candidate text
     * @return whether the period grammar matches
     */
    private static boolean periodShape(@NotNull final String text) {
        int position = signEnd(text);
        if (position >= text.length() || text.charAt(position) != 'P') {
            return false;
        }
        position++;
        int previous = -1;
        int parts = 0;
        final String names = "YMWD";
        while (position < text.length()) {
            final int start = position;
            position = decimalEnd(text, position, text.length());
            if (position <= start || (text.charAt(start) == '0' && digitCount(text, start, position) != 1)
                    || position >= text.length()) {
                return false;
            }
            final int component = names.indexOf(text.charAt(position));
            if (component <= previous) {
                return false;
            }
            previous = component;
            parts++;
            position++;
        }
        return parts > 0;
    }

    /**
     * Recognizes fixed-position date and time forms without validating fields.
     *
     * @param text candidate text
     * @return the matching temporal form, or text
     */
    @NotNull
    private static LiteralStyle.Form temporalForm(@NotNull final String text) {
        if (text.length() == 10 && dateSyntax(text, 0)) {
            return LiteralStyle.Form.DATE;
        }
        if (timeSyntax(text, 0, text.length())) {
            return LiteralStyle.Form.TIME;
        }
        if (text.length() < 16 || !dateSyntax(text, 0) || text.charAt(10) != 'T') {
            return LiteralStyle.Form.TEXT;
        }
        int timeEnd = text.length();
        boolean offset = false;
        if (text.charAt(text.length() - 1) == 'Z') {
            timeEnd--;
            offset = true;
        } else if (text.length() >= 6) {
            final int offsetStart = text.length() - 6;
            final char sign = text.charAt(offsetStart);
            if ((sign == '+' || sign == '-') && digits(text, offsetStart + 1, offsetStart + 3)
                    && text.charAt(offsetStart + 3) == ':' && digits(text, offsetStart + 4, offsetStart + 6)) {
                timeEnd = offsetStart;
                offset = true;
            }
        }
        if (!timeSyntax(text, 11, timeEnd)) {
            return LiteralStyle.Form.TEXT;
        }
        return offset ? LiteralStyle.Form.OFFSET_DATETIME : LiteralStyle.Form.DATETIME;
    }

    /**
     * Scans a non-empty decimal run with single separators.
     *
     * @param text source text
     * @param start inclusive start
     * @param end exclusive bound
     * @return exclusive end, or {@code -1} for an empty or malformed run
     */
    private static int decimalEnd(@NotNull final String text, final int start, final int end) {
        int position = start;
        boolean digit = false;
        while (position < end && text.charAt(position) >= '0' && text.charAt(position) <= '9') {
            digit = true;
            position++;
            if (position < end && text.charAt(position) == '_') {
                if (position + 1 >= end || text.charAt(position + 1) < '0' || text.charAt(position + 1) > '9') {
                    return -1;
                }
                position++;
            }
        }
        return digit ? position : -1;
    }

    /**
     * Tests one complete digit run in a radix.
     *
     * @param text source text
     * @param start inclusive start
     * @param end exclusive end
     * @param radix radix
     * @return whether the complete range is valid
     */
    private static boolean digitRun(@NotNull final String text, final int start, final int end, final int radix) {
        boolean separator = false;
        for (int index = start; index < end; index++) {
            final char character = text.charAt(index);
            if (character == '_') {
                if (index == start || index + 1 == end || separator) {
                    return false;
                }
                separator = true;
            } else {
                final int digit = asciiDigit(character);
                if (digit < 0 || digit >= radix) {
                    return false;
                }
                separator = false;
            }
        }
        return !separator;
    }

    /**
     * Returns the numeric value of one ASCII hexadecimal digit.
     *
     * @param character candidate character
     * @return zero through fifteen, or {@code -1}
     */
    private static int asciiDigit(final char character) {
        if (character >= '0' && character <= '9') {
            return character - '0';
        }
        if (character >= 'a' && character <= 'f') {
            return character - 'a' + 10;
        }
        return character >= 'A' && character <= 'F' ? character - 'A' + 10 : -1;
    }

    /**
     * Counts non-separator characters in a validated digit run.
     *
     * @param text source text
     * @param start inclusive start
     * @param end exclusive end
     * @return digit count
     */
    private static int digitCount(@NotNull final String text, final int start, final int end) {
        int count = 0;
        for (int index = start; index < end; index++) {
            if (text.charAt(index) != '_') {
                count++;
            }
        }
        return count;
    }

    /**
     * Returns the offset behind an optional leading sign.
     *
     * @param text source text
     * @return zero or one
     */
    private static int signEnd(@NotNull final String text) {
        return !text.isEmpty() && (text.charAt(0) == '+' || text.charAt(0) == '-') ? 1 : 0;
    }

    /**
     * Tests fixed date punctuation and digits.
     *
     * @param text source text
     * @param start inclusive start
     * @return whether a ten-unit date shape starts there
     */
    private static boolean dateSyntax(@NotNull final String text, final int start) {
        return start + 10 <= text.length() && digits(text, start, start + 4) && text.charAt(start + 4) == '-'
                && digits(text, start + 5, start + 7) && text.charAt(start + 7) == '-'
                && digits(text, start + 8, start + 10);
    }

    /**
     * Tests fixed time punctuation and digits.
     *
     * @param text source text
     * @param start inclusive start
     * @param end exclusive end
     * @return whether the range has a complete time shape
     */
    private static boolean timeSyntax(@NotNull final String text, final int start, final int end) {
        final int length = end - start;
        if (length != 5 && length != 8 && (length < 10 || length > 18)) {
            return false;
        }
        if (!digits(text, start, start + 2) || text.charAt(start + 2) != ':'
                || !digits(text, start + 3, start + 5)) {
            return false;
        }
        if (length == 5) {
            return true;
        }
        return text.charAt(start + 5) == ':' && digits(text, start + 6, start + 8)
                && (length == 8 || (text.charAt(start + 8) == '.' && digits(text, start + 9, end)));
    }

    /**
     * Tests whether a range consists of ASCII digits.
     *
     * @param text source text
     * @param start inclusive start
     * @param end exclusive end
     * @return whether the non-empty range contains only digits
     */
    private static boolean digits(@NotNull final String text, final int start, final int end) {
        if (start >= end || start < 0 || end > text.length()) {
            return false;
        }
        for (int index = start; index < end; index++) {
            if (text.charAt(index) < '0' || text.charAt(index) > '9') {
                return false;
            }
        }
        return true;
    }

    /**
     * Tests whether one UTF-16 unit is an ASCII letter.
     *
     * @param character candidate unit
     * @return whether the unit is in {@code A-Z} or {@code a-z}
     */
    private static boolean asciiLetter(final char character) {
        return (character >= 'A' && character <= 'Z') || (character >= 'a' && character <= 'z');
    }

    /**
     * Compares scalar carriers while ignoring source spelling and adaptability.
     *
     * @param left first value
     * @param right second value
     * @return whether both hold the same scalar carrier
     */
    private static boolean sameCarrier(@NotNull final XiniValue left, @NotNull final XiniValue right) {
        if (left.kind() != right.kind()) {
            return false;
        }
        return switch (left) {
            case XiniValue.Bool item -> ((XiniValue.Bool) right).value() == item.value();
            case XiniValue.Int item -> ((XiniValue.Int) right).value().equals(item.value());
            case XiniValue.Real item -> Double.compare(((XiniValue.Real) right).value(), item.value()) == 0;
            case XiniValue.DurationValue item -> ((XiniValue.DurationValue) right).value().equals(item.value());
            case XiniValue.PeriodValue item -> ((XiniValue.PeriodValue) right).value().equals(item.value());
            case XiniValue.Size item -> ((XiniValue.Size) right).bytes().equals(item.bytes());
            case XiniValue.Temporal item -> ((XiniValue.Temporal) right).value().equals(item.value());
            default -> false;
        };
    }

    /**
     * Bounds decoded text without splitting a surrogate pair.
     *
     * @param text decoded text
     * @return at most {@link #MAX_LENGTH} UTF-16 units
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
