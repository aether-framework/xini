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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.value.InferredValue;
import de.splatgames.aether.xini.model.value.ValueInference;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.value.PlainValueView;
import de.splatgames.aether.xini.syntax.view.value.ValueView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes literal respelling through a fresh parse and independent value inference.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiteralRespellerFuzzTest {

    /**
     * Maximum fuzz input retained by the target.
     */
    private static final int MAX_INPUT_BYTES = 4_096;

    /**
     * Number of bytes before the old-literal and text-value payload.
     */
    private static final int HEADER_BYTES = 11;

    /**
     * Respells arbitrary old forms and checks every representable result.
     *
     * @param data fuzzed level, value and old-form bytes
     */
    @FuzzTest(maxDuration = "30s")
    void respellNeverThrowsAndReadsBack(@NotNull final FuzzedDataProvider data) {
        run(data.consumeBytes(MAX_INPUT_BYTES));
    }

    @Test
    void committedSeedsReachTheirOldForms() throws IOException {
        assertSeed("hexadecimal", "0x1F");
        assertSeed("grouped", "1_000");
        assertSeed("escaped-string", "\"a\\tb\"");
        assertSeed("raw-string", "'x'");
        assertSeed("duration", "10min");
        assertSeed("list", "[1, 2]");
    }

    /**
     * Runs one bounded encoded input.
     *
     * <p>The header chooses the language, target kind, payload split and scalar bits. The payload prefix is the old
     * literal and its suffix is a target text value, so mutations reach both syntax and value content.
     *
     * @param input encoded fuzz input
     */
    private static void run(@NotNull final byte[] input) {
        final XiniLanguage language = level(input) == XiniLevel.XINI ? XiniLanguage.xini() : XiniLanguage.ini();
        final XiniValue desired = desired(input);
        final String oldLiteral = oldLiteral(input);
        final Spelling spelling = LiteralRespeller.respell(oldLiteral, desired, language);
        if (spelling.isRepresentable()) {
            final XiniValue actual = infer(spelling, language);
            assertContent(desired, actual);
        }
        if (desired instanceof final XiniValue.Text text && text.value().length() > 8) {
            final String description = spelling.toString();
            for (int index = 0; index <= text.value().length() - 4; index++) {
                assertThat(description).doesNotContain(text.value().substring(index, index + 4));
            }
        }
    }

    /**
     * Selects a language level from the first byte.
     *
     * @param input encoded input
     * @return selected language level
     */
    @NotNull
    private static XiniLevel level(@NotNull final byte[] input) {
        return input.length > 0 && (input[0] & 1) != 0 ? XiniLevel.XINI : XiniLevel.INI;
    }

    /**
     * Builds one supported scalar target from input bytes.
     *
     * @param input encoded input
     * @return generated target value
     */
    @NotNull
    private static XiniValue desired(@NotNull final byte[] input) {
        final int kind = input.length > 1 ? Byte.toUnsignedInt(input[1]) % 5 : 0;
        final long bits = scalarBits(input);
        return switch (kind) {
            case 0 -> XiniValue.of((int) bits);
            case 1 -> XiniValue.of(bits);
            case 2 -> XiniValue.of(Double.longBitsToDouble(bits));
            case 3 -> XiniValue.of(targetText(input));
            case 4 -> XiniValue.of(Duration.ofNanos(bits));
            default -> throw new AssertionError(kind);
        };
    }

    /**
     * Decodes up to eight scalar bytes in network order.
     *
     * @param input encoded input
     * @return padded scalar bits
     */
    private static long scalarBits(@NotNull final byte[] input) {
        final byte[] padded = new byte[Long.BYTES];
        final int available = Math.max(0, Math.min(Long.BYTES, input.length - 3));
        if (available > 0) {
            System.arraycopy(input, 3, padded, 0, available);
        }
        return ByteBuffer.wrap(padded).getLong();
    }

    /**
     * Decodes the old-literal prefix of the payload.
     *
     * @param input encoded input
     * @return arbitrary old literal
     */
    @NotNull
    private static String oldLiteral(@NotNull final byte[] input) {
        final int start = Math.min(HEADER_BYTES, input.length);
        final int length = oldLiteralLength(input);
        return new String(input, start, length, StandardCharsets.UTF_8);
    }

    /**
     * Decodes the target-text suffix of the payload.
     *
     * @param input encoded input
     * @return arbitrary text target
     */
    @NotNull
    private static String targetText(@NotNull final byte[] input) {
        final int start = Math.min(HEADER_BYTES, input.length) + oldLiteralLength(input);
        return new String(input, start, input.length - start, StandardCharsets.UTF_8);
    }

    /**
     * Computes a split point inside the bounded payload.
     *
     * @param input encoded input
     * @return old-literal byte length
     */
    private static int oldLiteralLength(@NotNull final byte[] input) {
        final int payloadLength = Math.max(0, input.length - HEADER_BYTES);
        if (payloadLength == 0) {
            return 0;
        }
        final int selector = input.length > 2 ? Byte.toUnsignedInt(input[2]) : 0;
        return selector % (payloadLength + 1);
    }

    /**
     * Parses and infers one representable spelling.
     *
     * @param spelling checked spelling
     * @param language selected language
     * @return independently inferred value
     */
    @NotNull
    private static XiniValue infer(@NotNull final Spelling spelling, @NotNull final XiniLanguage language) {
        final String literal = Objects.requireNonNull(spelling.text(), "spelling.text");
        final String source = language.level() == XiniLevel.INI
                ? "k=" + literal + "\n" : "k = " + literal + "\n";
        final XiniParse parse = language.parse(SourceUnit.standalone(SourceText.of("fuzz.xini", source)));
        assertThat(parse.diagnostics()).isEmpty();
        final EntryView entry = new EntryView(EditSupport.entry(parse.tree(), 0));
        final ValueView optionalView = entry.value();
        if (optionalView == null) {
            assertThat(literal).isEmpty();
            return XiniValue.of("");
        }
        if (language.level() == XiniLevel.INI && optionalView instanceof final PlainValueView plain
                && plain.isQuoted() && language.options().profile().lexicalRules().stripQuotes()) {
            return XiniValue.of(plain.unquotedText());
        }
        final InferredValue inferred = ValueInference.infer(optionalView, Cancellation.NONE);
        assertThat(inferred.status()).isEqualTo(InferredValue.Status.VALUE);
        return Objects.requireNonNull(inferred.value(), "inferred.value");
    }

    /**
     * Compares one generated scalar with the independently inferred value.
     *
     * @param expected generated value
     * @param actual inferred value
     */
    private static void assertContent(@NotNull final XiniValue expected, @NotNull final XiniValue actual) {
        assertThat(actual.getClass()).isEqualTo(expected.getClass());
        switch (expected) {
            case XiniValue.Int integer -> {
                assertThat(((XiniValue.Int) actual).value()).isEqualTo(integer.value());
                assertThat(actual.type()).isEqualTo(integer.type());
            }
            case XiniValue.Real real -> {
                assertThat(((XiniValue.Real) actual).value()).isEqualTo(real.value());
                assertThat(actual.type()).isEqualTo(real.type());
            }
            case XiniValue.Text text -> assertThat(((XiniValue.Text) actual).value()).isEqualTo(text.value());
            case XiniValue.DurationValue duration ->
                    assertThat(((XiniValue.DurationValue) actual).value()).isEqualTo(duration.value());
            default -> throw new AssertionError("unexpected fuzzed value kind " + expected.kind());
        }
    }

    /**
     * Verifies and executes one committed structured seed.
     *
     * @param name resource name
     * @param expectedOldLiteral exact decoded old form
     * @throws IOException if the resource cannot be read
     */
    private static void assertSeed(@NotNull final String name, @NotNull final String expectedOldLiteral)
            throws IOException {
        final byte[] input = seed(name);
        assertThat(oldLiteral(input)).isEqualTo(expectedOldLiteral);
        run(input);
    }

    /**
     * Loads one committed fuzz input.
     *
     * @param name seed file name
     * @return exact seed bytes
     * @throws IOException if the resource cannot be read
     */
    @NotNull
    private static byte[] seed(@NotNull final String name) throws IOException {
        final String resource = "LiteralRespellerFuzzTestInputs/respellNeverThrowsAndReadsBack/" + name;
        try (java.io.InputStream input = LiteralRespellerFuzzTest.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new IOException("missing fuzz seed: " + name);
            }
            return input.readAllBytes();
        }
    }
}
