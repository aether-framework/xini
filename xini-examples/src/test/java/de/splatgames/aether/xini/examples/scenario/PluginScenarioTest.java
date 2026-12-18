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

package de.splatgames.aether.xini.examples.scenario;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.examples.AuditExamples;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Loads two third-party plugin directories with the strict loader of the plugin scenario.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PluginScenarioTest {

    /**
     * Directory the sample files are copied into.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("the metrics plugin loads with its computed priority ignored")
    void metricsPlugin() {
        final Path root = copyPlugins();
        final List<Object> result = PluginScenario.plugin(root.resolve("metrics"));
        assertEquals(List.of(new PluginScenario.PluginSettings("metrics", 0, List.of("core")),
                List.of("plugin.priority")), result);
        assertEquals("[PluginSettings[name=metrics, priority=0, depends=[core]], [plugin.priority]]",
                result.toString());
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("the chat plugin cannot include the server file above its directory")
    void chatPluginLeavesJail() {
        final Path root = copyPlugins();
        final List<Object> result = PluginScenario.plugin(root.resolve("chat"));
        assertEquals(List.of("XINI0241", "XINI1404", "XINI2015"), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("an absolute spelling of the include leaves the jail too")
    void absoluteInclude() throws IOException {
        final Path root = copyPlugins();
        final String absolute = root.resolve("server.xini").toString();
        rewriteInclude(root, "'" + absolute + "'");
        final List<Object> result = PluginScenario.plugin(root.resolve("chat"));
        assertEquals(List.of("XINI0241", "XINI1415", "XINI1404", "XINI2015"), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("a backslash spelling of the include leaves the jail too")
    void backslashInclude() throws IOException {
        final Path root = copyPlugins();
        rewriteInclude(root, "'..\\server.xini'");
        final List<Object> result = PluginScenario.plugin(root.resolve("chat"));
        assertEquals(List.of("XINI0241", "XINI1415", "XINI1404", "XINI2015"), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("the rendering does not tell whether the file outside the jail exists")
    void noExistenceOracle() throws IOException {
        final Path root = copyPlugins();
        final String existing = renderChat(root);
        rewriteInclude(root, "'../absent.xini'");
        final String missing = renderChat(root);
        assertTrue(Files.isRegularFile(root.resolve("server.xini")));
        assertFalse(Files.exists(root.resolve("absent.xini")));
        assertEquals(missing, existing.replace("server.xini", "absent.xini"));
        assertTrue(existing.contains("XINI1404"), existing);
    }

    @Test
    @DisplayName("the metrics plugin is warned that its script forms do not run")
    void metricsWarning() {
        final Path root = copyPlugins();
        final XiniLoadResult result = strictLoader(root.resolve("metrics"))
                .tryLoad(root.resolve("metrics").resolve("plugin.xini"));
        assertFalse(result.hasErrors(), result::render);
        assertEquals(List.of("XINI0241", "XINI2015"), result.codes());
    }

    @Test
    @DisplayName("an audit of the metrics plugin lists its one script and no host function")
    void auditMetrics() {
        final Path root = copyPlugins();
        final List<String> findings =
                AuditExamples.auditUntrustedFile(XiniSource.file(root.resolve("metrics").resolve("plugin.xini")));
        assertEquals(List.of("COMPUTED at line 6, analysed true"), findings);
        ScenarioFiles.assertNoMachinePath(findings, root);
    }

    @Test
    @DisplayName("a plugin without a name is reported by its binding code, not thrown at the host")
    void missingName() throws IOException {
        final Path root = copyPlugins();
        final List<Object> result = PluginScenario.plugin(writePlugin(root, "nameless",
                "#xini 1\n[plugin]\npriority = 3\n"));
        assertEquals(List.of("XINI5000"), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("a plugin without a plugin section is reported by its binding code")
    void missingPluginSection() throws IOException {
        final Path root = copyPlugins();
        final List<Object> result = PluginScenario.plugin(writePlugin(root, "bare",
                "#xini 1\n[other]\nname = \"bare\"\n"));
        assertEquals(List.of("XINI5000"), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("a plain INI file without the plugin keys is reported, not thrown")
    void plainIni() throws IOException {
        final Path root = copyPlugins();
        final List<Object> result = PluginScenario.plugin(writePlugin(root, "plain",
                "[server]\nport=80\n"));
        assertEquals(List.of("XINI5000"), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("a priority of the wrong type is reported by its binding code")
    void wrongPriorityType() throws IOException {
        final Path root = copyPlugins();
        final List<Object> result = PluginScenario.plugin(writePlugin(root, "typed",
                "#xini 1\n[plugin]\nname = \"typed\"\npriority = \"high\"\n"));
        assertEquals(List.of("XINI5001"), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("a depends value of the wrong type is reported by its binding code")
    void wrongDependsType() throws IOException {
        final Path root = copyPlugins();
        final List<Object> result = PluginScenario.plugin(writePlugin(root, "listed",
                "#xini 1\n[plugin]\nname = \"listed\"\ndepends = 5\n"));
        assertEquals(List.of("XINI5001"), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("a plugin with a warning only still loads")
    void warningsDoNotFail() throws IOException {
        final Path root = copyPlugins();
        final List<Object> result = PluginScenario.plugin(root.resolve("metrics"));
        assertEquals(2, result.size());
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    /**
     * Writes a {@code plugin.xini} into a new plugin directory next to the copied ones.
     *
     * @param root the copy of the plugin directories
     * @param name the directory name of the new plugin
     * @param text the content of its file
     * @return the plugin directory
     * @throws IOException if the file cannot be written
     */
    @NotNull
    private static Path writePlugin(@NotNull final Path root, @NotNull final String name, @NotNull final String text)
            throws IOException {
        final Path directory = Files.createDirectories(root.resolve(name));
        Files.writeString(directory.resolve("plugin.xini"), text, StandardCharsets.UTF_8);
        return directory;
    }

    /**
     * Copies the two plugin directories and the server file above them.
     *
     * @return the real path of the copy
     */
    @NotNull
    private Path copyPlugins() {
        return ScenarioFiles.copy(this.tempDir, "plugins",
                "server.xini", "chat/plugin.xini", "metrics/plugin.xini");
    }

    /**
     * Replaces the include target of the chat plugin.
     *
     * @param root the copy of the plugin directories
     * @param target the new quoted include target
     * @throws IOException if the file cannot be rewritten
     */
    private static void rewriteInclude(@NotNull final Path root, @NotNull final String target) throws IOException {
        final Path file = root.resolve("chat").resolve("plugin.xini");
        final String text = Files.readString(file, StandardCharsets.UTF_8);
        final String changed = text.replace("'../server.xini'", target);
        assertFalse(text.equals(changed), "the include line is present");
        Files.writeString(file, changed, StandardCharsets.UTF_8);
    }

    /**
     * Loads the chat plugin with the strict loader and renders its diagnostics.
     *
     * @param root the copy of the plugin directories
     * @return the rendered diagnostics
     */
    @NotNull
    private static String renderChat(@NotNull final Path root) {
        final XiniLoadResult result = strictLoader(root.resolve("chat"))
                .tryLoad(root.resolve("chat").resolve("plugin.xini"));
        assertTrue(result.hasErrors());
        return result.render();
    }

    /**
     * Builds the loader the scenario uses for one plugin directory.
     *
     * @param directory the plugin directory
     * @return the strict loader without scripts
     */
    @NotNull
    private static XiniLoader strictLoader(@NotNull final Path directory) {
        return Xini.loader()
                .root(directory)
                .limits(XiniLimits.strict())
                .scripts(ScriptMode.DENY)
                .build();
    }
}
