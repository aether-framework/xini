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

package de.splatgames.aether.xini.intellij;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.command.CommandEvent;
import com.intellij.openapi.command.CommandListener;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.RangeMarker;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Selects the value that a quick fix of the server made up, once the fix has run, so that the author types over it.
 *
 * <p>The platform names the command of a quick fix after its title, and gives the plugin no other sign of which fix
 * ran. The plugin therefore knows how the titles of the fixes with such a value begin and what the value looks like in
 * the text they write. Where a fix writes it more than once, the first one in the document is selected.
 *
 * <p>The platform calls a command listener on the event dispatch thread only.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniValueSelection implements CommandListener {

    /**
     * For how the title of each fix with a made-up value begins, what the value looks like: the first group.
     */
    @NotNull
    private static final Map<String, Pattern> VALUES = Map.of(
            "Add 'return' statement", Pattern.compile("return (.*);"),
            "Create ", Pattern.compile("(todo\\(\\))"),
            "Add the missing ar", Pattern.compile("(todo\\(\\))"),
            "Change to `", Pattern.compile("(todo\\(\\))"),
            "Surround with ", Pattern.compile("(todo\\(\\))"));

    /**
     * What the running fix writes, or {@code null} while no such fix runs.
     */
    @Nullable
    private Watch watch;

    /**
     * Creates the listener.
     */
    XiniValueSelection() {
    }

    /**
     * Starts to watch the documents when a fix with a made-up value runs.
     *
     * @param event the command
     */
    @Override
    public void commandStarted(@NotNull final CommandEvent event) {
        final String name = event.getCommandName();
        final Pattern written = name == null ? null : written(name);
        if (written == null || this.watch != null) {
            return;
        }
        this.watch = new Watch(name, written, Disposer.newDisposable("XINI value selection"));
        EditorFactory.getInstance().getEventMulticaster().addDocumentListener(this.watch, this.watch.until);
    }

    /**
     * Selects the value once the watched fix has ended.
     *
     * @param event the command
     */
    @Override
    public void commandFinished(@NotNull final CommandEvent event) {
        final Watch ended = this.watch;
        if (ended == null || !ended.command.equals(event.getCommandName())) {
            return;
        }
        this.watch = null;
        Disposer.dispose(ended.until);
        final Project project = event.getProject();
        final Editor editor = project == null ? null : FileEditorManager.getInstance(project).getSelectedTextEditor();
        if (editor == null || editor.getDocument() != ended.document) {
            return;
        }
        final TextRange value = ended.value(editor.getDocument());
        if (value != null) {
            editor.getCaretModel().removeSecondaryCarets();
            editor.getCaretModel().moveToOffset(value.getEndOffset());
            editor.getSelectionModel().setSelection(value.getStartOffset(), value.getEndOffset());
        }
    }

    /**
     * Runs a change and finds the made-up value in what it writes.
     *
     * @param document the text
     * @param title the title of the fix that is run
     * @param change what changes the text
     * @return where the value stands, or {@code null} if the change writes none
     */
    @Nullable
    static TextRange valueOf(@NotNull final Document document, @NotNull final String title,
                             @NotNull final Runnable change) {
        final Pattern written = written(title);
        if (written == null) {
            change.run();
            return null;
        }
        final Watch watch = new Watch(title, written, Disposer.newDisposable("XINI value of a change"));
        document.addDocumentListener(watch, watch.until);
        try {
            change.run();
        } finally {
            Disposer.dispose(watch.until);
        }
        return watch.value(document);
    }

    /**
     * Says what the made-up value of a fix looks like.
     *
     * @param title the title of the fix, or the name of another command
     * @return the pattern whose first group is the value, or {@code null} if the command is no such fix
     */
    @Nullable
    static Pattern written(@NotNull final String title) {
        return VALUES.entrySet().stream().filter(fix -> title.startsWith(fix.getKey())).map(Map.Entry::getValue)
                .findFirst().orElse(null);
    }

    /**
     * Finds the made-up value in the changed parts of a text.
     *
     * @param text the text after the changes
     * @param changed the changed parts, in the order of the text
     * @param written what the value looks like: the first group of a match
     * @return where the first value in a changed part stands, or {@code null} if no part holds one
     */
    @Nullable
    static TextRange value(@NotNull final CharSequence text, @NotNull final List<TextRange> changed,
                           @NotNull final Pattern written) {
        for (final TextRange part : changed) {
            final Matcher matcher = written.matcher(text).region(part.getStartOffset(), part.getEndOffset());
            if (matcher.find()) {
                return new TextRange(matcher.start(1), matcher.end(1));
            }
        }
        return null;
    }

    /**
     * Records the changes that a command makes to a XINI file.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Watch implements DocumentListener {

        /**
         * Name of the watched command.
         */
        @NotNull
        private final String command;

        /**
         * What the value looks like.
         */
        @NotNull
        private final Pattern written;

        /**
         * Ends the watching when it is disposed.
         */
        @NotNull
        private final Disposable until;

        /**
         * Changed document, or {@code null} before a change.
         */
        @Nullable
        private Document document;

        /**
         * The changed parts, which move with later changes.
         */
        @NotNull
        private final List<RangeMarker> changes = new ArrayList<>();

        /**
         * Creates the record of a command.
         *
         * @param command name of the command
         * @param written what the value looks like
         * @param until ends the watching
         */
        private Watch(@NotNull final String command, @NotNull final Pattern written,
                      @NotNull final Disposable until) {
            this.command = command;
            this.written = written;
            this.until = until;
        }

        /**
         * Finds the value in the changed parts.
         *
         * @param text the document that was changed
         * @return where the value stands, or {@code null} if no part holds one
         */
        @Nullable
        private TextRange value(@NotNull final Document text) {
            final List<TextRange> changed = this.changes.stream().filter(RangeMarker::isValid)
                    .map(RangeMarker::getTextRange)
                    .sorted(Comparator.comparingInt(TextRange::getStartOffset)).toList();
            return XiniValueSelection.value(text.getCharsSequence(), changed, this.written);
        }

        /**
         * Records a change.
         *
         * @param event the change
         */
        @Override
        public void documentChanged(@NotNull final DocumentEvent event) {
            final VirtualFile file = FileDocumentManager.getInstance().getFile(event.getDocument());
            if (file != null && file.getFileType() == XiniFileType.INSTANCE) {
                this.document = event.getDocument();
                this.changes.add(event.getDocument()
                        .createRangeMarker(event.getOffset(), event.getOffset() + event.getNewLength()));
            }
        }
    }
}
