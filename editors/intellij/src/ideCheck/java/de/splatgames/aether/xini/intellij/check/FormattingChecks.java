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

import com.intellij.CodeStyleBundle;
import com.intellij.codeInsight.actions.ReformatCodeProcessor;
import com.intellij.codeInsight.actions.onSave.FormatOnSaveOptions;
import com.intellij.formatting.service.AsyncDocumentFormattingService;
import com.intellij.formatting.service.StructuredAsyncDocumentFormatting;
import com.intellij.notification.Notification;
import com.intellij.notification.Notifications;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.CommandEvent;
import com.intellij.openapi.command.CommandListener;
import com.intellij.openapi.command.CommandProcessor;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.command.undo.UndoManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.RangeMarker;
import com.intellij.openapi.editor.actionSystem.EditorActionManager;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.progress.CoroutinesKt;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.codeStyle.CodeStyleManager;
import com.intellij.util.messages.MessageBusConnection;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlinx.coroutines.BuildersKt;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/**
 * Checks that Reformat Code lays out a XINI file, or says why not.
 *
 * <p>An IDE without a screen lets the platform wait for the text, so each check runs in the way of an IDE with a
 * screen, except for the one that names the other way.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class FormattingChecks {

    /**
     * Property with which an IDE without a screen formats as one with a screen does.
     */
    @NotNull
    private static final String AS_WITH_SCREEN = "intellij.async.formatting.ignoreHeadless";

    /**
     * A text with wrong indents.
     */
    @NotNull
    private static final String BAD = "#xini 1.1\n#scripts allow\nscript {\nfn a() -> int {\n1\n}\n"
            + "          fn b() -> int {\n   2\n }\n}\nport   =   1\n";

    /**
     * The text as the formatter lays it out.
     */
    @NotNull
    private static final String GOOD = "#xini 1.1\n#scripts allow\nscript {\n    fn a() -> int {\n        1\n    }\n"
            + "    fn b() -> int {\n        2\n    }\n}\nport = 1\n";

    /**
     * Name of the platform's step before a commit.
     */
    @NotNull
    private static final String BEFORE_COMMIT = CodeStyleBundle.message("process.reformat.code.before.commit");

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
    FormattingChecks(@NotNull final LibraryIdeCheck check, @NotNull final Project project,
                     @NotNull final Path folder) {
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
        System.setProperty(AS_WITH_SCREEN, "true");
        try {
            this.checkWhole();
            this.checkLastLine();
            this.checkSelection();
            this.checkMistakes();
            this.checkIndents();
            this.checkWaiting();
            this.checkSaving();
            this.checkCommit();
        } finally {
            System.clearProperty(AS_WITH_SCREEN);
        }
        final Editor editor = this.open("headless.xini", BAD);
        this.reformat(editor);
        this.expectText("the platform that waits gets the text", editor, GOOD);
        this.checkBackspace();
    }

    /**
     * Checks a file without a server that knows it: the server starts and the text is formatted.
     *
     * @throws Exception if the IDE cannot answer
     */
    void checkWithoutServer() throws Exception {
        System.setProperty(AS_WITH_SCREEN, "true");
        try {
            final Editor editor = this.open("late.xini", BAD);
            this.stopServer(editor);
            this.reformat(editor);
            this.expectText("formatting starts a server that does not run", editor, GOOD);

            final Editor twice = this.open("twice.xini", BAD);
            this.stopServer(twice);
            this.reformat(twice);
            ApplicationManager.getApplication().invokeAndWait(() -> this.act(twice));
            this.expectText("asking twice while the server starts formats once", twice, GOOD);
            this.check.expect("asking twice while the server starts names no edit", !LibraryIdeCheck.await(2,
                    () -> !RecordedHints.ERRORS.isEmpty()), RecordedHints.ERRORS);

            final Editor typed = this.open("typed.xini", BAD);
            this.stopServer(typed);
            this.reformat(typed);
            ApplicationManager.getApplication().invokeAndWait(() -> WriteCommandAction.runWriteCommandAction(
                    this.project, () -> typed.getDocument().insertString(BAD.length(), "late = 2\n")));
            this.expectHint("an edit while the server starts is named", RecordedHints.ERRORS,
                    "Not formatted: the text changed in the meantime");
            this.expectText("an edit while the server starts stays", typed, BAD + "late = 2\n");

            final Editor saved = this.open("saved-late.xini", GOOD);
            this.stopServer(saved);
            this.onSave(() -> this.save(saved, BAD, GOOD, "a save starts a server that does not run"));

            final Editor committed = this.open("committed-late.xini", BAD);
            this.stopServer(committed);
            this.commit(List.of(committed.getVirtualFile()));
            this.expectNow("a commit starts a server that does not run", committed.getVirtualFile(), GOOD);

            final Editor edited = this.open("commit-edited.xini", BAD);
            this.stopServer(edited);
            this.checkEditedCommit(edited);
        } finally {
            System.clearProperty(AS_WITH_SCREEN);
        }
    }

    /**
     * Checks a whole file with the caret, a mark, the messages and undo.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkWhole() throws Exception {
        final Editor editor = this.open("whole.xini", BAD);
        final Document document = editor.getDocument();
        final RangeMarker[] mark = new RangeMarker[1];
        ApplicationManager.getApplication().invokeAndWait(() -> {
            editor.getCaretModel().moveToOffset(BAD.indexOf("fn b") + 3);
            mark[0] = document.createRangeMarker(BAD.indexOf("fn a"), BAD.indexOf("fn a") + 4);
        });
        this.reformat(editor);
        this.expectText("a whole file is formatted", editor, GOOD);
        final int caret = LibraryIdeCheck.read(() -> editor.getCaretModel().getOffset());
        this.check.expect("the caret stays at its text", caret == GOOD.indexOf("fn b") + 3, caret);
        this.check.expect("a mark stays at its text", mark[0].isValid()
                && mark[0].getStartOffset() == GOOD.indexOf("fn a")
                && mark[0].getEndOffset() == GOOD.indexOf("fn a") + 4, mark[0]);
        this.check.expect("a change needs no message", RecordedHints.VISIBLE.isEmpty()
                && RecordedHints.ERRORS.isEmpty(), RecordedHints.VISIBLE + " " + RecordedHints.ERRORS);

        this.reformat(editor);
        this.expectHint("a file with the right layout says so", RecordedHints.VISIBLE, "The layout is already right");

        ApplicationManager.getApplication().invokeAndWait(() -> UndoManager.getInstance(this.project)
                .undo(FileEditorManager.getInstance(this.project).getSelectedEditor()));
        this.expectText("one undo takes the formatting back", editor, BAD);
    }

    /**
     * Checks that a text ends with one line end afterwards.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkLastLine() throws Exception {
        final Editor missing = this.open("missing-end.xini", "#xini 1.1\nk = 1");
        this.reformat(missing);
        this.expectText("a missing last line end is added", missing, "#xini 1.1\nk = 1\n");
        final Editor many = this.open("many-ends.xini", "#xini 1.1\nk = 1\n\n\n");
        this.reformat(many);
        this.expectText("empty lines at the end are removed", many, "#xini 1.1\nk = 1\n");
    }

    /**
     * Checks that Backspace brings a brace back to its line as in a Java file of the same shape.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkBackspace() throws Exception {
        final String java = "class Back {\n    int f()\n        {\n        return 1;\n    }\n}\n";
        final String xini = "script {\n    fn f() -> int\n        {\n        1\n    }\n}\n";
        for (final String text : List.of(java, xini)) {
            final Editor editor = this.open(text.equals(java) ? "Back.java" : "back.xini", text);
            final int brace = text.indexOf("        {");
            ApplicationManager.getApplication().invokeAndWait(
                    () -> editor.getCaretModel().moveToOffset(brace + "        ".length()));
            this.backspace(editor);
            this.expectText("Backspace goes back to the line above in " + editor.getVirtualFile().getName(), editor,
                    text.replace("\n        {", "\n    {"));
            this.backspace(editor);
            this.expectText("Backspace joins the brace in " + editor.getVirtualFile().getName(), editor,
                    text.replace("\n        {", " {"));
        }
    }

    /**
     * Presses Backspace.
     *
     * @param editor the editor
     */
    private void backspace(@NotNull final Editor editor) {
        final DataContext context = LibraryIdeCheck.context(this.project, editor);
        ApplicationManager.getApplication().invokeAndWait(() -> CommandProcessor.getInstance().executeCommand(
                this.project, () -> EditorActionManager.getInstance()
                        .getActionHandler(IdeActions.ACTION_EDITOR_BACKSPACE)
                        .execute(editor, editor.getCaretModel().getCurrentCaret(), context), "Backspace", null));
    }

    /**
     * Checks that only the selected lines change.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkSelection() throws Exception {
        final Editor editor = this.open("part.xini", BAD);
        final int start = BAD.indexOf("          fn b");
        ApplicationManager.getApplication().invokeAndWait(
                () -> editor.getSelectionModel().setSelection(start, BAD.indexOf(" }\n}\nport")));
        this.reformat(editor);
        this.expectText("only the selected lines are formatted", editor,
                "#xini 1.1\n#scripts allow\nscript {\nfn a() -> int {\n1\n}\n"
                        + "    fn b() -> int {\n        2\n }\n}\nport   =   1\n");
    }

    /**
     * Checks that a syntax error is named and that the healthy parts are formatted.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkMistakes() throws Exception {
        // Nothing but the list without its bracket has another layout, and that stays.
        final String broken = "#xini 1.1\nport = [1   2\nz = 3\n";
        final Editor editor = this.open("broken.xini", broken);
        this.reformat(editor);
        this.expectHint("a syntax error is named", RecordedHints.ERRORS, "Not formatted: line 2 has a syntax error");
        this.check.expect("nothing claims that a broken file is formatted", RecordedHints.VISIBLE.isEmpty(),
                RecordedHints.VISIBLE);
        this.expectText("a broken file stays as it is", editor, broken);

        final Editor beside = this.open("beside.xini", "#xini 1.1\nport   =   [1   2\nz   =   3\n");
        this.reformat(beside);
        this.expectText("only the list without its bracket keeps its layout", beside,
                "#xini 1.1\nport = [1   2\nz = 3\n");
        this.expectHint("the line of the list is named", RecordedHints.ERRORS,
                "Formatted only in part: line 2 has a syntax error");

        final Editor mixed = this.open("mixed.xini", "#xini 1.1\n[a]\nx   =   1\n[b]\ny   =   [1   2\nz   =   3\n");
        this.reformat(mixed);
        this.expectText("the healthy parts of all sections are formatted", mixed,
                "#xini 1.1\n[a]\nx = 1\n[b]\ny = [1   2\nz = 3\n");
        this.expectHint("the broken list is named", RecordedHints.ERRORS,
                "Formatted only in part: line 5 has a syntax error");
    }

    /**
     * Checks the indentation of {@code .editorconfig}.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkIndents() throws Exception {
        final Path two = Files.createDirectories(this.folder.resolve("two"));
        Files.writeString(two.resolve(".editorconfig"),
                "root = true\n[*.xini]\nindent_style = space\nindent_size = 2\n");
        LocalFileSystem.getInstance().refreshAndFindFileByNioFile(two.resolve(".editorconfig"));
        final Editor narrow = this.open("two/narrow.xini", BAD);
        this.reformat(narrow);
        this.expectText("the width of .editorconfig is used", narrow, GOOD.replace("    ", "  "));

        final Path tabs = Files.createDirectories(this.folder.resolve("tabs"));
        Files.writeString(tabs.resolve(".editorconfig"), "root = true\n[*.xini]\nindent_style = tab\n");
        LocalFileSystem.getInstance().refreshAndFindFileByNioFile(tabs.resolve(".editorconfig"));
        final Editor tabbed = this.open("tabs/tabbed.xini", BAD);
        this.reformat(tabbed);
        this.expectText("the tabs of .editorconfig are used", tabbed, GOOD.replace("    ", "\t"));
    }

    /**
     * Checks a closed file and the way before a commit, in which the platform waits for the text.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkWaiting() throws Exception {
        final Path path = this.folder.resolve("closed.xini");
        Files.writeString(path, BAD);
        final VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path);
        final Document document = LibraryIdeCheck.read(() -> FileDocumentManager.getInstance().getDocument(file));
        document.putUserData(AsyncDocumentFormattingService.FORMAT_DOCUMENT_SYNCHRONOUSLY, true);
        ApplicationManager.getApplication().invokeAndWait(() -> WriteCommandAction.runWriteCommandAction(this.project,
                () -> {
                    final PsiFile text = PsiDocumentManager.getInstance(this.project).getPsiFile(document);
                    CodeStyleManager.getInstance(this.project).reformat(text);
                }));
        this.check.expect("a closed file is formatted while the platform waits", document.getText().equals(GOOD),
                document.getText());
    }

    /**
     * Checks a save that formats, as the settings under Actions on Save switch it on.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkSaving() throws Exception {
        this.onSave(() -> {
            this.save(this.open("saved.xini", "#xini 1.1\n"), BAD, GOOD, "a save formats the file");
            this.save(this.open("saved-broken.xini", "#xini 1.1\n"), "#xini 1.1\nport   =   [1   2\nz   =   3\n",
                    "#xini 1.1\nport = [1   2\nz = 3\n", "a save keeps a list without its bracket");
        });
    }

    /**
     * Runs a check while a save formats.
     *
     * @param check the check
     * @throws Exception if the check fails to run
     */
    private void onSave(@NotNull final CheckClock.Step check) throws Exception {
        final FormatOnSaveOptions options = FormatOnSaveOptions.getInstance(this.project);
        options.setRunOnSaveEnabled(true);
        try {
            check.run();
        } finally {
            options.setRunOnSaveEnabled(false);
        }
    }

    /**
     * Changes the text of a file, saves everything and expects the text on the disk.
     *
     * @param editor the editor of the file
     * @param text the new text
     * @param expected the text after the save
     * @param expectation what is checked
     * @throws Exception if the IDE cannot answer
     */
    private void save(@NotNull final Editor editor, @NotNull final String text, @NotNull final String expected,
                      @NotNull final String expectation) throws Exception {
        final Path path = editor.getVirtualFile().toNioPath();
        RecordedHints.ERRORS.clear();
        RecordedHints.VISIBLE.clear();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            WriteCommandAction.runWriteCommandAction(this.project, () -> editor.getDocument().setText(text));
            FileDocumentManager.getInstance().saveAllDocuments();
        });
        this.check.expect(expectation, LibraryIdeCheck.await(20, () -> Files.readString(path).equals(expected)),
                Files.readString(path));
        this.check.expect(expectation + " without a message", RecordedHints.ERRORS.isEmpty()
                && RecordedHints.VISIBLE.isEmpty(), RecordedHints.ERRORS + " " + RecordedHints.VISIBLE);
    }

    /**
     * Checks that the files of a commit are formatted before the commit takes their text.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkCommit() throws Exception {
        final String broken = "#xini 1.1\nport   =   [1   2\nz   =   3\n";
        final Path path = this.folder.resolve("commit-closed.xini");
        Files.writeString(path, BAD);
        final VirtualFile first = this.open("commit-first.xini", BAD).getVirtualFile();
        final VirtualFile second = this.open("commit-broken.xini", broken).getVirtualFile();
        final VirtualFile closed = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path);
        final List<String> shown = this.commit(List.of(first, second, closed));
        // The notifications name the reason when the server's answer was not taken.
        final String formatted = LibraryIdeCheck.read(
                () -> FileDocumentManager.getInstance().getDocument(first).getText());
        this.check.expect("a commit formats an open file first", GOOD.equals(formatted), formatted + " " + shown);
        this.expectNow("a commit keeps a list without its bracket", second, "#xini 1.1\nport = [1   2\nz = 3\n");
        this.expectNow("a commit formats a closed file first", closed, GOOD);
        this.check.expect("a commit names the file that is formatted only in part", LibraryIdeCheck.await(5,
                () -> shown.size() == 1 && shown.getFirst()
                        .startsWith("'commit-broken.xini' is formatted only in part: ")), shown);
    }

    /**
     * Checks that a commit names a file that somebody changed while it was formatted.
     *
     * @param editor editor of the file, for which no server runs
     * @throws Exception if the IDE cannot answer
     */
    private void checkEditedCommit(@NotNull final Editor editor) throws Exception {
        final MessageBusConnection connection = ApplicationManager.getApplication().getMessageBus().connect();
        connection.subscribe(CommandListener.TOPIC, new CommandListener() {
            /**
             * Changes the text once the step before the commit has asked for the layout.
             *
             * @param event the end of a command
             */
            @Override
            public void commandFinished(@NotNull final CommandEvent event) {
                if (BEFORE_COMMIT.equals(event.getCommandName())) {
                    connection.disconnect();
                    ApplicationManager.getApplication().invokeLater(() -> WriteCommandAction.runWriteCommandAction(
                            FormattingChecks.this.project,
                            () -> editor.getDocument().insertString(BAD.length(), "late = 2\n")));
                }
            }
        });
        final List<String> shown = this.commit(List.of(editor.getVirtualFile()));
        this.expectNow("an edit during a commit stays", editor.getVirtualFile(), BAD + "late = 2\n");
        this.check.expect("a commit names the file that changed meanwhile", LibraryIdeCheck.await(5,
                () -> shown.equals(List.of("'commit-edited.xini' is not formatted: The text changed in the meantime"))),
                shown);
    }

    /**
     * Formats files with the calls of the platform's step before a commit, and waits for the end as the commit does.
     *
     * <p>The commit formats only changed lines. The project of the check has no version control that could name them, so
     * all lines count here.
     *
     * @param files the files
     * @return title and text of the notifications, also of later ones
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private List<String> commit(@NotNull final List<VirtualFile> files) throws Exception {
        final PsiFile[] texts = LibraryIdeCheck.read(() -> files.stream()
                .map(file -> PsiManager.getInstance(this.project).findFile(file)).toArray(PsiFile[]::new));
        final ReformatCodeProcessor step =
                new ReformatCodeProcessor(this.project, texts, BEFORE_COMMIT, null, false);
        final List<String> shown = this.record();
        final CompletableFuture<Object> end = new CompletableFuture<>();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                end.complete(BuildersKt.runBlocking(EmptyCoroutineContext.INSTANCE, (scope, next) ->
                        StructuredAsyncDocumentFormatting.structuredAsyncDocumentFormattingScope((inner, then) ->
                                CoroutinesKt.coroutineToIndicator(step::processFilesUnderProgress, then), next)));
            } catch (final Throwable failure) {
                end.completeExceptionally(failure);
            }
        });
        end.get(30, TimeUnit.SECONDS);
        return shown;
    }

    /**
     * Records the notifications of the IDE until the project closes.
     *
     * @return title and text of each one
     */
    @NotNull
    private List<String> record() {
        final List<String> shown = new CopyOnWriteArrayList<>();
        this.project.getMessageBus().connect().subscribe(Notifications.TOPIC, new Notifications() {
            /**
             * Records a notification.
             *
             * @param message the notification
             */
            @Override
            public void notify(@NotNull final Notification message) {
                shown.add(StringUtil.unescapeXmlEntities(message.getTitle() + ": " + message.getContent()));
            }
        });
        return shown;
    }

    /**
     * Expects the text of a file without any wait.
     *
     * @param expectation what is checked
     * @param file the file
     * @param text the text
     * @throws Exception if the IDE cannot answer
     */
    private void expectNow(@NotNull final String expectation, @NotNull final VirtualFile file,
                           @NotNull final String text) throws Exception {
        final String now = LibraryIdeCheck.read(() -> FileDocumentManager.getInstance().getDocument(file).getText());
        this.check.expect(expectation, now.equals(text), now);
    }

    /**
     * Opens a file.
     *
     * @param name name of the file
     * @param text its text
     * @return the editor
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private Editor open(@NotNull final String name, @NotNull final String text) throws Exception {
        return LibraryIdeCheck.openText(this.project, this.folder.resolve(name), text);
    }

    /**
     * Stops the server once it knows a file.
     *
     * <p>The platform logs an error when a server ends while a file is on its way to it.
     *
     * @param editor the editor of the file
     * @throws Exception if the IDE cannot answer
     */
    private void stopServer(@NotNull final Editor editor) throws Exception {
        this.check.client(this.project);
        this.check.expect("the server knows the file", LibraryIdeCheck.await(10,
                () -> !LibraryIdeCheck.serverColours(this.project, editor).isEmpty()), editor.getVirtualFile());
        this.check.stopServer(this.project);
    }

    /**
     * Forgets the messages and runs Reformat Code as its keys do.
     *
     * @param editor the editor
     */
    private void reformat(@NotNull final Editor editor) {
        RecordedHints.ERRORS.clear();
        RecordedHints.VISIBLE.clear();
        ApplicationManager.getApplication().invokeAndWait(() -> this.act(editor));
    }

    /**
     * Runs Reformat Code.
     *
     * @param editor the editor
     */
    private void act(@NotNull final Editor editor) {
        final AnAction action = ActionManager.getInstance().getAction("ReformatCode");
        ActionUtil.performAction(action, AnActionEvent.createEvent(action,
                LibraryIdeCheck.context(this.project, editor), null, ActionPlaces.KEYBOARD_SHORTCUT,
                ActionUiKind.NONE, null));
    }

    /**
     * Expects a text in an editor within some seconds.
     *
     * @param expectation what is checked
     * @param editor the editor
     * @param text the text
     * @throws Exception if the IDE cannot answer
     */
    private void expectText(@NotNull final String expectation, @NotNull final Editor editor,
                            @NotNull final String text) throws Exception {
        this.check.expect(expectation, LibraryIdeCheck.await(10,
                () -> LibraryIdeCheck.read(() -> editor.getDocument().getText()).equals(text)),
                LibraryIdeCheck.read(() -> editor.getDocument().getText())
                        + RecordedHints.ERRORS + RecordedHints.VISIBLE);
    }

    /**
     * Expects one message within some seconds.
     *
     * @param expectation what is checked
     * @param messages the messages of one kind
     * @param message the only one
     * @throws Exception if the IDE cannot answer
     */
    private void expectHint(@NotNull final String expectation, @NotNull final List<String> messages,
                            @NotNull final String message) throws Exception {
        this.check.expect(expectation, LibraryIdeCheck.await(10, () -> messages.equals(List.of(message))),
                RecordedHints.ERRORS + " " + RecordedHints.VISIBLE);
    }
}
