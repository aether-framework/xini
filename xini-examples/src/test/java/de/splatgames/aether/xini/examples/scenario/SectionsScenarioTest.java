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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Runs the sections scenario against its sample file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SectionsScenarioTest {

    /**
     * Directory the sample file is copied into.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("the scenario reads through views and lists entries in file order")
    void readsThroughViews() {
        final Path root = ScenarioFiles.copy(this.tempDir, "sections", "server.xini");
        final List<Object> result = SectionsScenario.sections(root.resolve("server.xini"));
        assertEquals(List.of(8080, true, 10_485_760L,
                List.of("host", "port"),
                List.of("host", "port", "tls.enabled", "tls.cert", "limits.upload.max_bytes"),
                2,
                List.of("server.host = 0.0.0.0 (line 4)",
                        "server.port = 8080 (line 5)",
                        "server.tls.enabled = true (line 8)",
                        "server.tls.cert = certs/server.pem (line 9)",
                        "server.limits.upload.max_bytes = 10485760L (line 12)"),
                false, 4), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("a section that is not in the file is a view, not null")
    void missingSectionIsNeverNull() {
        final Path root = ScenarioFiles.copy(this.tempDir, "sections", "server.xini");
        assertNotNull(Xini.load(root.resolve("server.xini")).section("database"));
    }
}
