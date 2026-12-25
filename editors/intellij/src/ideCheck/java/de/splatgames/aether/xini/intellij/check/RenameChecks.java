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

import com.intellij.codeInsight.template.impl.TemplateManagerImpl;
import com.intellij.codeInsight.template.impl.TemplateState;
import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.actionSystem.impl.Utils;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.undo.UndoManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.actionSystem.TypedAction;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.keymap.KeymapManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.TestDialog;
import com.intellij.openapi.ui.TestDialogManager;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.LspClientManager;
import com.intellij.platform.lsp.api.LspIntegrationProvider;
import org.jetbrains.annotations.NotNull;

import javax.swing.KeyStroke;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Checks Rename: from the action over the typed name to the changed files.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class RenameChecks {

    /**
     * A file with a function, a use of it and names that cannot change.
     */
    @NotNull
    private static final String BASE = "#xini 1.1\n#module base\n#scripts allow\nscript {\n"
            + "    pub fn spawn() -> int { 1 }\n    fn twice() -> int { spawn() + max(1, 2) }\n"
            + "    fn hidden() -> int { 3 }\n}\n#if false\nk = ${ hidden() }\n#endif\n";

    /**
     * A file that uses the function of the other one.
     */
    @NotNull
    private static final String USER = "#xini 1.1\n#include 'base.xini'\n#scripts allow\na = ${ base::spawn() }\n";

    /**
     * A file with a function that a file elsewhere uses too.
     */
    @NotNull
    private static final String NEAR =
            "#xini 1.1\n#module near\n#scripts allow\nscript {\n    pub fn spawn() -> int { 1 }\n}\n";

    /**
     * Action that ends the input of a name. The key Enter runs it while the IDE waits for one.
     */
    @NotNull
    private static final String NEXT = "NextTemplateVariable";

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
    RenameChecks(@NotNull final LibraryIdeCheck check, @NotNull final Project project, @NotNull final Path folder) {
        this.check = check;
        this.project = project;
        this.folder = folder;
    }

    /**
     * Runs the checks.
     *
     * @throws Exception if the IDE cannot answer
     */
    void check() throws Exception {
        final Path user = this.folder.resolve("user.xini");
        Files.writeString(user, USER);
        final VirtualFile closed = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(user);
        final Editor editor = LibraryIdeCheck.openText(this.project, this.folder.resolve("base.xini"), BASE);
        LibraryIdeCheck.await(10, () -> !LibraryIdeCheck.serverColours(this.project, editor).isEmpty());

        final List<String> enter = List.of(KeymapManager.getInstance().getActiveKeymap()
                .getActionIds(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0)));
        this.check.expect("Enter ends the input of a name", enter.contains(NEXT), enter);

        final int declared = BASE.indexOf("spawn");
        final int used = BASE.lastIndexOf("spawn");
        for (final int at : new int[] {declared, declared + 2, declared + 5, used, used + 2, used + 5}) {
            this.checkRename(editor, closed, at);
        }
        this.checkEscape(editor, closed);
        this.checkRefusals(editor);
        this.checkUnreachable();
    }

    /**
     * Checks that a rename without a server, or while it starts, says so and changes nothing.
     *
     * @throws Exception if the IDE cannot answer
     */
    void checkWithoutServer() throws Exception {
        final Editor editor = LibraryIdeCheck.openText(this.project, this.folder.resolve("unserved.xini"), NEAR);
        this.check.client(this.project);
        LibraryIdeCheck.await(10, () -> !LibraryIdeCheck.serverColours(this.project, editor).isEmpty());
        final Class<? extends LspIntegrationProvider> provider = LibraryIdeCheck.provider();
        for (final boolean starting : new boolean[] {false, true}) {
            this.check.stopServer(this.project);
            RecordedHints.ERRORS.clear();
            this.rename(editor, NEAR.indexOf("spawn") + 1, () -> {
                if (starting) {
                    LspClientManager.getInstance(this.project).startClientsIfNeeded(provider);
                }
            });
            this.expectError(starting ? "a starting server" : "a stopped server",
                    "The XINI language server is not ready. Rename again in a moment.");
            this.check.expect("no name is typed without a server", !isTyping(editor), text(editor));
        }
    }

    /**
     * Checks that Escape takes a half-typed name back in every file.
     *
     * @param editor editor with the declaration
     * @param closed file that no editor shows
     * @throws Exception if the IDE cannot answer
     */
    private void checkEscape(@NotNull final Editor editor, @NotNull final VirtualFile closed) throws Exception {
        if (this.start(editor, BASE.indexOf("spawn") + 1, " before Escape")) {
            this.type(editor, "launch");
            this.run(editor, IdeActions.ACTION_EDITOR_ESCAPE);
            this.check.expect("Escape takes the typed name back",
                    LibraryIdeCheck.await(5, () -> text(editor).equals(BASE)), text(editor));
            this.check.expect("Escape ends the input of a name", !isTyping(editor), text(editor));
            this.check.expect("Escape leaves the closed file", text(closed).equals(USER), text(closed));
        }
    }

    /**
     * Checks that a rename changes nothing when one of the files with the name cannot be changed, and says which.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkUnreachable() throws Exception {
        final Path excluded = Files.createDirectories(this.folder.resolveSibling("excluded"));
        this.checkUnreachable("near.xini", excluded.resolve("far.xini"), "../rename/near.xini",
                "The file 'far.xini' is in an excluded folder.");
        this.checkUnreachable("free.xini", this.folder.resolve("locked.xini"), "free.xini",
                "The file 'locked.xini' is read-only.");
    }

    /**
     * Checks a rename that would also change one other file.
     *
     * @param name name of the file with the declaration
     * @param user the other file, which uses the name
     * @param include how the other file names the first one
     * @param reason start of the message
     * @throws Exception if the IDE cannot answer
     */
    private void checkUnreachable(@NotNull final String name, @NotNull final Path user, @NotNull final String include,
                                  @NotNull final String reason) throws Exception {
        final String text = "#xini 1.1\n#include '" + include + "'\n#scripts allow\na = ${ near::spawn() }\n";
        Files.writeString(user, text);
        final boolean locked = user.getFileName().toString().equals("locked.xini");
        if (locked) {
            this.check.expect("the file is read-only", user.toFile().setReadOnly(), user);
        }
        LocalFileSystem.getInstance().refreshAndFindFileByNioFile(user);
        final Editor editor = LibraryIdeCheck.openText(this.project, this.folder.resolve(name), NEAR);
        LibraryIdeCheck.await(10, () -> !LibraryIdeCheck.serverColours(this.project, editor).isEmpty());
        this.rename(editor, NEAR.indexOf("spawn") + 1);
        this.expectError("the other file " + user.getFileName(),
                reason + " It has this name too, so nothing was renamed.");
        final boolean typing = isTyping(editor);
        this.check.expect("no name is typed when " + user.getFileName() + " cannot change", !typing, text(editor));
        if (typing) {
            this.run(editor, IdeActions.ACTION_EDITOR_ESCAPE);
        }
        this.check.expect("nothing changes when " + user.getFileName() + " cannot",
                text(editor).equals(NEAR) && Files.readString(user).equals(text), text(editor));
    }

    /**
     * Renames the function from one place and takes it back.
     *
     * @param editor editor with the declaration
     * @param closed file that no editor shows
     * @param at place of the caret
     * @throws Exception if the IDE cannot answer
     */
    private void checkRename(@NotNull final Editor editor, @NotNull final VirtualFile closed, final int at)
            throws Exception {
        final String where = " from " + at;
        if (!this.start(editor, at, where)) {
            return;
        }
        this.type(editor, "launch");
        this.run(editor, NEXT);
        final String base = BASE.replace("spawn", "launch");
        final String user = USER.replace("spawn", "launch");
        this.check.expect("rename changes the open file" + where,
                LibraryIdeCheck.await(10, () -> text(editor).equals(base)), text(editor));
        this.check.expect("rename changes the closed file" + where,
                LibraryIdeCheck.await(10, () -> text(closed).equals(user)), text(closed));
        // An undo in several files asks first, as it does in Java.
        final List<String> asked = new ArrayList<>();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            final TestDialog before = TestDialogManager.setTestDialog((@NotNull final String question) -> {
                asked.add(question);
                return Messages.OK;
            });
            try {
                UndoManager.getInstance(this.project)
                        .undo(FileEditorManager.getInstance(this.project).getSelectedEditor());
            } finally {
                TestDialogManager.setTestDialog(before);
            }
        });
        this.check.expect("the undo asks once" + where, asked.equals(List.of("Undo Renaming spawn?")), asked);
        this.check.expect("one undo takes the open file back" + where, text(editor).equals(BASE), text(editor));
        this.check.expect("one undo takes the closed file back" + where, text(closed).equals(USER), text(closed));
        this.check.expect("rename shows no error" + where, RecordedHints.ERRORS.isEmpty(), RecordedHints.ERRORS);
        RecordedHints.ERRORS.clear();
    }

    /**
     * Checks that the reason is shown when the server renames nothing.
     *
     * @param editor editor with the names
     * @throws Exception if the IDE cannot answer
     */
    private void checkRefusals(@NotNull final Editor editor) throws Exception {
        this.rename(editor, BASE.indexOf("max") + 1);
        this.expectError("a name of the library", "belongs to the standard library and cannot be renamed.");
        this.check.expect("no name is typed for a name of the library", !isTyping(editor), text(editor));

        if (this.start(editor, BASE.indexOf("hidden") + 1, " of a name in an inactive branch")) {
            this.type(editor, "shown");
            this.run(editor, NEXT);
            this.expectError("a name in an inactive branch", "not active");
            this.check.expect("a refused rename changes nothing", text(editor).equals(BASE), text(editor));
        }
        if (this.start(editor, BASE.indexOf("spawn") + 1, " to a word of the language")) {
            this.type(editor, "match");
            this.run(editor, NEXT);
            this.expectError("a word of the language", "`match` is a word of the language and cannot be a name.");
            this.check.expect("a wrong name changes nothing", text(editor).equals(BASE), text(editor));
        }
    }

    /**
     * Checks that a message with a text was shown, and forgets it.
     *
     * @param what what was refused
     * @param part part of the message
     * @throws Exception if the IDE cannot answer
     */
    private void expectError(@NotNull final String what, @NotNull final String part) throws Exception {
        this.check.expect("the reason is shown for " + what, LibraryIdeCheck.await(5,
                () -> RecordedHints.ERRORS.stream().anyMatch(text -> text.contains(part))), RecordedHints.ERRORS);
        LibraryIdeCheck.say("shown for " + what + ": " + RecordedHints.ERRORS);
        RecordedHints.ERRORS.clear();
    }

    /**
     * Starts Rename and checks that the editor waits for a name.
     *
     * @param editor the editor
     * @param at place of the caret
     * @param where end of the message
     * @return whether it waits
     * @throws Exception if the IDE cannot answer
     */
    private boolean start(@NotNull final Editor editor, final int at, @NotNull final String where) throws Exception {
        this.rename(editor, at);
        final boolean typing = isTyping(editor);
        this.check.expect("rename asks for the new name" + where, typing, RecordedHints.ERRORS);
        return typing;
    }

    /**
     * Runs Rename where it is enabled.
     *
     * @param editor the editor
     * @param at place of the caret
     * @throws Exception if the IDE cannot answer
     */
    private void rename(@NotNull final Editor editor, final int at) throws Exception {
        this.rename(editor, at, () -> { });
    }

    /**
     * Runs Rename where it is enabled, directly after something else.
     *
     * @param editor the editor
     * @param at place of the caret
     * @param before runs before the action without a pause
     * @throws Exception if the IDE cannot answer
     */
    private void rename(@NotNull final Editor editor, final int at, @NotNull final Runnable before)
            throws Exception {
        ApplicationManager.getApplication().invokeAndWait(() -> editor.getCaretModel().moveToOffset(at));
        run(this.check, this.project, editor, IdeActions.ACTION_RENAME, before);
    }

    /**
     * Runs an action with what the editor itself says about its content. The project comes from the window of the IDE,
     * which does not exist here.
     *
     * @param editor the editor
     * @param id name of the action
     * @throws Exception if the IDE cannot answer
     */
    private void run(@NotNull final Editor editor, @NotNull final String id) throws Exception {
        run(this.check, this.project, editor, id, () -> { });
    }

    /**
     * Runs an action directly after something else.
     *
     * @param check where the outcome goes
     * @param project project of the file
     * @param editor the editor
     * @param id name of the action
     * @param before runs before the action without a pause
     * @throws Exception if the IDE cannot answer
     */
    static void run(@NotNull final LibraryIdeCheck check, @NotNull final Project project,
                    @NotNull final Editor editor, @NotNull final String id, @NotNull final Runnable before)
            throws Exception {
        final AnAction action = ActionManager.getInstance().getAction(id);
        final AnActionEvent[] event = new AnActionEvent[1];
        ApplicationManager.getApplication().invokeAndWait(() -> event[0] = AnActionEvent.createEvent(action,
                Utils.createAsyncDataContext(SimpleDataContext.builder()
                        .setParent(DataManager.getInstance().getDataContext(editor.getContentComponent()))
                        .add(CommonDataKeys.PROJECT, project).build()),
                null, ActionPlaces.KEYBOARD_SHORTCUT, ActionUiKind.NONE, null));
        // The IDE asks in the background whether an action is enabled, where it may read the file.
        LibraryIdeCheck.read(() -> ActionUtil.updateAction(action, event[0]));
        check.expect(id + " is enabled", event[0].getPresentation().isEnabled(), text(editor));
        ApplicationManager.getApplication().invokeAndWait(() -> {
            before.run();
            ActionUtil.performAction(action, event[0]);
        });
    }

    /**
     * Types a text.
     *
     * @param editor the editor
     * @param text the text
     */
    private void type(@NotNull final Editor editor, @NotNull final String text) {
        for (final char typed : text.toCharArray()) {
            ApplicationManager.getApplication().invokeAndWait(() -> TypedAction.getInstance()
                    .actionPerformed(editor, typed, LibraryIdeCheck.context(this.project, editor)));
        }
    }

    /**
     * Reports whether the editor waits for a name.
     *
     * @param editor the editor
     * @return whether it does
     */
    private static boolean isTyping(@NotNull final Editor editor) {
        final boolean[] typing = new boolean[1];
        ApplicationManager.getApplication().invokeAndWait(() -> {
            final TemplateState state = TemplateManagerImpl.getTemplateState(editor);
            typing[0] = state != null && !state.isFinished();
        });
        return typing[0];
    }

    /**
     * Returns the text of an editor.
     *
     * @param editor the editor
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final Editor editor) {
        return editor.getDocument().getImmutableCharSequence().toString();
    }

    /**
     * Returns the text of a file with changes that are not saved yet.
     *
     * @param file the file
     * @return the text
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private static String text(@NotNull final VirtualFile file) throws Exception {
        return LibraryIdeCheck.read(
                () -> String.valueOf(FileDocumentManager.getInstance().getDocument(file).getImmutableCharSequence()));
    }
}
