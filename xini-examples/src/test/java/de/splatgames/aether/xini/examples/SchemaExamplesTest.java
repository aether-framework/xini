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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Executes every compiled schema example.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SchemaExamplesTest {

    @Test
    @DisplayName("Declaration example retains all three key declarations in order.")
    void declaresTheSchema() {
        assertEquals(List.of("server.port", "server.host", "log.level"),
                SchemaExamples.declareSchema().keys().stream().map(key -> key.path().toString()).toList());
        assertEquals(List.of(), SchemaExamples.declareSchema().openPrefixes());
    }

    @Test
    @DisplayName("Loader example returns its validated typed value.")
    void loadsWithTheSchema() {
        assertEquals(8080, SchemaExamples.loadWithSchema());
    }

    @Test
    @DisplayName("Explicit validation example exposes the warning code.")
    void validatesAnExistingConfig() {
        assertEquals(List.of("XINI5063"), SchemaExamples.validateExistingConfig());
    }

    @Test
    @DisplayName("Scope example reports only the unknown key inside its scope.")
    void validatesTheScopeExample() {
        assertEquals(List.of("XINI5063"), SchemaExamples.validateScope());
    }

    @Test
    @DisplayName("Template example emits its exact deterministic document.")
    void generatesTheTemplate() {
        assertEquals("""
                #xini 1

                [server]
                ; required
                ; host: string =

                ; must be between 1 and 65535
                port: int = 8080
                """, SchemaExamples.generateTemplate());
    }
}
