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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.SymbolProvider;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.analysis.InactiveRegions;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.lsp.internal.XiniOutline;
import de.splatgames.aether.xini.model.load.XiniDocument;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The document outline with the symbols of inactive branches marked.
 *
 * <p>The outline itself is built from syntax by {@link XiniOutline}. This provider adds what only the model knows: the
 * ranges of the branches that are not taken, computed by {@link InactiveRegions}, the same computation that greys them
 * in the editor. Every symbol that starts inside such a range is marked deprecated, which clients present as struck
 * through. A document the model cannot load yields the plain outline.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class XiniInactiveOutline implements SymbolProvider {

    /**
     * The shared stateless instance.
     */
    @NotNull
    public static final XiniInactiveOutline INSTANCE = new XiniInactiveOutline();

    /**
     * Prevents construction outside the shared instance.
     */
    private XiniInactiveOutline() {
    }

    /**
     * Builds the outline of the context's document with inactive symbols marked.
     *
     * @param context active feature context
     * @return immutable top-level document symbols
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public List<DocumentSymbol> symbols(@NotNull final FeatureContext context) {
        if (LibraryDocuments.isLibraryDocument(Objects.requireNonNull(context, "context"))) {
            return XiniOutline.INSTANCE.symbols(context, List.of());
        }
        final XiniEditorLoad load = XiniEditorLoad.open(context);
        final List<TextRange> inactive = new ArrayList<>();
        if (load.isLoaded()) {
            final XiniDocument root = load.graph().root();
            if (root != null) {
                for (final TextRange range : InactiveRegions.of(load)) {
                    final Span host = load.hostSpan(new Span(root.unit().id(), range.start(), range.end()));
                    if (host != null) {
                        inactive.add(TextRange.of(host.start(), host.end()));
                    }
                }
            }
        }
        return XiniOutline.INSTANCE.symbols(context, List.copyOf(inactive));
    }
}
