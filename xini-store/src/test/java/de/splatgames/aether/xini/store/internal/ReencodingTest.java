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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies strict segment reproduction, marks, bounds and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReencodingTest {

    @Test
    @DisplayName("UTF-8 edits preserve absence or exact presence of a mark")
    void preservesUtf8Mark() {
        final byte[] plain = "a=1\n".getBytes(StandardCharsets.UTF_8);
        final byte[] marked = new byte[plain.length + 3];
        marked[0] = (byte) 0xEF;
        marked[1] = (byte) 0xBB;
        marked[2] = (byte) 0xBF;
        System.arraycopy(plain, 0, marked, 3, plain.length);
        final TextChange change = TextChange.of(2, 1, "2");

        final Reencoding.Result withoutMark = encode(plain, StandardCharsets.UTF_8,
                List.of(change), "a=2\n", 64);
        final Reencoding.Result withMark = encode(marked, StandardCharsets.UTF_8,
                List.of(change), "a=2\n", 64);

        assertAll(
                () -> assertThat(withoutMark.bytes()).containsExactly("a=2\n".getBytes(StandardCharsets.UTF_8)),
                () -> assertThat(withMark.bytes()).containsExactly(
                        (byte) 0xEF, (byte) 0xBB, (byte) 0xBF, (byte) 'a', (byte) '=', (byte) '2', (byte) '\n'));
    }

    @Test
    @DisplayName("UTF-16 endian encodings retain one mark and untouched bytes")
    void preservesUtf16EndianBytes() {
        final Charset little = StandardCharsets.UTF_16LE;
        final Charset big = StandardCharsets.UTF_16BE;
        final byte[] littleBytes = marked("a=日本\n", little, (byte) 0xFF, (byte) 0xFE);
        final byte[] bigBytes = marked("a=日本\n", big, (byte) 0xFE, (byte) 0xFF);
        final TextChange change = TextChange.of(2, 2, "語");

        final Reencoding.Result littleResult = encode(littleBytes, little, List.of(change), "a=語\n", 64);
        final Reencoding.Result bigResult = encode(bigBytes, big, List.of(change), "a=語\n", 64);

        assertAll(
                () -> assertThat(littleResult.bytes()).containsExactly(
                        marked("a=語\n", little, (byte) 0xFF, (byte) 0xFE)),
                () -> assertThat(bigResult.bytes()).containsExactly(
                        marked("a=語\n", big, (byte) 0xFE, (byte) 0xFF)));
    }

    @Test
    @DisplayName("single-byte charsets use exact encoded bytes and reject unmappable replacements")
    void handlesSingleByteCharsets() {
        final Charset windows = Charset.forName("windows-1252");
        final Reencoding.Result windowsResult = encode("x=e\n".getBytes(windows), windows,
                List.of(TextChange.of(2, 1, "é")), "x=é\n", 16);
        final Charset latinOne = StandardCharsets.ISO_8859_1;
        final Reencoding.Result refused = encode("x=a\n".getBytes(latinOne), latinOne,
                List.of(TextChange.of(2, 1, "€")), "x=€\n", 16);

        assertAll(
                () -> assertThat(windowsResult.bytes()).containsExactly(
                        (byte) 'x', (byte) '=', (byte) 0xE9, (byte) '\n'),
                () -> assertThat(refused.bytes()).isNull(),
                () -> assertThat(refused.failure()).isEqualTo(Reencoding.Failure.UNENCODABLE),
                () -> assertThat(refused.failedChange()).isZero());
    }

    @Test
    @DisplayName("stateful boundaries beside ASCII reproduce while a cut inside Japanese text does not")
    void provesStatefulBoundaries() {
        final Charset charset = Charset.forName("ISO-2022-JP");
        final String oldText = "日本 a\n";
        final byte[] bytes = oldText.getBytes(charset);
        final Reencoding.Result besideAscii = encode(bytes, charset,
                List.of(TextChange.of(3, 1, "b")), "日本 b\n", 128);
        final Reencoding.Result insideRun = encode(bytes, charset,
                List.of(TextChange.of(1, 1, "語")), "日語 a\n", 128);

        assertAll(
                () -> assertThat(besideAscii.bytes()).isNotNull(),
                () -> assertThat(insideRun.bytes()).isNull(),
                () -> assertThat(insideRun.failure()).isEqualTo(Reencoding.Failure.NOT_REPRODUCIBLE));
    }

    @Test
    @DisplayName("exact maximum is accepted and one byte less refuses before output")
    void enforcesExactByteBound() {
        final byte[] bytes = "a=1\n".getBytes(StandardCharsets.UTF_8);
        final List<TextChange> changes = List.of(TextChange.of(2, 1, "22"));

        final Reencoding.Result exact = encode(bytes, StandardCharsets.UTF_8, changes, "a=22\n", 5);
        final Reencoding.Result over = encode(bytes, StandardCharsets.UTF_8, changes, "a=22\n", 4);

        assertAll(
                () -> assertThat(exact.bytes()).containsExactly("a=22\n".getBytes(StandardCharsets.UTF_8)),
                () -> assertThat(over.bytes()).isNull(),
                () -> assertThat(over.failure()).isEqualTo(Reencoding.Failure.TOO_LARGE));
    }

    @Test
    @DisplayName("zero edits reproduce bytes and stale text fails the hash proof")
    void reproducesZeroEditsAndRejectsStaleText() {
        final byte[] bytes = "a=1\n".getBytes(StandardCharsets.UTF_8);
        final XiniFileImage image = image(bytes, StandardCharsets.UTF_8);
        final Reencoding.Result same = Reencoding.encode(image, "a=1\n", List.of(), "a=1\n", 16,
                Cancellation.NONE);
        final Reencoding.Result stale = Reencoding.encode(image, "a=2\n", List.of(), "a=2\n", 16,
                Cancellation.NONE);

        assertAll(
                () -> assertThat(same.bytes()).containsExactly(bytes),
                () -> assertThat(stale.failure()).isEqualTo(Reencoding.Failure.NOT_REPRODUCIBLE));
    }

    @Test
    @DisplayName("long segment walks observe cancellation")
    void observesCancellationMidWalk() {
        final String oldText = "a".repeat(2_048);
        final List<TextChange> changes = new ArrayList<>();
        final StringBuilder edited = new StringBuilder(oldText);
        for (int index = 0; index < 1_024; index++) {
            final int offset = index * 2;
            changes.add(TextChange.of(offset, 1, "b"));
            edited.setCharAt(offset, 'b');
        }
        final XiniFileImage image = image(oldText.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 2;

        assertThatThrownBy(() -> Reencoding.encode(image, oldText, changes, edited.toString(), 4_096,
                cancellation)).isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class);
    }

    /**
     * Encodes one edit fixture.
     *
     * @param bytes loaded bytes
     * @param charset decoding charset
     * @param changes text changes
     * @param newText expected edited text
     * @param maxBytes output bound
     * @return re-encoding result
     */
    @NotNull
    private static Reencoding.Result encode(@NotNull final byte[] bytes, @NotNull final Charset charset,
                                            @NotNull final List<TextChange> changes,
                                            @NotNull final String newText, final int maxBytes) {
        final XiniFileImage image = image(bytes, charset);
        return Reencoding.encode(image, image.text().asString(), changes, newText, maxBytes, Cancellation.NONE);
    }

    /**
     * Builds an exact memory image through the production decoder.
     *
     * @param bytes encoded bytes
     * @param charset selected charset
     * @return exact image
     */
    @NotNull
    private static XiniFileImage image(@NotNull final byte[] bytes, @NotNull final Charset charset) {
        final SourceLoader decoder = XiniResolvers.decoder(charset, 8_192);
        final LoadResult result = decoder.decode("mem:/test.xini", bytes);
        final LoadResult.Loaded loaded = (LoadResult.Loaded) result;
        return XiniFileImage.ofBytes(ResourceId.parse("mem:/test.xini"), OriginKind.MEMORY, bytes, loaded);
    }

    /**
     * Prefixes encoded text with explicit mark bytes.
     *
     * @param text decoded text
     * @param charset endian-specific charset
     * @param mark explicit mark bytes
     * @return marked byte array
     */
    private static byte @NotNull [] marked(@NotNull final String text, @NotNull final Charset charset,
                                            final byte... mark) {
        final byte[] body = text.getBytes(charset);
        final byte[] bytes = Arrays.copyOf(mark, mark.length + body.length);
        System.arraycopy(body, 0, bytes, mark.length, body.length);
        return bytes;
    }
}
