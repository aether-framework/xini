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

import com.intellij.codeInsight.intention.impl.ShowIntentionActionsHandler;
import com.intellij.lang.Language;
import com.intellij.lang.refactoring.InlineActionHandler;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.util.concurrency.AppExecutorUtil;
import de.splatgames.aether.xini.intellij.lang.XiniPsiFile;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Lets Refactor | Inline work at the name of a local variable.
 *
 * <p>The server alone decides whether the value can stand at the uses of the variable, and it writes the change. The
 * change is the one that the platform got from the server for the list of Alt+Enter.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniInlineHandler extends InlineActionHandler {

    /**
     * Title of the change in the list of Alt+Enter.
     */
    private static final String TITLE = "Inline variable";

    /**
     * How many characters before a name the word {@code let} is looked for.
     */
    private static final int MAX_FRONT = 200;

    /**
     * What stands before the name of a new variable.
     */
    @NotNull
    private static final Pattern DECLARED = Pattern.compile("\\blet\\s+(?:mut\\s+)?$");

    /**
     * Creates the extension-point implementation.
     */
    public XiniInlineHandler() {
    }

    /**
     * Reports whether this handler takes care of a language.
     *
     * @param language the language at the caret
     * @return {@code true} for XINI
     */
    @Override
    public boolean isEnabledForLanguage(@NotNull final Language language) {
        return language.isKindOf(XiniPsiLanguage.INSTANCE);
    }

    /**
     * Reports whether an element is the name of a new variable. The server is not asked for that.
     *
     * @param element the element at the caret
     * @return whether {@code let} stands in front of it
     */
    @Override
    public boolean canInlineElement(@NotNull final PsiElement element) {
        if (!(element.getContainingFile() instanceof final XiniPsiFile file)) {
            return false;
        }
        final String name = element.getText();
        final int start = element.getTextRange().getStartOffset();
        final CharSequence text = file.getViewProvider().getContents();
        return !name.isEmpty() && (Character.isLetter(name.codePointAt(0)) || name.startsWith("_"))
                && !name.equals("mut") && start <= text.length()
                && DECLARED.matcher(text.subSequence(Math.max(0, start - MAX_FRONT), start)).find();
    }

    /**
     * Writes the value of the variable at its uses, or says at the caret why it does not.
     *
     * @param project the project
     * @param editor the editor, or {@code null} outside one
     * @param element the name
     */
    @Override
    public void inlineElement(@NotNull final Project project, final Editor editor,
                              @NotNull final PsiElement element) {
        final PsiFile file = element.getContainingFile();
        if (editor == null || file == null) {
            return;
        }
        final int caret = editor.getCaretModel().getOffset();
        ReadAction.nonBlocking(() -> Optional.ofNullable(XiniSurroundDescriptor.offeredFor(editor, file, TITLE)))
                .withDocumentsCommitted(project)
                .expireWith(XiniServerFiles.of(project))
                .expireWhen(() -> editor.isDisposed() || !file.isValid()
                        || editor.getCaretModel().getOffset() != caret)
                .finishOnUiThread(ModalityState.defaultModalityState(), offered -> offered.ifPresentOrElse(
                        change -> ShowIntentionActionsHandler.chooseActionAndInvoke(file, editor, change, TITLE),
                        () -> refuse(project, editor, file)))
                .submit(AppExecutorUtil.getAppExecutorService());
    }

    /**
     * Says why there is no change.
     *
     * @param project the project
     * @param editor the editor
     * @param file its file
     */
    private static void refuse(@NotNull final Project project, @NotNull final Editor editor,
                               @NotNull final PsiFile file) {
        final VirtualFile place = file.getViewProvider().getVirtualFile();
        final XiniServerFiles files = XiniServerFiles.of(project);
        XiniServerFiles.show(editor, files.client(place) == null ? files.reason(place, "Inline the variable again")
                : "The value cannot take the place of this variable without a change of what the script does.");
    }
}
