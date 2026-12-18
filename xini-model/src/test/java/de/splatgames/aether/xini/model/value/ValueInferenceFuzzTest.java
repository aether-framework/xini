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
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import de.splatgames.aether.xini.syntax.view.value.ValueView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes total, deterministic and bounded value decoding and inference.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValueInferenceFuzzTest {

    /**
     * Maximum generated UTF-16 source length per invocation.
     */
    private static final int MAX_LENGTH = 4_096;
    /**
     * Grammar-oriented alphabet for parsed composite values.
     */
    @NotNull
    private static final String ALPHABET = "[]{}(),= \\\"'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
            + "0123456789._+-\\\uD800";
    /**
     * Text-block layout alphabet without delimiter quotes.
     */
    @NotNull
    private static final String LAYOUT_ALPHABET = " \t\n\rab\\";

    @FuzzTest
    @DisplayName("bare inference is total deterministic and source-bounded")
    void inferBareIsTotal(@NotNull final byte[] data) {
        final int units = Math.min(data.length / 2, MAX_LENGTH);
        final StringBuilder text = new StringBuilder(units);
        for (int index = 0; index < units; index++) {
            final int high = Byte.toUnsignedInt(data[index * 2]);
            final int low = Byte.toUnsignedInt(data[index * 2 + 1]);
            text.append((char) (high << 8 | low));
        }
        final InferredValue first = ValueInference.inferBare(text, 7);
        final InferredValue second = ValueInference.inferBare(text, 7);

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first.findings()).hasSizeLessThanOrEqualTo(ValueInference.MAX_FINDINGS),
                () -> assertThat(first.findings()).allSatisfy(finding -> {
                    assertThat(finding.start()).isBetween(7, 7 + text.length());
                    assertThat(finding.end()).isBetween(finding.start(), 7 + text.length());
                }));
    }

    @FuzzTest
    @DisplayName("parsed structured values infer without exceptions and retain ordered ranges")
    void inferStructuredValues(@NotNull final byte[] data) {
        final int length = Math.min(data.length, MAX_LENGTH);
        final StringBuilder body = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            body.append(ALPHABET.charAt(Byte.toUnsignedInt(data[index]) % ALPHABET.length()));
        }
        final boolean mapRoot = data.length > 0 && (Byte.toUnsignedInt(data[0]) & 1) != 0;
        final String source = mapRoot ? "x = { key = " + body + " }\n" : "x = [" + body + "]\n";
        final XiniParse parse = XiniLanguage.xini().parse(
                SourceUnit.standalone(SourceText.of("fuzz.xini", source)));
        final FileView file = new FileView(parse.tree().root());
        final ValueView value = file.rootSection().entries().getFirst().value();
        if (value == null) {
            return;
        }
        final InferredValue inferred = ValueInference.infer(value);

        assertAll(
                () -> assertThat(inferred.steps()).isPositive(),
                () -> assertThat(inferred.findings()).hasSizeLessThanOrEqualTo(ValueInference.MAX_FINDINGS),
                () -> assertThat(inferred.findings()).isSortedAccordingTo((first, second) -> {
                    final int byStart = Integer.compare(first.start(), second.start());
                    return byStart != 0 ? byStart : Integer.compare(first.end(), second.end());
                }),
                () -> assertThat(inferred.hasValue()).isEqualTo(inferred.value() != null),
                () -> assertThat(inferred.status() != InferredValue.Status.VALUE
                        || inferred.findings().stream().noneMatch(ValueFinding::isError)).isTrue(),
                () -> {
                    if (inferred.hasValue()) {
                        assertThat(inferred.value()).isNotNull().extracting(XiniValue::sourceText)
                                .isEqualTo(value.syntax().text());
                    }
                },
                () -> assertThat(inferred.status() != InferredValue.Status.REJECTED
                        || inferred.findings().stream().anyMatch(ValueFinding::isError)).isTrue(),
                () -> assertThat(inferred.status() != InferredValue.Status.SYNTAX
                        || parse.diagnostics().stream().anyMatch(diagnostic -> diagnostic.severity() == Severity.ERROR))
                        .isTrue(),
                () -> assertThat(inferred.findings()).allSatisfy(finding -> {
                    assertThat(finding.start()).isBetween(value.syntax().range().start(), value.syntax().range().end());
                    assertThat(finding.end()).isBetween(finding.start(), value.syntax().range().end());
                }));
    }

    @FuzzTest
    @DisplayName("raw text-block layout agrees with the JDK strip-indent oracle")
    void layoutMatchesTheJdk(@NotNull final byte[] data) {
        final int length = Math.min(data.length, MAX_LENGTH);
        final StringBuilder content = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            content.append(LAYOUT_ALPHABET.charAt(Byte.toUnsignedInt(data[index]) % LAYOUT_ALPHABET.length()));
        }
        final String rawText = "'''\n" + content + "'''";
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.RAW_TEXT_BLOCK, rawText);

        assertThat(decoded.value()).isEqualTo(content.toString().stripIndent());
    }

    @FuzzTest
    @DisplayName("string closedness agrees with lexer diagnostics at the token start")
    void closednessMatchesTheLexer(@NotNull final byte[] data) {
        final String candidate = new String(data, 0, Math.min(data.length, MAX_LENGTH), StandardCharsets.UTF_8);
        final String source = "v = " + candidate + "\n";
        final XiniParse parse = XiniLanguage.xini().parse(
                SourceUnit.standalone(SourceText.of("fuzz.xini", source)));
        final FileView file = new FileView(parse.tree().root());
        final ValueView value = file.rootSection().entries().getFirst().value();
        if (!(value instanceof StringValueView string) || string.form() == null || string.token() == null) {
            return;
        }
        final int tokenStart = string.token().range().start();
        final boolean unclosed = parse.diagnostics().stream().anyMatch(diagnostic ->
                diagnostic.anchorSpan().range().start() == tokenStart
                        && (diagnostic.code().id().equals("XINI1000") || diagnostic.code().id().equals("XINI1003")
                        || diagnostic.code().id().equals("XINI1005") || diagnostic.code().id().equals("XINI1007")));
        final boolean malformedOpener = parse.diagnostics().stream().anyMatch(diagnostic ->
                diagnostic.anchorSpan().range().start() == tokenStart && diagnostic.code().id().equals("XINI1004"));
        final DecodedString decoded = StringLiterals.decode(string.form(), string.rawText());

        assertAll(
                () -> assertThat(StringLiterals.isClosed(string.form(), string.rawText())).isEqualTo(!unclosed),
                () -> assertThat(!malformedOpener || unclosed
                        || decoded.outcome() == DecodedString.Outcome.MALFORMED_OPENER).isTrue());
    }

    /**
     * Surrounds fuzzed content with the delimiter required by one string form.
     *
     * @param form string form
     * @param content arbitrary fuzzed content
     * @return one complete candidate token
     */
    @NotNull
    private static String delimited(@NotNull final StringValueView.Form form, @NotNull final String content) {
        return switch (form) {
            case STRING -> "\"" + content + "\"";
            case RAW_STRING -> "'" + content + "'";
            case TEXT_BLOCK -> "\"\"\"\n" + content + "\"\"\"";
            case RAW_TEXT_BLOCK -> "'''\n" + content + "'''";
        };
    }

    @FuzzTest
    @DisplayName("all string forms decode arbitrary bounded UTF-8 text without exceptions")
    void decodeStringsIsTotal(@NotNull final byte[] data) {
        final String text = new String(data, 0, Math.min(data.length, MAX_LENGTH), StandardCharsets.UTF_8);
        for (final de.splatgames.aether.xini.syntax.view.value.StringValueView.Form form
                : de.splatgames.aether.xini.syntax.view.value.StringValueView.Form.values()) {
            final DecodedString decoded = StringLiterals.decode(form, delimited(form, text));
            assertThat(decoded.findings()).hasSizeLessThanOrEqualTo(StringLiterals.MAX_PROBLEMS);
        }
    }
}
