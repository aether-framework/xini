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

package de.splatgames.aether.xini.examples;

import de.splatgames.aether.xini.edit.XiniSaveResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Executes the live configuration documentation examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiveExamplesTest {

    /**
     * Directory the file of the save example is written into.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("live set changes persistent and volatile values")
    void changesPersistentAndVolatileValues() {
        assertEquals(List.of(9090, "preview", true, true, "XINI4000"), LiveExamples.liveSet());
    }

    @Test
    @DisplayName("a schema key is set after its rule accepted the value")
    void setsASchemaKey() {
        assertEquals(List.of(9090, "XINI5062"), LiveExamples.liveSetKey());
    }

    @Test
    @DisplayName("live edit publishes atomically and captures refusal")
    void publishesAtomicEditAndCapturesRefusal() {
        assertEquals(List.of("example.test", 8443, 2, List.of("XINI4000")), LiveExamples.liveEdit());
    }

    @Test
    @DisplayName("change listener sees only its section and only while subscribed")
    void reportsChangesOfOneSection() {
        assertEquals(List.of("SET [server.port] 8080 -> 9090"), LiveExamples.changeListener());
    }

    @Test
    @DisplayName("a save rewrites the value and keeps the comment behind it")
    void savesOneEditedValue() {
        assertEquals(List.of("9090", "#xini 1\n[server]\nport = 9090 ; behind the proxy\n", false),
                LiveExamples.liveSave());
    }

    @Test
    @DisplayName("a save of a file on disk rewrites the value and keeps the comment behind it")
    void savesAFileOnDisk() throws IOException {
        final Path file = this.tempDir.resolve("app.xini");
        Files.writeString(file, "#xini 1\n[server]\nport = 8080 ; behind the proxy\n");
        assertEquals(List.of(true, false), LiveExamples.liveSaveFile(file));
        assertEquals("#xini 1\n[server]\nport = 9090 ; behind the proxy\n", Files.readString(file));
    }

    @Test
    @DisplayName("a conflicting save writes nothing; a reload that keeps the change and a second save write it")
    void resolvesASaveConflict() {
        assertEquals(List.of(XiniSaveResult.Status.CONFLICT, List.of("XINI4031"),
                "#xini 1\n[server]\nhost = example.test\nport = 9090\n"), LiveExamples.liveSaveConflict());
    }

    @Test
    @DisplayName("a reload takes the new file and keeps an unsaved change when asked to")
    void reloadsWithAnUnsavedChange() {
        assertEquals(List.of(true, "[server.host]", "example.test", 9090), LiveExamples.liveReload());
    }

    @Test
    @DisplayName("an export has unsaved values, hides secrets, and reveals them on request")
    void exportsCurrentValues() {
        assertEquals(List.of(true, false, "abc"), LiveExamples.liveExport());
    }

    @Test
    @DisplayName("a listener sees the reload of a changed file with the changed path")
    void reloadNotifiesTheListener() {
        assertEquals(List.of(true, List.of("RELOAD [server.max_players] 150"), 150), LiveExamples.reloadOnChange());
    }

    @Test
    @DisplayName("a reload of a broken file fails and keeps the previous values")
    void brokenReloadKeepsThePreviousValues() {
        final List<Object> result = LiveExamples.reloadBrokenFile();
        assertEquals(true, result.get(0));
        assertEquals("XINI4060", ((List<?>) result.get(1)).getFirst());
        assertEquals(100, result.get(2));
    }
}
