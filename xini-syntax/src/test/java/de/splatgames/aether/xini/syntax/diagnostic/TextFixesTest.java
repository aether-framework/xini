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

package de.splatgames.aether.xini.syntax.diagnostic;

import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the changes that need only the text of a file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class TextFixesTest {

    /**
     * The unit of the text.
     */
    private static final SourceId UNIT = SourceId.of(3);

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("the marker becomes the first line and takes the line end of the file")
    @CsvSource(delimiter = '|', value = {"a = 1~|#xini 1~a = 1~", "a = 1^~b = 2^~|#xini 1^~a = 1^~b = 2^~",
            "#!/usr/bin/xini~a = 1~|#!/usr/bin/xini~#xini 1~a = 1~", "''|#xini 1~"})
    void marker(@NotNull final String before, @NotNull final String after) {
        final String text = lines(before);
        final Suggestion change = Objects.requireNonNull(TextFixes.marker(UNIT, text), "change");

        assertThat(change.applicability()).isEqualTo(Applicability.MAYBE_INCORRECT);
        assertThat(applied(text, 0, change)).isEqualTo(lines(after));
    }

    @ParameterizedTest
    @DisplayName("no second marker is offered where one stands on another line")
    @ValueSource(strings = {"~#xini 1~a = 1~", "; note~#xini 1.1~", "a = 1^~  #xini 1^~"})
    void markerElsewhere(@NotNull final String text) {
        assertThat(TextFixes.marker(UNIT, lines(text))).isNull();
    }

    @ParameterizedTest
    @DisplayName("a wrong backslash is doubled where the string has an escape on purpose")
    @CsvSource(quoteCharacter = '`', value = {"a = \"x\\ny\\d\",a = \"x\\ny\\\\d\"", "a = \"\\d\\t\",a = \"\\\\d\\t\"",
            "a = \"C:\\data\",a = 'C:\\data'"})
    void backslash(@NotNull final String before, @NotNull final String after) {
        final int at = before.indexOf("\\d");
        final Suggestion change = Objects.requireNonNull(TextFixes.backslash(UNIT, before, 100, at), "change");

        assertThat(change.applicability()).isEqualTo(Applicability.MAYBE_INCORRECT);
        assertThat(applied(before, 100, change)).isEqualTo(after);
    }

    @ParameterizedTest
    @DisplayName("a string with a wrong escape becomes a raw string where every backslash stands for itself")
    @CsvSource(quoteCharacter = '`', value = {"a = \"C:\\data\",a = 'C:\\data'",
            "a = \"\\\\server\\data\",a = '\\\\server\\data'", "a = \"\\d+\" # \"x\",a = '\\d+' # \"x\""})
    void rawString(@NotNull final String before, @NotNull final String after) {
        final int at = before.indexOf("\\d");
        final Suggestion change = Objects.requireNonNull(TextFixes.rawString(UNIT, before, 100, at), "change");

        assertThat(change.applicability()).isEqualTo(Applicability.MAYBE_INCORRECT);
        assertThat(applied(before, 100, change)).isEqualTo(after);
    }

    @ParameterizedTest
    @DisplayName("no raw string is offered where one cannot hold the text or another escape is meant")
    @ValueSource(strings = {"a = \"it's \\d\"", "a = \"\\d\\\\\"", "a = \"\\d\\\"x\\\"\"", "a = \"\\d ${b}\"",
            "a = \"\\d \\u0041\"", "a = \"\"\"\\d\"\"\"", "a = \"\\d", "a = \"\\d\n\"", "\\d", "a = 5\\d"})
    void noRawString(@NotNull final String text) {
        assertThat(TextFixes.rawString(UNIT, text, 0, text.indexOf("\\d"))).isNull();
    }

    @Test
    @DisplayName("a place without an escape or outside of the text yields nothing")
    void place() {
        final String text = "a = \"C:\\data\"";

        for (final int at : List.of(-1, 0, 2, text.length(), text.length() + 5)) {
            assertThat(TextFixes.rawString(UNIT, text, 0, at)).isNull();
        }
        assertThat(TextFixes.rawString(UNIT, "a = \"\\d" + "x".repeat(5_000) + "\"", 0, 5)).isNull();
    }

    /**
     * Writes the line ends of a case.
     *
     * @param text the text with {@code ~} for a line feed and {@code ^} for a carriage return
     * @return the text
     */
    @NotNull
    private static String lines(@NotNull final String text) {
        return text.replace('~', '\n').replace('^', '\r');
    }

    /**
     * Applies a change.
     *
     * @param text the text
     * @param base the offset of the text in its file
     * @param change the change
     * @return the changed text
     */
    @NotNull
    private static String applied(@NotNull final String text, final int base, @NotNull final Suggestion change) {
        final StringBuilder changed = new StringBuilder(text);
        for (final TextEdit edit : change.edits().stream()
                .sorted(Comparator.comparingInt((TextEdit one) -> one.span().start()).reversed()).toList()) {
            assertThat(edit.span().unit()).isEqualTo(UNIT);
            changed.replace(edit.span().start() - base, edit.span().end() - base, edit.replacement());
        }
        return changed.toString();
    }
}
