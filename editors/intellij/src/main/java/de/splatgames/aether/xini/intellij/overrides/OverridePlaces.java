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

package de.splatgames.aether.xini.intellij.overrides;

import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectUtil;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JList;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The places an icon leads to: what its tooltip says about them, and the jump to them.
 *
 * @param project project of the icon
 * @param service service that finds the files of the server's addresses
 * @param targets the places in the order of the server, at least one
 * @param complete whether the server has read every file that matters
 * @author Erik Pförtner
 * @since 0.2.0
 */
record OverridePlaces(@NotNull Project project, @NotNull XiniOverridesService service,
                      @NotNull List<KeyOverrides.Target> targets, boolean complete) {

    /**
     * Largest number of places the list shows. Below them it says how many more there are.
     */
    private static final int MAX_ROWS = 200;

    /**
     * Creates the places.
     *
     * @param project project of the icon
     * @param service service that finds the files
     * @param targets the places
     * @param complete whether there are no more places
     */
    OverridePlaces {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(service, "service");
        targets = List.copyOf(targets);
    }

    /**
     * Says where the places are, as the end of a sentence. Needs read access.
     *
     * @return the name of the file for one place, and the number of files or places for several
     */
    @NotNull
    String describe() {
        final int places = this.targets.size();
        if (!this.complete) {
            return "in at least " + count(places, "place");
        }
        final String first = this.targets.getFirst().uri();
        if (places == 1) {
            return "in " + nameOf(this.project, first, this.service.file(first));
        }
        final int files = (int) this.targets.stream().map(KeyOverrides.Target::uri).distinct().count();
        if (files == places) {
            return "in " + count(files, "file");
        }
        return "in " + count(places, "place") + " of "
                + (files == 1 ? nameOf(this.project, first, this.service.file(first)) : count(files, "file"));
    }

    /**
     * Returns a number with its noun.
     *
     * @param number the number
     * @param noun the noun for one thing
     * @return for example {@code 3 files}
     */
    @NotNull
    private static String count(final int number, @NotNull final String noun) {
        return number + " " + noun + (number == 1 ? "" : "s");
    }

    /**
     * Returns the name under which a user knows a file.
     *
     * @param project project of the user
     * @param uri address of the file
     * @param file the file, or {@code null} when it does not exist
     * @return the path relative to the project, else the whole path, and the last part of the address without a file
     */
    @NotNull
    static String nameOf(@NotNull final Project project, @NotNull final String uri,
                         @Nullable final VirtualFile file) {
        if (file != null) {
            final VirtualFile root = ProjectUtil.guessProjectDir(project);
            final String path = root == null ? null : VfsUtilCore.getRelativePath(file, root);
            return path == null ? file.getPresentableUrl() : path;
        }
        String path = uri;
        try {
            path = Objects.requireNonNullElse(URI.create(uri).getPath(), uri);
        } catch (final IllegalArgumentException notAnAddress) {
            // The server sent something else; it is shown as it is.
        }
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /**
     * Opens the only place, or lets the user choose one. The files are read in the background.
     *
     * @param point where a list appears
     * @param title title of the list
     */
    void open(@NotNull final RelativePoint point, @NotNull final String title) {
        ReadAction.nonBlocking(this::rows).expireWith(this.service)
                .finishOnUiThread(ModalityState.defaultModalityState(), rows -> {
                    if (rows.size() == 1 && rows.getFirst().file() != null) {
                        this.jump(rows.getFirst());
                    } else {
                        this.choose(rows, title, point);
                    }
                }).submit(AppExecutorUtil.getAppExecutorService());
    }

    /**
     * Shows the list of places.
     *
     * @param rows the lines of the list
     * @param title title of the list
     * @param point place of the click
     */
    private void choose(@NotNull final List<Row> rows, @NotNull final String title,
                        @NotNull final RelativePoint point) {
        JBPopupFactory.getInstance().createPopupChooserBuilder(rows).setTitle(title)
                .setRenderer(new RowRenderer()).setNamerForFiltering(row -> row.place() + " " + row.text())
                .setItemChosenCallback(this::jump).createPopup().show(point);
    }

    /**
     * Opens the file of a row at its place. Does nothing for a row without a file.
     *
     * @param row the row
     */
    private void jump(@NotNull final Row row) {
        final VirtualFile file = row.file();
        if (file != null && file.isValid()) {
            new OpenFileDescriptor(this.project, file, offsetOf(file, row.line(), row.column())).navigate(true);
        }
    }

    /**
     * Returns the offset of a place. The platform's own way from a line and a column counts a tab as several columns.
     *
     * @param file the file
     * @param line zero-based line
     * @param column number of characters before the place in its line
     * @return the offset, at most the end of the line, and the end of the file when it has no such line any more
     */
    private static int offsetOf(@NotNull final VirtualFile file, final int line, final int column) {
        final Document document = FileDocumentManager.getInstance().getDocument(file);
        if (document == null) {
            return 0;
        }
        return line >= document.getLineCount() ? document.getTextLength()
                : Math.min(document.getLineStartOffset(line) + column, document.getLineEndOffset(line));
    }

    /**
     * Returns the lines of the list. Needs read access and reads files.
     *
     * @return one row for each place in the order of the server, and one for the number of places left out
     */
    @NotNull
    List<Row> rows() {
        final List<Row> rows = new ArrayList<>();
        for (final KeyOverrides.Target target : this.targets.subList(0, Math.min(MAX_ROWS, this.targets.size()))) {
            final VirtualFile file = this.service.file(target.uri());
            rows.add(new Row(file, nameOf(this.project, target.uri(), file) + ":" + (target.line() + 1),
                    file == null ? "not found" : lineOf(file, target.line()), target.line(), target.column()));
        }
        if (this.targets.size() > MAX_ROWS) {
            rows.add(new Row(null, "and " + (this.targets.size() - MAX_ROWS) + " more", "", 0, 0));
        }
        return rows;
    }

    /**
     * Returns one line of a file as its editor shows it.
     *
     * @param file the file
     * @param line zero-based number of the line
     * @return the line without the space around it, or an empty text when the file has no such line any more
     */
    @NotNull
    private static String lineOf(@NotNull final VirtualFile file, final int line) {
        final Document document = FileDocumentManager.getInstance().getDocument(file);
        if (document == null || line >= document.getLineCount()) {
            return "";
        }
        return document.getText(TextRange.create(document.getLineStartOffset(line), document.getLineEndOffset(line)))
                .strip();
    }

    /**
     * One line of the list.
     *
     * @param file file of the place, or {@code null} when nothing can be opened
     * @param place name of the file and number of the line
     * @param text the line itself, or what is wrong with the file
     * @param line zero-based line
     * @param column zero-based column
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Row(@Nullable VirtualFile file, @NotNull String place, @NotNull String text, int line, int column) {
    }

    /**
     * Draws the lines of the list, those without a file in grey.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class RowRenderer extends ColoredListCellRenderer<Row> {

        /**
         * Creates the renderer.
         */
        private RowRenderer() {
        }

        /**
         * Draws one line.
         *
         * @param list the list
         * @param row the line
         * @param index number of the line
         * @param selected whether it is selected
         * @param focused whether it has the focus
         */
        @Override
        protected void customizeCellRenderer(@NotNull final JList<? extends Row> list, @NotNull final Row row,
                                             final int index, final boolean selected, final boolean focused) {
            this.append(row.place(), row.file() == null ? SimpleTextAttributes.GRAYED_ATTRIBUTES
                    : SimpleTextAttributes.REGULAR_ATTRIBUTES);
            if (!row.text().isEmpty()) {
                this.append("  " + row.text(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
            }
        }
    }
}
