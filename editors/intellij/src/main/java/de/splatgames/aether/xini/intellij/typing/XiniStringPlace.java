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

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import de.splatgames.aether.xini.intellij.lang.XiniElementTypes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;

import java.util.EnumSet;
import java.util.Set;

/**
 * Tells from the tokens around a string of a script whether it is an expression.
 *
 * <p>The tree of the file would know it too, but it is only right after the whole file was read again, which takes too
 * long for a key press.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniStringPlace {

    /**
     * Tokens in front of a string that is a name, an import or a type.
     */
    @NotNull
    private static final Set<XiniKind> BEFORE_NO_VALUE = EnumSet.of(XiniKind.USE, XiniKind.DOT, XiniKind.AS,
            XiniKind.ARROW, XiniKind.LET, XiniKind.FOR);

    /**
     * Operators behind which only an expression stands.
     */
    @NotNull
    private static final Set<XiniKind> BEFORE_A_VALUE = beforeAValue();

    /**
     * Tokens that a pattern consists of, without brackets, commas and what stands alone between them.
     */
    @NotNull
    private static final Set<XiniKind> JOINING = EnumSet.of(XiniKind.PIPE, XiniKind.DOT_DOT, XiniKind.DOT_DOT_EQ,
            XiniKind.AT, XiniKind.COLON_COLON, XiniKind.MINUS, XiniKind.MUT);

    /**
     * Tokens that are a pattern on their own.
     */
    @NotNull
    private static final Set<XiniKind> OPERANDS = EnumSet.of(XiniKind.IDENT, XiniKind.UNDERSCORE, XiniKind.STRING,
            XiniKind.RAW_STRING, XiniKind.INT_LITERAL, XiniKind.FLOAT_LITERAL, XiniKind.DURATION_LITERAL,
            XiniKind.SIZE_LITERAL, XiniKind.UNIT_LITERAL, XiniKind.TRUE, XiniKind.FALSE);

    /**
     * Tokens that end the search for the beginning of a statement or of a branch.
     */
    @NotNull
    private static final Set<XiniKind> ENDS = EnumSet.of(XiniKind.SEMI, XiniKind.EQUALS, XiniKind.FAT_ARROW);

    /**
     * Prevents instances of a class with static members only.
     */
    private XiniStringPlace() {
    }

    /**
     * Returns the operators behind which only an expression stands.
     *
     * @return the operators at the end of a line that goes on, without those a pattern or a type has too
     */
    @NotNull
    private static Set<XiniKind> beforeAValue() {
        final Set<XiniKind> kinds = EnumSet.copyOf(XiniLineLayout.UNFINISHED);
        kinds.removeAll(EnumSet.of(XiniKind.COLON, XiniKind.PIPE));
        return kinds;
    }

    /**
     * Reports whether a string is an expression, so that {@code +} can stand behind it.
     *
     * @param editor editor with XINI
     * @param first offset of the first character of a string in a script
     * @param end offset behind its last character
     * @return {@code false} in a pattern, in an import, in an attribute, for a name and in the place of a type
     */
    static boolean isExpression(@NotNull final Editor editor, final int first, final int end) {
        final int before = previous(editor, first);
        final XiniKind above = XiniTypingContext.kindAt(editor, before);
        if (above == null) {
            return true;
        }
        if (BEFORE_NO_VALUE.contains(above) || above == XiniKind.COLON && isBeforeType(editor, before)
                || above == XiniKind.EQUALS && isNameOfType(editor, before)) {
            return false;
        }
        return BEFORE_A_VALUE.contains(above)
                || !isInTextArguments(editor, first) && !isInPattern(editor, first, end);
    }

    /**
     * Reports whether a type stands behind a colon.
     *
     * @param editor editor with XINI
     * @param colon start of the colon
     * @return {@code false} in a map and for the field of a new value
     */
    private static boolean isBeforeType(@NotNull final Editor editor, final int colon) {
        final int opener = XiniTypingContext.openerBefore(editor, colon);
        final XiniKind shape = XiniTypingContext.shapeOf(XiniTypingContext.kindAt(editor, opener));
        if (shape != XiniKind.R_BRACE) {
            return shape == XiniKind.R_PAREN;
        }
        final int name = previous(editor, colon);
        return XiniTypingContext.kindAt(editor, previous(editor, name)) == XiniKind.PIPE
                || hasBefore(editor, colon, EnumSet.of(XiniKind.LET, XiniKind.CONST))
                || hasBefore(editor, opener, EnumSet.of(XiniKind.STRUCT))
                || hasBefore(editor, XiniTypingContext.openerBefore(editor, opener), EnumSet.of(XiniKind.ENUM));
    }

    /**
     * Reports whether an equals sign gives a type its name.
     *
     * @param editor editor with XINI
     * @param equals start of the sign
     * @return {@code true} in {@code type Name =}
     */
    private static boolean isNameOfType(@NotNull final Editor editor, final int equals) {
        return XiniTypingContext.kindAt(editor, previous(editor, previous(editor, equals))) == XiniKind.TYPE;
    }

    /**
     * Reports whether an offset stands between the round brackets of an attribute or of an external declaration, which
     * take plain strings only.
     *
     * @param editor editor with XINI
     * @param offset the offset
     * @return {@code true} in {@code @allow(…)}
     */
    private static boolean isInTextArguments(@NotNull final Editor editor, final int offset) {
        final int opener = XiniTypingContext.openerBefore(editor, offset);
        if (XiniTypingContext.kindAt(editor, opener) != XiniKind.L_PAREN) {
            return false;
        }
        final int name = previous(editor, opener);
        final XiniKind above = XiniTypingContext.kindAt(editor, previous(editor, name));
        return XiniTypingContext.kindAt(editor, name) == XiniKind.IDENT
                && (above == XiniKind.AT || above == XiniKind.HASH || above == XiniKind.EXTERN
                || above == XiniKind.IDENT && hasBefore(editor, name, EnumSet.of(XiniKind.EXTERN)));
    }

    /**
     * Reports whether a string is a part of a pattern: only patterns go on until the arrow of a branch, or until the
     * {@code =} or {@code in} behind the word that begins them.
     *
     * @param editor editor with XINI
     * @param first offset of the first character of the string
     * @param end offset behind its last character
     * @return {@code true} in a branch in front of its arrow, but not in its condition, and behind {@code let} and
     *         {@code for}
     */
    private static boolean isInPattern(@NotNull final Editor editor, final int first, final int end) {
        if (end >= editor.getDocument().getTextLength()) {
            return false;
        }
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, end);
        int outer = first;
        int opener = XiniTypingContext.openerBefore(editor, first);
        int nested = 0;
        boolean ended = true;
        for (int count = 0; count < XiniTypingContext.MAX_TOKENS && !tokens.atEnd(); count++, tokens.advance()) {
            final XiniKind kind = XiniTypingContext.kindAt(tokens);
            if (isBlank(tokens)) {
                continue;
            }
            if (XiniTypingContext.isCloser(kind)) {
                if (nested > 0) {
                    nested--;
                } else if (opener < 0 || !isPatternBracket(editor, opener)) {
                    return false;
                } else {
                    outer = opener;
                    opener = XiniTypingContext.openerBefore(editor, outer);
                }
                ended = true;
            } else if (nested > 0) {
                nested += XiniTypingContext.isOpener(kind) ? 1 : 0;
            } else if (XiniTypingContext.isOpener(kind)) {
                // Only the name of a kind has a bracket behind it.
                if (ended && XiniTypingContext.kindAt(editor, previous(editor, tokens.getStart()))
                        != XiniKind.IDENT) {
                    return false;
                }
                nested++;
            } else if (kind == XiniKind.FAT_ARROW) {
                return !hasBefore(editor, outer, EnumSet.of(XiniKind.IF));
            } else if (kind == XiniKind.IF) {
                return hasArrowBehind(tokens) && !hasBefore(editor, outer, EnumSet.of(XiniKind.IF));
            } else if (kind == XiniKind.EQUALS || kind == XiniKind.IN) {
                return hasBefore(editor, outer, EnumSet.of(kind == XiniKind.IN ? XiniKind.FOR : XiniKind.LET));
            } else if (kind == XiniKind.COMMA) {
                if (opener < 0 || !isPatternBracket(editor, opener)) {
                    return false;
                }
                ended = false;
            } else if (kind != null && OPERANDS.contains(kind)) {
                if (ended) {
                    return false;
                }
                ended = true;
            } else if (kind != null && JOINING.contains(kind) || kind == XiniKind.COLON && isField(editor, opener)) {
                ended = false;
            } else {
                return false;
            }
        }
        return false;
    }

    /**
     * Reports whether a bracket can belong to a pattern.
     *
     * @param editor editor with XINI
     * @param opener start of the bracket
     * @return {@code false} for a block and for the branches of a {@code match}
     */
    private static boolean isPatternBracket(@NotNull final Editor editor, final int opener) {
        return XiniTypingContext.shapeOf(XiniTypingContext.kindAt(editor, opener)) != XiniKind.R_BRACE
                || isField(editor, opener);
    }

    /**
     * Reports whether a curly bracket begins with a field.
     *
     * @param editor editor with XINI
     * @param opener start of the bracket
     * @return {@code true} in front of a name with a colon or a comma
     */
    private static boolean isField(@NotNull final Editor editor, final int opener) {
        if (XiniTypingContext.kindAt(editor, opener) != XiniKind.L_BRACE) {
            return false;
        }
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, opener);
        advance(tokens);
        if (tokens.atEnd() || XiniTypingContext.kindAt(tokens) != XiniKind.IDENT) {
            return false;
        }
        advance(tokens);
        final XiniKind behind = tokens.atEnd() ? null : XiniTypingContext.kindAt(tokens);
        return behind == XiniKind.COLON || behind == XiniKind.COMMA;
    }

    /**
     * Reports whether the condition of a branch ends with its arrow.
     *
     * @param tokens tokens of the editor at the word {@code if}; moved
     * @return {@code false} when a block or the end of a statement comes first
     */
    private static boolean hasArrowBehind(@NotNull final HighlighterIterator tokens) {
        int nested = 0;
        for (int count = 0; count < XiniTypingContext.MAX_TOKENS && !tokens.atEnd(); count++, tokens.advance()) {
            final XiniKind kind = XiniTypingContext.kindAt(tokens);
            if (XiniTypingContext.isOpener(kind)) {
                if (nested == 0 && XiniTypingContext.shapeOf(kind) == XiniKind.R_BRACE) {
                    return false;
                }
                nested++;
            } else if (XiniTypingContext.isCloser(kind) && nested-- == 0 || kind == XiniKind.SEMI) {
                return false;
            } else if (kind == XiniKind.FAT_ARROW && nested == 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a word stands between the beginning of a statement or a branch and an offset, outside of closed
     * brackets.
     *
     * @param editor editor with XINI
     * @param offset start of a token, which does not count, or -1
     * @param words the words
     * @return {@code true} when one of them was found before a sign that ends a statement or a branch
     */
    private static boolean hasBefore(@NotNull final Editor editor, final int offset,
                                     @NotNull final Set<XiniKind> words) {
        if (offset <= 0) {
            return false;
        }
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, offset);
        int closed = 0;
        tokens.retreat();
        for (int count = 0; count < XiniTypingContext.MAX_TOKENS && !tokens.atEnd(); count++, tokens.retreat()) {
            final XiniKind kind = XiniTypingContext.kindAt(tokens);
            if (XiniTypingContext.isCloser(kind)) {
                if (closed == 0 && XiniTypingContext.shapeOf(kind) == XiniKind.R_BRACE) {
                    return false;
                }
                closed++;
            } else if (XiniTypingContext.isOpener(kind)) {
                if (closed-- == 0) {
                    return false;
                }
            } else if (closed == 0 && kind != null) {
                if (words.contains(kind)) {
                    return true;
                }
                if (ENDS.contains(kind)) {
                    return false;
                }
            }
        }
        return false;
    }

    /**
     * Finds the token before another one that is neither blank nor a comment.
     *
     * @param editor editor with XINI
     * @param offset start of a token, or -1
     * @return the start of the token before it, or -1 when there is none
     */
    private static int previous(@NotNull final Editor editor, final int offset) {
        if (offset <= 0) {
            return -1;
        }
        final HighlighterIterator tokens = XiniTypingContext.tokensAt(editor, offset - 1);
        while (!tokens.atEnd() && isBlank(tokens)) {
            tokens.retreat();
        }
        return tokens.atEnd() ? -1 : tokens.getStart();
    }

    /**
     * Goes on to the next token that is neither blank nor a comment.
     *
     * @param tokens tokens of the editor; moved
     */
    private static void advance(@NotNull final HighlighterIterator tokens) {
        tokens.advance();
        while (!tokens.atEnd() && isBlank(tokens)) {
            tokens.advance();
        }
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
}
