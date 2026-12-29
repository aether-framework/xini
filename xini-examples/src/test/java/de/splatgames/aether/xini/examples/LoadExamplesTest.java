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

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Executes every compiled facade documentation region.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LoadExamplesTest {

    /**
     * Temporary directory for the disk-load example.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("the facade examples load file and text sources")
    void basicLoads() throws IOException {
        final Path file = this.tempDir.resolve("app.xini");
        try (InputStream in = LoadExamplesTest.class.getResourceAsStream("load/app.xini")) {
            assertNotNull(in, "the sample file load/app.xini is on the class path");
            Files.write(file, in.readAllBytes());
        }
        assertEquals("[general]\nname = demo\n", Files.readString(file, StandardCharsets.UTF_8));
        assertEquals("demo", LoadExamples.facadeLoadFile(file));
        assertEquals(List.of("demo"), LoadExamples.facadeTryLoad(file));
        assertEquals("8080", LoadExamples.facadeParseText());
    }

    @Test
    @DisplayName("the getter and INI section examples produce fixed values")
    void reads() {
        assertEquals(List.of("example.org", "8080", "null"), LoadExamples.facadeStringTriad());
        assertEquals(List.of("c", "c"), LoadExamples.facadeIniSections());
        assertEquals("demo", LoadExamples.facadeMemoryFiles());
        assertEquals(List.of("25565", "42"), LoadExamples.facadeMemoryIncludes());
        assertEquals(8, LoadExamples.facadeTryGet(Xini.parse("[server]\nworkers = 8\n")));
        assertEquals(4, LoadExamples.facadeTryGet(Xini.parse("[server]\nname = api\n")));
    }

    @Test
    @DisplayName("non-throwing load examples return and render diagnostics")
    void diagnostics() {
        final Path missing = this.tempDir.resolve("missing.xini");
        assertEquals(List.of("XINI1405"), LoadExamples.facadeTryLoad(missing));
        assertTrue(LoadExamples.facadeRenderDiagnostics(missing).startsWith("error[XINI1405]:"));
    }

    @Test
    @DisplayName("the missing key example exposes code and suggestion")
    void missingKey() {
        final XiniConfig config = Xini.parse("[server]\nport = 8080\n");
        assertEquals(List.of("XINI5000", "server.port"), LoadExamples.facadeMissingKey(config));
    }

    @Test
    @DisplayName("the cancellation example catches the facade exception with its code")
    void cancelledLoad() {
        assertEquals("XINI5014", LoadExamples.facadeCancelledLoad());
    }

    @Test
    @DisplayName("the missing key example also handles no suggestion")
    void missingKeyWithoutSuggestion() {
        final XiniConfig config = Xini.parse("database.port = 5432\n");
        assertEquals(List.of("XINI5000", ""), LoadExamples.facadeMissingKey(config));
    }

    @Test
    @DisplayName("loader reuse and snapshot examples expose independent state")
    void loaderAndSnapshot() {
        assertEquals(List.of("one", "two"), LoadExamples.facadeLoaderReuse());
        final XiniConfig config = Xini.load(de.splatgames.aether.xini.load.XiniSource.text("named.xini", "a = b\n"));
        assertEquals("mem:/named.xini@1", LoadExamples.facadeSnapshot(config));
        assertEquals(List.of(1, 2), LoadExamples.facadeSnapshotContrast());
    }

    @Test
    @DisplayName("loader options examples apply limits, symbols, grants and resources")
    void loaderOptions() {
        assertEquals("500:3", LoadExamples.facadeLimits());
        assertEquals(64, LoadExamples.facadeHostSymbols());
        assertTrue(LoadExamples.facadeScriptGrants());
        assertEquals(42L, LoadExamples.facadeScriptPolicy());
        assertEquals("0.0.0.0", LoadExamples.facadeClasspathInclude());
    }

    @Test
    @DisplayName("the facade access explanation is bundled")
    void explanation() {
        assertTrue(LoadExamples.explainAccessCode());
    }

    @Test
    @DisplayName("the facade's code catalog finds a runtime code and no command-line code")
    void catalog() {
        assertTrue(LoadExamples.catalogFindsRuntimeCode());
    }
}
