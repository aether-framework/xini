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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Runs the schema scenario against its faulty and its corrected sample file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SchemaScenarioTest {

    /**
     * Directory the sample files are copied into.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("one load reports all three mistakes in file order")
    void reportsAllErrors() {
        final Path root = ScenarioFiles.copy(this.tempDir, "schema", "app.xini");
        final List<String> result = SchemaScenario.schema(root.resolve("app.xini"));
        assertEquals(List.of("XINI5062 4:8", "XINI5063 5:1", "XINI5061 8:9"), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("the corrected file yields its port")
    void correctedFileYieldsPort() {
        final Path root = ScenarioFiles.copy(this.tempDir, "schema", "fixed/app.xini");
        final List<String> result = SchemaScenario.schema(root.resolve("fixed/app.xini"));
        assertEquals(List.of("8080", "9090"), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }

    @Test
    @DisplayName("a typed write sets the port and refuses a value the declared check rejects")
    void typedWriteIsChecked() {
        final Path root = ScenarioFiles.copy(this.tempDir, "schema", "fixed/app.xini");
        final XiniConfig config = Xini.loader()
                .schema(SchemaScenario.SCHEMA)
                .load(root.resolve("fixed/app.xini"));
        config.set(SchemaScenario.PORT, 9090);
        assertEquals(9090, config.get(SchemaScenario.PORT));
        final XiniTypeException refused = assertThrows(XiniTypeException.class,
                () -> config.set(SchemaScenario.PORT, 70_000));
        assertEquals("XINI5062", refused.code());
        assertEquals(9090, config.get(SchemaScenario.PORT));
    }
}
