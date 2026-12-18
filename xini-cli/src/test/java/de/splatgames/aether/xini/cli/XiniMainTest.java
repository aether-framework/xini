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

import de.splatgames.aether.xini.Xini;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies the dispatcher, its exit statuses and the check command's side effects.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniMainTest {

    @Test
    @DisplayName("every help form prints the usage to the output stream and exits 0")
    void helpPrintsUsage(@TempDir @NotNull final Path directory) {
        for (final String form : List.of("--help", "-h", "help")) {
            final CliRun run = CliRun.run(directory, form);
            assertAll(form,
                    () -> assertThat(run.status()).isZero(),
                    () -> assertThat(run.out()).startsWith("Usage: xini <command>")
                            .contains("  check <").contains("  explain <")
                            .contains("xini --explain <code>"),
                    () -> assertThat(run.err()).isEmpty());
        }
    }

    @Test
    @DisplayName("--version prints the facade version and exits 0")
    void versionPrintsFacadeVersion(@TempDir @NotNull final Path directory) {
        final CliRun run = CliRun.run(directory, "--version");
        assertAll(
                () -> assertThat(run.status()).isZero(),
                () -> assertThat(run.out()).isEqualTo("xini " + Xini.version() + "\n")
                        .matches("xini \\d+\\.\\d+\\.\\d+\\S*\n"),
                () -> assertThat(run.err()).isEmpty());
    }

    @Test
    @DisplayName("no command reports XINI7101 with the usage and exits 2")
    void noCommandIsUsageError(@TempDir @NotNull final Path directory) {
        final CliRun run = CliRun.run(directory);
        assertAll(
                () -> assertThat(run.status()).isEqualTo(2),
                () -> assertThat(run.out()).isEmpty(),
                () -> assertThat(run.err()).startsWith("error[XINI7101]: no command given")
                        .contains("Usage: xini <command>"));
    }

    @Test
    @DisplayName("an unknown command, an option or an argument file before the command reports XINI7100 and exits 2")
    void unknownCommandIsUsageError(@TempDir @NotNull final Path directory) {
        for (final String command : List.of("chek", "--color", "@args.txt", "--explain-cache")) {
            final CliRun run = CliRun.run(directory, command, "a.xini");
            assertAll(command,
                    () -> assertThat(run.status()).isEqualTo(2),
                    () -> assertThat(run.out()).isEmpty(),
                    () -> assertThat(run.err()).startsWith("error[XINI7100]: unknown command")
                            .contains(command)
                            .contains("expected `check`, `explain`, `export`, `format` or `migrate`"));
        }
    }

    @Test
    @DisplayName("an unknown command is shown truncated to 64 code points with control characters replaced")
    void unknownCommandIsShownSafely(@TempDir @NotNull final Path directory) {
        final String longCommand = "😀".repeat(70);
        final CliRun control = CliRun.run(directory, "a\u0007b\u001B[31mc");
        final CliRun truncated = CliRun.run(directory, longCommand);
        assertAll(
                () -> assertThat(control.err()).contains("a�b�[31mc").doesNotContain("\u0007")
                        .doesNotContain("\u001B"),
                () -> assertThat(truncated.err()).contains("😀".repeat(64))
                        .doesNotContain("😀".repeat(65)));
    }

    @Test
    @DisplayName("explain without exactly one code reports XINI7102 and exits 2")
    void explainArity(@TempDir @NotNull final Path directory) {
        final CliRun none = CliRun.run(directory, "explain");
        final CliRun two = CliRun.run(directory, "explain", "XINI0001", "XINI0002");
        assertAll(
                () -> assertThat(none.status()).isEqualTo(2),
                () -> assertThat(none.err())
                        .startsWith("error[XINI7102]: `explain` takes one diagnostic code, found 0"),
                () -> assertThat(two.status()).isEqualTo(2),
                () -> assertThat(two.err()).startsWith("error[XINI7102]: `explain` takes one diagnostic code, found 2"),
                () -> assertThat(two.out()).isEmpty());
    }

    @Test
    @DisplayName("check without input and check with an unknown option exit 2")
    void checkUsageErrors(@TempDir @NotNull final Path directory) {
        final CliRun empty = CliRun.run(directory, "check");
        final CliRun option = CliRun.run(directory, "check", "--bogus", "a.xini");
        assertAll(
                () -> assertThat(empty.status()).isEqualTo(2),
                () -> assertThat(empty.err()).contains("AN0811"),
                () -> assertThat(option.status()).isEqualTo(2),
                () -> assertThat(option.err()).contains("AN0800").contains("--bogus"));
    }

    @Test
    @DisplayName("check exits 0 when clean, 1 on an error and 1 on a warning under --werror")
    void checkStatuses(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("clean.xini"), "#xini 1\n[s]\nk = 1\n");
        Files.writeString(directory.resolve("error.xini"), "#xini 1\n[broken\n");
        Files.writeString(directory.resolve("warning.xini"), "#xini 1\nunit Ticks { t = 1 }\nd = 40t\n");
        final CliRun clean = CliRun.run(directory, "check", "clean.xini");
        final CliRun error = CliRun.run(directory, "check", "error.xini");
        final CliRun warning = CliRun.run(directory, "check", "warning.xini");
        final CliRun werror = CliRun.run(directory, "check", "--werror", "warning.xini");
        assertAll(
                () -> assertThat(clean.status()).isZero(),
                () -> assertThat(clean.out() + clean.err()).isEmpty(),
                () -> assertThat(error.status()).isEqualTo(1),
                () -> assertThat(error.err()).contains("error[XINI0020]"),
                () -> assertThat(warning.status()).isZero(),
                () -> assertThat(warning.err()).contains("warning[XINI1032]"),
                () -> assertThat(werror.status()).isEqualTo(1));
    }

    @Test
    @DisplayName("an unreadable input directory exits 3")
    void unreadableInputIsEnvironmentError(@TempDir @NotNull final Path directory) throws IOException {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        final Path locked = Files.createDirectory(directory.resolve("locked"));
        Files.writeString(locked.resolve("a.xini"), "#xini 1\n");
        Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("-wx------"));
        try {
            assumeTrue(!Files.isReadable(locked), "the process can still read the directory");
            final CliRun run = CliRun.run(directory, "check", "locked");
            assertThat(run.status()).as(run.err()).isEqualTo(3);
        } finally {
            Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("rwx------"));
        }
    }

    @Test
    @DisplayName("a null argument is rejected")
    void nullArgumentIsRejected(@TempDir @NotNull final Path directory) {
        final List<String> args = Arrays.asList("check", null);
        assertThatNullPointerException()
                .isThrownBy(() -> XiniMain.run(args, new StringBuilder(), new StringBuilder(), directory));
    }

    @Test
    @DisplayName("two runs in one process give independent results")
    void secondRunIsIndependent(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("bad.xini"), "#xini 1\n[broken\n");
        Files.writeString(directory.resolve("good.xini"), "#xini 1\nk = 1\n");
        final CliRun first = CliRun.run(directory, "check", "bad.xini");
        final CliRun second = CliRun.run(directory, "check", "good.xini");
        final CliRun third = CliRun.run(directory, "check", "bad.xini");
        assertAll(
                () -> assertThat(first.status()).isEqualTo(1),
                () -> assertThat(second.status()).isZero(),
                () -> assertThat(second.out() + second.err()).isEmpty(),
                () -> assertThat(third).isEqualTo(first));
    }

    @Test
    @DisplayName("check leaves no cache and no output directory behind")
    void checkHasNoSideEffects(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\n[broken\n");
        Files.writeString(directory.resolve("b.ini"), "[s]\nk = v\n");
        final CliRun run = CliRun.run(directory, "check", ".");
        final List<String> left = new ArrayList<>();
        try (Stream<Path> files = Files.walk(directory)) {
            files.map(path -> directory.relativize(path).toString()).forEach(left::add);
        }
        assertAll(
                () -> assertThat(run.status()).isEqualTo(1),
                () -> assertThat(left).containsExactlyInAnyOrder("", "a.xini", "b.ini"));
    }

    @Test
    @DisplayName("operands with spaces and non-ASCII characters work directly and through a quoted argument file")
    void windowsLikePaths(@TempDir @NotNull final Path directory) throws IOException {
        final Path folder = Files.createDirectory(directory.resolve("Mein Ordner äöü"));
        Files.writeString(folder.resolve("Grüße für dich.xini"), "#xini 1\n[broken\n");
        Files.writeString(directory.resolve("args.txt"),
                "\"Mein Ordner äöü/Grüße für dich.xini\"\n");
        final CliRun direct = CliRun.run(directory, "check", "--diagnostic-format", "short",
                "Mein Ordner äöü/Grüße für dich.xini");
        final CliRun argfile = CliRun.run(directory, "check", "--diagnostic-format", "short", "@args.txt");
        assertAll(
                () -> assertThat(direct.status()).isEqualTo(1),
                () -> assertThat(direct.err()).contains("Grüße für dich.xini:2:1: error[XINI0020]"),
                () -> assertThat(argfile.status()).isEqualTo(1),
                () -> assertThat(argfile.err()).isEqualTo(direct.err()));
    }
}
