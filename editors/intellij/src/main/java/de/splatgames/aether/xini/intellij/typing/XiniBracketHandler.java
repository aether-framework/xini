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
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiFile;
import com.intellij.psi.tree.IElementType;
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.intellij.lang.XiniPsiFile;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;

/**
 * Closes a typed bracket and steps over a closing one.
 *
 * <p>The platform decides both by counting the brackets of the whole file. While a file is written, a bracket is often
 * missing somewhere, and then the platform takes the closing bracket of another block for the one of the new bracket.
 * Here {@link XiniBracketLayout} decides by the lines around it. A typed {@code ]} that is the first text of its line
 * also moves below the line of its opening bracket; for other closing brackets the platform asks
 * {@link XiniTypingActions}.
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
     * Steps over a closing bracket that belongs to the opening one before the caret, and over the end of a statement.
     *
     * @param typed typed character
     * @param project project of the editor
     * @param editor editor with any language
     * @param file file in the editor
     * @param fileType type of the file
     * @return {@link Result#STOP} when the caret has moved, otherwise {@link Result#CONTINUE}
     */
    @Override
    @NotNull
    public Result beforeCharTyped(final char typed, @NotNull final Project project, @NotNull final Editor editor,
                                  @NotNull final PsiFile file, @NotNull final FileType fileType) {
        final int offset = editor.getCaretModel().getOffset();
        final CharSequence text = editor.getDocument().getCharsSequence();
        if (")]}".indexOf(typed) >= 0 && file instanceof XiniPsiFile && offset < text.length()
                && text.charAt(offset) == typed && !editor.getSelectionModel().hasSelection()
                && CodeInsightSettings.getInstance().AUTOINSERT_PAIR_BRACKET
                && XiniBracketLayout.isOwnCloser(editor, offset)) {
            editor.getCaretModel().moveToOffset(offset + 1);
            return Result.STOP;
        }
        if (typed == ';' && file instanceof XiniPsiFile && !editor.getSelectionModel().hasSelection()
                && XiniTypingContext.kindAt(editor, offset) == XiniKind.SEMI) {
            editor.getCaretModel().moveToOffset(offset + 1);
            return Result.STOP;
        }
        return Result.CONTINUE;
    }

    /**
     * Keeps the platform from closing a bracket, which it does at the end of a file whatever stands before it.
     *
     * @param typed typed character
     * @param project project of the editor
     * @param editor editor with any language
     * @param file file in the editor
     * @return {@link Result#STOP} in a file that this handler takes care of, otherwise {@link Result#CONTINUE}
     */
    @Override
    @NotNull
    public Result beforeClosingParenInserted(final char typed, @NotNull final Project project,
                                             @NotNull final Editor editor, @NotNull final PsiFile file) {
        return file instanceof XiniPsiFile ? Result.STOP : Result.CONTINUE;
    }

    /**
     * Closes the bracket or indents the line after a bracket or the dot of a call was typed.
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
        if ("([{].".indexOf(typed) < 0 || !(file instanceof XiniPsiFile)) {
            return Result.CONTINUE;
        }
        final Document document = editor.getDocument();
        final int offset = editor.getCaretModel().getOffset() - 1;
        final XiniKind kind = XiniTypingContext.kindAt(editor, offset);
        if (typed == ']' || typed == '.') {
            if ((kind == XiniKind.R_BRACKET || kind == XiniKind.DOT)
                    && XiniTypingContext.isFirstOnLine(document, offset)) {
                EnterHandler.adjustLineIndentNoCommit(XiniPsiLanguage.INSTANCE, document, editor, offset);
            }
            return Result.CONTINUE;
        }
        final XiniKind shape = XiniTypingContext.shapeOf(kind);
        if (!CodeInsightSettings.getInstance().AUTOINSERT_PAIR_BRACKET || !XiniTypingContext.isOpener(kind)
                || shape == null) {
            return Result.CONTINUE;
        }
        if (kind == XiniKind.INTERPOLATION_OPEN ? isUnclosed(document, offset + 1)
                : allowsClosing(editor, offset + 1) && !XiniBracketLayout.hasOwnCloser(editor, offset)) {
            document.insertString(offset + 1, shape == XiniKind.R_BRACE ? "}" : shape == XiniKind.R_PAREN ? ")" : "]");
        }
        return Result.CONTINUE;
    }

    /**
     * Reports whether a bracket may be closed in front of what stands behind it.
     *
     * @param editor editor with XINI
     * @param offset offset behind the opening bracket
     * @return {@code true} at the end of the text and before a blank, a comment, a separator and a closing bracket
     */
    private static boolean allowsClosing(@NotNull final Editor editor, final int offset) {
        if (offset >= editor.getDocument().getTextLength()) {
            return true;
        }
        final IElementType next = XiniTypingContext.tokensAt(editor, offset).getTokenType();
        if (XiniElementTypes.WHITE_SPACE.contains(next) || XiniElementTypes.COMMENTS.contains(next)) {
            return true;
        }
        final XiniKind kind = XiniTypingContext.kindOf(next);
        return kind == XiniKind.COMMA || kind == XiniKind.SEMI || XiniTypingContext.isCloser(kind);
    }

    /**
     * Reports whether a script in a string has no closing bracket yet.
     *
     * @param document text
     * @param start offset behind the opening bracket
     * @return {@code true} when neither a script nor a closing bracket follows on the line, or another script follows
     *         first
     */
    private static boolean isUnclosed(@NotNull final Document document, final int start) {
        final CharSequence text = document.getCharsSequence();
        final int end = document.getLineEndOffset(document.getLineNumber(start));
        if (start < end && ENDS.indexOf(text.charAt(start)) < 0 && !CharArrayUtil.regionMatches(text, start, "\\{")) {
            return false;
        }
        for (int offset = start; offset < end && text.charAt(offset) != '"'; offset++) {
            if (text.charAt(offset) == '}') {
                return false;
            }
            if (text.charAt(offset) == '\\') {
                if (CharArrayUtil.regionMatches(text, offset, "\\{")) {
                    return true;
                }
                offset++;
            }
        }
        return true;
    }
}
