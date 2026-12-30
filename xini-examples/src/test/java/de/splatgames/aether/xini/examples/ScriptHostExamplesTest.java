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

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Compiles and executes every documentation region of calls into a configuration file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptHostExamplesTest {

    @Test
    void hostCallsAFunctionThatCallsTheHost() {
        assertEquals(List.of(350L, true, "XINI5006"), ScriptHostExamples.scriptHostCall());
    }

    @Test
    void writingFunctionChangesTheConfigurationWithinItsCheck() {
        assertEquals(List.of(8, 32, "XINI3022"), ScriptHostExamples.scriptHostWrite());
    }

    @Test
    void writingFunctionJoinsTheEdit() {
        assertEquals(List.of(8, 90), ScriptHostExamples.scriptHostEdit());
    }

    @Test
    void changedSignatureNeedsARenewedHandle() {
        assertEquals(List.of("XINI5013", 150L), ScriptHostExamples.scriptHostRenew());
    }

    @Test
    void functionOfTheFileIsCalledFromJava() {
        assertEquals(List.of(300L, "XINI5006"), ScriptHostExamples.functionCall());
    }

    @Test
    void writingFunctionJoinsTheEditInShortLines() {
        assertEquals(List.of(8, 90), ScriptHostExamples.functionInEdit());
    }
}
