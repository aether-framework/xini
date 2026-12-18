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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the options {@code check} refuses, how a malformed unit and a long path are reported, the include root and
 * the help of {@code explain}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CheckFindingsTest {

    /**
     * Matches a run of sixteen or more hexadecimal digits, the shape of a printed digest.
     */
    private static final Pattern DIGEST = Pattern.compile("[0-9a-fA-F]{16,}");

    /**
     * Matches the uri of a SARIF artifact location.
     */
    private static final Pattern URI_FIELD = Pattern.compile("\"uri\"\\s*:\\s*\"([^\"]*)\"");

    @Test
    @DisplayName("options that print cache state, digests or unit text are refused as unknown options")
    void cacheOptionsAreRefused(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("s.xini"), "#xini 1\nsecret s: int = XY\n");
        final List<List<String>> refused = List.of(List.of("--explain-cache"), List.of("--verify-cache"),
                List.of("--cache-dir", "c"), List.of("--no-cache"), List.of("--clean"), List.of("--output", "o"),
                List.of("--watch"));
        final List<String> failures = new ArrayList<>();
        for (final List<String> option : refused) {
            final List<String> args = new ArrayList<>(List.of("check"));
            args.addAll(option);
            args.add("s.xini");
            final CliRun run = CliRun.run(directory, args.toArray(String[]::new));
            if (run.status() != 2 || !run.err().contains("AN0800")
                    || DIGEST.matcher(run.out() + run.err()).find()) {
                failures.add(option + " -> " + run.status() + " " + run.out() + run.err());
            }
        }
        assertThat(failures).isEmpty();
        assertThat(directory.toFile().list()).containsExactly("s.xini");
    }

    @Test
    @DisplayName("no output of a short secret contains a digest that a brute force over the secret finds")
    void digestsOfAShortSecretAreNeverPrinted(@TempDir @NotNull final Path directory)
            throws IOException, NoSuchAlgorithmException {
        final String report = directory.resolve("report.txt").toString();
        final List<List<String>> forms = List.of(List.of(), List.of("--diagnostic-format", "json"),
                List.of("--diagnostic-format", "sarif"), List.of("--diagnostic-format", "raw"),
                List.of("--print-plan"), List.of("--timings"), List.of("--diagnostics-output", report),
                List.of("--diagnostic-format", "sarif", "--diagnostics-output", report));
        final StringBuilder everything = new StringBuilder();
        Files.writeString(directory.resolve("s.xini"), "#xini 1\nsecret s: int = XY\n[broken\n");
        for (final List<String> form : forms) {
            Files.deleteIfExists(directory.resolve("report.txt"));
            final List<String> args = new ArrayList<>(List.of("check"));
            args.addAll(form);
            args.add("s.xini");
            final CliRun run = CliRun.run(directory, args.toArray(String[]::new));
            everything.append(run.out()).append(run.err());
            if (Files.exists(directory.resolve("report.txt"))) {
                everything.append(Files.readString(directory.resolve("report.txt")));
            }
        }
        final String lower = everything.toString().toLowerCase(java.util.Locale.ROOT);
        final List<String> found = new ArrayList<>();
        for (char first = 'A'; first <= 'Z'; first++) {
            for (char second = 'A'; second <= 'Z'; second++) {
                final String text = "#xini 1\nsecret s: int = " + first + second + "\n[broken\n";
                for (final String candidate : List.of(text, "" + first + second,
                        "#xini 1\nsecret s: int = " + first + second + "\n")) {
                    final String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                            .digest(candidate.getBytes(StandardCharsets.UTF_8)));
                    if (lower.contains(digest.substring(0, 12))) {
                        found.add("" + first + second);
                    }
                }
            }
        }
        assertThat(found).isEmpty();
    }

    @Test
    @DisplayName("a unit that is not valid UTF-8 is reported by the facade and no format shows the bad byte")
    void malformedUnitShowsNoByte(@TempDir @NotNull final Path directory) throws IOException {
        final byte[] head = "#xini 1\nsecret s = \"AB".getBytes(StandardCharsets.UTF_8);
        final byte[] tail = "\"\n".getBytes(StandardCharsets.UTF_8);
        final byte[] content = new byte[head.length + 1 + tail.length];
        System.arraycopy(head, 0, content, 0, head.length);
        content[head.length] = (byte) 0xE4;
        System.arraycopy(tail, 0, content, head.length + 1, tail.length);
        Files.write(directory.resolve("bad.xini"), content);
        final List<List<String>> forms = List.of(List.of(), List.of("--diagnostic-format", "short"),
                List.of("--diagnostic-format", "raw"), List.of("--diagnostic-format", "json"),
                List.of("--diagnostic-format", "sarif"));
        final List<String> failures = new ArrayList<>();
        for (final List<String> form : forms) {
            final List<String> args = new ArrayList<>(List.of("check"));
            args.addAll(form);
            args.add("bad.xini");
            final CliRun run = CliRun.run(directory, args.toArray(String[]::new));
            final String all = run.out() + run.err();
            if (run.status() != 1 || all.contains("AN0003") || all.contains("malformed input")
                    || all.contains("E4") || all.contains("e4") || !all.contains("XINI0010")) {
                failures.add(form + " -> " + run.status() + " " + all);
            }
        }
        assertThat(failures).isEmpty();
    }

    @Test
    @DisplayName("a path longer than the facade's limit is reported in full, relative to the working directory")
    void longPathsAreReportedInFull(@TempDir @NotNull final Path directory) throws IOException {
        final String name = "deep/" + "n".repeat(70) + "/a.xini";
        Files.createDirectories(directory.resolve(name).getParent());
        Files.writeString(directory.resolve(name), "#xini 1\n[broken\n");
        final CliRun json = CliRun.run(directory, "check", "--diagnostic-format", "json", name);
        final CliRun human = CliRun.run(directory, "check", name);
        final CliRun sarif = CliRun.run(directory, "check", "--diagnostic-format", "sarif", name);
        final Matcher uri = URI_FIELD.matcher(sarif.err() + sarif.out());
        final List<String> uris = new ArrayList<>();
        while (uri.find()) {
            uris.add(uri.group(1));
        }
        assertAll(
                () -> assertThat(CliRun.positions(json.err())).containsExactly("XINI0020 " + name + " 2:1"),
                () -> assertThat(human.err()).contains(name).doesNotContain("..."),
                () -> assertThat(uris).isNotEmpty().allSatisfy(value -> {
                    assertThat(URI.create(value).getPath()).isEqualTo(name);
                }));
    }

    @Test
    @DisplayName("two included files whose presented names collide keep their own names and lines")
    void collidingNamesStayApart(@TempDir @NotNull final Path directory) throws IOException {
        final String segment = "s".repeat(52);
        final String first = "d1/" + segment + "/inc.xini";
        final String second = "d2/" + segment + "/inc.xini";
        Files.createDirectories(directory.resolve(first).getParent());
        Files.createDirectories(directory.resolve(second).getParent());
        Files.writeString(directory.resolve(first), "#xini 1\n[broken\n");
        Files.writeString(directory.resolve(second), "#xini 1\nk = 1\nk2 = 2\n[other\n");
        Files.writeString(directory.resolve("main.xini"),
                "#xini 1\n#include '" + first + "'\n#include '" + second + "'\n");
        final CliRun json = CliRun.run(directory, "check", "--diagnostic-format", "json", "main.xini");
        final CliRun human = CliRun.run(directory, "check", "main.xini");
        assertAll(
                () -> assertThat(CliRun.positions(json.err())).containsExactly(
                        "XINI0020 " + first + " 2:1", "XINI0020 " + second + " 4:1"),
                () -> assertThat(human.err()).contains(first).contains(second).doesNotContain("..."));
    }

    @Test
    @DisplayName("two included files that match in name tail, line and source line keep their full paths")
    void identicalLookingFilesStayApart(@TempDir @NotNull final Path directory) throws IOException {
        final String segment = "s".repeat(52);
        final String first = "d1/" + segment + "/inc.xini";
        final String second = "d2/" + segment + "/inc.xini";
        Files.createDirectories(directory.resolve(first).getParent());
        Files.createDirectories(directory.resolve(second).getParent());
        Files.writeString(directory.resolve(first), "#xini 1\n[broken\n");
        Files.writeString(directory.resolve(second), "#xini 1\n[broken\n");
        Files.writeString(directory.resolve("main.xini"),
                "#xini 1\n#include '" + first + "'\n#include '" + second + "'\n");
        final CliRun json = CliRun.run(directory, "check", "--diagnostic-format", "json", "main.xini");
        final CliRun human = CliRun.run(directory, "check", "main.xini");
        assertAll(
                () -> assertThat(CliRun.positions(json.err())).containsExactly(
                        "XINI0020 " + first + " 2:1", "XINI0020 " + second + " 2:1"),
                () -> assertThat(human.err()).contains(first).contains(second).doesNotContain("..."));
    }

    @Test
    @DisplayName("a malformed unit does not stop the other units of the run")
    void malformedUnitDoesNotSkipTheOthers(@TempDir @NotNull final Path directory) throws IOException {
        final byte[] content = {'#', 'x', 'i', 'n', 'i', ' ', '1', '\n', 's', 'e', 'c', 'r', 'e', 't', ' ', 's',
            ' ', '=', ' ', '"', 'A', 'B', (byte) 0xE4, '"', '\n'};
        Files.write(directory.resolve("bad.xini"), content);
        Files.writeString(directory.resolve("good.xini"), "#xini 1\n[broken\n");
        final CliRun files = CliRun.run(directory, "check", "--diagnostic-format", "json", "bad.xini", "good.xini");
        final CliRun folder = CliRun.run(directory, "check", "--diagnostic-format", "json", ".");
        final CliRun human = CliRun.run(directory, "check", "good.xini", "bad.xini");
        assertAll(
                () -> assertThat(files.status()).isOne(),
                () -> assertThat(files.err()).contains("XINI0010").contains("XINI0020").doesNotContain("AN0003"),
                () -> assertThat(CliRun.positions(files.err())).contains("XINI0020 good.xini 2:1"),
                () -> assertThat(folder.status()).isOne(),
                () -> assertThat(folder.err()).contains("XINI0010").contains("XINI0020").doesNotContain("AN0003"),
                () -> assertThat(CliRun.positions(folder.err())).contains("XINI0020 good.xini 2:1"),
                () -> assertThat(human.status()).isOne(),
                () -> assertThat(human.err()).contains("XINI0010").contains("XINI0020").doesNotContain("AN0003"));
    }

    @Test
    @DisplayName("a malformed unit of one directory does not hide the same relative path of another directory")
    void malformedTwinDoesNotHideTheOtherDirectory(@TempDir @NotNull final Path directory) throws IOException {
        Files.createDirectories(directory.resolve("a"));
        Files.createDirectories(directory.resolve("b"));
        Files.write(directory.resolve("a/x.xini"), new byte[] {'#', 'x', 'i', 'n', 'i', ' ', '1', '\n', (byte) 0xE4});
        Files.writeString(directory.resolve("b/x.xini"), "#xini 1\n[broken\n");
        final CliRun run = CliRun.run(directory, "check", "--diagnostic-format", "json", "a", "b");
        final CliRun only = CliRun.run(directory, "check", "--diagnostic-format", "json", "a");
        assertAll(
                () -> assertThat(run.status()).isOne(),
                () -> assertThat(run.err()).contains("XINI0010").doesNotContain("AN0003"),
                () -> assertThat(CliRun.positions(run.err())).contains("XINI0020 b/x.xini 2:1"),
                () -> assertThat(only.status()).isOne(),
                () -> assertThat(only.err()).contains("XINI0010").doesNotContain("AN0003"));
    }

    @Test
    @DisplayName("the facade's column after an astral character is the JSON column; SARIF has no character offset")
    void astralColumnsAreTheFacades(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\nx: int = \uD83D\uDE00 abc\n");
        final List<XiniDiagnostic> facade = Xini.loader().root(directory).scripts(ScriptMode.DENY)
                .tryLoad(directory.resolve("a.xini")).diagnostics();
        final CliRun json = CliRun.run(directory, "check", "--diagnostic-format", "json", "a.xini");
        final CliRun sarif = CliRun.run(directory, "check", "--diagnostic-format", "sarif", "a.xini");
        assertAll(
                () -> assertThat(facade.getFirst().column()).isGreaterThan(8),
                () -> assertThat(CliRun.positions(json.err())).containsExactly("XINI1102 a.xini 2:"
                        + facade.getFirst().column()),
                () -> assertThat(sarif.err() + sarif.out()).contains("\"startColumn\"")
                        .doesNotContain("charOffset"));
    }

    @Test
    @DisplayName("--root decides which includes resolve; the default root is the working directory")
    void rootDecidesTheIncludes(@TempDir @NotNull final Path directory) throws IOException {
        final Path sub = Files.createDirectories(directory.resolve("proj/sub"));
        Files.createDirectories(directory.resolve("proj/shared"));
        Files.writeString(directory.resolve("proj/shared/b.xini"), "#xini 1\nb = 1\n");
        Files.writeString(sub.resolve("a.xini"), "#xini 1\n#include '../shared/b.xini'\n");
        final CliRun withRoot = CliRun.run(sub, "check", "--root", "..", "a.xini");
        final CliRun without = CliRun.run(sub, "check", "a.xini");
        final CliRun fromParent = CliRun.run(directory.resolve("proj"), "check", "sub/a.xini");
        final CliRun absolute = CliRun.run(directory.resolve("proj/shared"), "check", "--root", "..",
                directory.resolve("proj/sub").toString());
        assertAll(
                () -> assertThat(withRoot.status()).as(withRoot.err()).isZero(),
                () -> assertThat(without.status()).isEqualTo(1),
                () -> assertThat(without.err()).contains("XINI1404"),
                () -> assertThat(fromParent.status()).as(fromParent.err()).isZero(),
                () -> assertThat(absolute.status()).as(absolute.err()).isZero());
    }

    @Test
    @DisplayName("an absolute directory outside the working directory is checked with its own directory as root")
    void absoluteOperandOutsideTheWorkingDirectory(@TempDir @NotNull final Path directory) throws IOException {
        final Path other = Files.createDirectories(directory.resolve("other"));
        final Path work = Files.createDirectories(directory.resolve("work"));
        Files.writeString(other.resolve("b.xini"), "#xini 1\nb = 1\n");
        Files.writeString(other.resolve("a.xini"), "#xini 1\n#include 'b.xini'\n[broken\n");
        final CliRun run = CliRun.run(work, "check", "--diagnostic-format", "json", other.toString());
        assertAll(
                () -> assertThat(run.status()).isEqualTo(1),
                () -> assertThat(CliRun.positions(run.err())).containsExactly(
                        "XINI0020 " + ResourceId.file(other.resolve("a.xini").toRealPath()).toPath() + " 3:1"));
    }

    @Test
    @DisplayName("explain --help prints the usage of explain and ends with 0")
    void explainHelp() {
        for (final String flag : List.of("--help", "-h")) {
            final CliRun run = CliRun.run(Path.of("."), "explain", flag);
            assertAll(
                    () -> assertThat(run.status()).isZero(),
                    () -> assertThat(run.out()).startsWith("Usage: xini explain"),
                    () -> assertThat(run.err()).isEmpty());
        }
    }
}
