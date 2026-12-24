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

package de.splatgames.aether.xini.intellij;

import com.intellij.platform.lsp.api.customization.LspDocumentHighlightsSupport;
import com.intellij.platform.lsp.api.customization.LspDocumentSymbolDisabled;
import com.intellij.platform.lsp.api.customization.LspFoldingRangeDisabled;
import com.intellij.platform.lsp.api.customization.LspSelectionRangeDisabled;
import de.splatgames.aether.xini.intellij.lang.PlatformProject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that the customization hands the platform the XINI semantic-token support and turns off what the tree
 * answers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniLspCustomizationTest {

    @Test
    @DisplayName("returns one XINI semantic-token support on every call")
    void returnsSupport() {
        final XiniLspCustomization customization = new XiniLspCustomization();

        assertInstanceOf(XiniSemanticTokensSupport.class, customization.getSemanticTokensCustomizer());
        assertSame(customization.getSemanticTokensCustomizer(), customization.getSemanticTokensCustomizer());
    }

    @Test
    @DisplayName("turns the selection ranges of the server off, which the tree replaces")
    void selectionRanges() {
        assertSame(LspSelectionRangeDisabled.INSTANCE, new XiniLspCustomization().getSelectionRangeCustomizer());
    }

    @Test
    @DisplayName("turns the outline and the folds of the server off, which the tree replaces")
    void structure() {
        final XiniLspCustomization customization = new XiniLspCustomization();

        assertSame(LspDocumentSymbolDisabled.INSTANCE, customization.getDocumentSymbolCustomizer());
        assertSame(LspFoldingRangeDisabled.INSTANCE, customization.getFoldingRangeCustomizer());
    }

    @Test
    @DisplayName("asks the server for the uses of the name at the caret in XINI files")
    void highlights() {
        final XiniLspCustomization customization = new XiniLspCustomization();
        final LspDocumentHighlightsSupport support =
                assertInstanceOf(LspDocumentHighlightsSupport.class, customization.getDocumentHighlightsCustomizer());

        try (PlatformProject platform = new PlatformProject()) {
            assertTrue(support.shouldAskServerForDocumentHighlights(platform.file("a.xini", "a = 1\n")));
        }
    }
}
