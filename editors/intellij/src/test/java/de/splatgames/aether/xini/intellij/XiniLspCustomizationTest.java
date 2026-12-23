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

import com.intellij.platform.lsp.api.customization.LspSelectionRangeDisabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Verifies that the customization hands the platform the XINI semantic-token support and turns selection ranges off.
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
}
