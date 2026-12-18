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
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies {@code xini migrate} on files on disk.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MigrateCommandTest {

    @Test
    @DisplayName("migrate writes app.xini beside app.ini, keeping the byte-order mark and CRLF line endings")
    void writesDefaultTarget(@TempDir @NotNull final Path directory) throws IOException {
        Files.write(directory.resolve("app.ini"), bytes("\uFEFF[server]\r\nport = 1 ; note\r\n"));
        final CliRun run = CliRun.run(directory, "migrate", "app.ini");
        assertAll(
                () -> assertThat(run.status()).as(run.err()).isZero(),
                () -> assertThat(run.out()).isEmpty(),
                () -> assertThat(run.err()).isEmpty(),
                () -> assertThat(Files.readAllBytes(directory.resolve("app.xini")))
                        .isEqualTo(bytes("\uFEFF#xini 1\r\n[server]\r\nport = '1 ; note'\r\n")),
                () -> assertThat(Files.readString(directory.resolve("app.ini")))
                        .isEqualTo("\uFEFF[server]\r\nport = 1 ; note\r\n"));
    }

    @Test
    @DisplayName("a name without .ini gets .xini appended, and -o names another target")
    void targets(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("settings"), "k = v\n");
        final CliRun appended = CliRun.run(directory, "migrate", "settings");
        final CliRun named = CliRun.run(directory, "migrate", "-o", "other.xini", "settings");
        assertAll(
                () -> assertThat(appended.status()).as(appended.err()).isZero(),
                () -> assertThat(Files.readString(directory.resolve("settings.xini"))).isEqualTo("#xini 1\nk = v\n"),
                () -> assertThat(named.status()).as(named.err()).isZero(),
                () -> assertThat(Files.readString(directory.resolve("other.xini"))).isEqualTo("#xini 1\nk = v\n"));
    }

    @Test
    @DisplayName("-o - writes the result to standard output and creates no file")
    void outputDash(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("app.ini"), "k = v\n");
        final CliRun run = CliRun.run(directory, "migrate", "-o", "-", "app.ini");
        assertAll(
                () -> assertThat(run.status()).as(run.err()).isZero(),
                () -> assertThat(run.out()).isEqualTo("#xini 1\nk = v\n"),
                () -> assertThat(run.err()).isEmpty(),
                () -> assertThat(directory.resolve("-")).doesNotExist(),
                () -> assertThat(directory.resolve("app.xini")).doesNotExist());
    }

    @Test
    @DisplayName("-o - writes no byte-order mark even when the input had one")
    void outputDashHasNoMark(@TempDir @NotNull final Path directory) throws IOException {
        Files.write(directory.resolve("app.ini"), bytes("\uFEFFk = v\n"));
        final CliRun run = CliRun.run(directory, "migrate", "-o", "-", "app.ini");
        assertAll(
                () -> assertThat(run.status()).as(run.err()).isZero(),
                () -> assertThat(run.out()).doesNotStartWith("\uFEFF"),
                () -> assertThat(run.out()).isEqualTo("#xini 1\nk = v\n"));
    }

    @Test
    @DisplayName("an existing target is kept with XINI7152 unless --force replaces it")
    void existingTarget(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("app.ini"), "k = v\n");
        Files.writeString(directory.resolve("app.xini"), "old\n");
        final CliRun refused = CliRun.run(directory, "migrate", "app.ini");
        final String kept = Files.readString(directory.resolve("app.xini"));
        final CliRun forced = CliRun.run(directory, "migrate", "--force", "app.ini");
        assertAll(
                () -> assertThat(refused.status()).isEqualTo(1),
                () -> assertThat(refused.err())
                        .isEqualTo("error[XINI7152]: `app.xini` exists; pass `--force` to replace it\n"),
                () -> assertThat(kept).isEqualTo("old\n"),
                () -> assertThat(forced.status()).as(forced.err()).isZero(),
                () -> assertThat(Files.readString(directory.resolve("app.xini"))).isEqualTo("#xini 1\nk = v\n"));
    }

    @Test
    @DisplayName("a XINI-level file is refused with XINI7150 and nothing is written")
    void markerRefused(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("app.ini"), "#xini 1\nk = v\n");
        final CliRun run = CliRun.run(directory, "migrate", "app.ini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(1),
                () -> assertThat(run.err())
                        .isEqualTo("error[XINI7150]: `app.ini` already is a XINI-level file; nothing was written\n"),
                () -> assertThat(directory.resolve("app.xini")).doesNotExist());
    }

    @Test
    @DisplayName("a file with INI errors prints them, then XINI7151, and nothing is written")
    void iniErrorsRefused(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("app.ini"), "[server\nk = v\n");
        final CliRun run = CliRun.run(directory, "migrate", "--profile", "windows", "app.ini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(1),
                () -> assertThat(run.err()).startsWith("app.ini:1:").contains("error[XINI0020]")
                        .endsWith("error[XINI7151]: `app.ini` does not load at INI level under profile `windows`;"
                                + " nothing was written\n"),
                () -> assertThat(directory.resolve("app.xini")).doesNotExist());
    }

    @Test
    @DisplayName("--profile configparser reads ':' and continuation lines")
    void configparserProfile(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("app.ini"), "[s]\nHost: example.org\nlist = a\n  b\n");
        final CliRun run = CliRun.run(directory, "migrate", "--profile", "configparser", "app.ini");
        assertAll(
                () -> assertThat(run.status()).as(run.err()).isZero(),
                () -> assertThat(Files.readString(directory.resolve("app.xini")))
                        .isEqualTo("#xini 1\n[s]\nhost = example.org\nlist = \"a\\nb\"\n"));
    }

    @Test
    @DisplayName("usage errors end with exit 2 and write nothing")
    void usageErrors(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("app.ini"), "k = v\n");
        final CliRun profile = CliRun.run(directory, "migrate", "--profile", "java", "app.ini");
        final CliRun none = CliRun.run(directory, "migrate");
        final CliRun two = CliRun.run(directory, "migrate", "app.ini", "b.ini");
        final CliRun unknown = CliRun.run(directory, "migrate", "--fast", "app.ini");
        final CliRun noValue = CliRun.run(directory, "migrate", "app.ini", "--profile");
        assertAll(
                () -> assertThat(profile.status()).isEqualTo(2),
                () -> assertThat(profile.err()).isEqualTo("error[XINI7111]: option `--profile` does not accept"
                        + " `java`; expected `ini-1`, `windows` or `configparser`\n"),
                () -> assertThat(none.status()).isEqualTo(2),
                () -> assertThat(none.err()).contains("XINI7107"),
                () -> assertThat(two.status()).isEqualTo(2),
                () -> assertThat(two.err()).contains("XINI7107"),
                () -> assertThat(unknown.status()).isEqualTo(2),
                () -> assertThat(unknown.err()).contains("XINI7106"),
                () -> assertThat(noValue.status()).isEqualTo(2),
                () -> assertThat(noValue.err()).contains("XINI7107"),
                () -> assertThat(directory.resolve("app.xini")).doesNotExist());
    }

    @Test
    @DisplayName("a missing input is XINI7108 with exit 3")
    void readFailure(@TempDir @NotNull final Path directory) {
        final CliRun missing = CliRun.run(directory, "migrate", "absent.ini");
        assertAll(
                () -> assertThat(missing.status()).isEqualTo(3),
                () -> assertThat(missing.err())
                        .isEqualTo("error[XINI7108]: cannot read `absent.ini`: the file does not exist\n"));
    }

    @Test
    @DisplayName("a control character in a name is not printed")
    void controlCharacterInAName(@TempDir @NotNull final Path directory) throws IOException {
        assumeTrue("/".equals(directory.getFileSystem().getSeparator()),
                "Windows allows no control character in a file name");
        Files.writeString(directory.resolve("bell\u0007.ini"), "#xini 1\n");
        final CliRun bell = CliRun.run(directory, "migrate", "bell\u0007.ini");
        assertAll(
                () -> assertThat(bell.status()).isEqualTo(1),
                () -> assertThat(bell.err()).contains("XINI7150").doesNotContain("\u0007"));
    }

    @Test
    @DisplayName("--help prints the usage of migrate with exit 0")
    void help(@TempDir @NotNull final Path directory) {
        final CliRun run = CliRun.run(directory, "migrate", "--help");
        assertAll(
                () -> assertThat(run.status()).isZero(),
                () -> assertThat(run.out()).contains("xini migrate").contains("--profile"));
    }

    /**
     * Encodes a text as UTF-8.
     *
     * @param text the text
     * @return its UTF-8 bytes
     */
    private static byte @NotNull [] bytes(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
