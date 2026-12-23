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

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;

/**
 * Finds out by the layout of the lines around a bracket which closing bracket belongs to it.
 *
 * <p>A file is rarely complete while it is written. One missing bracket shifts all pairs behind it, so counting the
 * brackets of the whole file gives a new bracket the closing one of another block. The indentation still tells what
 * belongs together: a closing bracket belongs to the line above it with the same indentation when all lines in between
 * are indented further.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniBracketLayout {

    /**
     * Prevents instances of a class with static members only.
     */
    private XiniBracketLayout() {
    }

    /**
     * Reports whether the closing bracket of an opening one is there already.
     *
     * @param editor editor with XINI
     * @param offset offset of a character of the opening bracket
     * @return {@code true} when one on its line or below its block belongs to it
     */
    static boolean hasOwnCloser(@NotNull final Editor editor, final int offset) {
        final Document document = editor.getDocument();
        final int opener = XiniTypingContext.tokensAt(editor, offset).getStart();
        final XiniKind shape = XiniTypingContext.shapeOf(XiniTypingContext.kindAt(editor, opener));
        if (shape == null) {
            return false;
        }
        final int spare = spareClosers(editor, opener, shape);
        if (spare > 0) {
            return openersBefore(editor, opener, shape, spare) < spare;
        }
        final int closer = closerBelow(editor, opener, shape);
        if (closer < 0) {
            return false;
        }
        final int outer = openerBefore(editor, opener, shape);
        if (outer < 0) {
            return true;
        }
        final int line = document.getLineNumber(opener);
        if (document.getLineNumber(outer) == line) {
            return false;
        }
        return indent(document, document.getLineNumber(outer)) != indent(document, line)
                || !isBlank(document, line + 1, document.getLineNumber(closer));
    }

    /**
     * Reports whether a closing bracket on the line of an opening one is left for it.
     *
     * @param editor editor with XINI
     * @param opener start of the opening bracket
     * @return {@code true} when the open brackets before it on the line do not need all closing ones behind it
     */
    static boolean isPairOnLine(@NotNull final Editor editor, final int opener) {
        final Document document = editor.getDocument();
        final XiniKind shape = XiniTypingContext.shapeOf(XiniTypingContext.kindAt(editor, opener));
        if (shape == null) {
            return false;
        }
        int spare = spareClosers(editor, opener, shape);
        for (int outer = openerBefore(editor, opener, shape); spare > 0 && outer >= 0
                && document.getLineNumber(outer) == document.getLineNumber(opener);
             outer = openerBefore(editor, outer, shape)) {
            spare--;
        }
        return spare > 0;
    }

    /**
     * Reports whether the closing bracket of a block is there, whatever the indentation of the block.
     *
     * @param editor editor with XINI
     * @param opener start of the opening bracket
     * @return {@code true} when {@link #hasOwnCloser} finds one, or when counting leads to one that begins a line with
     *         the same indentation
     */
    static boolean isClosedBlock(@NotNull final Editor editor, final int opener) {
        if (hasOwnCloser(editor, opener)) {
            return true;
        }
        final Document document = editor.getDocument();
        final XiniKind shape = XiniTypingContext.shapeOf(XiniTypingContext.kindAt(editor, opener));
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, opener);
        int open = 0;
        for (int count = 0; count < XiniTypingContext.MAX_TOKENS && !tokens.atEnd(); count++, tokens.advance()) {
            final XiniKind kind = XiniTypingContext.kindAt(tokens);
            if (XiniTypingContext.shapeOf(kind) == shape && (open += XiniTypingContext.isOpener(kind) ? 1 : -1) == 0) {
                return XiniTypingContext.isFirstOnLine(document, tokens.getStart())
                        && indent(document, document.getLineNumber(tokens.getStart()))
                        == indent(document, document.getLineNumber(opener));
            }
        }
        return false;
    }

    /**
     * Reports whether a closing bracket belongs to the innermost opening one before it.
     *
     * @param editor editor with XINI
     * @param closer offset of the closing bracket
     * @return {@code true} when both stand on one line or the closing one stands below the line of the opening one
     */
    static boolean isOwnCloser(@NotNull final Editor editor, final int closer) {
        final XiniKind kind = XiniTypingContext.kindAt(editor, closer);
        final XiniKind shape = XiniTypingContext.shapeOf(kind);
        final int opener = shape == null || !XiniTypingContext.isCloser(kind) ? -1
                : openerBefore(editor, closer, shape);
        return opener >= 0 && (editor.getDocument().getLineNumber(opener) == editor.getDocument().getLineNumber(closer)
                || closerBelow(editor, opener, shape) == closer);
    }

    /**
     * Counts the closing brackets behind a bracket on its line that close nothing on the rest of the line.
     *
     * @param editor editor with XINI
     * @param opener start of the opening bracket
     * @param shape shape of the brackets
     * @return the number of brackets
     */
    private static int spareClosers(@NotNull final Editor editor, final int opener, @NotNull final XiniKind shape) {
        final Document document = editor.getDocument();
        final int end = document.getLineEndOffset(document.getLineNumber(opener));
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, opener);
        int open = 0;
        int spare = 0;
        for (tokens.advance(); !tokens.atEnd() && tokens.getStart() < end; tokens.advance()) {
            final XiniKind kind = XiniTypingContext.kindAt(tokens);
            if (XiniTypingContext.shapeOf(kind) != shape) {
                continue;
            }
            if (XiniTypingContext.isOpener(kind)) {
                open++;
            } else if (open > 0) {
                open--;
            } else {
                spare++;
            }
        }
        return spare;
    }

    /**
     * Counts the open brackets around an offset that need a closing one from the line of that offset.
     *
     * @param editor editor with XINI
     * @param offset offset up to which the text counts
     * @param shape shape of the brackets
     * @param limit number at which counting ends
     * @return the number of brackets on the same line or without a closing one below their block, at most the limit
     */
    private static int openersBefore(@NotNull final Editor editor, final int offset, @NotNull final XiniKind shape,
                                     final int limit) {
        final Document document = editor.getDocument();
        int found = 0;
        for (int outer = openerBefore(editor, offset, shape); outer >= 0 && found < limit;
             outer = openerBefore(editor, outer, shape)) {
            if (document.getLineNumber(outer) == document.getLineNumber(offset)
                    || closerBelow(editor, outer, shape) < 0) {
                found++;
            }
        }
        return found;
    }

    /**
     * Finds the innermost bracket of one shape that is open at an offset.
     *
     * @param editor editor with XINI
     * @param offset offset up to which the text counts
     * @param shape shape of the bracket
     * @return the start of the bracket, or -1 when there is none among the last {@link XiniTypingContext#MAX_TOKENS}
     */
    private static int openerBefore(@NotNull final Editor editor, final int offset, @NotNull final XiniKind shape) {
        if (offset <= 0) {
            return -1;
        }
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, offset - 1);
        int closed = 0;
        for (int count = 0; count < XiniTypingContext.MAX_TOKENS && !tokens.atEnd(); count++, tokens.retreat()) {
            final XiniKind kind = XiniTypingContext.kindAt(tokens);
            if (XiniTypingContext.shapeOf(kind) != shape) {
                continue;
            }
            if (XiniTypingContext.isCloser(kind)) {
                closed++;
            } else if (closed-- == 0) {
                return tokens.getStart();
            }
        }
        return -1;
    }

    /**
     * Finds the closing bracket below the block of an opening one.
     *
     * <p>Empty lines, comments and the inner lines of a text block may have any indentation.
     *
     * @param editor editor with XINI
     * @param opener start of the opening bracket
     * @param shape shape of the brackets
     * @return the bracket that begins the first line that is not indented further, or -1 when that line begins with
     *         something else
     */
    private static int closerBelow(@NotNull final Editor editor, final int opener, @NotNull final XiniKind shape) {
        final Document document = editor.getDocument();
        final int first = document.getLineNumber(opener);
        final int indent = indent(document, first);
        for (int line = first + 1; line < document.getLineCount(); line++) {
            final int start = document.getLineStartOffset(line) + indent(document, line);
            if (start == document.getLineEndOffset(line) || indent(document, line) > indent) {
                continue;
            }
            final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, start);
            if (tokens.getStart() < start && !XiniElementTypes.WHITE_SPACE.contains(tokens.getTokenType())
                    || XiniElementTypes.COMMENTS.contains(tokens.getTokenType())) {
                continue;
            }
            final XiniKind kind = XiniTypingContext.kindAt(tokens);
            return indent(document, line) == indent && XiniTypingContext.isCloser(kind)
                    && XiniTypingContext.shapeOf(kind) == shape ? start : -1;
        }
        return -1;
    }

    /**
     * Reports whether some lines hold nothing but blanks.
     *
     * @param document text
     * @param from first line
     * @param to line behind the last one
     * @return {@code true} when there is no other character
     */
    private static boolean isBlank(@NotNull final Document document, final int from, final int to) {
        final int start = document.getLineStartOffset(from);
        final int end = document.getLineStartOffset(to);
        return CharArrayUtil.shiftForward(document.getCharsSequence(), start, end, " \t\n") == end;
    }

    /**
     * Returns the indentation of a line.
     *
     * @param document text
     * @param line number of the line
     * @return the number of blanks in front of its first other character
     */
    private static int indent(@NotNull final Document document, final int line) {
        return XiniTypingContext.indentOfLine(document, document.getLineStartOffset(line)).length();
    }
}
