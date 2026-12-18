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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Runs the binding scenario against its sample file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BindingScenarioTest {

    /**
     * Directory the sample file is copied into.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("the scenario binds the server record and maps the TLS record")
    void bindsAndMaps() {
        final Path root = ScenarioFiles.copy(this.tempDir, "binding", "server.xini");
        final List<Object> result = BindingScenario.binding(root.resolve("server.xini"));
        final BindingScenario.Tls tls = new BindingScenario.Tls(true, "certs/server.pem");
        assertEquals(List.of(new BindingScenario.Server("0.0.0.0", 8080, 100, tls, Optional.empty()), tls), result);
        ScenarioFiles.assertNoMachinePath(result, root);
    }
}
