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

package de.splatgames.aether.xini.examples.format;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Keeps formatter example regions executable and their output literal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FormatExamplesTest {

    @Test
    @DisplayName("basic formatting example has literal canonical output")
    void formatsXini() {
        assertEquals("#xini 1\nsecret read-only [db]\nport: int = 5432\n",
                FormatExamples.formatXini());
    }

    @Test
    @DisplayName("script formatting example has literal canonical output")
    void formatsScript() {
        assertEquals("""
                #xini 1
                #scripts allow
                [db]
                port: int = 5432
                check valid = self.port > 0 && self.port < 65536
                """, FormatExamples.formatScript());
    }

    @Test
    @DisplayName("options example indents the items of a conditional branch")
    void indentsBranches() {
        assertEquals("#xini 1\n#if DEBUG\n    level = \"debug\"\n#endif\n", FormatExamples.formatOptions());
    }
}
