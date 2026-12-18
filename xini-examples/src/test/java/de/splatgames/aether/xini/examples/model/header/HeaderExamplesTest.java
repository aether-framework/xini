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

package de.splatgames.aether.xini.examples.model.header;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Executes every compiled header and script-mode documentation region.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HeaderExamplesTest {

    @Test
    @DisplayName("stricter mode example returns text")
    void stricterMode() {
        assertEquals("text", HeaderExamples.stricterMode());
    }

    @Test
    @DisplayName("effective mode example explains a host reduction")
    void effectiveMode() {
        assertEquals("text HOST_GRANTS_TEXT", HeaderExamples.effectiveMode());
    }

    @Test
    @DisplayName("script ceiling example distinguishes trusted and fallback resources")
    void scriptCeiling() {
        assertEquals("allow deny", HeaderExamples.scriptCeiling());
    }

    @Test
    @DisplayName("script mode query example returns the effective host ceiling")
    void fileScriptMode() {
        assertEquals("text", HeaderExamples.fileScriptMode());
    }

    @Test
    @DisplayName("module name example retains exact valid text")
    void moduleName() {
        assertEquals("INVALID_CHARACTER app.base", HeaderExamples.moduleName());
    }

    @Test
    @DisplayName("module table example resolves names and preserves unnamed files")
    void moduleTable() {
        assertEquals("mem:/app.xini 1", HeaderExamples.moduleTable());
    }

    @Test
    @DisplayName("module ceiling example lowers only the named answer")
    void scriptCeilingModule() {
        assertEquals("text allow", HeaderExamples.scriptCeilingModule());
    }

    @Test
    @DisplayName("module diagnostic explanation is packaged")
    void explainModuleCode() {
        assertTrue(HeaderExamples.explainModuleCode());
    }
}
