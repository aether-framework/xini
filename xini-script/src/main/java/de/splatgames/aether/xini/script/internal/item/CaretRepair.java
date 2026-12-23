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
 * statement is ended when the next line starts another one. Other items are blanked, so that only this body costs time
 * to parse. No offset up to the caret changes.
 *
 * @param text the completed text
 * @param anchor offset at which the name or literal at the caret starts
 * @author Erik Pförtner
 * @since 0.2.0
 */
record CaretRepair(@NotNull String text, int anchor) {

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
     * Nodes whose braces hold elements with commas instead of statements.
     */
    @NotNull private static final Set<XiniKind> COMMA_LISTS = EnumSet.of(XiniKind.MATCH_EXPR, XiniKind.STRUCT_EXPR,
            XiniKind.MAP_EXPR, XiniKind.STRUCT_PATTERN);
    /**
     * Nodes that no other body needs. The declarations come from the load, not from the text.
     */
    @NotNull private static final Set<XiniKind> OTHERS = EnumSet.of(XiniKind.SECTION, XiniKind.ENTRY,
            XiniKind.FN_ITEM, XiniKind.CHECK_ITEM, XiniKind.SCRIPT_BLOCK, XiniKind.FN_DECL, XiniKind.STRUCT_DECL,
            XiniKind.ENUM_DECL, XiniKind.CONST_DECL, XiniKind.TYPE_ALIAS_DECL, XiniKind.IMPL_DECL,
            XiniKind.USE_DECL, XiniKind.EXTERN_FN_DECL, XiniKind.EXTERN_CAPABILITY_DECL);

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
        if (inWord || before == XiniKind.IDENT || LITERALS.contains(before)) {
            anchor = left.range().start();
            end = left.range().end();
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
        final Ending ending = Ending.of(text, tokens, next, new TextRange(anchor, end), cancellation);
        final StringBuilder completed = new StringBuilder(text.length() + 32).append(text, 0, caret).append(name)
                .append(text, caret, ending.offset()).append(ending.text());
        if (isWordPart(text, ending.offset()) && isWordPart(completed, completed.length() - 1)
                && completed.length() > ending.offset()) {
            completed.append(' ');
        }
        return new CaretRepair(completed.append(text, ending.offset(), text.length()).toString(), anchor);
    }

    /**
     * Blanks the items beside a body and beside the nodes around it. Every offset and every line stays.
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
            for (final SyntaxNode beside : kept.parent().children()) {
                cancellation.checkCancelled();
                if (beside.range().equals(kept.range()) || !OTHERS.contains(XiniKind.of(beside.kind()))) {
                    continue;
                }
                for (int index = beside.range().start(); index < beside.range().end(); index++) {
                    if (text[index] != '\n' && text[index] != '\r') {
                        text[index] = ' ';
                    }
                }
            }
        }
        return new String(text);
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
         * Decides what the statement at the caret lacks.
         *
         * <p>A closer that the file has counts for the innermost open one. The search for it stops at the end of the
         * statement and at the end of the block.
         *
         * @param text text of the file
         * @param tokens tokens of the body
         * @param next index of the first token behind the name at the caret
         * @param name extent of that name in the file, empty if it is missing
         * @param cancellation token that ends the walk
         * @return the missing part
         */
        @NotNull
        static Ending of(@NotNull final String text, @NotNull final List<SyntaxToken> tokens, final int next,
                         @NotNull final TextRange name, @NotNull final Cancellation cancellation) {
            final int end = name.end();
            final List<SyntaxToken> open = open(tokens.subList(0, next), cancellation);
            int block = open.size();
            while (block > 0 && isInline(open.get(block - 1))) {
                block--;
            }
            final SyntaxToken outer = block == 0 ? null : open.get(block - 1);
            if (block == open.size() && outer != null && isBarePattern(outer, tokens, next, name.start())) {
                final XiniKind following = next == tokens.size() ? null : XiniKind.of(tokens.get(next).kind());
                return new Ending(STARTERS.contains(following) ? " => 0," : " => 0", end);
            }
            final List<SyntaxToken> missing = new ArrayList<>(open.subList(block, open.size()));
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
                } else if (kind == XiniKind.SEMI && !inner.contains(XiniKind.R_BRACE) || isBlockEnd(kind)) {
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
            if (!closed && rest < tokens.size() && STARTERS.contains(XiniKind.of(tokens.get(rest).kind()))
                    && isOnNextLine(text, offset, tokens.get(rest).range())) {
                final SyntaxNode owner = outer == null ? null : outer.parent();
                result.append(owner != null && COMMA_LISTS.contains(XiniKind.of(owner.kind())) ? ',' : ';');
            }
            return new Ending(result.toString(), offset);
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
            while (index < tokens.size() && !isOnNextLine(text, offset, tokens.get(index).range())) {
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

        /**
         * Reports whether a line ends between an offset and a token.
         *
         * @param text text of the file
         * @param offset the offset
         * @param token extent of a later token
         * @return whether the token stands on a later line
         */
        private static boolean isOnNextLine(@NotNull final String text, final int offset,
                                            @NotNull final TextRange token) {
            for (int index = offset; index < token.start(); index++) {
                if (text.charAt(index) == '\n' || text.charAt(index) == '\r') {
                    return true;
                }
            }
            return false;
        }
    }
}
