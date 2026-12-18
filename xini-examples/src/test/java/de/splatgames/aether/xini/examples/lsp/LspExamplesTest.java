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

package de.splatgames.aether.xini.examples.lsp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Compiles and verifies every language-server documentation snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LspExamplesTest {

    /**
     * Verifies the language-feature snippet returns both supported extensions.
     */
    @Test
    @DisplayName("language feature snippet returns INI and XINI extensions")
    void languageFeatureSnippetReturnsIniAndXiniExtensions() {
        assertEquals(Set.of("ini", "xini"), LspExamples.xiniLanguageFeatures());
    }

    /**
     * Verifies the server-builder snippet retains the XINI registration.
     */
    @Test
    @DisplayName("server builder snippet retains the XINI language identifier")
    void serverBuilderSnippetRetainsTheXiniLanguageIdentifier() {
        assertEquals("xini", LspExamples.xiniServerBuilder());
    }
}
