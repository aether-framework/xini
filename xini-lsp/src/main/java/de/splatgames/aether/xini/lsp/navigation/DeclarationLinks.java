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
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.lsp.internal.DocLinks;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Writes the addresses of the declarations that a documentation refers to.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class DeclarationLinks {

    /**
     * Prevents construction of the static helper.
     */
    private DeclarationLinks() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds what the documentation of a shipped library text refers to.
     *
     * @param context context of the request
     * @param source address of the text whose documentation is shown
     * @return the links
     */
    @NotNull
    static DocLinks shipped(@NotNull final FeatureContext context, @NotNull final ResourceId source) {
        return library(context, new ShippedLibrary(source, ""), source);
    }

    /**
     * Finds what the documentation of a library text refers to.
     *
     * @param context context of the request
     * @param library where the names are declared
     * @param source address of the text whose documentation is shown
     * @return the links
     */
    @NotNull
    static DocLinks library(@NotNull final FeatureContext context, @NotNull final LibraryNames library,
                            @NotNull final ResourceId source) {
        return name -> {
            final LibraryNames.Reference found = library.reference(name,
                    LibraryDocuments.moduleOf(source), library.function(source, name.replaceFirst("[<(].*", "")));
            final NavigationTarget target = found == null ? null : library.target(context, found.target());
            return target == null ? null : address(context, target.focus());
        };
    }

    /**
     * Writes the address of a place in a file.
     *
     * @param context context of the request
     * @param place the place, or {@code null}
     * @return the address, or {@code null} without a place or a text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    static String address(@NotNull final FeatureContext context, @Nullable final FileRange place) {
        if (place == null) {
            return null;
        }
        final VfsPath path = context.analysis().path(place.file());
        if (!(context.resolver().load(path.resource(), context.cancellation())
                instanceof final LoadResult.Loaded loaded)) {
            return null;
        }
        final SourceText text = loaded.text();
        final LineMap lines = text.lines();
        final int start = Math.min(place.range().start(), text.length());
        final int line = lines.lineOf(start);
        return DocLinks.place(DocumentUris.toUri(path), line,
                start - lines.lineStart(line));
    }
}
