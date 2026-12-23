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
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.model.header.ScriptMode;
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

/**
 * Verifies what {@code xini check} reports: positions, order, includes and lint levels.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CheckCommandTest {

    @Test
    @DisplayName("the JSON report keeps the help and the full span of an unknown directive, as the facade has them")
    void helpAndSpanSurvive(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("a.xini");
        Files.writeString(file, "#xini 1\n#strict\n[s]\nk = 1\n");
        final List<XiniDiagnostic> diagnostics = Xini.loader().scripts(ScriptMode.DENY).tryLoad(file).diagnostics();
        final CliRun json = CliRun.run(directory, "check", "--diagnostic-format", "json", "a.xini");
        final XiniDiagnostic facade = diagnostics.get(0);
        assertAll(
                () -> assertThat(facade.code()).isEqualTo("XINI0221"),
                () -> assertThat(facade.help()).isEqualTo("reserved for a later language version"),
                () -> assertThat(facade.line()).isEqualTo(2),
                () -> assertThat(facade.column()).isEqualTo(1),
                () -> assertThat(facade.endLine()).isEqualTo(2),
                () -> assertThat(facade.endColumn()).isEqualTo(8),
                () -> assertThat(json.err()).contains("\"start\":1,\"end\":8,\"line\":2,\"column\":1,\"endLine\":2,"
                        + "\"endColumn\":8"),
                () -> assertThat(json.err()).contains(
                        "\"notes\":[{\"kind\":\"help\",\"message\":\"reserved for a later language version\""));
    }

    @Test
    @DisplayName("the JSON report equals the facade's help and span for every diagnostic of several inputs")
    void reportEqualsFacade(@TempDir @NotNull final Path directory) throws IOException {
        final List<String> inputs = List.of(
                "#xini 1\n#strict\n[s]\nk = 1\n",
                "#xini 1\nx: int = \ud83d\ude00 abc\nunit Ticks { t = 1 }\nd = 40t\n"
                        + "y: bool = \ud83d\ude00\ud83d\ude00\n",
                "#xini 1\n#include 'missing.xini'\n[a]\nk: int = \"text\"\n",
                "#xini 1\n[broken\nk = = 1\n",
                "#xini 1\nsecret s: int = QZJW\nn: bool = maybe\n");
        for (int index = 0; index < inputs.size(); index++) {
            final String name = "in" + index + ".xini";
            Files.writeString(directory.resolve(name), inputs.get(index));
            final List<XiniDiagnostic> facade = Xini.loader().root(directory).scripts(ScriptMode.DENY)
                    .tryLoad(directory.resolve(name)).diagnostics();
            final CliRun run = CliRun.run(directory, "check", "--diagnostic-format", "json", name);
            final List<String> reported = run.err().lines()
                    .filter(line -> line.contains("\"type\":\"diagnostic\"")).toList();
            assertThat(reported).as(name).hasSameSizeAs(facade);
            for (int at = 0; at < facade.size(); at++) {
                final XiniDiagnostic expected = facade.get(at);
                final String line = reported.get(at);
                final String where = name + " " + expected.code();
                if (expected.line() > 0) {
                    final boolean empty = expected.endLine() == expected.line()
                            && expected.endColumn() == expected.column();
                    assertThat(line).as(where).contains("\"line\":" + expected.line() + ",\"column\":"
                            + expected.column() + ",\"endLine\":" + expected.endLine() + ",\"endColumn\":"
                            + (empty ? expected.endColumn() + 1 : expected.endColumn()) + "}");
                }
                if (expected.help() == null) {
                    assertThat(line).as(where).doesNotContain("\"kind\":\"help\"");
                } else {
                    for (final String help : expected.help().lines().toList()) {
                        assertThat(line).as(where).contains("\"kind\":\"help\",\"message\":\"" + help);
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("a diagnostic on a secret line shows no value in the help, the span or the report")
    void secretStaysMasked(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("s.xini"), "#xini 1\nsecret s: int = QZJWVKQZJW\n");
        for (final String form : List.of("json", "short", "raw", "sarif")) {
            final CliRun run = CliRun.run(directory, "check", "--diagnostic-format", form, "s.xini");
            assertThat(run.out() + run.err()).doesNotContain("QZJWVKQZJW");
        }
    }

    @Test
    @DisplayName("an error limit does not drop the note about shortened messages")
    void errorLimitKeepsTheShortenedNote(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("s.xini"), "#xini 1\nsecret s: int = QZJW\nn: bool = maybe\n[broken\n");
        for (final String form : List.of("human", "json", "sarif")) {
            final CliRun run = CliRun.run(directory, "check", "--error-limit", "1", "--diagnostic-format", form,
                    "s.xini");
            assertThat((run.out() + run.err()).split("some messages are shortened", -1)).as(form).hasSize(2);
        }
    }

    @Test
    @DisplayName("a successful secret load shows the help and the span of a warning and no secret value in any format")
    void secretLoadShowsHelpAndSpan(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("s.xini"), "#inlcude 'x'\nsecret s: int = 4242\n");
        final CliRun human = CliRun.run(directory, "check", "s.xini");
        final CliRun json = CliRun.run(directory, "check", "--diagnostic-format", "json", "s.xini");
        assertAll(
                () -> assertThat(human.err()).contains("add `#xini 1` as the first line").contains("#inlcude 'x'")
                        .contains("^^^^^^^^"),
                () -> assertThat(json.err()).contains("\"endLine\":1,\"endColumn\":9")
                        .contains("\"kind\":\"help\",\"message\":\"add `#xini 1` as the first line\""));
        for (final String form : List.of("human", "json", "short", "raw", "sarif")) {
            final CliRun run = CliRun.run(directory, "check", "--diagnostic-format", form, "s.xini");
            assertThat(run.out() + run.err()).as(form).doesNotContain("4242");
        }
    }

    @Test
    @DisplayName("SARIF columns are UTF-16 columns of the file in a load that masks, and the span has no length")
    void sarifColumnsOfAMaskingLoad(@TempDir @NotNull final Path directory) throws IOException {
        final String line = "\"\uD83D\uDE00\uD83D\uDE00\": bool = maybe";
        Files.writeString(directory.resolve("a.xini"), "#xini 1\nsecret s: int = 4242\n" + line + "\n");
        final List<XiniDiagnostic> facade = Xini.loader().root(directory).scripts(ScriptMode.DENY)
                .tryLoad(directory.resolve("a.xini")).diagnostics();
        final XiniDiagnostic first = facade.getFirst();
        final int start = line.offsetByCodePoints(0, first.column() - 1) + 1;
        final CliRun sarif = CliRun.run(directory, "check", "--diagnostic-format", "sarif", "a.xini");
        final String report = sarif.err() + sarif.out();
        assertAll(
                () -> assertThat(first.line()).isEqualTo(3),
                () -> assertThat(first.column()).isGreaterThan(12),
                () -> assertThat(first.endColumn()).isEqualTo(first.column()),
                () -> assertThat(report).containsPattern("\"startLine\": 3,\\s*\"startColumn\": " + start
                        + ",\\s*\"endLine\": 3,\\s*\"endColumn\": " + (start + 1)).doesNotContain("4242"));
    }

    @Test
    @DisplayName("positions equal the facade's, also after an astral character")
    void positionsEqualTheFacade(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"),
                "#xini 1\nx: int = 😀 abc\nunit Ticks { t = 1 }\nd = 40t\ny: bool = 😀😀\n");
        final CliRun run = CliRun.run(directory, "check", "--diagnostic-format", "json", "a.xini");
        final String file = "a.xini";
        assertAll(
                () -> assertThat(run.status()).isEqualTo(1),
                () -> assertThat(CliRun.positions(run.err())).containsExactly(
                        "XINI1102 " + file + " 2:10",
                        "XINI1032 " + file + " 4:5",
                        "XINI1102 " + file + " 5:11"),
                () -> assertThat(CliRun.positions(run.err())).containsExactlyElementsOf(facade(directory, "a.xini")));
    }

    @Test
    @DisplayName("the human format prints the facade's source line of each diagnostic")
    void humanFormatPrintsSourceLine(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\nx: int = abc\ny: bool = \uD83D\uDE00\n");
        final CliRun run = CliRun.run(directory, "check", "a.xini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(1),
                () -> assertThat(run.err()).contains("x: int = abc").contains("y: bool = \uD83D\uDE00")
                        .doesNotContain("#xini 1"));
    }

    @Test
    @DisplayName("an error in an included file is reported under that file's name")
    void includedFileIsNamed(@TempDir @NotNull final Path directory) throws IOException {
        Files.createDirectory(directory.resolve("sub"));
        Files.writeString(directory.resolve("a.xini"), "#xini 1\n#include 'sub/b.xini'\n[ok]\nk = 1\n");
        Files.writeString(directory.resolve("sub/b.xini"), "#xini 1\n[broken\n");
        final CliRun run = CliRun.run(directory, "check", "--diagnostic-format", "json", "a.xini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(1),
                () -> assertThat(CliRun.positions(run.err())).containsExactly(
                        "XINI0020 " + "sub/b.xini" + " 2:1"),
                () -> assertThat(CliRun.positions(run.err())).containsExactlyElementsOf(facade(directory, "a.xini")));
    }

    @Test
    @DisplayName("an include outside the source root is refused by the facade and not read")
    void includeOutsideTheRootIsRefused(@TempDir @NotNull final Path directory) throws IOException {
        final Path root = Files.createDirectory(directory.resolve("root"));
        Files.writeString(directory.resolve("outside.xini"), "#xini 1\n[broken\n");
        Files.writeString(root.resolve("d.xini"), "#xini 1\n#include '../outside.xini'\n");
        final CliRun run = CliRun.run(root, "check", "--diagnostic-format", "json", "d.xini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(1),
                () -> assertThat(CliRun.positions(run.err())).containsExactly(
                        "XINI1404 " + "d.xini" + " 2:10"),
                () -> assertThat(run.err()).doesNotContain("XINI0020"));
    }

    @Test
    @DisplayName("several diagnostics keep the facade order")
    void orderIsKept(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("o.xini"),
                "#xini 1\nz: int = a\nunit Ticks { t = 1 }\nd = 40t\na: bool = 7\n");
        final CliRun run = CliRun.run(directory, "check", "--diagnostic-format", "json", "o.xini");
        assertAll(
                () -> assertThat(CliRun.positions(run.err())).extracting(entry -> entry.substring(0, 8))
                        .containsExactly("XINI1102", "XINI1032", "XINI1102"),
                () -> assertThat(CliRun.positions(run.err())).containsExactlyElementsOf(facade(directory, "o.xini")));
    }

    @Test
    @DisplayName("--allow drops the quantity lint and --deny turns it into a failure")
    void lintLevels(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("q.xini"), "#xini 1\nunit Ticks { t = 1 }\nd = 40t\n");
        final CliRun allowed = CliRun.run(directory, "check", "--allow", "XINI1032", "q.xini");
        final CliRun denied = CliRun.run(directory, "check", "--deny", "XINI1032", "q.xini");
        assertAll(
                () -> assertThat(allowed.status()).isZero(),
                () -> assertThat(allowed.out() + allowed.err()).isEmpty(),
                () -> assertThat(denied.status()).isEqualTo(1),
                () -> assertThat(denied.err()).contains("error[XINI1032]"));
    }

    @Test
    @DisplayName("an empty INI file exits 0 without output; an empty XINI file only warns about its missing marker")
    void emptyFilesAreClean(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("empty.ini"), "");
        Files.writeString(directory.resolve("empty.xini"), "");
        final CliRun ini = CliRun.run(directory, "check", "empty.ini");
        final CliRun xini = CliRun.run(directory, "check", "--diagnostic-format", "json", "empty.xini");
        assertAll(
                () -> assertThat(ini.status()).isZero(),
                () -> assertThat(ini.out()).isEmpty(),
                () -> assertThat(ini.err()).isEmpty(),
                () -> assertThat(xini.status()).isZero(),
                () -> assertThat(xini.out()).isEmpty(),
                () -> assertThat(CliRun.positions(xini.err())).containsExactly(
                        "XINI0005 " + "empty.xini" + " 1:1"));
    }

    @Test
    @DisplayName("a plain INI file is checked like a XINI file")
    void iniFileIsChecked(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("e.ini"), "[s]\nk = v\n[bad\n");
        final CliRun run = CliRun.run(directory, "check", "--diagnostic-format", "json", ".");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(1),
                () -> assertThat(CliRun.positions(run.err())).containsExactly(
                        "XINI0020 " + "e.ini" + " 3:1"));
    }

    /**
     * Returns the facade's own diagnostics of one file, named by their display name below the root, in the form
     * of {@link CliRun#positions(String)}.
     *
     * @param directory source root
     * @param name file name below the root
     * @return one entry per diagnostic
     */
    @NotNull
    private static List<String> facade(@NotNull final Path directory, @NotNull final String name) {
        final List<XiniDiagnostic> diagnostics = Xini.loader().root(directory).scripts(ScriptMode.DENY)
                .tryLoad(directory.resolve(name)).diagnostics();
        return diagnostics.stream()
                .map(diagnostic -> diagnostic.code() + " "
                        + String.valueOf(diagnostic.file()).replace("\\", "/") + " "
                        + diagnostic.line() + ":" + diagnostic.column())
                .toList();
    }
}
