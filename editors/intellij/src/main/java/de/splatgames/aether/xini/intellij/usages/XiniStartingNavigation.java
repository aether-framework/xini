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

package de.splatgames.aether.xini.intellij.usages;

import com.intellij.codeInsight.hint.HintManager;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.AnActionResult;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.actionSystem.ex.AnActionListener;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.XiniLibrary;
import de.splatgames.aether.xini.intellij.XiniServerFiles;
import de.splatgames.aether.xini.intellij.lang.XiniPsiFile;
import org.jetbrains.annotations.NotNull;

/**
 * Repeats Go to Declaration on a use when the language server did not know the file yet.
 *
 * <p>The platform asks only a server that knows the file, so right after opening it the answer would be that there is
 * no declaration. That message is taken away before it is painted. As soon as the server can answer, the action runs
 * once more, unless the user has typed or moved the caret by then. When it cannot, a message says why, at once for a
 * file that is not part of the project. A declared name needs no second run, because the search for its uses waits by
 * itself.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniStartingNavigation implements AnActionListener {

    /**
     * What the user can do after a message.
     */
    @NotNull
    private static final String AGAIN = "Try again";

    /**
     * Creates the listener.
     */
    public XiniStartingNavigation() {
    }

    /**
     * Prepares the second run.
     *
     * @param action the action that ran
     * @param event what it ran with
     * @param result how it ended
     */
    @Override
    public void afterActionPerformed(@NotNull final AnAction action, @NotNull final AnActionEvent event,
                                     @NotNull final AnActionResult result) {
        final Project project = event.getProject();
        final Editor editor = event.getData(CommonDataKeys.EDITOR);
        if (project == null || editor == null || !result.isPerformed()
                || action != ActionManager.getInstance().getAction(IdeActions.ACTION_GOTO_DECLARATION)) {
            return;
        }
        final PsiFile file = PsiDocumentManager.getInstance(project).getPsiFile(editor.getDocument());
        if (!(file instanceof XiniPsiFile)) {
            return;
        }
        final XiniServerFiles files = XiniServerFiles.of(project);
        final VirtualFile place = file.getViewProvider().getVirtualFile();
        // The plugin itself knows the names in a text of the library.
        if (XiniLibrary.address(place) != null || files.client(place) != null) {
            return;
        }
        final int offset = editor.getCaretModel().getOffset();
        if (isDeclared(file, offset)) {
            return;
        }
        HintManager.getInstance().hideAllHints();
        if (!files.isServed(place)) {
            XiniServerFiles.show(editor, files.reason(place, AGAIN));
            return;
        }
        final long stamp = editor.getDocument().getModificationStamp();
        final String origin = event.getPlace();
        final Task wait = new Task.Backgroundable(project, "Waiting for the XINI Language Server", true) {

            /**
             * Whether the server can answer.
             */
            private boolean ready;

            /**
             * Waits for the server.
             *
             * @param indicator the indicator, which the user can cancel
             */
            @Override
            public void run(@NotNull final ProgressIndicator indicator) {
                this.ready = files.await(place) != null;
            }

            /**
             * Runs the action again or says why not.
             */
            @Override
            public void onSuccess() {
                if (editor.isDisposed() || editor.getCaretModel().getOffset() != offset
                        || editor.getDocument().getModificationStamp() != stamp
                        || FileEditorManager.getInstance(project).getSelectedTextEditor() != editor) {
                    return;
                }
                if (!this.ready) {
                    XiniServerFiles.show(editor, files.reason(place, AGAIN));
                    return;
                }
                ActionUtil.performAction(action, AnActionEvent.createEvent(action, SimpleDataContext.builder()
                        .add(CommonDataKeys.PROJECT, project).add(CommonDataKeys.EDITOR, editor)
                        .add(CommonDataKeys.PSI_FILE, file).add(CommonDataKeys.VIRTUAL_FILE, place).build(), null,
                        origin, ActionUiKind.NONE, null));
            }
        };
        // The platform allows no task before the action has ended.
        ApplicationManager.getApplication().invokeLater(wait::queue, project.getDisposed());
    }

    /**
     * Reports whether a declared name is at a place or ends there.
     *
     * @param file the file
     * @param offset the place
     * @return whether one is
     */
    private static boolean isDeclared(@NotNull final PsiFile file, final int offset) {
        final XiniDeclarations declarations = new XiniDeclarations();
        for (int at = offset; at >= Math.max(0, offset - 1); at--) {
            for (PsiElement element = file.findElementAt(at); element != null && element != file;
                    element = element.getParent()) {
                if (!declarations.getDeclarations(element, 0).isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }
}
