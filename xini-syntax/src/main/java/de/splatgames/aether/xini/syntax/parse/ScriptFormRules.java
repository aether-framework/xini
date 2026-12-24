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
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import de.splatgames.aether.xini.syntax.lex.XiniLexer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Builds syntax nodes around lexer-delimited script forms.
 *
 * <p>The lexer owns every delimiter decision and marks the ending token. Public parsing preserves the flat token
 * sequence under one {@code SCRIPT_BODY}; a package-private seam may instead structure computed-value bodies while
 * retaining the same tokens. Named script items stay opaque. Raw scans poll cancellation every 1,024 tokens and consume
 * each token at most once per form.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptFormRules extends ParserBase<XiniKind> {

    /**
     * Number of raw tokens between cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Shared line and diagnostic state.
     */
    @NotNull
    private final LineContext line;

    /**
     * Structured expression rules, or {@code null} while script bodies remain opaque.
     */
    @Nullable
    private ExpressionRules expressions;

    /**
     * Structured statement and declaration rules, or {@code null} while bodies remain opaque.
     */
    @Nullable
    private ScriptRules items;

    /**
     * Creates script-form rules over one event parser.
     *
     * @param parser parser to drive
     * @param line shared line state
     * @throws NullPointerException if an argument is {@code null}
     */
    ScriptFormRules(@NotNull final Parser parser, @NotNull final LineContext line) {
        super(parser, XiniKind.KINDS);
        this.line = Objects.requireNonNull(line, "line");
    }

    /**
     * Enables structured parsing for computed values and named script-item bodies.
     *
     * <p>The hand-off is package-private. Public callers opt in through parse options, whose default retains the
     * token-preserving opaque form.
     *
     * @param rules expression rules bound to the same parser
     * @throws NullPointerException if {@code rules} is {@code null}
     * @throws IllegalStateException if structured parsing was already enabled
     */
    void structure(@NotNull final ExpressionRules rules) {
        if (this.expressions != null) {
            throw new IllegalStateException("structured script parsing is already enabled");
        }
        this.expressions = Objects.requireNonNull(rules, "rules");
        this.items = rules.items();
    }

    /**
     * Finds the first script-item keyword on the current physical line.
     *
     * @return raw token index of the keyword, or {@code -1} when absent
     */
    int itemKeywordOnLine() {
        final TokenInput tokens = this.parser().tokens();
        final int start = this.line.index();
        for (int index = start; index < tokens.size(); index++) {
            if ((index - start) % POLL_INTERVAL == 0) {
                this.parser().options().cancellation().checkCancelled();
            }
            final XiniKind kind = this.line.kindAt(index);
            if (kind == XiniKind.NEWLINE) {
                return -1;
            }
            if (kind == XiniKind.KW_FN || kind == XiniKind.KW_CHECK || kind == XiniKind.KW_SCRIPT) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Parses one item whose contextual keyword is at the cursor.
     *
     * @param item open outer item marker owned by the caller
     * @param keyword raw index of the item keyword
     * @throws NullPointerException if {@code item} is {@code null}
     */
    void item(@NotNull final Marker item, final int keyword) {
        Objects.requireNonNull(item, "item");
        final XiniKind itemKind = this.current();
        this.bump();
        boolean ended = this.regionEnded(keyword, this.parser().currentIndex());
        if (itemKind == XiniKind.KW_FN || itemKind == XiniKind.KW_CHECK) {
            if (!ended && !this.line.formEnded() && this.current() == XiniKind.IDENT) {
                final int name = this.parser().currentIndex();
                if (this.expressions != null) {
                    this.reportReservedName(name);
                }
                this.bump();
                ended = this.regionEnded(name, this.parser().currentIndex());
            } else if (!ended) {
                this.line.reportExpected("a name");
            }
        }

        if (itemKind == XiniKind.KW_SCRIPT && !ended && !this.line.formEnded()
                && this.current() == XiniKind.L_BRACE) {
            final int opening = this.parser().currentIndex();
            this.bump();
            ended = this.regionEnded(opening, this.parser().currentIndex());
        } else if (itemKind == XiniKind.KW_SCRIPT && !ended && !this.line.formEnded()) {
            this.missingScriptBrace(keyword);
        }
        final Marker body = this.open();
        if (this.expressions == null) {
            ended = this.opaqueItem(itemKind, keyword, ended);
        } else {
            ended = this.structuredItem(itemKind, keyword, ended);
        }
        this.complete(body, XiniKind.SCRIPT_BODY);
        if (itemKind == XiniKind.KW_SCRIPT && ended && !this.line.formEnded()
                && this.flagged(this.parser().currentIndex())) {
            this.bump();
        }
        if (!ended) {
            this.reportUnterminated(keyword);
        }
    }

    /**
     * Retains one item body with its established opaque shape.
     *
     * @param itemKind section-level item kind
     * @param keyword raw keyword index used for cancellation distance
     * @param initiallyEnded whether the consumed head already carried the ending flag
     * @return whether an ending flag was found
     */
    private boolean opaqueItem(@NotNull final XiniKind itemKind,
                               final int keyword,
                               final boolean initiallyEnded) {
        boolean ended = initiallyEnded;
        if (!ended && !this.line.formEnded()) {
            final int encoded = this.structuredRegionEnd(keyword, itemKind == XiniKind.KW_SCRIPT);
            ended = encoded < 0 && this.closedInside(~encoded, itemKind == XiniKind.KW_FN);
            if (ended) {
                while (!this.line.formEnded()) {
                    this.bump();
                }
                return true;
            }
            if (encoded >= 0) {
                this.reportUnopened(encoded);
            }
        }
        if (itemKind == XiniKind.KW_SCRIPT) {
            while (!ended && !this.line.formEnded()) {
                final int index = this.parser().currentIndex();
                if (this.flagged(index)) {
                    ended = true;
                    break;
                }
                this.bump();
                ended = this.regionEnded(index, this.parser().currentIndex());
                this.poll(index - keyword);
            }
        } else {
            while (!ended && !this.line.formEnded()) {
                final int index = this.parser().currentIndex();
                this.bump();
                ended = this.flagged(index) || this.regionEnded(index, this.parser().currentIndex());
                this.poll(index - keyword);
            }
        }
        return ended;
    }

    /**
     * Parses one item body to the lexer-owned region boundary.
     *
     * @param itemKind section-level item kind
     * @param keyword raw keyword index used for cancellation distance
     * @param initiallyEnded whether the consumed head already carried the ending flag
     * @return whether an ending flag was found
     */
    private boolean structuredItem(@NotNull final XiniKind itemKind,
                                   final int keyword,
                                   final boolean initiallyEnded) {
        if (initiallyEnded || this.line.formEnded()) {
            return initiallyEnded;
        }
        final int encoded = this.structuredRegionEnd(keyword, itemKind == XiniKind.KW_SCRIPT);
        boolean ended = encoded >= 0;
        final int end = ended ? encoded : ~encoded;
        if (this.parser().currentIndex() < end) {
            final ScriptRules rules = this.requireItems();
            if (itemKind == XiniKind.KW_FN) {
                ended |= rules.functionBody(end);
            } else if (itemKind == XiniKind.KW_CHECK) {
                rules.checkBody(end);
            } else {
                ended |= rules.itemBlock(end);
            }
        }
        return ended;
    }

    /**
     * Finds out whether a form without an end of its own is only missing a brace of a block inside it.
     *
     * <p>The first such block is reported here, so that a file whose scripts are not read has the same error.
     *
     * @param regionEnd exclusive raw bound of the form
     * @param function whether the form ends with the block that it begins with
     * @return whether the closing bracket of the form stands inside it
     */
    private boolean closedInside(final int regionEnd, final boolean function) {
        final int start = this.parser().currentIndex();
        if (start >= regionEnd) {
            return false;
        }
        final ScriptContext context = new ScriptContext(this.parser(), this.line);
        context.enter(start, regionEnd);
        try {
            return context.closedInside(function);
        } finally {
            context.leave();
        }
    }

    /**
     * Reports that the opening brace of a script block is missing behind its keyword.
     *
     * @param keyword raw keyword index
     */
    private void missingScriptBrace(final int keyword) {
        final int start = this.parser().currentIndex();
        final int encoded = this.structuredRegionEnd(keyword, true);
        final int regionEnd = encoded < 0 ? ~encoded : encoded;
        if (start < regionEnd) {
            final ScriptContext context = new ScriptContext(this.parser(), this.line);
            context.enter(start, regionEnd);
            try {
                context.openBrace(~start, ScriptContext.LINE_END);
            } finally {
                context.leave();
            }
        }
    }

    /**
     * Reports the first block without an opening brace, so that a file whose scripts are not read has an error too.
     *
     * @param regionEnd exclusive raw bound of the form
     */
    private void reportUnopened(final int regionEnd) {
        final int start = this.parser().currentIndex();
        boolean goesOn = false;
        // the bound of a script block is its own brace, which is marked like the others
        for (int index = start; !goesOn && index <= regionEnd && index < this.parser().tokens().size(); index++) {
            this.poll(index - start);
            goesOn = this.line.kindAt(index) == XiniKind.R_BRACE
                    && (this.parser().tokens().flags(index) & XiniLexer.REGION_CUT) != 0;
        }
        if (!goesOn || start >= regionEnd) {
            return;
        }
        final ScriptContext context = new ScriptContext(this.parser(), this.line);
        context.enter(start, regionEnd);
        try {
            context.reportUnopened();
        } finally {
            context.leave();
        }
    }

    /**
     * Finds the raw bound of one named item and encodes whether an ending flag exists.
     *
     * @param keyword raw item keyword index
     * @param block whether the item is a script item block
     * @return non-negative bound when an ending flag exists, otherwise the complement of the input size
     */
    private int structuredRegionEnd(final int keyword, final boolean block) {
        final TokenInput tokens = this.parser().tokens();
        for (int index = this.parser().currentIndex(); index < tokens.size(); index++) {
            this.poll(index - keyword);
            if ((tokens.flags(index) & XiniLexer.REGION_END) != 0) {
                final boolean excluded = tokens.kind(index).isTrivia()
                        || (block && this.line.kindAt(index) == XiniKind.R_BRACE);
                return excluded ? index : index + 1;
            }
            if (this.line.isCut(index)) {
                return ~index;
            }
        }
        return ~tokens.size();
    }

    /**
     * Reports a reserved section name while its token remains at the cursor.
     *
     * @param index raw identifier index
     */
    private void reportReservedName(final int index) {
        final TokenInput tokens = this.parser().tokens();
        final int classification = ReservedWords.classify(tokens, index);
        if (classification == ReservedWords.NONE
                || (tokens.flags(index) & (TokenFlags.MALFORMED | TokenFlags.UNTERMINATED)) != 0) {
            return;
        }
        final String spelling = ReservedWords.spelling(tokens, index);
        if (classification == ReservedWords.LATER) {
            this.line.report(Diagnostic.builder(XiniScriptSyntaxCodes.RESERVED_FOR_LATER,
                            XiniScriptSyntaxCodes.RESERVED_FOR_LATER.message(Arg.code("word", spelling)))
                    .label(Label.primary(this.line.span(index)))
                    .help("write a different name, or a quoted segment for a key")
                    .build());
        } else {
            final String help = ReservedWords.help(spelling);
            this.line.report(Diagnostic.builder(XiniScriptSyntaxCodes.NOT_PART_OF_XINI,
                            XiniScriptSyntaxCodes.NOT_PART_OF_XINI.message(
                                    Arg.code("word", spelling), Arg.text("help", help)))
                    .label(Label.primary(this.line.span(index)))
                    .help(help)
                    .build());
        }
    }

    /**
     * Returns the structured item rules installed with expression parsing.
     *
     * @return non-null item rules
     * @throws IllegalStateException if structured parsing was enabled incompletely
     */
    @NotNull
    private ScriptRules requireItems() {
        if (this.items == null) {
            throw new IllegalStateException("structured script item rules were not installed");
        }
        return this.items;
    }

    /**
     * Parses a computed value at its script opener.
     *
     * @return whether a script-close token ended the region
     */
    boolean computedValue() {
        final Marker value = this.open();
        final int opening = this.parser().currentIndex();
        this.bump();
        final Marker body = this.open();
        boolean bodyToken = false;
        boolean closed = false;
        if (this.expressions == null) {
            final int regionEnd = this.computedRegionEnd(opening);
            closed = regionEnd < this.parser().tokens().size() && this.line.isCut(regionEnd)
                    && this.closedInside(regionEnd, false);
            while (!this.line.formEnded() && this.current() != XiniKind.SCRIPT_CLOSE) {
                final int index = this.parser().currentIndex();
                this.bump();
                bodyToken = true;
                this.poll(index - opening);
            }
        } else {
            final int regionEnd = this.computedRegionEnd(opening);
            if (!this.line.formEnded() && this.parser().currentIndex() < regionEnd) {
                bodyToken = true;
                closed = this.expressions.valueBody(this.parser().currentIndex(), regionEnd);
            }
        }
        this.complete(body, XiniKind.SCRIPT_BODY);
        if (closed) {
            // the bracket was taken for the one of a block that has none
            this.complete(value, XiniKind.COMPUTED_VALUE);
            return true;
        }
        closed = !this.line.formEnded() && this.current() == XiniKind.SCRIPT_CLOSE;
        if (closed) {
            final int closing = this.parser().currentIndex();
            this.bump();
            if (!bodyToken) {
                this.line.report(XiniScriptSyntaxCodes.EMPTY_COMPUTED_VALUE,
                        XiniScriptSyntaxCodes.EMPTY_COMPUTED_VALUE.message(), this.line.span(opening, closing));
            }
        } else {
            this.reportUnterminated(opening);
        }
        this.complete(value, XiniKind.COMPUTED_VALUE);
        return closed;
    }

    /**
     * Retains one computed-value region that is forbidden inside a list or map.
     */
    void misplacedRegion() {
        final Marker error = this.open();
        final int start = this.parser().currentIndex();
        while (!this.line.formEnded()) {
            final int index = this.parser().currentIndex();
            final XiniKind kind = this.current();
            this.bump();
            this.poll(index - start);
            if (kind == XiniKind.SCRIPT_CLOSE) {
                break;
            }
        }
        this.complete(error, XiniKind.ERROR);
    }

    /**
     * Finds the exclusive raw bound of a computed-value body.
     *
     * @param opening raw script-opener index
     * @return raw script-close index, or the token-input size when unterminated
     */
    private int computedRegionEnd(final int opening) {
        final TokenInput tokens = this.parser().tokens();
        for (int index = opening + 1; index < tokens.size(); index++) {
            this.poll(index - opening);
            if (this.line.kindAt(index) == XiniKind.SCRIPT_CLOSE
                    || this.line.isCut(index)) {
                return index;
            }
        }
        return tokens.size();
    }

    /**
     * Reports an unterminated form at its opener and adds a probable later header when one exists.
     *
     * @param opening raw token index of the opener or item keyword
     */
    private void reportUnterminated(final int opening) {
        if (this.line.truncated()) {
            return;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptSyntaxCodes.UNTERMINATED_REGION,
                        XiniScriptSyntaxCodes.UNTERMINATED_REGION.message())
                .primary(this.line.span(opening), null);
        final Suggestion fix = this.line.kindAt(opening) == XiniKind.SCRIPT_OPEN
                ? this.line.missingCloser(opening, this.parser().currentIndex()) : null;
        if (fix != null) {
            final Diagnostic.Builder _ = builder.suggest(fix);
        }
        final Span hint = this.headerHint(opening + 1);
        this.line.report(hint == null ? builder.build()
                : builder.secondary(hint, "the region probably ends before here").build());
    }

    /**
     * Finds the first later line that has the conservative shape of a section header.
     *
     * @param start first raw token index to inspect
     * @return span of a probable header, or {@code null}
     */
    @Nullable
    private Span headerHint(final int start) {
        final TokenInput tokens = this.parser().tokens();
        for (int index = start; index < tokens.size(); index++) {
            this.poll(index - start);
            if (this.line.isCut(index)) {
                return this.headerSpan(index + 1);
            }
            if ((tokens.flags(index) & TokenFlags.AT_LINE_START) == 0
                    || this.line.kindAt(index) != XiniKind.L_BRACKET) {
                continue;
            }
            int last = index;
            boolean middle = false;
            boolean valid = true;
            for (int candidate = index + 1; candidate < tokens.size(); candidate++) {
                this.poll(candidate - index);
                final XiniKind kind = this.line.kindAt(candidate);
                if (kind == XiniKind.NEWLINE) {
                    break;
                }
                if (tokens.kind(candidate).isTrivia()) {
                    continue;
                }
                last = candidate;
                if (kind != XiniKind.R_BRACKET) {
                    middle = true;
                    valid &= kind == XiniKind.IDENT || XiniKindSets.SCRIPT_KEYWORDS.contains(tokens.kind(candidate))
                            || kind == XiniKind.DOT || kind == XiniKind.MINUS || kind == XiniKind.STRING
                            || kind == XiniKind.RAW_STRING || kind == XiniKind.INT_LITERAL;
                }
            }
            if (valid && middle && this.line.kindAt(last) == XiniKind.R_BRACKET) {
                return this.line.span(index, last);
            }
        }
        return null;
    }

    /**
     * Finds the section header behind the end of a form that lacks its closing bracket.
     *
     * @param start raw index behind the line terminator at which the form ends
     * @return span of the header, or {@code null} when the next line with text is no header
     */
    @Nullable
    private Span headerSpan(final int start) {
        final TokenInput tokens = this.parser().tokens();
        int first = start;
        while (first < tokens.size() && tokens.kind(first).isTrivia()) {
            this.poll(first - start);
            first++;
        }
        if (this.line.kindAt(first) != XiniKind.L_BRACKET) {
            return null;
        }
        int last = first;
        for (int next = first; next >= 0; next = this.line.nextOnLine(next)) {
            last = next;
        }
        return this.line.span(first, last);
    }

    /**
     * Tests whether an ending flag occurs from one consumed significant token up to the next cursor.
     *
     * @param from inclusive consumed raw index
     * @param to exclusive next significant raw index
     * @return whether the lexer marked one token in the interval
     */
    private boolean regionEnded(final int from, final int to) {
        final TokenInput tokens = this.parser().tokens();
        final int end = Math.min(to, tokens.size());
        for (int index = from; index < end; index++) {
            this.poll(index - from);
            if ((tokens.flags(index) & XiniLexer.REGION_END) != 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tests the region-end flag on one raw token.
     *
     * @param index raw token index
     * @return whether the token ends its script region
     */
    private boolean flagged(final int index) {
        return (this.parser().tokens().flags(index) & XiniLexer.REGION_END) != 0;
    }

    /**
     * Polls cancellation at the fixed raw-token interval.
     *
     * @param distance non-negative distance from the form opener
     */
    private void poll(final int distance) {
        if (distance >= 0 && distance % POLL_INTERVAL == 0) {
            this.parser().options().cancellation().checkCancelled();
        }
    }
}
