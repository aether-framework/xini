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

package de.splatgames.aether.xini.script.internal.item;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Completes the unfinished expression at a caret, so that the statements around it keep their syntax.
 *
 * <p>A name is written where one is missing, open parentheses and brackets are closed, a pattern gets its arm, and the
 * statement is ended when the next line starts another one. Behind a finished expression and a blank nothing is
 * written, and the last token of that expression stands for the caret. Other items are blanked, so that only this body
 * costs time to parse. A string or interpolation that is still open is closed. No offset up to the caret changes.
 *
 * @param text the completed text
 * @param anchor offset at which the name or literal at the caret starts
 * @param behind whether the caret stands behind a finished expression, so that it writes nothing that is there
 * @author Erik Pförtner
 * @since 0.2.0
 */
record CaretRepair(@NotNull String text, int anchor, boolean behind) {

    /**
     * Name that stands in for a missing one.
     */
    @NotNull private static final String NAME = "caret__";
    /**
     * Literals that a caret behind them belongs to.
     */
    @NotNull private static final Set<XiniKind> LITERALS = EnumSet.of(XiniKind.INT_LITERAL, XiniKind.FLOAT_LITERAL,
            XiniKind.DURATION_LITERAL, XiniKind.SIZE_LITERAL, XiniKind.UNIT_LITERAL, XiniKind.STRING,
            XiniKind.RAW_STRING, XiniKind.TEXT_BLOCK, XiniKind.RAW_TEXT_BLOCK, XiniKind.TEMPLATE_TEXT);
    /**
     * Tokens that start a statement or an expression, but cannot continue one.
     */
    @NotNull private static final Set<XiniKind> STARTERS = EnumSet.of(XiniKind.IDENT, XiniKind.LET, XiniKind.IF,
            XiniKind.MATCH, XiniKind.LOOP, XiniKind.WHILE, XiniKind.FOR, XiniKind.BREAK, XiniKind.CONTINUE,
            XiniKind.RETURN, XiniKind.SELF, XiniKind.ROOT, XiniKind.SUPER, XiniKind.TRUE, XiniKind.FALSE,
            XiniKind.TEMPLATE_START, XiniKind.INT_LITERAL, XiniKind.FLOAT_LITERAL, XiniKind.DURATION_LITERAL,
            XiniKind.SIZE_LITERAL, XiniKind.UNIT_LITERAL, XiniKind.STRING, XiniKind.RAW_STRING, XiniKind.TEXT_BLOCK,
            XiniKind.RAW_TEXT_BLOCK, XiniKind.UNDERSCORE);
    /**
     * Tokens that also start an expression, but could as well continue the one before the caret.
     */
    @NotNull private static final Set<XiniKind> OPENERS = EnumSet.of(XiniKind.L_PAREN, XiniKind.L_BRACKET,
            XiniKind.L_BRACE, XiniKind.MINUS);
    /**
     * Tokens before a missing name after which nothing of the name's expression can stand on a later line.
     */
    @NotNull private static final Set<XiniKind> VALUE_STARTS = EnumSet.of(XiniKind.EQUALS, XiniKind.SEMI,
            XiniKind.L_BRACE);
    /**
     * Tokens that end an expression which no blank can continue with another name. A closing brace also ends a
     * statement, so it is not one of them.
     */
    @NotNull private static final Set<XiniKind> ENDS = EnumSet.of(XiniKind.IDENT, XiniKind.SELF, XiniKind.ROOT,
            XiniKind.TRUE, XiniKind.FALSE, XiniKind.R_PAREN, XiniKind.R_BRACKET, XiniKind.TEMPLATE_END);
    /**
     * Nodes whose braces hold elements with commas instead of statements.
     */
    @NotNull private static final Set<XiniKind> COMMA_LISTS = EnumSet.of(XiniKind.MATCH_EXPR, XiniKind.STRUCT_EXPR,
            XiniKind.MAP_EXPR, XiniKind.STRUCT_PATTERN);
    /**
     * Nodes that no other body needs. The declarations come from the load, not from the text.
     */
    @NotNull private static final Set<XiniKind> OTHERS = EnumSet.of(XiniKind.ROOT_SECTION, XiniKind.SECTION,
            XiniKind.ENTRY, XiniKind.FN_ITEM, XiniKind.CHECK_ITEM, XiniKind.SCRIPT_BLOCK, XiniKind.FN_DECL,
            XiniKind.STRUCT_DECL, XiniKind.ENUM_DECL, XiniKind.CONST_DECL, XiniKind.TYPE_ALIAS_DECL,
            XiniKind.IMPL_DECL, XiniKind.USE_DECL, XiniKind.EXTERN_FN_DECL, XiniKind.EXTERN_CAPABILITY_DECL);

    /**
     * Completes a body at a caret.
     *
     * @param file text of the file
     * @param body the node that holds the body
     * @param caret offset of the caret
     * @param cancellation token that ends the walk over the body
     * @return the completed text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static CaretRepair of(@NotNull final String file, @NotNull final SyntaxNode body, final int caret,
                          @NotNull final Cancellation cancellation) {
        final String text = alone(file, body, cancellation);
        final List<SyntaxToken> tokens = new ArrayList<>();
        int next = 0;
        for (final SyntaxToken token : body.descendantTokens()) {
            cancellation.checkCancelled();
            tokens.add(token);
            if (token.range().start() < caret) {
                next = tokens.size();
            }
        }
        final SyntaxToken left = next == 0 ? null : tokens.get(next - 1);
        final SyntaxToken right = next == tokens.size() ? null : tokens.get(next);
        final boolean touched = left != null && left.range().end() >= caret;
        final XiniKind before = touched ? XiniKind.of(left.kind()) : null;
        final XiniKind after = right != null && right.range().start() == caret ? XiniKind.of(right.kind()) : null;
        String name = "";
        int anchor = caret;
        int end = caret;
        final boolean inWord = touched && left.range().end() > caret && isWordPart(text, caret - 1);
        final boolean behind = !touched && left != null
                && (ENDS.contains(XiniKind.of(left.kind())) || LITERALS.contains(XiniKind.of(left.kind())))
                && after != XiniKind.IDENT && !LITERALS.contains(after)
                && !isOnNextLine(text, left.range().end(), caret)
                // a comment between them may hold the caret
                && text.substring(left.range().end(), caret).isBlank();
        if (behind || inWord || before == XiniKind.IDENT || LITERALS.contains(before)) {
            anchor = left.range().start();
            // behind a blank, what is missing is written at the caret
            end = behind ? caret : left.range().end();
            if (before == XiniKind.STRING && isOpen(left.text())) {
                // the quote goes to the caret, so that what the string swallowed is code again
                name = "\"";
                end = caret;
            }
        } else {
            final boolean word = touched && isWordPart(text, caret - 1);
            if (!word && (after == XiniKind.IDENT || LITERALS.contains(after))) {
                end = right.range().end();
                next++;
            } else {
                name = unused(file);
                anchor = word ? left.range().start() : caret;
            }
        }
        // a name written here begins its expression, so a later line cannot belong to it
        final boolean begins = !name.isEmpty() && left != null && VALUE_STARTS.contains(XiniKind.of(left.kind()));
        final StringBuilder completed = new StringBuilder(text.length() + 32).append(text, 0, caret).append(name);
        int copied = caret;
        for (final Ending ending : Ending.of(text, tokens, next, new TextRange(anchor, end), begins, cancellation)) {
            completed.append(text, copied, ending.offset()).append(ending.text());
            copied = ending.offset();
            if (isWordPart(text, copied) && isWordPart(completed, completed.length() - 1)) {
                completed.append(' ');
            }
        }
        return new CaretRepair(completed.append(text, copied, text.length()).toString(), anchor, behind);
    }

    /**
     * Blanks the items beside a body and beside the nodes around it. Every offset stays, and so does the line break
     * before and behind what is blanked.
     *
     * @param file text of the file
     * @param body the node that holds the body
     * @param cancellation token that ends the walk
     * @return a text of the same length
     */
    @NotNull
    private static String alone(@NotNull final String file, @NotNull final SyntaxNode body,
                                @NotNull final Cancellation cancellation) {
        final char[] text = file.toCharArray();
        for (SyntaxNode kept = body; kept.parent() != null; kept = kept.parent()) {
            int start = 0;
            int end = 0;
            for (final SyntaxNode beside : kept.parent().children()) {
                cancellation.checkCancelled();
                final TextRange range = beside.range();
                if (range.equals(kept.range()) || !OTHERS.contains(XiniKind.of(beside.kind()))) {
                    continue;
                }
                if (!isBlank(text, end, range.start())) {
                    blank(text, start, end);
                    start = range.start();
                } else if (start == end) {
                    start = range.start();
                }
                end = range.end();
            }
            blank(text, start, end);
        }
        return new String(text);
    }

    /**
     * Blanks a range. Only its first and its last line break stay, so that the parser gets one blank line instead of
     * one for each line of the file.
     *
     * @param text the text to change
     * @param start start of the range
     * @param end end of the range
     */
    private static void blank(@NotNull final char[] text, final int start, final int end) {
        int first = start;
        while (first < end && !isLineBreak(text[first])) {
            first++;
        }
        int last = end;
        while (last > first && !isLineBreak(text[last - 1])) {
            last--;
        }
        for (int index = start; index < end; index++) {
            // a line break may be a pair of characters
            if (!isLineBreak(text[index]) || (index > first + 1 && index < last - 2)) {
                text[index] = ' ';
            }
        }
    }

    /**
     * Reports whether a range holds nothing but blanks and line breaks.
     *
     * @param text the text
     * @param start start of the range
     * @param end end of the range
     * @return whether nothing else stands there
     */
    private static boolean isBlank(@NotNull final char[] text, final int start, final int end) {
        for (int index = start; index < end; index++) {
            if (text[index] != ' ' && text[index] != '\t' && !isLineBreak(text[index])) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a character ends a line.
     *
     * @param character the character
     * @return whether it is a line feed or a carriage return
     */
    private static boolean isLineBreak(final char character) {
        return character == '\n' || character == '\r';
    }

    /**
     * Finds a name that the text does not contain.
     *
     * @param text text of the file
     * @return the name
     */
    @NotNull
    private static String unused(@NotNull final String text) {
        String name = NAME;
        for (int number = 0; text.contains(name); number++) {
            name = NAME + number;
        }
        return name;
    }

    /**
     * Reports whether a character belongs to a word.
     *
     * @param text the text
     * @param offset offset of the character, which may lie outside the text
     * @return whether a name could contain it
     */
    private static boolean isWordPart(@NotNull final CharSequence text, final int offset) {
        return offset >= 0 && offset < text.length() && Character.isUnicodeIdentifierPart(text.charAt(offset));
    }

    /**
     * Reports whether a line ends between two offsets.
     *
     * @param text text of the file
     * @param from the first offset
     * @param to the later offset
     * @return whether a line break stands between them
     */
    private static boolean isOnNextLine(@NotNull final String text, final int from, final int to) {
        for (int index = from; index < to; index++) {
            if (isLineBreak(text.charAt(index))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a string literal lacks its closing quote.
     *
     * @param literal text of the token, which starts with its opening quote
     * @return whether no unescaped quote ends it
     */
    private static boolean isOpen(@NotNull final String literal) {
        int escapes = 0;
        while (escapes < literal.length() - 2 && literal.charAt(literal.length() - 2 - escapes) == '\\') {
            escapes++;
        }
        return literal.length() < 2 || !literal.endsWith("\"") || escapes % 2 != 0;
    }

    /**
     * Returns the closer of an opening token.
     *
     * @param kind kind of a token
     * @return kind of its partner, or {@code null} if the token opens nothing
     */
    @Nullable
    private static XiniKind closer(@NotNull final XiniKind kind) {
        return switch (kind) {
            case L_PAREN -> XiniKind.R_PAREN;
            case L_BRACKET -> XiniKind.R_BRACKET;
            case L_BRACE -> XiniKind.R_BRACE;
            case SCRIPT_OPEN -> XiniKind.SCRIPT_CLOSE;
            case INTERPOLATION_OPEN -> XiniKind.INTERPOLATION_CLOSE;
            case TEMPLATE_START -> XiniKind.TEMPLATE_END;
            default -> null;
        };
    }

    /**
     * Holds what completes the statement behind the caret.
     *
     * @param text closers and separator, or nothing
     * @param offset where they stand in the text of the file
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Ending(@NotNull String text, int offset) {

        /**
         * Decides what the statement at the caret and the ones around its blocks lack.
         *
         * @param text text of the file
         * @param tokens tokens of the body
         * @param next index of the first token behind the name at the caret
         * @param name extent of that name in the file, empty if it is missing
         * @param begins whether the name was written and nothing on a later line can belong to its expression
         * @param cancellation token that ends the walk
         * @return the missing parts, in the order of their offsets
         */
        @NotNull
        static List<Ending> of(@NotNull final String text, @NotNull final List<SyntaxToken> tokens, final int next,
                               @NotNull final TextRange name, final boolean begins,
                               @NotNull final Cancellation cancellation) {
            final List<SyntaxToken> open = open(tokens.subList(0, next), cancellation);
            int block = blockBelow(open, open.size());
            final SyntaxToken outer = block == 0 ? null : open.get(block - 1);
            final List<Ending> endings = new ArrayList<>();
            if (block == open.size() && outer != null && isBarePattern(outer, tokens, next, name.start())) {
                final XiniKind following = next == tokens.size() ? null : XiniKind.of(tokens.get(next).kind());
                endings.add(new Ending(STARTERS.contains(following) ? " => 0," : " => 0", name.end()));
            } else {
                endings.add(statement(text, tokens, next, name.end(), open.subList(block, open.size()), outer, begins,
                        cancellation));
            }
            // what was opened before a block is closed behind that block
            int index = next;
            int reached = endings.getLast().offset();
            while (block > 0) {
                final XiniKind kind = XiniKind.of(open.get(block - 1).kind());
                int found = closerIndex(tokens, index, open.get(block - 1), cancellation);
                // only a text block holds an interpolation over several lines
                if (found >= 0 && kind == XiniKind.INTERPOLATION_OPEN && open.get(block - 2).text().length() == 1
                        && isOnNextLine(text, reached, tokens.get(found).range().start())) {
                    found = -1;
                }
                if (found >= 0) {
                    reached = tokens.get(found).range().end();
                    index = found + 1;
                } else if (kind == XiniKind.INTERPOLATION_OPEN || kind == XiniKind.TEMPLATE_START) {
                    // an unfinished string has no closer in the file
                    endings.add(new Ending(kind == XiniKind.TEMPLATE_START ? "\"" : "}", reached));
                } else {
                    break;
                }
                final int lower = blockBelow(open, block - 1);
                if (lower < block - 1 || (found < 0 && kind == XiniKind.TEMPLATE_START)) {
                    endings.add(statement(text, tokens, index, reached, open.subList(lower, block - 1),
                            lower == 0 ? null : open.get(lower - 1), false, cancellation));
                    reached = endings.getLast().offset();
                }
                block = lower;
            }
            return endings;
        }

        /**
         * Finds the innermost block below some open tokens.
         *
         * @param open the opening tokens, the innermost last
         * @param size number of tokens to look at
         * @return how many tokens stay when the parentheses and brackets on top are left out
         */
        private static int blockBelow(@NotNull final List<SyntaxToken> open, final int size) {
            int block = size;
            while (block > 0 && isInline(open.get(block - 1))) {
                block--;
            }
            return block;
        }

        /**
         * Decides what one statement lacks behind a position.
         *
         * <p>A closer that the file has counts for the innermost open one. The search for it stops at the end of the
         * statement and at the end of the block.
         *
         * @param text text of the file
         * @param tokens tokens of the body
         * @param next index of the first token behind the position
         * @param end offset of the position
         * @param inline the parentheses and brackets that are open there, the innermost last
         * @param outer the block around the statement, or {@code null}
         * @param begins whether nothing on a later line can belong to the expression at the position
         * @param cancellation token that ends the walk
         * @return the missing part
         */
        @NotNull
        private static Ending statement(@NotNull final String text, @NotNull final List<SyntaxToken> tokens,
                                        final int next, final int end, @NotNull final List<SyntaxToken> inline,
                                        @Nullable final SyntaxToken outer, final boolean begins,
                                        @NotNull final Cancellation cancellation) {
            final List<SyntaxToken> missing = new ArrayList<>(inline);
            int offset = -1;
            final List<XiniKind> inner = new ArrayList<>();
            for (int index = next; index < tokens.size(); index++) {
                cancellation.checkCancelled();
                final SyntaxToken token = tokens.get(index);
                final XiniKind kind = XiniKind.of(token.kind());
                final XiniKind partner = closer(kind);
                if (partner != null) {
                    inner.add(partner);
                } else if (!inner.isEmpty() && inner.getLast() == kind) {
                    inner.removeLast();
                } else if (inner.isEmpty() && !missing.isEmpty()
                        && closer(XiniKind.of(missing.getLast().kind())) == kind) {
                    missing.removeLast();
                    offset = token.range().end();
                } else if ((kind == XiniKind.SEMI && !inner.contains(XiniKind.R_BRACE)) || isBlockEnd(kind)) {
                    break;
                }
            }
            final boolean closed = offset >= 0;
            final int rest = closed ? next : lineEnd(text, tokens, next, end);
            if (!closed) {
                offset = rest == next ? end : tokens.get(rest - 1).range().end();
            }
            final StringBuilder result = new StringBuilder();
            for (int index = missing.size() - 1; index >= 0; index--) {
                result.append(XiniKind.of(missing.get(index).kind()) == XiniKind.L_PAREN ? ')' : ']');
            }
            // within an interpolation no statement starts on a later line
            final boolean interpolated = outer != null && XiniKind.of(outer.kind()) == XiniKind.INTERPOLATION_OPEN;
            if (!closed && !interpolated && rest < tokens.size()
                    && isOnNextLine(text, offset, tokens.get(rest).range().start())) {
                final XiniKind following = XiniKind.of(tokens.get(rest).kind());
                if (STARTERS.contains(following) || (begins && OPENERS.contains(following))) {
                    final SyntaxNode owner = outer == null ? null : outer.parent();
                    result.append(owner != null && COMMA_LISTS.contains(XiniKind.of(owner.kind())) ? ',' : ';');
                }
            }
            return new Ending(result.toString(), offset);
        }

        /**
         * Finds the token that closes a block.
         *
         * @param tokens tokens of the body
         * @param from index of the first token to look at, inside the block
         * @param block the opening token of the block
         * @param cancellation token that ends the walk
         * @return index of the closer, or -1 if the block is not closed
         */
        private static int closerIndex(@NotNull final List<SyntaxToken> tokens, final int from,
                                       @NotNull final SyntaxToken block, @NotNull final Cancellation cancellation) {
            final XiniKind wanted = closer(XiniKind.of(block.kind()));
            final List<XiniKind> inner = new ArrayList<>();
            for (int index = from; index < tokens.size(); index++) {
                cancellation.checkCancelled();
                final XiniKind kind = XiniKind.of(tokens.get(index).kind());
                final XiniKind partner = closer(kind);
                if (partner != null) {
                    inner.add(partner);
                } else if (!inner.isEmpty() && inner.getLast() == kind) {
                    inner.removeLast();
                } else if (kind == wanted && !inner.contains(XiniKind.R_BRACE)) {
                    return index;
                }
            }
            return -1;
        }

        /**
         * Reports whether the name at the caret is a pattern whose arm is still missing.
         *
         * @param outer the brace around the caret
         * @param tokens tokens of the body
         * @param next index of the first token behind the name
         * @param start offset at which the name starts
         * @return whether an arm has to follow
         */
        private static boolean isBarePattern(@NotNull final SyntaxToken outer, @NotNull final List<SyntaxToken> tokens,
                                             final int next, final int start) {
            SyntaxNode owner = outer.parent();
            if (owner != null && XiniKind.of(owner.kind()) == XiniKind.STRUCT_EXPR && owner.parent() != null
                    && owner.parent().range().end() == owner.range().end()) {
                // a name and a comma behind the brace read like the fields of a struct
                owner = owner.parent();
            }
            if (owner == null || XiniKind.of(owner.kind()) != XiniKind.MATCH_EXPR) {
                return false;
            }
            int before = next - 1;
            while (before >= 0 && tokens.get(before).range().start() >= start) {
                before--;
            }
            final XiniKind previous = before < 0 ? null : XiniKind.of(tokens.get(before).kind());
            final XiniKind following = next == tokens.size() ? null : XiniKind.of(tokens.get(next).kind());
            return (previous == XiniKind.L_BRACE || previous == XiniKind.COMMA)
                    && (following == null || following == XiniKind.COMMA || following == XiniKind.R_BRACE
                    || STARTERS.contains(following));
        }

        /**
         * Finds what is open behind some tokens.
         *
         * @param tokens the tokens
         * @param cancellation token that ends the walk
         * @return the opening tokens, the innermost last
         */
        @NotNull
        private static List<SyntaxToken> open(@NotNull final List<SyntaxToken> tokens,
                                              @NotNull final Cancellation cancellation) {
            final List<SyntaxToken> open = new ArrayList<>();
            for (final SyntaxToken token : tokens) {
                cancellation.checkCancelled();
                final XiniKind kind = XiniKind.of(token.kind());
                if (closer(kind) != null) {
                    open.add(token);
                } else if (kind == XiniKind.SEMI || isBlockEnd(kind)) {
                    while (!open.isEmpty() && isInline(open.getLast())) {
                        open.removeLast();
                    }
                }
                if (!open.isEmpty() && closer(XiniKind.of(open.getLast().kind())) == kind) {
                    open.removeLast();
                }
            }
            return open;
        }

        /**
         * Finds the rest of an expression that goes on behind the name on the same line.
         *
         * @param text text of the file
         * @param tokens tokens of the body
         * @param next index of the first token behind the name
         * @param end offset behind the name
         * @return index of the first token that does not belong to it
         */
        private static int lineEnd(@NotNull final String text, @NotNull final List<SyntaxToken> tokens,
                                   final int next, final int end) {
            int index = next;
            int offset = end;
            final List<XiniKind> inner = new ArrayList<>();
            while (index < tokens.size() && !isOnNextLine(text, offset, tokens.get(index).range().start())) {
                final XiniKind kind = XiniKind.of(tokens.get(index).kind());
                final XiniKind partner = closer(kind);
                if (partner != null && kind != XiniKind.L_BRACE) {
                    inner.add(partner);
                } else if (!inner.isEmpty() && inner.getLast() == kind) {
                    inner.removeLast();
                } else if (kind == XiniKind.L_BRACE || kind == XiniKind.SEMI || isBlockEnd(kind)) {
                    break;
                }
                offset = tokens.get(index).range().end();
                index++;
            }
            return index;
        }

        /**
         * Reports whether a token opens something within a statement.
         *
         * @param token an opening token
         * @return whether it is a parenthesis or a bracket
         */
        private static boolean isInline(@NotNull final SyntaxToken token) {
            final XiniKind kind = XiniKind.of(token.kind());
            return kind == XiniKind.L_PAREN || kind == XiniKind.L_BRACKET;
        }

        /**
         * Reports whether a token ends what holds statements.
         *
         * @param kind kind of the token
         * @return whether it closes a block, a script or an interpolation
         */
        private static boolean isBlockEnd(@NotNull final XiniKind kind) {
            return kind == XiniKind.R_BRACE || kind == XiniKind.SCRIPT_CLOSE || kind == XiniKind.INTERPOLATION_CLOSE;
        }

    }
}
