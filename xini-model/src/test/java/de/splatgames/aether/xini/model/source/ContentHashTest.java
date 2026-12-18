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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies SHA-256 content-hash values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ContentHashTest {

    @Test
    @DisplayName("empty and abc inputs have the standard SHA-256 digests")
    void hashesKnownInputs() {
        final ContentHash empty = ContentHash.of(new byte[0]);
        final ContentHash abc = ContentHash.of("abc".getBytes(StandardCharsets.US_ASCII));

        assertAll(
                () -> assertThat(empty.hex()).isEqualTo(
                        "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"),
                () -> assertThat(abc.hex()).isEqualTo(
                        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"),
                () -> assertThat(abc.toString()).isEqualTo(
                        "sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"),
                () -> assertThat(empty.hashCode()).isEqualTo(-474_954_686),
                () -> assertThat(abc.hashCode()).isEqualTo(-1_166_534_977));
    }

    @Test
    @DisplayName("parsing accepts both cases and rejects every malformed shape without echoing it")
    void parsesAndRejectsMalformedHex() {
        final String lower = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        assertThat(ContentHash.parse(lower.toUpperCase(Locale.ROOT)).hex()).isEqualTo(lower);
        for (final String malformed : new String[]{"", "a".repeat(63), "a".repeat(65), "g" + "0".repeat(63)}) {
            assertThatThrownBy(() -> ContentHash.parse(malformed))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("a SHA-256 content hash is 64 hexadecimal digits")
                    .message().doesNotContain(malformed.isEmpty() ? "not-present" : malformed);
        }
    }

    @Test
    @DisplayName("digest factories and accessors copy their arrays")
    void copiesArrays() {
        final byte[] digest = new byte[ContentHash.LENGTH];
        digest[0] = 1;
        final ContentHash hash = ContentHash.ofDigest(digest);
        digest[0] = 2;
        final byte[] output = hash.toBytes();
        output[0] = 3;

        assertThat(hash.toBytes()[0]).isEqualTo((byte) 1);
    }

    @Test
    @DisplayName("digest length and null contracts are enforced")
    void rejectsWrongLengthAndNull() {
        assertAll(
                () -> assertThatThrownBy(() -> ContentHash.ofDigest(new byte[31]))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("a SHA-256 digest has 32 bytes: 31"),
                () -> assertThatThrownBy(() -> ContentHash.ofDigest(new byte[33]))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("a SHA-256 digest has 32 bytes: 33"),
                () -> assertThatThrownBy(() -> ContentHash.of(null)).isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> ContentHash.ofDigest(null)).isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> ContentHash.parse(null)).isInstanceOf(NullPointerException.class));
    }

    @Test
    @DisplayName("hash codes distribute across one thousand equal-length contents")
    void hashesApartForContentsThatShareLength() {
        final Set<Integer> hashes = new HashSet<>();
        for (int value = 0; value < 1_000; value++) {
            final byte[] bytes = {(byte) (value >>> 8), (byte) value};
            hashes.add(ContentHash.of(bytes).hashCode());
        }
        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }
}
