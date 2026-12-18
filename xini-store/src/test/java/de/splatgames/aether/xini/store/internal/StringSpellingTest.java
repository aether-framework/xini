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

import de.splatgames.aether.xini.model.value.DecodedString;
import de.splatgames.aether.xini.model.value.StringLiterals;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact string escaping and round trips for every string form.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StringSpellingTest {

    /**
     * Pins every required one-line escape spelling.
     */
    @Test
    void writesEveryMinimalEscape() {
        final List<EscapeCase> cases = List.of(
                new EscapeCase("\\", "\"\\\\\""),
                new EscapeCase("\"", "\"\\\"\""),
                new EscapeCase("\n", "\"\\n\""),
                new EscapeCase("\r", "\"\\r\""),
                new EscapeCase("\b", "\"\\b\""),
                new EscapeCase("\f", "\"\\f\""),
                new EscapeCase("\0", "\"\\0\""),
                new EscapeCase(new String(new char[]{0, '1'}), "\"\\u{0}1\""),
                new EscapeCase("\u0001", "\"\\u{1}\""),
                new EscapeCase("\u000B", "\"\\u{B}\""),
                new EscapeCase("\u000E", "\"\\u{E}\""),
                new EscapeCase("\u001F", "\"\\u{1F}\""),
                new EscapeCase("\u007F", "\"\\u{7F}\""),
                new EscapeCase("\u0085", "\"\\u{85}\""),
                new EscapeCase("\u2028", "\"\\u{2028}\""),
                new EscapeCase("\u2029", "\"\\u{2029}\""),
                new EscapeCase("\uFEFF", "\"\\u{FEFF}\""),
                new EscapeCase("\u202A", "\"\\u{202A}\""),
                new EscapeCase("\u202E", "\"\\u{202E}\""),
                new EscapeCase("\u2066", "\"\\u{2066}\""),
                new EscapeCase("\u2069", "\"\\u{2069}\""),
                new EscapeCase("\t'", "\"\t'\""));
        for (final EscapeCase item : cases) {
            final String written = StringSpelling.quoted(item.text());
            assertThat(written).as("code points of %s", item.text()).isEqualTo(item.expected());
            assertThat(decode(StringValueView.Form.STRING, written)).isEqualTo(item.text());
        }
    }

    /**
     * Round trips raw one-line text and rejects its delimiters and line endings.
     */
    @Test
    void roundTripsRawString() {
        final String written = StringSpelling.raw("a\\b\t\"c");
        assertAll(
                () -> assertThat(written).isEqualTo("'a\\b\t\"c'"),
                () -> assertThat(decode(StringValueView.Form.RAW_STRING, written)).isEqualTo("a\\b\t\"c"),
                () -> assertThat(StringSpelling.raw("a'b")).isNull(),
                () -> assertThat(StringSpelling.raw("a\nb")).isNull());
    }

    /**
     * Round trips escaped and raw blocks in the old closing indentation.
     */
    @Test
    void roundTripsTextBlocks() {
        final String escaped = StringSpelling.textBlock("a\nb\n", "  ", "\r\n", false);
        final String raw = StringSpelling.textBlock("a\nb\n", "\t", "\n", true);
        assertAll(
                () -> assertThat(escaped).isEqualTo("\"\"\"\r\n  a\r\n  b\r\n  \"\"\""),
                () -> assertThat(decode(StringValueView.Form.TEXT_BLOCK, escaped)).isEqualTo("a\nb\n"),
                () -> assertThat(raw).isEqualTo("'''\n\ta\n\tb\n\t'''"),
                () -> assertThat(decode(StringValueView.Form.RAW_TEXT_BLOCK, raw)).isEqualTo("a\nb\n"));
    }

    /**
     * Escapes block delimiters, backslashes and line-end horizontal blanks.
     */
    @Test
    void escapesSensitiveBlockContent() {
        final String written = StringSpelling.textBlock("a\\\"\"\" \t", "", "\n", false);
        assertAll(
                () -> assertThat(written).isEqualTo("\"\"\"\na\\\\\"\"\\\"\\s\\t\"\"\""),
                () -> assertThat(decode(StringValueView.Form.TEXT_BLOCK, written)).isEqualTo("a\\\"\"\" \t"),
                () -> assertThat(StringSpelling.textBlock("a'''b", "", "\n", true)).isNull());
    }

    /**
     * Applies profile blanks and the old INI quote convention literally.
     */
    @Test
    void writesIniQuotes() {
        assertAll(
                () -> assertThat(StringSpelling.ini("plain", XiniProfile.INI_1.lexicalRules(), '\0'))
                        .isEqualTo("plain"),
                () -> assertThat(StringSpelling.ini(" plain ", XiniProfile.INI_1.lexicalRules(), '\0'))
                        .isEqualTo("\" plain \""),
                () -> assertThat(StringSpelling.ini("'pair'", XiniProfile.INI_1.lexicalRules(), '\0'))
                        .isEqualTo("\"'pair'\""),
                () -> assertThat(StringSpelling.ini("plain", XiniProfile.INI_1.lexicalRules(), '\''))
                        .isEqualTo("'plain'"));
    }

    /**
     * Rejects malformed UTF-16 for every string form.
     */
    @Test
    void rejectsUnpairedSurrogates() {
        final String malformed = "x\uD800y";
        assertAll(
                () -> assertThat(StringSpelling.isWritable(malformed)).isFalse(),
                () -> assertThat(StringSpelling.quoted(malformed)).isNull(),
                () -> assertThat(StringSpelling.raw(malformed)).isNull(),
                () -> assertThat(StringSpelling.textBlock(malformed, "", "\n", false)).isNull());
    }

    /**
     * Decodes one complete spelling and asserts a successful outcome.
     *
     * @param form string form
     * @param spelling complete literal
     * @return decoded text
     */
    @NotNull
    private static String decode(@NotNull final StringValueView.Form form,
                                 @NotNull final String spelling) {
        final DecodedString decoded = StringLiterals.decode(form, spelling);
        assertThat(decoded.outcome()).isEqualTo(DecodedString.Outcome.DECODED);
        return decoded.value();
    }

    /**
     * Pairs decoded text with its exact expected quoted spelling.
     *
     * @param text decoded text
     * @param expected complete quoted literal
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record EscapeCase(@NotNull String text, @NotNull String expected) {
    }
}
