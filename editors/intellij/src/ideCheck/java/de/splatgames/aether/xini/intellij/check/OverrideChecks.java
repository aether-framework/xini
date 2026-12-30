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

import com.intellij.codeInsight.daemon.GutterIconNavigationHandler;
import com.intellij.codeInsight.daemon.LineMarkerInfo;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.diagnostic.LogLevel;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.impl.DocumentMarkupModel;
import com.intellij.openapi.editor.markup.RangeHighlighter;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;

import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Checks the icons at keys that override an entry of another file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class OverrideChecks {

    /**
     * Text of the file with the entry that is overridden.
     */
    @NotNull
    private static final String BASE = "#xini 1\n[db]\nport = 1\n";

    /**
     * Text of the file that overrides it.
     */
    @NotNull
    private static final String APP = "#xini 1\n#include 'base.xini'\n[db]\noverride port = 2\n";

    /**
     * Icon of the overriding key.
     */
    @NotNull
    private static final String OVERRIDING = "3 <html>Overrides db.port in config/base.xini</html>";

    /**
     * Icon of the overriding key after a line was added above it.
     */
    @NotNull
    private static final String MOVED = "4 <html>Overrides db.port in config/base.xini</html>";

    /**
     * Icon of the overridden key.
     */
    @NotNull
    private static final String OVERRIDDEN = "2 <html>Overridden in config/over.xini</html>";

    /**
     * Name of the log to which the plugin writes each request for overriding keys.
     */
    @NotNull
    private static final String LOG = "#de.splatgames.aether.xini.intellij.overrides.XiniOverridesService";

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
    OverrideChecks(@NotNull final LibraryIdeCheck check) {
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
        final Path baseFile = directory.resolve("config/base.xini");
        final Path appFile = directory.resolve("config/over.xini");
        final Editor base = LibraryIdeCheck.openText(project, baseFile, BASE);
        final Editor app = LibraryIdeCheck.openText(project, appFile, APP);
        if (!this.expectIcons(project, app, "an overriding key has its icon", List.of(OVERRIDING))) {
            // Each further expectation would wait in vain until the build ends the IDE without a report.
            return;
        }
        this.expectJump(project, app, "base.xini 2");
        LibraryIdeCheck.openEditor(project, base.getVirtualFile());
        this.expectIcons(project, base, "an overridden key has its icon", List.of(OVERRIDDEN));
        this.expectJump(project, base, "over.xini 3");

        this.checkTyping(project, LibraryIdeCheck.openEditor(project, app.getVirtualFile()));

        edit(project, base.getDocument(), "port = 1\n", "");
        this.expectIcons(project, app, "the icon goes with the entry it leads to", List.of());
        edit(project, base.getDocument(), "[db]\n", "[db]\nport = 1\n");
        this.expectIcons(project, app, "the icon comes back with the entry", List.of(MOVED));
    }

    /**
     * Checks that the icons go with the language server.
     *
     * @param project project whose server is started and stopped
     * @param directory directory of the project
     * @throws Exception if the IDE cannot answer
     */
    void checkWithoutServer(@NotNull final Project project, @NotNull final Path directory) throws Exception {
        final Editor app = LibraryIdeCheck.openEditor(project, LocalFileSystem.getInstance()
                .refreshAndFindFileByNioFile(directory.resolve("config/over.xini")));
        // Selecting the file has started the server again. Only an answer of that server takes the old icon away.
        this.check.client(project);
        final Document base = LibraryIdeCheck.read(() -> FileDocumentManager.getInstance().getDocument(
                LocalFileSystem.getInstance().findFileByNioFile(directory.resolve("config/base.xini"))));
        edit(project, base, "port = 1\n", "");
        this.expectIcons(project, app, "a server that starts again takes the icon away", List.of());
        edit(project, base, "[db]\n", "[db]\nport = 1\n");
        this.expectIcons(project, app, "a server that starts again brings the icon back", List.of(MOVED));
        this.check.stopServer(project);
        this.expectIcons(project, app, "there are no icons without the server", List.of());
    }

    /**
     * Checks that quick typing causes at most two requests and leaves the icon at its key.
     *
     * @param project project of the editor
     * @param editor editor of the overriding file
     * @throws Exception if the IDE cannot answer
     */
    private void checkTyping(@NotNull final Project project, @NotNull final Editor editor) throws Exception {
        Logger.getInstance(LOG).setLevel(LogLevel.DEBUG);
        final long before = requests();
        edit(project, editor.getDocument(), "[db]", "\n[db]");
        for (int key = 0; key < 20; key++) {
            edit(project, editor.getDocument(), "port = 2", "port = 22");
            Thread.sleep(20);
        }
        this.check.expect("the server is asked after typing", LibraryIdeCheck.await(() -> requests() > before),
                requests() - before);
        // Nothing tells that no further request will come, so the check waits longer than the pause of the plugin.
        Thread.sleep(2_000);
        final long asked = requests() - before;
        LibraryIdeCheck.say("20 characters cause " + asked + " requests for overriding keys");
        this.check.expect("twenty characters cause at most two requests", asked <= 2, asked);
        this.expectIcons(project, editor, "the icon follows its line", List.of(MOVED));
    }

    /**
     * Expects the icons of an editor.
     *
     * @param project project of the editor
     * @param editor the editor
     * @param expectation what is expected
     * @param icons for each icon its zero-based line and its tooltip
     * @return whether the editor has them
     * @throws Exception if the IDE cannot answer
     */
    private boolean expectIcons(@NotNull final Project project, @NotNull final Editor editor,
                                @NotNull final String expectation, @NotNull final List<String> icons)
            throws Exception {
        final boolean holds = LibraryIdeCheck.await(() -> icons(project, editor).equals(icons));
        this.check.expect(expectation, holds, icons(project, editor));
        return holds;
    }

    /**
     * Clicks on the only icon of an editor and expects the caret at its target.
     *
     * @param project project of the editor
     * @param editor the editor
     * @param target name of the file and zero-based line
     * @throws Exception if the IDE cannot answer
     */
    private void expectJump(@NotNull final Project project, @NotNull final Editor editor,
                            @NotNull final String target) throws Exception {
        for (final LineMarkerInfo<?> icon : LibraryIdeCheck.read(() -> infos(project, editor))) {
            ApplicationManager.getApplication().invokeAndWait(() -> click(icon, editor));
        }
        this.check.expect("a click leads to " + target, LibraryIdeCheck.await(() -> target.equals(caret(project))),
                caret(project));
    }

    /**
     * Clicks on an icon.
     *
     * @param icon the icon
     * @param editor editor with the icon
     * @param <T> type of its element
     */
    private static <T extends PsiElement> void click(@NotNull final LineMarkerInfo<T> icon,
                                                     @NotNull final Editor editor) {
        final GutterIconNavigationHandler<T> handler = icon.getNavigationHandler();
        if (handler != null) {
            handler.navigate(new MouseEvent(editor.getContentComponent(), MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, 1,
                    false), icon.getElement());
        }
    }

    /**
     * Returns where the caret is.
     *
     * @param project the project
     * @return the name of the selected file and the zero-based line of the caret
     */
    @NotNull
    static String caret(@NotNull final Project project) {
        final String[] caret = new String[1];
        ApplicationManager.getApplication().invokeAndWait(() -> {
            final Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
            caret[0] = editor == null ? "no editor" : editor.getVirtualFile().getName() + " "
                    + editor.getCaretModel().getLogicalPosition().line;
        });
        return caret[0];
    }

    /**
     * Returns the icons of an editor.
     *
     * @param project project of the editor
     * @param editor the editor
     * @return for each icon its zero-based line and its tooltip
     * @throws Exception if the IDE cannot answer
     */
    @NotNull
    private static List<String> icons(@NotNull final Project project, @NotNull final Editor editor) throws Exception {
        return LibraryIdeCheck.read(() -> infos(project, editor).stream()
                // An icon that was found and not drawn yet has no place.
                .filter(icon -> icon.highlighter != null).map((@NotNull final LineMarkerInfo<?> icon) ->
                editor.getDocument().getLineNumber(icon.highlighter.getStartOffset()) + " "
                        + icon.getLineMarkerTooltip()).toList());
    }

    /**
     * Returns the icons in the gutter of an editor. Needs read access.
     *
     * @param project project of the editor
     * @param editor the editor
     * @return the icons
     */
    @NotNull
    private static List<LineMarkerInfo<?>> infos(@NotNull final Project project, @NotNull final Editor editor) {
        final List<LineMarkerInfo<?>> icons = new ArrayList<>();
        for (final RangeHighlighter part : DocumentMarkupModel.forDocument(editor.getDocument(), project, true)
                .getAllHighlighters()) {
            if (part.getGutterIconRenderer() instanceof LineMarkerInfo.LineMarkerGutterIconRenderer<?> renderer) {
                icons.add(renderer.getLineMarkerInfo());
            }
        }
        return icons;
    }

    /**
     * Replaces a part of a document as an editor does.
     *
     * @param project project of the document
     * @param document the document
     * @param from text to replace
     * @param to text to put there
     */
    private static void edit(@NotNull final Project project, @NotNull final Document document,
                             @NotNull final String from, @NotNull final String to) {
        final Runnable change = () -> {
            final int start = document.getText().indexOf(from);
            document.replaceString(start, start + from.length(), to);
        };
        ApplicationManager.getApplication().invokeAndWait(
                () -> WriteCommandAction.runWriteCommandAction(project, change));
    }

    /**
     * Counts the requests for overriding keys in the log of the IDE.
     *
     * @return the number of requests since the log shows them
     * @throws IOException if the log cannot be read
     */
    private static long requests() throws IOException {
        try (var lines = Files.lines(Path.of(System.getProperty("idea.log.path"), "idea.log"),
                StandardCharsets.UTF_8)) {
            return lines.filter((@NotNull final String line) -> line.contains("asks for the overrides of ")).count();
        }
    }
}
