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
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.XiniTypeSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Parses unit declarations with flat, bounded recovery over their braced entry lists.
 *
 * <p>The lexer has already committed the line by emitting {@code KW_UNIT}. Raw token scans preserve minimum parser
 * fuel, and body recovery counts brackets exactly as the lexical composite frame does. An instance is confined to the
 * parser thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnitRules extends ParserBase<XiniKind> {

    /**
     * Number of raw tokens between cancellation polls in proportional scans.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Shared physical-line and diagnostic state.
     */
    @NotNull
    private final LineContext line;

    /**
     * Type-reference rules used for an optional base type.
     */
    @NotNull
    private final TypeRules types;

    /**
     * Opaque-region recovery for a forbidden script opener in a unit list.
     */
    @NotNull
    private final ScriptFormRules scripts;

    /**
     * Last significant token of the first section header, computed once.
     */
    private int firstSectionEnd = -1;

    /**
     * Creates unit-declaration rules over shared parser components.
     *
     * @param parser parser to drive
     * @param line shared physical-line state
     * @param types shared type-reference rules
     * @param scripts shared opaque script-region rules
     * @throws NullPointerException if an argument is {@code null}
     */
    UnitRules(@NotNull final Parser parser,
              @NotNull final LineContext line,
              @NotNull final TypeRules types,
              @NotNull final ScriptFormRules scripts) {
        super(Objects.requireNonNull(parser, "parser"), XiniKind.KINDS);
        this.line = Objects.requireNonNull(line, "line");
        this.types = Objects.requireNonNull(types, "types");
        this.scripts = Objects.requireNonNull(scripts, "scripts");
    }

    /**
     * Finds a committed unit keyword among key-position tokens of the current line.
     *
     * @return raw index of the first {@code KW_UNIT}, or {@code -1} when the line has none
     */
    int keywordOnLine() {
        final TokenInput tokens = this.parser().tokens();
        final int start = this.line.index();
        for (int index = start; index < tokens.size(); index++) {
            if ((index - start) % POLL_INTERVAL == 0) {
                this.parser().options().cancellation().checkCancelled();
            }
            switch (this.line.kindAt(index)) {
                case KW_UNIT -> {
                    return index;
                }
                case KEY_TEXT, KW_PUB, STRING, RAW_STRING, DOT, L_PAREN, R_PAREN, COMMA, STRAY_TEXT, WHITESPACE -> {
                    // These are the tokens a key frame can place before the committed keyword.
                }
                default -> {
                    return -1;
                }
            }
        }
        return -1;
    }

    /**
     * Reports whether the current line ended at the framework limit after a public-declaration prefix.
     *
     * <p>The lexer emits {@code KW_PUB} only on the promise of a following {@code KW_UNIT}. A synthetic terminal
     * {@code ERROR_TOKEN} can cut that promise short, which is a resource diagnostic rather than missing syntax.
     *
     * @return {@code true} when a compatible prefix contains {@code KW_PUB} and ends at the token limit
     */
    boolean incompletePublicDeclarationOnLine() {
        if (!this.line.truncated()) {
            return false;
        }
        for (int index = this.line.index(); index < this.parser().tokens().size(); index++) {
            switch (this.line.kindAt(index)) {
                case KW_PUB -> {
                    return true;
                }
                case KEY_TEXT, STRING, RAW_STRING, DOT, L_PAREN, R_PAREN, COMMA, STRAY_TEXT, WHITESPACE,
                        ERROR_TOKEN, EOF -> {
                    // These tokens may occur before the promised unit keyword or at the synthetic stream end.
                }
                default -> {
                    return false;
                }
            }
        }
        return false;
    }

    /**
     * Parses one committed declaration after the caller has consumed known modifiers.
     *
     * @param keyword raw index of the {@code KW_UNIT} token
     * @param firstSection raw index of the first section line, or {@code -1} before any section
     */
    void item(final int keyword, final int firstSection) {
        final int previous = this.previousSignificant(keyword);
        final int pub = previous >= 0 && this.line.kindAt(previous) == XiniKind.KW_PUB ? previous : -1;
        final int limit = pub >= 0 ? pub : keyword;
        boolean bad = false;
        if (this.line.onLine() && this.line.index() < limit) {
            final Marker error = this.open();
            this.malformed("`unit` or `pub unit`");
            do {
                this.bump();
            } while (this.line.onLine() && this.line.index() < limit);
            this.complete(error, XiniKind.ERROR);
            bad = true;
        }
        if (firstSection >= 0) {
            this.misplaced(pub >= 0 ? pub : keyword, keyword, firstSection);
        }
        if (pub >= 0) {
            this.bump();
        }
        this.bump();
        if (this.line.onLine() && this.here() == XiniKind.IDENT) {
            this.bump();
        } else {
            this.malformed("a name");
            bad = true;
        }
        bad = this.skipTo("`:` or `{`", true, bad);
        if (this.line.onLine() && this.here() == XiniKind.COLON) {
            bad |= !this.types.baseType(bad);
            bad = this.skipTo("`{`", false, bad);
        }
        if (this.line.onLine() && this.here() == XiniKind.L_BRACE) {
            this.list();
        } else if (!bad) {
            this.malformed("`{`");
        }
        if (this.line.onLine()) {
            final Marker error = this.open();
            if (!this.line.flagged()) {
                this.malformed("the end of the line");
            }
            do {
                this.bump();
            } while (this.line.onLine());
            this.complete(error, XiniKind.ERROR);
        }
    }

    /**
     * Returns the current kind through a raw lookup that burns no parser fuel.
     *
     * @return current raw declaration kind
     */
    @NotNull
    private XiniKind here() {
        return this.line.kindAt(this.line.index());
    }

    /**
     * Finds the significant token directly before an index within the current item prefix.
     *
     * @param index exclusive raw index
     * @return preceding significant index, or {@code -1} when none exists
     */
    private int previousSignificant(final int index) {
        final TokenInput tokens = this.parser().tokens();
        for (int candidate = index - 1; candidate >= this.line.index(); candidate--) {
            if (!tokens.kind(candidate).isTrivia()) {
                return candidate;
            }
        }
        return -1;
    }

    /**
     * Recovers head tokens up to a colon or opening brace.
     *
     * @param expected expected punctuation description
     * @param colon whether a colon also ends the scan
     * @param bad whether an earlier head error suppresses this report
     * @return whether the head has an error after the scan
     */
    private boolean skipTo(@NotNull final String expected, final boolean colon, final boolean bad) {
        if (!this.line.onLine() || this.here() == XiniKind.L_BRACE
                || (colon && this.here() == XiniKind.COLON)) {
            return bad;
        }
        final Marker error = this.open();
        if (!bad && !this.line.flagged()) {
            this.malformed(expected);
        }
        while (this.line.onLine() && this.here() != XiniKind.L_BRACE
                && !(colon && this.here() == XiniKind.COLON)) {
            this.bump();
        }
        this.complete(error, XiniKind.ERROR);
        return true;
    }

    /**
     * Parses the outer unit list with at most one body diagnostic.
     */
    private void list() {
        final int open = this.line.index();
        final int closer = this.line.compositeCloser(open);
        if (closer < 0 && !this.line.truncated()) {
            this.line.report(XiniTypeSyntaxCodes.MALFORMED_UNIT_DECLARATION,
                    XiniTypeSyntaxCodes.MALFORMED_UNIT_DECLARATION.message(Arg.text("expected", "`}`")),
                    this.line.span(open));
        }
        this.line.enterComposite(closer < 0);
        final Marker list = this.open();
        this.bump();
        boolean separated = true;
        while (!this.line.formEnded() && (closer < 0 || this.line.index() < closer)) {
            final int before = this.parser().position();
            if (this.here() == XiniKind.COMMA) {
                if (separated) {
                    this.malformedHere("a unit name");
                    this.markError();
                }
                this.bump();
                separated = true;
            } else {
                if (!separated) {
                    this.malformedHere("`,` or `}`");
                    this.markError();
                }
                this.entry(closer);
                separated = false;
            }
            this.parser().requireAdvanced(before);
        }
        if (!this.line.formEnded() && closer >= 0) {
            if (this.here() != XiniKind.R_BRACE) {
                this.malformedHere("`}`");
                this.markError();
            }
            this.bump();
        }
        this.complete(list, XiniKind.UNIT_LIST);
        this.line.leaveComposite();
    }

    /**
     * Parses one unit name, equals sign and opaque factor token.
     *
     * @param closer raw index of the outer closer, or {@code -1} for an unclosed list
     */
    private void entry(final int closer) {
        if (this.here() != XiniKind.BARE_VALUE) {
            this.malformedHere("a unit name");
            this.junk();
            return;
        }
        final Marker entry = this.open();
        if (isUnitName(this.line.text(this.line.index()))) {
            final boolean flagged = this.line.flagged();
            this.parser().bumpRemap(XiniKind.IDENT.kind());
            if (flagged) {
                this.markError();
            }
        } else {
            this.malformedHere("a unit name of letters");
            final Marker error = this.open();
            this.bump();
            this.complete(error, XiniKind.ERROR);
        }
        if (this.inside(closer) && this.here() == XiniKind.EQUALS) {
            this.bump();
            if (this.inside(closer) && this.here() == XiniKind.BARE_VALUE) {
                final boolean flagged = this.line.flagged();
                this.bump();
                if (flagged) {
                    this.markError();
                }
            } else {
                this.malformedHere("a factor");
                if (this.inside(closer) && this.here() != XiniKind.COMMA) {
                    this.junk();
                } else {
                    this.markError();
                }
            }
        } else {
            this.malformedHere("`=`");
            this.markError();
        }
        this.complete(entry, XiniKind.UNIT_ENTRY);
    }

    /**
     * Reports whether the cursor still belongs to the current unit-list body.
     *
     * @param closer raw outer-closer index, or {@code -1}
     * @return whether a token can be consumed as body content
     */
    private boolean inside(final int closer) {
        return !this.line.formEnded() && (closer < 0 || this.line.index() < closer);
    }

    /**
     * Wraps one token, one balanced bracket group or one script region in an error node.
     */
    private void junk() {
        final XiniKind kind = this.here();
        if (kind == XiniKind.SCRIPT_OPEN) {
            this.scripts.misplacedRegion();
            return;
        }
        final Marker error = this.open();
        if (kind == XiniKind.L_BRACKET || kind == XiniKind.L_BRACE) {
            final int end = this.line.compositeCloser(this.line.index());
            int count = 0;
            while (!this.line.formEnded() && (end < 0 || this.line.index() <= end)) {
                if (count % POLL_INTERVAL == 0) {
                    this.parser().options().cancellation().checkCancelled();
                }
                count++;
                this.bump();
            }
        } else {
            this.bump();
        }
        this.complete(error, XiniKind.ERROR);
    }

    /**
     * Records a zero-width recovery node when no malformed token can be consumed.
     */
    private void markError() {
        final Marker error = this.open();
        this.complete(error, XiniKind.ERROR);
    }

    /**
     * Tests the syntax-level unit-name alphabet without Unicode folding.
     *
     * @param text complete candidate token text
     * @return whether the text contains one or more ASCII letters and nothing else
     */
    private static boolean isUnitName(@NotNull final String text) {
        if (text.isEmpty()) {
            return false;
        }
        for (int index = 0; index < text.length(); index++) {
            final char unit = text.charAt(index);
            if (!((unit >= 'A' && unit <= 'Z') || (unit >= 'a' && unit <= 'z'))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports a declaration after the first section with a stable secondary label.
     *
     * @param first first keyword token of the declaration
     * @param keyword unit keyword token
     * @param firstSection first significant token of the first section line
     */
    private void misplaced(final int first, final int keyword, final int firstSection) {
        if (this.firstSectionEnd < 0) {
            int last = firstSection;
            for (int next = this.line.nextOnLine(last); next >= 0; next = this.line.nextOnLine(last)) {
                last = next;
            }
            this.firstSectionEnd = last;
        }
        final Span section = this.line.span(firstSection, this.firstSectionEnd);
        this.parser().report(Diagnostic.builder(XiniTypeSyntaxCodes.UNIT_DECLARATION_AFTER_SECTION,
                        XiniTypeSyntaxCodes.UNIT_DECLARATION_AFTER_SECTION.message())
                .primary(this.line.span(first, keyword), null)
                .secondary(section, "the first section starts here")
                .build());
    }

    /**
     * Reports malformed body syntax at the current token or input insertion point.
     *
     * @param expected fixed expected-form description
     */
    private void malformedHere(@NotNull final String expected) {
        if (!this.line.formEnded() && this.line.flagged()) {
            return;
        }
        this.line.report(XiniTypeSyntaxCodes.MALFORMED_UNIT_DECLARATION,
                XiniTypeSyntaxCodes.MALFORMED_UNIT_DECLARATION.message(Arg.text("expected", expected)),
                this.line.formEnded() ? this.parser().insertionSpan() : this.line.span(this.line.index()));
    }

    /**
     * Reports malformed head or trailer syntax at the current token or line insertion point.
     *
     * @param expected fixed expected-form description
     */
    private void malformed(@NotNull final String expected) {
        if (this.line.onLine() && this.line.flagged()) {
            return;
        }
        this.line.report(XiniTypeSyntaxCodes.MALFORMED_UNIT_DECLARATION,
                XiniTypeSyntaxCodes.MALFORMED_UNIT_DECLARATION.message(Arg.text("expected", expected)),
                this.line.onLine() ? this.line.span(this.line.index()) : this.parser().insertionSpan());
    }
}
