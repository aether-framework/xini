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

import com.intellij.codeInsight.editorActions.smartEnter.SmartEnterProcessor;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiFile;
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.intellij.lang.XiniPsiFile;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.Set;

/**
 * Completes the statement at the caret: with its closing brackets, with a block, or with the sign that ends it.
 *
 * <p>Everything comes from the tokens, so it works in a script that does not parse, which is the usual state of
 * a statement that needs this.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniSmartEnter extends SmartEnterProcessor {

    /**
     * Words behind which a statement needs a block.
     */
    @NotNull
    private static final Set<XiniKind> BLOCKS = EnumSet.of(XiniKind.FN, XiniKind.IF, XiniKind.ELSE, XiniKind.WHILE,
            XiniKind.FOR, XiniKind.LOOP, XiniKind.MATCH, XiniKind.ENUM, XiniKind.STRUCT, XiniKind.IMPL);

    /**
     * Words that begin a statement which always ends with a semicolon.
     */
    @NotNull
    private static final Set<XiniKind> ENDED = EnumSet.of(XiniKind.LET, XiniKind.CONST, XiniKind.TYPE, XiniKind.USE,
            XiniKind.EXTERN, XiniKind.RETURN, XiniKind.BREAK, XiniKind.CONTINUE);

    /**
     * Words whose blocks hold parts that end with a comma.
     */
    @NotNull
    private static final Set<XiniKind> LISTS = EnumSet.of(XiniKind.MATCH, XiniKind.ENUM, XiniKind.STRUCT);

    /**
     * Creates the processor; the platform calls this.
     */
    public XiniSmartEnter() {
    }

    /**
     * Completes the statement on the line of the caret.
     *
     * @param project project of the editor
     * @param editor the editor
     * @param file file in the editor
     * @return {@code true} when the caret stands in a new block, otherwise {@code false}, and the platform goes on
     *         with a new line
     */
    @Override
    public boolean process(@NotNull final Project project, @NotNull final Editor editor, @NotNull final PsiFile file) {
        final Document document = editor.getDocument();
        final int line = document.getLineNumber(editor.getCaretModel().getOffset());
        final int last = lastCode(editor, line);
        if (!(file instanceof XiniPsiFile) || last < 0 || !XiniWordEnd.isInScript(editor, last)) {
            return false;
        }
        final XiniKind end = XiniTypingContext.kindAt(editor, last);
        final int begin = beginning(editor, last);
        final String closers = missingClosers(editor, begin, last);
        final Statement statement = Statement.of(editor, begin, last);
        if (end == XiniKind.SEMI || end == XiniKind.COMMA || closers.isEmpty() && (!isComplete(end)
                || XiniTypingContext.shapeOf(end) == XiniKind.R_BRACE && !statement.isEnded())) {
            return false;
        }
        final int offset = XiniTypingContext.tokensAt(editor, last).getEnd();
        if (statement.needsBlock()) {
            if (XiniTypingContext.kindAt(editor, nextCode(editor, offset)) == XiniKind.L_BRACE) {
                document.insertString(offset, closers);
                return false;
            }
            final String indent = XiniTypingContext.indentOfLine(document, begin);
            final String head = closers + (statement.isFunctionWithoutBrackets() ? "()" : "") + " {\n" + indent
                    + XiniTypingContext.oneLevel(editor);
            document.insertString(offset, head + "\n" + indent + "}");
            editor.getCaretModel().moveToOffset(offset + head.length());
            return true;
        }
        document.insertString(offset, closers + ending(editor, statement, begin, offset));
        return false;
    }

    /**
     * Chooses the sign that ends a statement without a block.
     *
     * @param editor editor with XINI
     * @param statement the statement
     * @param begin offset in its first line
     * @param offset offset behind its last token
     * @return a semicolon, a comma or nothing: the last expression of a block is its value and ends without a sign
     */
    @NotNull
    private static String ending(@NotNull final Editor editor, @NotNull final Statement statement, final int begin,
                                 final int offset) {
        if (statement.isEnded()) {
            return ";";
        }
        final int opener = XiniTypingContext.openerBefore(editor, begin);
        final XiniKind shape = XiniTypingContext.shapeOf(XiniTypingContext.kindAt(editor, opener));
        if (shape != XiniKind.R_BRACE) {
            return "";
        }
        final HighlighterIterator head = XiniTypingContext.tokensAt(editor, opener);
        for (head.retreat(); !head.atEnd() && isBlank(head); head.retreat()) {
            // Goes on to the last token in front of the block.
        }
        if (!head.atEnd() && LISTS.stream().anyMatch(
                Statement.of(editor, beginning(editor, head.getStart()), head.getStart())::has)) {
            return ",";
        }
        final int next = nextCode(editor, offset);
        return next < 0 || XiniTypingContext.isCloser(XiniTypingContext.kindAt(editor, next)) ? "" : ";";
    }

    /**
     * Finds the first token of the statement that ends with a token.
     *
     * <p>A bracket that the statement leaves open belongs to it, unlike the block around the statement.
     *
     * @param editor editor with XINI
     * @param last start of the last token
     * @return the start of the first one
     */
    private static int beginning(@NotNull final Editor editor, final int last) {
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, last);
        int begin = last;
        int closed = 0;
        for (int count = 0; count < XiniTypingContext.MAX_TOKENS && !tokens.atEnd(); count++, tokens.retreat()) {
            final XiniKind kind = XiniTypingContext.kindAt(tokens);
            if (isBlank(tokens)) {
                continue;
            }
            if (XiniTypingContext.isCloser(kind)) {
                closed++;
            } else if (XiniTypingContext.isOpener(kind)) {
                if (closed == 0 && XiniTypingContext.shapeOf(kind) == XiniKind.R_BRACE) {
                    return begin;
                }
                closed = Math.max(0, closed - 1);
            }
            if (closed > 0) {
                continue;
            }
            if (kind == XiniKind.SEMI) {
                return begin;
            }
            if (begin != last && XiniLineLayout.UNFINISHED.contains(kind)
                    || !XiniTypingContext.isFirstOnLine(editor.getDocument(), begin)
                    || XiniBracketLayout.CONTINUING.contains(XiniTypingContext.kindAt(editor, begin))
                    || isInRoundOrSquare(editor, begin)) {
                begin = tokens.getStart();
                continue;
            }
            if (tokens.getStart() < begin) {
                return begin;
            }
        }
        return begin;
    }

    /**
     * Reports whether the innermost bracket around an offset belongs to a call, a group or a list.
     *
     * @param editor editor with XINI
     * @param offset the offset
     * @return {@code false} directly within a block
     */
    private static boolean isInRoundOrSquare(@NotNull final Editor editor, final int offset) {
        final int opener = XiniTypingContext.openerBefore(editor, offset);
        return opener >= 0
                && XiniTypingContext.shapeOf(XiniTypingContext.kindAt(editor, opener)) != XiniKind.R_BRACE;
    }

    /**
     * Finds the brackets that a statement opens and nothing closes.
     *
     * @param editor editor with XINI
     * @param begin offset in the first line of the statement
     * @param last start of its last token on the line of the caret
     * @return the round and square closing brackets, the innermost first
     */
    @NotNull
    private static String missingClosers(@NotNull final Editor editor, final int begin, final int last) {
        final Deque<XiniKind> open = new ArrayDeque<>();
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, begin);
        for (int count = 0; count < XiniTypingContext.MAX_TOKENS && !tokens.atEnd(); count++, tokens.advance()) {
            final XiniKind kind = XiniTypingContext.kindAt(tokens);
            final boolean below = tokens.getStart() > last;
            if (below && (open.isEmpty() || kind == XiniKind.SEMI || kind != null && (ENDED.contains(kind)
                    || BLOCKS.contains(kind)))) {
                break;
            }
            if (XiniTypingContext.isOpener(kind)) {
                if (below) {
                    break;
                }
                open.push(XiniTypingContext.shapeOf(kind));
            } else if (XiniTypingContext.isCloser(kind)) {
                if (open.isEmpty() || open.peek() != XiniTypingContext.shapeOf(kind)) {
                    break;
                }
                open.pop();
            }
        }
        final StringBuilder closers = new StringBuilder();
        for (final XiniKind shape : open) {
            if (shape == XiniKind.R_BRACE) {
                break;
            }
            closers.append(shape == XiniKind.R_PAREN ? ')' : ']');
        }
        return closers.toString();
    }

    /**
     * Reports whether a statement can end with a token.
     *
     * @param kind kind of the token, or {@code null}
     * @return {@code false} behind an operator and an opening bracket
     */
    private static boolean isComplete(@Nullable final XiniKind kind) {
        return kind != null && !XiniLineLayout.UNFINISHED.contains(kind) && !XiniTypingContext.isOpener(kind);
    }

    /**
     * Finds the last token on a line that is neither blank nor a comment.
     *
     * @param editor editor with XINI
     * @param line number of the line
     * @return the start of the token, or -1 for a line without one, and for one that ends within a text
     */
    private static int lastCode(@NotNull final Editor editor, final int line) {
        final Document document = editor.getDocument();
        final int start = document.getLineStartOffset(line);
        final int end = document.getLineEndOffset(line);
        if (start == end) {
            return -1;
        }
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, end - 1);
        while (!tokens.atEnd() && tokens.getStart() >= start && isBlank(tokens)) {
            tokens.retreat();
        }
        return tokens.atEnd() || tokens.getStart() < start || tokens.getEnd() > end || isBlank(tokens) ? -1
                : tokens.getStart();
    }

    /**
     * Finds the next token that is neither blank nor a comment.
     *
     * @param editor editor with XINI
     * @param offset offset from which the search goes on
     * @return the start of the token, or -1 when there is none
     */
    private static int nextCode(@NotNull final Editor editor, final int offset) {
        if (offset >= editor.getDocument().getTextLength()) {
            return -1;
        }
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, offset);
        while (!tokens.atEnd() && isBlank(tokens)) {
            tokens.advance();
        }
        return tokens.atEnd() ? -1 : tokens.getStart();
    }

    /**
     * Reports whether a token says nothing.
     *
     * @param tokens tokens of the editor at the token
     * @return {@code true} for blanks and comments
     */
    private static boolean isBlank(@NotNull final HighlighterIterator tokens) {
        return XiniElementTypes.WHITE_SPACE.contains(tokens.getTokenType())
                || XiniElementTypes.COMMENTS.contains(tokens.getTokenType());
    }

    /**
     * What the tokens of a statement outside its brackets say.
     *
     * @param first kind of the first token, without the word that makes a declaration public
     * @param open last word that still needs a block, or {@code null}
     * @param kinds kinds of all tokens
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Statement(@Nullable XiniKind first, @Nullable XiniKind open, @NotNull Set<XiniKind> kinds) {

        /**
         * Reads a statement.
         *
         * @param editor editor with XINI
         * @param begin offset in its first line
         * @param last start of its last token
         * @return what it says
         */
        @NotNull
        static Statement of(@NotNull final Editor editor, final int begin, final int last) {
            final Set<XiniKind> kinds = EnumSet.noneOf(XiniKind.class);
            XiniKind first = null;
            XiniKind open = null;
            int depth = 0;
            for (final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, begin);
                    !tokens.atEnd() && tokens.getStart() <= last; tokens.advance()) {
                final XiniKind kind = XiniTypingContext.kindAt(tokens);
                if (kind == null || isBlank(tokens) || kind == XiniKind.PUB) {
                    continue;
                }
                if (XiniTypingContext.isCloser(kind)) {
                    depth = Math.max(0, depth - 1);
                    continue;
                }
                if (depth == 0) {
                    first = first == null ? kind : first;
                    kinds.add(kind);
                    if (BLOCKS.contains(kind)) {
                        open = kind;
                    } else if (kind == XiniKind.L_BRACE) {
                        open = null;
                    }
                }
                if (XiniTypingContext.isOpener(kind)) {
                    depth++;
                }
            }
            return new Statement(first, open, kinds);
        }

        /**
         * Reports whether a word or a sign stands in the statement.
         *
         * @param kind kind of the token
         * @return {@code true} when it does
         */
        boolean has(@NotNull final XiniKind kind) {
            return this.kinds.contains(kind);
        }

        /**
         * Reports whether the statement goes on with a block.
         *
         * @return {@code true} behind a word such as {@code while}, unless a function has only an expression
         */
        boolean needsBlock() {
            return this.open != null && this.first != XiniKind.EXTERN
                    && (this.open != XiniKind.FN || !this.has(XiniKind.EQUALS));
        }

        /**
         * Reports whether the statement always ends with a semicolon.
         *
         * @return {@code true} behind a word such as {@code let}
         */
        boolean isEnded() {
            return this.first != null && (ENDED.contains(this.first)
                    || this.first == XiniKind.FN && this.has(XiniKind.EQUALS));
        }

        /**
         * Reports whether the brackets for the parameters of a function are missing.
         *
         * @return {@code true} for a function without any
         */
        boolean isFunctionWithoutBrackets() {
            return this.first == XiniKind.FN && !this.has(XiniKind.L_PAREN) && !this.has(XiniKind.ARROW);
        }
    }
}
