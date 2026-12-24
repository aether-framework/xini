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

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.Set;

/**
 * Finds out by the layout of the lines around a bracket which closing bracket belongs to it.
 *
 * <p>A file is rarely complete while it is written. One missing bracket shifts all pairs behind it, so counting the
 * brackets of the whole file gives a new bracket the closing one of another block. The indentation still tells what
 * belongs together: a closing bracket belongs to the line above it with the same indentation when all lines in between
 * are indented further. The line of a bracket is the one where its statement begins, which may stand above it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniBracketLayout {

    /**
     * Operators that continue the line above when they begin a line; {@code -} can begin a value as well.
     */
    @NotNull
    static final Set<XiniKind> CONTINUING = EnumSet.of(XiniKind.AMP_AMP, XiniKind.PIPE_PIPE, XiniKind.PIPE,
            XiniKind.PLUS, XiniKind.STAR, XiniKind.SLASH, XiniKind.PERCENT, XiniKind.DOT, XiniKind.ARROW,
            XiniKind.EQ_EQ, XiniKind.BANG_EQ, XiniKind.QUESTION_QUESTION);

    /**
     * Prevents instances of a class with static members only.
     */
    private XiniBracketLayout() {
    }

    /**
     * Reports whether the closing bracket of an opening one is there already.
     *
     * <p>Typing the bracket and pressing Enter behind it both ask this, so that they agree about the same text. In a
     * text with all its brackets the lines of the block may have any indentation, unless the layout gives the closing
     * bracket to another block: then two others are missing that hide each other from counting.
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
            if (openersBefore(editor, opener, shape, spare) < spare) {
                return true;
            }
            // In a text with all its brackets an outer block may end on a line that is not indented.
            final int counted = closerInCompleteText(editor, opener);
            return counted >= 0 && document.getLineNumber(counted) == document.getLineNumber(opener);
        }
        final int closer = closerBelow(editor, opener, shape);
        final int counted = closerInCompleteText(editor, opener);
        if (counted >= 0 && (counted == closer
                || indentAt(document, counted) > indentAt(document, statement(editor, opener))
                || !isOfAnother(editor, opener, counted))) {
            return true;
        }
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
        return indentAt(document, statement(editor, outer)) != indentAt(document, statement(editor, opener))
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
     * Finds the beginning of the statement that opens a block.
     *
     * <p>The line of the bracket can continue others: below the first of several parameters, or with an operator like
     * {@code &&}.
     *
     * @param editor editor with XINI
     * @param opener start of the opening bracket
     * @return an offset in the first line of the statement
     */
    static int statement(@NotNull final Editor editor, final int opener) {
        final Document document = editor.getDocument();
        if (XiniTypingContext.isFirstOnLine(document, opener)) {
            return opener;
        }
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, opener);
        tokens.retreat();
        return beginning(editor, tokens, opener);
    }

    /**
     * Finds the beginning of the statement that ends with a token.
     *
     * @param editor editor with XINI
     * @param last start of the token
     * @return an offset in the first line of the statement
     */
    static int statementOf(@NotNull final Editor editor, final int last) {
        final int start = beginning(editor, XiniTypingContext.tokensAt(editor, last), last);
        final XiniOpenBrackets known = XiniOpenBrackets.of(editor);
        if (known != null) {
            known.lines().put(last, start);
        }
        return start;
    }

    /**
     * Goes back to the beginning of a statement.
     *
     * @param editor editor with XINI
     * @param tokens tokens of the editor at the last one that may belong to the statement; moved
     * @param end offset in the last line of the statement
     * @return an offset in the first line of the statement
     */
    private static int beginning(@NotNull final Editor editor, @NotNull final HighlighterIterator tokens,
                                 final int end) {
        final Document document = editor.getDocument();
        final XiniOpenBrackets known = XiniOpenBrackets.of(editor);
        int place = end;
        int closed = 0;
        boolean continued = false;
        for (int count = 0; count < XiniTypingContext.MAX_TOKENS && !tokens.atEnd(); count++, tokens.retreat()) {
            final XiniKind kind = XiniTypingContext.kindAt(tokens);
            if (XiniElementTypes.WHITE_SPACE.contains(tokens.getTokenType())
                    || XiniElementTypes.COMMENTS.contains(tokens.getTokenType())) {
                continue;
            }
            if (continued && closed == 0 && known != null && !XiniTypingContext.isOpener(kind)) {
                // The statement goes on above, and the answer for the line there is the answer for this one.
                final Integer start = known.lines().get(tokens.getStart());
                if (start != null) {
                    return start;
                }
            }
            if (XiniTypingContext.isCloser(kind)) {
                closed++;
            } else if (XiniTypingContext.isOpener(kind) && closed-- == 0) {
                return place;
            }
            if (closed > 0) {
                continue;
            }
            if (continued || XiniTypingContext.isOpener(kind)) {
                place = tokens.getStart();
                continued = false;
            }
            if (document.getLineNumber(tokens.getStart()) == document.getLineNumber(place)
                    && XiniTypingContext.isFirstOnLine(document, tokens.getStart())) {
                if (kind == null || !CONTINUING.contains(kind)) {
                    return place;
                }
                continued = true;
            }
        }
        return place;
    }

    /**
     * Finds the closing bracket of an opening one by counting, if the text has all its brackets.
     *
     * @param editor editor with XINI
     * @param opener start of the opening bracket
     * @return the start of the closing bracket, or -1 when any bracket of the text has no pair
     */
    private static int closerInCompleteText(@NotNull final Editor editor, final int opener) {
        final Deque<XiniKind> open = new ArrayDeque<>();
        int depth = -1;
        int closer = -1;
        for (final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, 0); !tokens.atEnd();
             tokens.advance()) {
            final XiniKind kind = XiniTypingContext.kindAt(tokens);
            if (XiniTypingContext.isOpener(kind)) {
                if (tokens.getStart() == opener) {
                    depth = open.size();
                }
                open.push(XiniTypingContext.shapeOf(kind));
            } else if (XiniTypingContext.isCloser(kind)) {
                if (open.isEmpty() || open.pop() != XiniTypingContext.shapeOf(kind)) {
                    return -1;
                }
                if (open.size() == depth && closer < 0) {
                    closer = tokens.getStart();
                }
            }
        }
        return open.isEmpty() ? closer : -1;
    }

    /**
     * Reports whether the layout gives a closing bracket to another block than counting does.
     *
     * @param editor editor with XINI
     * @param opener start of the opening bracket
     * @param closer start of the closing bracket that counting finds for it
     * @return {@code true} when the lines above the closing bracket belong to a block that begins above the opening
     *         one, or to one below it without an opening bracket
     */
    private static boolean isOfAnother(@NotNull final Editor editor, final int opener, final int closer) {
        final Document document = editor.getDocument();
        if (!XiniTypingContext.isFirstOnLine(document, closer)) {
            return false;
        }
        final int own = document.getLineNumber(opener);
        final int indent = indentAt(document, closer);
        int body = -1;
        for (int line = document.getLineNumber(closer) - 1; line >= 0; line--) {
            final int start = codeOn(editor, line);
            if (start < 0) {
                continue;
            }
            if (indent(document, line) > indent) {
                body = start;
                continue;
            }
            if (line <= own) {
                return line < own && indent(document, line) == indent && leavesOpen(editor, line);
            }
            final XiniKind first = body < 0 ? null : XiniTypingContext.kindAt(editor, body);
            return body >= 0 && (first == null || !CONTINUING.contains(first)) && !leavesOpen(editor, line);
        }
        return false;
    }

    /**
     * Reports whether a line opens a bracket that it does not close.
     *
     * @param editor editor with XINI
     * @param line number of the line
     * @return {@code true} when it has more opening brackets than closing ones behind them
     */
    private static boolean leavesOpen(@NotNull final Editor editor, final int line) {
        final int end = editor.getDocument().getLineEndOffset(line);
        int open = 0;
        for (final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor,
                editor.getDocument().getLineStartOffset(line)); !tokens.atEnd() && tokens.getStart() < end;
             tokens.advance()) {
            final XiniKind kind = XiniTypingContext.kindAt(tokens);
            if (XiniTypingContext.isOpener(kind)) {
                open++;
            } else if (XiniTypingContext.isCloser(kind) && open > 0) {
                open--;
            }
        }
        return open > 0;
    }

    /**
     * Finds the first text of a line that says something about the layout.
     *
     * @param editor editor with XINI
     * @param line number of the line
     * @return its offset, or -1 for an empty line, a comment, a directive and an inner line of a text block
     */
    private static int codeOn(@NotNull final Editor editor, final int line) {
        final Document document = editor.getDocument();
        final int start = document.getLineStartOffset(line) + indent(document, line);
        if (start == document.getLineEndOffset(line)) {
            return -1;
        }
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, start);
        return tokens.getStart() < start && !XiniElementTypes.WHITE_SPACE.contains(tokens.getTokenType())
                || XiniElementTypes.COMMENTS.contains(tokens.getTokenType())
                || document.getImmutableCharSequence().charAt(tokens.getStart()) == '#' ? -1 : start;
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
     * <p>Empty lines, comments, directives and the inner lines of a text block may have any indentation.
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
        final int indent = indentAt(document, statement(editor, opener));
        for (int line = first + 1; line < document.getLineCount(); line++) {
            final int start = indent(document, line) > indent ? -1 : codeOn(editor, line);
            if (start < 0) {
                continue;
            }
            final XiniKind kind = XiniTypingContext.kindAt(editor, start);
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
     * Returns the indentation of the line with an offset.
     *
     * @param document text
     * @param offset offset in the line
     * @return the number of blanks in front of its first other character
     */
    private static int indentAt(@NotNull final Document document, final int offset) {
        return indent(document, document.getLineNumber(offset));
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
