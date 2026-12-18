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

import de.splatgames.aether.xini.syntax.SyntaxLimits;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringTokenizer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies path factories, parsing, navigation, ordering and map-key behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniPathTest {

    @Test
    @DisplayName("the root is empty and shared by every factory")
    void rootIsEmptyAndShared() {
        final XiniPath root = XiniPath.root();

        assertAll(
                () -> assertThat(root.length()).isZero(),
                () -> assertThat(root.isRoot()).isTrue(),
                () -> assertThat(root.last()).isEmpty(),
                () -> assertThat(root.parent()).isNull(),
                () -> assertThat(root).hasToString(""),
                () -> assertThat(XiniPath.of()).isSameAs(root),
                () -> assertThat(XiniPath.parse("")).isSameAs(root),
                () -> assertThat(XiniPath.parse("  \t")).isSameAs(root),
                () -> assertThat(XiniPath.of("a").parent()).isSameAs(root));
    }

    @Test
    @DisplayName("literal factories keep dots blanks globs and brackets inside one segment")
    void ofTakesSegmentsLiterally() {
        final XiniPath literal = XiniPath.of("a.b");
        final XiniPath parsed = XiniPath.parse("a.b");

        assertAll(
                () -> assertThat(literal.segments()).containsExactly("a.b"),
                () -> assertThat(literal).hasToString("\"a.b\""),
                () -> assertThat(parsed.segments()).containsExactly("a", "b"),
                () -> assertThat(literal).isNotEqualTo(parsed),
                () -> assertThat(XiniPath.of("www.example.org", "indent size", "*.md", "[a]").segments())
                        .containsExactly("www.example.org", "indent size", "*.md", "[a]"),
                () -> assertThat(XiniPath.parse(literal.toString())).isEqualTo(literal));
    }

    @Test
    @DisplayName("literal factories normalize NFC but not compatibility equivalents")
    void ofNormalisesToNfc() {
        assertAll(
                () -> assertThat(XiniPath.of("e\u0301")).isEqualTo(XiniPath.of("\u00E9")),
                () -> assertThat(XiniPath.of("e\u0301").segments()).containsExactly("\u00E9"),
                () -> assertThat(XiniPath.of("\u212B")).isEqualTo(XiniPath.of("\u00C5")),
                () -> assertThat(XiniPath.of("\uFB01")).isNotEqualTo(XiniPath.of("fi")));
    }

    @Test
    @DisplayName("literal factories reject empty and unpaired-surrogate segments with indexed messages")
    void ofRejectsEmptyAndUnpairedSurrogates() {
        final String high = String.valueOf((char) 0xD800);

        assertAll(
                () -> assertThatThrownBy(() -> XiniPath.of("a", ""))
                        .isInstanceOf(IllegalArgumentException.class).hasMessage("segment 1 is empty"),
                () -> assertThatThrownBy(() -> XiniPath.of("a" + high))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("segment 0 contains an unpaired surrogate at offset 1"),
                () -> assertThatThrownBy(() -> XiniPath.of(String.valueOf((char) 0xDC00)))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("segment 0 contains an unpaired surrogate at offset 0"),
                () -> assertThatThrownBy(() -> XiniPath.of("" + (char) 0xDC00 + (char) 0xD800))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("segment 0 contains an unpaired surrogate at offset 0"),
                () -> assertThat(XiniPath.tryParse(high)).isNull(),
                () -> assertThat(XiniPath.tryParse("\"" + high + "\"")).isNull(),
                () -> assertThat(XiniPath.tryParse("'" + high + "'")).isNull());
    }

    @Test
    @DisplayName("every non-null path parameter is rejected explicitly")
    void rejectsNull() {
        final XiniPath path = XiniPath.of("a");

        assertAll(
                () -> assertThatThrownBy(() -> XiniPath.of((String[]) null))
                        .isInstanceOf(NullPointerException.class).hasMessage("segments"),
                () -> assertThatThrownBy(() -> XiniPath.of("a", null))
                        .isInstanceOf(NullPointerException.class).hasMessage("segments[1]"),
                () -> assertThatThrownBy(() -> XiniPath.parse(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("dotted"),
                () -> assertThatThrownBy(() -> XiniPath.tryParse(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("dotted"),
                () -> assertThatThrownBy(() -> path.child(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("segment"),
                () -> assertThatThrownBy(() -> path.resolve((String) null))
                        .isInstanceOf(NullPointerException.class).hasMessage("dotted"),
                () -> assertThatThrownBy(() -> path.resolve((XiniPath) null))
                        .isInstanceOf(NullPointerException.class).hasMessage("relative"),
                () -> assertThatThrownBy(() -> path.relativeTo(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("prefix"),
                () -> assertThatThrownBy(() -> path.startsWith(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("prefix"));
    }

    @Test
    @DisplayName("path parsing accepts the section-header path grammar")
    void parsesTheHeaderGrammar() {
        assertAll(
                () -> assertThat(XiniPath.parse("server.http").segments()).containsExactly("server", "http"),
                () -> assertThat(XiniPath.parse(" my_section.sub.subsub ").segments())
                        .containsExactly("my_section", "sub", "subsub"),
                () -> assertThat(XiniPath.parse("a.\"b.c\"").segments()).containsExactly("a", "b.c"),
                () -> assertThat(XiniPath.parse("'*.md'").segments()).containsExactly("*.md"),
                () -> assertThat(XiniPath.parse("\"my section\".x").segments())
                        .containsExactly("my section", "x"),
                () -> assertThat(XiniPath.parse("1.2").segments()).containsExactly("1", "2"),
                () -> assertThat(XiniPath.parse("http . port").segments()).containsExactly("http", "port"),
                () -> assertThat(XiniPath.parse("'C:\\dir'").segments()).containsExactly("C:\\dir"),
                () -> assertThat(XiniPath.parse("max-connections").segments())
                        .containsExactly("max-connections"));
    }

    @Test
    @DisplayName("malformed path exceptions identify the first UTF-16 offset and reason")
    void parseReportsOffsetAndReason() {
        assertAll(
                () -> assertMalformed("a..b", 2, "empty segment"),
                () -> assertMalformed("-x", 0,
                        "character U+002D cannot start a segment; quote the segment"),
                () -> assertMalformed("٣", 0,
                        "character U+0663 cannot start a segment; quote the segment"),
                () -> assertMalformed("a b", 2,
                        "unexpected character U+0062; expected '.' or the end of the path"),
                () -> assertMalformed("\"abc", 0, "unterminated quoted segment"),
                () -> assertMalformed("x.\"a\\qb\"", 4, "invalid escape sequence"),
                () -> assertMalformed("a.", 2, "empty segment"),
                () -> assertMalformed("\"\"", 0, "empty segment"),
                () -> assertMalformed("''", 0, "empty segment"));
    }

    @Test
    @DisplayName("quoted path segments enforce raw character and boundary rules")
    void parsesQuotedSegmentEdgeCases() {
        final String astral = new String(Character.toChars(0x10400));

        assertAll(
                () -> assertMalformed("\"a\r\"", 2,
                        "character U+000D must be written as an escape in a quoted segment"),
                () -> assertMalformed("'a\r'", 2, "character U+000D is not allowed in a raw segment"),
                () -> assertMalformed("\"a" + (char) 0x202A + "b\"", 2,
                        "character U+202A must be written as an escape in a quoted segment"),
                () -> assertMalformed("'a" + (char) 0x2066 + "b'", 2,
                        "character U+2066 is not allowed in a raw segment"),
                () -> assertThat(XiniPath.of(String.valueOf((char) 0x202E))).hasToString("\"\\u{202E}\""),
                () -> assertThat(XiniPath.parse("\"a\tb\"").last()).isEqualTo("a\tb"),
                () -> assertThat(XiniPath.parse("\"a" + (char) 0x0085 + "b\"").last())
                        .isEqualTo("a" + (char) 0x0085 + "b"),
                () -> assertThat(XiniPath.parse("\"a" + (char) 0x2028 + "b\"").last())
                        .isEqualTo("a" + (char) 0x2028 + "b"),
                () -> assertMalformed(String.valueOf((char) 0x00A0) + "a", 0,
                        "character U+00A0 cannot start a segment; quote the segment"),
                () -> assertMalformed("a" + (char) 0x00A0, 1,
                        "unexpected character U+00A0; expected '.' or the end of the path"),
                () -> assertMalformed(".", 0, "empty segment"),
                () -> assertMalformed(".a", 0, "empty segment"),
                () -> assertMalformed("a. ", 3, "empty segment"),
                () -> assertMalformed("'a\\'b'", 4,
                        "unexpected character U+0062; expected '.' or the end of the path"),
                () -> assertMalformed(astral + " x", 3,
                        "unexpected character U+0078; expected '.' or the end of the path"));
    }

    @Test
    @DisplayName("tryParse returns null exactly where parse reports malformed text")
    void tryParseIsNullExactlyWhereParseThrows() {
        final List<String> malformed = List.of(".", ".a", "a.", "a..b", "\"\"", "-x", "a/b", "\"abc");
        final List<String> accepted = List.of("", "  ", "a", "a.b", " a . b ", "\"a.b\"", "'*.md'");

        assertAll(
                () -> assertThat(malformed).allSatisfy(text -> {
                    assertThat(XiniPath.tryParse(text)).isNull();
                    assertThatThrownBy(() -> XiniPath.parse(text)).isInstanceOf(IllegalArgumentException.class);
                }),
                () -> assertThat(accepted).allSatisfy(text -> {
                    assertThat(XiniPath.tryParse(text)).isNotNull();
                    assertThat(XiniPath.parse(text)).isNotNull();
                }));
    }

    @Test
    @DisplayName("path parsing rejects unpaired surrogates at their first UTF-16 unit")
    void rejectsUnpairedSurrogatesWhileScanning() {
        final String high = String.valueOf((char) 0xD800);
        final String low = String.valueOf((char) 0xDC00);
        final String escapedHigh = "\"" + "\\" + high + "\"";
        final String escapedLow = "\"" + "\\" + low + "\"";
        final String reversed = "" + (char) 0xDC00 + (char) 0xD800;

        assertAll(
                () -> assertRejectedByBothParsingForms("a" + high, 1, "unpaired surrogate U+D800"),
                () -> assertRejectedByBothParsingForms(escapedHigh, 2, "unpaired surrogate U+D800"),
                () -> assertRejectedByBothParsingForms(escapedLow, 2, "unpaired surrogate U+DC00"),
                () -> assertRejectedByBothParsingForms(reversed, 0, "unpaired surrogate U+DC00"));
    }

    @Test
    @DisplayName("canonical text uses bare names where possible and escapes every unsafe category")
    void printsBareAndQuotedSegments() {
        assertAll(
                () -> assertThat(XiniPath.of("server", "http", "port")).hasToString("server.http.port"),
                () -> assertThat(XiniPath.of("logging", "file.name")).hasToString("logging.\"file.name\""),
                () -> assertThat(XiniPath.of("*.md")).hasToString("\"*.md\""),
                () -> assertThat(XiniPath.of("a\"b")).hasToString("\"a\\\"b\""),
                () -> assertThat(XiniPath.of("a\\b")).hasToString("\"a\\\\b\""),
                () -> assertThat(XiniPath.of("a\tb")).hasToString("\"a\\tb\""),
                () -> assertThat(XiniPath.of("a\0" + "1")).hasToString("\"a\\u{0}1\""),
                () -> assertThat(XiniPath.of("\u202E")).hasToString("\"\\u{202E}\""),
                () -> assertThat(XiniPath.of("\u00A0")).hasToString("\"\\u{A0}\""),
                () -> assertThat(XiniPath.of("\u0663")).hasToString("\"\u0663\""));
    }

    @Test
    @DisplayName("surrogate pairs require paired four-digit escapes")
    void parsesSurrogateEscapePairs() {
        final String smile = new String(Character.toChars(0x1F600));

        assertAll(
                () -> assertThat(XiniPath.parse("\"\\uD83D\\uDE00\"").last()).isEqualTo(smile),
                () -> assertMalformed("\"\\u{D83D}\\u{DE00}\"", 1, "invalid escape sequence"),
                () -> assertMalformed("\"\\uD83D\\u{DE00}\"", 1, "invalid escape sequence"));
    }

    @Test
    @DisplayName("canonical text reads back for syntax-shaped names")
    void toStringReadsBack() {
        final List<String> names = List.of("true", "1e5", "0x10", "[a]", "a=b", "#x", ";x", " a", "a ",
                "a.b", "\"", "'", "\\", "\"\"");

        for (final String name : names) {
            final XiniPath path = XiniPath.of(name);
            assertThat(XiniPath.parse(path.toString())).as(name).isEqualTo(path);
        }
    }

    @Test
    @DisplayName("canonical text reads back for every committed name-table entry")
    void toStringReadsBackNameTable() throws IOException {
        final List<String> lines = Files.readAllLines(Path.of(
                "src/test/resources/de/splatgames/aether/xini/model/path/names.tsv"), StandardCharsets.UTF_8);

        for (final String line : lines) {
            if (line.startsWith("#") || line.isBlank()) {
                continue;
            }
            final XiniPath path = XiniPath.of(fromCodePoints(line.substring(0, line.indexOf('\t'))));
            assertThat(XiniPath.parse(path.toString())).as(line).isEqualTo(path);
        }
    }

    @Test
    @DisplayName("path navigation resolves prefixes and relative paths")
    void navigates() {
        final XiniPath path = XiniPath.parse("server.http.port");
        final XiniPath parent = XiniPath.parse("server.http");

        assertAll(
                () -> assertThat(path.parent()).isEqualTo(parent),
                () -> assertThat(parent.child("tls")).isEqualTo(XiniPath.parse("server.http.tls")),
                () -> assertThat(XiniPath.of("server").resolve("http.port")).isEqualTo(path),
                () -> assertThat(XiniPath.of("server").resolve(XiniPath.parse("http.port"))).isEqualTo(path),
                () -> assertThat(path.relativeTo(parent)).isEqualTo(XiniPath.of("port")),
                () -> assertThat(path.relativeTo(path)).isSameAs(XiniPath.root()),
                () -> assertThat(path.relativeTo(XiniPath.of("other"))).isNull(),
                () -> assertThat(path.startsWith(XiniPath.root())).isTrue(),
                () -> assertThat(path.startsWith(parent)).isTrue(),
                () -> assertThat(path.resolve(XiniPath.root())).isSameAs(path),
                () -> assertThat(XiniPath.root().resolve(path)).isSameAs(path),
                () -> assertThat(path.resolve("")).isSameAs(path),
                () -> assertThatThrownBy(() -> path.child(""))
                        .isInstanceOf(IllegalArgumentException.class).hasMessage("segment 3 is empty"),
                () -> assertThatThrownBy(() -> path.child(String.valueOf((char) 0xD800)))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("segment 3 contains an unpaired surrogate at offset 0"),
                () -> assertThatThrownBy(() -> path.resolve(String.valueOf((char) 0xD800)))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("malformed path at offset 0: unpaired surrogate U+D800"),
                () -> assertThatThrownBy(() -> path.resolve("a..b"))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("malformed path at offset 2: empty segment"));
    }

    @Test
    @DisplayName("all factories enforce the global segment limit before result allocation")
    void enforcesMaxLength() {
        final String[] maximum = new String[XiniPath.MAX_LENGTH];
        Arrays.fill(maximum, "a");
        final String[] tooMany = new String[XiniPath.MAX_LENGTH + 1];
        Arrays.fill(tooMany, "a");
        final String dotted = String.join(".", maximum);
        final String dottedTooLong = dotted + ".a";
        final XiniPath[] grown = {XiniPath.of("a")};
        for (int index = 1; index < XiniPath.MAX_LENGTH; index++) {
            grown[0] = grown[0].child("a");
        }
        final String[] half = new String[513];
        Arrays.fill(half, "a");

        assertAll(
                () -> assertThat(SyntaxLimits.MAX_PATH_DEPTH_CEILING).isEqualTo(XiniPath.MAX_LENGTH),
                () -> assertThat(XiniPath.of(maximum).length()).isEqualTo(XiniPath.MAX_LENGTH),
                () -> assertThat(grown[0].length()).isEqualTo(XiniPath.MAX_LENGTH),
                () -> assertThat(XiniPath.parse(dotted).length()).isEqualTo(XiniPath.MAX_LENGTH),
                () -> assertThatThrownBy(() -> XiniPath.of(tooMany))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("a path has at most 1024 segments, got 1025"),
                () -> assertThatThrownBy(() -> grown[0].child("a"))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("a path has at most 1024 segments, got 1025"),
                () -> assertMalformed(dottedTooLong, 2_048, "path has more than 1024 segments"),
                () -> assertThatThrownBy(() -> XiniPath.of(half).resolve(XiniPath.of(half)))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("a path has at most 1024 segments, got 1026"));
    }

    @Test
    @DisplayName("natural order is segment-wise code-point order with prefixes first")
    void ordersSegmentWiseByCodePoint() {
        final List<XiniPath> paths = new ArrayList<>(List.of(
                XiniPath.of("b"), XiniPath.of("ab"), XiniPath.of("a-b"), XiniPath.of("a", "b"),
                XiniPath.root(), XiniPath.of("a", "a"), XiniPath.of("a")));
        paths.sort(null);
        final XiniPath privateUse = XiniPath.of("\uE000");
        final XiniPath astral = XiniPath.of(new String(Character.toChars(0x10000)));

        assertAll(
                () -> assertThat(paths).containsExactly(
                        XiniPath.root(), XiniPath.of("a"), XiniPath.of("a", "a"), XiniPath.of("a", "b"),
                        XiniPath.of("a-b"), XiniPath.of("ab"), XiniPath.of("b")),
                () -> assertThat(privateUse.compareTo(astral)).isNegative());
    }

    @Test
    @DisplayName("equality and hashing follow normalized names with stable literal hashes")
    void equalsAndHashFollowTheNames() {
        assertAll(
                () -> assertThat(XiniPath.root().hashCode()).isZero(),
                () -> assertThat(XiniPath.of("a").hashCode()).isEqualTo(1_422_724_091),
                () -> assertThat(XiniPath.of("a", "a").hashCode()).isEqualTo(54_258_437),
                () -> assertThat(XiniPath.of("server", "http", "port").hashCode()).isEqualTo(-921_662_757),
                () -> assertThat(XiniPath.of("ab", "c").hashCode()).isEqualTo(-1_167_445_370),
                () -> assertThat(XiniPath.of("a", "bc").hashCode()).isEqualTo(813_086_591),
                () -> assertThat(XiniPath.of("a.b").hashCode()).isEqualTo(-1_976_154_182),
                () -> assertThat(XiniPath.of("a", "b").hashCode()).isEqualTo(1_694_808_521),
                () -> assertThat(XiniPath.of("b", "a").hashCode()).isEqualTo(1_073_087_581),
                () -> assertThat(XiniPath.of("a")).isNotEqualTo(null).isNotEqualTo("a")
                        .isNotEqualTo(SectionPath.of(XiniPath.of("a"))),
                () -> assertThatThrownBy(() -> XiniPath.of("a").compareTo(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("other"));
    }

    @Test
    @DisplayName("the mixed hash separates short segment grids and repeated-depth chains")
    void hashesShortSegmentGridsApart() {
        final String alphabet = "abcdefghijklmnopqrstuvwxyz0123456789";
        final Set<Integer> grid = new HashSet<>();
        for (int first = 0; first < alphabet.length(); first++) {
            for (int second = 0; second < alphabet.length(); second++) {
                for (int third = 0; third < alphabet.length(); third++) {
                    final XiniPath path = XiniPath.of(String.valueOf(alphabet.charAt(first)),
                            String.valueOf(alphabet.charAt(second)), String.valueOf(alphabet.charAt(third)));
                    grid.add(path.hashCode());
                }
            }
        }
        final Set<Integer> chain = new HashSet<>();
        final Set<Integer> sharedLastSegment = new HashSet<>();
        for (int index = 0; index < 10_000; index++) {
            sharedLastSegment.add(XiniPath.of("section" + index, "port").hashCode());
        }
        final String[] names = new String[XiniPath.MAX_LENGTH];
        Arrays.fill(names, "a");
        chain.add(XiniPath.root().hashCode());
        for (int length = 1; length <= XiniPath.MAX_LENGTH; length++) {
            chain.add(XiniPath.of(Arrays.copyOf(names, length)).hashCode());
        }

        assertAll(
                () -> assertThat(grid).hasSize(46_656),
                () -> assertThat(chain).hasSize(1_025),
                () -> assertThat(sharedLastSegment).hasSize(10_000),
                () -> assertThat(List.of(XiniPath.of("ab", "c"), XiniPath.of("a", "bc"), XiniPath.of("a.b"),
                                XiniPath.of("a", "b"), XiniPath.of("b", "a")))
                        .extracting(XiniPath::hashCode).doesNotHaveDuplicates());
    }

    @Test
    @DisplayName("paths with colliding segment hashes remain addressable in a hash map")
    void collidingSegmentsStayAddressable() {
        final Map<XiniPath, Integer> values = new HashMap<>();
        for (int bits = 0; bits < 4_096; bits++) {
            final StringBuilder name = new StringBuilder(24);
            for (int position = 0; position < 12; position++) {
                name.append((bits & (1 << position)) == 0 ? "Aa" : "BB");
            }
            values.put(XiniPath.of(name.toString()), bits);
        }

        assertThat(values).hasSize(4_096);
        for (final Map.Entry<XiniPath, Integer> entry : values.entrySet()) {
            assertThat(values.get(XiniPath.of(entry.getKey().last()))).isEqualTo(entry.getValue());
        }
    }

    /**
     * Decodes the ASCII hexadecimal code-point field of the committed name table.
     *
     * @param field space-separated hexadecimal code points
     * @return the represented name
     */
    @NotNull
    private static String fromCodePoints(@NotNull final String field) {
        final StringBuilder name = new StringBuilder();
        final StringTokenizer values = new StringTokenizer(field, " ");
        while (values.hasMoreTokens()) {
            name.appendCodePoint(Integer.parseInt(values.nextToken(), 16));
        }
        return name.toString();
    }

    /**
     * Asserts that both parsing forms reject one malformed path with the same scanner problem.
     *
     * @param text malformed source
     * @param offset expected UTF-16 offset
     * @param reason expected reason text
     */
    private static void assertRejectedByBothParsingForms(@NotNull final String text, final int offset,
                                                         @NotNull final String reason) {
        assertAll(
                () -> assertThat(XiniPath.tryParse(text)).isNull(),
                () -> assertMalformed(text, offset, reason));
    }

    /**
     * Asserts the complete malformed-path exception text.
     *
     * @param text malformed source
     * @param offset expected UTF-16 offset
     * @param reason expected reason text
     */
    private static void assertMalformed(@NotNull final String text, final int offset,
                                        @NotNull final String reason) {
        assertThatThrownBy(() -> XiniPath.parse(text))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("malformed path at offset " + offset + ": " + reason);
    }
}
