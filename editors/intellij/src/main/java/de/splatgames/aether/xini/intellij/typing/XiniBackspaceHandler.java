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

import com.intellij.application.options.CodeStyle;
import com.intellij.codeInsight.CodeInsightSettings;
import com.intellij.codeInsight.editorActions.BackspaceHandlerDelegate;
import com.intellij.codeInsight.editorActions.SmartBackspaceMode;
import com.intellij.injected.editor.EditorWindow;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.psi.PsiFile;
import com.intellij.psi.TokenType;
import com.intellij.psi.codeStyle.lineIndent.LineIndentProvider;
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.intellij.lang.XiniPsiFile;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;

/**
 * Takes back with Backspace what was closed together with the deleted character.
 *
 * <p>The platform looks for the closing bracket after the opening one is gone. A lone closing bracket is text in XINI,
 * so it would stay. Which characters belong together is therefore seen before the deletion. A closing bracket that
 * another open bracket on the line needs stays. The closing quotes of an empty text block go with the
 * third quote that opened it.
 *
 * <p>In front of the first text of a line Backspace goes back to the indentation of the statement or element above, and
 * from there joins the line with the one above, as the platform does in a language with a formatter. The platform does
 * it here only where {@link XiniLineIndentProvider} knows the indentation; behind a finished line it does not, because
 * Enter keeps the indentation there.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniBackspaceHandler extends BackspaceHandlerDelegate {

    /**
     * Number of quotes at each end of a text block.
     */
    private static final int BLOCK_QUOTES = 3;

    /**
     * Number of characters behind the caret that go after the deletion, or -1 when the platform decides.
     */
    private int rest = -1;

    /**
     * Start of the blanks in front of the caret that {@link #blanks} replaces, or -1 when the platform decides.
     */
    private int from = -1;

    /**
     * What stands between the start and the first text of the line after the deletion.
     */
    @NotNull
    private String blanks = "";

    /**
     * Creates the handler; the platform calls this.
     */
    public XiniBackspaceHandler() {
    }

    /**
     * Sees what belongs to the character that is about to be deleted.
     *
     * @param deleted character in front of the caret
     * @param file file in the editor
     * @param editor editor with any language
     */
    @Override
    public void beforeCharDeleted(final char deleted, @NotNull final PsiFile file, @NotNull final Editor editor) {
        final int offset = editor.getCaretModel().getOffset() - 1;
        this.rest = -1;
        this.from = -1;
        if (!(file instanceof XiniPsiFile) || offset < 0) {
            return;
        }
        if (deleted == ' ' || deleted == '\t' || deleted == '\n') {
            this.goBack(file, editor, offset + 1, deleted == '\n');
        }
        if (offset + 1 >= editor.getDocument().getTextLength()) {
            return;
        }
        if (deleted == '{' || deleted == '[' || deleted == '(') {
            this.rest = closingBracket(editor, offset);
        } else if (deleted == '"' || deleted == '\'') {
            this.rest = closingBlock(editor, offset, deleted);
        }
    }

    /**
     * Removes what was found before.
     *
     * @param deleted the deleted character
     * @param file file in the editor
     * @param editor editor with any language
     * @return {@code true} when nothing is left to do for the platform
     */
    @Override
    public boolean charDeleted(final char deleted, @NotNull final PsiFile file, @NotNull final Editor editor) {
        final int length = this.rest;
        final int start = this.from;
        this.rest = -1;
        this.from = -1;
        final int offset = editor.getCaretModel().getOffset();
        if (start >= 0) {
            editor.getDocument().replaceString(start, CharArrayUtil.shiftForward(
                    editor.getDocument().getCharsSequence(), offset, XiniTypingContext.BLANKS), this.blanks);
            editor.getCaretModel().moveToOffset(start + this.blanks.length());
            return true;
        }
        if (length < 0) {
            return false;
        }
        editor.getDocument().deleteString(offset, offset + length);
        return true;
    }

    /**
     * Sees how far Backspace goes back in the blanks in front of a line whose indentation the platform does not know.
     *
     * @param file file in the editor
     * @param editor editor with XINI
     * @param offset offset of the caret
     * @param joins whether the deleted character is the line end above
     */
    private void goBack(@NotNull final PsiFile file, @NotNull final Editor editor, final int offset,
                        final boolean joins) {
        final Document document = editor.getDocument();
        final int line = document.getLineNumber(offset);
        final int start = document.getLineStartOffset(line);
        if (line == 0 || editor.isColumnMode() || editor.getProject() == null || editor instanceof EditorWindow
                || CodeInsightSettings.getInstance().getBackspaceMode() != SmartBackspaceMode.AUTOINDENT
                || !XiniTypingContext.isFirstOnLine(document, offset)
                || !LineIndentProvider.DO_NOT_ADJUST.equals(
                CodeStyle.getLineIndent(editor, XiniPsiLanguage.INSTANCE, start, false))) {
            return;
        }
        final int first = CharArrayUtil.shiftForward(document.getCharsSequence(), offset, XiniTypingContext.BLANKS);
        final int above = lastAbove(editor, first);
        if (above < 0) {
            return;
        }
        final String indent = XiniTypingContext.indentOfLine(document, XiniBracketLayout.statementOf(editor, above));
        if (!joins && editor.offsetToLogicalPosition(first).column
                > width(indent, CodeStyle.getIndentOptions(file).TAB_SIZE)) {
            this.from = start;
            this.blanks = indent;
            return;
        }
        final int aboveStart = document.getLineStartOffset(line - 1);
        this.from = CharArrayUtil.shiftBackward(document.getCharsSequence(), aboveStart,
                document.getLineEndOffset(line - 1) - 1, XiniTypingContext.BLANKS) + 1;
        this.blanks = this.from == aboveStart ? indent
                : " ".repeat(CodeStyle.getJoinedLinesSpacing(editor, XiniPsiLanguage.INSTANCE, first, false));
    }

    /**
     * Finds the end of the statement or element above a line, if its indentation says something about the line.
     *
     * @param editor editor with XINI
     * @param first offset of the first text of the line, or of its end
     * @return the start of its last token, or -1 when the line is part of a text or a comment, or stands outside of all
     *         brackets and does not begin with a brace, where a deeper line can continue a value
     */
    private static int lastAbove(@NotNull final Editor editor, final int first) {
        final XiniKind kind = XiniTypingContext.kindAt(editor, first);
        // Without its header a brace opens nothing and is stray text.
        final boolean brace = (kind == XiniKind.STRAY_TEXT || kind == XiniKind.L_BRACE)
                && editor.getDocument().getCharsSequence().charAt(first) == '{';
        if (!brace && XiniTypingContext.openerBefore(editor, first) < 0) {
            return -1;
        }
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, first - 1);
        if (tokens.atEnd() || tokens.getTokenType() != TokenType.WHITE_SPACE) {
            return -1;
        }
        for (int count = 0; count < XiniTypingContext.MAX_TOKENS && !tokens.atEnd(); count++, tokens.retreat()) {
            if (tokens.getTokenType() != TokenType.WHITE_SPACE
                    && !XiniElementTypes.COMMENTS.contains(tokens.getTokenType())) {
                return tokens.getStart();
            }
        }
        return -1;
    }

    /**
     * Returns the width of an indentation.
     *
     * @param indent blanks and tabs
     * @param tab width of a tab
     * @return the number of columns
     */
    private static int width(@NotNull final String indent, final int tab) {
        int width = 0;
        for (int index = 0; index < indent.length(); index++) {
            width += indent.charAt(index) == '\t' ? tab - width % tab : 1;
        }
        return width;
    }

    /**
     * Sees whether the closing bracket of an empty pair goes with the opening one.
     *
     * @param editor editor with XINI
     * @param offset offset of the last character of the opening bracket
     * @return 1 when it goes, 0 when another bracket needs it, -1 when the two characters are no pair
     */
    private static int closingBracket(@NotNull final Editor editor, final int offset) {
        final XiniKind opener = XiniTypingContext.kindAt(editor, offset);
        final XiniKind closer = XiniTypingContext.kindAt(editor, offset + 1);
        if (!CodeInsightSettings.getInstance().AUTOINSERT_PAIR_BRACKET || !XiniTypingContext.isOpener(opener)
                || !XiniTypingContext.isCloser(closer)
                || XiniTypingContext.shapeOf(opener) != XiniTypingContext.shapeOf(closer)) {
            return -1;
        }
        final int start = XiniTypingContext.tokensAt(editor, offset).getStart();
        return XiniBracketLayout.isPairOnLine(editor, start) ? 1 : 0;
    }

    /**
     * Sees whether the deleted quote is the third one of a text block that has nothing in it.
     *
     * @param editor editor with XINI
     * @param offset offset of the quote
     * @param quote the quote
     * @return the number of characters from the quote to the end of the closing quotes, or -1
     */
    private static int closingBlock(@NotNull final Editor editor, final int offset, final char quote) {
        if (!CodeInsightSettings.getInstance().AUTOINSERT_PAIR_QUOTE) {
            return -1;
        }
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, offset);
        final XiniKind kind = XiniTypingContext.kindAt(tokens);
        if (kind != XiniKind.TEXT_BLOCK && kind != XiniKind.RAW_TEXT_BLOCK
                || tokens.getStart() != offset - (BLOCK_QUOTES - 1)) {
            return -1;
        }
        final CharSequence text = editor.getDocument().getCharsSequence();
        final int closing = CharArrayUtil.shiftForward(text, offset + 1, " \t\n");
        final boolean empty = tokens.getEnd() == closing + BLOCK_QUOTES && text.charAt(closing) == quote
                && text.charAt(closing + 1) == quote && text.charAt(closing + 2) == quote;
        // Without the deleted quote the closing ones begin one character earlier.
        return empty ? closing + BLOCK_QUOTES - offset - 1 : -1;
    }
}
