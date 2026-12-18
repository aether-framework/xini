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

package de.splatgames.aether.xini.examples.script.check;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Executes every type checker documentation region.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CheckExamplesTest {
    @Test
    @DisplayName("the checked item function has the type of its result")
    void checksTheItemFunction() {
        assertEquals("int", CheckExamples.checkItemFunction());
    }

    @Test
    @DisplayName("a declared clock gives a call of it its type")
    void checksWithExterns() {
        assertEquals("offsetdatetime", CheckExamples.checkWithExterns());
    }

    @Test
    @DisplayName("the closure captures the parameter of the function around it")
    void listsTheCaptures() {
        assertEquals(List.of("factor"), CheckExamples.listCaptures());
    }
}
