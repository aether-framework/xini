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
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentPositionParams;
import de.splatgames.aether.xini.lsp.internal.DocPageJson;
import de.splatgames.aether.xini.lsp.navigation.XiniHover;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Answers with the parts of the documentation at a position, for an editor that lays them out itself.
 *
 * <p>The parts are those of the hover, which has them as Markdown.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see DocPageJson
 */
final class DocumentationRequest {

    /**
     * Protocol method of the request.
     */
    @NotNull
    static final String METHOD = "xini/documentation";

    /**
     * Member of {@code experimental} in the server capabilities that announces the request.
     */
    @NotNull
    static final String CAPABILITY = "xiniDocumentation";

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private DocumentationRequest() {
        throw new AssertionError("no instances");
    }

    /**
     * Answers one request.
     *
     * @param params the document and the position
     * @param context the context of the request
     * @return the documentation, or {@code null} for an address that is malformed or unknown and for a position
     *         without a name
     * @throws de.splatgames.aether.nodes.control.CancelledException if the request is cancelled or a document changes
     */
    @Blocking
    @Nullable
    static JsonObject answer(@NotNull final LspTextDocumentPositionParams params,
                             @NotNull final LspRequestContext context) {
        final FileId file;
        try {
            file = context.fileOf(params.textDocument().uri());
        } catch (final IllegalArgumentException malformed) {
            return null;
        }
        final PositionConverter positions = file == null ? null : context.positions(file);
        if (positions == null) {
            return null;
        }
        final int offset = positions.toOffset(params.position());
        final XiniHover.Page page = context.inFile(file, features -> XiniHover.page(features, offset));
        return page == null ? null : page.json(positions.toRange(page.range()), new Places(context)::location);
    }
}
