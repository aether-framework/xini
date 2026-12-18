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
import de.splatgames.aether.xini.internal.script.ScriptState;
import de.splatgames.aether.xini.live.XiniReloadResult;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests what a load does with the scripts of the files whose scripts run: their diagnostics, their constants and the
 * script state each published state holds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class ScriptLoadTest {

    /**
     * Header of a file that asks to run its scripts.
     */
    private static final String ALLOW = "#xini 1\n#scripts allow\n";

    /**
     * Header of a file that refuses to run its scripts.
     */
    private static final String DENY = "#xini 1\n#scripts deny\n";

    @ParameterizedTest(name = "{0}")
    @DisplayName("a script error fails the load of a file whose scripts run")
    @CsvSource(delimiter = '|', textBlock = """
            type error       | v: int = ${ "a" }\\n                                  | XINI2301
            derived secret   | secret pw = "x"\\nw = ${ self.pw }\\n                | XINI2506
            static cycle     | a: int = ${ self.b }\\nb: int = ${ self.a }\\n        | XINI2505
            extern unbound   | script {\\n  extern fn load() -> int;\\n}\\n           | XINI2611
            """)
    void scriptErrorsFailTheLoad(@NotNull final String name, @NotNull final String body,
                                 @NotNull final String code) {
        final String text = ALLOW + unescape(body);

        final XiniLoadException failure = assertThrows(XiniLoadException.class,
                () -> loader(ScriptMode.ALLOW).load(XiniSource.text("app.xini", text)));
        final XiniLoadResult result = loader(ScriptMode.ALLOW).tryLoad(XiniSource.text("app.xini", text));

        assertAll(
                () -> assertThat(failure.diagnostics()).extracting(XiniDiagnostic::code).contains(code),
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.codes()).contains(code),
                () -> assertThat(result.configOrNull()).isNull());
    }

    @Test
    @DisplayName("the same scripts under deny load with XINI2015 and no script diagnostic")
    void deniedScriptsLoad() {
        final XiniLoadResult result = loader(ScriptMode.ALLOW).tryLoad(
                XiniSource.text("app.xini", DENY + "v: int = ${ \"a\" }\n"));

        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.codes()).containsExactly("XINI2015"),
                () -> assertThat(state(result.configOrThrow()).scripts()).isSameAs(ScriptState.NONE));
    }

    @Test
    @DisplayName("a host that grants no scripts loads the file without its script diagnostics")
    void hostCeilingSkipsScripts() {
        final XiniLoadResult result = loader(ScriptMode.TEXT).tryLoad(
                XiniSource.text("app.xini", ALLOW + "v: int = ${ \"a\" }\n"));

        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.codes()).doesNotContain("XINI2301"),
                () -> assertThat(state(result.configOrThrow()).scripts()).isSameAs(ScriptState.NONE));
    }

    @Test
    @DisplayName("the model and the scripts of one load both report")
    void reportsModelAndScripts() {
        final XiniLoadResult result = loader(ScriptMode.ALLOW).tryLoad(
                XiniSource.text("app.xini", ALLOW + "v: int = ${ \"a\" }\n\"k\\q\" = 1\n"));

        assertThat(result.codes()).containsExactly("XINI2301", "XINI1001");
    }

    @Test
    @DisplayName("a load of INI files demands no script query and holds no script state")
    void iniLoadsStayScriptFree() {
        final XiniConfig config = loader(ScriptMode.ALLOW).load(XiniSource.text("app.ini", "[a]\nk = v\n"));

        assertNoScriptQuery(state(config));
    }

    @Test
    @DisplayName("a load whose files keep their scripts as text demands no script query")
    void textLoadsStayScriptFree() {
        final XiniConfig config = loader(ScriptMode.ALLOW).load(
                XiniSource.text("app.xini", "#xini 1\n#scripts text\nv: int = ${ \"a\" }\n"));

        assertNoScriptQuery(state(config));
    }

    @Test
    @DisplayName("a load whose scripts run holds a script state and has checked its scripts")
    void allowedLoadsRunScripts() {
        final PublishedState state = state(loader(ScriptMode.ALLOW).load(
                XiniSource.text("app.xini", ALLOW + "x: int = ${ 1 }\n")));
        final long before = state.evaluator().statistics().executions();

        final Boolean checked = state.evaluator().get(XiniScriptQueries.SCRIPT_CHECK, state.snapshot().load());

        assertAll(
                () -> assertThat(checked).isTrue(),
                () -> assertThat(state.scripts().runsScripts()).isTrue(),
                () -> assertThat(state.scripts()).isNotSameAs(ScriptState.NONE),
                () -> assertThat(state.scripts().log().total()).as("nothing evaluated at load").isZero(),
                () -> assertThat(state.evaluator().statistics().executions()).isEqualTo(before));
    }

    @Test
    @DisplayName("a constant that names a later one loads")
    void loadsConstantsInDependencyOrder() {
        final XiniLoadResult result = loader(ScriptMode.ALLOW).tryLoad(XiniSource.text("app.xini", ALLOW
                + "script {\n  const A: int = B + 1;\n  const B: int = 2;\n}\nx: int = ${ A }\n"));

        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.codes()).isEmpty());
    }

    @Test
    @DisplayName("a trapping constant is a load error with the trap")
    void trappingConstantsFailTheLoad() {
        final String text = ALLOW + "script {\n  const D: int = 0;\n  const Z: int = 10 / D;\n}\nx: int = ${ 1 }\n";

        final XiniLoadException failure = assertThrows(XiniLoadException.class,
                () -> loader(ScriptMode.ALLOW).load(XiniSource.text("app.xini", text)));

        assertThat(failure.diagnostics()).singleElement().satisfies(diagnostic -> assertAll(
                () -> assertThat(diagnostic.code()).isEqualTo("XINI3024"),
                () -> assertThat(diagnostic.severity()).isEqualTo(XiniDiagnostic.Severity.ERROR),
                () -> assertThat(diagnostic.message())
                        .isEqualTo("constant `Z` could not be evaluated: XINI3002 division by zero")));
    }

    @Test
    @DisplayName("constants run under the script limits of the loader")
    void constantsHonourTheLimits() {
        final XiniLoadResult result = Xini.loader().scripts(ScriptMode.ALLOW)
                .limits(XiniLimits.defaults().withScript(ScriptLimits.defaults().withMaxLength(4)))
                .tryLoad(XiniSource.text("app.xini",
                        ALLOW + "script {\n  const S: string = \"abcd\" + \"efgh\";\n}\n"));

        assertThat(result.diagnostics()).singleElement().satisfies(diagnostic -> assertAll(
                () -> assertThat(diagnostic.code()).isEqualTo("XINI3024"),
                () -> assertThat(diagnostic.message()).startsWith("constant `S` could not be evaluated: XINI3013")));
    }

    @Test
    @DisplayName("script errors of a load are capped by the error limit")
    void capsScriptErrors() {
        final XiniLoadException failure = assertThrows(XiniLoadException.class, () -> Xini.loader()
                .scripts(ScriptMode.ALLOW).limits(XiniLimits.defaults().withMaxErrors(2))
                .load(XiniSource.text("app.xini", ALLOW
                        + "a: int = ${ \"a\" }\nb: int = ${ \"b\" }\nc: int = ${ \"c\" }\nd: int = ${ \"d\" }\n")));

        assertAll(
                () -> assertThat(failure.diagnostics()).filteredOn(diagnostic -> diagnostic.severity()
                        == XiniDiagnostic.Severity.ERROR).extracting(XiniDiagnostic::code)
                        .containsExactly("XINI2301", "XINI2301"),
                () -> assertThat(failure.diagnostics()).extracting(XiniDiagnostic::code).contains("XINI5010"));
    }

    @Test
    @DisplayName("a script error never shows the source of a secret key")
    void masksSecretSources() {
        final String first = render(ALLOW + "secret v: int = ${ \"hunter2\" }\n");
        final String second = render(ALLOW + "secret v: int = ${ \"swordfish\" }\n");
        final String open = render(ALLOW + "v: int = ${ \"hunter2\" }\n");

        assertAll(
                () -> assertThat(first).contains("XINI2301").doesNotContain("hunter2"),
                () -> assertThat(second).doesNotContain("swordfish"),
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(open).as("positive control").contains("hunter2"));
    }

    @Test
    @DisplayName("a reload whose scripts fail keeps the published state")
    void failedReloadKeepsTheState(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("app.xini");
        Files.writeString(file, ALLOW + "x: int = ${ 1 }\n", StandardCharsets.UTF_8);
        final XiniConfig config = loader(ScriptMode.ALLOW).load(file);
        final PublishedState before = state(config);
        Files.writeString(file, ALLOW + "x: int = ${ \"a\" }\n", StandardCharsets.UTF_8);

        final XiniReloadResult result = config.tryReload();

        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.codes()).contains("XINI2301"),
                () -> assertThat(state(config)).isSameAs(before),
                () -> assertThat(state(config).scripts()).isSameAs(before.scripts()));
    }

    /**
     * Proves that a load demanded no script query and holds no script state.
     *
     * <p>The script check of the load is demanded afterwards: if the load had demanded it, the answer would come from
     * the memo and the evaluator would execute nothing.
     *
     * @param state the loaded state
     */
    private static void assertNoScriptQuery(@NotNull final PublishedState state) {
        final long before = state.evaluator().statistics().executions();

        final Boolean checked = state.evaluator().get(XiniScriptQueries.SCRIPT_CHECK, state.snapshot().load());

        assertAll(
                () -> assertThat(checked).isTrue(),
                () -> assertThat(state.scripts()).isSameAs(ScriptState.NONE),
                () -> assertThat(state.scripts().runsScripts()).isFalse(),
                () -> assertThat(state.evaluator().statistics().executions()).isGreaterThan(before));
    }

    /**
     * Renders the failure of a load that must fail.
     *
     * @param text the file text
     * @return the message and the rendering of every diagnostic
     */
    @NotNull
    private static String render(@NotNull final String text) {
        final XiniLoadResult result = loader(ScriptMode.ALLOW).tryLoad(XiniSource.text("app.xini", text));
        assertThat(result.hasErrors()).as("the load fails").isTrue();
        final XiniLoadException failure = assertThrows(XiniLoadException.class,
                () -> loader(ScriptMode.ALLOW).load(XiniSource.text("app.xini", text)));
        return result.render() + '\n' + failure.getMessage();
    }

    @Test
    @DisplayName("a lenient override does not break a load with scripts")
    void lenientOverridesKeepTheLoad() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("base.xini", "#xini 1\nfinal port = 1\n"));
        final XiniLoadResult result = loader(ScriptMode.ALLOW).files(files).lenientOverrides(true).tryLoad(
                XiniSource.text("root.xini", ALLOW + "#include 'base.xini'\nport = 2\nv: int = ${ 1 + 1 }\n"));

        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.codes()).containsExactly("XINI1600"),
                () -> assertThat(result.configOrThrow().getInt("port")).isEqualTo(1));
    }

    /**
     * Returns a loader with a script ceiling.
     *
     * @param mode the host ceiling
     * @return the loader
     */
    @NotNull
    private static XiniLoader.Builder loader(@NotNull final ScriptMode mode) {
        return Xini.loader().scripts(mode);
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

    /**
     * Turns the escaped line breaks of a table cell into line breaks.
     *
     * @param cell the cell
     * @return the text
     */
    @NotNull
    private static String unescape(@NotNull final String cell) {
        return cell.replace("\\n", "\n");
    }
}
