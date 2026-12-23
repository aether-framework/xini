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
import com.intellij.codeInsight.editorActions.enter.EnterHandlerDelegateAdapter;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.actionSystem.EditorActionHandler;
import com.intellij.openapi.util.Ref;
import com.intellij.psi.PsiFile;
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.xini.intellij.lang.XiniPsiFile;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Adds the closing bracket of a block when Enter is pressed behind a <code>{</code> that has none.
 *
 * <p>The platform would count the brackets of the whole file, which says nothing about this one as long as another
 * bracket is missing; {@link XiniBracketLayout} looks at the lines around it. A file with all brackets gets no other.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniEnterAfterBrace extends EnterHandlerDelegateAdapter {

    /**
     * Creates the handler; the platform calls this.
     */
    public XiniEnterAfterBrace() {
    }

    /**
     * Writes the closing bracket on a line of its own before the line is broken.
     *
     * @param file file in the editor
     * @param editor editor with any language
     * @param caret offset of the caret
     * @param advance number of characters the caret moves afterwards
     * @param context context of the action
     * @param original handler of the action, or {@code null}
     * @return {@link Result#DefaultForceIndent} when the bracket was added, {@link Result#Default} when the block has
     *         its closing bracket on another line, otherwise {@link Result#Continue}
     */
    @Override
    @NotNull
    public Result preprocessEnter(@NotNull final PsiFile file, @NotNull final Editor editor,
                                  @NotNull final Ref<Integer> caret, @NotNull final Ref<Integer> advance,
                                  @NotNull final DataContext context, @Nullable final EditorActionHandler original) {
        final int offset = caret.get();
        final XiniKind kind = file instanceof XiniPsiFile ? XiniTypingContext.kindAt(editor, offset - 1) : null;
        if (kind != XiniKind.L_BRACE && kind != XiniKind.SCRIPT_OPEN
                || !CodeInsightSettings.getInstance().INSERT_BRACE_ON_ENTER) {
            return Result.Continue;
        }
        final Document document = editor.getDocument();
        final int end = document.getLineEndOffset(document.getLineNumber(offset));
        if (CharArrayUtil.shiftForward(document.getCharsSequence(), offset, end, XiniTypingContext.BLANKS) < end) {
            return Result.Continue;
        }
        if (XiniBracketLayout.isClosedBlock(editor, offset - 1)) {
            return Result.Default;
        }
        document.insertString(end, "\n" + XiniTypingContext.indentOfLine(document,
                XiniBracketLayout.statement(editor, offset - 1)) + "}");
        return Result.DefaultForceIndent;
    }
}
