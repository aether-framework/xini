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

import com.intellij.codeInsight.CodeInsightSettings;
import com.intellij.codeInsight.hint.ParameterInfoControllerBase;
import com.intellij.codeInsight.hint.ParameterInfoListener;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementPresentation;
import com.intellij.codeInsight.lookup.LookupManager;
import com.intellij.codeInsight.lookup.impl.LookupImpl;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.command.undo.UndoManager;
import com.intellij.openapi.editor.Caret;
import com.intellij.openapi.editor.CaretState;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.LogicalPosition;
import com.intellij.openapi.editor.actionSystem.EditorActionManager;
import com.intellij.openapi.editor.actionSystem.TypedAction;
import com.intellij.openapi.editor.impl.EditorImpl;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Checks completion, signature help and the ways to another file while a user types.
 *
 * <p>In all texts of the checks, {@code |} is a caret.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ServerFeatureChecks {

    /**
     * Action of the Enter key in an open list.
     */
    @NotNull
    private static final String ENTER = "EditorChooseLookupItem";

    /**
     * Action of the Tab key in an open list.
     */
    @NotNull
    private static final String TAB = "EditorChooseLookupItemReplace";

    /**
     * How long a list that must not open is waited for, in milliseconds.
     */
    private static final int ABSENCE = 1_500;

    /**
     * Mark of the caret in a text that may hold any other character.
     */
    @NotNull
    private static final String CARET = "<caret>";

    /**
     * First lines of a file that includes a file with keys and a module.
     */
    @NotNull
    private static final String HEAD =
            "#xini 1.1\n#include 'parts/keys.xini'\n#include 'parts/world.xini'\n#scripts allow\n";

    /**
     * Text of the file with the keys.
     */
    @NotNull
    private static final String KEYS = "#xini 1.1\n#scripts allow\nport = 1\nopen calc = ${ 1 }\n"
            + "[db]\nhost = 'a'\nhouse = 2\n[names]\nmax-size = 1\nmax-speed = 2\ngröße = 3\n'a.b' = 4\n"
            + "[names.log-file]\n[über-uns]\n";

    /**
     * Text of the module.
     */
    @NotNull
    private static final String WORLD = "#xini 1.1\n#module world\n#scripts allow\nscript {\n"
            + "    pub fn grow(size: int, by: int) -> int { size + by }\n}\n";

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
     * @param directory directory of the project
     */
    ServerFeatureChecks(@NotNull final LibraryIdeCheck check, @NotNull final Project project,
                        @NotNull final Path directory) {
        this.check = check;
        this.project = project;
        this.folder = directory.resolve("config/typing");
    }

    /**
     * Checks completion.
     *
     * @throws Exception if the IDE cannot answer
     */
    void check() throws Exception {
        this.prepare();
        CheckClock.step("keys, sections, values and types", this::checkData);
        CheckClock.step("paths", this::checkPaths);
        CheckClock.step("scripts", this::checkScripts);
        CheckClock.step("new names", this::checkNewNames);
        CheckClock.step("insertions", this::checkInsertions);
        CheckClock.step("Enter", this::checkEnter);
        CheckClock.step("untyped lists", this::checkUntyped);
        CheckClock.step("help in broken files", this::checkHelpInBrokenFiles);
        CheckClock.step("bracket keys", this::checkBracketKeys);
    }

    /**
     * Checks where no list opens, the parameters of a call, the ways through a file and a session of typing.
     *
     * @param library a file of the library
     * @throws Exception if the IDE cannot answer
     */
    void checkMore(@NotNull final VirtualFile library) throws Exception {
        this.prepare();
        CheckClock.step("no list", () -> this.checkNoList(library));
        CheckClock.step("signature help", this::checkSignatureHelp);
        CheckClock.step("ways", this::checkWays);
        CheckClock.step("session", this::checkSession);
    }

    /**
     * Writes the files that others include.
     *
     * @throws Exception if the files cannot be written
     */
    void prepare() throws Exception {
        Files.createDirectories(this.folder.resolve("parts/deep"));
        Files.writeString(this.folder.resolve("parts/world.xini"), WORLD);
        LibraryIdeCheck.openText(this.project, this.folder.resolve("parts/keys.xini"), KEYS);
    }

    /**
     * Returns the folder with the files that {@link #prepare()} writes.
     *
     * @return the folder
     */
    @NotNull
    Path folder() {
        return this.folder;
    }

    /**
     * Checks that completion ends without a list when the server is stopped.
     *
     * @throws Exception if the IDE cannot answer
     */
    void checkWithoutServer() throws Exception {
        final Editor editor = this.open("stopped.xini", HEAD + "|\n");
        // Opening the file starts the server again. It must know the file before it is stopped.
        this.check.client(this.project);
        this.type(editor, "p");
        this.expectList(editor, "a server that starts again", List.of("port"));
        this.hide();
        this.check.stopServer(this.project);
        this.run(editor, "CodeCompletion");
        this.expectNoList(editor, "there is no list without the server");
    }

    /**
     * Checks the lists for keys, sections, values, types and directives.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkData() throws Exception {
        this.accept("a directive", "#xini 1.1\n|", "#i", List.of("#include", "#include?"), ENTER,
                "#xini 1.1\n#include|");
        this.accept("a type", "a|", ": in", List.of("int"), ENTER, "a: int|");
        this.accept("a key", HEAD + "|", "p", List.of("port"), ENTER, HEAD + "port|");
        this.accept("a key that needs its modifier", HEAD + "|", "cal", List.of("override calc"), ENTER,
                HEAD + "override calc|");
        this.accept("a section", HEAD + "|", "[", List.of("db"), TAB, HEAD + "[db|]");
        this.accept("a key after a dot", HEAD + "db|", ".", List.of("host", "house"), TAB, HEAD + "db.host|");
        this.accept("Enter keeps the text behind the caret", HEAD + "[db]\n|use = 3\n", "ho",
                List.of("host", "house"), ENTER, HEAD + "[db]\nhost|use = 3\n");
        this.accept("Tab replaces the text behind the caret", HEAD + "[db]\n|use = 3\n", "ho",
                List.of("host", "house"), TAB, HEAD + "[db]\nhost| = 3\n");
        this.accept("a value", HEAD + "x: boolean =|", " t", List.of("true"), ENTER, HEAD + "x: boolean = true|");
        this.accept("a value directly behind the sign", HEAD + "x: boolean =|", "t", List.of("true"), ENTER,
                HEAD + "x: boolean = true|");
        this.frame();
        this.accept("a unit", HEAD + "a: duration = 5|", "m", List.of("min", "ms"), ENTER,
                HEAD + "a: duration = 5min|");
    }

    /**
     * Checks the lists in an include path, which open again after a folder.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkPaths() throws Exception {
        final Editor editor = this.open("#xini 1.1\n#include |\n");
        this.type(editor, "'");
        if (!this.expectList(editor, "a path starts with the folders", List.of("parts/"))) {
            return;
        }
        this.run(editor, TAB);
        if (!this.expectList(editor, "the list opens again after a folder",
                List.of("deep/", "keys.xini", "world.xini"))) {
            return;
        }
        this.type(editor, "k");
        this.expectList(editor, "a letter filters the files", List.of("keys.xini"));
        this.run(editor, ENTER);
        this.expectText(editor, "the path is complete", "#xini 1.1\n#include 'parts/keys.xini|'\n");
    }

    /**
     * Checks the lists in scripts, with everything an item writes beside its name.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkScripts() throws Exception {
        this.accept("a function of a module", HEAD + "a = ${ | }\n", "gr", List.of("grow(${0})"), ENTER,
                HEAD + "\nscript {\n    use world::grow;\n}\na = ${ grow(|) }\n");
        this.accept("a name after a module", HEAD + "script {\n    use world:|;\n}\n", ":", List.of("grow"), TAB,
                HEAD + "script {\n    use world::grow|;\n}\n");
        this.accept("a member after a dot", HEAD + "a = ${ \"x\"| }\n", ".ch", List.of("char_at(${0})"), ENTER,
                HEAD + "a = ${ \"x\".char_at(|) }\n");
        this.accept("a filtered list keeps the order of the server",
                HEAD + "script {\n    fn growing() -> int { 1 }\n}\na = ${ | }\n", "gro",
                List.of("growing()", "grow(${0})"), ENTER,
                HEAD + "script {\n    fn growing() -> int { 1 }\n}\na = ${ growing()| }\n");

        final Editor editor = this.open(HEAD + "a = ${ gr| }\n");
        this.run(editor, "CodeCompletion");
        this.expectText(editor, "a call for the only item writes it",
                HEAD + "\nscript {\n    use world::grow;\n}\na = ${ grow(|) }\n");
        this.type(editor, "1)");
        this.expectText(editor, "a typed bracket replaces the one of the item",
                HEAD + "\nscript {\n    use world::grow;\n}\na = ${ grow(1)| }\n");

        // Names are offered below an open bracket too: the list ends where the next key begins.
        final Editor broken = this.open(HEAD + "b = [1, 2\na = ${ | }\n");
        this.type(broken, "gr");
        this.run(broken, "CodeCompletion");
        this.expectText(broken, "names are offered below an open bracket",
                HEAD + "\nscript {\n    use world::grow;\n}\nb = [1, 2\na = ${ grow(|) }\n");

        // The server has nothing to offer inside plain text. The IDE has to stay quiet then, also in its log.
        final Editor plain = this.open(HEAD + "a = \"|\"\n");
        this.type(plain, "gr");
        this.run(plain, "CodeCompletion");
        this.type(plain, "ow");
        this.expectText(plain, "typing goes on where the server offers nothing", HEAD + "a = \"grow|\"\n");
    }

    /**
     * Accepts items at the start, in the middle and at the end of names, with both keys and with one and two carets.
     *
     * <p>The server has no list directly in front of a name in a script, so nothing can be accepted there.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkInsertions() throws Exception {
        final String names = HEAD + "[names]\n";
        final String paths = "#xini 1.1\n";
        final String own = HEAD + "script {\n    fn größer() -> int { 1 }\n}\n";
        final String used = HEAD + "\nscript {\n    use world::grow;\n}\n";
        final List<Insertion> insertions = List.of(
                new Insertion(paths, "#include 'pa|/keys.xini'", "parts/", paths, "#include 'parts/|keys.xini'",
                        "#include 'parts/|keys.xini'"),
                new Insertion(paths, "#include 'pa|rts/keys.xini'", "parts/", paths,
                        "#include 'parts/|rts/keys.xini'", "#include 'parts/|keys.xini'"),
                new Insertion(HEAD + "[db]\n", "hos|t-na = 3", "host", HEAD + "[db]\n", "host|t-na = 3",
                        "host| = 3"),
                new Insertion(HEAD, "a = ${ gr| }", "grow(${0})", used, "a = ${ grow(|) }", "a = ${ grow(|) }"),
                new Insertion(names, "|size = 3", "max-size", names, "max-size|size = 3", "max-size| = 3"),
                new Insertion(names, "max-s|iz-x = 3", "max-size", names, "max-size|iz-x = 3", "max-size| = 3"),
                new Insertion(names, "max-s| = 3", "max-size", names, "max-size| = 3", "max-size| = 3"),
                new Insertion(names, "grö|ße-alt = 3", "größe", names, "größe|ße-alt = 3", "größe| = 3"),
                new Insertion(names, "|ab-c = 3", "\"a.b\"", names, "\"a.b\"|ab-c = 3", "\"a.b\"| = 3"),
                new Insertion(HEAD, "names.ma|x-old = 3", "max-size", HEAD, "names.max-size|x-old = 3",
                        "names.max-size| = 3"),
                new Insertion(HEAD, "po|x-old.max = 3", "port", HEAD, "port|x-old.max = 3", "port|.max = 3"),
                new Insertion(HEAD, "[|db-x]", "names", HEAD, "[names|db-x]", "[names|]"),
                new Insertion(HEAD, "[na|m-old.x]", "names", HEAD, "[names|m-old.x]", "[names|.x]"),
                new Insertion(HEAD, "[names.l|og old]", "log-file", HEAD, "[names.log-file|og old]",
                        "[names.log-file|]"),
                new Insertion(HEAD, "[über-u|n]", "über-uns", HEAD, "[über-uns|n]", "[über-uns|]"),
                new Insertion(HEAD, "[names|] ; note", "names", HEAD, "[names|] ; note", "[names|] ; note"),
                new Insertion(HEAD, "a: in|teger = 1", "int", HEAD, "a: int|teger = 1", "a: int| = 1"),
                new Insertion(HEAD, "a: |int = 1", "string", HEAD, "a: string|int = 1", "a: string| = 1"),
                new Insertion(HEAD, "a: bool = tr|ue", "true", HEAD, "a: bool = true|ue", "a: bool = true|"),
                new Insertion("", "#inc|lude 'a'", "#include?", "", "#include?|lude 'a'", "#include?| 'a'"),
                new Insertion(paths, "#include '|/keys.xini'", "parts/", paths, "#include 'parts/|keys.xini'",
                        "#include 'parts/|keys.xini'"),
                new Insertion(paths, "#include 'pa|x-y.z/keys.xini'", "parts/", paths,
                        "#include 'parts/|x-y.z/keys.xini'", "#include 'parts/|keys.xini'"),
                new Insertion(paths, "#include 'parts/de|/keys.xini'", "deep/", paths,
                        "#include 'parts/deep/|keys.xini'", "#include 'parts/deep/|keys.xini'"),
                new Insertion(paths, "#include 'parts/k|ey-old.xini'", "keys.xini", paths,
                        "#include 'parts/keys.xini|ey-old.xini'", "#include 'parts/keys.xini|'"),
                new Insertion(own, "a = ${ grö|ß + 1 }", "größer()", own, "a = ${ größer()|ß + 1 }",
                        "a = ${ größer()| + 1 }"),
                new Insertion(HEAD, "a = ${ gr|ow-1 }", "grow(${0})", used, "a = ${ grow(|)ow-1 }",
                        "a = ${ grow(|)-1 }"),
                new Insertion(HEAD, "a = ${ gro| }", "grow(${0})", used, "a = ${ grow(|) }",
                        "a = ${ grow(|) }"),
                new Insertion(HEAD, "a = ${ \"x\".ch|ar }", "char_at(${0})", HEAD, "a = ${ \"x\".char_at(|)ar }",
                        "a = ${ \"x\".char_at(|) }"));
        final CodeInsightSettings settings = CodeInsightSettings.getInstance();
        final boolean single = settings.AUTOCOMPLETE_ON_CODE_COMPLETION;
        settings.AUTOCOMPLETE_ON_CODE_COMPLETION = false;
        final long start = System.nanoTime();
        try {
            for (final Insertion insertion : insertions) {
                for (final int carets : new int[] {1, 2}) {
                    this.insert(insertion, ENTER, carets, insertion.entered());
                    this.insert(insertion, TAB, carets, insertion.tabbed());
                }
            }
        } finally {
            settings.AUTOCOMPLETE_ON_CODE_COMPLETION = single;
        }
        final long seconds = (System.nanoTime() - start) / 1_000_000_000L;
        LibraryIdeCheck.say(insertions.size() * 4 + " insertions took " + seconds + " s");
    }

    /**
     * Calls the list, accepts one item and compares the whole text.
     *
     * @param insertion the item and its place
     * @param key action that accepts
     * @param carets how often the line stands in the file, each time with a caret
     * @param line line with the item
     * @throws Exception if the IDE cannot answer
     */
    private void insert(@NotNull final Insertion insertion, @NotNull final String key, final int carets,
                        @NotNull final String line) throws Exception {
        final String place = insertion.line() + " with " + key + " at " + carets;
        final Editor editor = this.open(insertion.head() + (insertion.line() + "\n").repeat(carets));
        final boolean[] chosen = {false};
        final List<String> found = new ArrayList<>();
        // The server may still read the file, so the list is called until it has the item.
        LibraryIdeCheck.await(5 * LibraryIdeCheck.PATIENCE, () -> {
            this.run(editor, "CodeCompletion");
            found.clear();
            found.addAll(items(editor));
            ApplicationManager.getApplication().invokeAndWait(() -> {
                final LookupImpl list = (LookupImpl) LookupManager.getActiveLookup(editor);
                if (list != null) {
                    list.getItems().stream().filter(item -> insertion.item().equals(item.getLookupString()))
                            .findFirst().ifPresent(item -> {
                                list.setCurrentItem(item);
                                chosen[0] = true;
                            });
                }
            });
            return chosen[0];
        });
        this.check.expect("the list has " + insertion.item() + " in " + place, chosen[0], found);
        if (chosen[0]) {
            this.run(editor, key);
            final String shown = shown(editor);
            this.check.expect("the item is written in " + place,
                    shown.equals(insertion.accepted() + (line + "\n").repeat(carets)), shown);
        }
    }

    /**
     * Checks what Enter does in an open list when the word before the caret is complete.
     *
     * <p>It breaks the line where the item would add nothing. It writes the item where that adds something, and where
     * the user has chosen it.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkEnter() throws Exception {
        LibraryIdeCheck.openText(this.project, this.folder.resolve("parts/more.xini"),
                "#xini 1.1\nports = 1\n[names-old]\n[a1]\nport = 1\nports = 1\n"
                        + "[a2]\nport = 1\nports = 1\n");
        final String more = HEAD + "#include 'parts/more.xini'\n";
        final String data = more + "[main]\n";
        final String script = HEAD + "script {\n    fn f(count: int) -> int {\n        let counter = count;\n";
        final List<Line> lines = List.of(
                new Line(data, "flag: bool = tru|", "e", "flag: bool = true\n|", ""),
                new Line(data, "wait: duration = 30mi|", "n", "wait: duration = 30min\n|", ""),
                new Line(data, "size: in|", "t", "size: int\n|", ""),
                new Line(more, "a@.por|", "t", "a@.port\n|", ""),
                new Line(more, "[a@]\npor|", "t", "[a@]\nport\n|", ""),
                new Line(more, "[name|", "s", "[names\n|", ""),
                new Line(script, "        let x@ = coun|", "t",
                        "        let x@ = count\n        |", "    }\n}\n"));
        for (final Line line : lines) {
            for (final int carets : new int[] {1, 2}) {
                final String place = line.typed() + line.last() + " at " + carets;
                final Editor editor = this.open(line.head() + numbered(line.typed(), carets) + line.tail());
                this.type(editor, line.last());
                final boolean open = !items(editor).isEmpty();
                LibraryIdeCheck.say("the list is " + (open ? "open" : "closed") + " behind " + place);
                this.run(editor, open ? ENTER : "EditorEnter");
                this.expectText(editor, "Enter breaks the line behind " + place,
                        line.head() + numbered(line.broken(), carets) + line.tail());
                this.expectClosed(editor, "Enter closes the list behind " + place);
            }
        }
        for (final int carets : new int[] {1, 2}) {
            final Editor tabbed = this.open(data + "size: in|\n".repeat(carets));
            this.type(tabbed, "t");
            if (this.expectList(tabbed, "a complete type at " + carets, List.of("int", "bigint"))) {
                this.run(tabbed, TAB);
                this.expectText(tabbed, "Tab accepts a complete type at " + carets,
                        data + "size: int|\n".repeat(carets));
            }
            final Editor chosen = this.open(data + "size: in|\n".repeat(carets));
            this.type(chosen, "t");
            if (this.expectList(chosen, "a type to choose at " + carets, List.of("int", "bigint"))) {
                this.run(chosen, "EditorDown");
                this.run(chosen, ENTER);
                this.expectText(chosen, "Enter writes the item that was chosen at " + carets,
                        data + "size: bigint|\n".repeat(carets));
            }
            final Editor same = this.open(data + "size: in|\n".repeat(carets));
            this.type(same, "t");
            if (this.expectList(same, "a complete type to choose at " + carets, List.of("int", "bigint"))) {
                this.run(same, "EditorDown");
                this.run(same, "EditorUp");
                this.run(same, ENTER);
                this.expectText(same, "Enter accepts the chosen item that is complete at " + carets,
                        data + "size: int|\n".repeat(carets));
            }
        }
        this.accept("a complete key that needs its modifier", HEAD + "|", "calc", List.of("override calc"), ENTER,
                HEAD + "override calc|");
        this.accept("a complete name of a function", HEAD + "a = ${ | }\n", "grow", List.of("grow(${0})"), ENTER,
                HEAD + "\nscript {\n    use world::grow;\n}\na = ${ grow(|) }\n");

        final Editor undone = this.open(data + "size: in|\n");
        this.type(undone, "t");
        if (this.expectList(undone, "a type before a line break", List.of("int", "bigint"))) {
            this.run(undone, ENTER);
            ApplicationManager.getApplication().invokeAndWait(() -> UndoManager.getInstance(this.project)
                    .undo(FileEditorManager.getInstance(this.project).getSelectedEditor()));
            this.expectText(undone, "the line break is taken back in one step", data + "size: int|\n");
        }
    }

    /**
     * Repeats a line.
     *
     * @param line the line, in which {@code @} stands for its number
     * @param count how often it is written
     * @return the lines
     */
    @NotNull
    private static String numbered(@NotNull final String line, final int count) {
        final StringBuilder lines = new StringBuilder();
        for (int number = 1; number <= count; number++) {
            lines.append(line.replace('@', (char) ('0' + number))).append('\n');
        }
        return lines.toString();
    }

    /**
     * Checks that a new key can be typed while the list shows a longer one.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkNewNames() throws Exception {
        for (final String typed : List.of("ho = 1", "ho=1", "ho: int = 1", "ho.st = 1")) {
            final Editor editor = this.open(HEAD + "[db]\n|\n");
            this.run(editor, "CodeCompletion");
            if (this.expectList(editor, "a key before " + typed, List.of("host", "house"))) {
                this.type(editor, typed);
                this.expectText(editor, "the typed key stays in " + typed, HEAD + "[db]\n" + typed + "|\n");
            }
        }
    }

    /**
     * Checks the places without a list, and that a second call gives the same list.
     *
     * @param library a file of the library
     * @throws Exception if the IDE cannot answer
     */
    private void checkNoList(@NotNull final VirtualFile library) throws Exception {
        final Editor twice = this.open(HEAD + "ho|\n[db]\n");
        this.run(twice, "CodeCompletion");
        final List<String> first = items(twice);
        this.hide();
        this.run(twice, "CodeCompletion");
        this.check.expect("a second call gives the same list", first.equals(items(twice)), first);
        this.hide();

        final Editor plain = this.open("plain.ini", "[a]\nb = ${ | }\n");
        this.type(plain, "cla");
        this.expectNoList(plain, "an INI file has no list for scripts");
        final Editor text = LibraryIdeCheck.openEditor(this.project, library);
        ApplicationManager.getApplication().invokeAndWait(() ->
                UIUtil.markAsShowing(text.getContentComponent(), true));
        this.run(text, "CodeCompletion");
        this.expectNoList(text, "a file of the library has no list");
    }

    /**
     * Checks that the parameters appear at a bracket and that a comma goes on to the next one.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkSignatureHelp() throws Exception {
        final List<String> seen = new CopyOnWriteArrayList<>();
        ParameterInfoListener.EP_NAME.getPoint().registerExtension(new ParameterInfoListener() {
            @Override
            public void hintUpdated(@NotNull final ParameterInfoControllerBase.Model model) {
                if (!model.signatures.isEmpty() && model.signatures.getFirst()
                        instanceof final ParameterInfoControllerBase.SignatureItem item) {
                    seen.add(model.current + " " + item.text);
                }
            }

            @Override
            public void hintHidden(@NotNull final Project hidden) {
                // The checks look only at what is shown.
            }
        }, this.project);
        final Editor editor = this.open("call.xini",
                HEAD + "script {\n    use world::grow;\n}\na = ${ grow| }\n");
        this.type(editor, "(");
        this.check.expect("a bracket shows the parameters", LibraryIdeCheck.await(() ->
                seen.contains("0 fn grow(size: int, by: int) -> int")), seen);
        this.type(editor, "1,");
        this.check.expect("a comma goes on to the next parameter", LibraryIdeCheck.await(() ->
                seen.contains("1 fn grow(size: int, by: int) -> int")), seen);
    }

    /**
     * Checks Enter when a list opened by itself and nothing was typed for it: it breaks the line where a value may go
     * on below, and accepts the first item in the middle of a name. An item is accepted everywhere when it is chosen,
     * with Tab, or when the list was asked for.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkUntyped() throws Exception {
        final String values = HEAD + "[main]\n";
        final String script = HEAD + "script {\n    use world:|;\n}\n";
        for (final Untyped place : List.of(
                new Untyped(values, "f@: bool |", "=", "true"),
                new Untyped(values, "f@: bool =|", " ", "true"),
                new Untyped(HEAD, "db|", ".", "host"),
                new Untyped(HEAD, "|", "[", "db"),
                new Untyped("#xini 1.1\n", "#include |", "'", "parts/"),
                new Untyped("#xini 1.1\n", "#include 'parts|'", "/", "deep/"))) {
            for (final int carets : new int[] {1, 2}) {
                this.checkUntyped(place.typed() + " at " + carets, place.head() + numbered(place.line(), carets),
                        place.last(), place.first());
            }
        }
        this.checkUntyped(":: at 1", script, ":", "grow");
        this.checkUntyped(":: at 2", script.replace("    use world:|;\n", "    use world:|;\n".repeat(2)), ":", "grow");

        for (final int carets : new int[] {1, 2}) {
            final Editor spaced = this.open(values + numbered("f@: bool |", carets));
            this.type(spaced, "=");
            this.expectList(spaced, "the values before a number at " + carets, List.of("true", "false"));
            this.type(spaced, " ");
            items(spaced);
            this.type(spaced, "1");
            this.expectText(spaced, "typing goes on behind an open list at " + carets,
                    values + numbered("f@: bool = 1|", carets));
            final Editor key = this.open(HEAD + "po|\n".repeat(carets));
            this.type(key, "r");
            items(key);
            this.type(key, " = 1");
            this.expectText(key, "a value behind a key inserts no item at " + carets,
                    HEAD + "por = 1|\n".repeat(carets));
        }
    }

    /**
     * Checks the keys in one list that opened by itself and that nothing was typed for.
     *
     * @param what what is checked
     * @param marked text of the file with the carets
     * @param last character that opens the list
     * @param first first item of the list
     * @throws Exception if the IDE cannot answer
     */
    private void checkUntyped(@NotNull final String what, @NotNull final String marked, @NotNull final String last,
                              @NotNull final String first) throws Exception {
        final Editor plain = this.open(marked);
        this.type(plain, last);
        items(plain);
        this.hide();
        final String open = shown(plain);
        this.run(plain, "EditorEnter");
        final String broken = shown(plain);

        final Editor entered = this.open(marked);
        this.type(entered, last);
        if (!this.expectList(entered, "nothing typed behind " + what, List.of(first))) {
            return;
        }
        this.run(entered, ENTER);
        final boolean breaks = "=[{(,".contains(last.isBlank() ? "=" : last);
        final String expected = breaks ? broken : open.replace("|", first + "|");
        this.check.expect((breaks ? "Enter breaks the line behind " : "Enter accepts the first item behind ") + what,
                LibraryIdeCheck.await(1, () -> expected.equals(shown(entered))), shown(entered));

        // a value that stands directly behind the sign brings the blank, which the platform writes at the last
        // caret only
        final int sign = open.lastIndexOf("=|");
        final String spaced = sign < 0 ? open : open.substring(0, sign) + "= " + open.substring(sign + 1);
        final String written = spaced.replace("|", first + "|");
        final Editor chosen = this.open(marked);
        this.type(chosen, last);
        if (this.expectList(chosen, "an item to choose behind " + what, List.of(first))) {
            this.run(chosen, "EditorDown");
            this.run(chosen, "EditorUp");
            this.run(chosen, ENTER);
            this.expectText(chosen, "Enter writes the chosen item behind " + what, written);
        }
        final Editor tabbed = this.open(marked);
        this.type(tabbed, last);
        if (this.expectList(tabbed, "an item for Tab behind " + what, List.of(first))) {
            this.run(tabbed, TAB);
            this.expectText(tabbed, "Tab writes the item behind " + what, written);
        }
        final Editor called = this.open(open);
        this.run(called, "CodeCompletion");
        if (this.expectList(called, "a list that was asked for behind " + what, List.of(first))) {
            this.run(called, ENTER);
            this.expectText(called, "Enter writes the item of a list that was asked for behind " + what,
                    written);
        }
    }

    /**
     * Checks completion where a file does not ask to run scripts and below a list that was never closed.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkHelpInBrokenFiles() throws Exception {
        final String silent = "#xini 1.1\n#include 'parts/world.xini'\nscript {\n    use world::grow;\n"
                + "    fn f(count: int) -> int {\n        ";
        this.accept("a parameter without a request to run scripts", silent + "|\n    }\n}\n", "coun",
                List.of("count"), ENTER, silent + "count|\n    }\n}\n");
        this.accept("a key below an open bracket", HEAD + "b = [1, 2\n\n|\n", "po", List.of("port"), ENTER,
                HEAD + "b = [1, 2\n\nport|\n");
    }

    /**
     * Presses the key of an opening bracket in an unfinished function and then Enter, in a long and in a short file.
     *
     * <p>On many keyboards the bracket is typed with Alt Gr, which arrives as a character with that key held.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkBracketKeys() throws Exception {
        final String rules;
        try (InputStream text = ServerFeatureChecks.class.getResourceAsStream("/rules.xini")) {
            rules = new String(text.readAllBytes(), StandardCharsets.UTF_8);
        }
        final String small = "#xini 1\n#scripts allow\n\nscript {\n    fn test(total: int) -> int " + CARET
                + "\n}\n\n[example]\nsmall_order: int = ${ 1 }\nlarge_order: int = ${ 2 }\n";
        for (final String text : List.of(rules, small)) {
            final int caret = text.indexOf(CARET);
            final int start = text.lastIndexOf('\n', caret) + 1;
            final String indent = " ".repeat(text.indexOf("fn", start) - start);
            final String block = "{\n" + indent + "    " + CARET + "\n" + indent + "}";
            for (final int held : new int[] {0, InputEvent.ALT_GRAPH_DOWN_MASK}) {
                final String what = " in " + text.lines().count() + " lines with " + held;
                final Editor editor = this.openAt(text);
                this.press(editor, '{', held);
                this.expectAt(editor, "the key of a bracket closes it" + what, text.replace(CARET, "{" + CARET + "}"));
                this.run(editor, "EditorEnter");
                this.expectAt(editor, "Enter opens the block" + what, text.replace(CARET, block));

                final Editor lone = this.openAt(text.replace(CARET, "{" + CARET));
                this.run(lone, "EditorEnter");
                this.expectAt(lone, "Enter closes a lone bracket" + what, text.replace(CARET, block));
            }
        }
    }

    /**
     * Opens a text that may hold the character that marks a caret in the other checks.
     *
     * @param text the text with {@link #CARET}
     * @return the editor
     * @throws IOException if the file cannot be written
     */
    @NotNull
    private Editor openAt(@NotNull final String text) throws IOException {
        final Editor editor = this.open("|");
        ApplicationManager.getApplication().invokeAndWait(() -> {
            WriteCommandAction.runWriteCommandAction(this.project,
                    () -> editor.getDocument().setText(text.replace(CARET, "")));
            editor.getCaretModel().moveToOffset(text.indexOf(CARET));
        });
        return editor;
    }

    /**
     * Compares the text and the caret of an editor.
     *
     * @param editor the editor
     * @param expectation what is expected
     * @param text the text with {@link #CARET}
     * @throws Exception if the IDE cannot answer
     */
    private void expectAt(@NotNull final Editor editor, @NotNull final String expectation,
                          @NotNull final String text) throws Exception {
        final StringBuilder found = new StringBuilder();
        final boolean holds = LibraryIdeCheck.await(1, () -> {
            ApplicationManager.getApplication().invokeAndWait(() -> {
                found.setLength(0);
                found.append(editor.getDocument().getText()).insert(editor.getCaretModel().getOffset(), CARET);
            });
            return text.contentEquals(found);
        });
        final int from = Math.max(0, found.indexOf(CARET) - 60);
        this.check.expect(expectation, holds, found.substring(from, Math.min(found.length(), from + 160)));
    }

    /**
     * Sends the event of a typed key to an editor.
     *
     * @param editor the editor
     * @param typed character of the key
     * @param held modifiers of the event
     */
    private void press(@NotNull final Editor editor, final char typed, final int held) {
        ApplicationManager.getApplication().invokeAndWait(() -> ((EditorImpl) editor).processKeyTyped(
                new KeyEvent(editor.getContentComponent(), KeyEvent.KEY_TYPED, System.currentTimeMillis(), held,
                        KeyEvent.VK_UNDEFINED, typed)));
    }

    /**
     * Types a small file line by line, as a user does, and ends each line with Enter.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkSession() throws Exception {
        final Editor editor = this.open("|");
        for (final String line : List.of("#xini 1.1", "#include 'parts/world.xini'", "#scripts allow", "", "[server]",
                "port: int = 8080", "debug = true", "size: int", "hosts = ['a', 'b']",
                "total = ${ self.port + 1 }", "script {", "fn twice(n: int) -> int {", "let m = n * 2;", "tw")) {
            this.type(editor, line);
            Thread.sleep(500);
            this.enter(editor);
        }
        this.expectText(editor, "a file that is typed line by line reads as it was typed", """
                #xini 1.1
                #include 'parts/world.xini'
                #scripts allow

                [server]
                port: int = 8080
                debug = true
                size: int
                hosts = ['a', 'b']
                total = ${ self.port + 1 }
                script {
                    fn twice(n: int) -> int {
                        let m = n * 2;
                        twice(|)
                    }
                }""");
    }

    /**
     * Checks the ways to an included file and to an overridden key.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void checkWays() throws Exception {
        for (final String path : List.of("'par|ts/keys.xini'", "'parts/ke|ys.xini'")) {
            this.expectWay("GotoDeclaration", "#xini 1.1\n#include " + path + "\n", "keys.xini 0");
        }
        this.expectWay("GotoSuperMethod", HEAD + "override ca|lc = 2\n", "keys.xini 3");
    }

    /**
     * Expects an action to lead to another file.
     *
     * @param action the action
     * @param marked text of the file it starts in
     * @param target name of the file it leads to and zero-based line
     * @throws Exception if the IDE cannot answer
     */
    private void expectWay(@NotNull final String action, @NotNull final String marked,
                           @NotNull final String target) throws Exception {
        final Editor editor = this.open("way.xini", marked);
        final String[] caret = {""};
        // The server may still read the file, so the action is repeated until it has an answer.
        this.check.expect(action + " leads to " + target, LibraryIdeCheck.await(() -> {
            this.run(editor, action);
            Thread.sleep(200);
            caret[0] = OverrideChecks.caret(this.project);
            return target.equals(caret[0]);
        }), caret[0]);
    }

    /**
     * Accepts the frame of a loop at a nested place, which the list shows by its label.
     *
     * @throws Exception if the IDE cannot answer
     */
    private void frame() throws Exception {
        final Editor editor = this.open(HEAD + "script {\n    fn f() {\n        |\n    }\n}\n");
        this.type(editor, "fo");
        final List<String> shown = new ArrayList<>();
        final boolean labelled = LibraryIdeCheck.await(() -> {
            shown.clear();
            ApplicationManager.getApplication().invokeAndWait(() -> {
                if (LookupManager.getActiveLookup(editor) instanceof final LookupImpl list) {
                    for (final LookupElement item : list.getItems()) {
                        final LookupElementPresentation presentation = new LookupElementPresentation();
                        item.renderElement(presentation);
                        shown.add(presentation.getItemText());
                    }
                }
            });
            return shown.size() > 1 && shown.get(1).equals("for … in … { }");
        });
        this.check.expect("the list shows a frame by its label", labelled, shown);
        if (!labelled) {
            return;
        }
        this.run(editor, "EditorDown");
        this.run(editor, ENTER);
        this.expectText(editor, "a frame is written at the indent of its line with the caret in its gap",
                HEAD + "script {\n    fn f() {\n        for | in  {\n            \n        }\n    }\n}\n");
    }

    /**
     * Types a text, accepts the first item of the list that opens, and takes it back.
     *
     * @param what what is completed
     * @param marked text of the file
     * @param typed what is typed
     * @param first first items of the list
     * @param key action that accepts
     * @param accepted text after it
     * @throws Exception if the IDE cannot answer
     */
    private void accept(@NotNull final String what, @NotNull final String marked, @NotNull final String typed,
                        @NotNull final List<String> first, @NotNull final String key,
                        @NotNull final String accepted) throws Exception {
        final Editor editor = this.open(marked);
        this.type(editor, typed);
        if (!this.expectList(editor, what, first)) {
            return;
        }
        final String before = editor.getDocument().getText();
        this.run(editor, key);
        this.expectText(editor, what + " is written", accepted);
        ApplicationManager.getApplication().invokeAndWait(() -> UndoManager.getInstance(this.project)
                .undo(FileEditorManager.getInstance(this.project).getSelectedEditor()));
        this.check.expect(what + " is taken back in one step", before.equals(editor.getDocument().getText()),
                shown(editor));
    }

    /**
     * Expects a list with some items at its start and each item once.
     *
     * @param editor editor of the list
     * @param what what is completed
     * @param first first items of the list
     * @return whether it has them
     * @throws Exception if the IDE cannot answer
     */
    private boolean expectList(@NotNull final Editor editor, @NotNull final String what,
                               @NotNull final List<String> first) throws Exception {
        final List<String> found = new ArrayList<>();
        final boolean holds = LibraryIdeCheck.await(() -> {
            found.clear();
            found.addAll(items(editor));
            return found.size() >= first.size() && found.subList(0, first.size()).equals(first)
                    && found.size() == found.stream().distinct().count();
        });
        this.check.expect("the list opens: " + what, holds, found);
        return holds;
    }

    /**
     * Expects that no list opens.
     *
     * @param editor the editor
     * @param expectation what is expected
     * @throws Exception if the IDE cannot answer
     */
    private void expectNoList(@NotNull final Editor editor, @NotNull final String expectation) throws Exception {
        final List<String> found = items(editor);
        this.check.expect(expectation, found.isEmpty(), found);
        this.hide();
    }

    /**
     * Expects that no list is open at this moment.
     *
     * @param editor the editor
     * @param expectation what is expected
     */
    private void expectClosed(@NotNull final Editor editor, @NotNull final String expectation) {
        final List<Boolean> open = new ArrayList<>();
        ApplicationManager.getApplication().invokeAndWait(
                () -> open.add(LookupManager.getActiveLookup(editor) != null));
        this.check.expect(expectation, !open.getFirst(), "a list is open: " + open.getFirst());
    }

    /**
     * Waits for a text.
     *
     * @param editor its editor
     * @param expectation what is expected
     * @param marked the text
     * @throws Exception if the IDE cannot answer
     */
    private void expectText(@NotNull final Editor editor, @NotNull final String expectation,
                            @NotNull final String marked) throws Exception {
        this.check.expect(expectation, LibraryIdeCheck.await(() -> marked.equals(shown(editor))), shown(editor));
    }

    /**
     * Opens the file that most checks type in.
     *
     * <p>They share one file, because the server may not know a new one yet when the first character is typed.
     *
     * @param marked its text
     * @return the editor
     * @throws IOException if the file cannot be written
     */
    @NotNull
    private Editor open(@NotNull final String marked) throws IOException {
        return this.open("typed.xini", marked);
    }

    /**
     * Opens a file as if its window were visible, because lists open by themselves only there.
     *
     * @param name name of the file
     * @param marked its text
     * @return the editor
     * @throws IOException if the file cannot be written
     */
    @NotNull
    private Editor open(@NotNull final String name, @NotNull final String marked) throws IOException {
        this.hide();
        final String text = marked.replace("|", "");
        final Editor editor = LibraryIdeCheck.openText(this.project, this.folder.resolve(name), text);
        ApplicationManager.getApplication().invokeAndWait(() -> {
            WriteCommandAction.runWriteCommandAction(this.project, () -> editor.getDocument().setText(text));
            final List<CaretState> carets = new ArrayList<>();
            for (int at = marked.indexOf('|'); at >= 0; at = marked.indexOf('|', at + 1)) {
                final LogicalPosition caret = editor.offsetToLogicalPosition(at - carets.size());
                carets.add(new CaretState(caret, caret, caret));
            }
            editor.getCaretModel().setCaretsAndSelections(carets);
            UIUtil.markAsShowing(editor.getContentComponent(), true);
        });
        return editor;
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
     * Runs an action in an editor.
     *
     * @param editor the editor
     * @param id name of the action
     */
    private void run(@NotNull final Editor editor, @NotNull final String id) {
        ApplicationManager.getApplication().invokeAndWait(() -> {
            final AnAction action = ActionManager.getInstance().getAction(id);
            ActionUtil.performAction(action, AnActionEvent.createEvent(action,
                    LibraryIdeCheck.context(this.project, editor), null, ActionPlaces.KEYBOARD_SHORTCUT,
                    ActionUiKind.NONE, null));
        });
    }

    /**
     * Presses Enter as the keyboard does: it belongs to the list only while the user sees one. A list that is still
     * being computed is open already but does not take the key.
     *
     * @param editor the editor
     */
    private void enter(@NotNull final Editor editor) {
        ApplicationManager.getApplication().invokeAndWait(() -> this.run(editor,
                EditorActionManager.getInstance().getActionHandler(ENTER).isEnabled(editor,
                        editor.getCaretModel().getCurrentCaret(), LibraryIdeCheck.context(this.project, editor))
                        ? ENTER : "EditorEnter"));
    }

    /**
     * Closes the list.
     */
    private void hide() {
        ApplicationManager.getApplication().invokeAndWait(() -> LookupManager.hideActiveLookup(this.project));
    }

    /**
     * Returns the items of the list once it is complete.
     *
     * @param editor its editor
     * @return the texts the items insert, or none when no complete list opens within the wait
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private static List<String> items(@NotNull final Editor editor) throws Exception {
        final List<String> items = new ArrayList<>();
        final long end = System.nanoTime() + ABSENCE * 1_000_000L;
        while (items.isEmpty() && System.nanoTime() < end) {
            ApplicationManager.getApplication().invokeAndWait(() -> {
                final LookupImpl list = (LookupImpl) LookupManager.getActiveLookup(editor);
                if (list != null && !list.isCalculating()) {
                    list.getItems().stream().map(LookupElement::getLookupString).forEach(items::add);
                }
            });
            Thread.sleep(50);
        }
        return items;
    }

    /**
     * Returns the text of an editor with its carets.
     *
     * @param editor the editor
     * @return the text
     */
    @NotNull
    private static String shown(@NotNull final Editor editor) {
        final StringBuilder shown = new StringBuilder();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            shown.append(editor.getDocument().getText());
            for (final Caret caret : editor.getCaretModel().getAllCarets().reversed()) {
                shown.insert(caret.getOffset(), '|');
            }
        });
        return shown.toString();
    }

    /**
     * A place where one character opens a list.
     *
     * @param head text above the line
     * @param line the line with the caret, {@code @} stands for its number
     * @param last character that opens the list
     * @param first first item of the list
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Untyped(@NotNull String head, @NotNull String line, @NotNull String last, @NotNull String first) {

        /**
         * Returns the line as it reads when the list opens.
         *
         * @return the line without the caret
         */
        @NotNull
        String typed() {
            return this.line.replace("|", this.last);
        }
    }

    /**
     * A line whose last word is completed by one more letter.
     *
     * @param head text before the lines
     * @param typed the line without that letter, with its caret; {@code @} stands for its number
     * @param last the letter
     * @param broken the line after Enter, with its caret
     * @param tail text behind the lines
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Line(@NotNull String head, @NotNull String typed, @NotNull String last, @NotNull String broken,
                        @NotNull String tail) {
    }

    /**
     * An item to accept in a line, and the text after it.
     *
     * @param head text above the line
     * @param line the line with its caret
     * @param item text the item inserts
     * @param accepted text above the line after the item was accepted
     * @param entered the line after Enter
     * @param tabbed the line after Tab
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Insertion(@NotNull String head, @NotNull String line, @NotNull String item,
                             @NotNull String accepted, @NotNull String entered, @NotNull String tabbed) {
    }
}
