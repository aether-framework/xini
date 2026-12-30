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

import com.intellij.platform.lsp.api.LspClient;
import com.intellij.testFramework.EdtTestUtil;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.testFramework.fixtures.IdeaProjectTestFixture;
import com.intellij.testFramework.fixtures.IdeaTestFixtureFactory;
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
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests what Rename makes of the answer to its question which files would change.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("Rename")
@Timeout(value = 2, unit = TimeUnit.MINUTES)
class XiniRenameAnswerTest {

    /**
     * Project of the test.
     */
    private IdeaProjectTestFixture ide;

    /**
     * Starts the IDE, or takes the one that runs already, with an empty project.
     *
     * @throws Exception if the platform does not start
     */
    @BeforeEach
    void start() throws Exception {
        this.ide = IdeaTestFixtureFactory.getFixtureFactory().createLightFixtureBuilder(null, "rename").getFixture();
        this.ide.setUp();
    }

    /**
     * Closes the project.
     *
     * @throws Exception if the project does not close
     */
    @AfterEach
    void stop() throws Exception {
        EdtTestUtil.runInEdtAndWait(() -> this.ide.tearDown());
    }

    @Test
    @DisplayName("stops with a message when the server gives no answer")
    void stopsWithoutAnAnswer() {
        final String message = "The XINI language server did not answer, so nothing was renamed. Rename again in a moment.";

        assertEquals(message, this.problem(new CompletableFuture<>()));
        assertEquals(message, this.problem(CompletableFuture.failedFuture(new IllegalStateException("broken"))));
    }

    @Test
    @DisplayName("goes on when the server refuses, which it says again to the platform, and when no other file changes")
    void goesOnAfterARefusal() {
        assertNull(this.problem(CompletableFuture.completedFuture(null)));
        assertNull(this.problem(CompletableFuture.completedFuture(List.of())));
    }

    @Test
    @DisplayName("asks once more after an error, which the server gives when a closed file changed on the disk")
    void asksAgainAfterAnError() {
        final Deque<CompletableFuture<List<String>>> answers = new ArrayDeque<>(List.of(
                CompletableFuture.failedFuture(new IllegalStateException("content modified")),
                CompletableFuture.completedFuture(List.of("file:///b.xini"))));

        assertEquals(List.of("file:///b.xini"), XiniOverridesServer.renamed(client(answers::removeFirst),
                new LightVirtualFile("a.xini"), 0, 0, "other"));
        assertEquals(0, answers.size());
    }

    @Test
    @DisplayName("asks a third time after two errors, and then no more")
    void asksThreeTimes() {
        final CompletableFuture<List<String>> error =
                CompletableFuture.failedFuture(new IllegalStateException("content modified"));
        final Deque<CompletableFuture<List<String>>> answers = new ArrayDeque<>(List.of(error, error,
                CompletableFuture.completedFuture(List.of("file:///b.xini")), error, error, error, error));
        final LspClient client = client(answers::removeFirst);

        assertEquals(List.of("file:///b.xini"),
                XiniOverridesServer.renamed(client, new LightVirtualFile("a.xini"), 0, 0, "other"));
        assertNull(XiniOverridesServer.renamed(client, new LightVirtualFile("a.xini"), 0, 0, "other"));
        assertEquals(1, answers.size());
    }

    /**
     * Asks a server and returns what the handler makes of its answer.
     *
     * @param answer answer of the server
     * @return the message, or {@code null} when the rename goes on
     */
    @Nullable
    private String problem(@NotNull final CompletableFuture<List<String>> answer) {
        final LspClient client = client(() -> answer);
        return XiniRenameHandler.problem(XiniServerFiles.of(this.ide.getProject()), client,
                XiniOverridesServer.renamed(client, new LightVirtualFile("a.xini"), 0, 0, "other"));
    }

    /**
     * Returns a client that gives up at once when the answer is not there, as the platform does after its time.
     *
     * @param answers gives the answer of the server to the next question
     * @return the client
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static LspClient client(@NotNull final Supplier<CompletableFuture<List<String>>> answers) {
        final ClassLoader loader = XiniRenameAnswerTest.class.getClassLoader();
        final Object server = Proxy.newProxyInstance(loader, new Class<?>[]{XiniOverridesServer.class},
                (self, method, arguments) -> answers.get());
        return (LspClient) Proxy.newProxyInstance(loader, new Class<?>[]{LspClient.class},
                (self, method, arguments) -> switch (method.getName()) {
                    case "getDocumentIdentifier" ->
                            method.getReturnType().getConstructor(String.class).newInstance("file:///a.xini");
                    case "sendRequestSync" -> {
                        final CompletableFuture<?> sent =
                                ((Function1<Object, CompletableFuture<?>>) arguments[1]).invoke(server);
                        yield sent.isCompletedExceptionally() ? null : sent.getNow(null);
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
