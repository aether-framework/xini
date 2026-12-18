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

import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Executes the compiled audit documentation region.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AuditExamplesTest {

    @Test
    @DisplayName("the audit example lists the host function, the analysed site and the secret key of a file")
    void auditsUntrustedFile() {
        final XiniSource source = XiniSource.text("plugin.xini", """
                #xini 1
                #scripts allow
                script {
                  extern fn lookup(name: string) -> string;
                }
                secret token = "t"
                region = ${ host::lookup("eu") }
                """);

        assertEquals(List.of("host function lookup at line 4", "COMPUTED at line 7, analysed true", "secret token"),
                AuditExamples.auditUntrustedFile(source));
    }

    @Test
    @DisplayName("the audit example reports a missing include as incomplete")
    void reportsIncompleteAudit() {
        final XiniSource source = XiniSource.memory(XiniMemoryFiles.of(Map.of("app.xini",
                "#xini 1\n#include 'missing.xini'\n")), "app.xini");

        assertEquals(List.of("incomplete"), AuditExamples.auditUntrustedFile(source));
    }
}
