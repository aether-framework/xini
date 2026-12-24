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

package de.splatgames.aether.xini.intellij.check;

import com.intellij.codeInsight.daemon.impl.DaemonCodeAnalyzerImpl;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.CommandProcessor;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.command.undo.UndoManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.actionSystem.EditorActionManager;
import com.intellij.openapi.editor.actionSystem.TypedAction;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileDocumentManagerListener;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.messages.MessageBusConnection;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Checks when the plugin asks for the messages of a file again: after a file was read from the disk again without a
 * difference, and never while someone works on it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ReloadChecks {

    /**
     * Text of the file.
     */
    @NotNull
    private static final String TEXT = "#xini 1.1\na = 1\n";

    /**
     * Check that counts the failures.
     */
    @NotNull
    private final LibraryIdeCheck check;

    /**
     * Project with the files.
     */
    @NotNull
    private final Project project;

    /**
     * Folder of the files.
     */
    @NotNull
    private final Path folder;

    /**
     * Creates the checks.
     *
     * @param check check that counts the failures
     * @param project project with a running language server
     * @param folder folder of the files
     */
    ReloadChecks(@NotNull final LibraryIdeCheck check, @NotNull final Project project, @NotNull final Path folder) {
        this.check = check;
        this.project = project;
        this.folder = folder;
    }

    /**
     * Checks that the errors of a file are right after it was read again without a difference: directly after it was
     * opened, and later while its error is repaired in the file that it includes.
     *
     * @throws Exception if the IDE cannot answer
     */
    void checkMessages() throws Exception {
        for (int round = 0; round < 4; round++) {
            final Path included = this.folder.resolve("part" + round + ".xini");
            final Editor part = LibraryIdeCheck.openText(this.project, included, "#xini 1.1\nother = 80\n");
            final String text = "#xini 1.1\n#scripts allow\n#include 'part" + round + ".xini'\na = ${ self.port }\n";
            final Path path = this.folder.resolve("whole" + round + ".xini");
            final Editor whole = LibraryIdeCheck.openText(this.project, path, text);
            this.reload(whole, path, text, 5);
            this.expectErrors("a file that was read again right after it was opened shows its error", whole, 1);

            this.reload(whole, path, text, 10);
            this.replace(part, "#xini 1.1\nport = 80\n");
            this.expectErrors("a repair in an included file takes the error of a file that was read again", whole, 0);
            this.replace(part, "#xini 1.1\nother = 80\n");
            this.expectErrors("the error comes back with the mistake in the included file", whole, 1);

            this.replace(whole, text + "b = ${ self.host }\n");
            this.expectErrors("a real change shows both errors", whole, 2);
            this.replace(whole, text);
            this.expectErrors("a further change takes one back", whole, 1);
        }
    }

    /**
     * Waits for the errors that an editor shows.
     *
     * @param what what is expected
     * @param editor the editor
     * @param count expected number of errors
     * @throws Exception if the IDE cannot answer
     */
    private void expectErrors(@NotNull final String what, @NotNull final Editor editor, final int count)
            throws Exception {
        this.check.expect(what, LibraryIdeCheck.await(5, () -> this.errors(editor) == count), this.errors(editor));
    }

    /**
     * Counts the errors that an editor shows.
     *
     * @param editor the editor
     * @return their number
     * @throws Exception if the IDE cannot answer
     */
    private int errors(@NotNull final Editor editor) throws Exception {
        return LibraryIdeCheck.read(() -> DaemonCodeAnalyzerImpl.getHighlights(editor.getDocument(),
                HighlightSeverity.ERROR, this.project).size());
    }

    /**
     * Replaces the text of an editor.
     *
     * @param editor the editor
     * @param text the new text
     */
    private void replace(@NotNull final Editor editor, @NotNull final String text) {
        ApplicationManager.getApplication().invokeAndWait(() -> WriteCommandAction.runWriteCommandAction(this.project,
                () -> editor.getDocument().setText(text)));
    }

    /**
     * Runs steps in which someone works on files, and expects no question.
     *
     * @param what the steps
     * @param steps runs them
     * @throws Exception if a step fails
     */
    void expectNone(@NotNull final String what, @NotNull final Callable<?> steps) throws Exception {
        final long before = this.asked();
        final Reloads reloads = new Reloads();
        final MessageBusConnection connection = ApplicationManager.getApplication().getMessageBus().connect();
        try {
            connection.subscribe(FileDocumentManagerListener.TOPIC, reloads);
            steps.call();
            final List<Long> counts = new ArrayList<>();
            ApplicationManager.getApplication().invokeAndWait(() -> {
                try {
                    counts.addAll(List.of(this.asked() - before, reloads.same));
                } catch (final Exception failure) {
                    throw new IllegalStateException(failure);
                }
            });
            this.check.expect(what + " asks for the messages again only when the IDE reads a file again by itself",
                    counts.getFirst().equals(counts.getLast()), counts);
        } finally {
            connection.disconnect();
        }
    }

    /**
     * Counts the files that the IDE reads again without a difference. It does so on its own a moment after a file was
     * saved, when the file watcher reports it.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Reloads implements FileDocumentManagerListener {

        /**
         * Texts before the reload.
         */
        @NotNull
        private final Map<Document, String> texts = new HashMap<>();

        /**
         * Number of reloads without a difference; used on the event thread only.
         */
        private long same;

        @Override
        public void beforeFileContentReload(@NotNull final VirtualFile file, @NotNull final Document document) {
            this.texts.put(document, document.getText());
        }

        @Override
        public void fileContentReloaded(@NotNull final VirtualFile file, @NotNull final Document document) {
            if (document.getText().equals(this.texts.remove(document))) {
                this.same++;
            }
        }
    }

    /**
     * Checks typing, undo, saving and a reload.
     *
     * @throws Exception if the IDE cannot answer
     */
    void check() throws Exception {
        final Path path = this.folder.resolve("reloaded.xini");
        final Editor editor = LibraryIdeCheck.openText(this.project, path, TEXT);
        this.check.expect("the server knows the file", LibraryIdeCheck.await(10,
                () -> !LibraryIdeCheck.serverColours(this.project, editor).isEmpty()), path);
        ApplicationManager.getApplication().invokeAndWait(() -> editor.getCaretModel().moveToOffset(TEXT.length()));
        this.expectNone("typing", () -> {
            for (final char key : "b = [1, 2]".toCharArray()) {
                this.type(editor, key);
            }
            this.press(editor, IdeActions.ACTION_EDITOR_ENTER);
            this.press(editor, IdeActions.ACTION_EDITOR_BACKSPACE);
            return null;
        });
        final String typed = text(editor);
        this.check.expect("the keys are typed", typed.contains("b = [1, 2]"), typed);
        this.expectNone("saving", () -> {
            ApplicationManager.getApplication()
                    .invokeAndWait(() -> FileDocumentManager.getInstance().saveAllDocuments());
            return null;
        });
        this.expectNone("undo and redo", () -> {
            ApplicationManager.getApplication().invokeAndWait(() -> {
                final UndoManager undo = UndoManager.getInstance(this.project);
                final FileEditor shown = FileEditorManager.getInstance(this.project).getSelectedEditor();
                while (undo.isUndoAvailable(shown) && !editor.getDocument().getText().equals(TEXT)) {
                    undo.undo(shown);
                }
            });
            this.check.expect("undo takes the keys back", text(editor).equals(TEXT), text(editor));
            ApplicationManager.getApplication().invokeAndWait(() -> UndoManager.getInstance(this.project)
                    .redo(FileEditorManager.getInstance(this.project).getSelectedEditor()));
            return null;
        });
        ApplicationManager.getApplication().invokeAndWait(() -> FileDocumentManager.getInstance().saveAllDocuments());

        final String text = text(editor);
        this.expectNone("a file that changed on the disk", () -> {
            this.reload(editor, path, text + "c = 3\n", 5);
            return null;
        });
        this.check.expect("the change on the disk arrives", text(editor).equals(text + "c = 3\n"), text(editor));
        final long before = this.asked();
        this.reload(editor, path, text + "c = 3\n", 10);
        this.check.expect("a file that is read again without a difference asks once for its messages",
                this.asked() == before + 1, this.asked() - before);
        final long again = this.asked();
        this.reload(editor, path, (text + "c = 3\n").replace("\n", "\r\n"), 15);
        this.check.expect("a file that only got other line ends asks once for its messages",
                this.asked() == again + 1 && text(editor).equals(text + "c = 3\n"), this.asked() - again);
    }

    /**
     * Writes a file as another program does and has the IDE read it.
     *
     * @param editor the editor of the file
     * @param path the file
     * @param text its text
     * @param later seconds by which the time of the file differs from now
     * @throws Exception if the file cannot be written
     */
    private void reload(@NotNull final Editor editor, @NotNull final Path path, @NotNull final String text,
                        final int later) throws Exception {
        Files.writeString(path, text);
        Files.setLastModifiedTime(path, FileTime.fromMillis(System.currentTimeMillis() + later * 1_000L));
        editor.getVirtualFile().refresh(false, false);
    }

    /**
     * Types a character.
     *
     * @param editor the editor
     * @param key the character
     */
    private void type(@NotNull final Editor editor, final char key) {
        ApplicationManager.getApplication().invokeAndWait(() -> TypedAction.getInstance()
                .actionPerformed(editor, key, LibraryIdeCheck.context(this.project, editor)));
    }

    /**
     * Presses a key that runs an action.
     *
     * @param editor the editor
     * @param action the action
     */
    private void press(@NotNull final Editor editor, @NotNull final String action) {
        ApplicationManager.getApplication().invokeAndWait(() -> CommandProcessor.getInstance().executeCommand(
                this.project, () -> EditorActionManager.getInstance().getActionHandler(action).execute(editor,
                        editor.getCaretModel().getCurrentCaret(), LibraryIdeCheck.context(this.project, editor)),
                "Key", null));
    }

    /**
     * Returns how often the plugin asked. The checks do not share a class loader with the plugin.
     *
     * @return number of questions
     * @throws Exception if the plugin has no such service
     */
    private long asked() throws Exception {
        final Class<?> service = LibraryIdeCheck.provider().getClassLoader()
                .loadClass("de.splatgames.aether.xini.intellij.XiniReloadedFiles");
        return (long) service.getMethod("asked").invoke(this.project.getService(service));
    }

    /**
     * Returns the text of an editor.
     *
     * @param editor the editor
     * @return its text
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private static String text(@NotNull final Editor editor) throws Exception {
        return LibraryIdeCheck.read(() -> editor.getDocument().getText());
    }
}
