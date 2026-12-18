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
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that {@code xini check} runs no script, whatever the file requests, and offers no option to grant one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CheckScriptTest {

    /**
     * A file that requests {@code allow} and whose check divides by zero when the load runs it.
     */
    private static final String RUNNING = "#xini 1\n#scripts allow\n[app]\nm: int = 2\n"
            + "check traps = 1 / (self.m - 2) == 0\n";

    /**
     * A file that requests {@code allow} and whose computed value fails the script type check.
     */
    private static final String ILL_TYPED = "#xini 1\n#scripts allow\nk = ${ \"a\" + 1 }\n";

    @Test
    @DisplayName("a file that requests allow runs no script under check: the analysis finds nothing, exit 0")
    void requestedScriptDoesNotRun(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("run.xini"), RUNNING);
        final CliRun run = CliRun.run(directory, "check", "--diagnostic-format", "json", "run.xini");
        assertAll(
                () -> assertThat(run.status()).isZero(),
                () -> assertThat(CliRun.positions(run.err())).isEmpty(),
                () -> assertThat(run.err()).doesNotContain("XINI3002"),
                () -> assertThat(run.out()).isEmpty());
    }

    @Test
    @DisplayName("the message names the file as the location does, never by a part of its absolute path")
    void messageNamesTheDisplayNameOfADeepFile(@TempDir @NotNull final Path directory) throws IOException {
        final Path deep = Files.createDirectories(directory.resolve("segment-alpha-1000").resolve("segment-beta-2000")
                .resolve("segment-gamma-3000").resolve("segment-delta-4000"));
        Files.createDirectories(deep.resolve("config"));
        Files.writeString(deep.resolve("config").resolve("server.xini"), RUNNING);
        Files.writeString(deep.resolve("config").resolve("base.xini"), "#xini 1\nx: int = 1\n");
        Files.writeString(deep.resolve("config").resolve("top.xini"),
                "#xini 1\n#include 'base.xini'\nx: long = 2\n");
        final CliRun run = CliRun.run(deep, "check", "--diagnostic-format", "json", "config/top.xini");
        final String denied = Xini.loader().root(deep).tryLoad(deep.resolve("config").resolve("server.xini"))
                .render();
        final List<String> parents = new ArrayList<>();
        for (Path parent = deep; parent != null && parent.getFileName() != null; parent = parent.getParent()) {
            parents.add(parent.getFileName().toString());
        }
        assertAll(
                () -> assertThat(run.err()).contains("XINI1108").contains("`int` in config/base.xini"),
                () -> assertThat(denied).contains("scripts of `config/server.xini` requested `allow`"),
                () -> assertThat(run.err() + denied).doesNotContain("...").doesNotContain(deep.toString()),
                () -> parents.forEach(segment -> assertThat(run.err() + denied).doesNotContain(segment)));
    }

    @Test
    @DisplayName("positive control: the same file granted allow through the facade runs its check at load")
    void grantedScriptRuns(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("run.xini");
        Files.writeString(file, RUNNING);
        final List<String> codes = Xini.loader().root(directory).scripts(ScriptMode.ALLOW).tryLoad(file)
                .diagnostics().stream().map(XiniDiagnostic::code).toList();
        assertThat(codes).containsExactly("XINI3002");
    }

    @Test
    @DisplayName("no command-line option grants scripts: --scripts and --allow-scripts are unknown options, exit 2")
    void noOptionGrantsScripts(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("run.xini"), RUNNING);
        for (final List<String> grant : List.of(List.of("--scripts", "allow"), List.of("--scripts=allow"),
                List.of("--allow-scripts"))) {
            final List<String> args = new ArrayList<>(List.of("check"));
            args.addAll(grant);
            args.add("run.xini");
            final CliRun run = CliRun.run(directory, args.toArray(String[]::new));
            assertAll(grant.toString(),
                    () -> assertThat(run.status()).isEqualTo(2),
                    () -> assertThat(run.err()).contains("AN0800").doesNotContain("XINI3002"));
        }
    }

    @Test
    @DisplayName("check type-checks the scripts of a file that requests allow without running them")
    void scriptTypeErrorsAreReportedWithoutARun(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("typed.xini");
        Files.writeString(file, ILL_TYPED);
        final List<String> granted = Xini.loader().root(directory).scripts(ScriptMode.ALLOW).tryLoad(file)
                .diagnostics().stream().map(d -> d.code() + " " + d.line() + ":" + d.column()).toList();
        final CliRun run = CliRun.run(directory, "check", "--diagnostic-format", "json", "typed.xini");
        assertAll(
                () -> assertThat(granted).containsExactly("XINI2307 3:8"),
                () -> assertThat(run.status()).isEqualTo(1),
                () -> assertThat(CliRun.positions(run.err())).containsExactly("XINI2307 typed.xini 3:8"),
                () -> assertThat(run.err()).doesNotContain("XINI3002"));
    }

    @Test
    @DisplayName("check reports a script that does not parse in a file that requests allow")
    void scriptSyntaxErrorIsReportedWithoutARun(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("broken.xini"), "#xini 1\n#scripts allow\nk = ${ 1 + }\n");
        final CliRun run = CliRun.run(directory, "check", "--diagnostic-format", "json", "broken.xini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(1),
                () -> assertThat(run.err()).doesNotContain("XINI3002"));
    }

    @Test
    @DisplayName("check knows a type that the script of the file declares, and reports the deny notes of no load")
    void scriptDeclaredTypeIsKnown(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("own.xini"), "#xini 1\n#scripts allow\n"
                + "script { enum Env { Dev, Prod } }\n[a]\n"
                + "env = ${ match Env::Dev { Env::Dev => 1, Env::Prod => 2 } }\n");
        final CliRun run = CliRun.run(directory, "check", "--diagnostic-format", "json", "own.xini");
        final List<String> granted = Xini.loader().root(directory).scripts(ScriptMode.ALLOW)
                .tryLoad(directory.resolve("own.xini")).diagnostics().stream()
                .map(d -> d.code() + " own.xini " + d.line() + ":" + d.column()).toList();
        assertAll(
                () -> assertThat(CliRun.positions(run.err())).containsExactlyElementsOf(granted),
                () -> assertThat(granted).isEmpty());
    }

    @Test
    @DisplayName("check accepts a key typed with an enum of the file's own script, and rejects a bad variant once")
    void keyTypedWithOwnScriptEnum(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("good.xini"),
                "#xini 1\n#scripts allow\nscript {\n    enum Mode { Fast, Slow }\n}\nmode: Mode = Fast\n");
        Files.writeString(directory.resolve("bad.xini"),
                "#xini 1\n#scripts allow\nscript {\n    enum Mode { Fast, Slow }\n}\nmode: Mode = Quick\n");
        final CliRun good = CliRun.run(directory, "check", "--diagnostic-format", "json", "good.xini");
        final CliRun bad = CliRun.run(directory, "check", "--diagnostic-format", "json", "bad.xini");
        assertAll(
                () -> assertThat(good.status()).isZero(),
                () -> assertThat(CliRun.positions(good.err())).isEmpty(),
                () -> assertThat(CliRun.positions(bad.err())).containsExactly("XINI1112 bad.xini 6:14"));
    }

    @Test
    @DisplayName("check reports no finding about a host function that no grant binds, and exits 0")
    void missingHostGrantIsNotATypeError(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("host.xini"), "#xini 1\n#scripts allow\n"
                + "script { extern fn f(x: int) -> int; }\nr: int = ${ host::f(1) }\n");
        final CliRun run = CliRun.run(directory, "check", "--diagnostic-format", "json", "host.xini");
        assertAll(
                () -> assertThat(run.status()).isZero(),
                () -> assertThat(run.err()).doesNotContain("XINI2610").doesNotContain("XINI2611")
                        .doesNotContain("XINI2612").doesNotContain("XINI2613").doesNotContain("XINI2201"));
    }

    @Test
    @DisplayName("an include cycle names its files as the location does, never by a part of an absolute path")
    void includeCycleNamesDisplayNames(@TempDir @NotNull final Path directory) throws IOException {
        final Path deep = Files.createDirectories(directory.resolve("segment-alpha-1000").resolve("segment-beta-2000")
                .resolve("segment-gamma-3000").resolve("segment-delta-4000").resolve("segment-epsilon-5000"));
        Files.writeString(deep.resolve("first.xini"), "#xini 1\n#include 'second.xini'\n[a]\nk = 1\n");
        Files.writeString(deep.resolve("second.xini"), "#xini 1\n#include 'first.xini'\n[b]\nk = 2\n");
        final CliRun run = CliRun.run(deep, "check", "first.xini");
        final List<String> parents = new ArrayList<>();
        for (Path parent = deep; parent != null && parent.getFileName() != null; parent = parent.getParent()) {
            parents.add(parent.getFileName().toString());
        }
        assertAll(
                () -> assertThat(run.err()).contains("XINI1406").contains("first.xini").contains("second.xini"),
                () -> assertThat(run.err()).doesNotContain("...").doesNotContain(deep.toString()),
                () -> parents.forEach(segment -> assertThat(run.err()).doesNotContain(segment)));
    }
}
