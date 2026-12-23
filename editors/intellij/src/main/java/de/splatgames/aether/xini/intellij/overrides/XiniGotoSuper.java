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
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Leads from a key to the entry it overrides, as <em>Go to Super Method</em> does in Java.
 *
 * <p>The caret may be anywhere in the line of the key. Among several overriding keys in one line the last one that
 * begins at or before the caret counts, else the first. The keys come from {@link XiniOverridesService}, like the
 * icons in the gutter, and with several places the same list appears.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniGotoSuper implements LanguageCodeInsightActionHandler, DumbAware {

    /**
     * Creates the handler.
     */
    public XiniGotoSuper() {
    }

    /**
     * Tells whether the caret is in the line of a key that overrides an entry.
     *
     * @param editor editor with the caret
     * @param file file of the editor
     * @return whether the action leads somewhere
     */
    @Override
    public boolean isValidFor(@NotNull final Editor editor, @NotNull final PsiFile file) {
        return at(editor, file) != null;
    }

    /**
     * Opens the overridden entry, or lets the user choose one of several. Does nothing without one.
     *
     * @param project project of the editor
     * @param editor editor with the caret
     * @param file file of the editor
     */
    @Override
    public void invoke(@NotNull final Project project, @NotNull final Editor editor, @NotNull final PsiFile file) {
        final XiniOverridesService.Marked mark = at(editor, file);
        if (mark != null) {
            new OverridePlaces(project, XiniOverridesService.of(project), mark.key().overrides(), mark.complete())
                    .open(JBPopupFactory.getInstance().guessBestPopupLocation(editor),
                            XiniOverridesMarkers.overriddenBy(mark.key().name()));
        }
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
