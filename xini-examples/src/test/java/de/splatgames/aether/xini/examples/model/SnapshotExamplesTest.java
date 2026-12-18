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

package de.splatgames.aether.xini.examples.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the model snapshot examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SnapshotExamplesTest {
    @Test
    @DisplayName("the symbol examples define host symbols and select one active branch")
    void conditionalSymbols() {
        assertEquals("\"prod\":true", SnapshotExamples.hostSymbols());
        assertEquals("1:true", SnapshotExamples.activeItems());
    }

    @Test
    @DisplayName("the symbol-reference example resolves data and exposes its name")
    void symbolReference() {
        assertEquals("PORT Int[int 8080]", SnapshotExamples.symbolReference());
    }

    @Test
    @DisplayName("the snapshot example loads and resolves a value")
    void loadSnapshot() {
        assertEquals("8080", SnapshotExamples.loadSnapshot());
    }

    @Test
    @DisplayName("the declared-type example resolves the canonical type")
    void declaredType() {
        assertEquals("u16", SnapshotExamples.declaredType());
    }

    @Test
    @DisplayName("the section example exposes implicit hierarchy")
    void snapshotSections() {
        assertEquals("true [server.http]", SnapshotExamples.snapshotSections());
    }

    @Test
    @DisplayName("the INI separator example resolves a split section path")
    void iniSectionSeparator() {
        assertEquals(true, SnapshotExamples.iniSectionSeparator());
    }

    @Test
    @DisplayName("the diagnostics example returns a stable model diagnostic")
    void modelDiagnostics() {
        assertEquals(java.util.List.of("XINI1202 3:1"), SnapshotExamples.modelDiagnostics());
    }

    @Test
    @DisplayName("the standalone parse and finite-limit examples execute")
    void parseAndLimits() {
        assertEquals("FILE", SnapshotExamples.parseDocument());
        assertEquals(1_000, SnapshotExamples.loadLimits());
    }

    @Test
    @DisplayName("the document-names example maps a later spelling to the first one")
    void documentNames() {
        assertEquals("Server.Port", SnapshotExamples.modelDocumentNames());
    }
}
