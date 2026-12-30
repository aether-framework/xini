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

package de.splatgames.aether.xini.intellij.formatting;

import com.intellij.CodeStyleBundle;
import com.intellij.application.options.CodeStyle;
import com.intellij.formatting.FormattingContext;
import com.intellij.formatting.service.AsyncDocumentFormattingService;
import com.intellij.formatting.service.AsyncFormattingRequest;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.CommandProcessor;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.codeStyle.CommonCodeStyleSettings;
import de.splatgames.aether.xini.intellij.lang.XiniPsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;

/**
 * Formats XINI files with the language server, for every way in which the platform formats a file.
 *
 * <p>The request carries the text, so a closed file and one with unsaved changes are formatted as well. The width of a
 * level and the choice of tabs come from the code style of the IDE, which includes {@code .editorconfig}.
 *
 * <p>What the platform does while a character is typed stays with the indentation of the plugin.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniFormattingService extends AsyncDocumentFormattingService {

    /**
     * Creates the service.
     */
    public XiniFormattingService() {
    }

    /**
     * Says that a part of a file can be formatted.
     *
     * @return the only feature
     */
    @Override
    @NotNull
    public Set<Feature> getFeatures() {
        return Set.of(Feature.FORMAT_FRAGMENTS);
    }

    /**
     * Reports whether a file is formatted here.
     *
     * @param file the file
     * @return whether it is a XINI file and no copy that the platform made
     */
    @Override
    public boolean canFormat(@NotNull final PsiFile file) {
        return file instanceof XiniPsiFile && file.isPhysical() && file.getVirtualFile() != null;
    }

    /**
     * Leaves the file unsaved, because the server gets the text of the document.
     *
     * @param document the document
     * @param context the file
     */
    @Override
    protected void prepareForFormatting(@NotNull final Document document, @NotNull final FormattingContext context) {
    }

    /**
     * Collects what the server needs to know. The task itself must not wait for read access: the platform can hold the
     * write lock until it has ended.
     *
     * @param request the request of the platform
     * @return the task, or {@code null} for a file without a document
     */
    @Override
    @Nullable
    protected FormattingTask createFormattingTask(@NotNull final AsyncFormattingRequest request) {
        final PsiFile file = request.getContext().getContainingFile();
        final Document document = file.getViewProvider().getDocument();
        final VirtualFile place = file.getVirtualFile();
        if (document == null || place == null) {
            return null;
        }
        final String text = request.getDocumentText();
        final CommonCodeStyleSettings.IndentOptions indent = CodeStyle.getIndentOptions(file);
        final boolean waits = ApplicationManager.getApplication().isHeadlessEnvironment()
                && !Boolean.getBoolean("intellij.async.formatting.ignoreHeadless")
                || Boolean.TRUE.equals(document.getUserData(FORMAT_DOCUMENT_SYNCHRONOUSLY));
        return new XiniFormattingTask(request, place, document, XiniAskedFormatting.take(document),
                lines(text, request.getFormattingRanges()), Math.max(1, indent.INDENT_SIZE),
                !indent.USE_TAB_CHARACTER, waits, isBeforeCommit());
    }

    /**
     * Reports whether the platform formats the files of a commit right now.
     *
     * @return {@code true} within the step before a commit, which only its name tells from a save
     */
    private static boolean isBeforeCommit() {
        return CodeStyleBundle.message("process.reformat.code.before.commit")
                .equals(CommandProcessor.getInstance().getCurrentCommandName());
    }

    /**
     * Returns the group of the notifications.
     *
     * @return its name
     */
    @Override
    @NotNull
    protected String getNotificationGroupId() {
        return "XINI";
    }

    /**
     * Returns the name that the platform shows.
     *
     * @return the name
     */
    @Override
    @NotNull
    protected String getName() {
        return "XINI Language Server";
    }

    /**
     * Returns the lines of the parts to format.
     *
     * @param text the whole text
     * @param ranges the parts
     * @return first and last line of each part, counted from 0, or {@code null} when a part covers the whole text
     */
    @Nullable
    static List<int[]> lines(@NotNull final String text, @NotNull final List<TextRange> ranges) {
        if (ranges.stream().anyMatch(range -> range.getStartOffset() <= 0 && range.getEndOffset() >= text.length())) {
            return null;
        }
        return ranges.stream().map(range -> {
            final int start = Math.min(range.getStartOffset(), text.length());
            // The line behind a selected line end is not selected.
            final int end = Math.max(start, Math.min(range.getEndOffset(), text.length()) - 1);
            final int first = (int) text.substring(0, start).chars().filter(character -> character == '\n').count();
            return new int[] {first,
                    first + (int) text.substring(start, end).chars().filter(character -> character == '\n').count()};
        }).toList();
    }
}
