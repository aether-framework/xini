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

import com.intellij.codeInsight.breadcrumbs.FileBreadcrumbsCollector;
import com.intellij.codeInsight.folding.CodeFoldingManager;
import com.intellij.codeInsight.highlighting.HighlightUsagesHandler;
import com.intellij.codeInsight.highlighting.HighlightUsagesHandlerBase;
import com.intellij.ide.structureView.StructureView;
import com.intellij.ide.structureView.StructureViewBuilder;
import com.intellij.ide.structureView.StructureViewModel;
import com.intellij.ide.structureView.TreeBasedStructureViewBuilder;
import com.intellij.ide.util.treeView.smartTree.TreeElement;
import com.intellij.lang.LanguageStructureViewBuilder;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.FoldRegion;
import com.intellij.openapi.editor.impl.stickyLines.StickyLinesCollector;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.ProperTextRange;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.LspClientManager;
import com.intellij.platform.lsp.api.LspIntegrationProvider;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.ui.components.breadcrumbs.Crumb;
import com.intellij.ui.components.breadcrumbs.StickyLineInfo;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;

/**
 * Looks at the structure view, the breadcrumbs, the sticky lines, the folds and the highlighted names of a XINI file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class StructureChecks {

    /**
     * Text of the file whose structure is checked.
     */
    @NotNull
    private static final String TEXT = """
            #xini 1.1
            #scripts allow
            #define DEV
            [db]
            url = "x"
            #if DEV
            port = 1
            #endif
            list = [
                1,
                2
            ]

            script {
                /// Doubles.
                fn double(a: int) -> int {
                    let x = a * 2;
                    x
                }

                fn one() -> int { double(1) }
                fn address() -> string { root.db.url }
            }
            """;

    /**
     * The open editor of the file, once {@link #check(Project, Path)} has run.
     */
    private Editor structure;

    /**
     * Check that counts the failures.
     */
    @NotNull
    private final LibraryIdeCheck check;

    /**
     * Creates the checks.
     *
     * @param check check that counts the failures
     */
    StructureChecks(@NotNull final LibraryIdeCheck check) {
        this.check = check;
    }

    /**
     * Runs the checks.
     *
     * @param project project with a running language server
     * @param directory directory of the project
     * @throws Exception if the IDE cannot answer
     */
    void check(@NotNull final Project project, @NotNull final Path directory) throws Exception {
        final Editor opened = LibraryIdeCheck.openText(project, directory.resolve("config/structure.xini"), TEXT);
        final PsiFile file = fileOf(project, opened);
        this.checkOutline(file, opened);
        this.checkCrumbs(project, opened);
        final Editor editor = this.checkFolds(project, opened);
        this.checkHighlights(project, file, editor);
        this.checkFoldsWhileTyping(project, editor);
        this.structure = editor;
        this.checkLongFile(project, directory);
    }

    /**
     * Checks that the structure view lists the functions of a script directly after opening, and follows the caret.
     *
     * @param file open file
     * @param editor its editor
     * @throws Exception if the IDE cannot answer
     */
    private void checkOutline(@NotNull final PsiFile file, @NotNull final Editor editor) throws Exception {
        final StructureViewBuilder builder = LanguageStructureViewBuilder.getInstance().getStructureViewBuilder(file);
        this.check.expect("the structure view is that of XINI and not that of the server", builder != null
                && builder.getClass().getName().startsWith("de.splatgames.aether.xini.intellij.structure."), builder);
        final StructureViewModel model = LibraryIdeCheck.read(() ->
                ((TreeBasedStructureViewBuilder) builder).createStructureViewModel(editor));
        try {
            final List<String> outline = LibraryIdeCheck.read(() -> outline(model.getRoot()));
            this.check.expect("the structure view lists the functions of a script directly after opening",
                    outline.equals(List.of("structure.xini", "db", "url", "port #if DEV", "list", "script",
                            "double(a: int)", "one()", "address()")),
                    outline);
            caret(editor, "let x");
            final Object current = LibraryIdeCheck.read(model::getCurrentEditorElement);
            this.check.expect("the structure view marks the function around the caret", current instanceof PsiElement
                    && LibraryIdeCheck.read(() -> ((PsiElement) current).getText().startsWith("fn double")), current);
        } finally {
            Disposer.dispose(model);
        }
    }

    /**
     * Lists what the structure view shows for a file.
     *
     * @param file open file
     * @param editor its editor
     * @return the name of each entry with the grey text behind it, each before those below it
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    static List<String> outlineOf(@NotNull final PsiFile file, @NotNull final Editor editor) throws Exception {
        final StructureViewBuilder builder = LanguageStructureViewBuilder.getInstance().getStructureViewBuilder(file);
        final StructureViewModel model = LibraryIdeCheck.read(() ->
                ((TreeBasedStructureViewBuilder) builder).createStructureViewModel(editor));
        try {
            return LibraryIdeCheck.read(() -> outline(model.getRoot()));
        } finally {
            Disposer.dispose(model);
        }
    }

    /**
     * Checks the breadcrumbs and the sticky lines in a function.
     *
     * @param project project of the editor
     * @param editor open file
     * @throws Exception if the IDE cannot answer
     */
    private void checkCrumbs(@NotNull final Project project, @NotNull final Editor editor) throws Exception {
        final VirtualFile file = FileDocumentManager.getInstance().getFile(editor.getDocument());
        final List<String> crumbs = LibraryIdeCheck.read(() -> {
            final List<String> texts = new ArrayList<>();
            for (final Crumb crumb : FileBreadcrumbsCollector.findBreadcrumbsCollector(project, file)
                    .computeCrumbs(file, editor.getDocument(), TEXT.indexOf("let x"), true)) {
                texts.add(crumb.getText());
            }
            return texts;
        });
        this.check.expect("the breadcrumbs name the function around the caret",
                crumbs.equals(List.of("db", "script", "double(a: int)")), crumbs);
        final List<Integer> lines = LibraryIdeCheck.read(() -> new StickyLinesCollector(project, editor.getDocument())
                .collectLines(file, new EmptyProgressIndicator()).stream()
                .map(StickyLineInfo::textOffset).toList());
        for (final String line : List.of("[db]", "script {", "fn double")) {
            this.check.expect("the line can stick to the top: " + line, lines.contains(TEXT.indexOf(line)), lines);
        }
    }

    /**
     * Checks that every part folds once, also after the server has answered, and that a folded function keeps its first
     * line.
     *
     * @param project project of the editor
     * @param shown open file
     * @return the editor that shows the file now
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private Editor checkFolds(@NotNull final Project project, @NotNull final Editor shown) throws Exception {
        final Editor editor = this.check.awaitServerColours("the server has coloured the file", project, shown,
                (@NotNull final List<String> colours) -> colours.stream()
                        .anyMatch((@NotNull final String colour) -> colour.contains(" XINI_")));
        ApplicationManager.getApplication().invokeAndWait(() ->
                CodeFoldingManager.getInstance(project).updateFoldRegions(editor));
        this.check.expect("the parts of the file fold",
                LibraryIdeCheck.await(() -> LibraryIdeCheck.read(() -> folds(editor).size() >= 5)),
                LibraryIdeCheck.read(() -> folds(editor)));
        final List<String> folds = LibraryIdeCheck.read(() -> folds(editor));
        this.check.expect("each part folds once", folds.stream().map((@NotNull final String fold) ->
                fold.substring(0, fold.indexOf(' '))).distinct().count() == folds.size(), folds);

        final int brace = TEXT.indexOf("{\n        let x");
        ApplicationManager.getApplication().invokeAndWait(() ->
                editor.getFoldingModel().runBatchFoldingOperation(() -> {
                    for (final FoldRegion region : editor.getFoldingModel().getAllFoldRegions()) {
                        if (region.getStartOffset() == brace) {
                            region.setExpanded(false);
                        }
                    }
                }));
        final List<Boolean> hidden = LibraryIdeCheck.read(() -> List.of(
                editor.getFoldingModel().isOffsetCollapsed(TEXT.indexOf("fn double")),
                editor.getFoldingModel().isOffsetCollapsed(TEXT.indexOf("let x"))));
        this.check.expect("a folded function keeps its first line and hides its body",
                hidden.equals(List.of(false, true)), hidden);
        return editor;
    }

    /**
     * Checks that the name at the caret is highlighted where it is written and read: a function, a key, a symbol of the
     * preprocessor, and a use typed after the server has answered.
     *
     * @param project project of the editor
     * @param file open file
     * @param editor its editor
     * @throws Exception if the IDE cannot answer
     */
    private void checkHighlights(@NotNull final Project project, @NotNull final PsiFile file,
                                 @NotNull final Editor editor) throws Exception {
        this.expectHighlights("a function", file, editor, "double(a",
                Set.of("write double(a", "read double(1"));
        this.expectHighlights("a key", file, editor, "url =", Set.of("write url =", "read url }"));
        this.expectHighlights("a symbol of the preprocessor", file, editor, "DEV\nport",
                Set.of("write DEV\n[db]", "read DEV\nport"));
        final int at = editor.getDocument().getText().indexOf("fn address");
        ApplicationManager.getApplication().invokeAndWait(() ->
                WriteCommandAction.runWriteCommandAction(project, () -> {
                    editor.getDocument().insertString(at, "fn two() -> int { double(2) }\n    ");
                    PsiDocumentManager.getInstance(project).commitDocument(editor.getDocument());
                }));
        this.expectHighlights("a function after an edit", file, editor, "double(a",
                Set.of("write double(a", "read double(1", "read double(2"));
    }

    /**
     * Waits until exactly the expected places are highlighted.
     *
     * @param what what the caret is on
     * @param file open file
     * @param editor its editor
     * @param caret text in front of which the caret is put
     * @param expected for each place {@code write} or {@code read}, a blank and the text it starts with
     * @throws Exception if the IDE cannot answer
     */
    private void expectHighlights(@NotNull final String what, @NotNull final PsiFile file,
                                  @NotNull final Editor editor, @NotNull final String caret,
                                  @NotNull final Set<String> expected) throws Exception {
        caret(editor, caret);
        final String text = editor.getDocument().getText();
        final Set<String> wanted = new HashSet<>();
        for (final String place : expected) {
            final int blank = place.indexOf(' ');
            wanted.add(place.substring(0, blank) + " " + text.indexOf(place.substring(blank + 1)));
        }
        final Set<String> found = new HashSet<>();
        final boolean complete = LibraryIdeCheck.await(() -> {
            found.clear();
            found.addAll(LibraryIdeCheck.read(() -> highlighted(file, editor)));
            return found.equals(wanted);
        });
        this.check.expect("the name at the caret is highlighted: " + what, complete, found + " for " + wanted);
    }

    /**
     * Checks that a folded function stays folded while another part of the file is typed.
     *
     * @param project project of the editor
     * @param editor open file with the function {@code double} folded
     * @throws Exception if the IDE cannot answer
     */
    private void checkFoldsWhileTyping(@NotNull final Project project, @NotNull final Editor editor)
            throws Exception {
        for (final String typed : List.of("k", "e", "y", " = 1", "\n")) {
            ApplicationManager.getApplication().invokeAndWait(() -> {
                WriteCommandAction.runWriteCommandAction(project, () -> {
                    final int list = editor.getDocument().getText().indexOf("list = [");
                    editor.getDocument().insertString(list, typed);
                    PsiDocumentManager.getInstance(project).commitDocument(editor.getDocument());
                });
                CodeFoldingManager.getInstance(project).updateFoldRegions(editor);
            });
        }
        final List<Boolean> hidden = LibraryIdeCheck.read(() -> {
            final String text = editor.getDocument().getText();
            return List.of(editor.getFoldingModel().isOffsetCollapsed(text.indexOf("fn double")),
                    editor.getFoldingModel().isOffsetCollapsed(text.indexOf("let x")));
        });
        this.check.expect("a folded function stays folded while the file is typed",
                hidden.equals(List.of(false, true)), hidden);
    }

    /**
     * Stops the language server and checks that structure, breadcrumbs and folds still follow the text, and that
     * nothing is highlighted. The server of the project stays stopped.
     *
     * @param project project of the file that {@link #check(Project, Path)} opened
     * @throws Exception if the IDE cannot answer
     */
    void checkWithoutServer(@NotNull final Project project) throws Exception {
        final Editor editor = this.structure;
        final LspClientManager manager = LspClientManager.getInstance(project);
        final Class<? extends LspIntegrationProvider> provider = LibraryIdeCheck.provider();
        ApplicationManager.getApplication().invokeAndWait(() -> manager.stopClients(provider));
        this.check.expect("the language server is stopped", LibraryIdeCheck.await(() ->
                manager.getClients(provider).stream().noneMatch(client ->
                        "Running".equals(client.getState().toString()))), manager.getClients(provider));
        ApplicationManager.getApplication().invokeAndWait(() -> {
            WriteCommandAction.runWriteCommandAction(project, () -> {
                editor.getDocument().insertString(editor.getDocument().getText().indexOf("list = ["), "late = {\n}\n");
                PsiDocumentManager.getInstance(project).commitDocument(editor.getDocument());
            });
            CodeFoldingManager.getInstance(project).updateFoldRegions(editor);
        });
        final PsiFile file = fileOf(project, editor);
        final List<String> outline = outlineOf(file, editor);
        this.check.expect("without the server the structure view follows the text", outline.contains("late"),
                outline);
        final int late = editor.getDocument().getText().indexOf("{\n}\n");
        this.check.expect("without the server a new part folds", LibraryIdeCheck.await(() -> LibraryIdeCheck.read(
                () -> folds(editor).stream().anyMatch((@NotNull final String fold) -> fold.startsWith(late + "..")))),
                LibraryIdeCheck.read(() -> folds(editor)));
        final VirtualFile virtual = file.getVirtualFile();
        final List<String> crumbs = LibraryIdeCheck.read(() -> {
            final List<String> texts = new ArrayList<>();
            for (final Crumb crumb : FileBreadcrumbsCollector.findBreadcrumbsCollector(project, virtual)
                    .computeCrumbs(virtual, editor.getDocument(),
                            editor.getDocument().getText().indexOf("let x"), true)) {
                texts.add(crumb.getText());
            }
            return texts;
        });
        this.check.expect("without the server the breadcrumbs name the function",
                crumbs.equals(List.of("db", "script", "double(a: int)")), crumbs);
        caret(editor, "double(a");
        final List<String> found = LibraryIdeCheck.read(() -> highlighted(file, editor));
        this.check.expect("without the server nothing is highlighted", found.isEmpty(), found);
    }

    /**
     * Measures opening and refreshing the structure of a file with 5,000 lines.
     *
     * @param project project of the file
     * @param directory directory of the project
     * @throws Exception if the IDE cannot answer
     */
    private void checkLongFile(@NotNull final Project project, @NotNull final Path directory) throws Exception {
        final StringBuilder text = new StringBuilder("#xini 1.1\n");
        for (int section = 0; section < 500; section++) {
            text.append("[section").append(section).append("]\n");
            for (int key = 0; key < 6; key++) {
                text.append("key").append(key).append(" = ").append(key).append('\n');
            }
            text.append("list = [\n1\n]\n");
        }
        final Editor editor = LibraryIdeCheck.openText(project, directory.resolve("config/outline.xini"),
                text.toString());
        final PsiFile file = fileOf(project, editor);
        final Document document = editor.getDocument();
        final VirtualFile virtual = file.getVirtualFile();
        final TreeBasedStructureViewBuilder builder = (TreeBasedStructureViewBuilder) LanguageStructureViewBuilder
                .getInstance().getStructureViewBuilder(file);
        final StructureViewModel model = LibraryIdeCheck.read(() -> builder.createStructureViewModel(editor));
        try {
            this.measure("reading the outline of 5,000 lines", 1, 4_001, () -> outline(model.getRoot()).size());
            final long[] typing = new long[1];
            final List<Long> refreshed = new ArrayList<>();
            for (int round = 0; round < 11; round++) {
                ApplicationManager.getApplication().invokeAndWait(() -> {
                    final long start = System.nanoTime();
                    WriteCommandAction.runWriteCommandAction(project, () -> {
                        document.insertString(document.getText().indexOf("key4", document.getTextLength() / 2), "x");
                        PsiDocumentManager.getInstance(project).commitDocument(document);
                    });
                    typing[0] = System.nanoTime() - start;
                });
                refreshed.add(LibraryIdeCheck.read(() -> {
                    final long start = System.nanoTime();
                    outline(model.getRoot());
                    return System.nanoTime() - start;
                }));
            }
            refreshed.sort(null);
            LibraryIdeCheck.say("refreshing the outline of 5,000 lines after an edit: median "
                    + refreshed.get(5) / 1_000 + " us; the edit itself " + typing[0] / 1_000 + " us");
            this.measure("collecting the sticky lines of 5,000 lines", 5, 0, () ->
                    new StickyLinesCollector(project, document).collectLines(virtual, new EmptyProgressIndicator())
                            .size());
            caret(editor, "key2 = 2\nkey3 = 3\nkey4 = 4\nkey5 = 5\nlist = [\n1\n]\n[section250]");
            this.measure("finding the element at the caret in 5,000 lines", 5, 0, () ->
                    model.getCurrentEditorElement() == null ? 0 : 1);
        } finally {
            Disposer.dispose(model);
        }
        final Editor small = LibraryIdeCheck.openText(project, directory.resolve("config/small.xini"), "a = 1\n");
        final List<Long> little = openings(project, fileOf(project, small));
        final List<Long> opened = openings(project, file);
        LibraryIdeCheck.say("opening the structure view on the UI thread: 1 line " + little + " us, 5,000 lines "
                + opened + " us");
        // A view that read the long file on the UI thread would take longer.
        this.check.expectQuick("opening the structure view of a long file on the UI thread", 100,
                opened.stream().sorted().toList().get(2));
    }

    /**
     * Measures how long the UI thread is busy when the structure view of a file opens.
     *
     * @param project project of the file
     * @param file open file
     * @return the microseconds of five runs
     */
    @NotNull
    private static List<Long> openings(@NotNull final Project project, @NotNull final PsiFile file) {
        final StructureViewBuilder builder = LanguageStructureViewBuilder.getInstance().getStructureViewBuilder(file);
        final FileEditor editor = FileEditorManager.getInstance(project).getEditors(file.getVirtualFile())[0];
        final List<Long> times = new ArrayList<>();
        for (int round = 0; round < 5; round++) {
            ApplicationManager.getApplication().invokeAndWait(() -> {
                final long start = System.nanoTime();
                final StructureView view = builder.createStructureView(editor, project);
                times.add((System.nanoTime() - start) / 1_000);
                Disposer.dispose(view);
            });
        }
        return times;
    }

    /**
     * Measures a question the IDE asks in the background.
     *
     * @param what what is measured
     * @param warm number of runs before the last one
     * @param expected expected answer, or 0 for any positive one
     * @param question question to ask
     * @throws Exception if the IDE cannot answer
     */
    private void measure(@NotNull final String what, final int warm, final int expected,
                         @NotNull final Callable<Integer> question) throws Exception {
        final List<Long> times = new ArrayList<>();
        int answer = 0;
        for (int round = 0; round <= warm; round++) {
            final long[] time = new long[1];
            answer = LibraryIdeCheck.read(() -> {
                final long start = System.nanoTime();
                final int result = question.call();
                time[0] = System.nanoTime() - start;
                return result;
            });
            times.add(time[0] / 1_000);
        }
        LibraryIdeCheck.say(what + ": " + times + " us");
        this.check.expect(what + " gives the whole answer", expected == 0 ? answer > 0 : answer == expected, answer);
        this.check.expectQuick(what, 1_000, times.getLast());
    }

    /**
     * Lists the entries of a structure view.
     *
     * @param root entry of the file
     * @return the name of each entry with the grey text behind it, each before those below it
     */
    @NotNull
    private static List<String> outline(@NotNull final TreeElement root) {
        final List<String> names = new ArrayList<>();
        final List<TreeElement> open = new ArrayList<>(List.of(root));
        while (!open.isEmpty()) {
            final TreeElement element = open.removeLast();
            final String location = element.getPresentation().getLocationString();
            names.add(element.getPresentation().getPresentableText() + (location == null ? "" : " " + location));
            open.addAll(List.of(element.getChildren()).reversed());
        }
        return names;
    }

    /**
     * Lists the parts an editor can fold.
     *
     * @param editor open file
     * @return the range of each part and its placeholder
     */
    @NotNull
    private static List<String> folds(@NotNull final Editor editor) {
        final List<String> folds = new ArrayList<>();
        for (final FoldRegion region : editor.getFoldingModel().getAllFoldRegions()) {
            folds.add(region.getStartOffset() + ".." + region.getEndOffset() + " " + region.getPlaceholderText());
        }
        return folds;
    }

    /**
     * Asks what the IDE highlights for the caret.
     *
     * @param file open file
     * @param editor its editor
     * @return for each highlighted name {@code read} or {@code write}, a blank and its offset; empty while the server
     *         has not answered
     */
    @NotNull
    private static List<String> highlighted(@NotNull final PsiFile file, @NotNull final Editor editor) {
        final HighlightUsagesHandlerBase<PsiElement> handler = HighlightUsagesHandler.createCustomHandler(
                editor, file, ProperTextRange.create(file.getTextRange()));
        if (handler == null) {
            return List.of();
        }
        handler.computeUsages(handler.getTargets());
        final List<String> found = new ArrayList<>();
        handler.getReadUsages().forEach((@NotNull final TextRange range) -> found.add("read " + range.getStartOffset()));
        handler.getWriteUsages().forEach((@NotNull final TextRange range) ->
                found.add("write " + range.getStartOffset()));
        return found;
    }

    /**
     * Puts the caret before a text.
     *
     * @param editor open file
     * @param text text to look for
     */
    private static void caret(@NotNull final Editor editor, @NotNull final String text) {
        ApplicationManager.getApplication().invokeAndWait(() ->
                editor.getCaretModel().moveToOffset(editor.getDocument().getText().indexOf(text)));
    }

    /**
     * Returns the file of an editor.
     *
     * @param project project of the editor
     * @param editor open file
     * @return the file
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private static PsiFile fileOf(@NotNull final Project project, @NotNull final Editor editor) throws Exception {
        return LibraryIdeCheck.read(() -> PsiDocumentManager.getInstance(project).getPsiFile(editor.getDocument()));
    }
}
