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
package de.splatgames.aether.xini.internal.live;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.live.XiniReloadResult;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests the checks a load runs in the files whose scripts run: every check runs once, every failure is reported, a
 * secret never shows, the values a check forced stay memoised, and a reload runs the checks again.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class ChecksAtLoadTest {

    /**
     * Header of a file that asks to run its scripts.
     */
    private static final String ALLOW = "#xini 1\n#scripts allow\n";

    /**
     * A server section whose checks hold.
     */
    private static final String SERVER = "[server]\nport: int = 8080\nadmin_port: int = %d\n"
            + "check valid_port = self.port > 0 && self.port < 65536\n"
            + "check ports_differ = {\n"
            + "    if self.port == self.admin_port { Err(\"port and admin_port are both \\{self.port}\") }"
            + " else { Ok(()) }\n}\n";

    @Test
    @DisplayName("checks that hold load")
    void holdingChecksLoad() {
        final XiniLoadResult result = loader().tryLoad(XiniSource.text("app.xini", ALLOW + SERVER.formatted(8081)));

        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.codes()).isEmpty(),
                () -> assertThat(state(result.configOrThrow()).scripts().runsScripts()).isTrue());
    }

    @Test
    @DisplayName("Err(msg) fails the load with XINI3022, the message and the values the check read")
    void errFailsTheLoad() {
        final String text = ALLOW + SERVER.formatted(8080);

        final XiniLoadException failure = assertThrows(XiniLoadException.class,
                () -> loader().load(XiniSource.text("app.xini", text)));

        assertThat(failure.diagnostics()).singleElement().satisfies(diagnostic -> assertAll(
                () -> assertThat(diagnostic.code()).isEqualTo("XINI3022"),
                () -> assertThat(diagnostic.severity()).isEqualTo(XiniDiagnostic.Severity.ERROR),
                () -> assertThat(diagnostic.message())
                        .isEqualTo("check `server.ports_differ` failed: port and admin_port are both 8080"),
                () -> assertThat(diagnostic.line()).as("the location of the check").isEqualTo(7),
                () -> assertThat(diagnostic.render()).contains("`server.port` = 8080")
                        .contains("`server.admin_port` = 8080")));
    }

    @Test
    @DisplayName("every check runs and every failure is reported: false, Err and a trap, across the included files")
    void reportsEveryFailure() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("base.xini", ALLOW
                + "[base]\nn: int = 1\ncheck small = self.n > 5\n"));
        final String root = "#xini 1\n#include 'base.xini'\n#scripts allow\n[app]\nm: int = 2\n"
                + "check holds = self.m == 2\n"
                + "check falls = self.m == 3\n"
                + "check errs = { if self.m == 2 { Err(\"two\") } else { Ok(()) } }\n"
                + "check traps = 1 / (self.m - 2) == 0\n";

        final XiniLoadResult result = loader().files(files).tryLoad(XiniSource.text("root.xini", root));
        final XiniLoadException failure = assertThrows(XiniLoadException.class,
                () -> loader().files(files).load(XiniSource.text("root.xini", root)));

        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.codes()).containsExactlyInAnyOrder("XINI3022", "XINI3022", "XINI3022",
                        "XINI3002"),
                () -> assertThat(result.diagnostics()).extracting(XiniDiagnostic::message).contains(
                        "check `base.small` failed: the check is false",
                        "check `app.falls` failed: the check is false",
                        "check `app.errs` failed: two"),
                () -> assertThat(failure.diagnostics()).extracting(XiniDiagnostic::code)
                        .containsExactlyInAnyOrder("XINI3022", "XINI3022", "XINI3022", "XINI3002"));
    }

    @Test
    @DisplayName("a failed check that reads a secret never shows it: two secrets give equal output")
    void masksSecrets() {
        final String first = render("secret pw: string = \"hunter2\"\n");
        final String second = render("secret pw: string = \"swordfish\"\n");
        final String open = render("pw: string = \"hunter2\"\n");

        assertAll(
                () -> assertThat(first).contains("XINI3022").doesNotContain("hunter2"),
                () -> assertThat(second).doesNotContain("swordfish"),
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(open).as("positive control").contains("hunter2"));
    }

    @Test
    @DisplayName("a value two checks read is evaluated once and stays memoised")
    void forcedValuesStayMemoised() {
        final PublishedState state = state(loader().load(XiniSource.text("app.xini", ALLOW
                + "[s]\nc: int = ${ 1 + 1 }\ncheck a = self.c == 2\ncheck b = self.c > 0\n")));

        assertAll(
                () -> assertThat(state.scripts().log().evaluations(XiniPath.parse("s.c"))).isEqualTo(1L),
                () -> assertThat(state.scripts().log().total()).isEqualTo(1L));
    }

    @Test
    @DisplayName("a constant that traps fails the load, and then no check runs")
    void noCheckAfterAConstantFails() {
        final XiniLoadResult result = loader().tryLoad(XiniSource.text("app.xini", ALLOW
                + "script {\n  const D: int = 0;\n  const Z: int = 10 / D;\n}\n[s]\ncheck never = false\n"));

        assertThat(result.codes()).containsExactly("XINI3024");
    }

    @Test
    @DisplayName("checks of a file whose scripts do not run never run")
    void deniedChecksNeverRun() {
        final XiniLoadResult denied = loader().tryLoad(XiniSource.text("app.xini",
                "#xini 1\n#scripts deny\n[s]\ncheck never = false\n"));
        final XiniLoadResult ceiling = Xini.loader().scripts(ScriptMode.TEXT).tryLoad(XiniSource.text("app.xini",
                ALLOW + "[s]\ncheck never = false\n"));

        assertAll(
                () -> assertThat(denied.hasErrors()).isFalse(),
                () -> assertThat(denied.codes()).doesNotContain("XINI3022"),
                () -> assertThat(ceiling.hasErrors()).isFalse(),
                () -> assertThat(ceiling.codes()).doesNotContain("XINI3022"));
    }

    @Test
    @DisplayName("a reload runs the checks again; a reload whose check fails keeps the old state")
    void reloadRunsTheChecks(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("app.xini");
        Files.writeString(file, ALLOW + SERVER.formatted(8081), StandardCharsets.UTF_8);
        final XiniConfig config = loader().load(file);
        final PublishedState first = state(config);
        Files.writeString(file, ALLOW + SERVER.formatted(9090), StandardCharsets.UTF_8);

        final XiniReloadResult passed = config.tryReload();
        final PublishedState second = state(config);
        Files.writeString(file, ALLOW + SERVER.formatted(8080), StandardCharsets.UTF_8);
        final XiniReloadResult failed = config.tryReload();

        assertAll(
                () -> assertThat(passed.hasErrors()).isFalse(),
                () -> assertThat(second).isNotSameAs(first),
                () -> assertThat(config.getInt("server.admin_port")).isEqualTo(9090),
                () -> assertThat(failed.hasErrors()).isTrue(),
                () -> assertThat(failed.codes()).containsExactly("XINI4060", "XINI3022"),
                () -> assertThat(state(config)).isSameAs(second),
                () -> assertThat(state(config).scripts()).isSameAs(second.scripts()));
    }

    @Test
    @DisplayName("a load that runs the script check reports each model diagnostic once")
    void reportsEachDiagnosticOnce() {
        final String warned = ALLOW + "[a]\nx: int = 1\n[b]\ny: int = 2\n[a]\nz: int = 3\n";

        final XiniLoadResult loaded = loader().tryLoad(XiniSource.text("app.xini", warned));
        final XiniLoadResult failed = loader().tryLoad(XiniSource.text("app.xini", warned + "check no = false\n"));
        final XiniLoadException thrown = assertThrows(XiniLoadException.class,
                () -> loader().load(XiniSource.text("app.xini", warned + "check no = false\n")));

        assertAll(
                () -> assertThat(loaded.codes()).containsExactly("XINI1203"),
                () -> assertThat(state(loaded.configOrThrow()).diagnostics()).hasSize(1),
                () -> assertThat(failed.codes()).containsExactlyInAnyOrder("XINI1203", "XINI3022"),
                () -> assertThat(thrown.diagnostics()).extracting(XiniDiagnostic::code)
                        .containsExactlyInAnyOrder("XINI1203", "XINI3022"));
    }

    @Test
    @DisplayName("a lenient override in a file that allows scripts still runs its scripts")
    void lenientOverridesRunScripts() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("base.xini", "#xini 1\nfinal port = 1\n"));
        final String root = ALLOW.replace("#scripts", "#include 'base.xini'\n#scripts") + "port = 2\n";

        final XiniLoadResult holds = loader().files(files).lenientOverrides(true).tryLoad(
                XiniSource.text("root.xini", root + "check one = self.port == 1\n"));
        final XiniLoadResult fails = loader().files(files).lenientOverrides(true).tryLoad(
                XiniSource.text("root.xini", root + "check two = self.port == 2\n"));

        assertAll(
                () -> assertThat(holds.hasErrors()).isFalse(),
                () -> assertThat(holds.codes()).containsExactly("XINI1600"),
                () -> assertThat(state(holds.configOrThrow()).scripts().runsScripts()).isTrue(),
                () -> assertThat(fails.codes()).containsExactlyInAnyOrder("XINI1600", "XINI3022"));
    }

    /**
     * Renders the failure of a load whose check reads the key {@code s.pw} and fails.
     *
     * @param key the definition of {@code s.pw}
     * @return the rendering and the message of the failure
     */
    @NotNull
    private static String render(@NotNull final String key) {
        final String text = ALLOW + "[s]\n" + key + "check long = self.pw == \"x\"\n";
        final XiniLoadResult result = loader().tryLoad(XiniSource.text("app.xini", text));
        assertThat(result.hasErrors()).as("the load fails").isTrue();
        final XiniLoadException failure = assertThrows(XiniLoadException.class,
                () -> loader().load(XiniSource.text("app.xini", text)));
        return result.render() + '\n' + failure.getMessage() + '\n'
                + failure.diagnostics().stream().map(XiniDiagnostic::render).toList();
    }

    /**
     * Returns a loader that grants scripts.
     *
     * @return the loader
     */
    @NotNull
    private static XiniLoader.Builder loader() {
        return Xini.loader().scripts(ScriptMode.ALLOW);
    }

    /**
     * Returns the published state of a configuration.
     *
     * @param config the configuration
     * @return its current state
     */
    @NotNull
    private static PublishedState state(@NotNull final XiniConfig config) {
        return ((LiveConfig) config).state();
    }
}
