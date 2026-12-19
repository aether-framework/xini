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
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.structure.DocumentLink;
import de.splatgames.aether.nodes.ide.structure.DocumentLinkProvider;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Links the path of every include the model entered or shared to the file it names.
 *
 * <p>Missing, denied, cyclic and otherwise failed includes have no link, and neither has an include in an inactive
 * header branch, because the model records no edge for it. A link carries no tooltip. A text of
 * the standard library has none.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class XiniLinks implements DocumentLinkProvider {

    /**
     * The shared stateless instance.
     */
    @NotNull
    public static final XiniLinks INSTANCE = new XiniLinks();

    /**
     * Prevents construction outside the shared instance.
     */
    private XiniLinks() {
    }

    /**
     * Returns the include links of the context's document.
     *
     * @param context active feature context
     * @return the links in offset order
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<DocumentLink> links(@NotNull final FeatureContext context) {
        Objects.requireNonNull(context, "context");
        if (LibraryDocuments.isLibraryDocument(context)) {
            return List.of();
        }
        try (NavigationLoad load = NavigationLoad.open(context)) {
            if (load == null) {
                return List.of();
            }
            final List<DocumentLink> links = new ArrayList<>();
            for (final Site site : load.index(load.document()).all()) {
                if (!(site instanceof final Site.IncludePath include)) {
                    continue;
                }
                final IncludeEdgeInfo edge = include.edge();
                final ResourceId target = edge.target();
                if (target == null || !edge.isLoaded() || target.equals(load.document())) {
                    continue;
                }
                final TextRange range = load.ownRange(site);
                final VfsPath path = path(target);
                if (range != null && path != null) {
                    links.add(new DocumentLink(range, path, null, null));
                }
            }
            return List.copyOf(links);
        }
    }

    /**
     * Returns the host path of a canonical resource.
     *
     * @param target the canonical target of an include
     * @return the path, or {@code null} when the host cannot name it
     */
    @Nullable
    private static VfsPath path(@NotNull final ResourceId target) {
        try {
            return VfsPath.of(target.canonical());
        } catch (final IllegalArgumentException exception) {
            return null;
        }
    }
}
