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
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.openapi.util.Ref;
import com.intellij.psi.PsiFile;
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.intellij.lang.XiniPsiFile;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Adds the closing bracket of a block when Enter is pressed behind a <code>{</code> that has none.
 *
 * <p>The platform would count the brackets of the whole file, which says nothing about this one as long as another
 * bracket is missing; {@link XiniBracketLayout} looks at the lines around it, as it does when the bracket is typed.
 * Blanks may stand before the caret, and a comment behind it stays on the line of the bracket.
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
        final Document document = editor.getDocument();
        final int offset = caret.get();
        final int opener = CharArrayUtil.shiftBackward(document.getCharsSequence(), offset - 1,
                XiniTypingContext.BLANKS);
        final XiniKind kind = file instanceof XiniPsiFile ? XiniTypingContext.kindAt(editor, opener) : null;
        if (kind != XiniKind.L_BRACE && kind != XiniKind.SCRIPT_OPEN
                || !CodeInsightSettings.getInstance().INSERT_BRACE_ON_ENTER) {
            return Result.Continue;
        }
        final int end = document.getLineEndOffset(document.getLineNumber(offset));
        final int next = CharArrayUtil.shiftForward(document.getCharsSequence(), offset, end,
                XiniTypingContext.BLANKS);
        if (next < end) {
            final HighlighterIterator comment = XiniTypingContext.tokensAt(editor, next);
            if (!XiniElementTypes.COMMENTS.contains(comment.getTokenType()) || comment.getEnd() < end
                    || document.getLineNumber(comment.getEnd() - 1) != document.getLineNumber(next)) {
                if (kind != XiniKind.L_BRACE || !isWhole(editor, next, end)
                        || XiniBracketLayout.hasOwnCloser(editor, opener)) {
                    return Result.Continue;
                }
                document.insertString(end, closer(editor, opener));
                return Result.DefaultForceIndent;
            }
            // The comment says something about the line of the bracket and stays there.
            caret.set(end);
        }
        if (XiniBracketLayout.hasOwnCloser(editor, opener)) {
            return Result.Default;
        }
        document.insertString(end, closer(editor, opener));
        return Result.DefaultForceIndent;
    }

    /**
     * Writes the line that closes a block.
     *
     * @param editor editor with XINI
     * @param opener start of the opening bracket
     * @return a line break and the bracket below the statement of the block
     */
    @NotNull
    private static String closer(@NotNull final Editor editor, final int opener) {
        return "\n" + XiniTypingContext.indentOfLine(editor.getDocument(),
                XiniBracketLayout.statement(editor, opener)) + "}";
    }

    /**
     * Reports whether the rest of a line can become the whole content of a block.
     *
     * @param editor editor with XINI
     * @param from start of the first token behind the opening bracket
     * @param end end of the line
     * @return {@code false} when it closes a bracket from before it, opens one, or ends within a token
     */
    private static boolean isWhole(@NotNull final Editor editor, final int from, final int end) {
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, from);
        int open = 0;
        for (; !tokens.atEnd() && tokens.getStart() < end; tokens.advance()) {
            final XiniKind kind = XiniTypingContext.kindAt(tokens);
            if (XiniTypingContext.isOpener(kind)) {
                open++;
            } else if (XiniTypingContext.isCloser(kind) && --open < 0) {
                return false;
            }
            if (tokens.getEnd() > end && !XiniElementTypes.WHITE_SPACE.contains(tokens.getTokenType())) {
                return false;
            }
        }
        return open == 0;
    }
}
