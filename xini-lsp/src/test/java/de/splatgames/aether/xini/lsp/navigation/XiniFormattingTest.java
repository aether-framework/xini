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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.format.FormattingOptions;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies whole-document formatting through the XINI formatter.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class XiniFormattingTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * An unformatted multi-line list.
     */
    private static final String LIST = "#xini 1\nk=[1,\n2]\n";

    @Test
    @DisplayName("an unformatted document is formatted with the editor's indentation")
    void unformattedDocumentIsFormatted() {
        assertThat(format(LIST, FormattingOptions.defaults())).isEqualTo("#xini 1\nk = [\n    1,\n    2\n]\n");
        assertThat(format(LIST, FormattingOptions.of(2, true))).isEqualTo("#xini 1\nk = [\n  1,\n  2\n]\n");
        assertThat(format(LIST, FormattingOptions.of(4, false))).isEqualTo("#xini 1\nk = [\n\t1,\n\t2\n]\n");
    }

    @Test
    @DisplayName("a formatted document, a syntax error and an empty document give no edit")
    void noEditWhenNothingChangesOrTheParseFails() {
        for (final String text : new String[] {"#xini 1\nk = 1\n", "#xini 1\nk = \"open\n", ""}) {
            try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
                assertThat(fixture.analysis().format(fixture.file(), null, FormattingOptions.defaults(),
                        Cancellation.none())).as(text).isEmpty();
            }
        }
    }

    @Test
    @DisplayName("a selected line is formatted without the wrong lines around it")
    void onlyTheSelectedLinesChange() {
        final String text = "#xini 1\na   =   1\nb   =   2\nc   =   3\n";
        assertThat(format(text, new TextRange(18, 22), FormattingOptions.defaults()))
                .isEqualTo("#xini 1\na   =   1\nb = 2\nc   =   3\n");
    }

    @Test
    @DisplayName("no selection of lines loses, doubles or moves a character")
    void everySelectionKeepsTheCharacters() {
        final String text = "#xini 1.1\n#scripts allow\nscript {\nfn a() -> int {\n1\n}\n          fn b() -> int {\n"
                + "   2\n }\n}\n\n\n\n\nport   =   1\n[a]\nlist=[1,\n[2,3],\n4]\n   # end\n";
        final String characters = text.replaceAll("\\s", "");
        for (int start = 0; start < text.length(); start++) {
            for (int end = start; end <= text.length(); end += 7) {
                final String result = format(text, new TextRange(start, end), FormattingOptions.defaults());
                assertThat(result.replaceAll("\\s", "")).as(start + ".." + end).isEqualTo(characters);
            }
        }
    }

    /**
     * Formats a document and applies the edits.
     *
     * @param text document text
     * @param options editor options
     * @return the formatted text
     */
    @NotNull
    private static String format(@NotNull final String text, @NotNull final FormattingOptions options) {
        return format(text, null, options);
    }

    /**
     * Formats a document or a part of it and applies the edits.
     *
     * @param text document text
     * @param range the selected part, or {@code null} for the whole document
     * @param options editor options
     * @return the formatted text
     */
    @NotNull
    private static String format(@NotNull final String text, @Nullable final TextRange range,
                                 @NotNull final FormattingOptions options) {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final List<TextReplacement> edits = fixture.analysis().format(fixture.file(), range, options,
                    Cancellation.none());
            String result = text;
            for (final TextReplacement edit : edits.reversed()) {
                result = edit.applyTo(result);
            }
            return result;
        }
    }
}
