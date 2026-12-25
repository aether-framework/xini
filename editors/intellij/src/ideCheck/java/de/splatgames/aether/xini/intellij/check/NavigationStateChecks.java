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

import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.actionSystem.impl.PresentationFactory;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.actionSystem.impl.Utils;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.platform.lsp.api.LspClientManager;
import com.intellij.platform.lsp.api.LspIntegrationProvider;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Checks Go to Declaration at the moments in which the language server is behind: directly after a change, in a file
 * with a mistake and while the server starts.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class NavigationStateChecks {

    /**
     * First line of the file, below which the changes go.
     */
    @NotNull
    private static final String HEAD = "#xini 1.1\n";

    /**
     * A file in which the first {@code @} before a name marks its declaration and the last one its only use.
     */
    @NotNull
    private static final String TEXT = HEAD + "#scripts allow\nunit @Weight { g = 1, @kg = 1000g }\n"
            + "script {\n    const @LIMIT: int = 5;\n    type @Name = string;\n    enum Mode { @Fast, Slow }\n"
            + "    impl Mode {\n"
            + "        fn @speed(self) -> int { match self { Mode::@Fast => 1, Mode::Slow => @LIMIT } }\n"
            + "    }\n    fn pace(mode: Mode, name: @Name) -> int { mode.@speed() }\n    fn @once() -> int { 1 }\n%s}\n"
            + "load: @Weight = 2@kg\n@port = 1\nnext = ${ self.@port }\nfirst = ${ @once() }\n"
            + "[@server]\n@host = 'a'\n[client]\nof = ${ root.@server.@host }\n";

    /**
     * Names with one use in {@link #TEXT}.
     */
    @NotNull
    private static final List<String> NAMES =
            List.of("Weight", "kg", "LIMIT", "Name", "Fast", "speed", "once", "port", "server", "host");

    /**
     * Names in {@link #TEXT} that are declared and used in the script. A bracket that is never closed takes the rest of
     * the file into the script, so only these are known then.
     */
    @NotNull
    private static final List<String> INNER = List.of("LIMIT", "Name", "Fast", "speed");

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
     * Opens files and runs the action.
     */
    @NotNull
    private final UsageChecks uses;

    /**
     * Creates the checks.
     *
     * @param check check that counts the failures
     * @param project project with a running language server
     * @param folder folder of the files
     */
    NavigationStateChecks(@NotNull final LibraryIdeCheck check, @NotNull final Project project,
                          @NotNull final Path folder) {
        this.check = check;
        this.project = project;
        this.uses = new UsageChecks(check, project, folder);
    }

    /**
     * Runs the checks.
     *
     * @throws Exception if the IDE cannot answer
     */
    void check() throws Exception {
        this.checkMenu();
        this.checkText("changed", "", NAMES);
        this.checkText("unvalued", "    const LATER: int = \n", NAMES);
        this.checkText("bodiless", "    fn later(total: int)\n", NAMES);
        this.checkText("lone", "    {\n", INNER);
        this.checkText("unfinished", "    fn later(total: int) -> int {\n", INNER);
        this.checkStart();
    }

    /**
     * Checks both directions for each name, each time directly after a change that moves all names.
     *
     * @param name name of the file without its extension
     * @param mistake text at the end of the script
     * @param names names to follow
     * @throws Exception if the IDE cannot answer
     */
    private void checkText(@NotNull final String name, @NotNull final String mistake,
                           @NotNull final List<String> names) throws Exception {
        final String marked = TEXT.formatted(mistake);
        final Editor editor = this.uses.open(name + ".xini", marked.replace("@", ""));
        int moved = 0;
        for (final String declared : names) {
            final int from = place(marked, marked.indexOf("@" + declared));
            final int to = place(marked, marked.lastIndexOf("@" + declared));
            for (final boolean forth : new boolean[] {true, false}) {
                moved += this.change(editor);
                this.uses.go(editor, moved + 1 + (forth ? from : to));
                // The place of a use in a path is the whole path, so the caret may stand before `self` or `root`.
                final int end = moved + (forth ? to : from);
                final int start = forth ? pathStart(editor, end) : end;
                this.check.expect((forth ? "a declaration leads to its use" : "a use leads to its declaration")
                        + " directly after a change in " + name + ".xini: " + declared,
                        LibraryIdeCheck.await(10, () -> List.of(name + ".xini " + start, name + ".xini " + end)
                                .contains(this.uses.caret())), this.uses.caret() + " instead of " + end);
            }
        }
    }

    /**
     * Returns where the path starts that a name ends.
     *
     * @param editor the editor
     * @param name place of the name
     * @return the place of {@code self} or {@code root}, or of the name when it stands alone
     */
    private static int pathStart(@NotNull final Editor editor, final int name) {
        final String before = editor.getDocument().getText().substring(0, name);
        for (final String path : List.of("self.", "root.", "root.server.")) {
            if (before.endsWith(" " + path)) {
                return name - path.length();
            }
        }
        return name;
    }

    /**
     * Returns the place of a mark in the text without marks.
     *
     * @param marked text with marks
     * @param mark place of the mark
     * @return the place of the name behind it
     */
    private static int place(@NotNull final String marked, final int mark) {
        return mark - (int) marked.substring(0, mark).chars().filter(c -> c == '@').count();
    }

    /**
     * Adds a comment below the first line of a file, which moves all names.
     *
     * @param editor the editor
     * @return the length of the comment
     */
    private int change(@NotNull final Editor editor) {
        final String comment = "# note\n";
        ApplicationManager.getApplication().invokeAndWait(() -> WriteCommandAction.runWriteCommandAction(
                this.project, () -> editor.getDocument().insertString(HEAD.length(), comment)));
        return comment.length();
    }

    /**
     * Checks that a declaration and a use lead to each other when the user asks while the server starts.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkStart() throws Exception {
        final String marked = TEXT.formatted("");
        final Editor editor = this.uses.open("start.xini", marked.replace("@", ""));
        final int declared = place(marked, marked.indexOf("@once"));
        final int used = place(marked, marked.lastIndexOf("@once"));
        final Class<? extends LspIntegrationProvider> provider = LibraryIdeCheck.provider();
        final LspClientManager manager = LspClientManager.getInstance(this.project);
        for (final boolean forth : new boolean[] {true, false}) {
            this.check.stopServer(this.project);
            final List<String> states = new ArrayList<>();
            final List<String> visible = new ArrayList<>();
            RecordedHints.VISIBLE.clear();
            ApplicationManager.getApplication().invokeAndWait(() -> {
                manager.startClientsIfNeeded(provider);
                this.uses.go(editor, 1 + (forth ? declared : used));
                manager.getClients(provider).forEach(client -> states.add(client.getState().toString()));
                visible.addAll(RecordedHints.VISIBLE);
            });
            this.check.expect((forth ? "a declaration" : "a use") + " shows no message while the server starts",
                    visible.isEmpty(), visible);
            this.check.expect("the server was not ready", !states.contains("Running"), states);
            final String expected = "start.xini " + (forth ? used : declared);
            this.check.expect((forth ? "a declaration leads to its use" : "a use leads to its declaration")
                    + " while the server starts", LibraryIdeCheck.await(20,
                    () -> this.uses.caret().equals(expected)), this.uses.caret() + " instead of " + expected);
            this.check.client(this.project);
        }
    }

    /**
     * Checks that the menu of the editor offers the actions on a declared name.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkMenu() throws Exception {
        final String marked = TEXT.formatted("");
        final Editor editor = this.uses.open("menu.xini", marked.replace("@", ""));
        final List<String> offered = new ArrayList<>();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            editor.getCaretModel().moveToOffset(place(marked, marked.indexOf("@once")) + 1);
            final ActionManager actions = ActionManager.getInstance();
            // The project comes from the window, which an IDE without a screen does not have.
            final DataContext context = SimpleDataContext.builder()
                    .setParent(DataManager.getInstance().getDataContext(editor.getContentComponent()))
                    .add(CommonDataKeys.PROJECT, this.project).build();
            for (final String group : List.of("EditorPopupMenu.GoTo", "EditorPopupMenu1.FindRefactor")) {
                final PresentationFactory shown = new PresentationFactory();
                for (final AnAction action : Utils.expandActionGroup((ActionGroup) actions.getAction(group), shown,
                        context, ActionPlaces.EDITOR_POPUP, ActionUiKind.POPUP)) {
                    if (shown.getPresentation(action).isEnabledAndVisible()) {
                        offered.add(String.valueOf(actions.getId(action)));
                    }
                }
            }
        });
        for (final String action : List.of(IdeActions.ACTION_GOTO_DECLARATION, IdeActions.ACTION_FIND_USAGES)) {
            this.check.expect("the menu of the editor offers " + action, offered.contains(action), offered);
        }
    }
}
