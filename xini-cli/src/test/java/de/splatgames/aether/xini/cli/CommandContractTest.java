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
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Behaviour that the commands share: exit statuses, help, and what a command may not overwrite.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class CommandContractTest {

    /**
     * An INI file that migrates.
     */
    @NotNull
    private static final String INI = "[s]\nk=1\n";

    @Test
    @DisplayName("a missing input is status 3 and a directory without files status 2, in every command")
    void sameStatusInEveryCommand(@TempDir @NotNull final Path directory) throws IOException {
        Files.createDirectory(directory.resolve("empty"));
        final List<List<String>> commands = List.of(List.of("check"), List.of("export", "--format", "json", "-o",
                "out"), List.of("format"), List.of("format", "--check"), List.of("migrate"));
        for (final List<String> command : commands) {
            final CliRun missing = CliRun.run(directory, with(command, "nope.xini"));
            final CliRun empty = CliRun.run(directory, with(command, "empty"));
            assertAll(
                    () -> assertThat(missing.status()).as(command + ": " + missing.err()).isEqualTo(3),
                    () -> assertThat(missing.err()).as(command.toString()).isNotEmpty(),
                    () -> assertThat(empty.status()).as(command + ": " + empty.err()).isEqualTo(2),
                    () -> assertThat(empty.err()).as(command.toString()).isNotEmpty());
        }
    }

    @Test
    @DisplayName("standard input as an operand is a usage error in every command, also beside a missing input")
    void dashIsAUsageError(@TempDir @NotNull final Path directory) {
        for (final String[] args : new String[][]{{"check", "-"}, {"check", "-", "nope.xini"},
                {"export", "--format", "json", "-o", "out", "-"}, {"format", "-"}, {"migrate", "-"}}) {
            final CliRun run = CliRun.run(directory, args);
            assertThat(run.status()).as(String.join(" ", args) + ": " + run.err()).isEqualTo(2);
        }
    }

    @Test
    @DisplayName("a usage error stays status 2 when an input is missing too")
    void usageErrorWinsOverMissingInput(@TempDir @NotNull final Path directory) {
        for (final String command : List.of("check", "export")) {
            final CliRun run = CliRun.run(directory, command, "-F", "no-such-lint", "-A", "no-such-lint", "nope.xini");
            assertThat(run.status()).as(command + ": " + run.err()).isEqualTo(2);
        }
    }

    @Test
    @DisplayName("format names a missing input as typed")
    void formatNamesAMissingInputAsTyped(@TempDir @NotNull final Path directory) {
        final CliRun run = CliRun.run(directory, "format", "nope.xini");
        assertThat(run.err()).contains("input nope.xini does not exist");
    }

    @Test
    @DisplayName("the usage line of check and export names the command")
    void helpNamesTheCommand(@TempDir @NotNull final Path directory) {
        for (final String command : List.of("check", "export")) {
            final CliRun help = CliRun.run(directory, command, "--help");
            assertAll(
                    () -> assertThat(help.status()).isZero(),
                    () -> assertThat(help.out()).startsWith("Usage: xini " + command + " [options] [inputs...]"));
        }
    }

    @Test
    @DisplayName("migrate never writes over its input, with or without --force")
    void migrateKeepsItsInput(@TempDir @NotNull final Path directory) throws IOException {
        final Path input = directory.resolve("in.ini");
        Files.writeString(input, INI);
        for (final String[] args : new String[][]{{"migrate", "-o", "in.ini", "--force", "in.ini"},
                {"migrate", "-o", "./in.ini", "--force", "in.ini"}}) {
            final CliRun run = CliRun.run(directory, args);
            assertAll(
                    () -> assertThat(run.status()).as(run.err()).isEqualTo(1),
                    () -> assertThat(run.err()).contains("XINI7154"),
                    () -> assertThat(Files.readString(input)).isEqualTo(INI));
        }
    }

    @Test
    @DisplayName("migrate refuses a target that is a link to its input")
    void migrateKeepsItsInputThroughLinks(@TempDir @NotNull final Path directory) throws IOException {
        final Path input = directory.resolve("in.ini");
        Files.writeString(input, INI);
        try {
            Files.createSymbolicLink(directory.resolve("link.xini"), input);
        } catch (final IOException | UnsupportedOperationException exception) {
            assumeTrue(false, "no symbolic links");
        }
        final CliRun run = CliRun.run(directory, "migrate", "-o", "link.xini", "--force", "in.ini");
        assertAll(
                () -> assertThat(run.status()).as(run.err()).isEqualTo(1),
                () -> assertThat(run.err()).contains("XINI7154"),
                () -> assertThat(Files.readString(input)).isEqualTo(INI));
    }

    @Test
    @DisplayName("migrating a .xini file without a marker writes beside it as .migrated.xini")
    void migrateNamesAXiniInput(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("c.xini"), INI);
        final CliRun run = CliRun.run(directory, "migrate", "c.xini");
        assertAll(
                () -> assertThat(run.status()).as(run.err()).isZero(),
                () -> assertThat(directory.resolve("c.migrated.xini")).exists(),
                () -> assertThat(directory.resolve("c.xini.xini")).doesNotExist(),
                () -> assertThat(Files.readString(directory.resolve("c.xini"))).isEqualTo(INI));
    }

    @Test
    @DisplayName("a directory given with dot segments is shown without them")
    void dotSegmentsAreNotShown(@TempDir @NotNull final Path directory) throws IOException {
        Files.createDirectories(directory.resolve("p/sub"));
        Files.writeString(directory.resolve("p/a.xini"), "#xini 1\na = 1\n");
        try {
            Files.createSymbolicLink(directory.resolve("p/sub/loop"), directory.resolve("p"));
        } catch (final IOException | UnsupportedOperationException exception) {
            assumeTrue(false, "no symbolic links");
        }
        // The path of this warning has the separator of the platform, and a leading "." stays as typed.
        final String separator = directory.getFileSystem().getSeparator();
        for (final String operand : List.of("./p", "p/.")) {
            final CliRun run = CliRun.run(directory, "format", operand);
            assertThat(run.err()).as(operand)
                    .contains(String.join(separator, "p", "sub", "loop"))
                    .doesNotContain(separator + "." + separator);
        }
    }

    /**
     * Appends one operand to a command.
     *
     * @param command the command and its options
     * @param operand the operand
     * @return the arguments
     */
    @NotNull
    private static String[] with(@NotNull final List<String> command, @NotNull final String operand) {
        final String[] args = command.toArray(new String[command.size() + 1]);
        args[command.size()] = operand;
        return args;
    }
}
