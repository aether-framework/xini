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

package de.splatgames.aether.xini.examples.store;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Verifies the edit-planner examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EditPlannerExamplesTest {

    @Test
    @DisplayName("the planner example produces the expected literal")
    void plansSet() {
        assertEquals("PLANNED 9090", EditPlannerExamples.planSet());
    }

    @Test
    @DisplayName("the write-policy example produces a policy callback")
    void createsWritePolicy() {
        assertNotNull(EditPlannerExamples.writePolicy());
    }
}
