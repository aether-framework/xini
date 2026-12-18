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

package de.splatgames.aether.xini.model.source;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.BomPolicy;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.load.MalformedInputPolicy;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact and derived file images.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniFileImageTest {

    /**
     * Stable test identity.
     */
    @NotNull
    private static final ResourceId ID = ResourceId.parse("mem:/image.xini");

    @Test
    @DisplayName("Unicode marks are stripped once and exact bytes remain reproducible")
    void unicodeMarksAndEmptyInputs() {
        final String text = "k = ä€😀\r\nx\ry\n";
        final Charset utf32Le = Charset.forName("UTF-32LE");
        final Charset utf32Be = Charset.forName("UTF-32BE");
        final byte[][] marks = {
                {}, {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF},
                {(byte) 0xFF, (byte) 0xFE}, {(byte) 0xFE, (byte) 0xFF},
                {(byte) 0xFF, (byte) 0xFE, 0, 0}, {0, 0, (byte) 0xFE, (byte) 0xFF}
        };
        final Charset[] charsets = {StandardCharsets.UTF_8, StandardCharsets.UTF_8,
                StandardCharsets.UTF_16LE, StandardCharsets.UTF_16BE, utf32Le, utf32Be};
        final int[] sizes = {19, 22, 30, 30, 56, 56};
        for (int index = 0; index < marks.length; index++) {
            final int row = index;
            final byte[] bytes = join(marks[row], text.getBytes(charsets[row]));
            final XiniFileImage image = exact(bytes, StandardCharsets.UTF_8);
            assertAll(
                    () -> assertThat(image.charset()).isEqualTo(charsets[row]),
                    () -> assertThat(image.bomLength()).isEqualTo(marks[row].length),
                    () -> assertThat(image.mark()).containsExactly(marks[row]),
                    () -> assertThat(image.size()).isEqualTo(sizes[row]),
                    () -> assertThat(image.isReproducible()).isTrue());
        }
        final XiniFileImage empty = exact(new byte[0], StandardCharsets.UTF_8);
        final XiniFileImage markOnly = exact(marks[1], StandardCharsets.UTF_8);
        final XiniFileImage doubleMark = exact(HexFormat.of().parseHex("efbbbfefbbbf61"), StandardCharsets.UTF_8);
        assertAll(
                () -> assertThat(empty.contentHash().hex()).isEqualTo(
                        "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"),
                () -> assertThat(markOnly.text().asString()).isEmpty(),
                () -> assertThat(markOnly.hasFinalNewline()).isFalse(),
                () -> assertThat(doubleMark.text().asString()).isEqualTo("﻿a"),
                () -> assertThat(doubleMark.isReproducible()).isTrue());
    }

    @Test
    @DisplayName("line census recognizes only LF CRLF and lone CR and breaks ties by first occurrence")
    void censusAndDominantEnding() {
        final XiniFileImage mixed = text("a\r\r\nb\n\rb\n");
        final XiniFileImage lfFirst = text("a\nb\r\n");
        final XiniFileImage crlfFirst = text("a\r\nb\n");
        final XiniFileImage unicode = text("a b\u0085\u000B\u000C");

        assertAll(
                () -> assertThat(mixed.lfCount()).isEqualTo(2),
                () -> assertThat(mixed.crlfCount()).isEqualTo(1),
                () -> assertThat(mixed.crCount()).isEqualTo(2),
                () -> assertThat(mixed.lineEnding()).isEqualTo("\r"),
                () -> assertThat(mixed.hasFinalNewline()).isTrue(),
                () -> assertThat(lfFirst.lineEnding()).isEqualTo("\n"),
                () -> assertThat(crlfFirst.lineEnding()).isEqualTo("\r\n"),
                () -> assertThat(unicode.lineEnding()).isEqualTo("\n"),
                () -> assertThat(unicode.hasFinalNewline()).isFalse());
    }

    @Test
    @DisplayName("a non-canonical windows-31j byte sequence keeps its raw hash and is not reproducible")
    void legacyCharsetIsNotReproducibleAndHashesRawBytes() {
        final byte[] bytes = HexFormat.of().parseHex("6b3d87900d0a");
        final XiniFileImage image = exact(bytes, Charset.forName("windows-31j"));

        assertAll(
                () -> assertThat(image.isReproducible()).isFalse(),
                () -> assertThat(image.contentHash().hex()).isEqualTo(
                        "71302b408723f0f6b211d4396596de2e41d72afce6d82d27267383d04ac69cfb"));
    }

    @Test
    @DisplayName("replacement decoding and impossible derived encodings are not reproducible")
    void replacementAndDerivedFailures() {
        final SourceLoader replacing = SourceLoader.strict()
                .withMalformedInput(MalformedInputPolicy.REPLACE)
                .withBomPolicy(BomPolicy.DETECT);
        final LoadResult.Loaded replaced = (LoadResult.Loaded) replacing.decode("mem:/image.xini",
                HexFormat.of().parseHex("61c362"));
        final XiniFileImage replacedImage = XiniFileImage.ofBytes(ID, OriginKind.MEMORY,
                HexFormat.of().parseHex("61c362"), replaced);
        final LoadResult.Loaded surrogate = new LoadResult.Loaded(
                SourceText.of("host", "a\uD83Db"), StandardCharsets.UTF_8, false);
        final XiniFileImage derived = XiniFileImage.ofText(ID, OriginKind.HOST, surrogate);
        final LoadResult.Loaded foreignMark = new LoadResult.Loaded(
                SourceText.of("host", "a", 2), StandardCharsets.UTF_8, false);
        final XiniFileImage foreign = XiniFileImage.ofText(ID, OriginKind.HOST, foreignMark);

        assertAll(
                () -> assertThat(replacedImage.isReproducible()).isFalse(),
                () -> assertThat(derived.isReproducible()).isFalse(),
                () -> assertThat(derived.contentHash()).isEqualTo(ContentHash.of(new byte[]{'a', '?', 'b'})),
                () -> assertThat(foreign.mark()).isEmpty(),
                () -> assertThat(foreign.bomLength()).isEqualTo(2),
                () -> assertThat(foreign.isReproducible()).isFalse());
    }

    @Test
    @DisplayName("derived UTF-16 text carries its standard mark")
    void derivedUtf16CarriesMark() {
        final LoadResult.Loaded loaded = new LoadResult.Loaded(
                SourceText.of("host", "ab", 2), StandardCharsets.UTF_16LE, false);
        final XiniFileImage image = XiniFileImage.ofText(ID, OriginKind.HOST, loaded);

        assertAll(
                () -> assertThat(image.mark()).containsExactly((byte) 0xFF, (byte) 0xFE),
                () -> assertThat(image.size()).isEqualTo(6),
                () -> assertThat(image.isReproducible()).isTrue());
    }

    @Test
    @DisplayName("a generic UTF-16 encoder mark remains part of derived encoding")
    void derivedGenericUtf16KeepsEncoderMarkInEncoding() {
        final LoadResult.Loaded loaded = new LoadResult.Loaded(
                SourceText.of("host", "ab"), StandardCharsets.UTF_16, false);
        final XiniFileImage image = XiniFileImage.ofText(ID, OriginKind.HOST, loaded);
        final byte[] reconstructed = join(image.mark(), image.text().asString().getBytes(image.charset()));
        final byte[] expected = {(byte) 0xFE, (byte) 0xFF, 0, 'a', 0, 'b'};

        assertAll(
                () -> assertThat(image.mark()).isEmpty(),
                () -> assertThat(image.bomLength()).isZero(),
                () -> assertThat(image.size()).isEqualTo(6),
                () -> assertThat(image.contentHash()).isEqualTo(ContentHash.of(expected)),
                () -> assertThat(image.isReproducible()).isTrue(),
                () -> assertThat(reconstructed).containsExactly(expected));
    }

    @Test
    @DisplayName("derived hashes equal exact hashes for well-formed Unicode encodings")
    void derivedHashEqualsExactHashForWellFormedUnicode() {
        final String value = "a😀\r\n";
        final byte[][] marks = {{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}, {(byte) 0xFF, (byte) 0xFE},
                {(byte) 0xFE, (byte) 0xFF}, {(byte) 0xFF, (byte) 0xFE, 0, 0},
                {0, 0, (byte) 0xFE, (byte) 0xFF}};
        final Charset[] charsets = {StandardCharsets.UTF_8, StandardCharsets.UTF_16LE, StandardCharsets.UTF_16BE,
                Charset.forName("UTF-32LE"), Charset.forName("UTF-32BE")};
        for (int index = 0; index < marks.length; index++) {
            final int row = index;
            final byte[] bytes = join(marks[row], value.getBytes(charsets[row]));
            final XiniFileImage exact = exact(bytes, StandardCharsets.UTF_8);
            final XiniFileImage derived = XiniFileImage.ofText(ID, OriginKind.HOST,
                    new LoadResult.Loaded(SourceText.of("host", value, marks[row].length), charsets[row], false));

            assertAll(
                    () -> assertThat(derived.contentHash()).isEqualTo(exact.contentHash()),
                    () -> assertThat(derived.size()).isEqualTo(exact.size()),
                    () -> assertThat(derived.isReproducible()).isTrue());
        }
    }

    @Test
    @DisplayName("factories reject null and a mark longer than its file")
    void rejectsInvalidArguments() {
        final LoadResult.Loaded loaded = new LoadResult.Loaded(
                SourceText.of("bad", "", 3), StandardCharsets.UTF_8, false);
        assertAll(
                () -> assertThatThrownBy(() -> XiniFileImage.ofBytes(ID, OriginKind.MEMORY, new byte[0], loaded))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("the byte-order mark is longer than the file"),
                () -> assertThatThrownBy(() -> XiniFileImage.ofBytes(null, OriginKind.MEMORY, new byte[0], loaded))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> XiniFileImage.ofText(ID, null, loaded))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> XiniFileImage.ofText(ID, OriginKind.HOST, null))
                        .isInstanceOf(NullPointerException.class));
    }

    @Test
    @DisplayName("equality is structural hash codes include content and summaries contain no content")
    void structuralEqualityAndSafeSummary() {
        final XiniFileImage first = exact(
                "password = hunter2".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
        final XiniFileImage same = exact(
                "password = hunter2".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
        final XiniFileImage other = exact(
                "password = hunter3".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);

        assertAll(
                () -> assertThat(first).isEqualTo(same),
                () -> assertThat(first.hashCode()).isEqualTo(same.hashCode()),
                () -> assertThat(first).isNotEqualTo(other),
                () -> assertThat(first.hashCode()).isNotEqualTo(other.hashCode()),
                () -> assertThat(first.toString()).doesNotContain("password", "hunter2")
                        .contains("mem:/image.xini", "UTF-8", "sha256:"));
    }

    /**
     * Creates an exact image with mark detection.
     *
     * @param bytes the exact bytes
     * @param charset the unmarked fallback charset
     * @return the loaded image
     */
    @NotNull
    private static XiniFileImage exact(@NotNull final byte[] bytes, @NotNull final Charset charset) {
        final SourceLoader loader = SourceLoader.strict().withCharset(charset).withBomPolicy(BomPolicy.DETECT)
                .withMalformedInput(MalformedInputPolicy.REPORT).withMaxBytes(1_024);
        final LoadResult.Loaded loaded = (LoadResult.Loaded) loader.decode(ID.canonical(), bytes);
        return XiniFileImage.ofBytes(ID, OriginKind.MEMORY, bytes, loaded);
    }

    /**
     * Creates a derived UTF-8 image of text.
     *
     * @param value the decoded text
     * @return the derived image
     */
    @NotNull
    private static XiniFileImage text(@NotNull final String value) {
        return XiniFileImage.ofText(ID, OriginKind.HOST,
                new LoadResult.Loaded(SourceText.of("host", value), StandardCharsets.UTF_8, false));
    }

    /**
     * Concatenates a mark and encoded content.
     *
     * @param left the mark bytes
     * @param right the content bytes
     * @return a new concatenated array
     */
    @NotNull
    private static byte[] join(@NotNull final byte[] left, @NotNull final byte[] right) {
        final byte[] result = new byte[left.length + right.length];
        System.arraycopy(left, 0, result, 0, left.length);
        System.arraycopy(right, 0, result, left.length, right.length);
        return result;
    }
}
