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
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Proves that no command waits on a special file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class SpecialFileCommandTest {

    /**
     * Bound of every command run here.
     */
    private static final Duration BOUND = Duration.ofSeconds(60);

    /**
     * Creates a named pipe without a writer, or skips the test.
     *
     * @param pipe path of the pipe
     * @throws IOException if the tool cannot be started
     * @throws InterruptedException if the test is interrupted
     */
    private static void pipe(@NotNull final Path pipe) throws IOException, InterruptedException {
        assumeTrue(pipe.getFileSystem().supportedFileAttributeViews().contains("posix"), "named pipes need POSIX");
        final Process process = new ProcessBuilder("mkfifo", pipe.toString()).start();
        assertThat(process.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(process.exitValue()).isZero();
    }

    /**
     * Runs one command within the bound.
     *
     * @param directory working directory
     * @param args command-line arguments
     * @return the outcome
     */
    @NotNull
    private static CliRun bounded(@NotNull final Path directory, @NotNull final String... args) {
        return assertTimeoutPreemptively(BOUND, () -> CliRun.run(directory, args));
    }

    @Test
    @DisplayName("a directory that holds a named pipe is checked")
    void checkOfADirectory(@TempDir @NotNull final Path directory) throws IOException, InterruptedException {
        final Path work = directory.toRealPath();
        Files.writeString(work.resolve("ok.xini"), "#xini 1\na = 1\n");
        pipe(work.resolve("pipe.xini"));

        assertThat(bounded(work, "check", ".").status()).isZero();
    }

    @Test
    @DisplayName("migrate refuses a named pipe as an operand it does not take, with status 2")
    void migrateOfAPipe(@TempDir @NotNull final Path directory) throws IOException, InterruptedException {
        final Path work = directory.toRealPath();
        pipe(work.resolve("old.ini"));

        final CliRun run = bounded(work, "migrate", "old.ini");

        assertThat(run.status()).isEqualTo(2);
        assertThat(run.err()).contains("XINI7107", "a regular file");
    }

    @Test
    @DisplayName("a link that leaves the checked directory is named by its own path")
    void linkOutOfTheDirectory(@TempDir @NotNull final Path directory) throws IOException {
        assumeTrue(directory.getFileSystem().supportedFileAttributeViews().contains("posix"), "links need POSIX");
        final Path base = directory.toRealPath();
        final Path work = Files.createDirectories(base.resolve("work"));
        final Path outside = Files.createDirectories(base.resolve("outside")).resolve("o.xini");
        Files.writeString(outside, "#xini 1\n");
        Files.createSymbolicLink(work.resolve("link.xini"), outside);

        final CliRun run = bounded(work, "check", ".");

        assertThat(run.out() + run.err()).doesNotContain("o.xini", "outside/");
    }
}
