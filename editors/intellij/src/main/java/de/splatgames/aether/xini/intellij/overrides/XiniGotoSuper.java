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

import com.intellij.lang.LanguageCodeInsightActionHandler;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.TimeUnit;

/**
 * Leads from a key to the entry it overrides, as <em>Go to Super Method</em> does in Java.
 *
 * <p>The caret may be anywhere in the line of the key. Among several overriding keys in one line the last one that
 * begins at or before the caret counts, else the first. The keys come from {@link XiniOverridesService}, like the
 * icons in the gutter, and with several places the same list appears. Without the icons, or right after a change, the
 * answer of the server may still be on its way. The action then opens the entry when the answer arrives.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniGotoSuper implements LanguageCodeInsightActionHandler, DumbAware {

    /**
     * Time after which a late answer opens nothing any more, in milliseconds.
     */
    private static final long PATIENCE_MILLIS = 10_000;

    /**
     * Creates the handler.
     */
    public XiniGotoSuper() {
    }

    /**
     * Tells whether the caret is in the line of a key that overrides an entry, or may be in one.
     *
     * @param editor editor with the caret
     * @param file file of the editor
     * @return whether the action leads somewhere, or the server has not answered yet
     */
    @Override
    public boolean isValidFor(@NotNull final Editor editor, @NotNull final PsiFile file) {
        final VirtualFile shown = file.getOriginalFile().getVirtualFile();
        return at(editor, file) != null
                || shown != null && XiniOverridesService.of(file.getProject()).awaits(shown);
    }

    /**
     * Opens the overridden entry, or lets the user choose one of several. Does nothing without one, and nothing when
     * the user has gone on before the server answers.
     *
     * @param project project of the editor
     * @param editor editor with the caret
     * @param file file of the editor
     */
    @Override
    public void invoke(@NotNull final Project project, @NotNull final Editor editor, @NotNull final PsiFile file) {
        final XiniOverridesService service = XiniOverridesService.of(project);
        final VirtualFile shown = file.getOriginalFile().getVirtualFile();
        if (open(project, editor, file) || shown == null || !service.awaits(shown)) {
            return;
        }
        final long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(PATIENCE_MILLIS);
        final int caret = editor.getCaretModel().getOffset();
        final long text = editor.getDocument().getModificationStamp();
        service.whenAnswered(shown, () -> {
            if (!editor.isDisposed() && System.nanoTime() < end && editor.getCaretModel().getOffset() == caret
                    && editor.getDocument().getModificationStamp() == text
                    && FileEditorManager.getInstance(project).getSelectedTextEditor() == editor) {
                open(project, editor, file);
            }
        });
    }

    /**
     * Opens what the key in the line of the caret overrides.
     *
     * @param project project of the editor
     * @param editor editor with the caret
     * @param file file of the editor
     * @return whether there is such a key
     */
    private static boolean open(@NotNull final Project project, @NotNull final Editor editor,
                                @NotNull final PsiFile file) {
        final XiniOverridesService.Marked mark = at(editor, file);
        if (mark == null) {
            return false;
        }
        new OverridePlaces(project, XiniOverridesService.of(project), mark.key().overrides(), mark.complete())
                .open(JBPopupFactory.getInstance().guessBestPopupLocation(editor),
                        XiniOverridesMarkers.overriddenBy(mark.key().name()));
        return true;
    }

    /**
     * Tells that the action changes no file.
     *
     * @return {@code false}
     */
    @Override
    public boolean startInWriteAction() {
        return false;
    }

    /**
     * Returns the overriding key in the line of the caret.
     *
     * @param editor editor with the caret
     * @param file file of the editor
     * @return the key, or {@code null} when none in the line overrides an entry
     */
    @Nullable
    private static XiniOverridesService.Marked at(@NotNull final Editor editor, @NotNull final PsiFile file) {
        final VirtualFile shown = file.getOriginalFile().getVirtualFile();
        if (shown == null) {
            return null;
        }
        final Document document = editor.getDocument();
        final int caret = Math.min(editor.getCaretModel().getOffset(), document.getTextLength());
        final int line = document.getLineNumber(caret);
        XiniOverridesService.Marked found = null;
        for (final XiniOverridesService.Marked mark : XiniOverridesService.of(file.getProject()).marks(shown)) {
            final int start = mark.marker().getStartOffset();
            if (!mark.key().overrides().isEmpty() && document.getLineNumber(start) == line
                    && (found == null || start <= caret)) {
                found = mark;
            }
        }
        return found;
    }
}
