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
import org.jetbrains.annotations.Nullable;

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
     * Sees how far Backspace goes back in the blanks in front of a line.
     *
     * <p>The platform does it alone where it knows the indentation and the line may join the one above. A line below a
     * line comment, or in a text, would become a part of it. There one stroke goes back to the indentation, and each
     * further one removes a single character.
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
                || !XiniTypingContext.isFirstOnLine(document, offset)) {
            return;
        }
        final String known = CodeStyle.getLineIndent(editor, XiniPsiLanguage.INSTANCE, start, false);
        // The platform's answer for "unknown" is an empty text too, so that only its identity tells it from no blanks.
        final boolean unknown = known == null || known == LineIndentProvider.DO_NOT_ADJUST;
        final boolean apart = staysApart(editor, line);
        if (!unknown && !apart) {
            return;
        }
        final int first = CharArrayUtil.shiftForward(document.getCharsSequence(), offset, XiniTypingContext.BLANKS);
        final int above = unknown ? lastAbove(editor, first) : -1;
        final boolean begins = unknown && above < 0 && beginsAnew(editor, line, first);
        if (unknown && above < 0 && !begins) {
            return;
        }
        final String indent = !unknown ? known : begins ? ""
                : XiniTypingContext.isOpener(XiniTypingContext.kindAt(editor, above))
                ? XiniTypingContext.deeper(editor, above)
                : XiniTypingContext.indentOfLine(document, XiniBracketLayout.statementOf(editor, above));
        if (!joins && editor.offsetToLogicalPosition(first).column
                > width(indent, CodeStyle.getIndentOptions(file).TAB_SIZE)) {
            this.from = start;
            this.blanks = indent;
            return;
        }
        if (apart || begins) {
            // The platform has nothing left to do, so that only the character itself goes.
            this.rest = 0;
            return;
        }
        final int aboveStart = document.getLineStartOffset(line - 1);
        this.from = CharArrayUtil.shiftBackward(document.getCharsSequence(), aboveStart,
                document.getLineEndOffset(line - 1) - 1, XiniTypingContext.BLANKS) + 1;
        this.blanks = this.from == aboveStart ? indent
                : " ".repeat(CodeStyle.getJoinedLinesSpacing(editor, XiniPsiLanguage.INSTANCE, first, false));
    }

    /**
     * Reports whether a line would become a part of the comment, the text or the mistake above when both lines were
     * joined.
     *
     * @param editor editor with XINI
     * @param line number of the line, which is not the first one
     * @return {@code true} below a line that ends with a line comment or with a mistake such as {@code #} in a
     *         script, which reaches to the end of its line, and for a line that begins in a text block or in
     *         a comment
     */
    private static boolean staysApart(@NotNull final Editor editor, final int line) {
        final Document document = editor.getDocument();
        final int end = document.getLineEndOffset(line - 1);
        if (XiniTypingContext.tokensAt(editor, end).getTokenType() != TokenType.WHITE_SPACE) {
            return true;
        }
        final int start = document.getLineStartOffset(line - 1);
        final int last = CharArrayUtil.shiftBackward(document.getCharsSequence(), start, end - 1,
                XiniTypingContext.BLANKS);
        if (last < start) {
            return false;
        }
        final HighlighterIterator above = XiniTypingContext.tokensAt(editor, last);
        final XiniKind kind = XiniTypingContext.kindAt(above);
        return isLineComment(kind) || kind == XiniKind.ERROR_TOKEN && above.getEnd() == end;
    }

    /**
     * Reports whether a token is a comment that ends with its line.
     *
     * @param kind kind of the token, or {@code null}
     * @return {@code true} for every comment without an end of its own
     */
    private static boolean isLineComment(@Nullable final XiniKind kind) {
        return kind == XiniKind.HASH_COMMENT || kind == XiniKind.SEMI_COMMENT || kind == XiniKind.LINE_COMMENT
                || kind == XiniKind.DOC_COMMENT;
    }

    /**
     * Reports whether nothing above a line can go on in it: outside of all brackets a section header and a blank line
     * end everything, and comments below them change nothing about that.
     *
     * @param editor editor with XINI
     * @param line number of the line
     * @param first offset of the first text of the line, or of its end
     * @return {@code true} when the line begins something new
     */
    private static boolean beginsAnew(@NotNull final Editor editor, final int line, final int first) {
        if (XiniTypingContext.openerBefore(editor, first) >= 0) {
            return false;
        }
        final Document document = editor.getDocument();
        final CharSequence text = document.getCharsSequence();
        for (int above = line - 1; above >= Math.max(0, line - XiniTypingContext.MAX_TOKENS); above--) {
            final int end = document.getLineEndOffset(above);
            if (XiniTypingContext.tokensAt(editor, end).getTokenType() != TokenType.WHITE_SPACE) {
                return false;
            }
            final int begin = CharArrayUtil.shiftForward(text, document.getLineStartOffset(above),
                    XiniTypingContext.BLANKS);
            if (begin == end) {
                return true;
            }
            final XiniKind kind = XiniTypingContext.kindAt(editor, begin);
            if (!isLineComment(kind)) {
                return kind == XiniKind.L_BRACKET && isHeader(editor, begin);
            }
        }
        return false;
    }

    /**
     * Reports whether a bracket that is first on its line opens a section header.
     *
     * @param editor editor with XINI
     * @param bracket offset of the bracket
     * @return {@code true} at the start of the line, where no list can stand, and in front of the name of a section
     */
    private static boolean isHeader(@NotNull final Editor editor, final int bracket) {
        final Document document = editor.getDocument();
        return bracket == document.getLineStartOffset(document.getLineNumber(bracket))
                || XiniTypingContext.kindAt(editor, CharArrayUtil.shiftForward(document.getCharsSequence(), bracket + 1,
                XiniTypingContext.BLANKS)) == XiniKind.SECTION_TEXT;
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
