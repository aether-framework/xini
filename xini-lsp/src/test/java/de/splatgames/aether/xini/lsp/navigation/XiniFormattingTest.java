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
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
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

    @Test
    @DisplayName("a selection beside empty texts keeps every one of them")
    void emptyTexts() {
        assertThat(selected("#xini 1\nl = [\"\",\n  \"\"]\n", new TextRange(18, 18)))
                .isEqualTo("#xini 1\nl = [\"\",\n    \"\"\n]\n");
        assertThat(selected("#xini 1\ninclude   =   ''\n#include   \"a.xini\"\n", new TextRange(26, 26)))
                .isEqualTo("#xini 1\ninclude   =   ''\n#include 'a.xini'\n");
    }

    @Test
    @DisplayName("a changed text is told apart from one with another layout")
    void changedTokens() {
        final String text = "#xini 1.0\n#include \"a\"\nsecret read-only k = [\"\", 1] # c\nunit T: long { a = 1 }\n";
        assertThat(sameContent(text, "#xini 1\n#include 'a'\nread-only secret k = [\n\"\", 1]  # c\n"
                + "unit T: long {\n  a = 1,\n}\n")).isTrue();
        assertThat(sameContent(text, text.replace("\"\", 1", "1"))).isFalse();
        assertThat(sameContent(text, text.replace("\"\", 1", "\"\", 1,"))).isFalse();
        assertThat(sameContent(text, text.replace("# c", ""))).isFalse();
        assertThat(sameContent(text, text.replace("'a'", "'b'").replace("\"a\"", "\"b\""))).isFalse();
    }

    @Test
    @DisplayName("a value that is no script does not stop a file that asks for none")
    void placeholders() {
        assertThat(selected("#xini 1\nk = ${HOME:-/tmp}\nx   =   1\n", null))
                .isEqualTo("#xini 1\nk = ${HOME:-/tmp}\nx = 1\n");
        assertThat(selected("#xini 1\nk = ${env:PATH}\nl = ${ a  b }\nx   =   1\n", null))
                .isEqualTo("#xini 1\nk = ${env:PATH}\nl = ${ a  b }\nx = 1\n");
        final XiniFormatting.Outcome outcome = XiniFormatting.outcome(SourceUnit.standalone(SourceText.of("a.xini",
                "#xini 1\nx   =   1\nscript {\n  fn a( {\n}\n}\n")), null, 4, true, Cancellation.none());
        assertThat(outcome.text()).isEqualTo("#xini 1\nx = 1\nscript {\n  fn a( {\n}\n}\n");
        assertThat(outcome.reason()).isEqualTo("line 4 has a syntax error, so this script keeps its layout");
    }

    @Test
    @DisplayName("a script with an error keeps its own layout alone, whether it is a value or a block")
    void correctScriptsBesideBrokenOnes() {
        final String good = "script {\nfn a() -> int {\n1\n}\n}\n";
        final String laidOut = "script {\n    fn a() -> int {\n        1\n    }\n}\n";
        final String value = "#xini 1\nk   =   ${HOME:-/tmp}\nl   =   \"zzzzzzzzzzzz\"\n";
        final String formattedValue = "#xini 1\nk = ${HOME:-/tmp}\nl = \"zzzzzzzzzzzz\"\n";
        assertThat(outcome(value + good, 0)).isEqualTo(new XiniFormatting.Outcome(formattedValue + laidOut, null));
        assertThat(outcome(formattedValue + laidOut, 0)).isEqualTo(new XiniFormatting.Outcome(null, null));
        final String broken = "script {\nfn b() -> int {\nlet = 1;\n}\n}\n";
        assertThat(outcome("#xini 1\n" + good + broken, 0)).isEqualTo(new XiniFormatting.Outcome(
                "#xini 1\n" + laidOut + broken, "line 9 has a syntax error, so this script keeps its layout"));
        assertThat(outcome("#xini 1\n" + good + broken, 5)).isEqualTo(new XiniFormatting.Outcome(
                "#xini 1\nscript {\nfn a() -> int {\n1\n    }\n}\n" + broken, null));
        assertThat(outcome("#xini 1\n" + good + broken, 9)).isEqualTo(new XiniFormatting.Outcome(
                null, "line 9 has a syntax error, so this script keeps its layout"));
    }

    @Test
    @DisplayName("a missing bracket is named with its line, and healthy lines behind it are formatted without a reason")
    void missingBrackets() {
        final String list = "#xini 1\nk = [1,\n  2\nother=2\n[s]\nx=1\n";
        assertThat(outcome(list, 0)).isEqualTo(new XiniFormatting.Outcome(
                "#xini 1\nk = [1,\n  2\nother = 2\n[s]\nx = 1\n", "line 2 has a syntax error"));
        assertThat(outcome(list, 3)).isEqualTo(new XiniFormatting.Outcome(null, "line 2 has a syntax error"));
        assertThat(outcome(list, 4)).isEqualTo(new XiniFormatting.Outcome(
                "#xini 1\nk = [1,\n  2\nother = 2\n[s]\nx=1\n", null));
        assertThat(outcome("#xini 1\nm = { a = [1],\n  b = [2]\nother=2\n", 0)).isEqualTo(new XiniFormatting.Outcome(
                "#xini 1\nm = { a = [1],\n  b = [2]\nother = 2\n", "line 2 has a syntax error"));
        final String part = "#xini 1\nmap = {a = [1,2]\n#warning warning\ntrue\n #xini 1\n\n#undef X\n"
                + "unit Time: long {\n";
        assertThat(outcome(part, 4)).isEqualTo(new XiniFormatting.Outcome(null, "line 2 has a syntax error"));
        final String whole = "list = [1,\n #xini 1\n[a]\n   \n#error failed\n   \ncheck ok {\n[a.b]\n";
        assertThat(outcome(whole, 8)).isEqualTo(new XiniFormatting.Outcome(null, "line 1 has a syntax error"));
    }

    /**
     * Formats a text or one line of it.
     *
     * @param text the text
     * @param line number of the line from 1, or 0 for the whole text
     * @return the outcome
     */
    @NotNull
    private static XiniFormatting.Outcome outcome(@NotNull final String text, final int line) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("a.xini", text));
        return XiniFormatting.outcome(unit, line == 0 ? null : List.of(new TextRange(
                unit.text().lines().lineStart(line - 1), unit.text().lines().lineEnd(line - 1))), 4, true,
                Cancellation.none());
    }

    /**
     * Compares the content of two texts.
     *
     * @param before the first text
     * @param after the second text
     * @return whether only the layout differs
     */
    private static boolean sameContent(@NotNull final String before, @NotNull final String after) {
        return SelectionCheck.sameContent(
                XiniLanguage.xini().parse(SourceUnit.standalone(SourceText.of("a.xini", before))),
                XiniLanguage.xini().parse(SourceUnit.standalone(SourceText.of("a.xini", after))), Cancellation.none());
    }

    @Test
    @DisplayName("a selection changes nothing but the part it is in, and formatting the rest later gives the same file")
    void selectionsInRandomFiles() {
        final String[] parts = {"unit %s: long {\n  a = 1\n}\n", "unit %s: long {\n  a = 1\n  , b = 2\n}\n",
                "unit %s: long { a = 1 }\n", "unit %s: long {\n  a = 1 // one\n  , b = 2 // two\n}\n",
                "read-only secret %s = 1\n", "secret   read-only %s   =   'x, y'\n", "%s   =   [1,\n2]\n",
                "%s = [ // c\n1\n, 2 ]\n", "%s = {a: 1,\nb: [\n1 ]}\n", "\n\n\n\n", "  # note, %s\n", "[%s]\n",
                "script {\nfn %s(a: int,\nb: int) -> int { a }\n  struct S%s { a: int,\nb: int }\n}\n",
                "unit %s: long {\n  a = # one\n    1\n}\n", "#if   A\n%s=1\n#endif\n",
                "%s = [\"\",\n  \"\"]\n", "%s = { a =\n \"\", b = \"\",\n c =\n '' }\n", "%s   =   ${ a +\n\"\" }\n"};
        final Random random = new Random(20261224L);
        for (int round = 0; round < 400; round++) {
            final List<String> chosen = new ArrayList<>(List.of(random.nextBoolean() ? "#xini 1.0\n" : "#xini 1\n"));
            for (int index = random.nextInt(2, 7); index > 0; index--) {
                chosen.add(parts[random.nextInt(parts.length)].replace("%s", "K" + index));
            }
            final String text = String.join("", chosen);
            final String whole = selected(text, null);
            int start = 0;
            for (final String part : chosen) {
                final String before = text.substring(0, start);
                final String after = text.substring(start + part.length());
                for (int at = start; at < start + part.length(); at = text.indexOf('\n', at) + 1) {
                    final String result = selected(text, new TextRange(at, at));
                    // Empty lines around a part may be joined with those of the next one.
                    if (!part.isBlank()) {
                        assertThat(result).as("%s at %d", text, at).startsWith(before.stripTrailing())
                                .endsWith(after.stripLeading());
                    }
                    assertThat(selected(result, null)).as("%s at %d gave %s", text, at, result).isEqualTo(whole);
                }
                start += part.length();
            }
        }
    }

    /**
     * Formats a part of a text without a server.
     *
     * @param text the text
     * @param range the selected part, or {@code null} for the whole text
     * @return the text with the changes
     */
    @NotNull
    private static String selected(@NotNull final String text, @Nullable final TextRange range) {
        final String result = XiniFormatting.outcome(SourceUnit.standalone(SourceText.of("a.xini", text)),
                range == null ? null : List.of(range), 4, true, Cancellation.none()).text();
        return result == null ? text : result;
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
