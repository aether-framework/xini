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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Runs the hello scenario against its sample file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HelloScenarioTest {

    /**
     * Directory the sample file is copied into.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("the scenario greets the name of the INI file")
    void greets() {
        final Path root = ScenarioFiles.copy(this.tempDir, "hello", "app.ini");
        final List<Object> result = HelloScenario.hello(root.resolve("app.ini"));
        assertEquals(List.of("Hello, Demo"), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("the sample file has no #xini line and still loads as INI")
    void loadsWithoutHeader() throws IOException {
        final Path root = ScenarioFiles.copy(this.tempDir, "hello", "app.ini");
        final String text = Files.readString(root.resolve("app.ini"), StandardCharsets.UTF_8);
        assertFalse(text.contains("#xini"));
        final XiniConfig config = Xini.load(root.resolve("app.ini"));
        assertEquals(List.of("name"), config.section("general").ownKeys());
    }
}
