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
import de.splatgames.aether.xini.exception.XiniTypeException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the mutation scenario and checks the bytes it saves.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MutationScenarioTest {

    /**
     * Directory the sample file is copied into.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("the scenario refuses the read-only key, keeps the volatile change unsaved and saves the port")
    void changesSavesAndReloads() {
        final Path root = ScenarioFiles.copy(this.tempDir, "mutation", "server.xini");
        final List<Object> result = MutationScenario.mutation(root.resolve("server.xini"));
        assertEquals(List.of("XINI4000", "Maintenance at 22:00", true, true, List.of(Path.of("server.xini")),
                "Welcome", 9090), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("the save changes exactly the port token and leaves every other byte")
    void saveChangesOneToken() throws IOException {
        final Path root = ScenarioFiles.copy(this.tempDir, "mutation", "server.xini");
        final Path file = root.resolve("server.xini");
        final String before = Files.readString(file, StandardCharsets.UTF_8);
        final int at = before.indexOf("= 8080");
        assertEquals(at, before.lastIndexOf("= 8080"), "the port token is unique");
        final String expected = before.substring(0, at) + "= 9090" + before.substring(at + "= 8080".length());
        MutationScenario.mutation(file);
        assertEquals(expected, Files.readString(file, StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("a second save writes nothing")
    void secondSaveWritesNothing() {
        final Path root = ScenarioFiles.copy(this.tempDir, "mutation", "server.xini");
        final XiniConfig config = Xini.load(root.resolve("server.xini"));
        config.set("server.port", 9090);
        assertEquals(1, config.trySave().writtenFiles().size());
        assertEquals(List.of(), config.trySave().writtenFiles());
    }

    @Test
    @DisplayName("a change of the volatile key alone leaves nothing to save")
    void volatileChangeIsNotSaved() throws IOException {
        final Path root = ScenarioFiles.copy(this.tempDir, "mutation", "server.xini");
        final Path file = root.resolve("server.xini");
        final byte[] before = Files.readAllBytes(file);
        final XiniConfig config = Xini.load(file);
        config.set("server.motd", "Maintenance at 22:00");
        assertTrue(config.isModified("server.motd"));
        assertFalse(config.hasUnsavedChanges());
        assertEquals(List.of(), config.trySave().writtenFiles());
        assertArrayEquals(before, Files.readAllBytes(file));
    }

    @Test
    @DisplayName("a value that does not fit the declared type of the port is refused with its code")
    void typedKeyRefusesText() throws IOException {
        final Path root = ScenarioFiles.copy(this.tempDir, "mutation", "server.xini");
        final Path file = root.resolve("server.xini");
        final byte[] before = Files.readAllBytes(file);
        final XiniConfig config = Xini.load(file);
        final XiniTypeException refused = assertThrows(XiniTypeException.class,
                () -> config.set("server.port", "abc"));
        assertEquals("XINI4001", refused.code());
        assertEquals(8080, config.getInt("server.port"));
        assertFalse(config.hasUnsavedChanges());
        assertEquals(List.of(), config.trySave().writtenFiles());
        assertArrayEquals(before, Files.readAllBytes(file));
    }
}
