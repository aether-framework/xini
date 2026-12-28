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

import de.splatgames.aether.nodes.driver.DriverInvocation;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.cli.internal.XiniDriver;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies what {@code xini export} writes: one output per unit, the refusals and the repeatability of a run.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExportCommandTest {

    @Test
    @DisplayName("--format json writes out/a.json and --format xini writes out/a.xini; stdout stays empty")
    void writesOneOutputPerUnit(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\n[server]\nport = 8080\n");
        final CliRun json = CliRun.run(directory, "export", "--format", "json", "-o", "out", "a.xini");
        final CliRun xini = CliRun.run(directory, "export", "--format", "xini", "-o", "flat", "a.xini");
        assertAll(
                () -> assertThat(json.status()).isZero(),
                () -> assertThat(json.out()).isEmpty(),
                () -> assertThat(json.err()).isEmpty(),
                () -> assertThat(Files.readString(directory.resolve("out/a.json")))
                        .isEqualTo("{\n  \"server\": {\n    \"port\": 8080\n  }\n}\n"),
                () -> assertThat(xini.status()).isZero(),
                () -> assertThat(xini.out()).isEmpty(),
                () -> assertThat(Xini.parse(Files.readString(directory.resolve("flat/a.xini")))
                        .getInt("server.port")).isEqualTo(8080));
    }

    @Test
    @DisplayName("a missing --format is a usage error that writes nothing")
    void formatIsRequired(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\nk = 1\n");
        final CliRun run = CliRun.run(directory, "export", "-o", "out", "a.xini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(2),
                () -> assertThat(run.err()).contains("--format"),
                () -> assertThat(directory.resolve("out")).doesNotExist());
    }

    @Test
    @DisplayName("a computed key fails the export with XINI4100 unless --omit-computed leaves it out")
    void computedKeyFailsUnlessOmitted(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\n#scripts allow\nk = ${ 1 + 1 }\nx = 7\n");
        final CliRun failed = CliRun.run(directory, "export", "--format", "json", "-o", "out", "a.xini");
        final boolean failedWrote = Files.exists(directory.resolve("out/a.json"));
        final CliRun omitted = CliRun.run(directory, "export", "--format", "json", "--omit-computed", "-o", "out",
                "a.xini");
        assertAll(
                () -> assertThat(failed.status()).isEqualTo(1),
                () -> assertThat(failed.err()).contains("XINI4100"),
                () -> assertThat(failedWrote).isFalse(),
                () -> assertThat(omitted.status()).isZero(),
                () -> assertThat(Files.readString(directory.resolve("out/a.json"))).isEqualTo("{\n  \"x\": 7\n}\n"));
    }

    @Test
    @DisplayName("--computed source reports XINI4102 for every computed key, because the command line grants no script")
    void computedSourceIsDeniedByTheCommandLine(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"),
                "#xini 1\n#scripts allow\nk = ${ 1 + 1 }\nx = 7\nm = ${ 2 }\n");
        Files.writeString(directory.resolve("b.xini"), "#xini 1\nx = 7\n");
        final CliRun run = CliRun.run(directory, "export", "--format", "xini", "--computed", "source", "-o", "out",
                "a.xini");
        final CliRun plain = CliRun.run(directory, "export", "--format", "xini", "--computed", "source", "-o", "plain",
                "b.xini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(1),
                () -> assertThat(run.err().split("error\\[XINI4102]", -1)).hasSize(3),
                () -> assertThat(run.err()).contains("source of `k`").contains("source of `m`"),
                () -> assertThat(directory.resolve("out/a.xini")).doesNotExist(),
                () -> assertThat(plain.status()).isZero(),
                () -> assertThat(Xini.parse(Files.readString(directory.resolve("plain/b.xini"))).getInt("x"))
                        .isEqualTo(7));
    }

    @Test
    @DisplayName("--computed source masks a secret computed key instead of refusing it, and shows no secret")
    void computedSourceMasksSecretKeys(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"),
                "#xini 1\n#scripts allow\nsecret k: string = ${ \"HUSH\" + \"MARK\" }\nx = 7\n");
        final CliRun run = CliRun.run(directory, "export", "--format", "xini", "--computed", "source", "-o", "out",
                "a.xini");
        assertAll(
                () -> assertThat(run.status()).isZero(),
                () -> assertThat(run.err() + run.out()).doesNotContain("HUSH"),
                () -> assertThat(Files.readString(directory.resolve("out/a.xini")))
                        .contains("secret k: string = <redacted>")
                        .contains("x: int = 7").doesNotContain("HUSH"));
    }

    @Test
    @DisplayName("--computed source with --format json is refused with XINI7111 before anything is written")
    void computedSourceNeedsFlatXini(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\nx = 7\n");
        final CliRun run = CliRun.run(directory, "export", "--format", "json", "--computed", "source", "-o", "out",
                "a.xini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(2),
                () -> assertThat(run.err()).contains("XINI7111").contains("`--computed`").contains("`source`"),
                () -> assertThat(directory.resolve("out")).doesNotExist());
    }

    @Test
    @DisplayName("XINI7111 is reported although no input can be handed to the driver")
    void computedSourceIsRefusedForMalformedInputsToo(@TempDir @NotNull final Path directory) throws IOException {
        Files.write(directory.resolve("bad.xini"), new byte[] {'a', ' ', '=', ' ', (byte) 0xff, '\n'});
        final CliRun run = CliRun.run(directory, "export", "--format", "json", "--computed", "source", "-o", "out",
                "bad.xini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(2),
                () -> assertThat(run.err()).contains("XINI7111"),
                () -> assertThat(directory.resolve("out")).doesNotExist());
    }

    @Test
    @DisplayName("the export driver run on its own reports XINI7111 for json with --computed source")
    void exportDriverReportsTheRefusedCombination(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\nx = 7\n");
        final StringBuilder err = new StringBuilder();
        final ExitCode exit = XiniDriver.createExport()
                .run(DriverInvocation.builder(List.of("--format", "json", "--computed", "source", "-o", "out",
                                "a.xini"))
                        .workingDirectory(directory)
                        .stdout(new StringBuilder())
                        .stderr(err)
                        .build())
                .exitCode();
        assertAll(
                () -> assertThat(exit).isEqualTo(ExitCode.COMPILATION_FAILED),
                () -> assertThat(err.toString()).contains("XINI7111").doesNotContain("IllegalArgument"),
                () -> assertThat(directory.resolve("out/a.json")).doesNotExist());
    }

    @Test
    @DisplayName("--computed omit equals --omit-computed, and the two options together are a usage error")
    void computedOmitAndTheFlagConflict(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\n#scripts allow\nk = ${ 1 + 1 }\nx = 7\n");
        final CliRun omitted = CliRun.run(directory, "export", "--format", "json", "--computed", "omit", "-o", "out",
                "a.xini");
        final CliRun both = CliRun.run(directory, "export", "--format", "json", "--computed", "omit",
                "--omit-computed", "-o", "both", "a.xini");
        assertAll(
                () -> assertThat(omitted.status()).isZero(),
                () -> assertThat(Files.readString(directory.resolve("out/a.json"))).isEqualTo("{\n  \"x\": 7\n}\n"),
                () -> assertThat(both.status()).isEqualTo(2),
                () -> assertThat(directory.resolve("both")).doesNotExist());
    }

    @Test
    @DisplayName("a unit with load errors writes no output and exits 1; the other units are still exported")
    void unitWithErrorsIsSkipped(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\n[broken\n");
        Files.writeString(directory.resolve("b.xini"), "#xini 1\nk = 1\n");
        final CliRun run = CliRun.run(directory, "export", "--format", "json", "-o", "out", "a.xini", "b.xini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(1),
                () -> assertThat(run.err()).contains("a.xini"),
                () -> assertThat(directory.resolve("out/a.json")).doesNotExist(),
                () -> assertThat(Files.readString(directory.resolve("out/b.json"))).isEqualTo("{\n  \"k\": 1\n}\n"));
    }

    @Test
    @DisplayName("a.ini and a.xini in one run export to one name: XINI7110 names both, exit 2, nothing is written")
    void collisionRefused(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\nk = 1\n");
        Files.writeString(directory.resolve("a.ini"), "[s]\nk = v\n");
        final CliRun run = CliRun.run(directory, "export", "--format", "json", "-o", "out", ".");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(2),
                () -> assertThat(run.err()).isEqualTo(
                        "error[XINI7110]: `a.ini` and `a.xini` both export to `a.json`\n"),
                () -> assertThat(directory.resolve("out")).doesNotExist());
    }

    @Test
    @DisplayName("a second run into the same directory gives the same bytes and never reads its own outputs")
    void secondRunIgnoresOutputDirectory(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\n[s]\nk = 1\n");
        Files.createDirectory(directory.resolve("conf"));
        Files.writeString(directory.resolve("conf/b.ini"), "[t]\nv = w\n");
        final CliRun first = CliRun.run(directory, "export", "--format", "xini", "-o", "out", ".");
        final TreeMap<String, String> afterFirst = tree(directory);
        final CliRun second = CliRun.run(directory, "export", "--format", "xini", "-o", "out", ".");
        assertAll(
                () -> assertThat(first.status()).isZero(),
                () -> assertThat(first.err()).isEmpty(),
                () -> assertThat(second.status()).isZero(),
                () -> assertThat(second.err()).isEmpty(),
                () -> assertThat(afterFirst).containsKeys("out/a.xini", "out/conf/b.xini"),
                () -> assertThat(afterFirst.keySet()).noneMatch(name -> name.startsWith("out/out")),
                () -> assertThat(tree(directory)).isEqualTo(afterFirst));
    }

    @Test
    @DisplayName("options that print cache state or digests are refused for export as for check")
    void cacheOptionsAreRefused(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\nk = 1\n");
        final List<List<String>> refused = List.of(List.of("--explain-cache"), List.of("--verify-cache"),
                List.of("--cache-dir", "c"), List.of("--no-cache"), List.of("--clean"), List.of("--watch"));
        final List<String> failures = new ArrayList<>();
        for (final List<String> option : refused) {
            final List<String> args = new ArrayList<>(List.of("export", "--format", "json"));
            args.addAll(option);
            args.add("a.xini");
            final CliRun run = CliRun.run(directory, args.toArray(String[]::new));
            if (run.status() != 2 || !run.err().contains("AN0800")) {
                failures.add(option + " -> " + run.status() + " " + run.out() + run.err());
            }
        }
        assertAll(
                () -> assertThat(failures).isEmpty(),
                () -> assertThat(directory.toFile().list()).containsExactly("a.xini"));
    }

    @Test
    @DisplayName("a malformed UTF-8 operand is reported through the facade without its byte; the others export")
    void malformedOperand(@TempDir @NotNull final Path directory) throws IOException {
        Files.write(directory.resolve("bad.xini"), "#xini 1\nk = \"a\u00FFb\"\n".getBytes(StandardCharsets.ISO_8859_1));
        Files.writeString(directory.resolve("good.xini"), "#xini 1\nk = 1\n");
        final CliRun run = CliRun.run(directory, "export", "--format", "json", "-o", "out", "bad.xini", "good.xini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(1),
                () -> assertThat(run.err()).contains("XINI0010").doesNotContain("0xff").doesNotContain("0xFF"),
                () -> assertThat(directory.resolve("out/bad.json")).doesNotExist(),
                () -> assertThat(directory.resolve("out/good.json")).exists());
    }

    @Test
    @DisplayName("an unknown command lists all five commands")
    void unknownCommandListsAllCommands(@TempDir @NotNull final Path directory) {
        final CliRun run = CliRun.run(directory, "exprot");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(2),
                () -> assertThat(run.err()).contains(
                        "expected `check`, `explain`, `export`, `format` or `migrate`"));
    }

    /**
     * Reads every regular file below a directory into a sorted map from relative path to content.
     *
     * @param directory the directory
     * @return relative slash-separated path to text, in name order
     * @throws IOException if a file cannot be read
     */
    @NotNull
    private static TreeMap<String, String> tree(@NotNull final Path directory) throws IOException {
        final TreeMap<String, String> files = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(directory)) {
            for (final Path path : walk.filter(Files::isRegularFile).toList()) {
                files.put(directory.relativize(path).toString().replace('\\', '/'),
                        new String(Files.readAllBytes(path), StandardCharsets.ISO_8859_1));
            }
        }
        return files;
    }
}
