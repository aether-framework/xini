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

package de.splatgames.aether.xini.intellij.moving;

import com.intellij.codeInsight.editorActions.moveUpDown.LineRange;
import com.intellij.codeInsight.editorActions.moveUpDown.StatementUpDownMover;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.SelectionModel;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import org.jetbrains.annotations.NotNull;

/**
 * Tells the platform which lines <em>Move Statement Up</em> and <em>Move Statement Down</em> swap in a XINI file.
 *
 * <p>A key, a section, a function or a statement moves as a whole with its comments and attributes and keeps its
 * indentation. Where a move would change what the file means as data, nothing happens. Where the file has an error, and
 * on a blank line, the platform moves the line. <em>Move Line Up</em> and <em>Move Line Down</em> never ask this class.
 *
 * <p>The platform calls it on the thread of the user interface with a tree that fits the text. An instance has no
 * state.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniMover extends StatementUpDownMover {

    /**
     * Creates the mover, which the platform does.
     */
    public XiniMover() {
    }

    /**
     * Decides about the lines at the caret.
     *
     * @param editor editor with the caret and the selection
     * @param file file in the editor
     * @param info receives the lines to swap, or the note that nothing moves
     * @param down whether to move down instead of up
     * @return {@code false} when the platform is to move the line, and for files of other languages
     */
    @Override
    public boolean checkAvailable(@NotNull final Editor editor, @NotNull final PsiFile file,
                                  @NotNull final MoveInfo info, final boolean down) {
        if (file.getLanguage() != XiniPsiLanguage.INSTANCE) {
            return false;
        }
        final SelectionModel selection = editor.getSelectionModel();
        return switch (XiniMove.plan(file, editor.getDocument().getImmutableCharSequence(),
                selection.getSelectionStart(), selection.getSelectionEnd(), down)) {
            case XiniMove.Swap swap -> {
                info.toMove = new LineRange(swap.first(), swap.firstEnd());
                info.toMove2 = new LineRange(swap.second(), swap.secondEnd());
                info.indentSource = false;
                info.indentTarget = false;
                yield true;
            }
            case XiniMove.Stay _ -> info.prohibitMove();
            case XiniMove.Lines _ -> false;
        };
    }
}
