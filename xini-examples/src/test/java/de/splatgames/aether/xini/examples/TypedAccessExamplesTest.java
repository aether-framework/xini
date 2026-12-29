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

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniTypeException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Compiles and executes every typed-access documentation region.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypedAccessExamplesTest {

    @Test
    void typedTriadReturnsPresentFallbackAndNullableValues() {
        assertEquals(List.of(8080, 50, Duration.ofSeconds(30)), TypedAccessExamples.facadeTypedTriad());
    }

    @Test
    void iniTypedAccessUsesLeniencyOnlyWhereRequested() {
        assertEquals(List.of(8080, true), TypedAccessExamples.facadeIniTypedAccess());
    }

    @Test
    void listAndMapKeepTheirValues() {
        assertEquals(List.of(List.of("a", "b"), Map.of("a", 1, "b", 2)),
                TypedAccessExamples.facadeListAndMap());
    }

    @Test
    void enumAccessReturnsBothConstants() {
        assertEquals(List.of("FAST", "READ_ONLY"), TypedAccessExamples.facadeEnum());
    }

    @Test
    void genericAccessReturnsNarrowAndTemporalValues() {
        assertEquals(List.of((short) 5, Instant.parse("2026-01-02T03:04:05Z")),
                TypedAccessExamples.facadeGenericGet());
    }

    @Test
    void lenientAccessReturnsDocumentedConversions() {
        assertEquals(List.of(7, 8080, true, Duration.ofSeconds(30)), TypedAccessExamples.facadeLenient());
    }

    @Test
    void entryAccessReturnsStableMetadata() {
        assertEquals(List.of("port", "int", "3"), TypedAccessExamples.facadeEntry());
    }

    @Test
    void typeErrorReturnsStableCodeAndTypes() {
        assertEquals("XINI5001: int from string", TypedAccessExamples.facadeTypeError());
    }

    @Test
    void worldEnumReadsStrictLenientAndFallbackConstants() {
        assertEquals(List.of(TypedAccessExamples.Difficulty.HARD, TypedAccessExamples.Difficulty.EASY,
                TypedAccessExamples.Difficulty.PEACEFUL), TypedAccessExamples.typedWorldEnum());
    }

    @Test
    void spawnListAndMapKeepFileOrder() {
        assertEquals(List.of(List.of("overworld", "nether"), List.of("zombie", "skeleton"),
                Map.of("zombie", 10, "skeleton", 5)), TypedAccessExamples.typedSpawnListAndMap());
    }

    @Test
    void strictEnumAndMismatchedElementFailWithTheirCodes() {
        final XiniConfig config = Xini.parse("#xini 1\n[arena]\ndifficulty = \"easy\"\n"
                + "[spawn]\nworlds = [\"overworld\", \"nether\"]\nweights = {zombie = 10, skeleton = 5}\n");
        assertEquals("XINI5007", assertThrows(XiniTypeException.class,
                () -> config.getEnum("arena.difficulty", TypedAccessExamples.Difficulty.class)).code());
        assertEquals("XINI5001", assertThrows(XiniTypeException.class,
                () -> config.getList("spawn.worlds", Integer.class)).code());
        assertEquals("XINI5001", assertThrows(XiniTypeException.class,
                () -> config.getMap("spawn.weights", Boolean.class)).code());
    }

    @Test
    void strictStringsRefusesADeclaredIntAndTheMatchingGetterReadsIt() {
        assertEquals(List.of("XINI5001", 8080), TypedAccessExamples.typedStrictStrings());
    }
}
