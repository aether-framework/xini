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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the refusals of {@code xini export} that keep a run from reading what it writes or from reaching the
 * driver's own duplicate-output error.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExportRefusalsTest {

    @Test
    @DisplayName("an output that is the input itself is refused with XINI7112, exit 2; the input stays")
    void outputEqualsInput(@TempDir @NotNull final Path directory) throws IOException {
        final String original = "#xini 1\n[s]\nk = 1\n";
        Files.writeString(directory.resolve("a.xini"), original);
        final CliRun run = CliRun.run(directory, "export", "--format", "xini", "-o", ".", "a.xini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(2),
                () -> assertThat(run.err()).contains("XINI7112").contains("a.xini"),
                () -> assertThat(Files.readString(directory.resolve("a.xini"))).isEqualTo(original));
    }

    @Test
    @DisplayName("an output directory that holds a selected input is refused before anything is written")
    void outputDirectoryContainsInput(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\nk = 1\n");
        final CliRun run = CliRun.run(directory, "export", "--format", "json", "-o", ".", "a.xini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(2),
                () -> assertThat(run.err()).contains("XINI7112"),
                () -> assertThat(directory.resolve("a.json")).doesNotExist());
    }

    @Test
    @DisplayName("an output directory reached through a symbolic link is compared by real path")
    void outputDirectoryThroughLink(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\nk = 1\n");
        try {
            Files.createSymbolicLink(directory.resolve("link"), directory);
        } catch (final IOException | UnsupportedOperationException exception) {
            assumeThat(exception).as("symbolic links are not available").isNull();
        }
        final CliRun run = CliRun.run(directory, "export", "--format", "xini", "-o", "link", "a.xini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(2),
                () -> assertThat(run.err()).contains("XINI7112"),
                () -> assertThat(Files.readString(directory.resolve("a.xini"))).isEqualTo("#xini 1\nk = 1\n"));
    }

    @Test
    @DisplayName("-o equal to the operand directory is a usage error, never the driver's AN0836")
    void outputIsOperandDirectory(@TempDir @NotNull final Path directory) throws IOException {
        Files.createDirectory(directory.resolve("sub"));
        Files.writeString(directory.resolve("sub/a.ini"), "[s]\nk = v\n");
        Files.writeString(directory.resolve("sub/a.xini"), "#xini 1\nk = 1\n");
        final CliRun sub = CliRun.run(directory, "export", "--format", "json", "-o", "sub", "sub");
        final CliRun dot = CliRun.run(directory, "export", "--format", "json", "-o", ".", ".");
        assertAll(
                () -> assertThat(sub.status()).isEqualTo(2),
                () -> assertThat(sub.err()).doesNotContain("AN0836").contains("XINI7112"),
                () -> assertThat(dot.status()).isEqualTo(2),
                () -> assertThat(dot.err()).doesNotContain("AN0836").contains("XINI7112"),
                () -> assertThat(directory.resolve("sub/a.json")).doesNotExist(),
                () -> assertThat(directory.resolve("a.json")).doesNotExist());
    }

    @Test
    @DisplayName("a directory named .aether-nodes is reserved below the operand root only, as the driver has it")
    void reservedSegmentIsRelativeToTheRoot(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = Files.createDirectories(directory.resolve(".aether-nodes/p"));
        Files.writeString(root.resolve("a.ini"), "[s]\nk = v\n");
        Files.writeString(root.resolve("a.xini"), "#xini 1\nk = 1\n");
        Files.createDirectories(directory.resolve("q/.aether-nodes"));
        Files.writeString(directory.resolve("q/.aether-nodes/b.ini"), "k = v\n");
        Files.writeString(directory.resolve("q/.aether-nodes/b.xini"), "#xini 1\nk = 1\n");
        final CliRun inside = CliRun.run(directory, "export", "--format", "json", "-o", "out", ".aether-nodes/p");
        final CliRun below = CliRun.run(directory, "export", "--format", "json", "-o", "out2", "q");
        assertAll(
                () -> assertThat(inside.status()).isEqualTo(2),
                () -> assertThat(inside.err()).doesNotContain("AN0836").contains("XINI7110"),
                () -> assertThat(below.status()).isEqualTo(2),
                () -> assertThat(below.err()).contains("AN0811").doesNotContain("XINI7110"),
                () -> assertThat(directory.resolve("out2")).doesNotExist());
    }

    @Test
    @DisplayName("outputs that differ only in case collide on every system")
    void collisionIgnoresCase(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("A.ini"), "k = v\n");
        Files.writeString(directory.resolve("a.xini"), "#xini 1\nk = 1\n");
        final CliRun run = CliRun.run(directory, "export", "--format", "json", "-o", "out", "A.ini", "a.xini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(2),
                () -> assertThat(run.err()).contains("XINI7110").doesNotContain("AN0836"),
                () -> assertThat(directory.resolve("out")).doesNotExist());
    }

    @Test
    @DisplayName("a key without a delimiter exports as the INI-1 model has it: present with the empty string")
    void keyWithoutDelimiter(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.ini"), "flag\n[s]\nflag\nk = v\n");
        final CliRun json = CliRun.run(directory, "export", "--format", "json", "-o", "out", "a.ini");
        final CliRun xini = CliRun.run(directory, "export", "--format", "xini", "-o", "flat", "a.ini");
        assertAll(
                () -> assertThat(json.status()).as(json.err()).isZero(),
                () -> assertThat(xini.status()).as(xini.err()).isZero(),
                () -> assertThat(Files.readString(directory.resolve("out/a.json"))).isEqualTo(
                        "{\n  \"flag\": \"\",\n  \"s\": {\n    \"flag\": \"\",\n    \"k\": \"v\"\n  }\n}\n"),
                () -> assertThat(Files.readString(directory.resolve("flat/a.xini"))).contains("flag: string = \"\""));
    }

    @Test
    @DisplayName("a run removes the outputs an earlier run recorded in the same directory and it no longer writes")
    void laterRunRemovesEarlierOutputs(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\nk = 1\n");
        Files.writeString(directory.resolve("b.xini"), "#xini 1\nk = 2\n");
        final CliRun first = CliRun.run(directory, "export", "--format", "json", "-o", "out", "a.xini", "b.xini");
        final CliRun second = CliRun.run(directory, "export", "--format", "json", "-o", "out", "a.xini");
        assertAll(
                () -> assertThat(first.status()).isZero(),
                () -> assertThat(second.status()).isZero(),
                () -> assertThat(directory.resolve("out/a.json")).exists(),
                () -> assertThat(directory.resolve("out/b.json")).doesNotExist());
    }

    @Test
    @DisplayName("help and usage name XINI4100 and tell that a run removes outputs of earlier runs")
    void helpTexts(@TempDir @NotNull final Path directory) {
        final CliRun export = CliRun.run(directory, "export", "--help");
        final CliRun usage = CliRun.run(directory, "--help");
        assertAll(
                () -> assertThat(flat(export.out())).contains("XINI4100").doesNotContain("XINI4101"),
                () -> assertThat(flat(export.out())).contains("earlier runs recorded"),
                () -> assertThat(flat(usage.out())).contains("XINI4100").contains("earlier runs recorded"));
    }

    /**
     * Joins the lines of a help text into one line so a phrase that the help wrapped can be found.
     *
     * @param text the help text
     * @return the text with every run of white space replaced by one space
     */
    @NotNull
    private static String flat(@NotNull final String text) {
        return text.replaceAll("\\s+", " ");
    }
}
