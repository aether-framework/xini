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

package de.splatgames.aether.xini.examples.isolation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Executes the isolation documentation examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IsolationExamplesTest {

    /**
     * Verifies the settings example.
     */
    @Test
    void configuresTwoWorkers() {
        assertEquals("2 workers, 30 s", IsolationExamples.isolationSettings());
    }

    /**
     * Evaluates a computed key in a worker process.
     */
    @Test
    void evaluatesInAWorker() {
        assertEquals(8081, IsolationExamples.xiniIsolation());
    }

    /**
     * Evaluates a host function that the worker task grants.
     */
    @Test
    void callsTheHostFunctionOfTheTask() {
        assertEquals(1190L, IsolationExamples.isolationTask());
    }

    /**
     * Ends a script that runs past the wall time of its worker.
     */
    @Test
    void wallTimeEndsTheWorker() {
        assertEquals("XINI6005", IsolationExamples.isolationWallTime());
    }

    /**
     * Verifies the wire-value example.
     */
    @Test
    void roundTripsWireValue() {
        assertTrue(IsolationExamples.wireValue());
    }
}
