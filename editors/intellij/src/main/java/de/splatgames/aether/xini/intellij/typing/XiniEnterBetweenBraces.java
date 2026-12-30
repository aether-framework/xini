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

import com.intellij.codeInsight.editorActions.EnterHandler;
import com.intellij.codeInsight.editorActions.enter.EnterBetweenBracesDelegate;
import com.intellij.lang.Language;
import com.intellij.openapi.editor.Editor;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Puts the closing bracket on a line of its own when Enter is pressed between two brackets.
 *
 * <p>Beside the brackets of Java these are the square ones of a list. A section header stays on its line.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniEnterBetweenBraces extends EnterBetweenBracesDelegate {

    /**
     * Creates the delegate; the platform calls this.
     */
    public XiniEnterBetweenBraces() {
    }

    /**
     * Reports whether two characters are brackets of the same shape.
     *
     * @param opener character before the caret
     * @param closer character behind the caret
     * @return {@code true} for a round, a curly and a square pair
     */
    @Override
    protected boolean isBracePair(final char opener, final char closer) {
        return super.isBracePair(opener, closer) || opener == '[' && closer == ']';
    }

    /**
     * Reports whether two characters are no brackets of their own but parts of one token.
     *
     * @param file file in the editor
     * @param editor editor with XINI
     * @param opener offset of the character before the caret
     * @param closer offset of the character behind the caret
     * @return {@code true} when they are text or do not belong together
     */
    @Override
    public boolean bracesAreInTheSameElement(@NotNull final PsiFile file, @NotNull final Editor editor,
                                             final int opener, final int closer) {
        return !XiniTypingContext.isPair(editor, opener, closer);
    }

    /**
     * Reports whether the brackets stand in a comment.
     *
     * @param file file in the editor
     * @param editor editor with XINI
     * @param offset offset of the caret
     * @return always {@code false}, because brackets in a comment are no tokens
     */
    @Override
    public boolean isInComment(@NotNull final PsiFile file, @NotNull final Editor editor, final int offset) {
        return false;
    }

    /**
     * Indents the line with the closing bracket.
     *
     * @param file file in the editor
     * @param editor editor with XINI
     * @param offset offset of the closing bracket
     * @param language language at the caret, or {@code null}
     */
    @Override
    protected void formatAtOffset(@NotNull final PsiFile file, @NotNull final Editor editor, final int offset,
                                  @Nullable final Language language) {
        EnterHandler.adjustLineIndentNoCommit(language, editor.getDocument(), editor, offset);
    }
}
