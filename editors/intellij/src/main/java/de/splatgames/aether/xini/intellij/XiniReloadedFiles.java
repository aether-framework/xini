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

import com.intellij.openapi.Disposable;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.LspClient;
import de.splatgames.aether.xini.intellij.overrides.XiniOverridesServer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Asks the server for the messages of a file again when the IDE took a text over that is the same as before.
 *
 * <p>That happens when a file is read from the disk again without a difference. The platform then counts a new version
 * of the document, but tells the server nothing, because no character changed. From there on it drops all messages of
 * the server, which are about the version before, and an error that is repaired in another file would stay. It refuses
 * the quick fixes for that version as well, so those wait for the answer of the server.
 *
 * <p>A change of the text never leads to a question: the platform tells the server about it, with the new version.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Service(Service.Level.PROJECT)
public final class XiniReloadedFiles implements DocumentListener, Disposable {

    /**
     * Finds the client whose server knows a file, which is {@code null} while there is none.
     */
    @NotNull
    private final Function<VirtualFile, @Nullable LspClient> clients;

    /**
     * Asks a server for the messages of a file.
     */
    @NotNull
    private final BiConsumer<LspClient, VirtualFile> server;

    /**
     * Number of questions so far.
     */
    @NotNull
    private final AtomicLong asked = new AtomicLong();

    /**
     * Creates the service of a project, which asks its language server.
     *
     * @param project project of the files
     */
    public XiniReloadedFiles(@NotNull final Project project) {
        this(XiniServerFiles.of(project)::client, XiniOverridesServer::publishAgain);
    }

    /**
     * Creates a service that listens to all documents until it is disposed.
     *
     * @param clients finds the client whose server knows a file
     * @param server asks a server for the messages of a file
     */
    XiniReloadedFiles(@NotNull final Function<VirtualFile, @Nullable LspClient> clients,
                      @NotNull final BiConsumer<LspClient, VirtualFile> server) {
        this.clients = Objects.requireNonNull(clients, "clients");
        this.server = Objects.requireNonNull(server, "server");
        EditorFactory.getInstance().getEventMulticaster().addDocumentListener(this, this);
    }

    /**
     * Begins to listen for a project, once.
     *
     * @param project the project
     */
    static void watch(@NotNull final Project project) {
        project.getService(XiniReloadedFiles.class);
    }

    /**
     * Asks for the messages again when the text of a document was replaced by the same text.
     *
     * @param event the change
     */
    @Override
    public void documentChanged(@NotNull final DocumentEvent event) {
        // The platform stays silent about exactly these changes.
        if (!StringUtil.equals(event.getOldFragment(), event.getNewFragment())) {
            return;
        }
        final VirtualFile file = FileDocumentManager.getInstance().getFile(event.getDocument());
        final LspClient client = file == null ? null : this.clients.apply(file);
        if (client != null) {
            this.asked.incrementAndGet();
            this.server.accept(client, file);
        }
    }

    /**
     * Returns how often a server was asked.
     *
     * @return number of questions since the project was opened
     */
    public long asked() {
        return this.asked.get();
    }

    /**
     * Ends the listening, which the platform does by itself.
     */
    @Override
    public void dispose() {
    }
}
