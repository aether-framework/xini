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

package de.splatgames.aether.xini.model.path;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.StringTokenizer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies path-segment identity, source forms and Unicode name rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PathSegmentTest {

    @Test
    @DisplayName("the committed identifier table matches classification and NFC normalization")
    void acceptsTheIdentifierTable() throws IOException {
        final List<String> lines = Files.readAllLines(Path.of(
                "src/test/resources/de/splatgames/aether/xini/model/path/names.tsv"), StandardCharsets.UTF_8);
        final int[] counts = new int[2];
        for (final String line : lines) {
            if (line.startsWith("#") || line.isBlank()) {
                continue;
            }
            final String[] fields = line.split("\t", -1);
            final String name = fromCodePoints(fields[0]);
            final String normalized = fromCodePoints(fields[3]);
            final boolean expectedBare = fields[1].equals("yes");
            final boolean expectedNfc = fields[2].equals("yes");
            assertAll(line,
                    () -> assertThat(PathSegment.isIdentifier(name)).isEqualTo(expectedBare),
                    () -> assertThat(PathSegment.isNormalized(name)).isEqualTo(expectedNfc),
                    () -> assertThat(PathSegment.of(name).name()).isEqualTo(normalized));
            counts[expectedBare ? 0 : 1]++;
        }
        assertAll(
                () -> assertThat(counts[0]).isEqualTo(30),
                () -> assertThat(counts[1]).isEqualTo(31));
    }

    @Test
    @DisplayName("identifier starts and continuations use the intended Unicode classes")
    void classifiesStartAndPartCodePoints() {
        assertAll(
                () -> assertThat(PathSegment.isIdentifierStart('_')).isTrue(),
                () -> assertThat(PathSegment.isIdentifierStart('0')).isTrue(),
                () -> assertThat(PathSegment.isIdentifierStart(0x0663)).isFalse(),
                () -> assertThat(PathSegment.isIdentifierPart(0x0663)).isTrue(),
                () -> assertThat(PathSegment.isIdentifierPart(0x00B7)).isTrue(),
                () -> assertThat(PathSegment.isIdentifierPart(0x200D)).isFalse(),
                () -> assertThat(PathSegment.isIdentifierPart('-')).isTrue(),
                () -> assertThat(PathSegment.isIdentifierStart(-1)).isFalse(),
                () -> assertThat(PathSegment.isIdentifierPart(0x110000)).isFalse());
    }

    @Test
    @DisplayName("decoding precedes normalization and can expose a non-NFC source name")
    void decodesWithoutNormalising() {
        final String source = "\"e\\u{301}\"";
        final String decoded = PathSegment.tryDecode(source);
        final PathSegment parsed = PathSegment.parse(source);

        assertAll(
                () -> assertThat(decoded).isEqualTo("e\u0301"),
                () -> assertThat(PathSegment.isNormalized(decoded)).isFalse(),
                () -> assertThat(PathSegment.isNormalized(source)).isTrue(),
                () -> assertThat(parsed.name()).isEqualTo("\u00E9"));
    }

    @Test
    @DisplayName("segment parsing accepts exactly one source form")
    void parsesExactlyOneSegment() {
        assertAll(
                () -> assertThat(PathSegment.parse("name").name()).isEqualTo("name"),
                () -> assertThat(PathSegment.parse("\"a.b\"").name()).isEqualTo("a.b"),
                () -> assertThat(PathSegment.parse("'a\\'").name()).isEqualTo("a\\"),
                () -> assertThat(PathSegment.tryParse(" name")).isNull(),
                () -> assertThat(PathSegment.tryParse("name ")).isNull(),
                () -> assertThat(PathSegment.tryDecode("\"a\r\"")).isNull(),
                () -> assertThat(PathSegment.tryDecode("'a\r'")).isNull(),
                () -> assertThatThrownBy(() -> PathSegment.parse("'a\\'b'"))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("malformed path segment at offset 4: unexpected character U+0062; expected the "
                                + "end of the segment"),
                () -> assertThatThrownBy(() -> PathSegment.parse("a.b"))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("malformed path segment at offset 1: unexpected character U+002E; expected the "
                                + "end of the segment"));
    }

    @Test
    @DisplayName("source forms quote punctuation controls separators and non-ASCII digits")
    void printsSourceForm() {
        assertAll(
                () -> assertThat(PathSegment.of("server")).hasToString("server"),
                () -> assertThat(PathSegment.of("file.name")).hasToString("\"file.name\""),
                () -> assertThat(PathSegment.of("a\0" + "1")).hasToString("\"a\\u{0}1\""),
                () -> assertThat(PathSegment.of("\u0663")).hasToString("\"\u0663\""),
                () -> assertThat(PathSegment.of("a\u200D")).hasToString("\"a\\u{200D}\""));
    }

    @Test
    @DisplayName("confusable keys use one-to-one lower-casing and remove separators")
    void foldsConfusableKeys() {
        assertAll(
                () -> assertThat(PathSegment.of("Port").confusableKey()).isEqualTo("port"),
                () -> assertThat(PathSegment.of("my_key").confusableKey()).isEqualTo("mykey"),
                () -> assertThat(PathSegment.of("my-key").confusableKey()).isEqualTo("mykey"),
                () -> assertThat(PathSegment.of("\u0130").confusableKey()).isEqualTo("i"),
                () -> assertThat(PathSegment.of("_").confusableKey()).isEmpty(),
                () -> assertThat(PathSegment.of("--").confusableKey()).isEmpty(),
                () -> assertThat(PathSegment.of("größe").confusableKey()).isEqualTo("größe"));
    }

    @Test
    @DisplayName("natural order compares code points rather than UTF-16 units")
    void ordersByCodePointNotByUtf16Unit() {
        final PathSegment privateUse = PathSegment.of("\uE000");
        final PathSegment astral = PathSegment.of(new String(Character.toChars(0x10000)));

        assertAll(
                () -> assertThat(privateUse.compareTo(astral)).isNegative(),
                () -> assertThat(privateUse.name().compareTo(astral.name())).isPositive());
    }

    @Test
    @DisplayName("factories reject null empty and unpaired-surrogate names")
    void rejectsNullEmptyAndUnpairedSurrogates() {
        final String high = String.valueOf((char) 0xD800);
        final String low = String.valueOf((char) 0xDC00);

        assertAll(
                () -> assertThatThrownBy(() -> PathSegment.of(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("name"),
                () -> assertThatThrownBy(() -> PathSegment.of(""))
                        .isInstanceOf(IllegalArgumentException.class).hasMessage("segment is empty"),
                () -> assertThatThrownBy(() -> PathSegment.of("a" + high))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("segment contains an unpaired surrogate at offset 1"),
                () -> assertThat(PathSegment.tryParse("\"" + low + "\"")).isNull(),
                () -> assertThat(PathSegment.isIdentifier(high)).isFalse());
    }

    @Test
    @DisplayName("equality and hashing use the exact normalized name")
    void equalsAndHashByName() {
        final PathSegment composed = PathSegment.of("\u00E9");
        final PathSegment decomposed = PathSegment.of("e\u0301");
        final PathSegment collision = PathSegment.of("BB");

        assertAll(
                () -> assertThat(composed).isEqualTo(decomposed),
                () -> assertThat(composed.hashCode()).isEqualTo(decomposed.hashCode()),
                () -> assertThat(PathSegment.of("Aa").hashCode()).isEqualTo(collision.hashCode()),
                () -> assertThat(PathSegment.of("Aa")).isNotEqualTo(collision),
                () -> assertThat(composed).isNotEqualTo(null).isNotEqualTo("\u00E9"),
                () -> assertThatThrownBy(() -> composed.compareTo(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("other"));
    }

    /**
     * Decodes one ASCII hexadecimal code-point list from the committed table.
     *
     * @param field space-separated hexadecimal code points
     * @return the represented string
     */
    @NotNull
    private static String fromCodePoints(@NotNull final String field) {
        final StringBuilder result = new StringBuilder();
        final StringTokenizer values = new StringTokenizer(field, " ");
        while (values.hasMoreTokens()) {
            result.appendCodePoint(Integer.parseInt(values.nextToken(), 16));
        }
        return result.toString();
    }
}
