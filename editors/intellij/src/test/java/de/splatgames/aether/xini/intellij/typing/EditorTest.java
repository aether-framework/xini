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

package de.splatgames.aether.xini.intellij.typing;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.command.undo.UndoManager;
import com.intellij.openapi.editor.Caret;
import com.intellij.openapi.editor.CaretState;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.TextEditor;
import com.intellij.openapi.fileEditor.impl.text.TextEditorProvider;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.testFramework.EdtTestUtil;
import com.intellij.testFramework.fixtures.CodeInsightTestFixture;
import com.intellij.testFramework.fixtures.IdeaTestFixtureFactory;
import com.intellij.testFramework.fixtures.impl.LightTempDirTestFixtureImpl;
import com.intellij.util.ThrowableRunnable;
import de.splatgames.aether.xini.intellij.XiniFileType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A test that presses keys in an editor of a real IDE without a window.
 *
 * <p>Texts show a caret as {@code |}. The language server does not run; everything a key does here happens without it.
 *
 * <p>The tests of a class share one project, because a new one for each row of a table costs more than the keys of the
 * row. Each test opens its own text, and {@link #asXini} holds for one test only.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Timeout(value = 2, unit = TimeUnit.MINUTES)
abstract class EditorTest {

    /**
     * The mark of a caret in the texts of the tests.
     */
    private static final char CARET = '|';

    /**
     * The IDE with its project and editor.
     */
    private CodeInsightTestFixture ide;

    /**
     * What ends with a test.
     */
    private Disposable test;

    /**
     * Starts the IDE, or takes the one that runs already, with an empty project.
     *
     * @throws Exception if the platform does not start
     */
    @BeforeAll
    final void start() throws Exception {
        final IdeaTestFixtureFactory factory = IdeaTestFixtureFactory.getFixtureFactory();
        this.ide = factory.createCodeInsightFixture(
                factory.createLightFixtureBuilder(null, "xini").getFixture(), new LightTempDirTestFixtureImpl(true));
        this.ide.setUp();
    }

    /**
     * Closes the project.
     *
     * @throws Exception if the project does not close
     */
    @AfterAll
    final void stop() throws Exception {
        this.run(() -> this.ide.tearDown());
    }

    /**
     * Begins a test.
     */
    @BeforeEach
    final void begin() {
        this.test = Disposer.newDisposable("test");
    }

    /**
     * Takes back what one test set.
     */
    @AfterEach
    final void end() {
        this.run(() -> Disposer.dispose(this.test));
    }

    /**
     * Takes something back when the running test ends.
     *
     * @param step what to do then, in the thread of the editor
     */
    final void atEnd(@NotNull final Disposable step) {
        Disposer.register(this.test, step);
    }

    /**
     * Opens a file.
     *
     * @param name name of the file
     * @param text text with a mark at each caret
     */
    final void open(@NotNull final String name, @NotNull final String text) {
        this.run(() -> this.ide.configureByText(name, text.replace(String.valueOf(CARET), "<caret>")));
    }

    /**
     * Shows files with another extension as XINI from now on, as the owner of a project can set it.
     *
     * @param extension extension of the files, that of the open file among them
     */
    final void asXini(@NotNull final String extension) {
        this.run(() -> {
            final String text = this.ide.getEditor().getDocument().getText();
            final int caret = this.ide.getCaretOffset();
            WriteAction.run(() -> FileTypeManager.getInstance().associateExtension(XiniFileType.INSTANCE, extension));
            Disposer.register(this.test, () -> WriteAction.run(() ->
                    FileTypeManager.getInstance().removeAssociatedExtension(XiniFileType.INSTANCE, extension)));
            this.ide.configureByText("mapped." + extension, text);
            this.editor().getCaretModel().moveToOffset(caret);
        });
    }

    /**
     * Opens a file, presses keys and returns the text.
     *
     * @param text text of the file with a mark at each caret
     * @param keys keys to press one after the other
     * @return the text after the keys with a mark at each caret
     */
    @NotNull
    final String typed(@NotNull final String text, @NotNull final String keys) {
        this.write("a.xini", text);
        this.press(keys);
        return this.shown();
    }

    /**
     * Puts a text into the open file, or opens the file when another one is open. A sweep writes a thousand texts, and
     * a new editor for each costs more than the keys.
     *
     * @param name name of the file
     * @param text text with a mark at each caret
     */
    private void write(@NotNull final String name, @NotNull final String text) {
        if (this.ide.getFile() == null || !name.equals(this.ide.getFile().getName()) || text.contains("<selection>")) {
            this.open(name, text);
            return;
        }
        final StringBuilder plain = new StringBuilder(text);
        final List<Integer> carets = new ArrayList<>();
        for (int at = plain.indexOf("|"); at >= 0; at = plain.indexOf("|", at)) {
            carets.add(at);
            plain.deleteCharAt(at);
        }
        this.run(() -> {
            WriteCommandAction.runWriteCommandAction(this.ide.getProject(),
                    () -> this.editor().getDocument().setText(plain));
            PsiDocumentManager.getInstance(this.ide.getProject()).commitAllDocuments();
            this.editor().getCaretModel().setCaretsAndSelections((carets.isEmpty() ? List.of(0) : carets).stream()
                    .map(this.editor()::offsetToLogicalPosition)
                    .map(place -> new CaretState(place, place, place)).toList());
        });
    }

    /**
     * Presses keys.
     *
     * @param keys characters of the keys, a line end for Enter and a backspace for Backspace
     */
    final void press(@NotNull final String keys) {
        this.run(() -> this.ide.type(keys));
    }

    /**
     * Runs an action of the editor.
     *
     * @param action identifier of the action
     */
    final void perform(@NotNull final String action) {
        this.run(() -> this.ide.performEditorAction(action));
    }

    /**
     * Takes back the last step, as the undo key does.
     */
    final void undo() {
        this.run(() -> {
            final TextEditor editor = TextEditorProvider.getInstance().getTextEditor(this.editor());
            final UndoManager steps = UndoManager.getInstance(this.ide.getProject());
            assertTrue(steps.isUndoAvailable(editor), "nothing to take back");
            steps.undo(editor);
        });
    }

    /**
     * Returns the text of the editor.
     *
     * @return the text with a mark at each caret
     */
    @NotNull
    final String shown() {
        final StringBuilder text = new StringBuilder();
        this.run(() -> {
            text.append(this.editor().getDocument().getText());
            final List<Caret> carets = this.editor().getCaretModel().getAllCarets();
            for (int index = carets.size() - 1; index >= 0; index--) {
                text.insert(carets.get(index).getOffset(), CARET);
            }
        });
        return text.toString();
    }

    /**
     * Returns the text of the editor without the carets.
     *
     * @return the text
     */
    @NotNull
    final String text() {
        return this.editor().getDocument().getImmutableCharSequence().toString();
    }

    /**
     * Returns the IDE.
     *
     * @return the IDE with its project and the open file
     */
    @NotNull
    final CodeInsightTestFixture ide() {
        return this.ide;
    }

    /**
     * Returns the editor.
     *
     * @return the editor of the open file
     */
    @NotNull
    final Editor editor() {
        return this.ide.getEditor();
    }

    /**
     * Runs a step on the thread of the user interface.
     *
     * @param step the step
     * @param <T> type of what the step can throw
     * @throws T if the step throws it
     */
    final <T extends Throwable> void run(@NotNull final ThrowableRunnable<T> step) throws T {
        EdtTestUtil.runInEdtAndWait(step);
    }
}
