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
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.load.XiniLimits;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.read.XiniRender;
import de.splatgames.aether.xini.edit.XiniSaveResult;
import de.splatgames.aether.xini.store.XiniWritability;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the includes scenario and probes the root jail around it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncludesScenarioTest {

    /**
     * Directory the sample files are copied into.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("the scenario reads three files, saves the included one and refuses the resource")
    void scenario() throws IOException {
        final Path root = ScenarioFiles.copy(this.tempDir, "includes", "app.xini", "defaults.xini",
                "conf.d/database.xini");
        final byte[] app = Files.readAllBytes(root.resolve("app.xini"));
        final byte[] defaults = Files.readAllBytes(root.resolve("defaults.xini"));
        final String database = Files.readString(root.resolve("conf.d/database.xini"), StandardCharsets.UTF_8);
        final int at = database.indexOf("pool = 8\n");
        assertEquals(at, database.lastIndexOf("pool = 8\n"), "the pool line is unique");
        final String expected = database.substring(0, at) + "pool = 16\n"
                + database.substring(at + "pool = 8\n".length());

        final List<Object> result = IncludesScenario.includes(root);

        assertEquals(List.of(9000, "0.0.0.0", List.of("app.main", "app.database", "app.defaults"),
                List.of(Path.of("conf.d", "database.xini")), XiniWritability.SOURCE_IS_RESOURCE, "XINI4003"), result);
        ScenarioFiles.assertNoMachinePath(result, root);
        assertTrue(Arrays.equals(app, Files.readAllBytes(root.resolve("app.xini"))), "app.xini unchanged");
        assertEquals(expected, Files.readString(root.resolve("conf.d/database.xini"), StandardCharsets.UTF_8));
        assertTrue(Arrays.equals(defaults, Files.readAllBytes(root.resolve("defaults.xini"))),
                "defaults.xini unchanged");
    }

    @Test
    @DisplayName("an absent optional include is silent, a present one is read")
    void optionalInclude() throws IOException {
        final Path root = ScenarioFiles.copy(this.tempDir, "includes", "app.xini", "defaults.xini",
                "conf.d/database.xini");
        final XiniLoadResult without = loader(root).tryLoad(root.resolve("app.xini"));
        assertEquals(List.of(), without.codes());
        assertEquals("0.0.0.0", without.configOrThrow().getString("server.host"));

        Files.writeString(root.resolve("local.xini"), "#xini 1\n\n[server]\nhost = \"127.0.0.1\"\n",
                StandardCharsets.UTF_8);
        final XiniLoadResult with = loader(root).tryLoad(root.resolve("app.xini"));
        assertEquals(List.of(), with.codes());
        assertEquals("127.0.0.1", with.configOrThrow().getString("server.host"));
        assertEquals(9000, with.configOrThrow().getInt("server.port"));
    }

    @Test
    @DisplayName("an absolute include below the root warns that it is not portable and saves into its file")
    void absoluteSpelling() throws IOException {
        final Path root = ScenarioFiles.copy(this.tempDir, "includes", "conf.d/database.xini");
        final Path database = root.resolve("conf.d").resolve("database.xini");
        final Path file = root.resolve("absolute.xini");
        Files.writeString(file, "#xini 1\n#include '" + database + "'\n", StandardCharsets.UTF_8);

        final XiniLoadResult result = Xini.loader().root(root).tryLoad(file);
        assertFalse(result.hasErrors(), result::render);
        assertEquals(List.of("XINI1415"), result.codes());
        assertEquals(XiniDiagnostic.Severity.WARNING, result.diagnostics().getFirst().severity());
        final XiniConfig config = result.configOrThrow();
        assertEquals(8, config.getInt("database.pool"));
        config.set("database.pool", 16);
        final XiniSaveResult saved = config.trySave();
        assertEquals(List.of(Path.of("conf.d", "database.xini")),
                saved.writtenFiles().stream().map(root::relativize).toList());
        assertTrue(Files.readString(database, StandardCharsets.UTF_8).contains("pool = 16\n"));
    }

    @Test
    @DisplayName("a request out of the jail fails alike whether the target exists or not")
    void jailEscape() throws IOException {
        final Path base = this.tempDir.toRealPath();
        final Path root = Files.createDirectory(base.resolve("root"));
        final Path outside = base.resolve("outside.xini");
        Files.writeString(outside, "#xini 1\n\n[shared]\nname = \"outside\"\n", StandardCharsets.UTF_8);
        assertFalse(Files.exists(base.resolve("missing.xini")));
        final Path file = root.resolve("app.xini");

        Files.writeString(file, "#xini 1\n#include '../outside.xini'\n", StandardCharsets.UTF_8);
        final XiniLoadResult existing = Xini.loader().root(root).tryLoad(file);
        Files.writeString(file, "#xini 1\n#include '../missing.xini'\n", StandardCharsets.UTF_8);
        final XiniLoadResult missing = Xini.loader().root(root).tryLoad(file);

        assertEquals(List.of("XINI1404"), existing.codes());
        assertEquals(List.of("XINI1404"), missing.codes());
        final String shown = existing.render(XiniRender.plain());
        assertFalse(shown.contains(outside.toString()), () -> "the rendering names the target: " + shown);
        assertEquals(missing.render(XiniRender.plain()), shown.replace("../outside.xini", "../missing.xini"));

        Files.writeString(file, "#xini 1\n#include '../outside.xini'\n", StandardCharsets.UTF_8);
        final XiniConfig granted = Xini.loader().root(root).allowRoot(base).load(file);
        assertEquals("outside", granted.getString("shared.name"));
    }

    @Test
    @DisplayName("a chain deeper than the include depth limit fails the load")
    void depthLimit() throws IOException {
        final Path root = this.tempDir.toRealPath();
        Files.writeString(root.resolve("app.xini"), "#xini 1\n#include 'a.xini'\n", StandardCharsets.UTF_8);
        Files.writeString(root.resolve("a.xini"), "#xini 1\n#include 'b.xini'\n", StandardCharsets.UTF_8);
        Files.writeString(root.resolve("b.xini"), "#xini 1\n\n[b]\nkey = 1\n", StandardCharsets.UTF_8);

        final XiniLoadResult deep = Xini.loader().root(root)
                .limits(XiniLimits.defaults().withMaxIncludeDepth(1))
                .tryLoad(root.resolve("app.xini"));
        assertEquals(List.of("XINI1407"), deep.codes());

        final XiniLoadResult wide = Xini.loader().root(root)
                .limits(XiniLimits.defaults().withMaxIncludeDepth(2))
                .tryLoad(root.resolve("app.xini"));
        assertEquals(List.of(), wide.codes());
    }

    /**
     * Builds the loader of the scenario for a root directory.
     *
     * @param root the jail
     * @return a loader builder with the root and the depth limit of the scenario
     */
    @NotNull
    private static XiniLoader.Builder loader(@NotNull final Path root) {
        return Xini.loader()
                .root(root)
                .limits(XiniLimits.defaults().withMaxIncludeDepth(4));
    }
}
