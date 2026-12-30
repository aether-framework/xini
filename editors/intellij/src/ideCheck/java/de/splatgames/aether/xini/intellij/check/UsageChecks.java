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

import com.intellij.codeInsight.navigation.CtrlMouseData;
import com.intellij.codeInsight.hint.EditorHintListener;
import com.intellij.codeInsight.hint.HintUtil;
import com.intellij.codeInsight.navigation.actions.GotoDeclarationOrUsageHandler2;
import com.intellij.find.actions.FindUsagesAction;
import com.intellij.find.usages.api.PsiUsage;
import com.intellij.find.usages.api.SearchTarget;
import com.intellij.find.usages.api.Usage;
import com.intellij.find.usages.api.UsageOptions;
import com.intellij.find.usages.impl.AllSearchOptions;
import com.intellij.find.usages.impl.ImplKt;
import com.intellij.notification.Notification;
import com.intellij.notification.Notifications;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.actionSystem.impl.Utils;
import com.intellij.openapi.application.ApplicationInfo;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.ui.HintHint;
import com.intellij.ui.LightweightHint;
import com.intellij.util.messages.MessageBusConnection;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

/**
 * Checks that Go to Declaration on a declared name leads to its uses.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class UsageChecks {

    /**
     * First version of the platform, as the first number of its build, that tells a server about files outside the
     * project.
     */
    private static final int SERVES_OUTSIDE = 263;

    /**
     * A small file with a function that two keys call.
     */
    @NotNull
    private static final String SMALL = "#xini 1\n#scripts allow\n\nscript {\n"
            + "    // Every order from 50 euros ships for free\n    fn shipping(total: int) -> int {\n"
            + "        if total >= 50 { 0 } else { 5 }\n    }\n}\n\n[example]\n"
            + "small_order: int = ${ shipping(20) }\nlarge_order: int = ${ shipping(80) }\n";

    /**
     * A file with one declaration of each kind; the number behind {@code @} is how often the name before it is used.
     */
    @NotNull
    private static final String KINDS = "#xini 1.1\n#scripts allow\n#define FAST@1\n#if FAST\nquick = 1\n#endif\n"
            + "unit Weight@1 { g@1 = 1, kg@1 = 1000g }\n"
            + "script {\n    const LIMIT@2: int = 5;\n    type Name@1 = string;\n"
            + "    enum Mode@4 { Fast@1, Slow@1 }\n    struct Point@2 { x@3: int }\n"
            + "    impl Mode {\n        fn speed@1(self) -> int { match self { Mode::Fast => 1, Mode::Slow => 2 } }\n"
            + "    }\n    fn moved(point@1: Point, name: Name) -> int {\n        let step@2 = LIMIT;\n"
            + "        let end = Point { x: step + step };\n        point.x + end.x + LIMIT\n    }\n"
            + "    fn pace(mode@1: Mode) -> int { mode.speed() }\n}\n"
            + "port@1 = 1\nload: Weight = 2kg\nnext = ${ self.port }\n"
            + "[server@1]\nhost@1 = 'a'\n[client]\nof = ${ root.server.host }\n";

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
    UsageChecks(@NotNull final LibraryIdeCheck check, @NotNull final Project project, @NotNull final Path folder) {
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
        final long start = System.nanoTime();
        this.checkSmall();
        this.checkOneUse();
        this.checkKinds();
        this.checkClosed();
        this.checkIncomplete();
        this.checkValues();
        LibraryIdeCheck.say("the uses took " + (System.nanoTime() - start) / 1_000_000 + " ms");
    }

    /**
     * Checks that a search without a server or in a file that the server does not know says so instead of only finding
     * nothing.
     *
     * @throws Exception if the IDE cannot answer
     */
    void checkWithoutServer() throws Exception {
        final List<String> shown = new CopyOnWriteArrayList<>();
        final MessageBusConnection connection = this.record(shown);
        try {
            final Editor editor = this.open("unserved.xini", SMALL);
            this.check.client(this.project);
            this.uses(editor, SMALL.indexOf("shipping"));
            this.check.expect("a search with a server shows no message", shown.isEmpty(), shown);
            // Up to IDEA 2026.2 the platform told the server only about files of the project. From 2026.3 on it tells
            // it about every file an editor of the project shows, unless it is excluded, so the server knows the file.
            if (ApplicationInfo.getInstance().getBuild().getBaselineVersion() >= SERVES_OUTSIDE) {
                this.checkServedOutside("outside.xini", this.project.getBasePath() + "-outside", shown);
            } else {
                this.checkUnknown("outside.xini", this.project.getBasePath() + "-outside", "not part of the project",
                        shown);
            }
            this.checkUnknown("excluded.xini", this.project.getBasePath() + "/excluded", "in an excluded folder",
                    shown);
            this.check.stopServer(this.project);
            this.uses(editor, SMALL.indexOf("shipping"));
            this.check.expect("a search without a server says that it is not ready", LibraryIdeCheck.await(5,
                    () -> shown.equals(List.of("The XINI language server is not ready. Search again in a moment."))),
                    shown);
        } finally {
            connection.disconnect();
        }
    }

    /**
     * Records the messages of the IDE.
     *
     * @param shown takes the text of each message
     * @return the connection, which ends the recording
     */
    @NotNull
    private MessageBusConnection record(@NotNull final List<String> shown) {
        final MessageBusConnection connection = this.project.getMessageBus().connect();
        connection.subscribe(Notifications.TOPIC, new Notifications() {
            /**
             * Records the text of a message.
             *
             * @param message the message
             */
            @Override
            public void notify(@NotNull final Notification message) {
                shown.add(StringUtil.unescapeXmlEntities(message.getContent()));
            }
        });
        return connection;
    }

    /**
     * Checks that a search says which file it could not read, with a use and without one, and that it marks a use in an
     * inactive branch.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkIncomplete() throws Exception {
        final String text = "#xini 1.1\n#module partly\n#scripts allow\nscript {\n    pub fn known() -> int { 1 }\n"
                + "    pub fn lonely() -> int { 2 }\n}\n#if false\na = ${ known() }\n#endif\n";
        // The server reads no file of more than a megabyte.
        Files.writeString(this.folder.resolve("huge.xini"), "#xini 1.1\n#include 'partly.xini'\n"
                + "; a long comment to fill the file\n".repeat(40_000));
        final List<String> shown = new CopyOnWriteArrayList<>();
        final MessageBusConnection connection = this.record(shown);
        try {
            final Editor editor = this.open("partly.xini", text);
            this.expectUses("a use in an inactive branch is marked", editor, text.indexOf("known") + 1,
                    uses -> uses.equals(List.of("partly.xini 9 (Use in an inactive branch)")));
            this.check.expect("an incomplete list names the file", LibraryIdeCheck.await(5, () -> !shown.isEmpty()
                    && shown.stream().allMatch(message -> message.contains("huge.xini"))), shown);
            shown.clear();
            final List<String> none = this.uses(editor, text.indexOf("lonely") + 1);
            this.check.expect("an empty incomplete list names the file", none.isEmpty() && LibraryIdeCheck.await(5,
                    () -> shown.size() == 1 && shown.getFirst().contains("huge.xini")), none + " " + shown);
            // An IDE without a screen shows no hints, so the one of the platform for an empty list is only announced.
            RecordedHints.ERRORS.clear();
            ApplicationManager.getApplication().invokeAndWait(() -> {
                final EditorHintListener listeners = ApplicationManager.getApplication().getMessageBus()
                        .syncPublisher(EditorHintListener.TOPIC);
                listeners.hintShown(editor, new LightweightHint(HintUtil.createInformationLabel("Another hint")), 0,
                        new HintHint());
                listeners.hintShown(editor, new LightweightHint(HintUtil.createInformationLabel(
                        "No usages found in Project Files<br><a href='x'>Find Options</a>")), 0, new HintHint());
            });
            this.check.expect("the reason replaces the hint that there are no uses", LibraryIdeCheck.await(5,
                    () -> RecordedHints.ERRORS.equals(shown)), RecordedHints.ERRORS);
            RecordedHints.ERRORS.clear();
            // Last, because every search without a use waits for the hint of the platform.
            for (final String place : List.of("lonely", "known", "known() }\n#endif")) {
                this.expectOneNotice(editor, text.indexOf(place) + 1, shown);
            }
        } finally {
            connection.disconnect();
            Files.delete(this.folder.resolve("huge.xini"));
        }
    }

    /**
     * Runs Find Usages once as the menu does, and expects one message about the file that could not be read.
     *
     * <p>Two sides can say it: the server for the search of the platform, and the plugin for its own.
     *
     * @param editor the editor
     * @param offset place in a declared name or in a use of it
     * @param shown messages of the IDE, which are forgotten first
     * @throws Exception if the IDE cannot answer
     */
    private void expectOneNotice(@NotNull final Editor editor, final int offset, @NotNull final List<String> shown)
            throws Exception {
        ApplicationManager.getApplication().invokeAndWait(() -> editor.getCaretModel().moveToOffset(offset));
        final Collection<? extends SearchTarget> targets = this.targets(editor);
        this.check.expect("find usages at " + offset + " has one target", targets.size() == 1, targets);
        shown.clear();
        final List<String> uses = this.uses(targets);
        LibraryIdeCheck.await(5, () -> !shown.isEmpty());
        // A second message would come from the other side of the connection, a little later.
        Thread.sleep(1_000);
        LibraryIdeCheck.say("one search at " + offset + " found " + uses + " and said " + shown);
        this.check.expect("one search at " + offset + " says once which file is missing",
                shown.size() == 1 && shown.getFirst().contains("huge.xini"), shown);
    }

    /**
     * Checks that both directions work in a file outside the project, which the platform tells the server about from
     * IDEA 2026.3 on: the search finds the uses in the file and says nothing, and a use leads to its declaration.
     *
     * @param name name of the file
     * @param directory folder of the file, outside the project
     * @param shown messages of the search, which are forgotten
     * @throws Exception if the IDE cannot answer
     */
    private void checkServedOutside(@NotNull final String name, @NotNull final String directory,
                                    @NotNull final List<String> shown) throws Exception {
        final Editor editor = LibraryIdeCheck.openText(this.project,
                Files.createDirectories(Path.of(directory)).resolve(name), SMALL);
        final int declared = SMALL.indexOf("shipping");
        final List<String> expected = List.of(name + " 12", name + " 13");
        shown.clear();
        final List<String> found = new ArrayList<>();
        this.check.expect("a search in " + name + " finds its uses", LibraryIdeCheck.await(() -> {
            found.clear();
            found.addAll(this.uses(editor, declared));
            return found.equals(expected);
        }), found);
        this.check.expect("a search in " + name + " says nothing", shown.isEmpty(), shown);
        shown.clear();
        RecordedHints.ERRORS.clear();
        this.go(editor, SMALL.indexOf("shipping(20)") + 1);
        this.check.expect("a use in " + name + " leads to its declaration",
                LibraryIdeCheck.await(10, () -> this.caret().equals(name + " " + declared)), this.caret());
        this.check.expect("a use in " + name + " says nothing", RecordedHints.ERRORS.isEmpty(), RecordedHints.ERRORS);
        RecordedHints.ERRORS.clear();
    }

    /**
     * Checks that both directions say at once why they lead nowhere in a file that the server does not know.
     *
     * @param name name of the file
     * @param directory folder of the file
     * @param where what the message says about the folder
     * @param shown messages of the search, which are forgotten
     * @throws Exception if the IDE cannot answer
     */
    private void checkUnknown(@NotNull final String name, @NotNull final String directory,
                              @NotNull final String where, @NotNull final List<String> shown) throws Exception {
        final Editor editor = LibraryIdeCheck.openText(this.project,
                Files.createDirectories(Path.of(directory)).resolve(name), SMALL);
        final String reason = "The file '" + name + "' is " + where
                + ", so the XINI language server does not know it.";
        final long start = System.nanoTime();
        this.uses(editor, SMALL.indexOf("shipping"));
        this.check.expect("a search in " + name + " says why it finds nothing",
                LibraryIdeCheck.await(2, () -> shown.equals(List.of(reason))), shown);
        shown.clear();
        RecordedHints.ERRORS.clear();
        this.go(editor, SMALL.indexOf("shipping(20)") + 1);
        this.check.expect("a use in " + name + " says why it leads nowhere",
                LibraryIdeCheck.await(2, () -> RecordedHints.ERRORS.equals(List.of(reason))), RecordedHints.ERRORS);
        RecordedHints.ERRORS.clear();
        final long millis = (System.nanoTime() - start) / 1_000_000;
        this.check.expect("the reasons in " + name + " come at once", millis < 5_000, millis);
    }

    /**
     * Checks a function with two uses at each place of its name, with the mouse and with the action.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkSmall() throws Exception {
        final Editor editor = this.open("small.xini", SMALL);
        final int name = SMALL.indexOf("shipping");
        for (final int at : new int[] {name, name + 4, name + 8}) {
            final List<String> underlined = this.underlined(editor, at);
            this.check.expect("the mouse finds the declared name at " + (at - name),
                    underlined.equals(List.of("shipping")), underlined);
            this.expectUses("the declaration leads to its two uses from " + (at - name), editor, at,
                    uses -> uses.equals(List.of("small.xini 12", "small.xini 13")));
        }
        this.go(editor, name + 4);
        Thread.sleep(500);
        this.check.expect("two uses leave the caret", this.caret().equals("small.xini " + (name + 4)), this.caret());
        // An IDE without a screen opens no list, so the platform is asked what it would do.
        final String outcome = LibraryIdeCheck.read(() -> String.valueOf(
                GotoDeclarationOrUsageHandler2.testGTDUOutcome(editor, this.file(editor), name + 4)));
        this.check.expect("the declaration shows usages", outcome.equals("SU"), outcome);
        final Collection<? extends SearchTarget> targets = this.targets(editor);
        this.check.expect("find usages on a declaration has one target", targets.size() == 1, targets);

        final int use = SMALL.indexOf("shipping(20)");
        this.go(editor, use + 2);
        this.check.expect("a use still leads to the declaration",
                LibraryIdeCheck.await(10, () -> this.caret().equals("small.xini " + name)), this.caret());
    }

    /**
     * Checks that one use is opened at once and that a name without one stays where it is.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkOneUse() throws Exception {
        final String text = "#xini 1.1\n#scripts allow\nscript {\n    fn once() -> int { 1 }\n"
                + "    fn never() -> int { 2 }\n}\na = ${ once() }\n";
        final Editor editor = this.open("once.xini", text);
        this.go(editor, text.indexOf("once") + 1);
        this.check.expect("one use opens at once", LibraryIdeCheck.await(10,
                () -> this.caret().equals("once.xini " + text.lastIndexOf("once"))), this.caret());

        final int never = text.indexOf("never") + 1;
        final List<String> underlined = this.underlined(editor, never);
        this.check.expect("the mouse finds a name without uses", underlined.equals(List.of("never")), underlined);
        this.go(editor, never);
        Thread.sleep(500);
        this.check.expect("a name without uses stays", this.caret().equals("once.xini " + never), this.caret());
    }

    /**
     * Checks that a plain value leads nowhere, without a list to choose from, and that a quantity leads to its unit.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkValues() throws Exception {
        final String text = "#xini 1.1\nunit Gems { g = 1 }\nnumber = 1717\ntext = hello\nx: Gems = 2g\n";
        final Editor editor = this.open("values.xini", text);
        for (final String value : List.of("1717", "hello")) {
            final int at = text.indexOf(value) + 1;
            this.go(editor, at);
            Thread.sleep(1_000);
            final List<String> underlined = this.underlined(editor, at);
            final String outcome = LibraryIdeCheck.read(() -> String.valueOf(
                    GotoDeclarationOrUsageHandler2.testGTDUOutcome(editor, this.file(editor), at)));
            this.check.expect("the plain value '" + value + "' leads nowhere",
                    underlined.isEmpty() && "null".equals(outcome) && this.caret().equals("values.xini " + at),
                    "underlined " + underlined + ", outcome " + outcome + ", caret " + this.caret()
                            + ", targets " + this.targets(editor));
        }
        final int digit = text.indexOf("2g");
        for (final int at : new int[] {digit, digit + 1}) {
            this.go(editor, at);
            // two targets would open a list, which an IDE without a screen does not show, and leave the caret
            this.check.expect("the quantity leads to one target, its unit, from " + (at - digit),
                    LibraryIdeCheck.await(10,
                            () -> this.caret().equals("values.xini " + text.indexOf("g = 1"))), this.caret());
            ApplicationManager.getApplication().invokeAndWait(() -> editor.getCaretModel().moveToOffset(at));
            final List<String> underlined = this.underlined(editor, at);
            final String outcome = LibraryIdeCheck.read(() -> String.valueOf(
                    GotoDeclarationOrUsageHandler2.testGTDUOutcome(editor, this.file(editor), at)));
            this.check.expect("the quantity has one underline and goes to the declaration from " + (at - digit),
                    underlined.size() == 1 && "GTD".equals(outcome),
                    "underlined " + underlined + ", outcome " + outcome);
        }
    }

    /**
     * Checks one declaration of each kind.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkKinds() throws Exception {
        final StringBuilder text = new StringBuilder(KINDS);
        final List<Integer> places = new ArrayList<>();
        final List<Integer> counts = new ArrayList<>();
        for (int at = text.indexOf("@"); at >= 0; at = text.indexOf("@")) {
            places.add(at - 1);
            counts.add(text.charAt(at + 1) - '0');
            text.delete(at, at + 2);
        }
        final Editor editor = this.open("kinds.xini", text.toString());
        for (int index = 0; index < places.size(); index++) {
            final int at = places.get(index);
            final int count = counts.get(index);
            final String line = text.substring(text.lastIndexOf("\n", at) + 1, at + 1);
            this.expectUses("the uses of the name at the end of '" + line + "' are " + count, editor, at,
                    uses -> uses.size() == count);
        }
    }

    /**
     * Checks a declaration whose only use is in a file that no editor shows.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkClosed() throws Exception {
        final String text = "#xini 1.1\n#module steps\n#scripts allow\nscript {\n    pub fn stride() -> int { 1 }\n}\n";
        Files.writeString(this.folder.resolve("steps.xini"), text);
        final String user = "#xini 1.1\n#include 'steps.xini'\n#scripts allow\nscript {\n    use steps::stride;\n}\n"
                + "a = ${ stride() }\n";
        // The IDE tells the server about a closed file with a delay, so this one is never opened.
        Files.writeString(this.folder.resolve("walker.xini"), user);
        final Editor editor = this.open("steps.xini", text);
        final int at = text.indexOf("stride") + 1;
        this.expectUses("uses in a closed file are found", editor, at,
                uses -> uses.equals(List.of("walker.xini 5", "walker.xini 7")));
    }

    /**
     * Waits until the uses of a declaration are the expected ones. A search takes a moment, so each runs once.
     *
     * @param expectation what is checked
     * @param editor the editor
     * @param offset place in the declared name
     * @param expected whether the uses are right
     * @throws Exception if the IDE cannot answer
     */
    private void expectUses(@NotNull final String expectation, @NotNull final Editor editor, final int offset,
                            @NotNull final Predicate<List<String>> expected) throws Exception {
        final List<List<String>> last = new ArrayList<>();
        final boolean right = LibraryIdeCheck.await(10, () -> {
            last.add(this.uses(editor, offset));
            return expected.test(last.getLast());
        });
        this.check.expect(expectation, right, last.isEmpty() ? "no answer" : last.getLast());
    }

    /**
     * Opens a file and waits for the server.
     *
     * @param name name of the file
     * @param text its text
     * @return the editor
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    Editor open(@NotNull final String name, @NotNull final String text) throws Exception {
        final Editor editor = LibraryIdeCheck.openText(this.project, this.folder.resolve(name), text);
        LibraryIdeCheck.await(10, () -> !LibraryIdeCheck.serverColours(this.project, editor).isEmpty());
        return editor;
    }

    /**
     * Returns the text that the editor underlines below the mouse with Ctrl held.
     *
     * @param editor the editor
     * @param offset place of the mouse
     * @return the underlined parts
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private List<String> underlined(@NotNull final Editor editor, final int offset) throws Exception {
        return LibraryIdeCheck.read(() -> {
            final CtrlMouseData data = GotoDeclarationOrUsageHandler2.getCtrlMouseData(editor, this.file(editor),
                    offset);
            return data == null ? List.<String>of() : data.getRanges().stream()
                    .map(range -> editor.getDocument().getText(range)).toList();
        });
    }

    /**
     * Returns what the list of uses shows for a declaration.
     *
     * @param editor the editor
     * @param offset place in the declared name
     * @return for each use the file, the line and the group if it has one, sorted
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private List<String> uses(@NotNull final Editor editor, final int offset) throws Exception {
        return this.uses(LibraryIdeCheck.read(() -> ImplKt.searchTargets(this.file(editor), offset)));
    }

    /**
     * Returns what the list of uses shows for some targets.
     *
     * @param targets what is searched
     * @return for each use the file, the line and the group if it has one, sorted
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private List<String> uses(@NotNull final Collection<? extends SearchTarget> targets) throws Exception {
        final List<String> uses = new ArrayList<>();
        for (final SearchTarget target : targets) {
            final AllSearchOptions options = new AllSearchOptions(
                    UsageOptions.createOptions(GlobalSearchScope.projectScope(this.project)), false);
            for (final Usage usage : ImplKt.buildQuery(this.project, target, options).findAll()) {
                uses.add(LibraryIdeCheck.read(() -> usage instanceof final PsiUsage part
                        ? part.getFile().getName() + " " + (part.getFile().getFileDocument()
                                .getLineNumber(part.getRange().getStartOffset()) + 1)
                                + (part.getUsageType() == null ? "" : " (" + part.getUsageType() + ")")
                        : usage.toString()));
            }
        }
        return uses.stream().sorted().toList();
    }

    /**
     * Returns what Find Usages offers to search at the caret.
     *
     * @param editor the editor
     * @return the targets; with several, the IDE asks which one is meant
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private Collection<? extends SearchTarget> targets(@NotNull final Editor editor) throws Exception {
        final PsiFile file = LibraryIdeCheck.read(() -> this.file(editor));
        final DataContext context = SimpleDataContext.builder().add(CommonDataKeys.PROJECT, this.project)
                .add(CommonDataKeys.EDITOR, editor).add(CommonDataKeys.PSI_FILE, file)
                .add(CommonDataKeys.VIRTUAL_FILE, file.getVirtualFile()).build();
        return LibraryIdeCheck.read(() -> {
            final Collection<? extends SearchTarget> found = FindUsagesAction.SEARCH_TARGETS.getData(
                    Utils.createAsyncDataContext(context));
            return found == null ? List.<SearchTarget>of() : found;
        });
    }

    /**
     * Returns the file of an editor.
     *
     * @param editor the editor
     * @return the file
     */
    @NotNull
    private PsiFile file(@NotNull final Editor editor) {
        final PsiFile file = PsiDocumentManager.getInstance(this.project).getPsiFile(editor.getDocument());
        if (file == null) {
            throw new IllegalStateException("The editor shows no file.");
        }
        return file;
    }

    /**
     * Runs Go to Declaration as a click with Ctrl does.
     *
     * @param editor the editor
     * @param offset place of the click
     */
    void go(@NotNull final Editor editor, final int offset) {
        ApplicationManager.getApplication().invokeAndWait(() -> {
            editor.getCaretModel().moveToOffset(offset);
            final AnAction action = ActionManager.getInstance().getAction(IdeActions.ACTION_GOTO_DECLARATION);
            ActionUtil.performAction(action, AnActionEvent.createEvent(action,
                    LibraryIdeCheck.context(this.project, editor), null, ActionPlaces.MOUSE_SHORTCUT,
                    ActionUiKind.NONE, null));
        });
    }

    /**
     * Returns where the caret is.
     *
     * @return the file and the offset, or an empty text without an editor
     */
    @NotNull
    String caret() {
        final String[] caret = {""};
        ApplicationManager.getApplication().invokeAndWait(() -> {
            final Editor shown = FileEditorManager.getInstance(this.project).getSelectedTextEditor();
            final VirtualFile file = shown == null ? null
                    : FileDocumentManager.getInstance().getFile(shown.getDocument());
            caret[0] = file == null ? "" : file.getName() + " " + shown.getCaretModel().getOffset();
        });
        return caret[0];
    }
}
