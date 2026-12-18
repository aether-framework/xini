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

package de.splatgames.aether.xini.examples.store.io;

import de.splatgames.aether.xini.store.io.ChangeProbe;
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
 * Executes every compiled file-store documentation region.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FileStoreExamplesTest {

    /**
     * Temporary directory for examples that access disk.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("atomic write replaces the example file")
    void atomicWrite() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        assertTrue(FileStoreExamples.atomicWrite(directory));
        assertEquals("[server]\nport = 9090\n",
                Files.readString(directory.resolve("server.ini"), StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("change probe observes unchanged changed and missing states")
    void changeProbe() throws IOException {
        assertEquals(List.of(ChangeProbe.State.UNCHANGED, ChangeProbe.State.CHANGED, ChangeProbe.State.MISSING),
                FileStoreExamples.changeProbe(this.tempDir.toRealPath()));
    }

    @Test
    @DisplayName("retry policy copies expose the documented values")
    void retryPolicy() {
        assertEquals(List.of(8, true), FileStoreExamples.retryPolicy());
    }

    @Test
    @DisplayName("save code explanation lookup finds the bundled resource")
    void explainSaveCode() {
        assertTrue(FileStoreExamples.explainSaveCode());
    }
}
