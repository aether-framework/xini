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

package de.splatgames.aether.xini.examples.scenario.app;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests the server against in-memory configuration: no disk, no temporary directory and no extra dependency.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ServerTest {

    // @formatter:off
    // @start region="scenarioUnitTest"
    @Test
    @DisplayName("the configured port is used")
    void usesConfiguredPort() {
        final XiniConfig config = Xini.parse("""
                [server]
                port = 9000
                """);

        assertEquals(9000, new Server(config).port());
    }

    @Test
    @DisplayName("a remembered port is saved without touching the comment")
    void savesRememberedPort() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("server.xini", """
                [server]
                port = 9000   ; default
                """));
        final XiniConfig config = Xini.load(XiniSource.memory(files, "server.xini"));

        new Server(config).rememberPort(9001);

        assertEquals("""
                [server]
                port = 9001   ; default
                """, files.text("server.xini"));
    }

    @Test
    @DisplayName("an edit of the file is seen after a reload and reported to listeners")
    void reloadsEditedFile() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("server.xini", "[server]\nport = 1\n"));
        final XiniConfig config = Xini.load(XiniSource.memory(files, "server.xini"));
        final List<Integer> seen = new ArrayList<>();
        config.onChange("server.port", change -> seen.add(change.current().getInt("server.port")));

        files.put("server.xini", "[server]\nport = 2\n");
        config.reload();

        assertEquals(List.of(2), seen);
    }

    @Test
    @DisplayName("a wrong type is reported with its position")
    void reportsWrongType() {
        final XiniLoadResult result = Xini.loader()
                .schema(XiniSchema.of(XiniKey.ofInt("server.port")))
                .tryLoad(XiniSource.text("server.xini", "#xini 1\n[server]\nport = \"x\"\n"));

        assertTrue(result.hasErrors());
        assertEquals(List.of("XINI5061"), result.codes());      // codes are API, wording is not
        assertEquals(3, result.diagnostics().getFirst().line());
        assertEquals(8, result.diagnostics().getFirst().column());   // the value, after "port = "
    }
    // @end
    // @formatter:on
}
