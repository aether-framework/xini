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

import de.splatgames.aether.nodes.testkit.SnapshotMismatchError;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies exact read-only comparison of frozen expectations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FrozenExpectationsTest {

    @Test
    @DisplayName("equal text passes without changing its file")
    void equalTextPasses(@NotNull @TempDir final Path root) throws IOException {
        final Path file = root.resolve("a.model");
        Files.writeString(file, "a\n", StandardCharsets.UTF_8);

        assertThatCode(() -> FrozenExpectations.assertMatches(file, "a\n")).doesNotThrowAnyException();
        assertThat(Files.readAllBytes(file)).containsExactly(0x61, 0x0A);
    }

    @Test
    @DisplayName("an empty file exactly matches empty text")
    void emptyFileMatchesEmptyText(@NotNull @TempDir final Path root) throws IOException {
        final Path file = Files.createFile(root.resolve("empty.model"));

        assertThatCode(() -> FrozenExpectations.assertMatches(file, "")).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("a difference fails and leaves every file byte unchanged")
    void aDifferenceFailsAndLeavesTheFile(@NotNull @TempDir final Path root) throws IOException {
        final Path file = root.resolve("a.model");
        final byte[] expectedBytes = "old\n".getBytes(StandardCharsets.UTF_8);
        Files.write(file, expectedBytes);

        assertThatThrownBy(() -> FrozenExpectations.assertMatches(file, "new\n"))
                .isInstanceOf(SnapshotMismatchError.class)
                .hasMessageContaining("frozen expectation differs");
        assertThat(Files.readAllBytes(file)).containsExactly(expectedBytes);
    }

    @Test
    @DisplayName("a missing expectation fails and is not created")
    void aMissingFileFailsAndIsNotCreated(@NotNull @TempDir final Path root) {
        final Path file = root.resolve("missing.model");

        assertThatThrownBy(() -> FrozenExpectations.assertMatches(file, "new\n"))
                .isInstanceOf(SnapshotMismatchError.class)
                .hasMessageContaining("frozen expectation is missing");
        assertThat(file).doesNotExist();
    }

    @Test
    @DisplayName("line endings are not folded")
    void lineEndingsAreNotFolded(@NotNull @TempDir final Path root) throws IOException {
        final Path file = root.resolve("a.model");
        Files.write(file, new byte[] {'a', '\r', '\n'});

        assertThatThrownBy(() -> FrozenExpectations.assertMatches(file, "a\n"))
                .isInstanceOf(SnapshotMismatchError.class);
    }

    @Test
    @DisplayName("a missing final line feed is a difference")
    void aMissingFinalLineFeedIsADifference(@NotNull @TempDir final Path root) throws IOException {
        final Path file = root.resolve("a.model");
        Files.writeString(file, "a", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> FrozenExpectations.assertMatches(file, "a\n"))
                .isInstanceOf(SnapshotMismatchError.class);
    }

    @Test
    @DisplayName("bytes that are not UTF-8 fail as a frozen mismatch")
    void bytesThatAreNotUtf8Fail(@NotNull @TempDir final Path root) throws IOException {
        final Path file = root.resolve("a.model");
        Files.write(file, new byte[] {(byte) 0xC3});

        assertThatThrownBy(() -> FrozenExpectations.assertMatches(file, ""))
                .isInstanceOf(SnapshotMismatchError.class)
                .hasMessageContaining("frozen expectation differs");
    }

    @Test
    @DisplayName("a directory cannot stand in for a frozen expectation")
    void aDirectoryIsRejected(@NotNull @TempDir final Path root) throws IOException {
        final Path directory = Files.createDirectory(root.resolve("a.model"));

        assertThatThrownBy(() -> FrozenExpectations.assertMatches(directory, ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("directory");
    }

    @Test
    @DisplayName("frozen comparison rejects null arguments")
    void rejectsNull() {
        assertThatThrownBy(() -> FrozenExpectations.assertMatches(null, ""))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("file");
        assertThatThrownBy(() -> FrozenExpectations.assertMatches(Path.of("a.model"), null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("actual");
    }
}
