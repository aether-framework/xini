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

package de.splatgames.aether.xini.examples.script;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Executes every documentation region of the audit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AuditExamplesTest {
    @Test
    @DisplayName("the audit lists each file with its mode and the hash of its bytes, then the secret paths")
    void listsFilesAndSecrets() {
        assertEquals(List.of(
                "mem:/base.xini deny sha256:3d84821af0b0d15a0750a37ee6d3ae1bd51edcf80f16fca8d599be8661bbdb55",
                "mem:/app.xini deny sha256:2e2ce237a4e20683775d9532c0e7b2433bba2786f5b7423650959c7b401deaeb",
                "secrets [db.password]"), AuditExamples.auditReportFiles());
    }
}
