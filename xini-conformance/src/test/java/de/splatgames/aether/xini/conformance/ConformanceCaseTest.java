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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies exact-byte access, strict UTF-8 decoding and path confinement of a case.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConformanceCaseTest {

    @Test
    @DisplayName("bytes returns the exact file payload")
    void bytesReturnsExactPayload(@NotNull @TempDir final Path directory) throws IOException {
        Files.write(directory.resolve("input.ini"), new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'a'});
        final ConformanceCase conformanceCase = subject(directory);

        assertThat(conformanceCase.bytes("input.ini"))
                .containsExactly((byte) 0xEF, (byte) 0xBB, (byte) 0xBF, (byte) 'a');
    }

    @Test
    @DisplayName("byte access accepts the limit and rejects one byte over")
    void bytesEnforcesTheInclusiveLimit(@NotNull @TempDir final Path directory) throws IOException {
        Files.write(directory.resolve("input.ini"), new byte[] {'a', 'b'});
        final ConformanceCase conformanceCase = subject(directory);

        assertThat(conformanceCase.bytes("input.ini", 2L)).containsExactly((byte) 'a', (byte) 'b');
        assertThatThrownBy(() -> conformanceCase.bytes("input.ini", 1L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("more than the limit of 1");
    }

    @Test
    @DisplayName("byte access wraps a missing file failure")
    void bytesWrapMissingFile(@NotNull @TempDir final Path directory) {
        assertThatThrownBy(() -> subject(directory).bytes("missing.ini"))
                .isInstanceOf(UncheckedIOException.class)
                .hasMessageStartingWith("cannot read fixture/missing.ini");
    }

    @Test
    @DisplayName("strict text decoding retains a UTF-8 byte-order mark")
    void textKeepsByteOrderMark(@NotNull @TempDir final Path directory) throws IOException {
        Files.write(directory.resolve("input.ini"), new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'a'});

        assertThat(subject(directory).text("input.ini")).isEqualTo("﻿a");
    }

    @Test
    @DisplayName("strict text decoding rejects malformed UTF-8")
    void textRejectsMalformedUtf8(@NotNull @TempDir final Path directory) throws IOException {
        Files.write(directory.resolve("input.ini"), new byte[] {(byte) 0xFF});

        assertThatThrownBy(() -> subject(directory).text("input.ini"))
                .isInstanceOf(UncheckedIOException.class)
                .hasMessage("fixture/input.ini is not valid UTF-8");
    }

    @Test
    @DisplayName("file access rejects parent, absolute, backslash, drive-relative and empty segments")
    void bytesRejectsUnsafePaths(@NotNull @TempDir final Path directory) {
        final ConformanceCase conformanceCase = subject(directory);

        assertThatThrownBy(() -> conformanceCase.bytes("../x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> conformanceCase.bytes("/abs")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> conformanceCase.bytes("a\\b")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> conformanceCase.bytes("D:x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> conformanceCase.bytes("a//b")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("file listing accepts the limit and rejects one entry over")
    void filesEnforcesTheInclusiveLimit(@NotNull @TempDir final Path directory) throws IOException {
        Files.writeString(directory.resolve("one.ini"), "a", StandardCharsets.UTF_8);
        final ConformanceCase conformanceCase = subject(directory);

        assertThat(conformanceCase.files(1)).containsExactly("one.ini");
        Files.writeString(directory.resolve("two.ini"), "b", StandardCharsets.UTF_8);
        assertThatThrownBy(() -> conformanceCase.files(1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("more than 1 directory entries");
    }

    @Test
    @DisplayName("files lists content in order and excludes manifest and expectations")
    void filesListsOnlyContent(@NotNull @TempDir final Path directory) throws IOException {
        final Path sub = Files.createDirectory(directory.resolve("sub"));
        Files.writeString(directory.resolve("case.json"), "{}", StandardCharsets.UTF_8);
        Files.writeString(directory.resolve("expected.tree"), "tree\n", StandardCharsets.UTF_8);
        Files.writeString(directory.resolve("input.ini"), "a=1\n", StandardCharsets.UTF_8);
        Files.writeString(sub.resolve("inc.ini"), "b=2\n", StandardCharsets.UTF_8);

        assertThat(subject(directory).files()).containsExactly("input.ini", "sub/inc.ini");
    }

    @Test
    @DisplayName("files exclude case-folded harness names on every file system")
    void filesExcludeCaseFoldedHarnessNames(@NotNull @TempDir final Path directory) throws IOException {
        Files.writeString(directory.resolve("Case.json"), "{}", StandardCharsets.UTF_8);
        Files.writeString(directory.resolve("Expected.model"), "model\n", StandardCharsets.UTF_8);
        Files.writeString(directory.resolve("input.ini"), "a=1\n", StandardCharsets.UTF_8);

        assertThat(subject(directory).files()).containsExactly("input.ini");
    }

    /**
     * Creates one case around a temporary directory with a minimal valid manifest value.
     *
     * @param directory case directory
     * @return immutable case subject
     */
    @NotNull
    private static ConformanceCase subject(@NotNull final Path directory) {
        final CaseManifest manifest = new CaseManifest(
                XiniLevel.INI, XiniProfile.INI_1, false, "input.ini", List.of("tree"), CaseHost.NONE);
        return new ConformanceCase("fixture", directory, manifest);
    }
}
