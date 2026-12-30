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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.ExpectedTexts;
import de.splatgames.aether.xini.syntax.diagnostic.MissingPieces;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.internal.DirectiveNames;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Holds the bounded token region and recovery state shared by script grammar rules.
 *
 * <p>A linear prepass matches script-local bracket families without relying on framework recovery. All grammar lookups
 * stop at the active region bound, and callers test {@link #mayNest()} before opening any recursive parser scope. The
 * state is confined to one parser thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptContext {

    /**
     * Place of something that is missing behind the last token of a line.
     *
     * @since 0.2.0
     */
    static final String LINE_END = "at the end of the line";

    /**
     * General help for a word that is not a name where no dotted path can be repeated.
     *
     * @since 0.2.0
     */
    static final String GENERAL_QUOTED_SEGMENT_HELP = "write a different name, or a quoted segment for a key";

    /**
     * Place of a body that a function lacks.
     *
     * @since 0.2.0
     */
    static final String FUNCTION_HEADER = "after the function header";

    /**
     * Tokens that stand behind a parameter list and never directly in it.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final KindSet AFTER_PARAMETERS = XiniKind.KINDS.setOf(XiniKind.ARROW, XiniKind.EQUALS,
            XiniKind.L_BRACE);

    /**
     * Help for a block without its opening brace.
     *
     * @since 0.2.0
     */
    private static final String UNOPENED = "a `}` further down ends this block";

    /**
     * Maximum number of expression or pattern levels without a matched bracket between returns.
     */
    static final int MAX_OPEN_CHAIN = 8;

    /**
     * Maximum number of significant tokens inspected while recognizing method type arguments.
     */
    static final int TYPE_ARGUMENT_LOOKAHEAD = 64;

    /**
     * Number of raw tokens between proportional cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Tokens behind which a list, a block or a statement begins its next element, so nothing is missing there.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final KindSet BEFORE_ELEMENTS = XiniKind.KINDS.setOf(XiniKind.L_BRACE, XiniKind.L_PAREN,
            XiniKind.L_BRACKET, XiniKind.COMMA, XiniKind.SEMI);

    /**
     * Parser whose cursor defines the active script region.
     */
    @NotNull
    private final Parser parser;

    /**
     * Shared span adapter for raw token indexes.
     */
    @NotNull
    private final LineContext line;

    /**
     * Whether the declaration forms of library files are accepted.
     *
     * @since 0.2.0
     */
    private final boolean library;

    /**
     * Partners of the brackets of the active region.
     *
     * @since 0.2.0
     */
    @Nullable
    private ScriptBrackets brackets;

    /**
     * Inclusive raw start of the current region.
     */
    private int regionStart = -1;

    /**
     * Exclusive raw end of the current region, narrowed temporarily by bracket rules.
     */
    private int bound = -1;

    /**
     * Original exclusive end retained while the bound is narrowed.
     */
    private int regionEnd = -1;

    /**
     * Raw index of the last conditional directive inside the region, {@code -1} without one, or {@code -2} until it is
     * looked for.
     *
     * @since 0.2.0
     */
    private int lastDirective = -2;

    /**
     * Parser position at which the most recent script diagnostic was submitted.
     */
    private int reportedAt = -1;

    /**
     * Raw index of the token at which the last diagnostic was reported.
     *
     * @since 0.2.0
     */
    private int reportedFrom = -1;

    /**
     * Number of problems reported in the active region, apart from missing semicolons.
     *
     * @since 0.2.0
     */
    private int otherReports;

    /**
     * Number of bracket-free recursive grammar entries since the last matched group.
     */
    private int openChain;

    /**
     * Whether the current body has already reported its one depth diagnostic.
     */
    private boolean tooDeepReported;

    /**
     * Creates state for one script-rule family.
     *
     * @param parser parser to observe and drive during recovery
     * @param line shared raw-span adapter
     * @throws NullPointerException if an argument is {@code null}
     */
    ScriptContext(@NotNull final Parser parser, @NotNull final LineContext line) {
        this(parser, line, false);
    }

    /**
     * Creates state that also selects whether the forms of library files are accepted.
     *
     * @param parser parser to observe and drive during recovery
     * @param line shared raw-span adapter
     * @param library whether the forms of library files are accepted
     * @throws NullPointerException if {@code parser} or {@code line} is {@code null}
     * @since 0.2.0
     */
    ScriptContext(@NotNull final Parser parser, @NotNull final LineContext line, final boolean library) {
        this.parser = Objects.requireNonNull(parser, "parser");
        this.line = Objects.requireNonNull(line, "line");
        this.library = library;
    }

    /**
     * Reports whether the declaration forms of library files are accepted.
     *
     * @return {@code true} only while a library file is parsed
     * @since 0.2.0
     */
    boolean library() {
        return this.library;
    }

    /**
     * Starts one script region and builds its bracket match table.
     *
     * @param regionStart inclusive raw token index
     * @param regionEnd exclusive raw token index
     * @throws IllegalArgumentException if the interval is empty, reversed or outside the token input
     * @throws IllegalStateException if another region is active
     */
    void enter(final int regionStart, final int regionEnd) {
        if (this.regionStart >= 0) {
            throw new IllegalStateException("a script region is already active");
        }
        final int size = this.parser.tokens().size();
        if (regionStart < 0 || regionStart >= regionEnd || regionEnd > size) {
            throw new IllegalArgumentException("script region must be a non-empty interval inside the token input: "
                    + regionStart + ".." + regionEnd + " of " + size);
        }
        this.regionStart = regionStart;
        this.regionEnd = regionEnd;
        this.bound = regionEnd;
        this.lastDirective = -2;
        this.reportedAt = -1;
        this.reportedFrom = -1;
        this.otherReports = 0;
        this.openChain = 0;
        this.tooDeepReported = false;
        this.brackets = new ScriptBrackets(this.parser, regionStart, regionEnd, regionEnd == size
                ? (this.parser.tokens().flags(size - 1) & XiniLexer.REGION_END) != 0 : !this.line.isCut(regionEnd));
    }

    /**
     * Drops the active region and its proportional match table.
     *
     * @throws IllegalStateException if no region is active
     */
    void leave() {
        this.requireActive();
        this.brackets = null;
        this.regionStart = -1;
        this.regionEnd = -1;
        this.bound = -1;
        this.reportedAt = -1;
        this.reportedFrom = -1;
        this.otherReports = 0;
        this.openChain = 0;
        this.tooDeepReported = false;
    }

    /**
     * Returns the raw kind at the parser cursor without burning parser fuel.
     *
     * @return current kind, or {@link XiniKind#EOF} at the active bound
     * @throws IllegalStateException if no region is active
     */
    @NotNull
    XiniKind kind() {
        this.requireActive();
        if (this.atBound()) {
            return XiniKind.EOF;
        }
        return this.kindAt(this.parser.currentIndex());
    }

    /**
     * Returns one raw kind without reading beyond the active bound.
     *
     * @param rawIndex raw token index
     * @return indexed kind, or {@link XiniKind#EOF} at or beyond the bound
     * @throws IllegalStateException if no region is active
     */
    @NotNull
    XiniKind kindAt(final int rawIndex) {
        this.requireActive();
        if (rawIndex < 0 || rawIndex >= this.bound || rawIndex >= this.parser.tokens().size()) {
            return XiniKind.EOF;
        }
        final XiniKind kind = XiniKind.of(this.parser.tokens().kind(rawIndex));
        return kind == null ? XiniKind.ERROR_TOKEN : kind;
    }

    /**
     * Returns the source span of one raw token in the active region.
     *
     * @param rawIndex raw token index
     * @return token source span
     * @throws IllegalStateException if no region is active
     */
    @NotNull
    Span span(final int rawIndex) {
        this.requireActive();
        return this.line.span(rawIndex);
    }

    /**
     * Finds the next significant token inside the active bound.
     *
     * @param rawIndex raw token index after which to search
     * @return next significant raw index, or the active bound
     * @throws IllegalStateException if no region is active
     */
    int next(final int rawIndex) {
        this.requireActive();
        final TokenInput tokens = this.parser.tokens();
        for (int candidate = Math.max(rawIndex + 1, this.regionStart); candidate < this.bound; candidate++) {
            this.poll(candidate - rawIndex);
            if (!tokens.kind(candidate).isTrivia()) {
                return candidate;
            }
        }
        return this.bound;
    }

    /**
     * Reports whether the parser cursor has reached the active script boundary.
     *
     * @return {@code true} at EOF or at a raw token index not below the bound
     * @throws IllegalStateException if no region is active
     */
    boolean atBound() {
        this.requireActive();
        return this.parser.atEof() || this.parser.currentIndex() >= this.bound;
    }

    /**
     * Returns the matching bracket index found by the prepass.
     *
     * @param rawIndex raw opener or closer index
     * @return matching raw index, or {@code -1} for an unmatched or out-of-region token
     * @throws IllegalStateException if no region is active
     */
    int closer(final int rawIndex) {
        this.requireActive();
        return this.brackets().partner(rawIndex);
    }

    /**
     * Returns the opening brace at the cursor, or the number of the block that begins there without one.
     *
     * @return raw token index or number that the other methods accept as an opener, or {@code -1} when no block with
     *         an end begins at the cursor
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    int braceAt() {
        return this.atBound() ? -1 : this.braceAt(this.parser.currentIndex());
    }

    /**
     * Returns the opening brace at a token, or the number of the block that begins there without one.
     *
     * @param rawIndex raw token index
     * @return raw token index or number that the other methods accept as an opener, or {@code -1} when no block with
     *         an end begins there
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    int braceAt(final int rawIndex) {
        final int unopened = this.brackets().opener(rawIndex);
        // inside the block, whose end is the bound, the number would begin it a second time
        if (unopened != -1 && this.closer(unopened) < this.bound) {
            return unopened;
        }
        return this.kindAt(rawIndex) == XiniKind.L_BRACE && this.closer(rawIndex) >= 0 ? rawIndex : -1;
    }

    /**
     * Goes behind the opening brace of a block, or reports that it is missing.
     *
     * @param opener result of {@link #braceAt()}
     * @param place where the brace is missing, for example {@link #LINE_END}
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    void openBrace(final int opener, @NotNull final String place) {
        if (opener >= 0) {
            this.parser.bump();
        } else if (~opener < this.parser.currentIndex()) {
            this.reportUnopened(opener);
        } else if (!this.startsLine(~opener)) {
            this.missingBefore("`{`", ~opener, UNOPENED, null, null);
        } else {
            this.expectedBody("`{`", place, UNOPENED, null);
        }
    }

    /**
     * Reports the first block without an opening brace, for a script that is not read.
     *
     * @since 0.2.0
     */
    void reportUnopened() {
        final int opener = this.brackets().firstUnopened();
        if (opener != -1) {
            this.reportUnopened(opener);
        }
    }

    /**
     * Finds the block without its opening brace whose first tokens were read as the end of a condition.
     *
     * @param condition raw index of the first token of the condition
     * @return number of the block for {@link #openBrace(int, String)}, or {@code -1}
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    int blockInCondition(final int condition) {
        final int opener = this.brackets().openerWithin(condition, this.parser.currentIndex());
        return opener != -1 && this.closer(opener) < this.bound ? opener : -1;
    }

    /**
     * Reports one block without an opening brace, wherever the parser stands.
     *
     * @param opener number of the block
     * @since 0.2.0
     */
    private void reportUnopened(final int opener) {
        if (!this.startsLine(~opener)) {
            this.missingBefore("`{`", ~opener, UNOPENED, null, null);
        } else {
            final int before = this.before(~opener);
            this.missing(before, ~opener, "`{`", this.endsFunctionHeader(before) ? FUNCTION_HEADER : LINE_END,
                    UNOPENED, this.missingBrace(before));
        }
    }

    /**
     * Reports a bracket that is missing within a line.
     *
     * @param bracket missing bracket in code marks
     * @param index raw index of the token before which it is missing
     * @param help optional fixed help phrase
     * @param fix optional fix
     * @param payload payload of the error, or {@code null}
     * @since 0.2.0
     */
    private void missingBefore(@NotNull final String bracket, final int index, @Nullable final String help,
                               @Nullable final Suggestion fix, @Nullable final String payload) {
        this.report(ExpectedTexts.missing(bracket, "before this"),
                this.line.span(index), help, fix, payload);
    }

    /**
     * Finds the end of a parameter list that begins at the cursor without its opening bracket.
     *
     * @return raw index of its closing bracket on the same line, or {@code -1}
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    int unopenedParameters() {
        if (this.atBound() || this.startsLine() || this.kind() == XiniKind.L_PAREN) {
            return -1;
        }
        final int start = this.parser.currentIndex();
        int index = start;
        while (index < this.bound && (index == start || !this.startsLine(index))
                && !AFTER_PARAMETERS.contains(this.kindAt(index).kind())
                && (this.kindAt(index) != XiniKind.FN || this.kindAt(index + 1) == XiniKind.L_PAREN)) {
            this.poll(index - start);
            if (this.kindAt(index) == XiniKind.R_PAREN) {
                return this.closer(index) < 0 ? index : -1;
            }
            final boolean functionType = this.kindAt(index) == XiniKind.FN;
            index = this.after(functionType ? index + 1 : index);
            if (functionType && this.kindAt(index) == XiniKind.ARROW) {
                index = this.after(index);
            }
        }
        return -1;
    }

    /**
     * Reports the missing opening bracket of the parameter list that begins at the cursor.
     *
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    void missingParameterOpener() {
        final int first = this.parser.currentIndex();
        final int before = this.before();
        final Span name = this.line.span(before);
        // the bracket stands directly behind the name, so the blank between the two goes
        final boolean blank = first == before + 2 && this.kindAt(before + 1) == XiniKind.WHITESPACE;
        this.missingBefore("`(`", first, null, TextFixes.likely("Add the missing `(`", TextEdit.replace(
                Span.of(name.unit(), name.end(), blank ? this.line.span(first).start() : name.end()), "(")), null);
    }

    /**
     * Offers to write the opening brace behind a token.
     *
     * @param before raw index of the token
     * @return the fix
     * @since 0.2.0
     */
    @NotNull
    private Suggestion missingBrace(final int before) {
        final Span last = this.line.span(before);
        return TextFixes.likely("Add the missing `{`", TextEdit.insert(last.unit(), last.end(), " {"));
    }

    /**
     * Returns the token behind a bracket group or behind a single token.
     *
     * @param rawIndex raw index of any token
     * @return raw index of the first significant token that belongs to neither, or the bound
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    int after(final int rawIndex) {
        final int closer = this.closer(rawIndex);
        if (closer <= rawIndex) {
            return this.next(rawIndex);
        }
        return this.brackets().closes(closer, rawIndex) ? this.next(closer) : Math.min(closer, this.bound);
    }

    /**
     * Leaves a bracket group, and reports its closing bracket when that is missing.
     *
     * <p>The parser stands behind the last part of the group, whose end was the bound.
     *
     * @param previous previous bound returned by {@link #narrow(int)}
     * @param opener raw index of the opening bracket
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    void close(final int previous, final int opener) {
        this.widen(previous);
        final int closer = this.closer(opener);
        if (!this.brackets().closes(closer, opener)) {
            final XiniKind kind = this.line.kindAt(opener);
            // a group with a report of its own, and a text whose quote the lexer misses, need no second one
            if (kind == XiniKind.L_BRACE || kind != XiniKind.TEMPLATE_START && this.reportedFrom < opener) {
                this.missingCloser(opener, this.parser.currentIndex());
            }
        } else if (!this.atBound() && this.parser.currentIndex() == closer) {
            this.parser.bump();
        }
    }

    /**
     * Returns the closing brace of the region when it stands inside the region.
     *
     * @return raw token index, or {@code -1}
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    int regionCloser() {
        return this.brackets().regionCloser();
    }

    /**
     * Reports whether a place is the written closing bracket of an opener.
     *
     * @param closer raw index at which the group ends
     * @param opener raw index of the opening bracket
     * @return {@code false} when the group has no closing bracket
     * @since 0.2.0
     */
    boolean closes(final int closer, final int opener) {
        return this.brackets().closes(closer, opener);
    }

    /**
     * Reports whether a brace block is closed although another one before it is not.
     *
     * @param opener raw index of the opening brace
     * @return whether the missing brace of the region is reported, and is not the one of this block
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    boolean closedAfterRepair(final int opener) {
        return this.brackets().repaired() && this.brackets().closes(this.closer(opener), opener);
    }

    /**
     * Reports whether a parameter list ends before the result type or the body without its closing bracket.
     *
     * @param opener raw index of the token at which the list begins
     * @return whether the token is an opening bracket whose missing partner is reported
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    private boolean unclosedParameters(final int opener) {
        final int end = this.kindAt(opener) == XiniKind.L_PAREN ? this.closer(opener) : -1;
        return end >= 0 && !this.brackets().closes(end, opener) && AFTER_PARAMETERS.contains(this.kindAt(end).kind());
    }

    /**
     * Reports whether a function has its end although the missing bracket of its parameters hid it from the lexer.
     *
     * @param opener raw index of the token at which the parameter list begins
     * @param body raw index of the equals sign or the opening brace of the body, or of a token before it
     * @return whether only the bracket of the parameters is missing
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    boolean closedBehindParameters(final int opener, final int body) {
        if (!this.unclosedParameters(opener)) {
            return false;
        }
        int start = body;
        while (start < this.regionEnd && this.kindAt(start) != XiniKind.L_BRACE
                && this.kindAt(start) != XiniKind.EQUALS) {
            this.poll(start - opener);
            start++;
        }
        return this.kindAt(start) == XiniKind.EQUALS || this.brackets().closes(this.closer(start), start);
    }

    /**
     * Reports the first block without a closing brace in a region that is not parsed further.
     *
     * @param function whether the region ends with the block that it begins with
     * @return whether the closing bracket of the region stands inside it, because such a block took its place
     * @since 0.2.0
     */
    boolean closedInside(final boolean function) {
        final int parameters = this.next(this.parser.currentIndex() - 1);
        if (function && this.unclosedParameters(parameters)) {
            final int body = this.closer(parameters);
            this.missingCloser(parameters, body);
            return this.closedBehindParameters(parameters, body);
        }
        final int unfinished = this.brackets().unfinished();
        if (unfinished < 0) {
            return false;
        }
        this.missingCloser(this.brackets().unfinishedOpener(), unfinished);
        if (!function) {
            return this.regionCloser() >= 0;
        }
        int opener = this.parser.currentIndex();
        while (opener < this.regionEnd && this.kindAt(opener) != XiniKind.L_BRACE) {
            this.poll(opener - this.regionStart);
            opener++;
        }
        return opener < this.regionEnd && this.closedAfterRepair(opener);
    }

    /**
     * Consumes the closing brace of the region when it stands inside the region.
     *
     * <p>A block without its closing brace takes the one of the region, so the region goes on behind it.
     *
     * @return whether the current token was that brace
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    boolean closesRegion() {
        if (this.atBound() || this.parser.currentIndex() != this.brackets().regionCloser()) {
            return false;
        }
        this.parser.bump();
        return true;
    }

    /**
     * Narrows the active bound to a known closer.
     *
     * @param closerIndex raw closer index inside the current bound
     * @return previous exclusive bound for {@link #widen(int)}
     * @throws IllegalArgumentException if the closer is outside the current region
     * @throws IllegalStateException if no region is active
     */
    int narrow(final int closerIndex) {
        this.requireActive();
        if (closerIndex < this.regionStart || closerIndex > this.bound) {
            throw new IllegalArgumentException("closer is outside the active script region: " + closerIndex);
        }
        final int previous = this.bound;
        this.bound = closerIndex;
        return previous;
    }

    /**
     * Restores the immediately enclosing exclusive bound.
     *
     * @param previous previous bound returned by {@link #narrow(int)}
     * @throws IllegalArgumentException if the value does not widen the bound inside the region
     * @throws IllegalStateException if no region is active
     */
    void widen(final int previous) {
        this.requireActive();
        if (previous < this.bound || previous > this.regionEnd) {
            throw new IllegalArgumentException("previous bound does not widen the active region: " + previous);
        }
        this.bound = previous;
    }

    /**
     * Reports whether another guarded recursive level may be opened safely.
     *
     * <p>The depth bound is exclusive on purpose: the parser itself refuses a construct at its own limit with the
     * generic nesting error, and this check refuses one level earlier with the script nesting error.
     *
     * @return {@code true} below the parser depth bound and up to the bracket-free chain bound
     * @throws IllegalStateException if no region is active
     */
    boolean mayNest() {
        this.requireActive();
        return this.parser.depth() < this.parser.options().maxNesting() && this.openChain <= MAX_OPEN_CHAIN;
    }

    /**
     * Returns the bracket-free recursion count.
     *
     * @return current count from zero through the first rejected level
     * @throws IllegalStateException if no region is active
     */
    int openChain() {
        this.requireActive();
        return this.openChain;
    }

    /**
     * Replaces the bracket-free recursion count around one nested rule.
     *
     * @param value non-negative count
     * @throws IllegalArgumentException if {@code value} is negative
     * @throws IllegalStateException if no region is active
     */
    void chain(final int value) {
        this.requireActive();
        if (value < 0) {
            throw new IllegalArgumentException("chain must be non-negative: " + value);
        }
        this.openChain = value;
    }

    /**
     * Reports whether the cursor token already owns a lexer diagnostic.
     *
     * @return {@code true} for malformed, unterminated or error tokens
     * @throws IllegalStateException if no region is active
     */
    boolean flagged() {
        this.requireActive();
        if (this.atBound()) {
            return false;
        }
        final int index = this.parser.currentIndex();
        final int flags = this.parser.tokens().flags(index);
        return (flags & (TokenFlags.MALFORMED | TokenFlags.UNTERMINATED)) != 0
                || this.kindAt(index) == XiniKind.ERROR_TOKEN;
    }

    /**
     * Consumes one identifier name after reporting a reserved spelling at its own parser position.
     *
     * @throws IllegalStateException if no region is active or the cursor is not an identifier
     */
    void name() {
        this.requireActive();
        if (this.kind() != XiniKind.IDENT) {
            throw new IllegalStateException("a script name must start at IDENT");
        }
        this.reportReserved(this.parser.currentIndex());
        this.parser.bump();
    }

    /**
     * Consumes the name of a value, a type or a local, and reports a reserved spelling.
     *
     * <p>A reported word stands in an error node of its own. It names nothing for the checker, which would report the
     * same place again.
     *
     * @throws IllegalStateException if no region is active or the cursor is not an identifier
     * @since 0.2.0
     */
    void usedName() {
        this.requireActive();
        if (this.kind() != XiniKind.IDENT) {
            throw new IllegalStateException("a script name must be an identifier");
        }
        if (this.reportReserved(this.parser.currentIndex())) {
            this.errorToken();
        } else {
            this.parser.bump();
        }
    }

    /**
     * Consumes one token as an error node.
     *
     * @since 0.2.0
     */
    void errorToken() {
        final Marker error = this.parser.open();
        this.parser.bump();
        error.complete(XiniKind.ERROR.kind());
    }

    /**
     * Reports the word at the cursor as one that XINI does not have, and consumes it as the keyword that is meant.
     *
     * @param spelling the word
     * @param meant the keyword that the tree shows in its place
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    void borrowedWord(@NotNull final String spelling, @NotNull final XiniKind meant) {
        this.report(ReservedWords.report(spelling, this.line.span(this.parser.currentIndex())));
        this.parser.bumpRemap(meant.kind());
    }

    /**
     * Finds which of some words a token is.
     *
     * @param index raw index of the token
     * @param words the words
     * @return the word, or {@code null} for another token
     * @since 0.2.0
     */
    @Nullable
    String wordAt(final int index, @NotNull final List<String> words) {
        if (this.kindAt(index) == XiniKind.IDENT) {
            for (final String word : words) {
                if (this.parser.tokens().textEquals(index, word)) {
                    return word;
                }
            }
        }
        return null;
    }

    /**
     * Reports whether the word at the cursor stands directly before another name on its line. No name does that, so
     * the word is meant as a keyword or as a type.
     *
     * @return {@code true} in front of an identifier
     * @since 0.2.0
     */
    boolean beforeName() {
        final int next = this.next(this.parser.currentIndex());
        return this.kindAt(next) == XiniKind.IDENT && !this.startsLine(next);
    }

    /**
     * Reports whether the name at the cursor can only be meant as a keyword that takes a condition or a value.
     *
     * <p>A parenthesis alone could be that of a call, so a block has to follow it.
     *
     * @return {@code true} in front of a value on the same line
     * @since 0.2.0
     */
    boolean beforeValue() {
        final int next = this.next(this.parser.currentIndex());
        if (this.startsLine(next)) {
            return false;
        }
        return switch (this.kindAt(next)) {
            case IDENT, SELF, SUPER, ROOT, TRUE, FALSE, BANG, LET, INT_LITERAL, FLOAT_LITERAL, STRING -> true;
            case L_PAREN -> this.closer(next) >= 0 && this.kindAt(this.after(next)) == XiniKind.L_BRACE;
            default -> false;
        };
    }

    /**
     * Consumes one identifier or keyword name that may denote a preprocessor symbol.
     *
     * @throws IllegalStateException if no region is active or the cursor is not a word token
     */
    void exemptName() {
        this.requireActive();
        final XiniKind kind = this.kind();
        if (kind != XiniKind.IDENT && !XiniKindSets.SCRIPT_KEYWORDS.contains(kind.kind())) {
            throw new IllegalStateException("an exempt script name must be an identifier or keyword");
        }
        this.parser.bump();
    }

    /**
     * Reports a reserved identifier spelling without consuming it.
     *
     * @param rawIndex raw identifier index at the current parser position
     * @return {@code true} when a diagnostic was submitted
     * @throws IllegalStateException if no region is active
     */
    boolean reportReserved(final int rawIndex) {
        this.requireActive();
        final TokenInput tokens = this.parser.tokens();
        final int classification = ReservedWords.classify(tokens, rawIndex, this.line.versionOneOne());
        if (classification == ReservedWords.NONE
                || (tokens.flags(rawIndex) & (TokenFlags.MALFORMED | TokenFlags.UNTERMINATED)) != 0) {
            return false;
        }
        final String spelling = ReservedWords.spelling(tokens, rawIndex);
        final Suggestion fix = this.quotedSegmentFix(rawIndex, spelling);
        if (classification == ReservedWords.LATER) {
            final Diagnostic.Builder later = Diagnostic.builder(XiniScriptSyntaxCodes.RESERVED_FOR_LATER,
                            XiniScriptSyntaxCodes.RESERVED_FOR_LATER.message(Arg.code("word", spelling)))
                    .label(Label.primary(this.line.span(rawIndex)))
                    .help(this.quotedSegmentHelp(rawIndex, spelling));
            if (fix != null) {
                final Diagnostic.Builder _ = later.suggest(fix);
            }
            this.report(later.build());
        } else {
            final Diagnostic guiding = ReservedWords.report(spelling, this.line.span(rawIndex));
            final String quoted = this.quotedSegment(rawIndex, spelling);
            this.report(quoted == null ? guiding : guiding.toBuilder().help(quoted).suggest(fix).build());
        }
        return true;
    }

    /**
     * Builds the repair guidance for a reserved spelling, naming the quoted form when it follows a dotted receiver.
     *
     * @param rawIndex raw index of the reserved word
     * @param spelling the reserved spelling
     * @return help text
     */
    @NotNull
    private String quotedSegmentHelp(final int rawIndex, @NotNull final String spelling) {
        final String quoted = this.quotedSegment(rawIndex, spelling);
        return quoted != null ? quoted : GENERAL_QUOTED_SEGMENT_HELP;
    }

    /**
     * Names the quoted form of a word that is not a name where it ends a dotted path, such as {@code self.on}.
     *
     * <p>The path is repeated as written, segment by segment, and only while every segment before the word is a plain
     * word joined to its dot. A number, {@code true}, {@code false} or a path continued by {@code ::} or by a dot
     * that stands apart is no such path, because the help would name something that the file does not say. A key named
     * like a reserved word is reached through the quoted segment, so the help shows {@code write self."on"}. The path
     * never holds a value, only names.
     *
     * @param rawIndex raw index of the word
     * @param spelling the word as written
     * @return the help, or {@code null} when the word does not end a plain dotted path
     * @throws NullPointerException if {@code spelling} is {@code null}
     * @since 0.2.0
     */
    @Nullable
    String quotedSegment(final int rawIndex, @NotNull final String spelling) {
        Objects.requireNonNull(spelling, "spelling");
        final TokenInput tokens = this.parser.tokens();
        final StringBuilder receiver = new StringBuilder();
        int dot = rawIndex - 1;
        while (dot >= 1 && tokens.textEquals(dot, ".")
                && (tokens.flags(dot) & TokenFlags.JOINT_WITH_NEXT) != 0) {
            final String segment = tokens.text(dot - 1).toString();
            if (!isPathWord(segment)) {
                return null;
            }
            receiver.insert(0, receiver.length() == 0 ? segment : segment + ".");
            dot -= 2;
        }
        if (dot >= 0 && (tokens.textEquals(dot, ".") || tokens.textEquals(dot, "::"))) {
            return null;
        }
        return receiver.length() > 0 ? "write " + receiver + ".\"" + spelling + "\"" : null;
    }

    /**
     * Builds the change that puts a reserved word after a dot in quotes, where the dotted path allows it.
     *
     * @param rawIndex raw index of the reserved word
     * @param spelling reserved spelling
     * @return the change, or {@code null} unless the path starts at {@code self} or {@code root} and
     * {@link #quotedSegment(int, String)} names a quoted form or the word follows a quoted segment
     * @throws NullPointerException if {@code spelling} is {@code null}
     * @since 0.2.0
     */
    @Nullable
    Suggestion quotedSegmentFix(final int rawIndex, @NotNull final String spelling) {
        final String quoted = "\"" + spelling + "\"";
        final TokenInput tokens = this.parser.tokens();
        // after a quoted segment the path is not repeated in the help, but the word is quoted the same way
        final boolean afterQuoted = rawIndex >= 2 && tokens.textEquals(rawIndex - 1, ".")
                && tokens.text(rawIndex - 2).toString().endsWith("\"");
        // only on a path of keys does the quoted word mean what was written; a value has no key of that name
        int start = rawIndex;
        while (start >= 2 && tokens.textEquals(start - 1, ".")) {
            start -= 2;
        }
        if (!tokens.textEquals(start, "self") && !tokens.textEquals(start, "root")) {
            return null;
        }
        return this.quotedSegment(rawIndex, spelling) == null && !afterQuoted ? null
                : TextFixes.likely("Change to `" + quoted + "`",
                        TextEdit.replace(this.line.span(rawIndex), quoted));
    }

    /**
     * Tells whether a token can be a segment of a dotted path: a name or keyword, not a number or a truth value.
     *
     * @param segment token text
     * @return {@code true} for a word that starts with a letter or an underscore and is no truth value
     * @since 0.2.0
     */
    private static boolean isPathWord(@NotNull final String segment) {
        return !segment.isEmpty() && !Character.isDigit(segment.charAt(0))
                && !"true".equals(segment) && !"false".equals(segment)
                && segment.chars().allMatch(character -> Character.isLetterOrDigit(character) || character == '_');
    }

    /**
     * Reports a boolean operator that stands directly after the scrutinee of a pattern-binding condition.
     *
     * <p>The form is reserved for a later language version, so the matched value of a pattern-binding condition is
     * parenthesised when it uses {@code &&} or {@code ||}.
     *
     * @param rawIndex raw index of the operator token at the current parser position
     * @param spelling the operator spelling
     * @throws NullPointerException if {@code spelling} is {@code null}
     * @throws IllegalStateException if no region is active
     */
    void reportReservedScrutineeOperator(final int rawIndex, @NotNull final String spelling) {
        Objects.requireNonNull(spelling, "spelling");
        this.requireActive();
        this.report(Diagnostic.builder(XiniScriptSyntaxCodes.RESERVED_FOR_LATER,
                        XiniScriptSyntaxCodes.RESERVED_FOR_LATER.message(Arg.code("word", spelling)))
                .label(Label.primary(this.line.span(rawIndex)))
                .help("put the value in parentheses: `if let P = (a " + spelling + " b)`")
                .build());
    }

    /**
     * Reports a fixed expected-syntax mismatch without retaining source text.
     *
     * @param expected fixed description of the required construct
     * @param help optional repair guidance
     * @throws NullPointerException if {@code expected} is {@code null}
     * @throws IllegalStateException if no region is active
     */
    void expected(@NotNull final String expected, @Nullable final String help) {
        this.expected(expected, help, null);
    }

    /**
     * Reports a fixed expected-syntax mismatch that one change repairs.
     *
     * @param expected fixed description of the required construct
     * @param help optional repair guidance
     * @param fix the change that the guidance describes, or {@code null}
     * @throws NullPointerException if {@code expected} is {@code null}
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    void expected(@NotNull final String expected, @Nullable final String help, @Nullable final Suggestion fix) {
        Objects.requireNonNull(expected, "expected");
        this.requireActive();
        final int before = this.startsLine() ? this.before() : -1;
        if (before >= 0 && !BEFORE_ELEMENTS.contains(this.parser.tokens().kind(before)) && !this.wrongMark(expected)) {
            this.missing(before, this.parser.currentIndex(), expected, LINE_END, help, fix);
        } else {
            this.unexpected(expected, help, fix);
        }
    }

    /**
     * Reports a body that is missing or lacks its opening brace.
     *
     * @param expected fixed grammar phrase for a body that is missing in the middle of a line
     * @param place where the brace is missing when the line ends there, for example {@link #LINE_END}
     * @param help optional repair guidance
     * @param body the smallest body, or {@code null} when the current token looks like the inside of the body
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    void expectedBody(@NotNull final String expected, @NotNull final String place, @Nullable final String help,
                      @Nullable final String body) {
        final int before = this.startsLine() ? this.before() : -1;
        if (before < 0 || BEFORE_ELEMENTS.contains(this.parser.tokens().kind(before)) || this.wrongMark("`{`")) {
            this.unexpected(expected, help, null);
            return;
        }
        final Span last = this.line.span(before);
        this.missing(before, this.parser.currentIndex(), "`{`", place, help, body == null
                ? this.missingBrace(before)
                : TextFixes.likely("Add a body", TextEdit.insert(last.unit(), last.end(), " " + body)));
    }

    /**
     * Reports a missing semicolon, with a fix when the item or statement before it ends an earlier line.
     *
     * @param expected fixed grammar phrase
     * @param help optional fixed help phrase
     * @param begins whether the current token can only begin the next item or statement
     * @throws NullPointerException if {@code expected} is {@code null}
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    void expectedSemicolon(@NotNull final String expected, @Nullable final String help, final boolean begins) {
        final int before = this.startsLine() ? this.before() : -1;
        if (before < 0 || this.wrongMark(expected)) {
            this.expected(expected, help, null);
            return;
        }
        final Span last = this.line.span(before);
        final TextEdit edit = TextEdit.insert(last.unit(), last.end(), ";");
        final int reported = this.otherReports;
        // before a name an operator can be missing instead, and a text without its end has swallowed the semicolon
        final boolean sure = begins && reported == 0 && (this.atBound() || this.kind() != XiniKind.IDENT)
                && (this.parser.tokens().flags(before) & TokenFlags.UNTERMINATED) == 0;
        this.expected(expected, help, sure ? TextFixes.certain("Add the missing `;`", edit)
                : TextFixes.likely("Add the missing `;`", edit));
        // a second forgotten semicolon makes the first fix no less sure
        this.otherReports = reported;
    }

    /**
     * Reports the current token as something that cannot stand here.
     *
     * @param expected fixed grammar phrase
     * @param help optional fixed help phrase
     * @param fix optional fix
     * @throws NullPointerException if {@code expected} is {@code null}
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    void unexpected(@NotNull final String expected, @Nullable final String help, @Nullable final Suggestion fix) {
        final boolean ended = this.atBound();
        this.reportExpected(expected, this.found(),
                ended ? this.parser.insertionSpan() : this.line.span(this.parser.currentIndex()), help, fix);
    }

    /**
     * Names what stands at the cursor.
     *
     * @return display name of the token, also of a bracket that closes the current group, or the end of the script
     * @since 0.2.0
     */
    @NotNull
    private String found() {
        return this.parser.atEof() || this.parser.currentIndex() >= this.regionEnd ? "the end of the script"
                : this.line.kindAt(this.parser.currentIndex()).kind().display();
    }

    /**
     * Reports whether a wrong mark stands at the cursor in place of an expected one.
     *
     * @param expected fixed grammar phrase
     * @return whether adding the expected mark before it would repair nothing
     * @since 0.2.0
     */
    private boolean wrongMark(@NotNull final String expected) {
        return ExpectedTexts.wrongMark(expected, this.found());
    }

    /**
     * Reports something that is missing at the end of an earlier line, behind the last token before the current one.
     *
     * @param before raw index of that token
     * @param index raw index of the token at which it was noticed
     * @param expected fixed grammar phrase
     * @param place where it is missing
     * @param help optional fixed help phrase
     * @param fix optional fix
     * @since 0.2.0
     */
    private void missing(final int before,
                         final int index,
                         @NotNull final String expected,
                         @NotNull final String place,
                         @Nullable final String help,
                         @Nullable final Suggestion fix) {
        final TokenInput tokens = this.parser.tokens();
        final int end = tokens.end(before);
        final CharSequence text = tokens.text(before);
        // an empty place would show nothing in an editor, so the last character stands for it
        final int width = text.length() > 1 && Character.isLowSurrogate(text.charAt(text.length() - 1)) ? 2 : 1;
        this.report(ExpectedTexts.missing(expected, place),
                Span.of(tokens.unitId(before), end - width, end), help, fix,
                MissingPieces.forgotten(end - width, width, index < tokens.size() ? tokens.start(index) : end,
                        index >= this.bound ? end : tokens.start(index)));
    }

    /**
     * Reports a missing closing bracket where its group ends.
     *
     * <p>The place is behind the last token before it when the group ends with a line, and the token that is not part
     * of the group otherwise.
     *
     * @param opener raw index of the opening bracket
     * @param index raw index of the token before which the group ends
     * @since 0.2.0
     */
    private void missingCloser(final int opener, final int index) {
        final XiniKind kind = this.line.kindAt(opener);
        final String help = kind == XiniKind.L_BRACE ? "the block that began with `{` ends here" : null;
        final int before = this.startsLine(index) ? this.before(index) : -1;
        final TokenInput tokens = this.parser.tokens();
        if (index < tokens.size() && AFTER_PARAMETERS.contains(tokens.kind(index)) && this.opensParameters(opener)) {
            // a line that ends behind the bracket would end the header, so the bracket stands on the line of the token
            final Span place = this.line.span(before >= 0 ? index : this.before(index));
            this.missingBefore("`)`", index, help, TextFixes.likely("Add the missing `)`", before >= 0
                    ? TextEdit.insert(place.unit(), place.start(), ") ")
                    : TextEdit.insert(place.unit(), place.end(), ")")), this.lastDirective() < index ? null
                    // the open bracket reaches into another conditional branch, where the form ends
                    : MissingPieces.noticedBehind(tokens.end(this.before(this.regionEnd)) - tokens.start(index)));
        } else if (before >= 0) {
            this.missing(before, index, closerOf(kind), LINE_END, help, this.line.missingEnd(opener, before));
        } else if (index < tokens.size()) {
            this.reportExpected(closerOf(kind), this.line.kindAt(index).kind().display(), this.line.span(index), help,
                    null);
        }
    }

    /**
     * Finds the last conditional directive that an open bracket drew into the region.
     *
     * @return raw token index, or {@code -1} when the region has none
     * @since 0.2.0
     */
    private int lastDirective() {
        if (this.lastDirective == -2) {
            this.lastDirective = -1;
            final TokenInput tokens = this.parser.tokens();
            for (int index = this.regionStart; index < this.regionEnd; index++) {
                this.poll(index - this.regionStart);
                if (this.line.kindAt(index) == XiniKind.ERROR_TOKEN) {
                    final CharSequence text = tokens.text(index);
                    if (text.charAt(0) == '#'
                            && DirectiveNames.isConditional(DirectiveNames.recognize(text, 0, text.length()))) {
                        this.lastDirective = index;
                    }
                }
            }
        }
        return this.lastDirective;
    }

    /**
     * Reports whether a line ends with the header of a function.
     *
     * @param last raw index of the last token of the line
     * @return whether the keyword stands on the line and no body begins behind it
     * @since 0.2.0
     */
    private boolean endsFunctionHeader(final int last) {
        for (int index = last; index >= 0; index--) {
            this.poll(last - index);
            final XiniKind kind = this.line.kindAt(index);
            if (kind == XiniKind.FN || kind == XiniKind.KW_FN) {
                return true;
            }
            if (kind == XiniKind.L_BRACE || kind == XiniKind.EQUALS || kind == XiniKind.NEWLINE) {
                return false;
            }
        }
        return false;
    }

    /**
     * Reports whether a bracket opens the parameter list of a declared function.
     *
     * @param opener raw index of the opening bracket
     * @return whether the keyword and a name stand before it
     * @since 0.2.0
     */
    private boolean opensParameters(final int opener) {
        final int name = this.line.kindAt(opener) == XiniKind.L_PAREN ? this.before(opener) : -1;
        final int keyword = name < 0 || this.line.kindAt(name) != XiniKind.IDENT ? -1 : this.before(name);
        return keyword >= 0
                && (this.line.kindAt(keyword) == XiniKind.FN || this.line.kindAt(keyword) == XiniKind.KW_FN);
    }

    /**
     * Returns the closing bracket of an opener as a message shows it.
     *
     * @param opener kind of the opening bracket
     * @return closing bracket in code marks
     * @since 0.2.0
     */
    @NotNull
    private static String closerOf(@NotNull final XiniKind opener) {
        return switch (opener) {
            case L_PAREN -> "`)`";
            case L_BRACKET -> "`]`";
            default -> "`}`";
        };
    }

    /**
     * Reports whether the current token stands on a later line than the token before it.
     *
     * @return {@code true} when a line ends between the two
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    boolean startsLine() {
        this.requireActive();
        return this.startsLine(this.parser.currentIndex());
    }

    /**
     * Reports whether a line break stands between a place and the token before it.
     *
     * @param place raw index of the place
     * @return whether only trivia with a line break precedes it
     * @since 0.2.0
     */
    boolean startsLine(final int place) {
        final TokenInput tokens = this.parser.tokens();
        final int current = Math.min(place, tokens.size());
        for (int index = current - 1; index >= 0 && tokens.kind(index).isTrivia(); index--) {
            this.poll(current - index);
            if (XiniKind.NEWLINE.kind().equals(tokens.kind(index))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Finds the last significant token before the current one.
     *
     * @return raw token index, or {@code -1} at the start of the file
     * @since 0.2.0
     */
    private int before() {
        return this.before(this.parser.currentIndex());
    }

    /**
     * Finds the last token before a place that is no trivia.
     *
     * @param place raw index of the place
     * @return raw token index, or {@code -1}
     * @since 0.2.0
     */
    private int before(final int place) {
        final TokenInput tokens = this.parser.tokens();
        final int current = Math.min(place, tokens.size());
        int index = current - 1;
        while (index >= 0 && tokens.kind(index).isTrivia()) {
            this.poll(current - index);
            index--;
        }
        return index;
    }

    /**
     * Reports a wrong piece of syntax.
     *
     * @param expected fixed grammar phrase
     * @param found what stands there instead
     * @param place marked text
     * @param help optional fixed help phrase
     * @param fix optional fix
     * @since 0.2.0
     */
    private void reportExpected(@NotNull final String expected,
                                @NotNull final String found,
                                @NotNull final Span place,
                                @Nullable final String help,
                                @Nullable final Suggestion fix) {
        this.report(ExpectedTexts.expected(XiniScriptSyntaxCodes.EXPECTED_SYNTAX, expected, found), place, help, fix,
                null);
    }

    /**
     * Reports one missing or wrong piece of syntax.
     *
     * @param message what is wrong
     * @param place marked text
     * @param help optional fixed help phrase
     * @param fix optional fix
     * @param noticed payload that says where it was noticed, or {@code null} when that is the marked text
     * @since 0.2.0
     */
    @SuppressWarnings("CheckReturnValue")
    private void report(@NotNull final Message message,
                        @NotNull final Span place,
                        @Nullable final String help,
                        @Nullable final Suggestion fix,
                        @Nullable final String noticed) {
        this.requireActive();
        if (this.flagged() || this.line.truncatedAtBoundary()) {
            return;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptSyntaxCodes.EXPECTED_SYNTAX, message)
                .payload(noticed)
                .label(Label.primary(place));
        if (help != null) {
            builder.help(help);
        }
        if (fix != null) {
            builder.suggest(fix);
        }
        this.report(builder.build());
    }

    /**
     * Submits at most one script diagnostic at a parser position.
     *
     * @param diagnostic complete source-text-free diagnostic
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     * @throws IllegalStateException if no region is active
     */
    void report(@NotNull final Diagnostic diagnostic) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        this.requireActive();
        if (this.parser.atEof() ? this.regionEnd == this.parser.tokens().size()
                : this.parser.currentIndex() >= this.regionEnd && this.line.formEnded()) {
            return;
        }
        final int position = this.parser.position();
        if (position == this.reportedAt) {
            return;
        }
        this.reportedAt = position;
        this.reportedFrom = this.parser.currentIndex();
        this.otherReports++;
        this.parser.report(diagnostic);
    }

    /**
     * Reports the one nesting diagnostic permitted for the active body.
     *
     * @param rawIndex token that introduced the refused nesting
     * @param chain whether the fixed bracket-free chain bound was reached
     * @throws IllegalStateException if no region is active
     */
    void tooDeep(final int rawIndex, final boolean chain) {
        this.requireActive();
        if (this.tooDeepReported) {
            return;
        }
        this.tooDeepReported = true;
        final int limit = chain ? MAX_OPEN_CHAIN : this.parser.options().maxNesting();
        final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptSyntaxCodes.SCRIPT_TOO_DEEP,
                        XiniScriptSyntaxCodes.SCRIPT_TOO_DEEP.message(Arg.number("limit", limit)))
                .label(Label.primary(this.line.span(rawIndex)))
                .help(chain ? "wrap the inner expression in parentheses"
                        : "raise it with `SyntaxLimits.withMaxNesting(int)`");
        this.report(builder.build());
    }

    /**
     * Wraps every significant token before a raw target index in one recovery node.
     *
     * @param rawIndex exclusive raw target, clamped to the active bound
     * @throws IllegalStateException if no region is active
     */
    void skipTo(final int rawIndex) {
        this.requireActive();
        final int target = Math.min(Math.max(rawIndex, this.regionStart), this.bound);
        if (this.atBound() || this.parser.currentIndex() >= target) {
            return;
        }
        final Marker error = this.parser.open();
        int distance = 0;
        while (!this.atBound() && this.parser.currentIndex() < target) {
            this.poll(distance);
            this.parser.bump();
            distance++;
        }
        error.complete(XiniKind.ERROR.kind());
    }

    /**
     * Polls parser cancellation at the fixed proportional interval.
     *
     * @param distance non-negative work distance from a scan's start
     */
    void poll(final int distance) {
        if (distance >= 0 && distance % POLL_INTERVAL == 0) {
            this.parser.options().cancellation().checkCancelled();
        }
    }

    /**
     * Returns the partners of the active region.
     *
     * @return brackets of the region
     * @throws IllegalStateException if no region is active
     * @since 0.2.0
     */
    @NotNull
    private ScriptBrackets brackets() {
        if (this.brackets == null) {
            throw new IllegalStateException("no script region is active");
        }
        return this.brackets;
    }

    /**
     * Requires an active region before any bound-sensitive operation.
     *
     * @throws IllegalStateException if no region is active
     */
    private void requireActive() {
        if (this.regionStart < 0) {
            throw new IllegalStateException("no script region is active");
        }
    }
}
