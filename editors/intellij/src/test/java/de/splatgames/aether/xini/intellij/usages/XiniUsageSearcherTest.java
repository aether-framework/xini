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

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.testFramework.EdtTestUtil;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.testFramework.fixtures.IdeaProjectTestFixture;
import com.intellij.testFramework.fixtures.IdeaTestFixtureFactory;
import de.splatgames.aether.xini.intellij.overrides.XiniOverridesServer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests which place the search for uses asks the server about.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("The search for uses")
@Timeout(value = 2, unit = TimeUnit.MINUTES)
class XiniUsageSearcherTest {

    /**
     * Places that the server was asked about, as line and character.
     */
    @NotNull
    private final List<String> asked = new ArrayList<>();

    /**
     * Project of the test.
     */
    private IdeaProjectTestFixture ide;

    /**
     * Text of the file with the name {@code port}.
     */
    private Document document;

    /**
     * The name {@code port}, with the caret after its first character.
     */
    private XiniDeclaredName name;

    /**
     * Starts the IDE, or takes the one that runs already, with a file.
     *
     * @throws Exception if the platform does not start
     */
    @BeforeEach
    void start() throws Exception {
        this.ide = IdeaTestFixtureFactory.getFixtureFactory().createLightFixtureBuilder(null, "uses").getFixture();
        this.ide.setUp();
        final LightVirtualFile file = new LightVirtualFile("a.xini", "#xini 1.1\nport = 1\nhost = 2\n");
        final PsiFile psi = ReadAction.compute(() -> PsiManager.getInstance(this.ide.getProject()).findFile(file));
        assertNotNull(psi);
        this.document = ReadAction.compute(psi::getFileDocument);
        this.name = new XiniDeclaredName(psi, new TextRange(10, 14), 1);
    }

    /**
     * Closes the project.
     *
     * @throws Exception if the project does not close
     */
    @AfterEach
    void stop() throws Exception {
        EdtTestUtil.runInEdtAndWait(this.ide::tearDown);
    }

    @Test
    @DisplayName("asks about the same name again when the user typed above it after the first attempt")
    void followsTheName() {
        final XiniOverridesServer.Uses uses = new XiniOverridesServer.Uses(
                List.of(new XiniOverridesServer.Use("file:///a.xini", 2, 0, 2, 4, false)), null);

        final XiniUsageSearcher.Answer answer = XiniUsageSearcher.ask(this.name.createPointer(), (line, character) -> {
            this.asked.add(line + ":" + character);
            if (this.asked.size() == 1) {
                this.change(() -> this.document.insertString(10, "# note\n"));
                return null;
            }
            return uses;
        });

        assertEquals(List.of("1:1", "2:1"), this.asked);
        assertNotNull(answer);
        assertEquals(new TextRange(17, 21), answer.name().range());
    }

    @Test
    @DisplayName("ends when the name is deleted after the first attempt")
    void endsWithoutTheName() {
        assertNull(XiniUsageSearcher.ask(this.name.createPointer(), (line, character) -> {
            this.asked.add(line + ":" + character);
            this.change(() -> this.document.deleteString(10, 19));
            return null;
        }));

        assertEquals(List.of("1:1"), this.asked);
    }

    /**
     * Changes the text as a user does. The structure of the file does not follow yet.
     *
     * @param change the change
     */
    private void change(@NotNull final Runnable change) {
        EdtTestUtil.runInEdtAndWait(() -> WriteCommandAction.runWriteCommandAction(this.ide.getProject(), change));
    }
}
