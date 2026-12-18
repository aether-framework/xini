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
import de.splatgames.aether.xini.load.XiniLoadResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the symbols scenario with different host symbols.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SymbolsScenarioTest {

    /**
     * Directory the sample file is copied into.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("a production host with eight workers gets the info level and the large pool")
    void productionHost() {
        final Path root = ScenarioFiles.copy(this.tempDir, "symbols", "app.xini");
        final List<Object> result = SymbolsScenario.symbols(root.resolve("app.xini"), false, 8);
        assertEquals(List.of("info", 64, "production", false), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("DEBUG selects the debug level")
    void debugLevel() {
        final Path root = ScenarioFiles.copy(this.tempDir, "symbols", "app.xini");
        assertEquals(List.of("debug", 64, "production", false),
                SymbolsScenario.symbols(root.resolve("app.xini"), true, 8));
    }

    @Test
    @DisplayName("fewer than eight workers leave the pool to its fallback")
    void smallHost() {
        final Path root = ScenarioFiles.copy(this.tempDir, "symbols", "app.xini");
        assertEquals(List.of("info", 16, "production", false),
                SymbolsScenario.symbols(root.resolve("app.xini"), false, 4));
    }

    @Test
    @DisplayName("a symbol the host did not define is a load error")
    void undefinedSymbol() {
        final Path root = ScenarioFiles.copy(this.tempDir, "symbols", "app.xini");
        final XiniLoadResult result = Xini.loader()
                .define("DEBUG", false)
                .define("ENV", "production")
                .tryLoad(root.resolve("app.xini"));
        assertTrue(result.hasErrors());
        assertTrue(result.codes().contains("XINI1721"), () -> "codes: " + result.codes());
    }

    @Test
    @DisplayName("setting the symbol-valued key replaces only the reference in the file")
    void setReplacesReference() throws IOException {
        final Path root = ScenarioFiles.copy(this.tempDir, "symbols", "app.xini");
        final Path file = root.resolve("app.xini");
        final String before = Files.readString(file, StandardCharsets.UTF_8);
        final int at = before.indexOf("${ENV}");
        assertEquals(at, before.lastIndexOf("${ENV}"), "the reference is unique");
        final String expected = before.substring(0, at) + "\"staging\"" + before.substring(at + "${ENV}".length());
        final XiniConfig config = Xini.loader()
                .define("DEBUG", false)
                .define("ENV", "production")
                .define("WORKERS", 8)
                .load(file);
        config.set("app.environment", "staging");
        config.save();
        assertEquals(expected, Files.readString(file, StandardCharsets.UTF_8));
    }
}
