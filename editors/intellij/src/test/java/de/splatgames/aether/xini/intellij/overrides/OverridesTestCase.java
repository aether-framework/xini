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

package de.splatgames.aether.xini.intellij.overrides;

import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.LspClient;
import com.intellij.platform.lsp.api.LspServerState;
import com.intellij.platform.lsp.api.ProjectWideLspClientDescriptor;
import com.intellij.testFramework.EdtTestUtil;
import com.intellij.testFramework.builders.EmptyModuleFixtureBuilder;
import com.intellij.testFramework.fixtures.IdeaProjectTestFixture;
import com.intellij.testFramework.fixtures.IdeaTestFixtureFactory;
import com.intellij.testFramework.fixtures.TestFixtureBuilder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * A project on disk with an editor and a client whose state a test sets.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
abstract class OverridesTestCase {

    /**
     * Text of each file: the key is in the third line.
     */
    @NotNull
    static final String TEXT = "#xini 1\n[db]\nport = 1\nhost = 2\n";

    /**
     * Directory of the project's files.
     */
    @TempDir
    Path inside;

    /**
     * Directory that belongs to no project.
     */
    @TempDir
    Path outside;

    /**
     * State of the server.
     */
    @NotNull
    volatile LspServerState state = LspServerState.Running;

    /**
     * Client of the project, or {@code null}.
     */
    @Nullable
    volatile LspClient client;

    /**
     * Project of the test.
     */
    IdeaProjectTestFixture ide;

    /**
     * Opens a project whose one module has the directory.
     *
     * @throws Exception if the platform does not start
     */
    @BeforeEach
    void start() throws Exception {
        final TestFixtureBuilder<IdeaProjectTestFixture> builder =
                IdeaTestFixtureFactory.getFixtureFactory().createFixtureBuilder("overrides");
        builder.addModule(EmptyModuleFixtureBuilder.class).addContentRoot(this.inside.toRealPath().toString());
        this.ide = builder.getFixture();
        this.ide.setUp();
        this.client = this.newClient();
    }

    /**
     * Closes the project.
     *
     * @throws Exception if it does not close
     */
    @AfterEach
    void stop() throws Exception {
        EdtTestUtil.runInEdtAndWait(() -> {
            for (final VirtualFile file : FileEditorManager.getInstance(this.ide.getProject()).getOpenFiles()) {
                FileEditorManager.getInstance(this.ide.getProject()).closeFile(file);
            }
        });
        EdtTestUtil.runInEdtAndWait(() -> this.ide.tearDown());
    }

    /**
     * Returns a client that knows its state and which files the server serves.
     *
     * @return a new client
     */
    @NotNull
    LspClient newClient() {
        final ProjectWideLspClientDescriptor descriptor =
                new ProjectWideLspClientDescriptor(this.ide.getProject(), "test") {
                    @Override
                    public boolean isSupportedFile(@NotNull final VirtualFile file) {
                        return "xini".equals(file.getExtension());
                    }
                };
        return (LspClient) Proxy.newProxyInstance(LspClient.class.getClassLoader(), new Class<?>[]{LspClient.class},
                (self, method, arguments) -> switch (method.getName()) {
                    case "getState" -> this.state;
                    case "getDescriptor" -> descriptor;
                    case "equals" -> self == arguments[0];
                    case "hashCode" -> System.identityHashCode(self);
                    case "toString" -> "client";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    /**
     * Shows a file in the editor, and writes it when it does not exist.
     *
     * @param directory directory of the file
     * @param name name of the file
     * @return the file
     * @throws IOException if it cannot be written
     */
    @NotNull
    VirtualFile show(@NotNull final Path directory, @NotNull final String name) throws IOException {
        final Path path = directory.toRealPath().resolve(name);
        if (Files.notExists(path)) {
            Files.writeString(path, TEXT);
        }
        final VirtualFile file = find(path);
        EdtTestUtil.runInEdtAndWait(() -> {
            FileEditorManager.getInstance(this.ide.getProject()).openFile(file, true);
        });
        return file;
    }

    /**
     * Returns the file of a path.
     *
     * @param path the path
     * @return its file in the platform
     * @throws IOException if there is none
     */
    @NotNull
    static VirtualFile find(@NotNull final Path path) throws IOException {
        final VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path.toRealPath());
        if (file == null) {
            throw new IOException("no file " + path);
        }
        return file;
    }

    /**
     * Writes a text into a document.
     *
     * @param file file of the document
     * @param offset place of the text
     * @param text the text
     */
    void insert(@NotNull final VirtualFile file, final int offset, @NotNull final String text) {
        this.edit(file, document -> document.insertString(offset, text));
    }

    /**
     * Changes a document as an editor does.
     *
     * @param file file of the document
     * @param change the change
     */
    void edit(@NotNull final VirtualFile file, @NotNull final Consumer<Document> change) {
        EdtTestUtil.runInEdtAndWait(() -> WriteCommandAction.runWriteCommandAction(this.ide.getProject(),
                () -> change.accept(FileDocumentManager.getInstance().getDocument(file))));
    }

    /**
     * Waits for a condition for at most 20 seconds.
     *
     * @param condition the condition
     * @return whether it held in time
     * @throws InterruptedException if the test ends
     */
    static boolean until(@NotNull final BooleanSupplier condition) throws InterruptedException {
        final long end = System.nanoTime() + 20_000_000_000L;
        while (System.nanoTime() < end) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(10);
        }
        return false;
    }
}
