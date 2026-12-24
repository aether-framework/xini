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

import com.intellij.lang.Language;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.openapi.project.Project;
import com.intellij.psi.TokenType;
import com.intellij.psi.codeStyle.joinLines.JoinedLinesSpacingCalculator;
import com.intellij.psi.codeStyle.lineIndent.LineIndentProvider;
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.intellij.lang.XiniPsiLanguage;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Says how far a new line is indented, and how many blanks stand between two lines that Backspace joins.
 *
 * <p>Brackets and the beginning of a text block change the indentation, and within brackets also the middle and the end
 * of a statement. Everywhere else the new line keeps that of the line above, because a deeper line below a plain value
 * would continue the value.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniLineIndentProvider implements LineIndentProvider, JoinedLinesSpacingCalculator {

    /**
     * Number of quotes at the beginning of a text block.
     */
    private static final int BLOCK_QUOTES = 3;

    /**
     * Creates the provider; the platform calls this.
     */
    public XiniLineIndentProvider() {
    }

    /**
     * Reports whether the provider knows a language.
     *
     * @param language language at the caret, or {@code null}
     * @return {@code true} for XINI
     */
    @Override
    public boolean isSuitableFor(@Nullable final Language language) {
        return language == XiniPsiLanguage.INSTANCE;
    }

    /**
     * Returns the indentation of a line.
     *
     * @param project project of the editor
     * @param editor editor with XINI
     * @param language language at the caret, or {@code null}
     * @param offset offset between the start of the line and its first text
     * @return the indentation, or {@link #DO_NOT_ADJUST} to leave the line as it is
     */
    @Override
    @NotNull
    public String getLineIndent(@NotNull final Project project, @NotNull final Editor editor,
                                @Nullable final Language language, final int offset) {
        if (offset <= 0 || offset > editor.getDocument().getTextLength()) {
            return DO_NOT_ADJUST;
        }
        final HighlighterIterator before = XiniTypingContext.tokensAt(editor, offset - 1);
        final XiniLineLayout.Place place = before.atEnd() ? null : placeOf(editor, offset, before);
        return place == null ? DO_NOT_ADJUST : place.indent(editor);
    }

    /**
     * Finds the line whose indentation a line follows.
     *
     * @param editor editor with XINI
     * @param offset offset between the start of the line and its first text
     * @param before tokens of the editor at the character before the offset; moved
     * @return the place, or {@code null} to leave the line as it is
     */
    @Nullable
    static XiniLineLayout.Place placeOf(@NotNull final Editor editor, final int offset,
                                        @NotNull final HighlighterIterator before) {
        final Document document = editor.getDocument();
        if (before.getTokenType() != TokenType.WHITE_SPACE) {
            // The line belongs to a text or a comment that began above.
            final int block = blockOpener(document, before, offset);
            return block < 0 ? null : new XiniLineLayout.Place(block, true);
        }
        final int first = CharArrayUtil.shiftForward(document.getCharsSequence(), offset, XiniTypingContext.BLANKS);
        if (XiniTypingContext.isCloser(XiniTypingContext.kindAt(editor, first))) {
            final int opener = XiniTypingContext.openerBefore(editor, first);
            return opener < 0 ? null : new XiniLineLayout.Place(opener, false);
        }
        return below(editor, before, first);
    }

    /**
     * Returns the number of blanks between the end of a line and the text of the next one when both become one line.
     *
     * @param project project of the editor
     * @param editor editor with XINI
     * @param language language at the caret, or {@code null}
     * @param offset offset of the first text of the second line, or of its end when it has none
     * @return 0 at the end of a line, inside round and square brackets, in an empty pair, and in front of a sign that
     *         follows its word directly, otherwise 1
     */
    @Override
    public int getJoinedLinesSpacing(@NotNull final Project project, @NotNull final Editor editor,
                                     @Nullable final Language language, final int offset) {
        final CharSequence text = editor.getDocument().getCharsSequence();
        final int last = CharArrayUtil.shiftBackward(text, offset - 1, " \t\n");
        if (last < 0 || offset >= text.length() || text.charAt(offset) == '\n') {
            return 0;
        }
        final XiniKind before = XiniTypingContext.kindAt(editor, last);
        final XiniKind behind = XiniTypingContext.kindAt(editor, offset);
        final boolean closes = XiniTypingContext.isCloser(behind);
        final boolean together = before == XiniKind.L_PAREN || before == XiniKind.L_BRACKET || before == XiniKind.DOT
                || behind == XiniKind.DOT || behind == XiniKind.COMMA || behind == XiniKind.SEMI
                || closes && (XiniTypingContext.isOpener(before)
                || XiniTypingContext.shapeOf(behind) != XiniKind.R_BRACE);
        return together ? 0 : 1;
    }

    /**
     * Finds the place below the last token that is neither blank nor a comment.
     *
     * @param editor editor with XINI
     * @param tokens tokens of the editor at the blank in front of the line; moved
     * @param first offset of the first text of the line, or of its end when it has none
     * @return the place, or {@code null}
     */
    @Nullable
    private static XiniLineLayout.Place below(@NotNull final Editor editor, @NotNull final HighlighterIterator tokens,
                                              final int first) {
        final Document document = editor.getDocument();
        for (int count = 0; count < XiniTypingContext.MAX_TOKENS && !tokens.atEnd(); count++, tokens.retreat()) {
            final int start = tokens.getStart();
            if (XiniElementTypes.COMMENTS.contains(tokens.getTokenType())) {
                if (XiniTypingContext.isFirstOnLine(document, start)) {
                    return null;
                }
            } else if (tokens.getTokenType() != TokenType.WHITE_SPACE) {
                final XiniKind kind = XiniTypingContext.kindAt(tokens);
                XiniLineLayout.Place place = below(editor, kind, start);
                if (place != null || XiniTypingContext.isOpener(kind)) {
                    return place;
                }
                place = behindTextBlock(editor, isText(kind) ? tokens.getEnd() - 1 : start);
                return place == null ? XiniLineLayout.of(editor, start, first) : place;
            }
        }
        return null;
    }

    /**
     * Finds the place below a line that begins with the closing quotes of a text block: that of the line where
     * the block begins, as the statement or the element goes on from there.
     *
     * @param editor editor with XINI
     * @param offset offset of a character of the line
     * @return the place, or {@code null} when the line begins otherwise
     */
    @Nullable
    private static XiniLineLayout.Place behindTextBlock(@NotNull final Editor editor, final int offset) {
        final Document document = editor.getDocument();
        final CharSequence text = document.getCharsSequence();
        final int first = CharArrayUtil.shiftForward(text,
                document.getLineStartOffset(document.getLineNumber(offset)), XiniTypingContext.BLANKS);
        if (!CharArrayUtil.regionMatches(text, first, "\"\"\"") && !CharArrayUtil.regionMatches(text, first, "'''")) {
            return null;
        }
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, first);
        final XiniKind kind = XiniTypingContext.kindAt(tokens);
        if (!isText(kind)) {
            return null;
        }
        if (kind != XiniKind.TEMPLATE_END) {
            // A block whose opening quotes are first on the line has not ended there.
            return tokens.getStart() < first ? new XiniLineLayout.Place(tokens.getStart(), false)
                    : null;
        }
        int ended = 0;
        for (int count = 0; count < XiniTypingContext.MAX_TOKENS && !tokens.atEnd(); count++, tokens.retreat()) {
            final XiniKind part = XiniTypingContext.kindAt(tokens);
            if (part == XiniKind.TEMPLATE_END) {
                ended++;
            } else if (part == XiniKind.TEMPLATE_START && --ended == 0) {
                return new XiniLineLayout.Place(tokens.getStart(), false);
            }
        }
        return null;
    }

    /**
     * Reports whether a token can end with the quotes of a text block.
     *
     * @param kind kind of the token, or {@code null}
     * @return {@code true} for a text block and the end of a string with scripts
     */
    private static boolean isText(@Nullable final XiniKind kind) {
        return kind == XiniKind.TEXT_BLOCK || kind == XiniKind.RAW_TEXT_BLOCK || kind == XiniKind.TEMPLATE_END;
    }

    /**
     * Finds the place below a token.
     *
     * @param editor editor with XINI
     * @param kind kind of the token, or {@code null} for one of another language
     * @param start offset of the token
     * @return the place, or {@code null}
     */
    @Nullable
    private static XiniLineLayout.Place below(@NotNull final Editor editor, @Nullable final XiniKind kind,
                                              final int start) {
        final Document document = editor.getDocument();
        if (XiniTypingContext.isOpener(kind)) {
            // A section header without its closing bracket is not open for the lines below.
            return XiniTypingContext.openerBefore(editor, start + 1) < 0 ? null
                    : new XiniLineLayout.Place(start, true);
        }
        if (XiniTypingContext.isCloser(kind)) {
            final int opener = XiniTypingContext.openerBefore(editor, start);
            if (opener >= 0 && document.getLineNumber(opener) < document.getLineNumber(start)) {
                return new XiniLineLayout.Place(opener, false);
            }
        }
        return null;
    }

    /**
     * Finds the quotes of a text block whose first line is the one at an offset.
     *
     * @param document text
     * @param tokens tokens of the editor at the character before the offset; moved
     * @param offset offset in the line
     * @return the offset of the quotes, or -1 when they do not end the line directly above
     */
    private static int blockOpener(@NotNull final Document document, @NotNull final HighlighterIterator tokens,
                                   final int offset) {
        if (XiniTypingContext.kindAt(tokens) == XiniKind.TEMPLATE_TEXT) {
            tokens.retreat();
        }
        final XiniKind kind = XiniTypingContext.kindAt(tokens);
        if (kind != XiniKind.TEXT_BLOCK && kind != XiniKind.RAW_TEXT_BLOCK && kind != XiniKind.TEMPLATE_START) {
            return -1;
        }
        final int start = tokens.getStart();
        final CharSequence text = document.getCharsSequence();
        final int lineEnd = CharArrayUtil.shiftForward(text, start + BLOCK_QUOTES, offset, XiniTypingContext.BLANKS);
        final boolean directlyAbove = lineEnd < offset
                && document.getLineNumber(lineEnd) + 1 == document.getLineNumber(offset)
                && document.getLineEndOffset(document.getLineNumber(lineEnd)) == lineEnd;
        return directlyAbove ? start : -1;
    }
}
