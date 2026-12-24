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
import com.intellij.codeInsight.editorActions.BackspaceHandlerDelegate;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.psi.PsiFile;
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.xini.intellij.lang.XiniPsiFile;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;

/**
 * Takes back with Backspace what was closed together with the deleted character.
 *
 * <p>The platform looks for the closing bracket after the opening one is gone. A lone closing bracket is text in XINI,
 * so it would stay. Which characters belong together is therefore seen before the deletion. A closing bracket that
 * another open bracket of its shape needs stays, as in Java. The closing quotes of an empty text block go with the
 * third quote that opened it.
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
        if (!(file instanceof XiniPsiFile) || offset < 0 || offset + 1 >= editor.getDocument().getTextLength()) {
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
        this.rest = -1;
        if (length < 0) {
            return false;
        }
        final int offset = editor.getCaretModel().getOffset();
        editor.getDocument().deleteString(offset, offset + length);
        return true;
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
        final int outer = XiniTypingContext.outermostOpener(editor, start, XiniTypingContext.shapeOf(opener));
        return outer >= 0 && !XiniTypingContext.isClosed(editor, outer) ? 0 : 1;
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
