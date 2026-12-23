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
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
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
     */
    private final boolean library;

    /**
     * Matching raw token indexes relative to {@link #regionStart}, or {@code -1}.
     */
    @NotNull
    private int[] matches = new int[0];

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
     * Parser position at which the most recent script diagnostic was submitted.
     */
    private int reportedAt = -1;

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
        this.reportedAt = -1;
        this.openChain = 0;
        this.tooDeepReported = false;
        this.matches = new int[regionEnd - regionStart];
        Arrays.fill(this.matches, -1);
        this.buildMatches();
    }

    /**
     * Drops the active region and its proportional match table.
     *
     * @throws IllegalStateException if no region is active
     */
    void leave() {
        this.requireActive();
        this.matches = new int[0];
        this.regionStart = -1;
        this.regionEnd = -1;
        this.bound = -1;
        this.reportedAt = -1;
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
        if (rawIndex < this.regionStart || rawIndex >= this.regionEnd) {
            return -1;
        }
        return this.matches[rawIndex - this.regionStart];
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
        if (closerIndex < this.regionStart || closerIndex >= this.bound) {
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
        if (previous <= this.bound || previous > this.regionEnd) {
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
        final int classification = ReservedWords.classify(tokens, rawIndex);
        if (classification == ReservedWords.NONE
                || (tokens.flags(rawIndex) & (TokenFlags.MALFORMED | TokenFlags.UNTERMINATED)) != 0) {
            return false;
        }
        final String spelling = ReservedWords.spelling(tokens, rawIndex);
        final Diagnostic.Builder builder;
        if (classification == ReservedWords.LATER) {
            builder = Diagnostic.builder(XiniScriptSyntaxCodes.RESERVED_FOR_LATER,
                            XiniScriptSyntaxCodes.RESERVED_FOR_LATER.message(Arg.code("word", spelling)))
                    .label(Label.primary(this.line.span(rawIndex)))
                    .help(this.quotedSegmentHelp(tokens, rawIndex, spelling));
        } else {
            final String help = ReservedWords.help(spelling);
            builder = Diagnostic.builder(XiniScriptSyntaxCodes.NOT_PART_OF_XINI,
                            XiniScriptSyntaxCodes.NOT_PART_OF_XINI.message(
                                    Arg.code("word", spelling), Arg.text("help", help)))
                    .label(Label.primary(this.line.span(rawIndex)))
                    .help(help);
        }
        this.report(builder.build());
        return true;
    }

    /**
     * Builds the repair guidance for a reserved spelling, naming the quoted form when it follows a dotted receiver.
     *
     * @param tokens token input
     * @param rawIndex raw index of the reserved word
     * @param spelling the reserved spelling
     * @return help text
     */
    @NotNull
    private String quotedSegmentHelp(@NotNull final TokenInput tokens, final int rawIndex,
                                     @NotNull final String spelling) {
        final StringBuilder receiver = new StringBuilder();
        int dot = rawIndex - 1;
        while (dot >= 1 && tokens.textEquals(dot, ".")
                && (tokens.flags(dot) & TokenFlags.JOINT_WITH_NEXT) != 0) {
            final String segment = tokens.text(dot - 1).toString();
            if (segment.isEmpty() || !segment.chars().allMatch(
                    character -> Character.isLetterOrDigit(character) || character == '_')) {
                return "write a different name, or a quoted segment for a key";
            }
            receiver.insert(0, receiver.length() == 0 ? segment : segment + ".");
            dot -= 2;
        }
        if (receiver.length() > 0) {
            return "write " + receiver + ".\"" + spelling + "\"";
        }
        return "write a different name, or a quoted segment for a key";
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
     */
    @SuppressWarnings("CheckReturnValue")
    void expected(@NotNull final String expected, @Nullable final String help, @Nullable final Suggestion fix) {
        Objects.requireNonNull(expected, "expected");
        this.requireActive();
        if (this.flagged() || this.line.truncatedAtBoundary()) {
            return;
        }
        final boolean ended = this.atBound();
        final String found = ended ? "the end of the script" : this.kind().kind().display();
        final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptSyntaxCodes.EXPECTED_SYNTAX,
                        XiniScriptSyntaxCodes.EXPECTED_SYNTAX.message(
                                Arg.text("expected", expected), Arg.text("found", found)))
                .label(Label.primary(ended ? this.parser.insertionSpan() : this.line.span(this.parser.currentIndex())));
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
        if (this.parser.atEof() && this.regionEnd == this.parser.tokens().size()) {
            return;
        }
        final int position = this.parser.position();
        if (position == this.reportedAt) {
            return;
        }
        this.reportedAt = position;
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
     * Builds the bracket table with an explicit stack and family counters.
     */
    private void buildMatches() {
        final TokenInput tokens = this.parser.tokens();
        final int[] stack = new int[this.regionEnd - this.regionStart];
        final int[] counters = new int[5];
        int top = 0;
        for (int index = this.regionStart; index < this.regionEnd; index++) {
            this.poll(index - this.regionStart);
            if (tokens.kind(index).isTrivia()) {
                continue;
            }
            final int opener = openerFamily(this.rawKind(index));
            if (opener >= 0) {
                stack[top] = index;
                top++;
                counters[opener]++;
                continue;
            }
            final int closer = closerFamily(this.rawKind(index));
            if (closer < 0 || counters[closer] == 0) {
                continue;
            }
            int popped = 0;
            while (top > 0) {
                top--;
                popped++;
                this.poll(popped);
                final int opening = stack[top];
                final int family = openerFamily(this.rawKind(opening));
                counters[family]--;
                if (family == closer) {
                    this.matches[opening - this.regionStart] = index;
                    this.matches[index - this.regionStart] = opening;
                    break;
                }
            }
        }
    }

    /**
     * Maps a raw input kind to the XINI declaration without applying the active bound.
     *
     * @param index raw token index
     * @return declaration constant or the error-token fallback
     */
    @NotNull
    private XiniKind rawKind(final int index) {
        final XiniKind kind = XiniKind.of(this.parser.tokens().kind(index));
        return kind == null ? XiniKind.ERROR_TOKEN : kind;
    }

    /**
     * Maps a bracket opener to its local family number.
     *
     * @param kind raw declaration kind
     * @return family from zero through four, or {@code -1}
     */
    private static int openerFamily(@NotNull final XiniKind kind) {
        return switch (kind) {
            case L_PAREN -> 0;
            case L_BRACKET -> 1;
            case L_BRACE -> 2;
            case INTERPOLATION_OPEN -> 3;
            case TEMPLATE_START -> 4;
            default -> -1;
        };
    }

    /**
     * Maps a bracket closer to its local family number.
     *
     * @param kind raw declaration kind
     * @return family from zero through four, or {@code -1}
     */
    private static int closerFamily(@NotNull final XiniKind kind) {
        return switch (kind) {
            case R_PAREN -> 0;
            case R_BRACKET -> 1;
            case R_BRACE -> 2;
            case INTERPOLATION_CLOSE -> 3;
            case TEMPLATE_END -> 4;
            default -> -1;
        };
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
