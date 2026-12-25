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

import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.LspClient;
import com.intellij.testFramework.EdtTestUtil;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.testFramework.fixtures.IdeaProjectTestFixture;
import com.intellij.testFramework.fixtures.IdeaTestFixtureFactory;
import com.intellij.util.ThrowableRunnable;
import de.splatgames.aether.xini.intellij.overrides.XiniOverridesServer;
import kotlin.jvm.functions.Function1;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests when the server is asked for the messages of a file again.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The messages of a file are asked for again")
@Timeout(value = 2, unit = TimeUnit.MINUTES)
class XiniReloadedFilesTest {

    /**
     * Text of the file.
     */
    @NotNull
    private static final String TEXT = "#xini 1.1\na = 1\n";

    /**
     * Names of the files that the server was asked about.
     */
    @NotNull
    private final List<String> asked = new ArrayList<>();

    /**
     * Project of the test.
     */
    private IdeaProjectTestFixture ide;

    /**
     * Listener under test.
     */
    private XiniReloadedFiles reloaded;

    /**
     * Client whose server knows the file, or {@code null}.
     */
    @Nullable
    private LspClient client;

    /**
     * Document of the file.
     */
    private Document document;

    /**
     * Starts the IDE, or takes the one that runs already, with a file whose server is known.
     *
     * @throws Exception if the platform does not start
     */
    @BeforeEach
    void start() throws Exception {
        this.ide = IdeaTestFixtureFactory.getFixtureFactory().createLightFixtureBuilder(null, "reload").getFixture();
        this.ide.setUp();
        this.client = (LspClient) Proxy.newProxyInstance(XiniReloadedFilesTest.class.getClassLoader(),
                new Class<?>[]{LspClient.class}, (self, method, arguments) -> null);
        this.reloaded = new XiniReloadedFiles(file -> this.client,
                (@NotNull final LspClient known, @NotNull final VirtualFile file) -> this.asked.add(file.getName()));
        EdtTestUtil.runInEdtAndWait(() -> this.document = FileDocumentManager.getInstance()
                .getDocument(new LightVirtualFile("a.xini", TEXT)));
    }

    /**
     * Ends the listening and closes the project.
     *
     * @throws Exception if the project does not close
     */
    @AfterEach
    void stop() throws Exception {
        Disposer.dispose(this.reloaded);
        EdtTestUtil.runInEdtAndWait(() -> this.ide.tearDown());
    }

    @Test
    @DisplayName("when the same text is set, once for each time")
    void asksAfterTheSameText() throws Exception {
        this.change(() -> this.document.setText(TEXT));
        assertEquals(List.of("a.xini"), this.asked);

        this.change(() -> this.document.setText(TEXT));
        assertEquals(List.of("a.xini", "a.xini"), this.asked);
        assertEquals(2, this.reloaded.asked());
    }

    @Test
    @DisplayName("and quick fixes wait half a second for a server that does not answer")
    @SuppressWarnings("unchecked")
    void fixesWaitForTheAnswer() {
        final ClassLoader loader = XiniReloadedFilesTest.class.getClassLoader();
        final Object server = Proxy.newProxyInstance(loader, new Class<?>[]{XiniOverridesServer.class},
                (self, method, arguments) -> new CompletableFuture<>());
        final XiniClientDescriptor descriptor = new XiniClientDescriptor(this.ide.getProject(), null);
        final LspClient known = (LspClient) Proxy.newProxyInstance(loader, new Class<?>[]{LspClient.class},
                (self, method, arguments) -> switch (method.getName()) {
                    case "getDocumentIdentifier" ->
                            method.getReturnType().getConstructor(String.class).newInstance("file:///a.xini");
                    case "getDescriptor" -> descriptor;
                    case "sendNotification" -> ((Function1<Object, ?>) arguments[0]).invoke(server);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final XiniOverridesServer.Fixes fixes =
                (XiniOverridesServer.Fixes) descriptor.getLspCustomization().getCodeActionsCustomizer();

        final long start = System.nanoTime();
        XiniOverridesServer.publishAgain(known, new LightVirtualFile("a.xini"));
        assertTrue(fixes.getQuickFixesSupport());
        assertTrue(System.nanoTime() - start >= TimeUnit.MILLISECONDS.toNanos(500));
    }

    @Test
    @DisplayName("and the files are compared after the answer, for which no quick fix waits")
    @SuppressWarnings("unchecked")
    void comparesFilesAfterTheAnswer() {
        final ClassLoader loader = XiniReloadedFilesTest.class.getClassLoader();
        final CompletableFuture<Object> answer = new CompletableFuture<>();
        final List<String> requests = new CopyOnWriteArrayList<>();
        final Object server = Proxy.newProxyInstance(loader, new Class<?>[]{XiniOverridesServer.class},
                (self, method, arguments) -> {
                    requests.add(method.getName());
                    return method.getName().equals("messagesAgain") ? answer : new CompletableFuture<>();
                });
        final XiniClientDescriptor descriptor = new XiniClientDescriptor(this.ide.getProject(), null);
        final LspClient known = (LspClient) Proxy.newProxyInstance(loader, new Class<?>[]{LspClient.class},
                (self, method, arguments) -> switch (method.getName()) {
                    case "getDocumentIdentifier" ->
                            method.getReturnType().getConstructor(String.class).newInstance("file:///a.xini");
                    case "getDescriptor" -> descriptor;
                    case "sendNotification" -> ((Function1<Object, ?>) arguments[0]).invoke(server);
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        XiniOverridesServer.publishAgain(known, new LightVirtualFile("a.xini"));
        assertEquals(List.of("messagesAgain"), requests);
        answer.complete(null);
        assertEquals(List.of("messagesAgain", "filesAgain"), requests);

        final XiniOverridesServer.Fixes fixes =
                (XiniOverridesServer.Fixes) descriptor.getLspCustomization().getCodeActionsCustomizer();
        long shortest = Long.MAX_VALUE;
        // a busy machine can hold up one attempt, but not all of them
        for (int attempt = 0; attempt < 5; attempt++) {
            XiniOverridesServer.publishAgain(known, new LightVirtualFile("a.xini"));
            final long start = System.nanoTime();
            assertTrue(fixes.getQuickFixesSupport());
            shortest = Math.min(shortest, System.nanoTime() - start);
        }
        assertTrue(shortest < TimeUnit.MILLISECONDS.toNanos(400));
    }

    @Test
    @DisplayName("but not after a change, which the platform tells the server itself")
    void staysQuietAfterAChange() throws Exception {
        this.change(() -> this.document.insertString(TEXT.length(), "b = 2\n"));
        this.change(() -> this.document.replaceString(0, 1, "#"));
        this.change(() -> this.document.deleteString(TEXT.length(), this.document.getTextLength()));
        this.change(() -> this.document.setText("#xini 1.1\na = 2\n"));
        this.change(() -> this.document.setText(""));

        assertEquals(List.of(), this.asked);
        assertEquals(0, this.reloaded.asked());
    }

    @Test
    @DisplayName("but not without a server that knows the file")
    void staysQuietWithoutAServer() throws Exception {
        this.client = null;
        this.change(() -> this.document.setText(TEXT));

        assertEquals(List.of(), this.asked);
        assertEquals(0, this.reloaded.asked());
    }

    @Test
    @DisplayName("but not for a text that belongs to no file")
    void staysQuietWithoutAFile() throws Exception {
        final Document free = EditorFactory.getInstance().createDocument(TEXT);
        this.change(() -> free.setText(TEXT));

        assertEquals(List.of(), this.asked);
    }

    /**
     * Changes a document as an editor does.
     *
     * @param change the change
     * @throws Exception if the change fails
     */
    private void change(@NotNull final ThrowableRunnable<Exception> change) throws Exception {
        EdtTestUtil.runInEdtAndWait(() -> WriteCommandAction.writeCommandAction(this.ide.getProject()).run(change));
    }
}
