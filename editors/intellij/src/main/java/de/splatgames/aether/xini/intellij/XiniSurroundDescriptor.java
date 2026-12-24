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

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.daemon.impl.ShowIntentionsPass;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.lang.surroundWith.SurroundDescriptor;
import com.intellij.lang.surroundWith.Surrounder;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiWhiteSpace;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Lists in Code | Surround With what the language server offers to put around the selection.
 *
 * <p>The server alone decides whether the selection can be surrounded, and it writes the change. The entry is the one
 * that the platform got from the server for the list of Alt+Enter.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniSurroundDescriptor implements SurroundDescriptor {

    /**
     * Creates the descriptor.
     */
    public XiniSurroundDescriptor() {
    }

    /**
     * Returns the first and the last element of a selection.
     *
     * @param file the file
     * @param start start of the selection
     * @param end end of the selection
     * @return both elements without the blanks at the ends, or nothing when the selection is blank or cuts one of them
     */
    @Override
    @NotNull
    public PsiElement @NotNull [] getElementsToSurround(@NotNull final PsiFile file, final int start, final int end) {
        PsiElement first = file.findElementAt(start);
        PsiElement last = end > start ? file.findElementAt(end - 1) : null;
        if (first instanceof PsiWhiteSpace) {
            first = PsiTreeUtil.nextLeaf(first);
        }
        if (last instanceof PsiWhiteSpace) {
            last = PsiTreeUtil.prevLeaf(last);
        }
        if (first == null || last == null || first.getTextRange().getStartOffset() < start
                || last.getTextRange().getEndOffset() > end
                || first.getTextRange().getStartOffset() > last.getTextRange().getStartOffset()) {
            return PsiElement.EMPTY_ARRAY;
        }
        return new PsiElement[] {first, last};
    }

    /**
     * Returns the entry of the list.
     *
     * @return a new entry on every call, because it remembers what the server offered
     */
    @Override
    @NotNull
    public Surrounder @NotNull [] getSurrounders() {
        return new Surrounder[] {new Offered()};
    }

    /**
     * Leaves room for the entries of the platform.
     *
     * @return {@code false}
     */
    @Override
    public boolean isExclusive() {
        return false;
    }

    /**
     * The change that the server offers for one selection.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Offered implements Surrounder {

        /**
         * How the titles of such changes begin.
         */
        private static final String TITLE = "Surround with ";

        /**
         * The entry of the list of Alt+Enter, or {@code null} while there is none.
         */
        @Nullable
        private volatile IntentionAction change;

        /**
         * Title of the entry. The platform uses one object for several changes one after the other.
         */
        @NotNull
        private volatile String title = TITLE;

        /**
         * Version of the text that the change belongs to.
         */
        private volatile long stamp;

        /**
         * Creates the entry.
         */
        private Offered() {
        }

        /**
         * Returns the name in the list, as Java shows it.
         *
         * @return the statement around the selection, such as {@code if}
         */
        @Override
        @NotNull
        public String getTemplateDescription() {
            return this.title.substring(TITLE.length()).replace("'", "");
        }

        /**
         * Looks for the change in the list of Alt+Enter. The platform calls this in the background with read access.
         *
         * @param elements the first and the last element of the selection, more of them for several carets
         * @return whether the server offers a change
         */
        @Override
        public boolean isApplicable(@NotNull final PsiElement @NotNull [] elements) {
            final PsiFile file = elements.length == 2 ? elements[0].getContainingFile() : null;
            final Document text = file == null ? null : file.getViewProvider().getDocument();
            if (text == null) {
                return false;
            }
            this.stamp = text.getModificationStamp();
            this.change = EditorFactory.getInstance().editors(text, file.getProject())
                    .filter(editor -> isSelected(editor, elements))
                    .flatMap(editor -> ShowIntentionsPass.getActionsToShow(editor, file).intentionsToShow.stream())
                    .map(HighlightInfo.IntentionActionDescriptor::getAction)
                    .filter(action -> action.getText().startsWith(TITLE)).findFirst().orElse(null);
            final IntentionAction offered = this.change;
            this.title = offered == null ? TITLE : offered.getText();
            return offered != null;
        }

        /**
         * Applies the change.
         *
         * @param project the project
         * @param editor the editor
         * @param elements the first and the last element of the selection
         * @return the made-up condition, which the platform selects, or {@code null} when the text or the list
         *         has changed since the server was asked
         */
        @Override
        @Nullable
        public TextRange surroundElements(@NotNull final Project project, @NotNull final Editor editor,
                                          @NotNull final PsiElement @NotNull [] elements) {
            final IntentionAction offered = this.change;
            final Document text = editor.getDocument();
            if (offered == null || text.getModificationStamp() != this.stamp
                    || !offered.getText().equals(this.title)) {
                return null;
            }
            final int start = elements[0].getTextRange().getStartOffset();
            offered.invoke(project, editor, elements[0].getContainingFile());
            final Pattern written = Objects.requireNonNull(XiniValueSelection.written(this.title));
            return XiniValueSelection.value(text.getCharsSequence(),
                    List.of(new TextRange(start, text.getTextLength())), written);
        }

        /**
         * Reports whether an editor has the selection that the elements come from.
         *
         * @param editor an editor of the file
         * @param elements the first and the last element
         * @return {@code true} when both lie in the selection of the only caret
         */
        private static boolean isSelected(@NotNull final Editor editor,
                                          @NotNull final PsiElement @NotNull [] elements) {
            return editor.getCaretModel().getCaretCount() == 1
                    && editor.getSelectionModel().getSelectionStart() <= elements[0].getTextRange().getStartOffset()
                    && editor.getSelectionModel().getSelectionEnd() >= elements[1].getTextRange().getEndOffset();
        }
    }
}
