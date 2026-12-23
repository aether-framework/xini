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

package de.splatgames.aether.xini.intellij.typing;

import com.intellij.codeInsight.AutoPopupController;
import com.intellij.codeInsight.lookup.Lookup;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupEvent;
import com.intellij.codeInsight.lookup.LookupListener;
import com.intellij.codeInsight.lookup.LookupManagerListener;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Opens the completion list again after a folder was accepted in an include path.
 *
 * <p>The platform opens the list after a typed slash, but not after one that an accepted item has inserted. Only
 * folders end with a slash among the items of XINI. The list opens as it does while typing, so it stays closed when
 * the user has turned that off in the settings.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniFolderCompletion implements LookupManagerListener {

    /**
     * Creates the listener.
     */
    public XiniFolderCompletion() {
    }

    /**
     * Waits for the item that is accepted in a new list.
     *
     * @param before list that was open, or {@code null}
     * @param after list that is open now, or {@code null}
     */
    @Override
    public void activeLookupChanged(@Nullable final Lookup before, @Nullable final Lookup after) {
        if (after != null) {
            after.addLookupListener(new LookupListener() {
                @Override
                public void itemSelected(@NotNull final LookupEvent event) {
                    if (isFolder(event.getItem(), after.getPsiFile())) {
                        // The platform tells its listeners before it has inserted the item.
                        ApplicationManager.getApplication().invokeLater(() -> open(after.getEditor()));
                    }
                }
            });
        }
    }

    /**
     * Tells whether an accepted item is a folder of an include path.
     *
     * @param item the item, or {@code null} when the platform names none
     * @param file file of the list, or {@code null}
     * @return whether the path goes on behind it
     */
    static boolean isFolder(@Nullable final LookupElement item, @Nullable final PsiFile file) {
        return item != null && file != null && file.getLanguage() == XiniPsiLanguage.INSTANCE
                && item.getLookupString().endsWith("/");
    }

    /**
     * Opens the list at the caret when it is still behind the folder.
     *
     * @param editor editor of the list
     */
    private static void open(@NotNull final Editor editor) {
        final int caret = editor.isDisposed() ? 0 : editor.getCaretModel().getOffset();
        if (caret > 0 && editor.getDocument().getCharsSequence().charAt(caret - 1) == '/') {
            AutoPopupController.getInstance(editor.getProject()).scheduleAutoPopup(editor);
        }
    }
}
