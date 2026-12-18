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

import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * Executes every script-query documentation region.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScriptQueryExamplesTest {
    @Test
    @DisplayName("scope lookup resolves the imported type")
    void resolvesImportedType() {
        final Resolution.Found<?> found = assertInstanceOf(Resolution.Found.class,
                ScriptQueryExamples.scriptScopesLookup());
        final XiniSymbol.Import binding = assertInstanceOf(XiniSymbol.Import.class, found.symbol());

        assertEquals("Env", binding.name().text());
    }
}
