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

package de.splatgames.aether.xini.syntax.parse;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Objects;

/**
 * Finds the partner of every bracket of one script region.
 *
 * <p>Brackets that balance are paired by nesting alone. When a brace has no partner, or the region has no end of its
 * own because a block took its closing brace, the region is read a second time and the layout of the lines decides
 * where the unfinished block ends: before the next item, before a closing brace that stands further to the left, and
 * before a statement that does. Such a block ends at a token that closes nothing itself, so {@link #closes(int,
 * int)} tells the two apart. A complete region is never read that way.
 *
 * <p>A region with more closing than opening braces holds blocks without their opening brace. A surplus brace that
 * begins its line closes the block behind the last line that stands as deep as the brace. {@link #opener(int)} gives
 * such a block a number of its own in the place of its opening brace.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ScriptBrackets {

    /**
     * Distance between two cancellation checks.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Family of the braces, the only brackets whose end is guessed.
     */
    private static final int BRACES = 2;

    /**
     * Family of the braces around an expression in a text.
     */
    private static final int INTERPOLATIONS = 3;

    /**
     * Family of the quotes around a text with expressions.
     */
    private static final int TEXTS = 4;

    /**
     * Tokens that begin an item of a script when a name follows.
     */
    @NotNull
    private static final KindSet ITEMS = XiniKind.KINDS.setOf(XiniKind.FN, XiniKind.STRUCT, XiniKind.ENUM,
            XiniKind.IMPL, XiniKind.CONST, XiniKind.TYPE, XiniKind.USE, XiniKind.EXTERN, XiniKind.PUB);

    /**
     * Tokens that begin a statement, or the next part of a condition, at the start of a line.
     */
    @NotNull
    private static final KindSet STATEMENTS = XiniKind.KINDS.setOf(XiniKind.LET, XiniKind.IF,
            XiniKind.MATCH, XiniKind.FOR, XiniKind.WHILE, XiniKind.LOOP, XiniKind.RETURN, XiniKind.BREAK,
            XiniKind.CONTINUE, XiniKind.IDENT);

    /**
     * Tokens behind which a block can begin, because they end a name, a value or a type, or ask for a block.
     */
    @NotNull
    private static final KindSet BEFORE_BLOCKS = XiniKind.KINDS.setOf(XiniKind.IDENT, XiniKind.SELF,
            XiniKind.R_PAREN, XiniKind.R_BRACKET, XiniKind.GT, XiniKind.QUESTION, XiniKind.INT_LITERAL,
            XiniKind.FLOAT_LITERAL, XiniKind.DURATION_LITERAL, XiniKind.SIZE_LITERAL, XiniKind.UNIT_LITERAL,
            XiniKind.STRING, XiniKind.TEMPLATE_END, XiniKind.TRUE, XiniKind.FALSE, XiniKind.ELSE, XiniKind.LOOP,
            XiniKind.FAT_ARROW);

    /**
     * Tokens that no name or value follows on the same line, unless something is missing between the two.
     */
    @NotNull
    private static final KindSet LEFT_OF_GAPS = XiniKind.KINDS.setOf(XiniKind.IDENT, XiniKind.SELF,
            XiniKind.R_PAREN, XiniKind.R_BRACKET, XiniKind.INT_LITERAL, XiniKind.FLOAT_LITERAL,
            XiniKind.DURATION_LITERAL, XiniKind.SIZE_LITERAL, XiniKind.UNIT_LITERAL, XiniKind.STRING,
            XiniKind.TEMPLATE_END, XiniKind.TRUE, XiniKind.FALSE, XiniKind.ELSE, XiniKind.LOOP);

    /**
     * Tokens that begin the content of a block and follow no name or value.
     */
    @NotNull
    private static final KindSet RIGHT_OF_GAPS = XiniKind.KINDS.setOf(XiniKind.IDENT, XiniKind.SELF,
            XiniKind.INT_LITERAL, XiniKind.FLOAT_LITERAL, XiniKind.DURATION_LITERAL, XiniKind.SIZE_LITERAL,
            XiniKind.UNIT_LITERAL, XiniKind.STRING, XiniKind.TEMPLATE_START, XiniKind.TRUE, XiniKind.FALSE,
            XiniKind.LET, XiniKind.RETURN, XiniKind.BREAK, XiniKind.CONTINUE);

    /**
     * Tokens that begin a line on which a block opens.
     */
    @NotNull
    private static final KindSet HEADERS = XiniKind.KINDS.setOf(XiniKind.FN, XiniKind.STRUCT, XiniKind.ENUM,
            XiniKind.IMPL, XiniKind.PUB, XiniKind.IF, XiniKind.MATCH, XiniKind.FOR, XiniKind.WHILE, XiniKind.LOOP);

    /**
     * Tokens of the parsed file.
     */
    @NotNull
    private final TokenInput tokens;

    /**
     * Parser whose cancellation is checked.
     */
    @NotNull
    private final Parser parser;

    /**
     * First raw token index of the region.
     */
    private final int start;

    /**
     * Exclusive raw token index at which the region ends.
     */
    private final int end;

    /**
     * Partner of every token of the region, or {@code -1}.
     */
    @NotNull
    private final int[] partners;

    /**
     * Openers that wait for their partner, innermost last.
     */
    @NotNull
    private final int[] open;

    /**
     * Whether a block of several lines ended inside each waiting opener.
     */
    @NotNull
    private final boolean[] blocks;

    /**
     * Line of each waiting opener, counted from the start of the region.
     */
    @NotNull
    private final int[] lines;

    /**
     * Line that is read, counted from the start of the region.
     */
    private int line;

    /**
     * Number of waiting openers.
     */
    private int top;

    /**
     * Number of waiting openers of each family.
     */
    @NotNull
    private final int[] waiting = new int[5];

    /**
     * Closing brace of the region itself when it stands inside the region, or {@code -1}.
     */
    private int regionCloser = -1;

    /**
     * Token before which the first block without a closing brace ends inside the region, or {@code -1}.
     */
    private int unfinished = -1;

    /**
     * Opening brace of that block, or {@code -1}.
     */
    private int unfinishedOpener = -1;

    /**
     * Opening bracket of the last parameter list, or {@code -1} when it has ended.
     */
    private int parameters = -1;

    /**
     * Number of tokens of a function header that were read: the keyword and the name.
     */
    private int headerTokens;

    /**
     * Number of closing braces without an opening one whose block is not found yet.
     */
    private int surplus;

    /**
     * Closing brace of every block without an opening one, at the first token of the block, or {@code null} when the
     * region has none.
     */
    @Nullable
    private int[] unopened;

    /**
     * Pairs the brackets of one region.
     *
     * @param parser parser over the file
     * @param start first raw token index of the region
     * @param end exclusive raw token index at which the region ends
     * @param terminated whether the region has its own end, so that balanced braces are the right ones
     * @throws NullPointerException if {@code parser} is {@code null}
     */
    ScriptBrackets(@NotNull final Parser parser, final int start, final int end, final boolean terminated) {
        this.parser = Objects.requireNonNull(parser, "parser");
        this.tokens = parser.tokens();
        this.start = start;
        this.end = end;
        this.partners = new int[end - start];
        this.open = new int[end - start];
        this.blocks = new boolean[end - start];
        this.lines = new int[end - start];
        Arrays.fill(this.partners, -1);
        this.headerTokens = this.headerBefore();
        if (!this.pairByNesting() || !terminated) {
            Arrays.fill(this.partners, -1);
            Arrays.fill(this.waiting, 0);
            this.top = 0;
            this.unfinished = -1;
            this.parameters = -1;
            this.headerTokens = this.headerBefore();
            this.surplus = terminated ? this.surplusBraces() : 0;
            this.pairByLayout();
        }
    }

    /**
     * Returns the partner of a bracket.
     *
     * @param index raw token index, or the number of a block without an opening brace
     * @return partner, the token before which an unfinished block ends, or {@code -1}
     */
    int partner(final int index) {
        if (index < -1) {
            return this.unopened == null || ~index < this.start || ~index >= this.end ? -1
                    : this.unopened[~index - this.start];
        }
        return index < this.start || index >= this.end ? -1 : this.partners[index - this.start];
    }

    /**
     * Reports whether a token is the written closing bracket of an opener.
     *
     * @param closer raw index at which the block ends
     * @param opener raw index of the opening bracket
     * @return {@code false} when the block has no closing bracket
     */
    boolean closes(final int closer, final int opener) {
        return this.partner(closer) == opener;
    }

    /**
     * Returns the number that stands for the missing opening brace of the block that begins at a token.
     *
     * @param first raw index of the first token of the block
     * @return negative number that the other methods accept as an opener, or {@code -1} when no such block begins there
     */
    int opener(final int first) {
        return first > 0 && this.partner(~first) >= 0 ? ~first : -1;
    }

    /**
     * Finds the block without an opening brace that begins between two tokens and has not ended before the second.
     *
     * @param from raw index of the first token that is searched
     * @param to exclusive raw index at which the search ends
     * @return negative number of the block, or {@code -1}
     */
    int openerWithin(final int from, final int to) {
        for (int index = from; this.unopened != null && index < to; index++) {
            this.poll(index - from);
            final int opener = this.opener(index);
            if (opener != -1 && this.partner(opener) >= to) {
                return opener;
            }
        }
        return -1;
    }

    /**
     * Returns the number of the first block without an opening brace.
     *
     * @return negative number of the block, or {@code -1}
     */
    int firstUnopened() {
        for (int index = this.start; this.unopened != null && index < this.end; index++) {
            this.poll(index - this.start);
            if (this.opener(index) != -1) {
                return ~index;
            }
        }
        return -1;
    }

    /**
     * Returns the closing brace of the region when a missing brace moved it into the region.
     *
     * @return raw token index, or {@code -1}
     */
    int regionCloser() {
        return this.repaired() ? this.regionCloser : -1;
    }

    /**
     * Reports whether a block ends before the end of the region without a closing brace.
     *
     * @return whether the parser reports a missing brace inside the region
     */
    boolean repaired() {
        return this.unfinished >= 0;
    }

    /**
     * Returns where the first block without a closing brace ends inside the region.
     *
     * @return raw index of the token before which it ends, or {@code -1}
     */
    int unfinished() {
        return this.unfinished;
    }

    /**
     * Returns the opening brace of the first block without a closing brace.
     *
     * @return raw token index, or {@code -1}
     */
    int unfinishedOpener() {
        return this.unfinishedOpener;
    }

    /**
     * Pairs the brackets by nesting alone.
     *
     * @return whether every brace has a partner
     */
    private boolean pairByNesting() {
        boolean balanced = true;
        for (int index = this.start; index < this.end; index++) {
            this.poll(index - this.start);
            final XiniKind kind = this.kind(index);
            if (kind == XiniKind.NEWLINE) {
                this.line++;
            }
            if (this.tokens.kind(index).isTrivia()) {
                continue;
            }
            this.endInterpolation(index, kind);
            this.readHeader(index, kind);
            if (this.endsGroups(index, kind)) {
                this.endStatement(index);
            }
            final int opener = openerFamily(kind);
            if (opener >= 0) {
                this.push(index, opener);
                continue;
            }
            this.endText(index);
            final int closer = closerFamily(kind);
            if (closer >= 0) {
                balanced &= this.close(index, closer) && (closer != BRACES || this.partner(index) >= 0);
            }
        }
        return balanced && this.waiting[BRACES] == 0;
    }

    /**
     * Counts the closing braces of the region that exceed the opening ones.
     *
     * @return number of braces, zero when there are enough opening ones
     */
    private int surplusBraces() {
        int count = 0;
        for (int index = this.start; index < this.end; index++) {
            this.poll(index - this.start);
            final XiniKind kind = this.kind(index);
            count += kind == XiniKind.R_BRACE ? 1 : kind == XiniKind.L_BRACE ? -1 : 0;
        }
        return Math.max(0, count);
    }

    /**
     * Finds the block of a surplus closing brace that begins its line.
     *
     * @param closer raw index of the closing brace
     * @param header first token of the last line before that stands as deep as the brace, or {@code -1}
     * @return whether the brace closes a block without an opening brace
     */
    private boolean closesUnopened(final int closer, final int header) {
        return this.closesUnopenedAt(closer, header < 0 ? -1 : this.behindLine(header));
    }

    /**
     * Records the block of a surplus closing brace.
     *
     * @param closer raw index of the closing brace
     * @param block first token of the block, or {@code -1}
     * @return whether a block without an opening brace can begin at that token and end at the brace
     */
    private boolean closesUnopenedAt(final int closer, final int block) {
        final int innermost = this.top == 0 ? -1 : this.open[this.top - 1];
        if (block < 0 || block > closer || block <= innermost || this.opener(block) != -1) {
            return false;
        }
        if (this.unopened == null) {
            this.unopened = new int[this.end - this.start];
            Arrays.fill(this.unopened, -1);
        }
        this.unopened[block - this.start] = closer;
        this.partners[closer - this.start] = ~block;
        this.surplus--;
        return true;
    }

    /**
     * Finds the first token behind a line at whose end a brace can be missing.
     *
     * @param header first token of the line
     * @return raw token index, or {@code -1} when no block can follow the line
     */
    private int behindLine(final int header) {
        int last = header;
        int index = header;
        while (index < this.end && this.kind(index) != XiniKind.NEWLINE) {
            this.poll(index - header);
            last = this.tokens.kind(index).isTrivia() ? last : index;
            index++;
        }
        while (index < this.end && this.tokens.kind(index).isTrivia()) {
            this.poll(index - header);
            index++;
        }
        return index < this.end && BEFORE_BLOCKS.contains(this.tokens.kind(last)) ? index : -1;
    }

    /**
     * Pairs the brackets of a region in which a brace is missing, and ends unfinished blocks by the layout.
     */
    private void pairByLayout() {
        final int[] indents = new int[this.end - this.start];
        final int[] outer = new int[this.end - this.start];
        final boolean[] filled = new boolean[this.end - this.start];
        final boolean[] fields = new boolean[this.end - this.start];
        final int regionIndent = this.regionIndent();
        XiniKind first = XiniKind.EOF;
        int indent = regionIndent;
        int lineStart = this.firstLine();
        int previous = -1;
        // the lines that stand less deep than each other, so that the last one as deep as a brace is found at once
        final int[] columns = new int[this.surplus == 0 ? 1 : this.end - this.start + 1];
        final int[] headers = new int[columns.length];
        columns[0] = regionIndent;
        headers[0] = this.start;
        int depth = 1;
        // the first token of the line that directly follows a name or a value, for every number of waiting openers
        final int[] gaps = new int[columns.length];
        int lineFirst = this.start;
        for (int index = this.start; index < this.end; index++) {
            this.poll(index - this.start);
            final XiniKind kind = this.kind(index);
            if (kind == XiniKind.NEWLINE) {
                this.line++;
                lineStart = this.tokens.end(index);
                continue;
            }
            if (this.tokens.kind(index).isTrivia()) {
                continue;
            }
            if (this.endsGroups(index, kind)) {
                this.endStatement(index);
            }
            if (lineStart >= 0) {
                first = kind;
                lineFirst = index;
                indent = this.tokens.start(index) - lineStart;
                lineStart = -1;
                if (columns.length > 1) {
                    while (depth > 0 && columns[depth - 1] > indent) {
                        depth--;
                    }
                    final boolean known = depth > 0 && columns[depth - 1] == indent;
                    depth += known ? 0 : 1;
                    final int header = known ? headers[depth - 1] : -1;
                    columns[depth - 1] = indent;
                    headers[depth - 1] = index;
                    if (kind == XiniKind.R_BRACE && this.surplus > 0
                            && (this.top == 0 || column(indents[this.top - 1]) < indent)
                            && this.closesUnopened(index, header)) {
                        previous = index;
                        continue;
                    }
                }
                this.startLine(index, kind, indent, indents, outer, filled, regionIndent);
            } else if (kind == XiniKind.R_BRACE && this.surplus > 0 && gaps[this.top] > lineFirst
                    && this.closesUnopenedAt(index, gaps[this.top])) {
                gaps[this.top] = -1;
                previous = index;
                continue;
            } else if (this.surplus > 0 && gaps[this.top] <= lineFirst && RIGHT_OF_GAPS.contains(kind.kind())
                    && previous >= 0 && LEFT_OF_GAPS.contains(this.tokens.kind(previous))) {
                gaps[this.top] = index;
            } else if (kind == XiniKind.R_BRACE && this.surplus > 0 && HEADERS.contains(first.kind())
                    && this.top > 0 && this.lines[this.top - 1] < this.line) {
                // a block in one line lacks its opening brace, and the brace must not end the block around it
                this.surplus--;
                previous = index;
                continue;
            }
            if (kind == XiniKind.FAT_ARROW && this.top > 0 && fields[this.top - 1]) {
                // the fields of a pattern end before the arrow of its arm
                this.end(index);
            }
            if (kind == XiniKind.IDENT && previous >= 0 && this.kind(previous) == XiniKind.COMMA && this.top > 0
                    && fields[this.top - 1] && this.beginsElement(index)) {
                this.end(previous);
            }
            this.endInterpolation(index, kind);
            this.readHeader(index, kind);
            if (this.top > 0) {
                filled[this.top - 1] = true;
            }
            previous = index;
            final int opener = openerFamily(kind);
            if (opener >= 0) {
                // a method stands deeper than its block, which only the block itself has to know
                indents[this.top] = first == XiniKind.IMPL ? ~indent : indent;
                filled[this.top] = false;
                fields[this.top] = this.followsPath(index);
                outer[this.top] = furtherLeft(this.top - 1, indent - 1, indents, outer);
                this.push(index, opener);
                if (gaps.length > 1) {
                    gaps[this.top] = -1;
                }
                continue;
            }
            this.endText(index);
            final int closer = closerFamily(kind);
            if (closer >= 0 && index != this.regionCloser) {
                this.close(index, closer);
            }
        }
        while (this.top > 0) {
            this.end(this.end);
        }
        if (this.regionCloser < 0 && previous >= 0 && this.kind(previous) == XiniKind.R_BRACE
                && this.partner(previous) == -1) {
            this.regionCloser = previous;
        }
    }

    /**
     * Ends the blocks that cannot go on in a line.
     *
     * @param index first token of the line
     * @param kind kind of that token
     * @param indent number of characters before it
     * @param indents indentation of the line of every waiting opener, inverted for the block of an {@code impl}
     * @param outer nearest opener around every waiting opener whose line stands further left, or {@code -1}
     * @param filled whether a token follows every waiting opener
     * @param regionIndent indentation of the line on which the region starts
     */
    private void startLine(final int index,
                           @NotNull final XiniKind kind,
                           final int indent,
                           @NotNull final int[] indents,
                           @NotNull final int[] outer,
                           @NotNull final boolean[] filled,
                           final int regionIndent) {
        if (this.startsItem(index, kind)) {
            final boolean method = kind == XiniKind.FN || kind == XiniKind.AT || kind == XiniKind.HASH;
            while (this.top > 0 && !(method && indents[this.top - 1] < 0 && ~indents[this.top - 1] < indent)) {
                this.end(index);
            }
        } else if (kind == XiniKind.R_BRACE) {
            final int depth = furtherLeft(this.top - 1, indent, indents, outer) + 1;
            final boolean aligned = depth > 0 ? column(indents[depth - 1]) == indent : regionIndent == indent;
            while (aligned && this.top > depth) {
                this.end(index);
            }
            if (this.top == 0 && regionIndent == indent && this.regionCloser < 0) {
                this.regionCloser = index;
            }
        } else if (kind == XiniKind.ELSE) {
            // it follows the block of its condition, whose own brace would stand before it
            if (this.top > 0 && filled[this.top - 1] && column(indents[this.top - 1]) >= indent - 1) {
                this.end(index);
            }
        } else if (STATEMENTS.contains(kind.kind())) {
            while (this.top > 0 && filled[this.top - 1] && column(indents[this.top - 1]) >= indent) {
                this.end(index);
            }
        }
    }

    /**
     * Reports whether an opening brace belongs to a pattern or a value with named fields.
     *
     * <p>A name stands before such a brace, and before the name begins a line or an element of a list.
     *
     * @param opener raw index of an opening bracket
     * @return whether the brace follows a name that nothing else uses
     */
    private boolean followsPath(final int opener) {
        if (this.kind(opener) != XiniKind.L_BRACE) {
            return false;
        }
        int index = opener - 1;
        boolean named = false;
        while (index >= this.start) {
            this.poll(opener - index);
            final XiniKind kind = this.kind(index);
            if (kind == XiniKind.IDENT || kind == XiniKind.COLON_COLON) {
                named = true;
            } else if (kind != XiniKind.WHITESPACE) {
                return named && (kind == XiniKind.NEWLINE || kind == XiniKind.COMMA || kind == XiniKind.PIPE
                        || kind == XiniKind.L_BRACE || kind == XiniKind.L_PAREN);
            }
            index--;
        }
        return named;
    }

    /**
     * Reports whether an item of the script begins at a token.
     *
     * @param index first token of a line
     * @param kind kind of that token
     * @return whether a keyword with its name, or an attribute, stands there
     */
    private boolean startsItem(final int index, @NotNull final XiniKind kind) {
        if (kind == XiniKind.AT || kind == XiniKind.HASH) {
            return true;
        }
        if (!ITEMS.contains(kind.kind())) {
            return false;
        }
        int next = index + 1;
        while (next < this.end && this.tokens.kind(next).isTrivia()) {
            this.poll(next - index);
            next++;
        }
        return next < this.end && (this.kind(next) == XiniKind.IDENT || kind == XiniKind.PUB
                || kind == XiniKind.EXTERN && this.kind(next) == XiniKind.FN);
    }

    /**
     * Counts the characters before the first token of the line on which the region starts.
     *
     * @return indentation of that line
     */
    private int regionIndent() {
        int first = this.start - 1;
        while (first > 0 && this.tokens.kind(first).isTrivia()) {
            this.poll(this.start - first);
            first--;
        }
        int index = first;
        while (index >= 0 && this.kind(index) != XiniKind.NEWLINE) {
            this.poll(first - index);
            if (!this.tokens.kind(index).isTrivia()) {
                first = index;
            }
            index--;
        }
        return first < 0 ? 0 : this.tokens.start(first) - (index < 0 ? 0 : this.tokens.end(index));
    }

    /**
     * Finds the line on which the region starts when nothing but blanks stands before the region.
     *
     * @return offset of the start of the line, or {@code -1} when the line begins with something else
     */
    private int firstLine() {
        int index = this.start - 1;
        while (index >= 0 && this.kind(index) != XiniKind.NEWLINE) {
            this.poll(this.start - index);
            if (!this.tokens.kind(index).isTrivia()) {
                return -1;
            }
            index--;
        }
        return index < 0 ? -1 : this.tokens.end(index);
    }

    /**
     * Adds an opener to the waiting ones.
     *
     * @param index raw token index of the opener
     * @param family family of the opener
     */
    private void push(final int index, final int family) {
        this.open[this.top] = index;
        this.blocks[this.top] = false;
        this.lines[this.top] = this.line;
        this.top++;
        this.waiting[family]++;
    }

    /**
     * Reports whether a name begins an element that has no place among named fields.
     *
     * @param index raw index of a name
     * @return whether a path or a value with its own bracket begins there
     */
    private boolean beginsElement(final int index) {
        int next = index + 1;
        while (next < this.end && this.tokens.kind(next).isTrivia()) {
            this.poll(next - index);
            next++;
        }
        if (next >= this.end) {
            return false;
        }
        final XiniKind kind = this.kind(next);
        return kind == XiniKind.L_PAREN || kind == XiniKind.L_BRACE || kind == XiniKind.COLON_COLON;
    }

    /**
     * Counts the tokens of a function header that stand before the region.
     *
     * @return two behind a name, one behind the keyword, and zero otherwise
     */
    private int headerBefore() {
        int count = 0;
        for (int index = this.start - 1; index >= 0 && count < 2; index--) {
            this.poll(this.start - index);
            if (this.tokens.kind(index).isTrivia()) {
                continue;
            }
            count++;
            if (this.kind(index) == XiniKind.KW_FN) {
                return count;
            }
        }
        return 0;
    }

    /**
     * Follows the header of a function, and ends a parameter list without its closing bracket before the result type
     * or the body.
     *
     * @param index raw token index
     * @param kind kind of that token
     */
    private void readHeader(final int index, @NotNull final XiniKind kind) {
        if (kind == XiniKind.FN) {
            this.headerTokens = 1;
        } else if (kind == XiniKind.L_PAREN) {
            this.parameters = this.headerTokens == 2 ? index : this.parameters;
            this.headerTokens = 0;
        } else if (this.headerTokens == 1) {
            this.headerTokens = kind == XiniKind.IDENT ? 2 : 0;
        } else if (kind == XiniKind.L_BRACE || kind == XiniKind.EQUALS || kind == XiniKind.SEMI) {
            this.headerTokens = 0;
        }
        if (this.parameters < 0 || this.top == 0 || kind != XiniKind.L_BRACE && kind != XiniKind.EQUALS
                && (kind != XiniKind.ARROW || this.open[this.top - 1] != this.parameters
                || this.endsFunctionType(index))) {
            return;
        }
        if (this.closesBehind(index)) {
            // the list has its end, and the token is a mistake inside it
            this.parameters = -1;
        }
        while (this.parameters >= 0 && this.top > 0) {
            this.poll(this.top);
            this.endGroup(index);
        }
        this.parameters = -1;
    }

    /**
     * Reports whether the closing bracket of the open parameter list still follows.
     *
     * <p>It must stand on the same line, or before the body when the list has several lines. The search never passes
     * the header of another function, so all searches together read each token at most twice.
     *
     * @param first raw index of the token at which the search starts
     * @return whether the bracket exists
     */
    private boolean closesBehind(final int first) {
        boolean lines = false;
        for (int index = this.parameters; index < first && !lines; index++) {
            this.poll(index - this.parameters);
            lines = this.kind(index) == XiniKind.NEWLINE;
        }
        int depth = 0;
        for (int index = first; index < this.end && depth >= 0; index++) {
            this.poll(index - first);
            final XiniKind kind = this.kind(index);
            if (kind == XiniKind.SEMI || lines && kind == XiniKind.L_BRACE || !lines && kind == XiniKind.NEWLINE
                    || kind == XiniKind.FN && index + 1 < this.end
                    && this.kind(index + 1) != XiniKind.L_PAREN) {
                return false;
            }
            depth += kind == XiniKind.L_PAREN ? 1 : kind == XiniKind.R_PAREN ? -1 : 0;
        }
        return depth < 0;
    }

    /**
     * Reports whether an arrow stands behind the parameters of a function type.
     *
     * @param arrow raw index of the arrow
     * @return whether a closed group with the keyword before it precedes the arrow
     */
    private boolean endsFunctionType(final int arrow) {
        final int closer = this.before(arrow);
        final int opener = closer < 0 || this.kind(closer) != XiniKind.R_PAREN ? -1 : this.partner(closer);
        final int keyword = opener < 0 ? -1 : this.before(opener);
        return keyword >= 0 && this.kind(keyword) == XiniKind.FN;
    }

    /**
     * Finds the last token before another one that is no trivia.
     *
     * @param place raw index of the other token
     * @return raw token index, or {@code -1} at the start of the region
     */
    private int before(final int place) {
        int index = place - 1;
        while (index >= this.start && this.tokens.kind(index).isTrivia()) {
            this.poll(place - index);
            index--;
        }
        return index < this.start ? -1 : index;
    }

    /**
     * Ends an interpolation without its brace where the next part of the same text begins.
     *
     * @param index raw token index
     * @param kind kind of that token
     */
    private void endInterpolation(final int index, @NotNull final XiniKind kind) {
        if (this.waiting[INTERPOLATIONS] == 0
                || kind != XiniKind.INTERPOLATION_OPEN && kind != XiniKind.TEMPLATE_TEXT) {
            return;
        }
        int innermost = this.top - 1;
        while (openerFamily(this.kind(this.open[innermost])) < INTERPOLATIONS) {
            this.poll(this.top - innermost);
            innermost--;
        }
        if (openerFamily(this.kind(this.open[innermost])) == TEXTS) {
            return;
        }
        while (this.top > innermost) {
            this.end(index);
        }
        this.partners[this.open[innermost] - this.start] = index;
    }

    /**
     * Ends the text with interpolations that a token without its closing quote ends at the end of a line.
     *
     * @param index raw index of the token
     */
    private void endText(final int index) {
        if ((this.tokens.flags(index) & TokenFlags.UNTERMINATED) == 0) {
            return;
        }
        while (this.waiting[TEXTS] > 0) {
            this.poll(this.top);
            final int opener = this.open[this.top - 1];
            this.end(index + 1);
            final int family = openerFamily(this.kind(opener));
            if (family == INTERPOLATIONS || family == TEXTS) {
                this.partners[opener - this.start] = index + 1;
            }
            if (family == TEXTS) {
                return;
            }
        }
    }

    /**
     * Ends the innermost waiting opener without a written closer.
     *
     * @param index token before which its block ends
     */
    private void end(final int index) {
        this.top--;
        final int opener = this.open[this.top];
        final int family = openerFamily(this.kind(opener));
        this.parameters = opener == this.parameters ? -1 : this.parameters;
        this.waiting[family]--;
        if (family == BRACES) {
            this.partners[opener - this.start] = index;
            if (this.unfinished < 0 && index < this.end) {
                this.unfinished = index;
                this.unfinishedOpener = opener;
            }
        }
    }

    /**
     * Ends the innermost waiting opener where a round or square group cannot go on.
     *
     * <p>A group that took the block behind it keeps no end, because it most likely ended before that block.
     *
     * @param index token before which the group ends
     */
    private void endGroup(final int index) {
        final int opener = this.open[this.top - 1];
        final boolean block = this.blocks[this.top - 1];
        this.end(index);
        if (openerFamily(this.kind(opener)) < BRACES && !block && index < this.end) {
            this.partners[opener - this.start] = index;
        }
    }

    /**
     * Reports whether no round or square group can go on at a token.
     *
     * @param index raw token index
     * @param kind kind of that token
     * @return whether a statement ends there, a binding begins on a line of its own, or the pattern of an arm has ended
     */
    private boolean endsGroups(final int index, @NotNull final XiniKind kind) {
        if (kind != XiniKind.LET) {
            // while an opening brace is missing, the arm may belong to a match whose block the group encloses
            return kind == XiniKind.SEMI || kind == XiniKind.FAT_ARROW && this.surplus == 0;
        }
        boolean begins = false;
        int before = index - 1;
        while (before >= this.start && this.tokens.kind(before).isTrivia()) {
            this.poll(index - before);
            begins |= this.kind(before) == XiniKind.NEWLINE;
            before--;
        }
        if (before < this.start) {
            return begins;
        }
        // the condition of a block may bind a name, and may stand in a group
        final XiniKind left = this.kind(before);
        return begins && left != XiniKind.IF && left != XiniKind.WHILE && left != XiniKind.AMP_AMP;
    }

    /**
     * Ends the round and square groups around a token at which none of them can go on.
     *
     * @param index raw token index
     */
    private void endStatement(final int index) {
        while (this.top > 0 && openerFamily(this.kind(this.open[this.top - 1])) < BRACES) {
            this.poll(this.top);
            this.endGroup(index);
        }
    }

    /**
     * Pairs a closer with the nearest waiting opener of its family.
     *
     * @param index raw token index of the closer
     * @param family family of the closer
     * @return whether no brace had to end on the way
     */
    private boolean close(final int index, final int family) {
        if (this.waiting[family] == 0) {
            return true;
        }
        boolean clean = true;
        while (openerFamily(this.kind(this.open[this.top - 1])) != family) {
            this.poll(this.top);
            clean &= openerFamily(this.kind(this.open[this.top - 1])) != BRACES;
            this.endGroup(index);
        }
        this.top--;
        this.waiting[family]--;
        final int opener = this.open[this.top];
        this.parameters = opener == this.parameters ? -1 : this.parameters;
        this.partners[opener - this.start] = index;
        this.partners[index - this.start] = opener;
        if (family == BRACES && this.top > 0 && this.lines[this.top] < this.line) {
            this.blocks[this.top - 1] = true;
        }
        return clean;
    }

    /**
     * Reads a token kind as its declaration.
     *
     * @param index raw token index
     * @return declaration, or the error token
     */
    @NotNull
    private XiniKind kind(final int index) {
        final XiniKind kind = XiniKind.of(this.tokens.kind(index));
        return kind == null ? XiniKind.ERROR_TOKEN : kind;
    }

    /**
     * Checks cancellation in a loop over tokens.
     *
     * @param distance number of tokens read so far
     */
    private void poll(final int distance) {
        if (distance % POLL_INTERVAL == 0) {
            this.parser.options().cancellation().checkCancelled();
        }
    }

    /**
     * Finds the nearest opener whose line has at most a number of characters before it.
     *
     * <p>Each step reaches a line that stands further left, so the way is short even below many openers.
     *
     * @param opener position of the innermost opener among the waiting ones, or {@code -1}
     * @param indent largest number of characters
     * @param indents indentation of the line of every waiting opener, inverted for the block of an {@code impl}
     * @param outer nearest opener around every waiting opener whose line stands further left, or {@code -1}
     * @return position of that opener, or {@code -1}
     */
    private static int furtherLeft(final int opener,
                                   final int indent,
                                   @NotNull final int[] indents,
                                   @NotNull final int[] outer) {
        int position = opener;
        while (position >= 0 && column(indents[position]) > indent) {
            position = outer[position];
        }
        return position;
    }

    /**
     * Returns the indentation from an entry that may be inverted.
     *
     * @param entry recorded indentation
     * @return number of characters
     */
    private static int column(final int entry) {
        return entry < 0 ? ~entry : entry;
    }

    /**
     * Maps a bracket opener to its family number.
     *
     * @param kind declaration of the token
     * @return family from zero through four, or {@code -1}
     */
    private static int openerFamily(@NotNull final XiniKind kind) {
        return switch (kind) {
            case L_PAREN -> 0;
            case L_BRACKET -> 1;
            case L_BRACE -> BRACES;
            case INTERPOLATION_OPEN -> INTERPOLATIONS;
            case TEMPLATE_START -> TEXTS;
            default -> -1;
        };
    }

    /**
     * Maps a bracket closer to its family number.
     *
     * @param kind declaration of the token
     * @return family from zero through four, or {@code -1}
     */
    private static int closerFamily(@NotNull final XiniKind kind) {
        return switch (kind) {
            case R_PAREN -> 0;
            case R_BRACKET -> 1;
            case R_BRACE -> BRACES;
            case INTERPOLATION_CLOSE -> INTERPOLATIONS;
            case TEMPLATE_END -> TEXTS;
            default -> -1;
        };
    }
}
