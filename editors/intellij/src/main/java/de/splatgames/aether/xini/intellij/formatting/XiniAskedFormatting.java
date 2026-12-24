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

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.actionSystem.ex.AnActionListener;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.util.Key;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Remembers in which editor the user asked for formatting.
 *
 * <p>The platform formats a saved or committed file in the same way, but a message at each save would be in the way.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniAskedFormatting implements AnActionListener {

    /**
     * Editor that waits for a message, kept at its document until the first request for it.
     */
    @NotNull
    private static final Key<Editor> ASKED = Key.create("de.splatgames.aether.xini.asked.formatting");

    /**
     * Creates the listener.
     */
    public XiniAskedFormatting() {
    }

    /**
     * Remembers the editor of a formatting action and forgets it at the next other action.
     *
     * @param action the action that will run
     * @param event what it runs with
     */
    @Override
    public void beforeActionPerformed(@NotNull final AnAction action, @NotNull final AnActionEvent event) {
        final Editor editor = event.getData(CommonDataKeys.EDITOR);
        if (editor != null) {
            final String id = ActionManager.getInstance().getId(action);
            editor.getDocument().putUserData(ASKED, IdeActions.ACTION_EDITOR_REFORMAT.equals(id)
                    || "ShowReformatFileDialog".equals(id) ? editor : null);
        }
    }

    /**
     * Returns the editor in which the user asked for formatting, once.
     *
     * @param document the document that is formatted
     * @return the editor, or {@code null} when the user did not ask for it
     */
    @Nullable
    static Editor take(@NotNull final Document document) {
        final Editor editor = document.getUserData(ASKED);
        document.putUserData(ASKED, null);
        return editor == null || editor.isDisposed() ? null : editor;
    }
}
