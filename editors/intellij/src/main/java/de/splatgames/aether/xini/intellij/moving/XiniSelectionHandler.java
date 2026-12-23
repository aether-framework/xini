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

import com.intellij.codeInsight.editorActions.ExtendWordSelectionHandlerBase;
import com.intellij.codeInsight.editorActions.SelectWordUtil;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;

/**
 * Tells the platform how <em>Extend Selection</em> and <em>Shrink Selection</em> walk through a XINI file.
 *
 * <p>The steps follow the tree: a name, the expression around it, the statement, the block, the function, the function
 * with its comment, the section and the file. The words come from here too, as {@link XiniWordFilter} turns off the
 * platform's own, which add whole lines. The platform calls the handler on the thread of the user interface, once
 * for each element around the caret. An instance has no state.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniSelectionHandler extends ExtendWordSelectionHandlerBase {

    /**
     * Creates the handler, which the platform does.
     */
    public XiniSelectionHandler() {
    }

    /**
     * Reports whether an element belongs to a XINI file.
     *
     * @param element element around the caret
     * @return {@code true} for each element of a XINI file, those of the XINI library among them
     */
    @Override
    public boolean canSelect(@NotNull final PsiElement element) {
        return isXini(element);
    }

    /**
     * Reports whether an element belongs to a XINI file.
     *
     * @param element element of any file
     * @return {@code true} for each element of a XINI file
     */
    static boolean isXini(@NotNull final PsiElement element) {
        final PsiFile file = element.getContainingFile();
        return file != null && file.getLanguage() == XiniPsiLanguage.INSTANCE;
    }

    /**
     * Returns the steps of an element.
     *
     * @param element element around the caret
     * @param text text of the editor
     * @param cursorOffset offset of the caret
     * @param editor editor with the caret
     * @return the words at the caret for a leaf, and the ranges of the tree
     */
    @Override
    @NotNull
    public @Unmodifiable List<TextRange> select(@NotNull final PsiElement element,
                                                @NotNull final CharSequence text,
                                                final int cursorOffset,
                                                @NotNull final Editor editor) {
        final List<TextRange> ranges = new ArrayList<>(XiniSelection.of(element));
        if (element.getFirstChild() == null) {
            SelectWordUtil.addWordSelection(editor.getSettings().isCamelWords(), text, cursorOffset, ranges);
        }
        return ranges;
    }
}
