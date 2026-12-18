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

package de.splatgames.aether.xini.examples.store.document;

import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.store.document.XiniDocumentEditor;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies compiled regions embedded in the document-editor API documentation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DocumentEditorExamples {

    /**
     * Prevents construction of the examples holder.
     */
    private DocumentEditorExamples() {
    }

    /**
     * Replaces, adds and comments keys in one reparsed edit batch.
     *
     * @return exact edited source text
     */
    @NotNull
    public static String editDocument() {
        // @formatter:off
        // @start region="editDocument"
        final XiniDocument document = XiniDocument.parse("app.xini",
                "#xini 1\n[server]\nread-only port = 8080\n");
        final XiniDocument edited = XiniDocumentEditor.edit(document, editor -> {
            editor.setValue("server.port", 9090);
            editor.add("server.host", "example.org");
            editor.setComment("server.port", List.of("Port the server listens on."));
        });
        return edited.text();
        // @end
        // @formatter:on
    }

    /**
     * Selects one duplicate definition by its one-based source line.
     *
     * @param document document with a {@code server.port} definition on line six
     * @return edited document
     */
    @NotNull
    public static XiniDocument editAtLine(@NotNull final XiniDocument document) {
        // @formatter:off
        // @start region="editAtLine"
        return XiniDocumentEditor.edit(document, editor ->
                editor.atLine(6).setLiteral("server.port", "9090"));
        // @end
        // @formatter:on
    }
}
