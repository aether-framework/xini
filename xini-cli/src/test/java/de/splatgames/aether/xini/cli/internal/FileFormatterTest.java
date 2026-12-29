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


package de.splatgames.aether.xini.cli.internal;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies the file-level behaviour of {@code xini format}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FileFormatterTest {

    @Test
    @DisplayName("an interrupt arriving after the scan ends as cancelled, not as a failed write")
    void interruptDuringWriteIsCancelled(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("a.xini");
        Files.writeString(file, "#xini 1\nk   =    1\n");
        try {
            final FileFormatter.Outcome outcome = FileFormatter.format(file, directory, false, () -> {
                Thread.currentThread().interrupt();
                return false;
            });
            assertThat(outcome.status()).isEqualTo(ExitStatus.CANCELLED);
            assertThat(outcome.report()).isEmpty();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("a file larger than the byte limit is refused after a bounded read, however large the source is")
    void unboundedSourceIsRefused() {
        final Path zero = Path.of("/dev/zero");
        assumeTrue(Files.exists(zero), "needs /dev/zero");
        final FileFormatter.Outcome outcome = assertTimeoutPreemptively(Duration.ofSeconds(60),
                () -> FileFormatter.format(zero, Path.of("/"), false, () -> false));
        assertThat(outcome.status()).isEqualTo(ExitStatus.INPUT_ERRORS);
    }

    @Test
    @DisplayName("an interrupt between two files stops before the second is even read and ends as cancelled")
    void interruptBetweenFiles(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\nk   =    1\n");
        Files.writeString(directory.resolve("b.xini"), "#xini 1\nk   =    2\n");
        final StringBuilder err = new StringBuilder();
        try {
            final int status = FormatCommand.formatAll(List.of(directory.resolve("a.xini"),
                    directory.resolve("b.xini")), directory, false, err, () -> {
                        try {
                            Files.deleteIfExists(directory.resolve("b.xini"));
                        } catch (final IOException exception) {
                            throw new UncheckedIOException(exception);
                        }
                        Thread.currentThread().interrupt();
                    });
            assertThat(status).isEqualTo(ExitStatus.CANCELLED.code());
            assertThat(err.toString()).isEmpty();
            assertThat(Files.readString(directory.resolve("a.xini"))).isEqualTo("#xini 1\nk = 1\n");
            assertThat(Thread.currentThread().isInterrupted()).isFalse();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("an interrupt after a missing file keeps status 3, which ranks above cancellation")
    void interruptKeepsAWorseStatus(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\nk   =    1\n");
        Files.writeString(directory.resolve("b.xini"), "#xini 1\nk   =    2\n");
        final StringBuilder err = new StringBuilder();
        try {
            final int status = FormatCommand.formatAll(List.of(directory.resolve("missing.xini"),
                    directory.resolve("a.xini"), directory.resolve("b.xini")), directory, false, err,
                    () -> Thread.currentThread().interrupt());
            assertThat(status).as(err.toString()).isEqualTo(3);
            assertThat(Files.readString(directory.resolve("b.xini"))).isEqualTo("#xini 1\nk   =    2\n");
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("a scan warning does not set exit status 3")
    void scanWarningKeepsStatusZero(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\nk = 1\n");
        final Path other = Files.createDirectory(directory.resolve("other"));
        try {
            Files.createSymbolicLink(directory.resolve("link"), other);
        } catch (final IOException | UnsupportedOperationException exception) {
            assumeTrue(false, "symbolic links are not available");
        }
        final StringBuilder err = new StringBuilder();
        final int status = FormatCommand.formatAll(List.of(directory), directory, false, err, () -> { });
        assertThat(err.toString()).contains("AN0825");
        assertThat(status).isEqualTo(0);
    }

    @Test
    @DisplayName("an operand outside the working directory is refused by the scan with status 2, as check does")
    void operandOutsideWorkingDirectoryIsRefused(@TempDir @NotNull final Path directory,
                                                 @TempDir @NotNull final Path elsewhere) throws IOException {
        final Path file = elsewhere.resolve("o.xini");
        Files.writeString(file, "#xini 1\nk   =    1\n");
        final StringBuilder err = new StringBuilder();
        final int status = FormatCommand.formatAll(List.of(file), directory, false, err, () -> { });
        assertThat(err.toString()).contains("AN0824");
        assertThat(status).isEqualTo(ExitStatus.USAGE.code());
        assertThat(Files.readString(file)).isEqualTo("#xini 1\nk   =    1\n");
    }
}
