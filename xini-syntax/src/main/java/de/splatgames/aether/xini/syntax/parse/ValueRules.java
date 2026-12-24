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
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniValueSyntaxCodes;
import de.splatgames.aether.xini.syntax.internal.NameShape;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Parses scalar strings and guarded recursive list and map values.
 *
 * <p>A top-level composite is scanned before descent, so an unclosed opener produces one diagnostic and then owns the
 * rest of the token stream. Within a composite the first parser diagnostic suppresses its consequences. Every
 * recursive collection enters a parser nesting scope, and every continuing loop consumes a token.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValueRules extends ParserBase<XiniKind> {

    /**
     * Number of raw tokens between cancellation polls in a composite scan.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Shared line and diagnostic state.
     */
    @NotNull
    private final LineContext line;

    /**
     * Opaque script-form rules shared with item parsing.
     */
    @NotNull
    private final ScriptFormRules scripts;

    /**
     * Creates value rules over the parser and line state of the containing grammar.
     *
     * @param parser parser to drive
     * @param line shared line state
     * @param scripts shared opaque script-form rules
     * @throws NullPointerException if an argument is {@code null}
     */
    ValueRules(@NotNull final Parser parser, @NotNull final LineContext line,
               @NotNull final ScriptFormRules scripts) {
        super(parser, XiniKind.KINDS);
        this.line = Objects.requireNonNull(line, "line");
        this.scripts = Objects.requireNonNull(scripts, "scripts");
    }

    /**
     * Parses the optional value behind an entry equals token.
     */
    void value() {
        if (!this.line.onLine()) {
            return;
        }
        final XiniKind kind = this.current();
        final String form;
        switch (kind) {
            case BARE_VALUE -> {
                this.scalar(XiniKind.PLAIN_VALUE);
                form = "the value";
            }
            case STRING -> {
                this.scalar(XiniKind.STRING_VALUE);
                form = "the string";
            }
            case RAW_STRING -> {
                this.scalar(XiniKind.STRING_VALUE);
                form = "the raw string";
            }
            case TEXT_BLOCK -> {
                this.scalar(XiniKind.STRING_VALUE);
                form = "the text block";
            }
            case RAW_TEXT_BLOCK -> {
                this.scalar(XiniKind.STRING_VALUE);
                form = "the raw text block";
            }
            case L_BRACKET -> {
                this.composite();
                form = "the list";
            }
            case L_BRACE -> {
                this.composite();
                form = "the map";
            }
            case SCRIPT_OPEN -> {
                this.scripts.computedValue();
                form = "the computed value";
            }
            case ERROR_TOKEN -> {
                final Marker error = this.open();
                this.bump();
                this.complete(error, XiniKind.ERROR);
                form = "the value";
            }
            default -> {
                return;
            }
        }
        if (this.line.onLine() && this.current() == XiniKind.STRAY_TEXT) {
            final Marker error = this.open();
            if (!this.line.flagged()) {
                if (kind == XiniKind.SCRIPT_OPEN) {
                    final Diagnostic diagnostic = Diagnostic.builder(XiniScriptSyntaxCodes.TEXT_AFTER_COMPUTED_VALUE,
                                    XiniScriptSyntaxCodes.TEXT_AFTER_COMPUTED_VALUE.message())
                            .primary(this.line.span(this.line.index()), null)
                            .help("move the text into the `${ }`, or quote the value to keep it as text")
                            .build();
                    this.line.report(diagnostic);
                } else {
                    this.line.report(XiniSyntaxCodes.TEXT_AFTER_VALUE,
                            XiniSyntaxCodes.TEXT_AFTER_VALUE.message(Arg.text("form", form)),
                            this.line.span(this.line.index()));
                }
            }
            this.bump();
            this.complete(error, XiniKind.ERROR);
        }
    }

    /**
     * Wraps one scalar token in its value node.
     *
     * @param node node kind to complete
     */
    private void scalar(@NotNull final XiniKind node) {
        final Marker marker = this.open();
        this.bump();
        this.complete(marker, node);
    }

    /**
     * Scans and parses one top-level list or map.
     *
     * <p>An unclosed composite reports at its opener. The report labels an opener-line comment only when that comment
     * contains the matching closer, because a later comment cannot hide the closer of the opening line. The bracket and
     * script-region scan deliberately matches {@code LineContext.compositeCloser}; this copy also tracks that hint.
     */
    private void composite() {
        final int open = this.line.index();
        final TokenInput tokens = this.parser().tokens();
        int depth = 0;
        int comment = -1;
        boolean openerLine = true;
        boolean closed = false;
        int end = tokens.size() - 1;
        final char closer = this.line.kindAt(open) == XiniKind.L_BRACKET ? ']' : '}';
        for (int index = open; index < tokens.size(); index++) {
            if ((index - open) % POLL_INTERVAL == 0) {
                this.parser().options().cancellation().checkCancelled();
            }
            final XiniKind kind = this.line.kindAt(index);
            if (kind == XiniKind.SCRIPT_OPEN) {
                while (index + 1 < tokens.size() && this.line.kindAt(index) != XiniKind.SCRIPT_CLOSE
                        && !this.line.isCut(index)) {
                    index++;
                    if ((index - open) % POLL_INTERVAL == 0) {
                        this.parser().options().cancellation().checkCancelled();
                    }
                }
            }
            if (this.line.isCut(index)) {
                end = index;
                break;
            }
            if (kind == XiniKind.NEWLINE) {
                openerLine = false;
            }
            if (openerLine && comment < 0 && (kind == XiniKind.HASH_COMMENT || kind == XiniKind.SEMI_COMMENT)
                    && tokens.text(index).indexOf(closer) >= 0) {
                comment = index;
            }
            if (kind == XiniKind.L_BRACKET || kind == XiniKind.L_BRACE) {
                depth++;
            } else if (kind == XiniKind.R_BRACKET || kind == XiniKind.R_BRACE) {
                depth--;
                if (depth == 0) {
                    closed = true;
                    break;
                }
            }
        }
        if (!closed) {
            final boolean list = this.line.kindAt(open) == XiniKind.L_BRACKET;
            if (!this.line.truncated()) {
                final Diagnostic.Builder builder = Diagnostic.builder(XiniValueSyntaxCodes.UNCLOSED_COLLECTION,
                                XiniValueSyntaxCodes.UNCLOSED_COLLECTION.message(
                                        Arg.text("form", list ? "list" : "map"),
                                        Arg.code("token", list ? "]" : "}")))
                        .label(Label.primary(this.line.span(open)));
                // the brackets inside a list or a map close first, so its own one has a place only behind them
                final Suggestion fix = depth == 1 ? this.line.missingCloser(open, end) : null;
                if (fix != null) {
                    final Diagnostic.Builder _ = builder.suggest(fix);
                }
                final Diagnostic.Builder completed = comment < 0 ? builder
                        : builder.secondary(this.line.span(comment), "this comment runs to the end of its line");
                this.line.report(completed.build());
            }
            this.line.enterComposite(true);
        } else {
            this.line.enterComposite(false);
        }
        this.nested();
        this.line.leaveComposite();
    }

    /**
     * Parses one list or map at the current composite depth.
     */
    private void nested() {
        try (final NestingScope scope = this.nest()) {
            if (scope.overflowed()) {
                return;
            }
            final XiniKind opener = this.current();
            final boolean list = opener == XiniKind.L_BRACKET;
            final XiniKind closer = list ? XiniKind.R_BRACKET : XiniKind.R_BRACE;
            final Marker composite = this.open();
            this.bump();
            while (!this.line.formEnded()) {
                final int before = this.parser().position();
                final XiniKind kind = this.current();
                if (kind == XiniKind.R_BRACKET || kind == XiniKind.R_BRACE) {
                    if (kind != closer) {
                        this.collectionError(list ? "list" : "map", list ? "]" : "}");
                    }
                    this.bump();
                    break;
                }
                if (list) {
                    this.element("a value");
                } else {
                    this.mapEntry();
                }
                if (!this.line.formEnded()) {
                    final XiniKind following = this.current();
                    if (following == XiniKind.COMMA) {
                        this.bump();
                    } else if (following != XiniKind.R_BRACKET && following != XiniKind.R_BRACE) {
                        this.collectionError(list ? "list" : "map", ",");
                    }
                }
                this.parser().requireAdvanced(before);
            }
            this.complete(composite, list ? XiniKind.LIST_VALUE : XiniKind.MAP_VALUE);
        }
    }

    /**
     * Parses one value element or wraps one unexpected token.
     *
     * @param expected fixed expected-form description
     */
    private void element(@NotNull final String expected) {
        final XiniKind kind = this.current();
        switch (kind) {
            case BARE_VALUE -> this.scalar(XiniKind.PLAIN_VALUE);
            case STRING, RAW_STRING, TEXT_BLOCK, RAW_TEXT_BLOCK -> this.scalar(XiniKind.STRING_VALUE);
            case L_BRACKET, L_BRACE -> this.nested();
            case SCRIPT_OPEN -> this.scripts.misplacedRegion();
            default -> {
                final Marker error = this.open();
                if (!this.line.flagged()) {
                    this.line.report(XiniSyntaxCodes.EXPECTED_TOKEN,
                            XiniSyntaxCodes.EXPECTED_TOKEN.message(
                                    Arg.text("expected", expected), Arg.text("found", kind.kind().display())),
                            this.line.span(this.line.index()));
                }
                this.bump();
                this.complete(error, XiniKind.ERROR);
            }
        }
    }

    /**
     * Retains one form that cannot begin a map key without treating it as a value.
     *
     * <p>A nested collection remains inside the error node so the enclosing map continues at its matching closer.
     * This keeps the direct children of a map limited to entries, punctuation and recovery nodes.
     */
    private void invalidMapKey() {
        final Marker error = this.open();
        final XiniKind kind = this.current();
        if (!this.line.flagged()) {
            this.line.report(XiniSyntaxCodes.EXPECTED_TOKEN,
                    XiniSyntaxCodes.EXPECTED_TOKEN.message(
                            Arg.text("expected", "a key"), Arg.text("found", kind.kind().display())),
                    this.line.span(this.line.index()));
        }
        if (kind == XiniKind.L_BRACKET || kind == XiniKind.L_BRACE) {
            this.nested();
        } else if (kind == XiniKind.SCRIPT_OPEN) {
            this.scripts.misplacedRegion();
        } else {
            this.bump();
        }
        this.complete(error, XiniKind.ERROR);
    }

    /**
     * Parses one map entry, including recovered missing punctuation.
     */
    private void mapEntry() {
        final XiniKind kind = this.current();
        if (kind != XiniKind.BARE_VALUE && kind != XiniKind.STRING && kind != XiniKind.RAW_STRING) {
            this.invalidMapKey();
            return;
        }
        final Marker entry = this.open();
        final boolean delimiterFollows = this.parser().nthAt(1, XiniKind.EQUALS.kind());
        if (kind == XiniKind.BARE_VALUE && delimiterFollows) {
            if (!this.line.flagged() && !NameShape.isBareName(this.line.text(this.line.index()))) {
                this.line.report(XiniSyntaxCodes.EXPECTED_TOKEN,
                        XiniSyntaxCodes.EXPECTED_TOKEN.message(
                                Arg.text("expected", "a name or a quoted key"), Arg.text("found", "text")),
                        this.line.span(this.line.index()));
                final Marker error = this.open();
                this.parser().bumpRemap(XiniKind.KEY_TEXT.kind());
                this.complete(error, XiniKind.ERROR);
            } else {
                this.parser().bumpRemap(XiniKind.KEY_TEXT.kind());
            }
        } else {
            this.bump();
        }
        if (this.line.formEnded()) {
            this.complete(entry, XiniKind.MAP_ENTRY);
            return;
        }
        if (this.current() != XiniKind.EQUALS) {
            this.collectionError("map", "=");
            this.complete(entry, XiniKind.MAP_ENTRY);
            return;
        }
        this.bump();
        if (this.line.formEnded()) {
            this.complete(entry, XiniKind.MAP_ENTRY);
            return;
        }
        final XiniKind value = this.current();
        if (value == XiniKind.COMMA || value == XiniKind.R_BRACKET || value == XiniKind.R_BRACE) {
            if (!this.line.flagged()) {
                this.line.report(XiniSyntaxCodes.EXPECTED_TOKEN,
                        XiniSyntaxCodes.EXPECTED_TOKEN.message(
                                Arg.text("expected", "a value"), Arg.text("found", value.kind().display())),
                        this.line.span(this.line.index()));
            }
        } else {
            this.element("a value");
        }
        this.complete(entry, XiniKind.MAP_ENTRY);
    }

    /**
     * Reports one collection punctuation error using fixed, non-secret text.
     *
     * @param form list or map
     * @param token expected punctuation
     */
    private void collectionError(@NotNull final String form, @NotNull final String token) {
        if (this.line.flagged()) {
            return;
        }
        this.line.report(XiniValueSyntaxCodes.UNCLOSED_COLLECTION,
                XiniValueSyntaxCodes.UNCLOSED_COLLECTION.message(
                        Arg.text("form", form), Arg.code("token", token)), this.line.span(this.line.index()));
    }
}
