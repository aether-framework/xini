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

import de.splatgames.aether.xini.cli.internal.CommandStatuses;
import de.splatgames.aether.xini.cli.internal.ExitStatus;
import de.splatgames.aether.xini.load.XiniLimits;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the one exit status table of every command: each status a command can return, and its help naming them.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class ExitStatusTableTest {

    /**
     * A formatted XINI-level file without errors.
     */
    @NotNull
    private static final String CLEAN = "#xini 1\nk = 1\n";

    /**
     * A XINI-level file without errors that the formatter changes.
     */
    @NotNull
    private static final String UNFORMATTED = "#xini 1\nk   =    1\n";

    /**
     * A XINI-level file with a syntax error.
     */
    @NotNull
    private static final String BROKEN = "#xini 1\n[server\nk = 1\n";

    @Test
    @DisplayName("format --check: 0 clean, 1 would change, 5 syntax error, 3 missing, 2 usage or no file")
    void formatCheck(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("clean.xini"), CLEAN);
        Files.writeString(directory.resolve("ugly.xini"), UNFORMATTED);
        Files.writeString(directory.resolve("broken.xini"), BROKEN);
        Files.createDirectory(directory.resolve("empty"));
        final CliRun clean = CliRun.run(directory, "format", "--check", "clean.xini");
        final CliRun ugly = CliRun.run(directory, "format", "--check", "ugly.xini");
        final CliRun broken = CliRun.run(directory, "format", "--check", "broken.xini");
        final CliRun both = CliRun.run(directory, "format", "--check", "ugly.xini", "broken.xini");
        final CliRun missing = CliRun.run(directory, "format", "--check", "missing.xini");
        final CliRun usage = CliRun.run(directory, "format", "--check", "--bogus", "clean.xini");
        final CliRun none = CliRun.run(directory, "format", "--check", "empty");
        assertAll(
                () -> assertThat(clean.status()).as(clean.err()).isZero(),
                () -> assertThat(ugly.status()).as(ugly.err()).isEqualTo(1),
                () -> assertThat(broken.status()).as(broken.err()).isEqualTo(5),
                () -> assertThat(both.status()).as(both.err()).isEqualTo(5),
                () -> assertThat(missing.status()).as(missing.err()).isEqualTo(3),
                () -> assertThat(usage.status()).as(usage.err()).isEqualTo(2),
                () -> assertThat(none.status()).as(none.err()).isEqualTo(2));
    }

    @Test
    @DisplayName("format: 0 formatted, 5 syntax error, the broken file left as it is")
    void formatInPlace(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("ugly.xini"), UNFORMATTED);
        Files.writeString(directory.resolve("broken.xini"), BROKEN);
        final CliRun ugly = CliRun.run(directory, "format", "ugly.xini");
        final CliRun broken = CliRun.run(directory, "format", "broken.xini");
        assertAll(
                () -> assertThat(ugly.status()).as(ugly.err()).isZero(),
                () -> assertThat(Files.readString(directory.resolve("ugly.xini"))).isEqualTo(CLEAN),
                () -> assertThat(broken.status()).as(broken.err()).isEqualTo(5),
                () -> assertThat(Files.readString(directory.resolve("broken.xini"))).isEqualTo(BROKEN));
    }

    @Test
    @DisplayName("check: 0 clean, 1 errors, 3 missing, 2 usage")
    void check(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("clean.xini"), CLEAN);
        Files.writeString(directory.resolve("broken.xini"), BROKEN);
        final CliRun clean = CliRun.run(directory, "check", "clean.xini");
        final CliRun broken = CliRun.run(directory, "check", "broken.xini");
        final CliRun missing = CliRun.run(directory, "check", "missing.xini");
        final CliRun usage = CliRun.run(directory, "check", "--bogus", "clean.xini");
        assertAll(
                () -> assertThat(clean.status()).as(clean.err()).isZero(),
                () -> assertThat(broken.status()).as(broken.err()).isEqualTo(1),
                () -> assertThat(missing.status()).as(missing.err()).isEqualTo(3),
                () -> assertThat(usage.status()).as(usage.err()).isEqualTo(2));
    }

    @Test
    @DisplayName("export: 0 written, 1 errors, 3 missing, 2 usage")
    void export(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("clean.xini"), CLEAN);
        Files.writeString(directory.resolve("broken.xini"), BROKEN);
        final CliRun clean = CliRun.run(directory, "export", "--format", "json", "-o", "out1", "clean.xini");
        final CliRun broken = CliRun.run(directory, "export", "--format", "json", "-o", "out2", "broken.xini");
        final CliRun missing = CliRun.run(directory, "export", "--format", "json", "-o", "out3", "missing.xini");
        final CliRun usage = CliRun.run(directory, "export", "--format", "yaml", "-o", "out4", "clean.xini");
        assertAll(
                () -> assertThat(clean.status()).as(clean.err()).isZero(),
                () -> assertThat(broken.status()).as(broken.err()).isEqualTo(1),
                () -> assertThat(missing.status()).as(missing.err()).isEqualTo(3),
                () -> assertThat(usage.status()).as(usage.err()).isEqualTo(2));
    }

    @Test
    @DisplayName("migrate: 0 migrated, 1 refused, 5 not loading at INI level, 3 missing, 2 usage")
    void migrate(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("plain.ini"), "k = v\n");
        Files.writeString(directory.resolve("already.ini"), CLEAN);
        Files.writeString(directory.resolve("broken.ini"), "[server\nk = v\n");
        final CliRun migrated = CliRun.run(directory, "migrate", "plain.ini");
        final CliRun refused = CliRun.run(directory, "migrate", "already.ini");
        final CliRun broken = CliRun.run(directory, "migrate", "--profile", "windows", "broken.ini");
        final CliRun missing = CliRun.run(directory, "migrate", "missing.ini");
        final CliRun usage = CliRun.run(directory, "migrate", "--bogus", "plain.ini");
        assertAll(
                () -> assertThat(migrated.status()).as(migrated.err()).isZero(),
                () -> assertThat(refused.status()).as(refused.err()).isEqualTo(1),
                () -> assertThat(broken.status()).as(broken.err()).isEqualTo(5),
                () -> assertThat(directory.resolve("broken.xini")).doesNotExist(),
                () -> assertThat(missing.status()).as(missing.err()).isEqualTo(3),
                () -> assertThat(usage.status()).as(usage.err()).isEqualTo(2));
    }

    @Test
    @DisplayName("explain: 0 explained, 2 unknown code or wrong count")
    void explain(@TempDir @NotNull final Path directory) {
        final CliRun known = CliRun.run(directory, "explain", "XINI7105");
        final CliRun unknown = CliRun.run(directory, "explain", "XINI9999");
        final CliRun none = CliRun.run(directory, "explain");
        assertAll(
                () -> assertThat(known.status()).as(known.err()).isZero(),
                () -> assertThat(unknown.status()).as(unknown.err()).isEqualTo(2),
                () -> assertThat(none.status()).as(none.err()).isEqualTo(2));
    }

    @Test
    @DisplayName("format --check in CI: a missing file outranks a change and a syntax error; `-` is usage or missing")
    void formatCombinations(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("ugly.xini"), UNFORMATTED);
        Files.writeString(directory.resolve("broken.xini"), BROKEN);
        Files.createDirectory(directory.resolve("empty"));
        oversized(directory.resolve("huge.xini"));
        final CliRun missingAndUgly = CliRun.run(directory, "format", "--check", "missing.xini", "ugly.xini");
        final CliRun missingAndBroken = CliRun.run(directory, "format", "--check", "missing.xini", "broken.xini");
        final CliRun uglyAndBroken = CliRun.run(directory, "format", "--check", "ugly.xini", "broken.xini");
        final CliRun empty = CliRun.run(directory, "format", "--check", "empty");
        final CliRun dash = CliRun.run(directory, "format", "--check", "-");
        final CliRun dashFile = CliRun.run(directory, "format", "--check", "--", "-");
        final CliRun huge = CliRun.run(directory, "format", "--check", "huge.xini");
        assertAll(
                () -> assertThat(missingAndUgly.status()).as(missingAndUgly.err()).isEqualTo(3),
                () -> assertThat(missingAndBroken.status()).as(missingAndBroken.err()).isEqualTo(3),
                () -> assertThat(uglyAndBroken.status()).as(uglyAndBroken.err()).isEqualTo(5),
                () -> assertThat(empty.status()).as(empty.err()).isEqualTo(2),
                () -> assertThat(dash.status()).as(dash.err()).isEqualTo(2),
                () -> assertThat(dashFile.status()).as(dashFile.err()).isEqualTo(3),
                () -> assertThat(huge.status()).as(huge.err()).isEqualTo(5));
    }

    @Test
    @DisplayName("format: a file the formatter refuses ends with 5 and names its first load error before the refusal")
    void formatRefusalNamesTheError(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("late.xini"), "\n#xini 1\nk = 1\n");
        final CliRun run = CliRun.run(directory, "format", "--check", "late.xini");
        assertAll(
                () -> assertThat(run.status()).as(run.err()).isEqualTo(5),
                () -> assertThat(run.err()).containsSubsequence("error[XINI0003]", "warning[XINI7005]"));
    }

    @Test
    @DisplayName("migrate in CI: 1 already XINI, existing target or target is input, 2 a directory, 5 too large")
    void migrateCombinations(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("already.ini"), CLEAN);
        Files.writeString(directory.resolve("plain.ini"), "k = v\n");
        Files.writeString(directory.resolve("plain.xini"), "k = old\n");
        Files.createDirectory(directory.resolve("folder"));
        oversized(directory.resolve("huge.ini"));
        final CliRun already = CliRun.run(directory, "migrate", "already.ini");
        final CliRun exists = CliRun.run(directory, "migrate", "plain.ini");
        final CliRun self = CliRun.run(directory, "migrate", "--force", "-o", "plain.ini", "plain.ini");
        final CliRun folder = CliRun.run(directory, "migrate", "folder");
        final CliRun huge = CliRun.run(directory, "migrate", "huge.ini");
        assertAll(
                () -> assertThat(already.status()).as(already.err()).isEqualTo(1),
                () -> assertThat(exists.status()).as(exists.err()).isEqualTo(1),
                () -> assertThat(exists.err()).contains("XINI7152"),
                () -> assertThat(self.status()).as(self.err()).isEqualTo(1),
                () -> assertThat(self.err()).contains("XINI7154").doesNotContain("XINI7109"),
                () -> assertThat(Files.readString(directory.resolve("plain.ini"))).isEqualTo("k = v\n"),
                () -> assertThat(folder.status()).as(folder.err()).isEqualTo(2),
                () -> assertThat(huge.status()).as(huge.err()).isEqualTo(5));
    }

    @Test
    @DisplayName("the help of every command names each exit status that command can return")
    void helpNamesTheStatuses(@TempDir @NotNull final Path directory) {
        final Map<List<String>, List<Integer>> statuses = new LinkedHashMap<>();
        statuses.put(List.of("--help"), codes(CommandStatuses.anyCommand()));
        for (final CommandStatuses command : CommandStatuses.values()) {
            statuses.put(List.of(command.command(), "--help"), codes(command.statuses()));
        }
        assertThat(statuses.get(List.of("explain", "--help"))).isEqualTo(List.of(0, 1, 2, 4));
        assertThat(statuses.get(List.of("--help"))).isEqualTo(List.of(0, 1, 2, 3, 4, 5, 130));
        statuses.forEach((command, codes) -> {
            final CliRun help = CliRun.run(directory, command.toArray(String[]::new));
            final String text = help.out().replaceAll("\\s+", " ");
            assertThat(help.status()).as(command.toString()).isZero();
            assertThat(text).as(command.toString()).contains("Exit status");
            final String line = text.substring(text.indexOf("Exit status"));
            final List<Integer> named = Pattern.compile("[:,] (\\d+) ").matcher(line).results()
                    .map(match -> Integer.valueOf(match.group(1))).toList();
            assertThat(named).as(command.toString()).isEqualTo(codes);
        });
    }

    /**
     * Creates a file one byte larger than the facade's file size limit, without writing its bytes one by one.
     *
     * @param file the file to create
     * @throws IOException if the file cannot be created
     */
    private static void oversized(@NotNull final Path file) throws IOException {
        try (RandomAccessFile out = new RandomAccessFile(file.toFile(), "rw")) {
            out.setLength(XiniLimits.defaults().maxFileBytes() + 1L);
        }
    }

    /**
     * Returns the numbers of statuses, in ascending order.
     *
     * @param statuses the statuses
     * @return their numbers
     */
    @NotNull
    private static List<Integer> codes(@NotNull final Set<ExitStatus> statuses) {
        return statuses.stream().map(ExitStatus::code).sorted().toList();
    }
}
