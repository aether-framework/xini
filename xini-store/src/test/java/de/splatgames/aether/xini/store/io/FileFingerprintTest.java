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

package de.splatgames.aether.xini.store.io;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies canonical content fingerprints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FileFingerprintTest {

    @Test
    @DisplayName("SHA-256 fingerprints match literal independent hashes")
    void hashesAreLiteral() {
        assertAll(
                () -> assertThat(FileFingerprint.of("abc".getBytes(StandardCharsets.UTF_8))).isEqualTo(
                        new FileFingerprint(3,
                                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")),
                () -> assertThat(FileFingerprint.of(new byte[0])).isEqualTo(new FileFingerprint(0,
                        "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")),
                () -> assertThat(FileFingerprint.of("[s]\nx = 1\n".getBytes(StandardCharsets.UTF_8))).isEqualTo(
                        new FileFingerprint(10,
                                "65353841dc39f9b79af31cd43ff5d1d86dfe90cb91fa2579255dd8614f6006b0")));
    }

    @Test
    @DisplayName("malformed canonical hashes and negative sizes are rejected")
    void rejectsMalformedHashes() {
        final String valid = "0".repeat(64);
        assertAll(
                () -> assertThatThrownBy(() -> new FileFingerprint(-1, valid))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new FileFingerprint(0, "0".repeat(63)))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new FileFingerprint(0, "0".repeat(65)))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new FileFingerprint(0, "A" + "0".repeat(63)))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new FileFingerprint(0, "g" + "0".repeat(63)))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatNullPointerException().isThrownBy(() -> new FileFingerprint(0, null))
                        .withMessage("sha256"),
                () -> assertThatNullPointerException().isThrownBy(() -> FileFingerprint.of(null))
                        .withMessage("bytes"));
    }

    @Test
    @DisplayName("equal-sized distinct content hashes apart")
    void equalSizesHashApart() {
        final FileFingerprint first = FileFingerprint.of("abc".getBytes(StandardCharsets.UTF_8));
        final FileFingerprint second = FileFingerprint.of("abd".getBytes(StandardCharsets.UTF_8));

        assertAll(
                () -> assertThat(first.size()).isEqualTo(second.size()),
                () -> assertThat(first.hashCode()).isNotEqualTo(second.hashCode()));
    }
}
