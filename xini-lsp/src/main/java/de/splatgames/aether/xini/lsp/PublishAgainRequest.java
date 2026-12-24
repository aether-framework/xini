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
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.lsp.LspRequestContext;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Sends the diagnostics of a document again to an editor that counts another version of it than it reported.
 *
 * <p>IntelliJ IDEA counts a new version when it has read a file again whose text is the same, tells the server nothing
 * about it, and drops every list of diagnostics that names the version before. It refuses edits of that version too.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class PublishAgainRequest {

    /**
     * Protocol method of the request.
     */
    @NotNull
    static final String METHOD = "xini/publishAgain";

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private PublishAgainRequest() {
        throw new AssertionError("no instances");
    }

    /**
     * Sends the current diagnostics of a document without a version, as all later ones until the editor changes,
     * closes or opens the document. The edits of quick fixes and renames name none either until then.
     *
     * <p>Then the closed files that the document includes are compared with the disk. The server reads one again that
     * changed without a notice, and sends the new diagnostics of every document that it changes.
     *
     * <p>An editor that asks for an edit next waits for this answer first. Until then, an edit can still name the
     * version that the editor no longer has.
     *
     * @param document the document
     * @param context the context of the request
     * @return always {@code null}; nothing is sent for a document that is unknown or not open
     */
    @Blocking
    @Nullable
    static JsonValue answer(@NotNull final LspTextDocumentIdentifier document,
                            @NotNull final LspRequestContext context) {
        final FileId file = context.fileOf(document.uri());
        if (file != null) {
            // first, because the comparison can fail and a changed file ends the revision of this request
            context.documentVersionDiverged(file);
            final List<VfsPath> changed = context.inFile(file, XiniEditorLoad::changedFiles);
            if (changed != null) {
                final List<FileId> _ = context.changedOnDisk(changed.stream().map(context.analysis()::fileId)
                        .filter(Objects::nonNull).toList());
            }
        }
        return null;
    }
}
