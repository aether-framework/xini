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

import de.splatgames.aether.xini.examples.tutorial.SampleFiles;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Executes the regions that grant scripts and bound what a load may use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptGrantExamplesTest {

    /**
     * Temporary directory for the server file.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("a granted file computes max_players, an ungranted read is refused with its reason")
    void grants() {
        final Path config = SampleFiles.copy(this.tempDir, "/examples/howto/scripts/config/", "server.xini");
        final Path file = config.resolve("server.xini");
        assertEquals(64, ScriptGrantExamples.grantScriptsAllow(file));
        assertEquals(List.of("XINI5004", "deny", "HOST_GRANTS_DENY"), ScriptGrantExamples.grantScriptsDenied(file));
        assertEquals(List.of("64", "HOST_GRANTS_DENY"),
                ScriptGrantExamples.grantScriptsBelow(config, this.tempDir.resolve("other"), file));
    }

    @Test
    @DisplayName("a load with more keys than allowed fails with XINI0040, an endless script with XINI3011")
    void limits() {
        assertEquals(List.of("XINI0040"), ScriptGrantExamples.limitsKeysExceeded());
        assertEquals(List.of("XINI3011", "spin"), ScriptGrantExamples.limitsScriptSteps());
    }
}
