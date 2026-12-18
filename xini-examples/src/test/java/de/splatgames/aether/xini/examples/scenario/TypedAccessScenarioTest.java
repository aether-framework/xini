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

import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Runs the typed access scenario against its sample file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypedAccessScenarioTest {

    /**
     * Directory the sample file is copied into.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("the scenario reads eight typed values, one of them absent")
    void readsTypedValues() {
        final Path root = ScenarioFiles.copy(this.tempDir, "typed", "server.xini");
        final List<Object> result = TypedAccessScenario.typedAccess(root.resolve("server.xini"));
        assertEquals(Arrays.asList("0.0.0.0", 8080, 8080L, null, Duration.ofSeconds(30), 10_485_760L,
                TypedAccessScenario.Mode.FAST, List.of("ada", "grace")), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("a value of the wrong type throws with and without a fallback")
    void wrongTypeIgnoresFallback() {
        final Path root = ScenarioFiles.copy(this.tempDir, "typed", "server.xini");
        final XiniConfig config = Xini.load(root.resolve("server.xini"));
        final XiniTypeException plain = assertThrows(XiniTypeException.class, () -> config.getInt("server.host"));
        assertEquals("XINI5001", plain.code());
        final XiniTypeException fallback =
                assertThrows(XiniTypeException.class, () -> config.getInt("server.host", 1));
        assertEquals("XINI5001", fallback.code());
    }
}
