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

package de.splatgames.aether.xini.examples.model.type;

import de.splatgames.aether.xini.model.type.XiniType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the compiled type documentation examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeExamplesTest {

    @Test
    @DisplayName("type basics return the documented names")
    void typeBasics() {
        assertEquals(List.of(true, "List<int>", "int?", "Map<string, List<long>>"), TypeExamples.typeBasics());
    }

    @Test
    @DisplayName("quantity type example observes factor base type and shape equality")
    void quantityType() {
        assertEquals(List.of(BigInteger.valueOf(20), XiniType.LONG, true), TypeExamples.quantityType());
    }

    @Test
    @DisplayName("type annotation example retains the documented spelling")
    void typeAnnotation() {
        assertEquals("Map<string, app.base::Ticks?>", TypeExamples.typeAnnotation());
    }

    @Test
    @DisplayName("type diagnostic example finds its bundled explanation")
    void explainTypeCode() {
        assertTrue(TypeExamples.explainTypeCode());
    }
}
