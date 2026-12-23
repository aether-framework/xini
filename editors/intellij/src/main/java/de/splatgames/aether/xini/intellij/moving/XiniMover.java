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
import com.intellij.openapi.editor.Caret;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Tells the platform which lines <em>Move Statement Up</em> and <em>Move Statement Down</em> swap in a XINI file.
 *
 * <p>A key, a section, a function or a statement moves as a whole with its comments and attributes and keeps its
 * indentation. A blank line passes a whole declaration. Several carets move as one block. Where a move would change
 * what the file means as data, nothing happens. Where the file has an error, the platform moves the line. <em>Move Line Up</em> and <em>Move Line Down</em> never ask this class.
 *
 * <p>The platform calls it on the thread of the user interface with a tree that fits the text. An instance has no
 * state.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniMover extends StatementUpDownMover {

    /**
     * Set on an editor between the two steps of a move when its file has no line break at the end.
     */
    @NotNull
    private static final Key<Boolean> NO_FINAL_BREAK = Key.create("xini.move.noFinalBreak");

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
        final List<Caret> carets = editor.getCaretModel().getAllCarets();
        // The platform asks once for each caret, the one at the far end in the direction of the move first. That one
        // moves them all.
        final boolean leads = editor.getCaretModel().getCurrentCaret() == (down ? carets.getLast() : carets.getFirst());
        final List<TextRange> selections = carets.stream()
                .map((@NotNull final Caret caret) ->
                        new TextRange(caret.getSelectionStart(), caret.getSelectionEnd()))
                .toList();
        return switch (XiniMove.plan(file, editor.getDocument().getImmutableCharSequence(), selections, down)) {
            case XiniMove.Swap swap -> {
                if (!leads) {
                    yield info.prohibitMove();
                }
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

    /**
     * Remembers a file without a line break at its end.
     *
     * @param editor editor of the file
     * @param info lines that are about to be swapped
     * @param down whether they move down
     */
    @Override
    public void beforeMove(@NotNull final Editor editor, @NotNull final MoveInfo info, final boolean down) {
        final CharSequence text = editor.getDocument().getImmutableCharSequence();
        editor.putUserData(NO_FINAL_BREAK, StringUtil.endsWithChar(text, '\n') ? null : Boolean.TRUE);
    }

    /**
     * Takes away the line break the platform adds at the end of a file that had none.
     *
     * @param editor editor of the file
     * @param file file in the editor
     * @param info lines that were swapped
     * @param down whether they moved down
     */
    @Override
    public void afterMove(@NotNull final Editor editor, @NotNull final PsiFile file, @NotNull final MoveInfo info,
                          final boolean down) {
        final Document document = editor.getDocument();
        final int length = document.getTextLength();
        if (editor.getUserData(NO_FINAL_BREAK) != null
                && StringUtil.endsWithChar(document.getImmutableCharSequence(), '\n')) {
            document.deleteString(length - 1, length);
        }
        editor.putUserData(NO_FINAL_BREAK, null);
    }
}
