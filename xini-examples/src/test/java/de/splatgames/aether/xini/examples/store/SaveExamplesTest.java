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

import de.splatgames.aether.xini.store.SaveResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the save-pipeline examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SaveExamplesTest {

    @Test
    @DisplayName("the save-options example produces the selected policy")
    void createsSaveOptions() {
        assertEquals("OVERWRITE 8", SaveExamples.saveOptions());
    }

    @Test
    @DisplayName("the save-pipeline example writes the planned file")
    void savesPlannedFile() throws IOException {
        assertEquals(SaveResult.Status.WRITTEN, SaveExamples.savePipeline());
    }
}
