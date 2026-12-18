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

import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies all four string forms, their layout rules and source-relative problem ranges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StringLiteralsTest {

    @Test
    @DisplayName("every declared escape decodes to its literal value")
    void decodesEveryEscape() throws IOException {
        final List<String> rows = Files.readAllLines(Path.of(
                "src/test/resources/de/splatgames/aether/xini/model/value/strings/escapes.tsv"));
        for (int index = 1; index < rows.size(); index++) {
            final String[] columns = rows.get(index).split("\\t", -1);
            final DecodedString decoded = StringLiterals.decode(StringValueView.Form.STRING,
                    "\"" + columns[0] + "\"");
            assertThat(decoded.value()).as(columns[0]).isEqualTo(fixtureText(columns[1]));
        }
    }

    @Test
    @DisplayName("every invalid escape keeps its declared kind and token range")
    void reportsEveryInvalidEscape() throws IOException {
        final List<String> rows = Files.readAllLines(Path.of(
                "src/test/resources/de/splatgames/aether/xini/model/value/strings/invalid.tsv"));
        for (int index = 1; index < rows.size(); index++) {
            final String[] columns = rows.get(index).split("\\t", -1);
            final DecodedString decoded = StringLiterals.decode(StringValueView.Form.STRING,
                    "\"" + columns[0] + "\"");
            final ValueFinding finding = decoded.findings().getFirst();
            assertAll(columns[0],
                    () -> assertThat(finding.kind().name()).isEqualTo(columns[1]),
                    () -> assertThat(finding.start()).isEqualTo(Integer.parseInt(columns[2])),
                    () -> assertThat(finding.end()).isEqualTo(Integer.parseInt(columns[3])));
        }
    }

    @Test
    @DisplayName("every problem in a string retains its own declared range")
    void reportsEveryProblemInMultiProblemString() {
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.STRING, "\"\\q\\u12\"");

        assertThat(decoded.findings()).extracting(ValueFinding::kind, ValueFinding::start, ValueFinding::end)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(ValueFinding.Kind.UNKNOWN_ESCAPE, 1, 3),
                        org.assertj.core.groups.Tuple.tuple(ValueFinding.Kind.MALFORMED_ESCAPE, 3, 7));
    }

    @Test
    @DisplayName("text block layout table remains executable data")
    void decodesTextBlockLayoutTable() throws IOException {
        final List<String> rows = Files.readAllLines(Path.of(
                "src/test/resources/de/splatgames/aether/xini/model/value/strings/blocks.tsv"));
        for (int index = 1; index < rows.size(); index++) {
            final String[] columns = rows.get(index).split("\\t", -1);
            assertThat(columns).as("row " + index).hasSize(3);
            final DecodedString decoded = StringLiterals.decode(StringValueView.Form.TEXT_BLOCK,
                    "\"\"\"\n" + tableText(columns[1]) + "\"\"\"");
            assertThat(decoded.value()).as(columns[0]).isEqualTo(tableText(columns[2]));
        }
    }

    @Test
    @DisplayName("public string operations reject null arguments")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> StringLiterals.decode(null, "\"x\"")),
                () -> assertThatNullPointerException().isThrownBy(() -> StringLiterals.decode(
                        StringValueView.Form.STRING, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> StringLiterals.isClosed(null, "\"x\"")),
                () -> assertThatNullPointerException().isThrownBy(() -> StringLiterals.isClosed(
                        StringValueView.Form.STRING, null)));
    }

    @Test
    @DisplayName("ordinary strings decode the complete escape table")
    void decodesEscapes() {
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.STRING,
                "\"\\\\\\\"\\'\\n\\r\\t\\b\\f\\0\\u0041\\u0042\\u{43}\"");

        assertAll(
                () -> assertThat(decoded.outcome()).isEqualTo(DecodedString.Outcome.DECODED),
                () -> assertThat(decoded.value()).isEqualTo("\\\"'\n\r\t\b\f\0ABC"),
                () -> assertThat(decoded.findings()).isEmpty(),
                () -> assertThat(decoded.truncated()).isFalse());
    }

    @Test
    @DisplayName("raw strings retain backslashes and doubled delimiters")
    void decodesRawStrings() {
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.RAW_STRING,
                "'C:\\new\\file is raw'");

        assertThat(decoded.value()).isEqualTo("C:\\new\\file is raw");
    }

    @Test
    @DisplayName("text blocks normalize terminators strip incidental indentation and join continuation")
    void decodesTextBlocks() {
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.TEXT_BLOCK,
                "\"\"\"  \r\n    alpha\r      beta \\\r\n    gamma\n    \"\"\"");

        assertThat(decoded.value()).isEqualTo("alpha\n  beta gamma\n");
    }

    @Test
    @DisplayName("raw text blocks strip indentation without decoding")
    void decodesRawTextBlocks() {
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.RAW_TEXT_BLOCK,
                "'''\n  C:\\new\n  it''s raw\n  '''");

        assertThat(decoded.value()).isEqualTo("C:\\new\nit''s raw\n");
    }

    @Test
    @DisplayName("unterminated forms and malformed block openers are distinguished")
    void recognizesClosednessAndOpeners() {
        assertAll(
                () -> assertThat(StringLiterals.decode(StringValueView.Form.STRING, "\"open").outcome())
                        .isEqualTo(DecodedString.Outcome.UNTERMINATED),
                () -> assertThat(StringLiterals.decode(StringValueView.Form.TEXT_BLOCK,
                        "\"\"\"same line\"\"\"").outcome()).isEqualTo(DecodedString.Outcome.MALFORMED_OPENER),
                () -> assertThat(StringLiterals.isClosed(StringValueView.Form.RAW_STRING, "'x'")).isTrue(),
                () -> assertThat(StringLiterals.isClosed(StringValueView.Form.RAW_STRING, "'x''")).isFalse());
    }

    @Test
    @DisplayName("escape problems retain exact source-relative ranges")
    void reportsEscapeRanges() {
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.STRING,
                "\"a\\q b\\u12X4 c\\u{110000} d\\uD800 e\\01\"");

        assertAll(
                () -> assertThat(decoded.outcome()).isEqualTo(DecodedString.Outcome.INVALID_ESCAPE),
                () -> assertThat(decoded.findings()).extracting(ValueFinding::kind).containsExactly(
                        ValueFinding.Kind.UNKNOWN_ESCAPE, ValueFinding.Kind.MALFORMED_ESCAPE,
                        ValueFinding.Kind.CODE_POINT_OUT_OF_RANGE, ValueFinding.Kind.SURROGATE_ESCAPE,
                        ValueFinding.Kind.NUL_BEFORE_DIGIT),
                () -> assertThat(decoded.findings()).extracting(ValueFinding::start)
                        .containsExactly(2, 6, 14, 26, 34));
    }

    @Test
    @DisplayName("interpolation escapes remain syntax findings while the string decodes")
    void reservesInterpolationEscape() {
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.STRING, "\"a\\{b\"");

        assertAll(
                () -> assertThat(decoded.outcome()).isEqualTo(DecodedString.Outcome.INVALID_ESCAPE),
                () -> assertThat(decoded.findings()).extracting(ValueFinding::kind)
                        .containsExactly(ValueFinding.Kind.INTERPOLATION_ESCAPE),
                () -> assertThat(decoded.findings().getFirst()).extracting(ValueFinding::start, ValueFinding::end)
                        .containsExactly(2, 4));
    }

    @Test
    @DisplayName("unpaired surrogates reject text before escape decoding")
    void rejectsMalformedUtf16() {
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.STRING, "\"a\uD800b\"");

        assertAll(
                () -> assertThat(decoded.outcome()).isEqualTo(DecodedString.Outcome.MALFORMED_TEXT),
                () -> assertThat(decoded.findings().getFirst().kind())
                        .isEqualTo(ValueFinding.Kind.MALFORMED_UTF16),
                () -> assertThat(decoded.findings().getFirst()).extracting(ValueFinding::start, ValueFinding::end)
                        .containsExactly(2, 3));
    }

    @Test
    @DisplayName("escape collection is capped at eight findings")
    void capsProblems() {
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.STRING,
                "\"\\q\\q\\q\\q\\q\\q\\q\\q\\q\"");

        assertAll(
                () -> assertThat(decoded.findings()).hasSize(StringLiterals.MAX_PROBLEMS),
                () -> assertThat(decoded.truncated()).isTrue());
    }

    @Test
    @DisplayName("an ordinary escape remains retained after nine interpolation escapes")
    void retainsOrdinaryEscapeAfterInterpolationEscapes() {
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.STRING,
                "\"\\{\\{\\{\\{\\{\\{\\{\\{\\{\\q\"");

        assertAll(
                () -> assertThat(decoded.outcome()).isEqualTo(DecodedString.Outcome.INVALID_ESCAPE),
                () -> assertThat(decoded.truncated()).isTrue(),
                () -> assertThat(decoded.findings()).hasSize(StringLiterals.MAX_PROBLEMS),
                () -> assertThat(decoded.findings()).anyMatch(ValueFinding::isError));
    }

    @Test
    @DisplayName("a stripped trailing blank keeps a backslash-space escape unknown")
    void reportsTrailingBlankAfterBackslashAsUnknownEscape() {
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.TEXT_BLOCK,
                "\"\"\"\n  a \\  \"\"\"");

        assertAll(
                () -> assertThat(decoded.outcome()).isEqualTo(DecodedString.Outcome.INVALID_ESCAPE),
                () -> assertThat(decoded.findings()).extracting(ValueFinding::kind)
                        .containsExactly(ValueFinding.Kind.UNKNOWN_ESCAPE),
                () -> assertThat(decoded.findings().getFirst()).extracting(ValueFinding::start, ValueFinding::end)
                        .containsExactly(8, 10));
    }

    @Test
    @DisplayName("a backslash cannot hide a one-line terminator from closedness")
    void rejectsLineTerminatorAfterBackslash() {
        assertAll(
                () -> assertThat(StringLiterals.isClosed(StringValueView.Form.STRING, "\"a\\\nb\"")).isFalse(),
                () -> assertThat(StringLiterals.isClosed(StringValueView.Form.STRING, "\"a\\\rb\"")).isFalse());
    }

    @Test
    @DisplayName("drive-shaped ordinary strings receive one suspicious-escape finding")
    void flagsSuspiciousDriveEscape() {
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.STRING, "\"C:\\new\"");

        assertAll(
                () -> assertThat(decoded.value()).isEqualTo("C:\new"),
                () -> assertThat(decoded.findings()).extracting(ValueFinding::kind)
                        .containsExactly(ValueFinding.Kind.SUSPICIOUS_ESCAPE),
                () -> assertThat(decoded.findings().getFirst()).extracting(ValueFinding::start, ValueFinding::end)
                        .containsExactly(3, 5));
    }

    /**
     * Translates line-ending and backslash markers used by the compact table fixture.
     *
     * @param text one table cell
     * @return text represented by the cell
     */
    @NotNull
    private static String tableText(@NotNull final String text) {
        if (text.equals("-")) {
            return "";
        }
        return text.replace("\\r\\n", "\r\n").replace("\\r", "\r").replace("\\n", "\n")
                .replace("\\\\", "\\");
    }

    @NotNull
    private static String fixtureText(@NotNull final String text) {
        if (text.equals("space")) {
            return " ";
        }
        if (text.startsWith("\\u") && text.length() == 6) {
            return String.valueOf((char) Integer.parseInt(text.substring(2), 16));
        }
        return text;
    }
}
