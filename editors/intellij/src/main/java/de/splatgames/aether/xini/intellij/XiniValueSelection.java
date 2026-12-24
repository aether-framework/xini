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

import java.util.Map;

/**
 * Selects the value that a quick fix of the server made up, once the fix has run, so that the author types over it.
 *
 * <p>The platform names the command of a quick fix after its title, and gives the plugin no other sign of which fix
 * ran. The plugin therefore knows the titles of the fixes that write such a value and the text that stands in front of
 * it; the value ends before the semicolon of its line.
 *
 * <p>The platform calls a command listener on the event dispatch thread only.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniValueSelection implements CommandListener {

    /**
     * For the title of each fix with a made-up value, the text in front of the value.
     */
    @NotNull
    private static final Map<String, String> LEADS = Map.of("Add 'return' statement", "return ");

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
        final String lead = name == null ? null : LEADS.get(name);
        if (lead == null || this.watch != null) {
            return;
        }
        this.watch = new Watch(name, lead, Disposer.newDisposable("XINI value selection"));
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
        final TextRange value = value(editor.getDocument().getCharsSequence(), ended.start, ended.end, ended.lead);
        if (value != null) {
            editor.getCaretModel().removeSecondaryCarets();
            editor.getCaretModel().moveToOffset(value.getEndOffset());
            editor.getSelectionModel().setSelection(value.getStartOffset(), value.getEndOffset());
        }
    }

    /**
     * Finds the made-up value in a changed part of a text.
     *
     * @param text the text after the change
     * @param start where the changed part starts
     * @param end where the changed part ends
     * @param lead the text in front of the value
     * @return the range from the end of the last lead in the changed part to the last semicolon of its line, or
     *         {@code null} if the part holds no such text
     */
    @Nullable
    static TextRange value(@NotNull final CharSequence text, final int start, final int end,
                           @NotNull final String lead) {
        final String whole = text.toString();
        final int at = whole.lastIndexOf(lead, end - lead.length());
        if (at < start) {
            return null;
        }
        final int lineEnd = whole.indexOf('\n', at);
        final int semicolon = whole.lastIndexOf(';', lineEnd < 0 ? whole.length() : lineEnd);
        final int from = at + lead.length();
        return semicolon > from ? new TextRange(from, semicolon) : null;
    }

    /**
     * Records the last change that a command makes to a XINI file.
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
         * Text in front of the value.
         */
        @NotNull
        private final String lead;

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
         * Where the changed part starts.
         */
        private int start;

        /**
         * Where the changed part ends.
         */
        private int end;

        /**
         * Creates the record of a command.
         *
         * @param command name of the command
         * @param lead text in front of the value
         * @param until ends the watching
         */
        private Watch(@NotNull final String command, @NotNull final String lead, @NotNull final Disposable until) {
            this.command = command;
            this.lead = lead;
            this.until = until;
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
                this.start = event.getOffset();
                this.end = event.getOffset() + event.getNewLength();
            }
        }
    }
}
