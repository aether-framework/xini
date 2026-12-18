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

package de.splatgames.aether.xini.examples.model.path;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Executes every compiled path documentation region.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PathExamplesTest {

    @Test
    @DisplayName("path basics produce the documented canonical strings")
    void pathBasics() {
        assertEquals(List.of("server.http.port", "logging.\"file.name\"", "server.http", "server.http.tls"),
                PathExamples.pathBasics());
    }

    @Test
    @DisplayName("path string examples distinguish malformed and quoted forms")
    void pathStrings() {
        assertEquals(List.of(true, true), PathExamples.pathStrings());
    }

    @Test
    @DisplayName("segment source examples expose quoting bare status and confusable keys")
    void segmentSource() {
        assertEquals(List.of("\"file.name\"", true, "maxthreads"), PathExamples.segmentSource());
    }

    @Test
    @DisplayName("section key examples admit and contain the resolved path")
    void sectionKeys() {
        assertEquals(List.of(true, true, List.of()), PathExamples.sectionKeys());
    }

    @Test
    @DisplayName("path code explanation lookup finds the bundled resource")
    void explainPathCode() {
        assertTrue(PathExamples.explainPathCode());
    }
}
