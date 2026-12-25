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
import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.daemon.impl.ShowIntentionsPass;
import com.intellij.codeInsight.daemon.impl.tooltips.TooltipActionProvider;
import com.intellij.codeInsight.intention.impl.CachedIntentions;
import com.intellij.codeInsight.intention.impl.IntentionActionWithTextCaching;
import com.intellij.codeInsight.intention.impl.ShowIntentionActionsHandler;
import com.intellij.codeInsight.generation.surroundWith.SurroundWithHandler;
import com.intellij.ide.DataManager;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.command.undo.UndoManager;
import com.intellij.openapi.editor.CaretState;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.LogicalPosition;
import com.intellij.openapi.editor.ex.TooltipAction;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Checks the quick fixes of the language server the way a user reaches them.
 *
 * <p>In all texts of the checks, {@code |} is a caret.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class QuickFixChecks {

    /**
     * Longest wait for one answer, in seconds.
     */
    private static final int WAIT = 8 * LibraryIdeCheck.PATIENCE;

    /**
     * Title of the action for the whole file.
     */
    @NotNull
    private static final String FIX_ALL = "Apply all safe fixes";

    /**
     * Title of the fix that asks for script execution.
     */
    @NotNull
    private static final String ALLOW =
            "Request script execution with '#scripts allow' (the host must still grant it)";

    /**
     * First lines of a file with scripts.
     */
    @NotNull
    private static final String HEAD = "#xini 1.1\n#scripts allow\n";

    /**
     * Declares a function that takes a {@code long}.
     */
    @NotNull
    private static final String WIDE = HEAD + "script { fn wide(x: long) -> long = x; }\nn: int = 3\n";

    /**
     * Declares an enum.
     */
    @NotNull
    private static final String MODE = HEAD + "script {\n    enum Mode { Fast, Slow }\n    fn mode(m: Mode) -> int = ";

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
     * @param folder folder with the files {@code parts/keys.xini} and {@code parts/world.xini}
     */
    QuickFixChecks(@NotNull final LibraryIdeCheck check, @NotNull final Project project, @NotNull final Path folder) {
        this.check = check;
        this.project = project;
        this.folder = folder;
    }

    /**
     * Runs the checks.
     *
     * @param library a file of the library
     * @throws Exception if the IDE cannot answer
     */
    void check(@NotNull final VirtualFile library) throws Exception {
        final long start = System.nanoTime();
        this.checkShownOnce();
        this.checkFixes();
        this.checkSelected();
        this.checkSurround();
        this.checkInline();
        this.checkPlaces();
        this.checkLists();
        this.checkEditInBetween();
        this.checkSameText();
        this.checkFiles(library);
        LibraryIdeCheck.say("the quick fixes took " + (System.nanoTime() - start) / 1_000_000 + " ms");
    }

    /**
     * Checks that each mistake of an included file is shown once while the file that includes it is open as well.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkShownOnce() throws Exception {
        Files.writeString(this.folder.resolve("parts/below.xini"), HEAD + "open x = ${ 1 }\n");
        // The first mistake is a key that the file below makes a script. The last line has two.
        final String middle = "#xini 1.1\n#include 'below.xini'\nx = 2\ny 5\n";
        Files.writeString(this.folder.resolve("parts/middle.xini"), middle);
        final Editor above = this.open("above.xini", "|#xini 1.1\n#include 'parts/middle.xini'\n");
        final Editor included = this.open("parts/middle.xini", "|" + middle);
        final boolean shown = LibraryIdeCheck.await(WAIT, () -> this.messages(included).size() >= 3);
        Thread.sleep(2_000);
        final List<String> messages = this.messages(included);
        this.check.expect("each mistake is shown once while an including file is open",
                shown && messages.size() == 3 && messages.stream().distinct().count() == 3, messages);
        LibraryIdeCheck.say("the including file shows " + this.messages(above));
    }

    /**
     * Checks each fix from the list to the changed text and back.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkFixes() throws Exception {
        for (final Fix fix : List.of(
                new Fix("Add 'use world::grow;'",
                        "#xini 1.1\n#include 'parts/world.xini'\n#scripts allow\na = ${ gr|ow(1, 2) }\n",
                        "#xini 1.1\n#include 'parts/world.xini'\n#scripts allow\n"
                                + "\nscript {\n    use world::grow;\n}\n\na = ${ grow(1, 2) }\n"),
                new Fix("Change to 'slots'", HEAD + "slots = 1\na = ${ self.sl|ost }\n",
                        HEAD + "slots = 1\na = ${ self.slots }\n"),
                new Fix("Write '=' between key and value", HEAD + "po|rt 80\n", HEAD + "port = 80\n"),
                new Fix("Add '#xini 1' as first line", "|a = 1\n", "#xini 1\na = 1\n"),
                new Fix("Convert with '.to<long>()'", WIDE + "a = ${ wide(se|lf.n) }\n",
                        WIDE + "a = ${ wide(self.n.to<long>()) }\n"),
                new Fix("Convert with '.to<long>()'", HEAD + "n: int = 3\na = ${ self.n a|s long }\n",
                        HEAD + "n: int = 3\na = ${ self.n.to<long>() }\n"),
                new Fix("Declare with 'let mut'", HEAD + "a = ${ let n = 1; |n = 2; n }\n",
                        HEAD + "a = ${ let mut n = 1; n = 2; n }\n"),
                new Fix("Add missing arms, each with 'todo()'",
                        MODE + "match |m { Mode::Fast => 1 };\n}\na = ${ mode(Mode::Fast) }\n",
                        MODE + "match m { Mode::Fast => 1, Mode::Slow => todo() };\n}\na = ${ mode(Mode::Fast) }\n"),
                new Fix("Add 'override'", "#xini 1.1\n#include 'parts/keys.xini'\n#scripts allow\nca|lc = ${ 2 }\n",
                        "#xini 1.1\n#include 'parts/keys.xini'\n#scripts allow\noverride calc = ${ 2 }\n"),
                new Fix("Remove unused import 'min'",
                        HEAD + "script {\n    use xini.prelude::m|in;\n}\na = 1\n", HEAD + "script {\n}\na = 1\n"),
                new Fix(ALLOW, "#xini 1.1\na = $|{ 1 }\n", "#xini 1.1\n#scripts allow\na = ${ 1 }\n"))) {
            final Editor editor = this.open("fixes.xini", fix.before());
            final String before = text(editor);
            final List<String> titles = this.expectFirst(editor, fix.title());
            LibraryIdeCheck.say("offers for " + fix.title() + ": " + titles);
            this.accept(editor, fix.title());
            this.expectText(editor, fix.title() + " changes the text", fix.after());
            this.check.expect(fix.title() + " removes the message",
                    LibraryIdeCheck.await(WAIT, () -> this.messages(editor).isEmpty()), this.messages(editor));
            ApplicationManager.getApplication().invokeAndWait(() -> UndoManager.getInstance(this.project)
                    .undo(FileEditorManager.getInstance(this.project).getSelectedEditor()));
            this.expectText(editor, fix.title() + " is taken back in one step", before);
        }
    }

    /**
     * Checks that the value a fix made up is selected once the fix has run.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkSelected() throws Exception {
        for (final String[] written : new String[][] {
                {"script {\n    fn f() -> int { |count }\n}\n",
                        "script {\n    fn f() -> int { let count: int = todo(); count }\n}\n", "todo()",
                        "Create local variable 'count'"},
                {"script {\n    fn f() -> int {\n    |}\n}\n",
                        "script {\n    fn f() -> int {\n        return 0;\n    }\n}\n", "0",
                        "Add 'return' statement"},
                {"script {\n    fn f() -> string {|}\n}\n",
                        "script {\n    fn f() -> string {\n        return \"\";\n    }\n}\n", "\"\"",
                        "Add 'return' statement"}}) {
            final String title = written[3];
            final Editor editor = this.open("returns.xini", HEAD + written[0]);
            LibraryIdeCheck.await(WAIT, () -> this.titles(editor).contains(title));
            this.accept(editor, title);
            this.expectText(editor, title + " adds its text", HEAD + written[1]);
            this.check.expect(title + " selects its value", LibraryIdeCheck.await(WAIT,
                    () -> written[2].equals(selected(editor))), selected(editor));
        }
    }

    /**
     * Checks that the value of a variable takes the place of its use, from the list and from Refactor | Inline.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkInline() throws Exception {
        final String title = "Inline variable";
        final String before = HEAD + "script {\n    fn f(n: int) -> int {\n        let twice = n + n;\n"
                + "        twice * 3\n    }\n}\n";
        final String after = HEAD + "script {\n    fn f(n: int) -> int {\n        (n + n) * 3\n    }\n}\n";
        final int name = before.indexOf("twice");
        for (final String way : List.of("the list", "Refactor | Inline")) {
            // A file of its own for each, for the same reason as in checkSurround().
            final Editor editor = this.open(way.equals("the list") ? "inline.xini" : "inline-menu.xini", "|" + before);
            this.select(editor, name, name);
            this.check.expect("the list offers at a variable: " + title,
                    LibraryIdeCheck.await(WAIT, () -> this.titles(editor).contains(title)), this.titles(editor));
            if (way.equals("the list")) {
                this.accept(editor, title);
            } else {
                RenameChecks.run(this.check, this.project, editor, "Inline", () -> { });
            }
            this.expectText(editor, way + " writes the value at the use", after);
            ApplicationManager.getApplication().invokeAndWait(() -> UndoManager.getInstance(this.project)
                    .undo(FileEditorManager.getInstance(this.project).getSelectedEditor()));
            this.expectText(editor, "the change of " + way + " is taken back in one step", before);
        }
    }

    /**
     * Checks that selected statements get an {@code if} around them, from the list and from Code | Surround With.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkSurround() throws Exception {
        final String title = "Surround with 'if'";
        final String before = HEAD + "script {\n    fn g(n: int) {}\n    fn f() {\n        g(1);\n        g(2);\n"
                + "        g(3);\n    }\n}\n";
        final String after = HEAD + "script {\n    fn g(n: int) {}\n    fn f() {\n        if todo() {\n"
                + "            g(1);\n            g(2);\n        }\n        g(3);\n    }\n}\n";
        final int start = before.indexOf("g(1)");
        final int end = before.indexOf("\n        g(3)");

        final Editor listed = this.open("surround.xini", "|" + before);
        this.select(listed, start, end);
        this.check.expect("the list offers for a selection: " + title,
                LibraryIdeCheck.await(WAIT, () -> this.titles(listed).contains(title)), this.titles(listed));
        // Only now is it certain that the server knows the file, and that a missing entry is its answer.
        this.select(listed, start, start);
        this.check.expect("without a selection the list has no: " + title, !this.titles(listed).contains(title),
                this.titles(listed));
        this.select(listed, start, end);
        this.check.expect("the list offers again for a selection: " + title,
                LibraryIdeCheck.await(WAIT, () -> this.titles(listed).contains(title)), this.titles(listed));
        this.accept(listed, title);
        this.expectSurrounded(listed, "the list", before, after);

        // A file of its own: written to the disk again with the same text, a file gets a version of which the server
        // hears nothing, and the platform then drops its actions.
        final Editor menu = this.open("surround-with.xini", "|" + before);
        this.select(menu, start, end);
        final List<AnAction> found = new ArrayList<>();
        final Callable<Boolean> offered = () -> {
            found.clear();
            this.surroundings(menu).stream().filter(action -> "1. if".equals(name(action))).forEach(found::add);
            return found.size() == 1;
        };
        this.check.expect("Surround With offers an if", LibraryIdeCheck.await(WAIT, offered),
                this.surroundings(menu).stream().map(QuickFixChecks::name).toList());
        this.select(menu, start, start + 1);
        this.check.expect("Surround With leaves out a part of a statement", !offered.call(),
                this.surroundings(menu).stream().map(QuickFixChecks::name).toList());
        this.select(menu, start, end);
        this.check.expect("Surround With offers the if again", LibraryIdeCheck.await(WAIT, offered),
                this.surroundings(menu).stream().map(QuickFixChecks::name).toList());
        if (!found.isEmpty()) {
            ApplicationManager.getApplication().invokeAndWait(() -> ActionUtil.performAction(found.getFirst(),
                    AnActionEvent.createEvent(DataManager.getInstance().getDataContext(menu.getContentComponent()),
                            null, ActionPlaces.UNKNOWN, ActionUiKind.NONE, null)));
            this.expectSurrounded(menu, "Surround With", before, after);
        }
    }

    /**
     * Checks a text with a new {@code if} and takes it back.
     *
     * @param editor the editor
     * @param way what wrote the {@code if}
     * @param before the text without it
     * @param after the text with it
     * @throws Exception if the IDE cannot answer
     */
    private void expectSurrounded(@NotNull final Editor editor, @NotNull final String way,
                                  @NotNull final String before, @NotNull final String after) throws Exception {
        this.expectText(editor, way + " puts an if around the statements", after);
        this.check.expect(way + " selects the condition", LibraryIdeCheck.await(WAIT,
                () -> "todo()".equals(selected(editor))), selected(editor));
        ApplicationManager.getApplication().invokeAndWait(() -> UndoManager.getInstance(this.project)
                .undo(FileEditorManager.getInstance(this.project).getSelectedEditor()));
        this.expectText(editor, "the if of " + way + " is taken back in one step", before);
    }

    /**
     * Returns the entries of Code | Surround With.
     *
     * @param editor editor with a selection
     * @return the entries in their order
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private List<AnAction> surroundings(@NotNull final Editor editor) throws Exception {
        final PsiFile file = this.file(editor);
        return LibraryIdeCheck.read(() -> Objects.requireNonNullElse(
                SurroundWithHandler.buildSurroundActions(this.project, editor, file), List.<AnAction>of()));
    }

    /**
     * Returns the text of an action.
     *
     * @param action the action
     * @return its text without the mark of the mnemonic, or nothing
     */
    @NotNull
    private static String name(@NotNull final AnAction action) {
        return Objects.requireNonNullElse(action.getTemplatePresentation().getText(), "")
                .replace(String.valueOf(UIUtil.MNEMONIC), "");
    }

    /**
     * Selects a part of a text.
     *
     * @param editor the editor
     * @param start start of the part
     * @param end end of the part, where the caret goes
     */
    private void select(@NotNull final Editor editor, final int start, final int end) {
        ApplicationManager.getApplication().invokeAndWait(() -> {
            editor.getCaretModel().moveToOffset(end);
            editor.getSelectionModel().setSelection(start, end);
        });
    }

    /**
     * Returns what is selected.
     *
     * @param editor the editor
     * @return the selected text, or nothing
     */
    @NotNull
    private static String selected(@NotNull final Editor editor) {
        final AtomicReference<String> selected = new AtomicReference<>("");
        ApplicationManager.getApplication().invokeAndWait(() ->
                selected.set(Objects.requireNonNullElse(editor.getSelectionModel().getSelectedText(), "")));
        return selected.get();
    }

    /**
     * Checks that a fix is reached at the end of the line, from the message and with two carets.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkPlaces() throws Exception {
        final String title = "Change to 'slots'";
        final String fixed = HEAD + "slots = 1\na = ${ self.slots }\nb = 2\n";
        final Editor end = this.open("places.xini", HEAD + "slots = 1\na = ${ self.slost }|\nb = 2\n");
        this.expectFirst(end, title);
        this.accept(end, title);
        this.expectText(end, "a fix is accepted at the end of the line", fixed);

        final Editor other = this.open("places.xini", HEAD + "slots = 1\na = ${ self.slost }\nb = |2\n");
        this.check.expect("the message shows its fix", LibraryIdeCheck.await(WAIT, () -> {
            final TooltipAction action = this.tooltip(other);
            return action != null && action.getText().equals(title);
        }), this.messages(other));
        this.check.expect("another line does not offer the fix", !this.titles(other).contains(title),
                this.titles(other));
        // The messages may be drawn anew at this moment, and then none shows a fix for a while.
        final AtomicReference<TooltipAction> action = new AtomicReference<>();
        this.check.expect("the message still shows its fix", LibraryIdeCheck.await(WAIT, () -> {
            action.set(this.tooltip(other));
            return action.get() != null;
        }), this.messages(other));
        if (action.get() != null) {
            ApplicationManager.getApplication().invokeAndWait(() -> action.get().execute(other, null));
        }
        this.expectText(other, "a fix is accepted from the message", fixed);

        final Editor carets = this.open("places.xini", HEAD + "slots = 1\na = ${ self.sl|ost }\nb = |2\n");
        final boolean offered = LibraryIdeCheck.await(WAIT, () -> this.titles(carets).contains(title));
        LibraryIdeCheck.say("two carets offer: " + this.titles(carets));
        if (offered) {
            this.accept(carets, title);
            this.expectText(carets, "a fix is written once with two carets", fixed);
        }
    }

    /**
     * Checks that two mistakes with one fix list it once, and that no action for the whole file asks to run scripts.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkLists() throws Exception {
        final Editor editor = this.open("places.xini", WIDE + "a = ${ wide(self.n) + wide(self.n) }|\n");
        this.expectFirst(editor, "Convert with '.to<long>()'");
        LibraryIdeCheck.say("offers with a safe fix: " + this.titles(editor));

        final Editor mixed = this.open("places.xini", HEAD + "|final a = ${ let n = 1; n = 2; n }\n");
        this.expectFirst(mixed, "Remove 'final'");
        this.caret(mixed, List.of(text(mixed).length() - 1));
        // As in Java, the end of the line offers the fix of the nearest message only.
        this.expectFirst(mixed, "Declare with 'let mut'");

        final Editor scripts = this.open("places.xini", "#xini 1.1\na = $|{ 1 }\n");
        this.expectFirst(scripts, ALLOW);
        this.check.expect("nothing for the whole file asks to run scripts", !this.titles(scripts).contains(FIX_ALL),
                this.titles(scripts));
    }

    /**
     * Checks a list that is opened right after an edit, before the messages are up to date.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkEditInBetween() throws Exception {
        final String title = "Change to 'slots'";
        final Editor editor = this.open("places.xini", HEAD + "slots = 1\na = ${ self.sl|ost }\n");
        this.expectFirst(editor, title);
        ApplicationManager.getApplication().invokeAndWait(() -> WriteCommandAction.runWriteCommandAction(this.project,
                () -> editor.getDocument().insertString(HEAD.length(), "# moved\n")));
        final String moved = HEAD + "# moved\nslots = 1\na = ${ self.slost }\n";
        final String fixed = moved.replace("slost", "slots");
        final boolean early = this.titles(editor).contains(title);
        this.accept(editor, title);
        final String seen = text(editor);
        LibraryIdeCheck.say("right after an edit the fix is " + (early ? "offered" : "not offered"));
        this.check.expect("a list opened right after an edit has no outdated fix",
                seen.equals(moved) || seen.equals(fixed), seen);
        if (seen.equals(moved)) {
            this.expectFirst(editor, title);
            this.accept(editor, title);
        }
        this.expectText(editor, "the fix works after the edit", fixed);
    }

    /**
     * Checks a fix after the IDE took over the same text again, as it does for a file that was written anew without a
     * difference. The IDE then counts a version of the document that it never tells the server.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkSameText() throws Exception {
        final String title = "Change to 'slots'";
        final String text = HEAD + "slots = 1\na = ${ self.slost }\n";
        final Editor editor = this.open("same.xini", text.replace("slost", "sl|ost"));
        this.expectFirst(editor, title);
        ApplicationManager.getApplication().invokeAndWait(() -> WriteCommandAction.runWriteCommandAction(this.project,
                () -> {
                    editor.getDocument().setText(text);
                    // Another file changes, so the IDE asks for the fixes anew.
                    PsiManager.getInstance(this.project).dropPsiCaches();
                }));
        this.expectFirst(editor, title);
        this.accept(editor, title);
        this.expectText(editor, "a fix works after the same text was taken over", text.replace("slost", "slots"));
    }

    /**
     * Checks a file with Windows line ends, a read-only file and a file of the library.
     *
     * @param library a file of the library
     * @throws Exception if the IDE cannot answer
     */
    private void checkFiles(@NotNull final VirtualFile library) throws Exception {
        final String title = "Change to 'slots'";
        final String wrong = HEAD + "slots = 1\na = ${ self.slost }\n";
        final Path path = this.folder.resolve("windows.xini");
        final Editor windows = LibraryIdeCheck.openText(this.project, path, wrong.replace("\n", "\r\n"));
        this.caret(windows, List.of(wrong.indexOf("slost")));
        this.expectFirst(windows, title);
        this.accept(windows, title);
        this.expectText(windows, "a fix works with Windows line ends", wrong.replace("slost", "slots"));
        ApplicationManager.getApplication().invokeAndWait(() -> FileDocumentManager.getInstance().saveAllDocuments());
        this.check.expect("the line ends stay", Files.readString(path)
                .equals(wrong.replace("slost", "slots").replace("\n", "\r\n")), Files.readString(path));

        final Path locked = this.folder.resolve("locked.xini");
        final Editor closed = LibraryIdeCheck.openText(this.project, locked, wrong);
        this.caret(closed, List.of(wrong.indexOf("slost")));
        final VirtualFile file = Objects.requireNonNull(FileDocumentManager.getInstance()
                .getFile(closed.getDocument()));
        ApplicationManager.getApplication().invokeAndWait(() -> ApplicationManager.getApplication()
                .runWriteAction(() -> {
                    try {
                        file.setWritable(false);
                    } catch (final IOException broken) {
                        throw new IllegalStateException(broken);
                    }
                }));
        final boolean offered = LibraryIdeCheck.await(WAIT, () -> this.titles(closed).contains(title));
        LibraryIdeCheck.say("a read-only file offers: " + this.titles(closed));
        if (offered) {
            this.accept(closed, title);
        }
        this.check.expect("a read-only file keeps its text on the disk", Files.readString(locked).equals(wrong),
                Files.readString(locked));
        LibraryIdeCheck.say("the read-only file has " + (text(closed).equals(wrong) ? "its old" : "a new") + " text");

        final Editor source = LibraryIdeCheck.openEditor(this.project, library);
        this.caret(source, List.of(text(source).indexOf("fn ")));
        Thread.sleep(1_000);
        LibraryIdeCheck.say("a file of the library offers: " + this.titles(source));
        this.check.expect("a file of the library offers nothing of the server",
                this.titles(source).stream().noneMatch(FIX_ALL::equals), this.titles(source));
    }

    /**
     * Waits until a fix stands first, and expects each title once.
     *
     * @param editor editor with the caret
     * @param title title of the fix
     * @return the titles of the list
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private List<String> expectFirst(@NotNull final Editor editor, @NotNull final String title) throws Exception {
        final List<String> titles = new ArrayList<>();
        final boolean holds = LibraryIdeCheck.await(WAIT, () -> {
            titles.clear();
            titles.addAll(this.titles(editor));
            return !titles.isEmpty() && titles.getFirst().equals(title);
        });
        this.check.expect("the list starts with: " + title, holds, titles + " for " + this.messages(editor));
        this.check.expect("each title stands once beside: " + title,
                titles.stream().distinct().count() == titles.size(), titles);
        return titles;
    }

    /**
     * Chooses an entry of the list.
     *
     * @param editor editor with the caret
     * @param title title of the entry
     * @throws Exception if the IDE cannot answer
     */
    private void accept(@NotNull final Editor editor, @NotNull final String title) throws Exception {
        final IntentionActionWithTextCaching action = this.action(editor, title);
        final PsiFile file = this.file(editor);
        if (action != null) {
            ApplicationManager.getApplication().invokeAndWait(() -> ShowIntentionActionsHandler
                    .chooseActionAndInvoke(file, editor, action.getAction(), title));
        }
    }

    /**
     * Returns the entry of the list with a title.
     *
     * @param editor editor with the caret
     * @param title title of the entry
     * @return the entry, or {@code null} when the list has none
     * @throws Exception if the IDE cannot answer
     */
    @Nullable
    private IntentionActionWithTextCaching action(@NotNull final Editor editor, @NotNull final String title)
            throws Exception {
        return this.actions(editor).stream().filter(action -> action.getText().equals(title)).findFirst()
                .orElse(null);
    }

    /**
     * Returns the titles of the list that Alt+Enter opens.
     *
     * @param editor editor with the caret
     * @return the titles in their order
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private List<String> titles(@NotNull final Editor editor) throws Exception {
        return this.actions(editor).stream().map(IntentionActionWithTextCaching::getText).toList();
    }

    /**
     * Returns the list that Alt+Enter opens.
     *
     * @param editor editor with the caret
     * @return the entries in their order
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private List<IntentionActionWithTextCaching> actions(@NotNull final Editor editor) throws Exception {
        final PsiFile file = this.file(editor);
        return LibraryIdeCheck.read(() -> List.copyOf(CachedIntentions.createAndUpdateActions(this.project, file,
                editor, ShowIntentionsPass.getActionsToShow(editor, file)).getAllActions()));
    }

    /**
     * Returns the fix that the first message of a file shows when the mouse rests on it.
     *
     * @param editor editor of the file
     * @return the fix, or {@code null} when the message shows none
     * @throws Exception if the IDE cannot answer
     */
    @Nullable
    private TooltipAction tooltip(@NotNull final Editor editor) throws Exception {
        return LibraryIdeCheck.read(() -> {
            final List<HighlightInfo> shown = this.highlights(editor);
            return shown.isEmpty() ? null
                    : TooltipActionProvider.calcTooltipAction(shown.getFirst(), this.project, editor);
        });
    }

    /**
     * Returns the messages of a file.
     *
     * @param editor editor of the file
     * @return the messages
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private List<String> messages(@NotNull final Editor editor) throws Exception {
        return LibraryIdeCheck.read(() -> this.highlights(editor).stream().map(HighlightInfo::getDescription).toList());
    }

    /**
     * Returns the places with a message.
     *
     * @param editor editor of the file
     * @return the places
     */
    @NotNull
    private List<HighlightInfo> highlights(@NotNull final Editor editor) {
        final Document document = editor.getDocument();
        return DaemonCodeAnalyzerImpl.getHighlights(document, HighlightSeverity.WEAK_WARNING, this.project).stream()
                .filter(shown -> shown.getDescription() != null).toList();
    }

    /**
     * Returns the file of an editor.
     *
     * @param editor the editor
     * @return its file
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private PsiFile file(@NotNull final Editor editor) throws Exception {
        return LibraryIdeCheck.read(() -> Objects.requireNonNull(PsiDocumentManager.getInstance(this.project)
                .getPsiFile(editor.getDocument())));
    }

    /**
     * Waits for a text.
     *
     * @param editor its editor
     * @param expectation what is expected
     * @param text the text
     * @throws Exception if the IDE cannot answer
     */
    private void expectText(@NotNull final Editor editor, @NotNull final String expectation,
                            @NotNull final String text) throws Exception {
        this.check.expect(expectation, LibraryIdeCheck.await(WAIT, () -> text.equals(text(editor))), text(editor));
    }

    /**
     * Opens a file, or gives it a new text.
     *
     * @param name name of the file
     * @param marked its text
     * @return the editor
     * @throws IOException if the file cannot be written
     */
    @NotNull
    private Editor open(@NotNull final String name, @NotNull final String marked) throws IOException {
        final String text = marked.replace("|", "");
        final Editor editor = LibraryIdeCheck.openText(this.project, this.folder.resolve(name), text);
        ApplicationManager.getApplication().invokeAndWait(() -> WriteCommandAction
                .runWriteCommandAction(this.project, () -> editor.getDocument().setText(text)));
        final List<Integer> carets = new ArrayList<>();
        for (int at = marked.indexOf('|'); at >= 0; at = marked.indexOf('|', at + 1)) {
            carets.add(at - carets.size());
        }
        this.caret(editor, carets);
        return editor;
    }

    /**
     * Sets the carets of an editor.
     *
     * @param editor the editor
     * @param offsets places of the carets
     */
    private void caret(@NotNull final Editor editor, @NotNull final List<Integer> offsets) {
        ApplicationManager.getApplication().invokeAndWait(() -> {
            final List<CaretState> carets = new ArrayList<>();
            for (final int offset : offsets) {
                final LogicalPosition caret = editor.offsetToLogicalPosition(offset);
                carets.add(new CaretState(caret, caret, caret));
            }
            editor.getCaretModel().setCaretsAndSelections(carets);
        });
    }

    /**
     * Returns the text of an editor.
     *
     * @param editor the editor
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final Editor editor) {
        final StringBuilder text = new StringBuilder();
        ApplicationManager.getApplication().invokeAndWait(() -> text.append(editor.getDocument().getText()));
        return text.toString();
    }

    /**
     * A fix and what it does.
     *
     * @param title its title
     * @param before the text with the caret
     * @param after the text after the fix
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Fix(@NotNull String title, @NotNull String before, @NotNull String after) {
    }
}
