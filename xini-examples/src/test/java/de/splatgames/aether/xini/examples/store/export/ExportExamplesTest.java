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

package de.splatgames.aether.xini.examples.store.export;

import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the export examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExportExamplesTest {

    private static final String SOURCE = "#xini 1\nsecret token = \"s3cret-value\"\n[server]\nport: int = 8080\n";

    @Test
    @DisplayName("the JSON example masks the secret and nests the section")
    void exportsJson() {
        final XiniResolvedSnapshot snapshot = ExportExamples.load(SOURCE);
        assertEquals("{\"token\":\"***\",\"server\":{\"port\":8080}}\n", ExportExamples.exportJson(snapshot));
    }

    @Test
    @DisplayName("the flattened example masks the secret and names the origins")
    void exportsFlat() {
        final XiniResolvedSnapshot snapshot = ExportExamples.load(SOURCE);
        assertEquals("#xini 1\n\nsecret token = <redacted> # mem:/app.xini:2\n\n[server]\n"
                + "port: int = 8080 # mem:/app.xini:4\n", ExportExamples.exportFlat(snapshot));
    }

    @Test
    @DisplayName("the reveal example writes the secret value")
    void revealsSecrets() {
        final XiniResolvedSnapshot snapshot = ExportExamples.load(SOURCE);
        assertEquals("{\n  \"token\": \"s3cret-value\",\n  \"server\": {\n    \"port\": 8080\n  }\n}\n",
                ExportExamples.revealSecrets(snapshot));
    }

    @Test
    @DisplayName("the explanation example finds the explanation of the limit code")
    void explainsExportCode() {
        assertTrue(ExportExamples.explainExportCode());
    }
}
