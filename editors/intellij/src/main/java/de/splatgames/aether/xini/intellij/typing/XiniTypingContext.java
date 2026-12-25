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
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.codeStyle.CommonCodeStyleSettings;
import com.intellij.psi.tree.IElementType;
import com.intellij.util.text.CharArrayUtil;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.EnumMap;
import java.util.Map;

/**
 * Answers what stands at a place of an editor.
 *
 * <p>The tokens of the editor's colours are the only source. They follow every character at once and exist in a text
 * that does not parse.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniTypingContext {

    /**
     * Number of tokens that a search looks at before it gives up.
     */
    static final int MAX_TOKENS = 20_000;

    /**
     * Characters that may stand in front of the first text of a line.
     */
    static final String BLANKS = " \t";

    /**
     * Closing bracket of each opening one.
     */
    @NotNull
    private static final Map<XiniKind, XiniKind> BRACKETS = brackets();

    /**
     * Prevents instances of a class with static members only.
     */
    private XiniTypingContext() {
    }

    /**
     * Pairs the brackets.
     *
     * @return the closing bracket of each opening one
     */
    @NotNull
    private static Map<XiniKind, XiniKind> brackets() {
        final Map<XiniKind, XiniKind> brackets = new EnumMap<>(XiniKind.class);
        brackets.put(XiniKind.L_BRACE, XiniKind.R_BRACE);
        brackets.put(XiniKind.SCRIPT_OPEN, XiniKind.SCRIPT_CLOSE);
        brackets.put(XiniKind.INTERPOLATION_OPEN, XiniKind.INTERPOLATION_CLOSE);
        brackets.put(XiniKind.L_BRACKET, XiniKind.R_BRACKET);
        brackets.put(XiniKind.L_PAREN, XiniKind.R_PAREN);
        return brackets;
    }

    /**
     * Returns the brackets.
     *
     * @return an unchangeable map with the closing bracket of each opening one
     */
    @NotNull
    static Map<XiniKind, XiniKind> bracketPairs() {
        return Map.copyOf(BRACKETS);
    }

    /**
     * Reports whether a kind is an opening bracket.
     *
     * @param kind kind of a token, or {@code null}
     * @return {@code true} for an opening bracket
     */
    static boolean isOpener(@Nullable final XiniKind kind) {
        return kind != null && BRACKETS.containsKey(kind);
    }

    /**
     * Reports whether a kind is a closing bracket.
     *
     * @param kind kind of a token, or {@code null}
     * @return {@code true} for a closing bracket
     */
    static boolean isCloser(@Nullable final XiniKind kind) {
        return kind != null && BRACKETS.containsValue(kind);
    }

    /**
     * Returns the kind of a type.
     *
     * @param type type of a token
     * @return the kind, or {@code null} for white space and for a type of another language
     */
    @Nullable
    static XiniKind kindOf(@NotNull final IElementType type) {
        final SyntaxKind kind = XiniElementTypes.kindOf(type);
        return kind == null ? null : XiniKind.KINDS.require(kind);
    }

    /**
     * Returns the kind of the token an iterator stands at.
     *
     * <p>A script without its closing bracket reaches over the values below it, and there a <code>${</code> is no token
     * of a script. It reads as the beginning of a block here, because its closing bracket counts as one.
     *
     * @param tokens tokens of the editor
     * @return the kind, or {@code null} for white space and behind the last token
     */
    @Nullable
    static XiniKind kindAt(@NotNull final HighlighterIterator tokens) {
        final XiniKind kind = tokens.atEnd() ? null : kindOf(tokens.getTokenType());
        return kind == XiniKind.ERROR_TOKEN && CharArrayUtil.regionMatches(tokens.getDocument().getCharsSequence(),
                tokens.getStart(), tokens.getEnd(), "${") ? XiniKind.L_BRACE : kind;
    }

    /**
     * Returns the kind of the token at an offset.
     *
     * @param editor editor with XINI
     * @param offset offset of a character
     * @return the kind, or {@code null} for white space and outside the text
     */
    @Nullable
    static XiniKind kindAt(@NotNull final Editor editor, final int offset) {
        return offset < 0 || offset >= editor.getDocument().getTextLength() ? null : kindAt(tokensAt(editor, offset));
    }

    /**
     * Returns the tokens of an editor from an offset on.
     *
     * <p>The highlighter splits a documentation line around the names it refers to; the iterator then stands at the
     * first piece of the line, so that its start is that of the comment.
     *
     * @param editor editor with XINI
     * @param offset offset of a character
     * @return an iterator at the token with that character, or at the first piece of its documentation line
     */
    @NotNull
    static HighlighterIterator tokensAt(@NotNull final Editor editor, final int offset) {
        final HighlighterIterator tokens = editor.getHighlighter().createIterator(offset);
        final XiniKind kind = tokens.atEnd() ? null : kindOf(tokens.getTokenType());
        if (kind != XiniKind.DOC_LINE && kind != XiniKind.INNER_DOC_LINE) {
            return tokens;
        }
        // Two lines stand apart by a line end, so a piece of the same kind right before belongs to the same line.
        while (tokens.getStart() > 0) {
            tokens.retreat();
            if (tokens.atEnd() || kindOf(tokens.getTokenType()) != kind) {
                tokens.advance();
                break;
            }
        }
        return tokens;
    }

    /**
     * Finds the bracket that is still open at an offset.
     *
     * <p>The bracket of a section header does not count, even while its closing one is missing.
     *
     * @param editor editor with XINI
     * @param offset offset up to which the text counts
     * @return the start of the innermost open bracket, or -1 when there is none among the last {@link #MAX_TOKENS}
     */
    static int openerBefore(@NotNull final Editor editor, final int offset) {
        if (offset <= 0) {
            return -1;
        }
        final XiniOpenBrackets known = XiniOpenBrackets.of(editor);
        if (known != null) {
            return known.before(offset);
        }
        final Document document = editor.getDocument();
        final HighlighterIterator tokens = tokensAt(editor, offset - 1);
        int closed = 0;
        int candidate = -1;
        for (int count = 0; count < MAX_TOKENS && !tokens.atEnd(); count++, tokens.retreat()) {
            final XiniKind kind = kindAt(tokens);
            if (isCloser(kind)) {
                closed++;
            } else if (isOpener(kind) && closed > 0) {
                closed--;
            } else if (isOpener(kind)) {
                final int start = tokens.getStart();
                if (kind != XiniKind.L_BRACKET || !isFirstOnLine(document, start)) {
                    return candidate < 0 ? start : candidate;
                }
                // Either a list within another value or a section header. Only what stands before it can tell.
                candidate = candidate < 0 ? start : candidate;
            }
        }
        return -1;
    }

    /**
     * Reports whether two characters are a pair of brackets.
     *
     * @param editor editor with XINI
     * @param opener offset of the last character of the opening bracket
     * @param closer offset of the closing bracket
     * @return {@code true} when the second closes the first and both belong to a value or a script
     */
    static boolean isPair(@NotNull final Editor editor, final int opener, final int closer) {
        final XiniKind kind = kindAt(editor, opener);
        return isOpener(kind) && BRACKETS.get(kind) == kindAt(editor, closer)
                && openerBefore(editor, closer) == tokensAt(editor, opener).getStart();
    }

    /**
     * Returns the closing bracket that has the shape of a bracket. A script, a block and a script in a string all end
     * with a curly one.
     *
     * @param kind kind of a token, or {@code null}
     * @return {@link XiniKind#R_BRACE}, {@link XiniKind#R_BRACKET} or {@link XiniKind#R_PAREN}, or {@code null} for no
     *         bracket
     */
    @Nullable
    static XiniKind shapeOf(@Nullable final XiniKind kind) {
        if (!isOpener(kind) && !isCloser(kind)) {
            return null;
        }
        final XiniKind closer = isOpener(kind) ? BRACKETS.get(kind) : kind;
        return closer == XiniKind.SCRIPT_CLOSE || closer == XiniKind.INTERPOLATION_CLOSE ? XiniKind.R_BRACE : closer;
    }

    /**
     * Finds the outermost bracket of one shape that is open at an offset.
     *
     * <p>A {@code [} that is the first text of its line does not count, because it may be a section header. Unlike
     * {@link #openerBefore} the search has no limit: it reads as far as the platform does to match a bracket.
     *
     * @param editor editor with XINI
     * @param offset offset up to which the text counts
     * @param shape shape of the bracket, as {@link #shapeOf} returns it
     * @return the start of the bracket, or -1 without any
     */
    static int outermostOpener(@NotNull final Editor editor, final int offset, @NotNull final XiniKind shape) {
        if (offset <= 0) {
            return -1;
        }
        int closed = 0;
        int outermost = -1;
        for (final HighlighterIterator tokens = tokensAt(editor, offset - 1); !tokens.atEnd(); tokens.retreat()) {
            final XiniKind kind = kindAt(tokens);
            if (shapeOf(kind) != shape) {
                continue;
            }
            if (isCloser(kind)) {
                closed++;
            } else if (closed > 0) {
                closed--;
            } else if (kind != XiniKind.L_BRACKET || !isFirstOnLine(editor.getDocument(), tokens.getStart())) {
                outermost = tokens.getStart();
                if (kind == XiniKind.SCRIPT_OPEN) {
                    // No script stands in another one.
                    break;
                }
            }
        }
        return outermost;
    }

    /**
     * Reports whether only blanks stand before an offset on its line.
     *
     * @param document text
     * @param offset offset in the text
     * @return {@code true} when no other character stands there
     */
    static boolean isFirstOnLine(@NotNull final Document document, final int offset) {
        final int start = document.getLineStartOffset(document.getLineNumber(offset));
        return CharArrayUtil.shiftForward(document.getCharsSequence(), start, offset, BLANKS) == offset;
    }

    /**
     * Returns the indentation of a line.
     *
     * @param document text
     * @param offset offset in the line
     * @return the blanks in front of the line's first other character
     */
    @NotNull
    static String indentOfLine(@NotNull final Document document, final int offset) {
        final int line = document.getLineNumber(offset);
        final int start = document.getLineStartOffset(line);
        return document.getText(new TextRange(start, CharArrayUtil.shiftForward(
                document.getCharsSequence(), start, document.getLineEndOffset(line), BLANKS)));
    }

    /**
     * Returns the indentation one level below a line.
     *
     * @param editor editor with XINI
     * @param offset offset in the line
     * @return the indentation of the line and one level more
     */
    @NotNull
    static String deeper(@NotNull final Editor editor, final int offset) {
        return indentOfLine(editor.getDocument(), offset) + oneLevel(editor);
    }

    /**
     * Returns the indentation of one more level.
     *
     * @param editor editor with XINI
     * @return a tab when the code style asks for tabs, otherwise as many blanks as it says
     */
    @NotNull
    static String oneLevel(@NotNull final Editor editor) {
        if (editor.getProject() == null) {
            return " ".repeat(new CommonCodeStyleSettings.IndentOptions().INDENT_SIZE);
        }
        final CommonCodeStyleSettings.IndentOptions options =
                CodeStyle.getIndentOptions(editor.getProject(), editor.getDocument());
        return options.USE_TAB_CHARACTER ? "\t" : " ".repeat(options.INDENT_SIZE);
    }
}
