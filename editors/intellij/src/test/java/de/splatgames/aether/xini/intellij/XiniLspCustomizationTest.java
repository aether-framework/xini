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

import com.intellij.openapi.util.BuildNumber;
import com.intellij.platform.lsp.api.customization.LspCustomization;
import com.intellij.platform.lsp.api.customization.LspDocumentHighlightsSupport;
import com.intellij.platform.lsp.api.customization.LspDocumentLinkDisabled;
import com.intellij.platform.lsp.api.customization.LspDocumentSymbolDisabled;
import com.intellij.platform.lsp.api.customization.LspFoldingRangeDisabled;
import com.intellij.platform.lsp.api.customization.LspHoverDisabled;
import com.intellij.platform.lsp.api.customization.LspSelectionRangeDisabled;
import de.splatgames.aether.xini.intellij.lang.PlatformProject;
import de.splatgames.aether.xini.intellij.overrides.XiniOverridesServer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    /**
     * The features that IDEA 2026.3 added, each with the class of the platform default the plugin keeps.
     *
     * <p><em>Go to implementation</em> is on, but the platform asks only a server that announces implementations,
     * and the XINI server announces none. The inheritance markers of the server are off, because
     * {@code XiniOverridesMarkers} draws the markers of overriding and overridden keys.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final Map<String, String> PLATFORM_DEFAULTS_SINCE_263 = Map.of(
            "getGoToImplementationCustomizer",
            "com.intellij.platform.lsp.api.customization.LspGoToImplementationSupport",
            "getInheritanceMarkersCustomizer",
            "com.intellij.platform.lsp.api.customization.LspInheritanceMarkersDisabled");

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

    @Test
    @DisplayName("returns one support for quick fixes on every call, and both kinds of fixes are on")
    void fixes() {
        final XiniLspCustomization customization = new XiniLspCustomization();
        final XiniOverridesServer.Fixes fixes =
                assertInstanceOf(XiniOverridesServer.Fixes.class, customization.getCodeActionsCustomizer());

        assertSame(fixes, customization.getCodeActionsCustomizer());
        assertTrue(fixes.getQuickFixesSupport());
        assertTrue(fixes.getIntentionActionsSupport());
    }

    @Test
    @DisplayName("turns the links of the server off, because colours get lost beside them")
    void links() {
        assertSame(LspDocumentLinkDisabled.INSTANCE, new XiniLspCustomization().getDocumentLinkCustomizer());
    }

    @Test
    @DisplayName("turns the hovers of the server off, because the documentation in its parts replaces them")
    void hovers() {
        assertSame(LspHoverDisabled.INSTANCE, new XiniLspCustomization().getHoverCustomizer());
    }

    @Test
    @DisplayName("knows every feature the platform can switch, so that a new one is decided and not just on")
    void features() {
        final List<String> getters = Arrays.stream(LspCustomization.class.getMethods()).map(Method::getName)
                .filter(name -> name.startsWith("get") && name.endsWith("Customizer")).distinct().sorted().toList();
        final List<String> known = new ArrayList<>(List.of(
                "getCallHierarchyCustomizer", "getCodeActionsCustomizer", "getCodeLensCustomizer",
                "getCommandsCustomizer", "getCompletionCustomizer", "getDiagnosticsCustomizer",
                "getDocumentColorCustomizer", "getDocumentHighlightsCustomizer", "getDocumentLinkCustomizer",
                "getDocumentSymbolCustomizer", "getFindReferencesCustomizer", "getFoldingRangeCustomizer",
                "getFormattingCustomizer", "getGoToDefinitionCustomizer", "getGoToTypeDefinitionCustomizer",
                "getHoverCustomizer", "getInlayHintCustomizer", "getOnTypeFormattingCustomizer",
                "getOptimizeImportsCustomizer", "getRenameCustomizer", "getSelectionRangeCustomizer",
                "getSemanticTokensCustomizer", "getSignatureHelpCustomizer", "getSymbolKindCustomizer",
                "getTypeHierarchyCustomizer", "getWorkspaceSymbolCustomizer"));
        // IDEA 2026.3 added two features. The plugin is built against 2026.2 and cannot override them, so they keep
        // the platform default, and the test below holds that default.
        if (platformBaseline() >= 263) {
            known.addAll(PLATFORM_DEFAULTS_SINCE_263.keySet());
        }

        assertEquals(known.stream().sorted().toList(), getters);
    }

    @Test
    @DisplayName("keeps the defaults of IDEA 2026.3: go to implementation on, inheritance markers of the server off")
    void featuresSince263() throws ReflectiveOperationException {
        final XiniLspCustomization customization = new XiniLspCustomization();
        for (final Method getter : LspCustomization.class.getMethods()) {
            final String expected = PLATFORM_DEFAULTS_SINCE_263.get(getter.getName());
            if (expected != null) {
                assertEquals(expected, getter.invoke(customization).getClass().getName(), getter.getName());
            }
        }
    }

    /**
     * Returns the baseline of the platform that runs the test, such as {@code 262} for IDEA 2026.2.
     *
     * @return the baseline version
     * @since 0.2.0
     */
    private static int platformBaseline() {
        return BuildNumber.currentVersion().getBaselineVersion();
    }
}
