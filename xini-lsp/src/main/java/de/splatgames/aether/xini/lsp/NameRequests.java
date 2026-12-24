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

package de.splatgames.aether.xini.lsp;

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentPositionParams;
import de.splatgames.aether.nodes.lsp.protocol.rename.LspRenameParams;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Answers where a name is and which files its rename would change, in a form for the plugin of an editor.
 *
 * <p>The answers agree with those to {@code textDocument/references} and {@code textDocument/rename}, but hold plain
 * places and addresses only, so a plugin can ask without the types of its editor's protocol library. Nothing is
 * changed.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class NameRequests {

    /**
     * Protocol method that answers with the places of a name.
     */
    @NotNull
    static final String USES = "xini/uses";

    /**
     * Protocol method that answers with the files that a rename would change.
     */
    @NotNull
    static final String RENAME_FILES = "xini/renameFiles";

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private NameRequests() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the uses and the declaration of a name.
     *
     * @param params the place of the name
     * @param context the context of the request
     * @return the places, empty when no name is there, or {@code null} for a document that is unknown
     * @throws RuntimeException if not every file could be searched and no use was found
     */
    @Blocking
    @Nullable
    @Unmodifiable
    static List<LspLocation> uses(@NotNull final LspTextDocumentPositionParams params,
                                  @NotNull final LspRequestContext context) {
        final FilePosition caret = caret(params.textDocument(), params.position(), context);
        if (caret == null) {
            return null;
        }
        final Map<FileId, PositionConverter> converters = new HashMap<>();
        final List<LspLocation> places = new ArrayList<>();
        for (final FileRange place : context.analysis().references(caret, true, context.cancellation())) {
            final PositionConverter positions = converters.computeIfAbsent(place.file(), file ->
                    Objects.requireNonNull(context.positions(file), "a file that was read has a text"));
            places.add(new LspLocation(context.uriOf(place.file()), positions.toRange(place.range())));
        }
        return List.copyOf(places);
    }

    /**
     * Finds the files that a rename would change.
     *
     * @param params the place of the name and the new name
     * @param context the context of the request
     * @return the addresses of the files, or {@code null} for a document that is unknown and for a rename that is
     *         refused
     */
    @Blocking
    @Nullable
    @Unmodifiable
    static List<String> renameFiles(@NotNull final LspRenameParams params, @NotNull final LspRequestContext context) {
        final FilePosition caret = caret(params.textDocument(), params.position(), context);
        if (caret == null || !(context.analysis().rename(caret, params.newName(), context.cancellation())
                instanceof final RenameResult.Edits edits)) {
            return null;
        }
        return edits.edit().files().stream().map(context::uriOf).toList();
    }

    /**
     * Returns a place of a request as a place of the analysis.
     *
     * @param document the document
     * @param position the position in it
     * @param context the context of the request
     * @return the place, or {@code null} for a document that is unknown
     */
    @Nullable
    private static FilePosition caret(@NotNull final LspTextDocumentIdentifier document,
                                      @NotNull final LspPosition position, @NotNull final LspRequestContext context) {
        final FileId file = context.fileOf(document.uri());
        final PositionConverter positions = file == null ? null : context.positions(file);
        return positions == null ? null : new FilePosition(file, positions.toOffset(position));
    }
}
