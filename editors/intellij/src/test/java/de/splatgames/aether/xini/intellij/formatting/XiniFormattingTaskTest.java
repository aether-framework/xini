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

package de.splatgames.aether.xini.intellij.formatting;

import com.intellij.formatting.service.AsyncFormattingRequest;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.AnActionResult;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.editor.Document;
import com.intellij.testFramework.EdtTestUtil;
import com.intellij.testFramework.fixtures.CodeInsightTestFixture;
import com.intellij.testFramework.fixtures.IdeaTestFixtureFactory;
import com.intellij.testFramework.fixtures.impl.LightTempDirTestFixtureImpl;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests how a formatted text gets into the document.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("Taking over a layout")
@Timeout(value = 2, unit = TimeUnit.MINUTES)
class XiniFormattingTaskTest {

    /**
     * The IDE with its project and editor.
     */
    private CodeInsightTestFixture ide;

    /**
     * Starts the IDE, or takes the one that runs already, with an empty project.
     *
     * @throws Exception if the platform does not start
     */
    @BeforeEach
    void start() throws Exception {
        final IdeaTestFixtureFactory factory = IdeaTestFixtureFactory.getFixtureFactory();
        this.ide = factory.createCodeInsightFixture(
                factory.createLightFixtureBuilder(null, "layout").getFixture(), new LightTempDirTestFixtureImpl(true));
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
    @DisplayName("applies every difference, also in the line ends at the end of the text")
    void appliesEveryDifference() {
        final List<String> texts = List.of("", "\n", "\n\n\n", "k = 1", "k = 1\n", "k = 1\n\n\n", "k = 1  \n  ",
                "k=1\n", "\n\nk = 1\n", "[a]\nk = 1", "[a]\n\nk = 1\n", "[a]\n  k=1\n\n\n", "k = 1\n[a]\n",
                "script {\nfn f() { 1 }\n}", "script {\n    fn f() {\n        1\n    }\n}\n", "a\nb", "a\nb\nc\n", "b");
        for (final String before : texts) {
            for (final String after : texts) {
                final StringBuilder text = new StringBuilder(before);
                for (final XiniFormattingTask.Change change
                        : XiniFormattingTask.changes(before, after).reversed()) {
                    text.replace(change.start(), change.end(), change.text());
                }
                assertEquals(after, text.toString(), () -> "from '" + before + "'");
            }
        }
    }

    @Test
    @DisplayName("changes only the line ends when nothing else differs")
    void keepsTheRest() {
        assertEquals(List.of(new XiniFormattingTask.Change(5, 5, "\n")),
                XiniFormattingTask.changes("k = 1", "k = 1\n"));
        assertEquals(List.of(new XiniFormattingTask.Change(5, 8, "\n")),
                XiniFormattingTask.changes("k = 1\n\n\n", "k = 1\n"));
        assertEquals(List.of(new XiniFormattingTask.Change(1, 1, " "), new XiniFormattingTask.Change(8, 8, "\n")),
                XiniFormattingTask.changes("k= 1\nm=2", "k = 1\nm=2\n"));
    }

    @Test
    @DisplayName("replaces a request that still waits for the server when the user asks again")
    void replacesAWaitingRequest() {
        EdtTestUtil.runInEdtAndWait(() -> {
            this.ide.configureByText("a.xini", "k=1\n");
            final XiniFormattingTask first = this.task();
            assertFalse(first.isStopped());
            final XiniFormattingTask second = this.task();
            assertTrue(first.isStopped());
            assertFalse(second.isStopped());
        });
    }

    @Test
    @DisplayName("forgets who asked when the dialog with the options is closed without formatting")
    void forgetsAClosedDialog() {
        EdtTestUtil.runInEdtAndWait(() -> {
            this.ide.configureByText("a.xini", "k=1\n");
            final Document document = this.ide.getEditor().getDocument();
            final XiniAskedFormatting listener = new XiniAskedFormatting();
            this.press(listener, "ShowReformatFileDialog");
            assertNull(XiniAskedFormatting.take(document), "a commit would count as asked for");
            this.press(listener, IdeActions.ACTION_EDITOR_REFORMAT);
            assertSame(this.ide.getEditor(), XiniAskedFormatting.take(document));
            assertNull(XiniAskedFormatting.take(document));
        });
    }

    /**
     * Tells the listener that an action began and ended in the open editor.
     *
     * @param listener the listener
     * @param id name of the action
     */
    private void press(@NotNull final XiniAskedFormatting listener, @NotNull final String id) {
        final AnAction action = ActionManager.getInstance().getAction(id);
        final AnActionEvent event = AnActionEvent.createEvent(SimpleDataContext.getSimpleContext(
                CommonDataKeys.EDITOR, this.ide.getEditor()), null, ActionPlaces.UNKNOWN, ActionUiKind.NONE, null);
        listener.beforeActionPerformed(action, event);
        listener.afterActionPerformed(action, event, AnActionResult.PERFORMED);
    }

    /**
     * Returns what the platform runs when the user asks for the layout of the open file.
     *
     * @return the task, not started
     */
    @NotNull
    private XiniFormattingTask task() {
        final AsyncFormattingRequest request = (AsyncFormattingRequest) Proxy.newProxyInstance(
                XiniFormattingTaskTest.class.getClassLoader(), new Class<?>[]{AsyncFormattingRequest.class},
                (self, method, arguments) -> {
                    throw new UnsupportedOperationException(method.getName());
                });
        return new XiniFormattingTask(request, this.ide.getFile().getVirtualFile(),
                this.ide.getEditor().getDocument(), this.ide.getEditor(), null, 4, true, false, false);
    }
}
