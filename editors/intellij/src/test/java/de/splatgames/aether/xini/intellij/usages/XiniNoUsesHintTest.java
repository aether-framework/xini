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

package de.splatgames.aether.xini.intellij.usages;

import com.intellij.codeInsight.hint.EditorHintListener;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.EdtTestUtil;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.fixtures.IdeaProjectTestFixture;
import com.intellij.testFramework.fixtures.IdeaTestFixtureFactory;
import com.intellij.ui.HintHint;
import com.intellij.ui.LightweightHint;
import com.intellij.usageView.UsageViewBundle;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import javax.swing.JLabel;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests the reason that takes the place of the platform's hint without uses.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The reason for missing uses")
@Timeout(value = 2, unit = TimeUnit.MINUTES)
class XiniNoUsesHintTest {

    /**
     * Messages that took the place of a hint, in their order.
     */
    @NotNull
    private final List<String> shown = new ArrayList<>();

    /**
     * Project of the test.
     */
    private IdeaProjectTestFixture ide;

    /**
     * File with the names.
     */
    private VirtualFile file;

    /**
     * Editor of the file.
     */
    private Editor editor;

    /**
     * Starts the IDE, or takes the one that runs already, with an editor.
     *
     * @throws Exception if the platform does not start
     */
    @BeforeEach
    void start() throws Exception {
        this.ide = IdeaTestFixtureFactory.getFixtureFactory().createLightFixtureBuilder(null, "hint").getFixture();
        this.ide.setUp();
        this.file = new LightVirtualFile("a.xini", "#xini 1.1\na = 1\n");
        EdtTestUtil.runInEdtAndWait(() -> {
            final Document document = FileDocumentManager.getInstance().getDocument(this.file);
            this.editor = EditorFactory.getInstance().createEditor(document, this.ide.getProject(), this.file, false);
            ((EditorEx) this.editor).setFile(this.file);
        });
    }

    /**
     * Closes the editor and the project.
     *
     * @throws Exception if the project does not close
     */
    @AfterEach
    void stop() throws Exception {
        EdtTestUtil.runInEdtAndWait(() -> {
            EditorFactory.getInstance().releaseEditor(this.editor);
            this.ide.tearDown();
        });
    }

    @Test
    @DisplayName("takes the place of the hint once")
    void replacesOnce() throws Exception {
        this.search("first");
        this.hint();
        this.hint();

        assertEquals(List.of("first"), this.shown);
    }

    @Test
    @DisplayName("is the one of the last search when the platform showed no hint for the search before")
    void showsTheLastReason() throws Exception {
        this.search("first");
        this.search("second");
        this.hint();

        assertEquals(List.of("second"), this.shown);
    }

    @Test
    @DisplayName("is not shown for a later search that is complete")
    void staysWithItsSearch() throws Exception {
        this.search("first");
        XiniNoUsesHint.begin(this.ide.getProject());
        this.hint();

        assertEquals(List.of(), this.shown);
    }

    @Test
    @DisplayName("is the one of the search that began last, also when the search before ends after it")
    void ordersByTheStart() throws Exception {
        final XiniNoUsesHint older = XiniNoUsesHint.begin(this.ide.getProject());
        final XiniNoUsesHint newer = XiniNoUsesHint.begin(this.ide.getProject());
        this.end(newer, "newer");
        this.end(older, "older");
        this.hint();

        assertEquals(List.of("newer"), this.shown);
    }

    @Test
    @DisplayName("does not appear in another project that shows the same file")
    void staysInItsProject() throws Exception {
        final Editor own = this.editor;
        this.search("first");
        this.editor = (Editor) Proxy.newProxyInstance(Editor.class.getClassLoader(), new Class<?>[]{Editor.class},
                (self, method, arguments) -> switch (method.getName()) {
                    case "getProject" -> ProjectManager.getInstance().getDefaultProject();
                    case "getVirtualFile" -> this.file;
                    case "isDisposed" -> false;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        this.hint();
        this.editor = own;
        assertEquals(List.of(), this.shown);

        this.hint();
        assertEquals(List.of("first"), this.shown);
    }

    @Test
    @DisplayName("is one message for files that cannot be shown and a limit of the server")
    void joinsReasons() {
        final String limit = "One search reads 256 files, so uses may be missing.";
        final String files = "There are more uses in files that cannot be shown: a.xini, b.xini";

        assertEquals(files + ". " + limit, XiniUsageSearcher.reason(new TreeSet<>(List.of("b.xini", "a.xini")), limit));
        assertEquals(files, XiniUsageSearcher.reason(new TreeSet<>(List.of("b.xini", "a.xini")), null));
        assertEquals(limit, XiniUsageSearcher.reason(Set.of(), limit));
        assertNull(XiniUsageSearcher.reason(Set.of(), null));
    }

    /**
     * Ends a search that found no use and may have missed some.
     *
     * @param reason why uses may be missing
     */
    private void search(@NotNull final String reason) {
        this.end(XiniNoUsesHint.begin(this.ide.getProject()), reason);
    }

    /**
     * Ends a search that has begun before.
     *
     * @param search the search
     * @param reason why uses may be missing
     */
    private void end(@NotNull final XiniNoUsesHint search, @NotNull final String reason) {
        search.replace(this.file, reason,
                (@NotNull final Editor place, @NotNull final String message) -> this.shown.add(message));
    }

    /**
     * Reports the hint of the platform that a name has no uses.
     *
     * @throws Exception if the listeners fail
     */
    private void hint() throws Exception {
        EdtTestUtil.runInEdtAndWait(() -> {
            final JLabel label = new JLabel(UsageViewBundle.message("no.usages.found.in", "Project"));
            ApplicationManager.getApplication().getMessageBus().syncPublisher(EditorHintListener.TOPIC)
                    .hintShown(this.editor, new LightweightHint(label), 0, new HintHint());
        });
        EdtTestUtil.runInEdtAndWait(() -> {
            assertEquals(this.file, this.editor.getVirtualFile());
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue();
        });
    }
}
