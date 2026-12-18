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

package de.splatgames.aether.xini.examples.syntax;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the parser examples as executable documentation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ParserExamplesTest {

    @Test
    @DisplayName("parser examples produce their documented results")
    void producesDocumentedResults() {
        assertEquals("FILE false", ParserExamples.parseIni());
        assertEquals("continue", ParserExamples.parseStatus());
        assertEquals("server.port=8080", ParserExamples.readEntries());
        assertEquals("XINI MARKER", ParserExamples.detectLevel());
    }

    @Test
    @DisplayName("continued value example produces its documented result")
    void readContinuedValue() {
        assertEquals("packages=|a|b 2", ParserExamples.readContinuedValue());
    }

    @Test
    @DisplayName("XINI parsing example produces its documented result")
    void parseXini() {
        assertEquals("FILE false", ParserExamples.parseXini());
    }

    @Test
    @DisplayName("header example produces its documented result")
    void readHeader() {
        assertEquals("'base.xini' 'local.ini'", ParserExamples.readHeader());
    }

    @Test
    @DisplayName("conditional group example produces its documented result")
    void readConditionalGroup() {
        assertEquals("IF:workers ELSE:workers", ParserExamples.readConditionalGroup());
    }

    @Test
    @DisplayName("script form example produces its documented result")
    void scriptForms() {
        assertEquals("1 + 2 area", ParserExamples.scriptForms());
    }

    @Test
    @DisplayName("typed entry example produces its documented result")
    void readTypedEntry() {
        assertEquals("secret db.port: int", ParserExamples.readTypedEntry());
    }

    @Test
    @DisplayName("unit declaration example produces its documented result")
    void readUnitDeclaration() {
        assertEquals("Ticks true sec=20t", ParserExamples.readUnitDeclaration());
    }
}
