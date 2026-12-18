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

package de.splatgames.aether.xini.model.path.internal;

import org.junit.jupiter.api.DisplayName;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the shared quoted-text escape table and transactional decoder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class QuotedTextTest {

    @Test
    @DisplayName("the escape table decodes every XINI one-line escape")
    void tableIsTheLanguageTable() {
        final String text = "\\b\\t\\n\\f\\r\\s\\0\\\"\\'\\\\";
        final StringBuilder out = new StringBuilder();

        final int problem = QuotedText.decode(text, 0, text.length(), out);

        assertAll(
                () -> assertThat(problem).isEqualTo(-1),
                () -> assertThat(out.toString()).isEqualTo("\b\t\n\f\r \0\"'\\"));
    }

    @Test
    @DisplayName("the decoder reports every malformed escape at its backslash")
    void reportsMalformedEscapes() {
        assertAll(
                () -> assertDecodeFailure("\\uD800", 0),
                () -> assertDecodeFailure("\\u{D800}", 0),
                () -> assertDecodeFailure("\\u{110000}", 0),
                () -> assertDecodeFailure("\\u{0000041}", 0),
                () -> assertDecodeFailure("\\u{}", 0),
                () -> assertDecodeFailure("\\u{ 41}", 0),
                () -> assertDecodeFailure("\\x41", 0),
                () -> assertDecodeFailure("\\101", 0),
                () -> assertDecodeFailure("\\\n", 0),
                () -> assertDecodeFailure("\\", 0));
    }

    @Test
    @DisplayName("a null escape directly before a digit is refused without changing output")
    void refusesNulBeforeDigit() {
        final StringBuilder out = new StringBuilder("prefix");

        assertAll(
                () -> assertThat(QuotedText.indexOfNulBeforeDigit("\\01", 0, 3)).isZero(),
                () -> assertThat(QuotedText.indexOfNulBeforeDigit("\\\\01", 0, 4)).isEqualTo(-1),
                () -> assertThat(QuotedText.indexOfNulBeforeDigit("\\0a", 0, 3)).isEqualTo(-1),
                () -> assertThat(QuotedText.indexOfNulBeforeDigit("\\0", 0, 2)).isEqualTo(-1),
                () -> assertThat(QuotedText.indexOfNulBeforeDigit("x\\09", 0, 4)).isEqualTo(1),
                () -> assertThat(QuotedText.decode("a\\01", 0, 4, out)).isEqualTo(1),
                () -> assertThat(out.toString()).isEqualTo("prefix"));
    }

    @Test
    @DisplayName("a null escape decodes when no digit directly follows it")
    void decodesNulEscapesWithoutDigitFollowers() {
        assertAll(
                () -> assertDecodes("a\\0", "a\0"),
                () -> assertDecodes("a\\0b", "a\0b"),
                () -> assertDecodes("a\\\\01", "a\\01"));
    }

    @Test
    @DisplayName("the decoder reports the first framework escape problem and leaves output untouched")
    void decodeLeavesOutputUntouchedOnFailure() {
        final StringBuilder out = new StringBuilder("unchanged");

        final int problem = QuotedText.decode("a\\qb", 0, 4, out);

        assertAll(
                () -> assertThat(problem).isEqualTo(1),
                () -> assertThat(out.toString()).isEqualTo("unchanged"));
    }

    @Test
    @DisplayName("the decoder reports the first problem across null and framework escape checks")
    void reportsTheFirstProblemAcrossEscapeChecks() {
        assertAll(
                () -> assertDecodeFailure("\\01\\q", 0),
                () -> assertDecodeFailure("\\q\\01", 0));
    }

    @Test
    @DisplayName("invalid ranges and null arguments are rejected")
    void rejectsInvalidRangesAndNullArguments() {
        final StringBuilder out = new StringBuilder();

        assertAll(
                () -> assertThatThrownBy(() -> QuotedText.decode(null, 0, 0, out))
                        .isInstanceOf(NullPointerException.class).hasMessage("text"),
                () -> assertThatThrownBy(() -> QuotedText.decode("x", 0, 1, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("out"),
                () -> assertThatThrownBy(() -> QuotedText.decode("x", -1, 1, out))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> QuotedText.indexOfNulBeforeDigit(null, 0, 0))
                        .isInstanceOf(NullPointerException.class).hasMessage("text"),
                () -> assertThatThrownBy(() -> QuotedText.indexOfNulBeforeDigit("x", 0, 2))
                        .isInstanceOf(IndexOutOfBoundsException.class));
    }

    @Test
    @DisplayName("quoting covers controls formats separators quote and backslash")
    void quotesEveryEscapedCategory() {
        final StringBuilder out = new StringBuilder();
        final String name = "a\0\t\n" + (char) 0x0085 + (char) 0x00A0 + (char) 0x2028
                + (char) 0x202E + "b\"\\";

        QuotedText.appendQuoted(out, name);

        assertThat(out.toString()).isEqualTo("\"a\\u{0}\\t\\n\\u{85}\\u{A0}\\u{2028}\\u{202E}b\\\"\\\\\"");
    }

    @Test
    @DisplayName("canonical quoted text decodes back to its original name")
    void quotedTextDecodesBack() {
        final String name = "a\0\t\n" + (char) 0x0085 + (char) 0x202E + "b\"\\";
        final StringBuilder quoted = new StringBuilder();
        final StringBuilder decoded = new StringBuilder();

        QuotedText.appendQuoted(quoted, name);
        final int problem = QuotedText.decode(quoted.toString(), 1, quoted.length() - 1, decoded);

        assertAll(
                () -> assertThat(problem).isEqualTo(-1),
                () -> assertThat(decoded).hasToString(name));
    }

    /**
     * Asserts one successful body decode against its literal decoded text.
     *
     * @param text quoted body text
     * @param expected decoded text
     */
    private static void assertDecodes(@NotNull final String text, @NotNull final String expected) {
        final StringBuilder out = new StringBuilder();

        assertAll(
                () -> assertThat(QuotedText.decode(text, 0, text.length(), out)).isEqualTo(-1),
                () -> assertThat(out).hasToString(expected));
    }

    /**
     * Asserts a transactional decoder failure at a literal absolute offset.
     *
     * @param text malformed body text
     * @param offset expected problem offset
     */
    private static void assertDecodeFailure(@NotNull final String text, final int offset) {
        final StringBuilder out = new StringBuilder("unchanged");

        assertAll(
                () -> assertThat(QuotedText.decode(text, 0, text.length(), out)).isEqualTo(offset),
                () -> assertThat(out).hasToString("unchanged"));
    }
}
