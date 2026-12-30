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
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies {@code xini format} on files on disk.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FormatCommandTest {

    /**
     * A XINI-level file that the formatter changes.
     */
    @NotNull
    private static final String UNFORMATTED = "#xini 1\nk   =    1\n";

    /**
     * The same file after formatting.
     */
    @NotNull
    private static final String FORMATTED = "#xini 1\nk = 1\n";

    @Test
    @DisplayName("format rewrites a file, and a second run writes nothing")
    void secondRunWritesNothing(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("a.xini");
        Files.writeString(file, UNFORMATTED);
        final CliRun first = CliRun.run(directory, "format", "a.xini");
        assertThat(first.status()).as(first.err()).isZero();
        assertThat(Files.readString(file)).isEqualTo(FORMATTED);
        assertThat(file.toFile().setWritable(false)).isTrue();
        final CliRun second = CliRun.run(directory, "format", "a.xini");
        assertAll(
                () -> assertThat(second.status()).as(second.err()).isZero(),
                () -> assertThat(second.out()).isEmpty(),
                () -> assertThat(second.err()).isEmpty(),
                () -> assertThat(Files.readString(file)).isEqualTo(FORMATTED));
    }

    @Test
    @DisplayName("format --check writes nothing and reports each file that would change")
    void checkFailsOnUnformatted(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), UNFORMATTED);
        Files.writeString(directory.resolve("b.xini"), FORMATTED);
        final CliRun run = CliRun.run(directory, "format", "--check", ".");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(1),
                () -> assertThat(run.err()).isEqualTo("error[XINI7105]: `a.xini` is not formatted\n"),
                () -> assertThat(Files.readString(directory.resolve("a.xini"))).isEqualTo(UNFORMATTED),
                () -> assertThat(Files.readString(directory.resolve("b.xini"))).isEqualTo(FORMATTED));
    }

    @Test
    @DisplayName("format --check succeeds when nothing would change")
    void checkWritesNothing(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("b.xini"), FORMATTED);
        final CliRun run = CliRun.run(directory, "format", "--check", "b.xini");
        assertAll(
                () -> assertThat(run.status()).isZero(),
                () -> assertThat(run.err()).isEmpty(),
                () -> assertThat(Files.readString(directory.resolve("b.xini"))).isEqualTo(FORMATTED));
    }

    @Test
    @DisplayName("an INI-level file stays byte-identical and the formatter's note is not printed")
    void iniFileUntouched(@TempDir @NotNull final Path directory) throws IOException {
        final byte[] bytes = "[a]\nk   =    1\r\n".getBytes(StandardCharsets.UTF_8);
        Files.write(directory.resolve("a.ini"), bytes);
        final CliRun run = CliRun.run(directory, "format", "a.ini");
        assertAll(
                () -> assertThat(run.status()).isZero(),
                () -> assertThat(run.err()).isEmpty(),
                () -> assertThat(run.out()).isEmpty(),
                () -> assertThat(Files.readAllBytes(directory.resolve("a.ini"))).isEqualTo(bytes));
    }

    @Test
    @DisplayName("a byte-order mark and the charset survive formatting")
    void keepsMarkAndCharset(@TempDir @NotNull final Path directory) throws IOException {
        Files.write(directory.resolve("u8.xini"), concat(new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF},
                UNFORMATTED.getBytes(StandardCharsets.UTF_8)));
        Files.write(directory.resolve("u16.xini"), concat(new byte[] {(byte) 0xFE, (byte) 0xFF},
                UNFORMATTED.getBytes(StandardCharsets.UTF_16BE)));
        final CliRun run = CliRun.run(directory, "format", "u8.xini", "u16.xini");
        assertAll(
                () -> assertThat(run.status()).as(run.err()).isZero(),
                () -> assertThat(Files.readAllBytes(directory.resolve("u8.xini"))).isEqualTo(concat(
                        new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF},
                        FORMATTED.getBytes(StandardCharsets.UTF_8))),
                () -> assertThat(Files.readAllBytes(directory.resolve("u16.xini"))).isEqualTo(concat(
                        new byte[] {(byte) 0xFE, (byte) 0xFF}, FORMATTED.getBytes(StandardCharsets.UTF_16BE))));
    }

    @Test
    @DisplayName("a malformed file is reported without its bytes and the other files are formatted")
    void malformedFileReportedOthersFormatted(@TempDir @NotNull final Path directory) throws IOException {
        final byte[] bad = {'#', 'x', 'i', 'n', 'i', ' ', '1', '\n', 'k', ' ', '=', ' ', (byte) 0xC3, '\n'};
        Files.write(directory.resolve("bad.xini"), bad);
        Files.writeString(directory.resolve("good.xini"), UNFORMATTED);
        final CliRun run = CliRun.run(directory, "format", "bad.xini", "good.xini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(5),
                () -> assertThat(run.err()).contains("XINI0010").doesNotContain("C3").doesNotContain("Ã"),
                () -> assertThat(Files.readAllBytes(directory.resolve("bad.xini"))).isEqualTo(bad),
                () -> assertThat(Files.readString(directory.resolve("good.xini"))).isEqualTo(FORMATTED));
    }

    @Test
    @DisplayName("a symbolic link stays a link and its target receives the text")
    void keepsSymbolicLink(@TempDir @NotNull final Path directory) throws IOException {
        final Path target = directory.resolve("target.xini");
        Files.writeString(target, UNFORMATTED);
        final Path link = directory.resolve("link.xini");
        try {
            Files.createSymbolicLink(link, target.getFileName());
        } catch (final IOException | UnsupportedOperationException exception) {
            assumeTrue(false, "symbolic links are not available");
        }
        final CliRun run = CliRun.run(directory, "format", "link.xini");
        assertAll(
                () -> assertThat(run.status()).as(run.err()).isZero(),
                () -> assertThat(Files.isSymbolicLink(link)).isTrue(),
                () -> assertThat(Files.readString(target)).isEqualTo(FORMATTED));
    }

    @Test
    @DisplayName("a read-only file is not replaced")
    void readOnlyTargetRefused(@TempDir @NotNull final Path directory) throws IOException {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        final Path file = directory.resolve("a.xini");
        Files.writeString(file, UNFORMATTED);
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("r--r--r--"));
        final CliRun run = CliRun.run(directory, "format", "a.xini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(3),
                () -> assertThat(run.err()).startsWith("error[XINI7109]: cannot write `a.xini`: ")
                        .doesNotContain(directory.toString()),
                () -> assertThat(Files.readString(file)).isEqualTo(UNFORMATTED));
    }

    @Test
    @DisplayName("a file with a syntax error is reported, never rewritten, and fails a check")
    void syntaxErrorsLeaveTheFile(@TempDir @NotNull final Path directory) throws IOException {
        final String broken = "#xini 1\na   =   1\nb = [1,\nc   =   2\n";
        Files.writeString(directory.resolve("a.xini"), broken);
        for (final String[] args : new String[][]{{"format", "a.xini"}, {"format", "--check", "a.xini"}}) {
            final CliRun run = CliRun.run(directory, args);
            assertAll(
                    () -> assertThat(run.status()).as(run.err()).isEqualTo(5),
                    () -> assertThat(run.err()).contains("a.xini:").contains("error[XINI"),
                    () -> assertThat(Files.readString(directory.resolve("a.xini"))).isEqualTo(broken));
        }
    }

    @Test
    @DisplayName("a syntax error in an inactive branch is named too")
    void syntaxErrorInInactiveBranch(@TempDir @NotNull final Path directory) throws IOException {
        final String broken = "#xini 1\n#if UNDEFINED\nb = [1,\n#endif\nk   =    1\n";
        Files.writeString(directory.resolve("a.xini"), broken);
        final CliRun run = CliRun.run(directory, "format", "--check", "a.xini");
        assertAll(
                () -> assertThat(run.status()).as(run.err()).isEqualTo(5),
                () -> assertThat(run.err()).startsWith("a.xini:").contains("error[XINI"));
    }

    @Test
    @DisplayName("a marker that layout would move into place is named as the reason, after the error it causes")
    void markerRefusalIsNamed(@TempDir @NotNull final Path directory) throws IOException {
        final String text = "\n#xini 1\nk = 1\n";
        Files.writeString(directory.resolve("a.xini"), text);
        final CliRun run = CliRun.run(directory, "format", "a.xini");
        assertAll(
                () -> assertThat(run.status()).as(run.err()).isEqualTo(5),
                () -> assertThat(run.err()).containsSubsequence("error[XINI0003]", "warning[XINI7005]"),
                () -> assertThat(Files.readString(directory.resolve("a.xini"))).isEqualTo(text));
    }

    @Test
    @DisplayName("another error beside a misplaced marker is still reported")
    void errorBesideMisplacedMarkerIsReported(@TempDir @NotNull final Path directory) throws IOException {
        final String text = "\n#xini 1\n@@@\n";
        Files.writeString(directory.resolve("a.xini"), text);
        final CliRun run = CliRun.run(directory, "format", "a.xini");
        assertAll(
                () -> assertThat(run.status()).as(run.err()).isEqualTo(5),
                () -> assertThat(run.err()).contains("error[XINI0003]").contains("error[XINI0050]"),
                () -> assertThat(Files.readString(directory.resolve("a.xini"))).isEqualTo(text));
    }

    @Test
    @DisplayName("a syntax error message keeps the value of a secret key to itself")
    void syntaxErrorHidesSecrets(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\nsecret list = [1, \"hunter2\",\n");
        final CliRun run = CliRun.run(directory, "format", "a.xini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(5),
                () -> assertThat(run.err()).isNotEmpty().doesNotContain("hunter2"));
    }

    @Test
    @DisplayName("an error that only a load finds does not keep a file from being formatted")
    void loadErrorsDoNotBlock(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\n#include 'missing.xini'\nk   =    1\n");
        final CliRun run = CliRun.run(directory, "format", "a.xini");
        assertAll(
                () -> assertThat(run.status()).as(run.err()).isZero(),
                () -> assertThat(run.err()).isEmpty(),
                () -> assertThat(Files.readString(directory.resolve("a.xini")))
                        .isEqualTo("#xini 1\n#include 'missing.xini'\nk = 1\n"));
    }

    @Test
    @DisplayName("an error in an inactive branch is no error for format, as it is none for check")
    void inactiveBranchErrorsAreNoErrors(@TempDir @NotNull final Path directory) throws IOException {
        final String text = "#xini 1\n#if false\n= v\n#endif\nk = 1\n";
        Files.writeString(directory.resolve("a.xini"), text);
        final CliRun check = CliRun.run(directory, "check", "a.xini");
        final CliRun formatted = CliRun.run(directory, "format", "--check", "a.xini");
        assertAll(
                () -> assertThat(check.status()).as(check.err()).isZero(),
                () -> assertThat(formatted.status()).as(formatted.err()).isZero(),
                () -> assertThat(formatted.err()).doesNotContain("error["));
        Files.writeString(directory.resolve("a.xini"), text.replace("k = 1", "k   =   1"));
        final CliRun run = CliRun.run(directory, "format", "a.xini");
        assertAll(
                () -> assertThat(run.status()).as(run.err()).isZero(),
                () -> assertThat(run.err()).doesNotContain("error["),
                () -> assertThat(Files.readString(directory.resolve("a.xini"))).isEqualTo(text));
    }

    @Test
    @DisplayName("only the syntax errors of the formatted file are reported")
    void includedFileErrorsAreNotReported(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("main.xini"), "#xini 1\n#include 'inc.xini'\nb = [1,\n");
        Files.writeString(directory.resolve("inc.xini"), "#xini 1\nq = [2,\n");
        final CliRun run = CliRun.run(directory, "format", "--check", "main.xini");
        assertAll(
                () -> assertThat(run.status()).as(run.err()).isEqualTo(5),
                () -> assertThat(run.err()).contains("main.xini:").doesNotContain("inc.xini:"));
    }

    @Test
    @DisplayName("a file of a directory that does not decode is named")
    void undecodableFileIsNamed(@TempDir @NotNull final Path directory) throws IOException {
        final byte[] malformed = {'a', ' ', '=', ' ', '"', (byte) 0xFF, (byte) 0xFE, '"', '\n'};
        Files.write(directory.resolve("bad.xini"), malformed);
        final CliRun run = CliRun.run(directory, "format", "--check", ".");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(5),
                () -> assertThat(run.err()).startsWith("bad.xini: error[XINI0010]"));
    }

    @Test
    @DisplayName("a file name with a newline and a bidi control stays on one line in every report")
    void hostileFileNameStaysOnOneLine(@TempDir @NotNull final Path directory) throws IOException {
        assumeTrue("/".equals(directory.getFileSystem().getSeparator()), "Windows allows no line feed in a file name");
        Files.writeString(directory.resolve("a\nb\u202Ec.xini"), UNFORMATTED);
        final byte[] malformed = {'k', '=', (byte) 0xC3, '\n'};
        Files.write(directory.resolve("d\ne\u202Ef.xini"), malformed);
        final CliRun run = CliRun.run(directory, "format", "--check", ".");
        assertAll(
                () -> assertThat(run.err()).doesNotContain("\u202E"),
                () -> assertThat(run.err().lines().count()).isEqualTo(
                        run.err().chars().filter(ch -> ch == '\n').count()),
                () -> assertThat(run.err().lines()).allMatch(line -> line.matches(
                        "(d[^ ]*f\\.xini: )?(error|warning|info)\\[.*")),
                () -> assertThat(run.err().lines()).anyMatch(line -> line.matches("d.*f\\.xini: error\\[.*")));
    }

    @Test
    @DisplayName("usage errors and help")
    void usage(@TempDir @NotNull final Path directory) {
        final CliRun none = CliRun.run(directory, "format");
        final CliRun unknown = CliRun.run(directory, "format", "--wrap", "a.xini");
        final CliRun help = CliRun.run(directory, "format", "--help");
        assertAll(
                () -> assertThat(none.status()).isEqualTo(2),
                () -> assertThat(none.err()).isEqualTo("error[XINI7107]: `format` needs a file or directory\n"),
                () -> assertThat(unknown.status()).isEqualTo(2),
                () -> assertThat(unknown.err()).isEqualTo("error[XINI7106]: unknown option `--wrap` for `format`\n"),
                () -> assertThat(help.status()).isZero(),
                () -> assertThat(help.out()).startsWith("Usage: xini format [--check] <files or directories>\n"),
                () -> assertThat(help.out()).contains("The layout is not stable before XINI 1.0"));
    }

    @Test
    @DisplayName("an interrupt before a file ends the run with 130 and leaves the file untouched")
    void cancelledBetweenFiles(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), UNFORMATTED);
        Thread.currentThread().interrupt();
        final CliRun run;
        try {
            run = CliRun.run(directory, "format", "a.xini");
        } finally {
            Thread.interrupted();
        }
        assertAll(
                () -> assertThat(run.status()).isEqualTo(130),
                () -> assertThat(Files.readString(directory.resolve("a.xini"))).isEqualTo(UNFORMATTED));
    }

    /**
     * Joins two byte arrays.
     *
     * @param first leading bytes
     * @param second trailing bytes
     * @return a new array
     */
    private static byte @NotNull [] concat(@NotNull final byte @NotNull [] first,
                                             @NotNull final byte @NotNull [] second) {
        final byte[] joined = new byte[first.length + second.length];
        System.arraycopy(first, 0, joined, 0, first.length);
        System.arraycopy(second, 0, joined, first.length, second.length);
        return joined;
    }
}
