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
package de.splatgames.aether.xini.cli;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that a failure no command expects ends the run with status 4 and one line, in every command.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class InternalErrorTest {

    /**
     * Text that stands for a secret in the message of a failure.
     */
    @NotNull
    private static final String SECRET = "hunter2-in-a-message";

    @Test
    @DisplayName("an output that fails unexpectedly ends every command with 4, one line and no message of the failure")
    void unexpectedFailureOfTheOutput(@TempDir @NotNull final Path directory) {
        final Appendable broken = new Appendable() {
            @Override
            @NotNull
            public Appendable append(@NotNull final CharSequence text) {
                throw new IllegalStateException(SECRET);
            }

            @Override
            @NotNull
            public Appendable append(@NotNull final CharSequence text, final int start, final int end) {
                throw new IllegalStateException(SECRET);
            }

            @Override
            @NotNull
            public Appendable append(final char character) {
                throw new IllegalStateException(SECRET);
            }
        };
        for (final List<String> args : List.of(List.of("format", "--help"), List.of("migrate", "--help"),
                List.of("explain", "--help"), List.of("check", "--help"), List.of("export", "--help"),
                List.of("--help"), List.of("--version"))) {
            final StringBuilder err = new StringBuilder();
            final int status = XiniMain.run(args, broken, err, directory);
            assertInternalError(args.toString(), status, err.toString());
        }
    }

    @Test
    @DisplayName("a file system that fails unexpectedly ends format and migrate with 4 and one line")
    void unexpectedFailureOfTheFileSystem(@TempDir @NotNull final Path directory) throws IOException {
        final Path archive = directory.resolve("closed.zip");
        final Path working;
        try (FileSystem zip = FileSystems.newFileSystem(URI.create("jar:" + archive.toUri()),
                Map.of("create", "true"))) {
            Files.writeString(zip.getPath("/a.xini"), "#xini 1\nk = 1\n");
            Files.writeString(zip.getPath("/a.ini"), "k = v\n");
            working = zip.getPath("/");
        }
        for (final List<String> args : List.of(List.of("format", "a.xini"), List.of("format", "--check", "a.xini"),
                List.of("migrate", "a.ini"))) {
            final CliRun run = CliRun.run(working, args.toArray(String[]::new));
            assertInternalError(args.toString(), run.status(), run.err());
        }
    }

    /**
     * Asserts the status and the report of an internal error.
     *
     * @param command the command line, for the failure message
     * @param status the exit status
     * @param err what the run wrote to standard error
     */
    private static void assertInternalError(@NotNull final String command, final int status,
                                            @NotNull final String err) {
        assertAll(
                () -> assertThat(status).as(command + ": " + err).isEqualTo(4),
                () -> assertThat(err).as(command).contains("internal error").doesNotContain(SECRET),
                () -> assertThat(err.strip().lines()).as(command).hasSize(1));
    }
}
