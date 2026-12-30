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

import com.intellij.platform.lsp.api.customization.LspCodeActionsCustomizer;
import com.intellij.platform.lsp.api.customization.LspCustomization;
import com.intellij.platform.lsp.api.customization.LspDiagnosticsCustomizer;
import com.intellij.platform.lsp.api.customization.LspDocumentHighlightsCustomizer;
import com.intellij.platform.lsp.api.customization.LspDocumentLinkCustomizer;
import com.intellij.platform.lsp.api.customization.LspDocumentLinkDisabled;
import com.intellij.platform.lsp.api.customization.LspDocumentSymbolCustomizer;
import com.intellij.platform.lsp.api.customization.LspDocumentSymbolDisabled;
import com.intellij.platform.lsp.api.customization.LspFoldingRangeCustomizer;
import com.intellij.platform.lsp.api.customization.LspFoldingRangeDisabled;
import com.intellij.platform.lsp.api.customization.LspHoverCustomizer;
import com.intellij.platform.lsp.api.customization.LspHoverDisabled;
import com.intellij.platform.lsp.api.customization.LspRenameCustomizer;
import com.intellij.platform.lsp.api.customization.LspSelectionRangeCustomizer;
import com.intellij.platform.lsp.api.customization.LspSelectionRangeDisabled;
import com.intellij.platform.lsp.api.customization.LspSemanticTokensCustomizer;
import de.splatgames.aether.xini.intellij.overrides.XiniOverridesServer;
import org.jetbrains.annotations.NotNull;

/**
 * Customizes the XINI language client: semantic tokens use {@code XiniSemanticTokensSupport}, highlights of the
 * name at the caret use {@code XiniDocumentHighlightsSupport}, problems get the look that Java gives them, and quick
 * fixes wait for a server that has yet to learn that the IDE counts another version of the file. The selection ranges,
 * the outline and the folds of the server are off, because {@code XiniSelectionHandler},
 * {@code XiniStructureViewFactory} and {@code XiniFolding} find them in the tree. The links of the server are off too,
 * because <em>Go to definition</em> opens the same files and the platform can lose colours when links are drawn as well.
 *
 * <p>Hovers are off as well, because {@code XiniDocumentation} asks for the same documentation in its parts. Every
 * other customizer - navigation and the rest - stays the platform default. Formatting does
 * too, but the platform never gets to it: {@code XiniFormattingService} stands in front. The
 * customization members take and return plain strings and platform types, so the plugin needs no LSP4J type.
 *
 * <p>IDEA 2026.3 added two features that the plugin, built against 2026.2, cannot override and leaves at the
 * platform default on purpose: <em>Go to implementation</em> is on, but the platform asks only a server that announces
 * implementations, and the XINI server announces none; the inheritance markers of the server are off, which is right,
 * because {@code XiniOverridesMarkers} already draws the markers of overriding and overridden keys.
 *
 * <p>The support instances are created with the customization and returned on every call. They are thread-safe, and
 * only the one for quick fixes holds a state: the questions to the server that have no answer yet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniClientDescriptor
 * @see XiniSemanticTokensSupport
 * @see XiniDocumentHighlightsSupport
 */
final class XiniLspCustomization extends LspCustomization {

    /**
     * Semantic-token support that adds and colours the {@code unit} token type.
     */
    @NotNull
    private final XiniSemanticTokensSupport semanticTokens = new XiniSemanticTokensSupport();

    /**
     * Support that asks the server where the name at the caret is used.
     *
     * @since 0.2.0
     */
    @NotNull
    private final XiniDocumentHighlightsSupport highlights = new XiniDocumentHighlightsSupport();

    /**
     * Support that lets the server rename the name at the caret.
     *
     * @since 0.2.0
     */
    @NotNull
    private final XiniRenameSupport rename = new XiniRenameSupport();

    /**
     * Support that gives the problems of the server their look.
     *
     * @since 0.2.0
     */
    @NotNull
    private final XiniOverridesServer.Problems problems = new XiniOverridesServer.Problems();

    /**
     * Support for quick fixes and intentions that waits for an answer they depend on.
     *
     * @since 0.2.0
     */
    @NotNull
    private final XiniOverridesServer.Fixes fixes = new XiniOverridesServer.Fixes();

    /**
     * Creates the customization of the XINI client.
     */
    XiniLspCustomization() {
    }

    /**
     * Returns the semantic-token support of the XINI client.
     *
     * @return the same {@code XiniSemanticTokensSupport} on every call
     */
    @Override
    @NotNull
    public LspSemanticTokensCustomizer getSemanticTokensCustomizer() {
        return this.semanticTokens;
    }

    /**
     * Turns the selection ranges of the server off.
     *
     * <p>The server knows no parts of a script, and the platform waits only a tenth of a second for its answer.
     *
     * @return the platform's mark for a feature that is off
     * @since 0.2.0
     */
    @Override
    @NotNull
    public LspSelectionRangeCustomizer getSelectionRangeCustomizer() {
        return LspSelectionRangeDisabled.INSTANCE;
    }

    /**
     * Returns the support for the highlights of the name at the caret.
     *
     * @return the same {@code XiniDocumentHighlightsSupport} on every call
     * @since 0.2.0
     */
    @Override
    @NotNull
    public LspDocumentHighlightsCustomizer getDocumentHighlightsCustomizer() {
        return this.highlights;
    }

    /**
     * Returns the support for a rename.
     *
     * @return the same {@code XiniRenameSupport} on every call
     * @since 0.2.0
     */
    @Override
    @NotNull
    public LspRenameCustomizer getRenameCustomizer() {
        return this.rename;
    }

    /**
     * Returns the support for the problems that the server reports.
     *
     * @return the same support on every call
     * @since 0.2.0
     */
    @Override
    @NotNull
    public LspDiagnosticsCustomizer getDiagnosticsCustomizer() {
        return this.problems;
    }

    /**
     * Returns the support for quick fixes and intentions.
     *
     * @return the same support on every call
     * @since 0.2.0
     */
    @Override
    @NotNull
    public LspCodeActionsCustomizer getCodeActionsCustomizer() {
        return this.fixes;
    }

    /**
     * Turns the hovers of the server off, because the same documentation would appear twice.
     *
     * @return the platform's mark for a feature that is off
     * @since 0.2.0
     */
    @Override
    @NotNull
    public LspHoverCustomizer getHoverCustomizer() {
        return LspHoverDisabled.INSTANCE;
    }

    /**
     * Turns the links of the server off.
     *
     * <p>The only links are the paths of {@code #include}, which <em>Go to definition</em> opens as well. The platform
     * draws colours and links together, once after each of the two answers, and does not keep the order: a drawing that
     * was prepared before the colours arrived can replace the one that has them.
     *
     * @return the platform's mark for a feature that is off
     * @since 0.2.0
     */
    @Override
    @NotNull
    public LspDocumentLinkCustomizer getDocumentLinkCustomizer() {
        return LspDocumentLinkDisabled.INSTANCE;
    }

    /**
     * Turns the outline of the server off.
     *
     * <p>The server lists nothing in a script, and the tree is there before the server has started.
     *
     * @return the platform's mark for a feature that is off
     * @since 0.2.0
     */
    @Override
    @NotNull
    public LspDocumentSymbolCustomizer getDocumentSymbolCustomizer() {
        return LspDocumentSymbolDisabled.INSTANCE;
    }

    /**
     * Turns the folds of the server off, because the same part would fold twice.
     *
     * @return the platform's mark for a feature that is off
     * @since 0.2.0
     */
    @Override
    @NotNull
    public LspFoldingRangeCustomizer getFoldingRangeCustomizer() {
        return LspFoldingRangeDisabled.INSTANCE;
    }
}
