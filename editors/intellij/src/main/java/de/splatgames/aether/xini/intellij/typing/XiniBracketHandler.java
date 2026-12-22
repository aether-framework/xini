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

import com.intellij.codeInsight.CodeInsightSettings;
import com.intellij.codeInsight.editorActions.EnterHandler;
import com.intellij.codeInsight.editorActions.TypedHandlerDelegate;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;

/**
 * Does for two brackets what the platform does for all others.
 *
 * <p>A typed {@code ]} that is the first text of its line moves below the line of its opening bracket; for other
 * closing brackets the platform asks {@link XiniTypingActions}. The script that begins in a string is closed here,
 * because its closing bracket is missing until then and the platform would take the next one in the file for it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniBracketHandler extends TypedHandlerDelegate {

    /**
     * Characters behind the caret that belong to no script yet.
     */
    private static final String ENDS = " \t\n\"";

    /**
     * Creates the handler; the platform calls this.
     */
    public XiniBracketHandler() {
    }

    /**
     * Indents the line or closes the script after the bracket was typed.
     *
     * @param typed typed character
     * @param project project of the editor
     * @param editor editor with any language
     * @param file file in the editor
     * @return always {@link Result#CONTINUE}
     */
    @Override
    @NotNull
    public Result charTyped(final char typed, @NotNull final Project project, @NotNull final Editor editor,
                            @NotNull final PsiFile file) {
        final Document document = editor.getDocument();
        final int offset = editor.getCaretModel().getOffset() - 1;
        if (typed == ']' && XiniTypingContext.kindAt(editor, offset) == XiniKind.R_BRACKET
                && XiniTypingContext.isFirstOnLine(document, offset)) {
            EnterHandler.adjustLineIndentNoCommit(XiniPsiLanguage.INSTANCE, document, editor, offset);
        }
        if (typed == '{' && XiniTypingContext.kindAt(editor, offset) == XiniKind.INTERPOLATION_OPEN
                && CodeInsightSettings.getInstance().AUTOINSERT_PAIR_BRACKET && isUnclosed(document, offset + 1)) {
            document.insertString(offset + 1, "}");
        }
        return Result.CONTINUE;
    }

    /**
     * Reports whether a script in a string has no closing bracket yet.
     *
     * @param document text
     * @param start offset behind the opening bracket
     * @return {@code true} when neither a script nor a closing bracket follows on the line
     */
    private static boolean isUnclosed(@NotNull final Document document, final int start) {
        final CharSequence text = document.getCharsSequence();
        final int end = document.getLineEndOffset(document.getLineNumber(start));
        if (start < end && ENDS.indexOf(text.charAt(start)) < 0) {
            return false;
        }
        for (int offset = start; offset < end && text.charAt(offset) != '"'; offset++) {
            if (text.charAt(offset) == '}') {
                return false;
            }
        }
        return true;
    }
}
