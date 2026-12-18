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
package de.splatgames.aether.xini.examples.script.type;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Executes every script type documentation region.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptTypeExamplesTest {

    @Test
    @DisplayName("checker type examples return their documented values")
    void checkerTypes() {
        assertEquals(List.of(true, "List<int>", "int?", "fn(int) -> string"),
                ScriptTypeExamples.checkTypeBasics());
        assertEquals(List.of("List.first", "List.first() -> T?", "string?"),
                ScriptTypeExamples.builtinSignatureLookup());
        assertEquals(List.of("Map<string, List<int>>", true), ScriptTypeExamples.unifyBuiltInGenerics());
        assertEquals(List.of("a tuple", "an optional inside a list"), ScriptTypeExamples.typeRulesBoundary());
    }

    @Test
    @DisplayName("host signature examples return their documented values")
    void hostSignatures() {
        assertEquals(List.of("long", "()", "Result<long, string>", "Result<(), string>"),
                ScriptTypeExamples.functionResultTypes());
        assertEquals(List.of("jitter_ms(long) -> long", "log_line(string)", "jitter_ms"),
                ScriptTypeExamples.hostSignatureBasics());
        assertTrue(ScriptTypeExamples.explainScriptCode());
    }
}
