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

import com.intellij.codeInsight.editorActions.MultiCharQuoteHandler;
import com.intellij.codeInsight.editorActions.SimpleTokenSetQuoteHandler;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Closes quotes and text blocks.
 *
 * <p>The closing quotes of a text block stand on a line of their own, as the language requires. A text block without
 * them reaches to the quotes of the next one below. That is why a block counts as closed only when its last quotes are
 * the first text of their line or stand on the line of the first ones.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniQuoteHandler extends SimpleTokenSetQuoteHandler implements MultiCharQuoteHandler {

    /**
     * Number of quotes at each end of a text block.
     */
    private static final int BLOCK_QUOTES = 3;

    /**
     * Creates the handler; the platform calls this.
     */
    public XiniQuoteHandler() {
        super(XiniElementTypes.of(XiniKind.KINDS.kind(XiniKind.STRING)),
                XiniElementTypes.of(XiniKind.KINDS.kind(XiniKind.RAW_STRING)));
    }

    /**
     * Reports whether a typed quote steps over the one that is there.
     *
     * @param tokens tokens of the editor at the quote that is there
     * @param offset offset of that quote
     * @return {@code true} for the last quote of a string and each of the last three of a text block
     */
    @Override
    public boolean isClosingQuote(@NotNull final HighlighterIterator tokens, final int offset) {
        final XiniKind kind = XiniTypingContext.kindAt(tokens);
        if (kind == XiniKind.TEMPLATE_END) {
            return true;
        }
        if (isBlock(kind)) {
            return tokens.getEnd() - tokens.getStart() >= 2 * BLOCK_QUOTES && offset >= tokens.getEnd() - BLOCK_QUOTES;
        }
        return super.isClosingQuote(tokens, offset);
    }

    /**
     * Reports whether a backslash means something at a token.
     *
     * @param tokens tokens of the editor
     * @return {@code true} in every string but the raw ones, which know no escapes
     */
    @Override
    public boolean isInsideLiteral(@NotNull final HighlighterIterator tokens) {
        final XiniKind kind = XiniTypingContext.kindAt(tokens);
        return kind == XiniKind.STRING || kind == XiniKind.TEXT_BLOCK || kind == XiniKind.TEMPLATE_START
                || kind == XiniKind.TEMPLATE_TEXT || kind == XiniKind.TEMPLATE_END;
    }

    /**
     * Reports whether the string at a typed quote has no end yet.
     *
     * @param editor editor with XINI
     * @param tokens tokens of the editor at the typed quote; moved
     * @param offset offset of the typed quote
     * @return {@code true} when a closing quote is missing, never directly behind a letter or a digit
     */
    @Override
    public boolean hasNonClosedLiteral(@NotNull final Editor editor, @NotNull final HighlighterIterator tokens,
                                       final int offset) {
        final XiniKind kind = XiniTypingContext.kindAt(tokens);
        if (isBlock(kind) || kind == XiniKind.TEMPLATE_START) {
            return !isClosedBlock(editor.getDocument(), tokens);
        }
        final CharSequence text = editor.getDocument().getCharsSequence();
        return (offset == 0 || !Character.isUnicodeIdentifierPart(text.charAt(offset - 1)))
                && (hasTakenTheEnd(editor, tokens) || super.hasNonClosedLiteral(editor, tokens, offset));
    }

    /**
     * Reports whether a string that was typed into the script of a string reaches into that string: it has the closing
     * bracket of the script, and it ends with the quote that ended the string around.
     *
     * @param editor editor with XINI
     * @param tokens tokens of the editor at the typed quote
     * @return {@code true} when the string holds a closing curly bracket and stands in a script of a string
     */
    private static boolean hasTakenTheEnd(@NotNull final Editor editor, @NotNull final HighlighterIterator tokens) {
        final CharSequence text = editor.getDocument().getCharsSequence();
        if (CharArrayUtil.indexOf(text, "}", tokens.getStart(), tokens.getEnd()) < 0) {
            return false;
        }
        for (int opener = XiniTypingContext.openerBefore(editor, tokens.getStart()); opener >= 0;
             opener = XiniTypingContext.openerBefore(editor, opener)) {
            if (XiniTypingContext.kindAt(editor, opener) == XiniKind.INTERPOLATION_OPEN) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a string on the line of the typed quote has no end.
     *
     * @param tokens tokens of the editor at a string
     * @param text text of the editor
     * @return {@code true} when the string is a single quote or ends with another character than it begins with
     */
    @Override
    protected boolean isNonClosedLiteral(@NotNull final HighlighterIterator tokens, @NotNull final CharSequence text) {
        return tokens.getEnd() - tokens.getStart() < 2
                || text.charAt(tokens.getStart()) != text.charAt(tokens.getEnd() - 1);
    }

    /**
     * Returns the closing quotes of a text block that has just been opened.
     *
     * @param tokens tokens of the editor at the caret; moved
     * @param offset offset of the caret behind the typed quote
     * @return three quotes when the caret stands directly behind the first three, otherwise {@code null}
     */
    @Override
    @Nullable
    public CharSequence getClosingQuote(@NotNull final HighlighterIterator tokens, final int offset) {
        if (!tokens.atEnd() && tokens.getStart() == offset) {
            tokens.retreat();
        }
        final XiniKind kind = XiniTypingContext.kindAt(tokens);
        if (!isBlock(kind) && kind != XiniKind.TEMPLATE_START || tokens.getStart() != offset - BLOCK_QUOTES) {
            return null;
        }
        return kind == XiniKind.RAW_TEXT_BLOCK ? "'''" : "\"\"\"";
    }

    /**
     * Writes the closing quotes of a text block on a line of their own.
     *
     * @param editor editor with XINI
     * @param offset offset of the caret, which stays there
     * @param quotes the closing quotes
     */
    @Override
    public void insertClosingQuote(@NotNull final Editor editor, final int offset, @NotNull final CharSequence quotes) {
        editor.getDocument().insertString(offset, "\n" + XiniTypingContext.deeper(editor, offset) + quotes);
    }

    /**
     * Reports whether a kind is a text block without a script in it.
     *
     * @param kind kind of a token, or {@code null}
     * @return {@code true} for both kinds of text blocks
     */
    private static boolean isBlock(@Nullable final XiniKind kind) {
        return kind == XiniKind.TEXT_BLOCK || kind == XiniKind.RAW_TEXT_BLOCK;
    }

    /**
     * Reports whether a text block has closing quotes of its own.
     *
     * @param document text
     * @param tokens tokens of the editor at the beginning of the block; moved
     * @return {@code true} when its last quotes are the first text of their line or stand on the line of the first ones
     */
    private static boolean isClosedBlock(@NotNull final Document document, @NotNull final HighlighterIterator tokens) {
        final int start = tokens.getStart();
        if (XiniTypingContext.kindAt(tokens) == XiniKind.TEMPLATE_START && !moveToEnd(tokens)) {
            return false;
        }
        final int quotes = tokens.getEnd() - BLOCK_QUOTES;
        final CharSequence text = document.getCharsSequence();
        if (quotes < start + BLOCK_QUOTES || text.charAt(quotes) != text.charAt(start)
                || text.charAt(quotes + 1) != text.charAt(start) || text.charAt(quotes + 2) != text.charAt(start)) {
            return false;
        }
        return XiniTypingContext.isFirstOnLine(document, quotes)
                || document.getLineNumber(quotes) == document.getLineNumber(start);
    }

    /**
     * Moves from the beginning of a string with scripts in it to its end.
     *
     * @param tokens tokens of the editor at the beginning of the string; moved
     * @return {@code true} when the end was found among the next {@link XiniTypingContext#MAX_TOKENS} tokens
     */
    private static boolean moveToEnd(@NotNull final HighlighterIterator tokens) {
        int open = 0;
        for (int count = 0; count < XiniTypingContext.MAX_TOKENS && !tokens.atEnd(); count++, tokens.advance()) {
            final XiniKind kind = XiniTypingContext.kindAt(tokens);
            if (kind == XiniKind.TEMPLATE_START) {
                open++;
            } else if (kind == XiniKind.TEMPLATE_END && --open == 0) {
                return true;
            }
        }
        return false;
    }
}
