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

import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Parses bounded script patterns and their constructor forms.
 *
 * <p>Alternatives are represented by one flat node. Matched tuples and structs reset the bracket-free chain count,
 * while binding sub-patterns consume one level of that count. Every malformed branch yields an error node instead of an
 * exception. Instances are confined to one parser thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PatternRules extends ParserBase<XiniKind> {

    /**
     * Shared script-region and nesting state.
     */
    @NotNull
    private final ScriptContext context;

    /**
     * Creates pattern rules over one active parser.
     *
     * @param parser parser to drive
     * @param context shared script state
     * @throws NullPointerException if an argument is {@code null}
     */
    PatternRules(@NotNull final Parser parser, @NotNull final ScriptContext context) {
        super(Objects.requireNonNull(parser, "parser"), XiniKind.KINDS);
        this.context = Objects.requireNonNull(context, "context");
    }

    /**
     * Parses one pattern with optional pipe-separated alternatives.
     *
     * @return completed pattern or recovery marker
     */
    @NotNull
    CompletedMarker pattern() {
        return this.guarded(true, false);
    }

    /**
     * Parses one pattern without accepting top-level alternatives.
     *
     * @return completed pattern or recovery marker
     */
    @NotNull
    CompletedMarker patternNoAlternatives() {
        return this.guarded(false, false);
    }

    /**
     * Opens one guarded pattern scope and dispatches its production.
     *
     * @param alternatives whether top-level alternatives are accepted
     * @param chain whether this call extends an unbracketed chain
     * @return completed pattern or error node
     * @throws IllegalStateException if the framework refuses a scope accepted by the explicit depth check
     */
    @NotNull
    private CompletedMarker guarded(final boolean alternatives, final boolean chain) {
        final int savedChain = this.context.openChain();
        if (chain) {
            this.context.chain(savedChain + 1);
        }
        try {
            if (!this.context.mayNest()) {
                return this.tooDeep();
            }
            try (final NestingScope scope = this.nest()) {
                if (scope.overflowed()) {
                    throw new IllegalStateException("script depth precheck allowed a parser overflow");
                }
                return alternatives ? this.alternatives() : this.alternative();
            }
        } finally {
            this.context.chain(savedChain);
        }
    }

    /**
     * Parses one or more flat alternatives.
     *
     * @return single alternative or enclosing alternative node
     */
    @NotNull
    private CompletedMarker alternatives() {
        CompletedMarker result = this.alternative();
        Marker alternatives = null;
        while (this.context.kind() == XiniKind.PIPE) {
            if (alternatives == null) {
                alternatives = result.precede();
            }
            this.bump();
            final int before = this.parser().position();
            this.alternative();
            if (this.parser().position() == before && !this.context.atBound()) {
                this.consumeErrorToken();
            }
        }
        if (alternatives != null) {
            result = this.complete(alternatives, XiniKind.OR_PATTERN);
        }
        return result;
    }

    /**
     * Parses one pattern alternative and an optional range suffix.
     *
     * @return completed alternative
     */
    @NotNull
    private CompletedMarker alternative() {
        CompletedMarker result = switch (this.context.kind()) {
            case UNDERSCORE -> this.singleToken(XiniKind.WILDCARD_PATTERN);
            case MINUS -> this.negativeLiteral();
            case INT_LITERAL, FLOAT_LITERAL, DURATION_LITERAL, SIZE_LITERAL, UNIT_LITERAL,
                    STRING, RAW_STRING, TRUE, FALSE -> this.singleToken(XiniKind.LITERAL_PATTERN);
            case TEXT_BLOCK, RAW_TEXT_BLOCK, TEMPLATE_START -> this.rejectedStringPattern();
            case IDENT -> this.nameOrBinding();
            case L_PAREN -> this.tuplePattern();
            default -> this.missingPattern();
        };
        if ((this.context.kind() == XiniKind.DOT_DOT || this.context.kind() == XiniKind.DOT_DOT_EQ)
                && (result.kind().equals(XiniKind.LITERAL_PATTERN.kind())
                || result.kind().equals(XiniKind.NAME_PATTERN.kind()))) {
            final Marker range = result.precede();
            this.bump();
            this.rangeBound();
            result = this.complete(range, XiniKind.RANGE_PATTERN);
        }
        return result;
    }

    /**
     * Parses a negative literal and rejects signed size literals.
     *
     * @return literal or error node
     */
    @NotNull
    private CompletedMarker negativeLiteral() {
        final Marker literal = this.open();
        this.bump();
        final XiniKind kind = this.context.kind();
        if (kind == XiniKind.INT_LITERAL || kind == XiniKind.FLOAT_LITERAL
                || kind == XiniKind.DURATION_LITERAL || kind == XiniKind.UNIT_LITERAL) {
            this.bump();
            return this.complete(literal, XiniKind.LITERAL_PATTERN);
        }
        if (kind == XiniKind.SIZE_LITERAL) {
            this.context.expected("a number, a duration or a unit literal", "a size has no sign");
            this.bump();
            return this.complete(literal, XiniKind.LITERAL_PATTERN);
        }
        this.context.expected("a literal", null);
        return this.complete(literal, XiniKind.ERROR);
    }

    /**
     * Retains a text block or template that cannot be a constant pattern.
     *
     * @return recovery node covering the rejected spelling
     */
    @NotNull
    private CompletedMarker rejectedStringPattern() {
        this.context.expected("a pattern", "a pattern takes a plain string");
        final Marker error = this.open();
        if (this.context.kind() == XiniKind.TEMPLATE_START) {
            final int closer = this.context.closer(this.parser().currentIndex());
            if (closer > this.parser().currentIndex()) {
                do {
                    this.bump();
                } while (!this.context.atBound() && this.parser().currentIndex() <= closer);
            } else {
                this.bump();
            }
        } else {
            this.bump();
        }
        return this.complete(error, XiniKind.ERROR);
    }

    /**
     * Parses a binding, a qualified name, or a constructor pattern.
     *
     * @return completed pattern
     */
    @NotNull
    private CompletedMarker nameOrBinding() {
        final int start = this.parser().currentIndex();
        final int qualifier = this.qualifierEnd(start);
        final int afterName = qualifier >= 0 ? this.afterQualifiedName(qualifier) : this.context.next(start);
        final XiniKind following = this.context.kindAt(afterName);
        final boolean named = qualifier >= 0 || following == XiniKind.L_PAREN || following == XiniKind.L_BRACE
                || following == XiniKind.DOT_DOT || following == XiniKind.DOT_DOT_EQ;
        if (!named) {
            final Marker binding = this.open();
            this.context.name();
            if (this.context.kind() == XiniKind.AT) {
                this.bump();
                this.guarded(false, true);
            }
            return this.complete(binding, XiniKind.BINDING_PATTERN);
        }

        CompletedMarker name = this.namePattern(qualifier);
        if (this.context.kind() == XiniKind.L_PAREN && this.context.closer(this.parser().currentIndex()) >= 0) {
            name = this.tupleStruct(name);
        } else if (this.context.kind() == XiniKind.L_BRACE
                && this.context.closer(this.parser().currentIndex()) >= 0) {
            name = this.struct(name);
        }
        return name;
    }

    /**
     * Parses a qualified or bare name as a name-pattern node.
     *
     * @param qualifier raw index of a qualifier separator, or {@code -1}
     * @return completed name pattern
     */
    @NotNull
    private CompletedMarker namePattern(final int qualifier) {
        final Marker name = this.open();
        this.context.name();
        if (qualifier >= 0) {
            while (!this.context.atBound() && this.parser().currentIndex() <= qualifier) {
                if (this.context.kind() == XiniKind.IDENT) {
                    this.context.name();
                } else {
                    this.bump();
                }
            }
            if (this.context.kind() != XiniKind.IDENT && this.context.kind() != XiniKind.ROOT) {
                this.context.expected("a name", null);
                this.complete(this.open(), XiniKind.ERROR);
            } else {
                while (this.context.kind() == XiniKind.IDENT || this.context.kind() == XiniKind.ROOT) {
                    if (this.context.kind() == XiniKind.IDENT) {
                        this.context.name();
                    } else {
                        this.bump();
                    }
                    if (this.context.kind() != XiniKind.COLON_COLON) {
                        break;
                    }
                    this.bump();
                    if (this.context.kind() != XiniKind.IDENT && this.context.kind() != XiniKind.ROOT) {
                        this.context.expected("a name", null);
                        this.complete(this.open(), XiniKind.ERROR);
                        break;
                    }
                }
            }
        }
        return this.complete(name, XiniKind.NAME_PATTERN);
    }

    /**
     * Wraps a constructor name and its tuple fields.
     *
     * @param name completed constructor name
     * @return tuple-constructor pattern
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    private CompletedMarker tupleStruct(@NotNull final CompletedMarker name) {
        final Marker tuple = Objects.requireNonNull(name, "name").precede();
        this.patternList(XiniKind.R_PAREN, false);
        return this.complete(tuple, XiniKind.TUPLE_STRUCT_PATTERN);
    }

    /**
     * Wraps a constructor name and its struct fields.
     *
     * @param name completed constructor name
     * @return struct-constructor pattern
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    private CompletedMarker struct(@NotNull final CompletedMarker name) {
        final Marker struct = Objects.requireNonNull(name, "name").precede();
        final int opener = this.parser().currentIndex();
        final int closer = this.context.closer(opener);
        this.bump();
        final int previousBound = this.context.narrow(closer);
        final int savedChain = this.context.openChain();
        this.context.chain(0);
        while (!this.context.atBound()) {
            final int before = this.parser().position();
            if (this.context.kind() == XiniKind.DOT_DOT) {
                this.bump();
                if (this.context.kind() == XiniKind.COMMA) {
                    this.bump();
                }
                if (!this.context.atBound()) {
                    this.context.expected("`}`", null);
                    this.context.skipTo(closer);
                }
                break;
            }
            this.field();
            if (this.context.kind() == XiniKind.COMMA) {
                this.bump();
            } else if (!this.context.atBound()) {
                this.context.expected("`,` or `}`", null);
                this.skipElement(closer);
            }
            if (this.parser().position() == before && !this.context.atBound()) {
                this.consumeErrorToken();
            }
        }
        this.context.chain(savedChain);
        this.context.widen(previousBound);
        if (!this.context.atBound() && this.parser().currentIndex() == closer) {
            this.bump();
        }
        return this.complete(struct, XiniKind.STRUCT_PATTERN);
    }

    /**
     * Parses one field of a struct pattern.
     */
    private void field() {
        final Marker field = this.open();
        if (this.context.kind() != XiniKind.IDENT) {
            this.context.expected("a field name", null);
            this.complete(field, XiniKind.ERROR);
            return;
        }
        this.context.name();
        if (this.context.kind() == XiniKind.COLON) {
            this.bump();
            this.pattern();
        }
        this.complete(field, XiniKind.FIELD_PATTERN);
    }

    /**
     * Parses a parenthesized tuple pattern.
     *
     * @return completed tuple pattern
     */
    @NotNull
    private CompletedMarker tuplePattern() {
        final Marker tuple = this.open();
        final int opener = this.parser().currentIndex();
        final int closer = this.context.closer(opener);
        if (closer < 0) {
            this.context.expected("a closing `)`", null);
            this.bump();
            return this.complete(tuple, XiniKind.ERROR);
        }
        this.patternList(XiniKind.R_PAREN, true);
        return this.complete(tuple, XiniKind.TUPLE_PATTERN);
    }

    /**
     * Parses a comma-separated pattern list through its matched closer.
     *
     * @param closerKind expected closer kind
     * @param rejectSingle whether a parenthesized single pattern is invalid
     */
    private void patternList(@NotNull final XiniKind closerKind, final boolean rejectSingle) {
        final int opener = this.parser().currentIndex();
        final int closer = this.context.closer(opener);
        this.bump();
        final int previousBound = this.context.narrow(closer);
        final int savedChain = this.context.openChain();
        this.context.chain(0);
        int count = 0;
        boolean comma = false;
        while (!this.context.atBound()) {
            final int before = this.parser().position();
            this.pattern();
            count++;
            if (this.context.kind() == XiniKind.COMMA) {
                this.bump();
                comma = true;
            } else if (!this.context.atBound()) {
                this.context.expected("`,` or " + closerKind.kind().display(), null);
                this.skipElement(closer);
            }
            if (this.parser().position() == before && !this.context.atBound()) {
                this.consumeErrorToken();
            }
        }
        if (rejectSingle && count == 1 && !comma) {
            this.context.expected("`,` after a single tuple pattern", null);
            this.complete(this.open(), XiniKind.ERROR);
        }
        this.context.chain(savedChain);
        this.context.widen(previousBound);
        if (!this.context.atBound() && this.context.kind() == closerKind) {
            this.bump();
        }
    }

    /**
     * Parses a range bound restricted to literals and names.
     */
    private void rangeBound() {
        final XiniKind kind = this.context.kind();
        if (kind == XiniKind.MINUS) {
            this.negativeLiteral();
            return;
        }
        if (kind == XiniKind.INT_LITERAL || kind == XiniKind.FLOAT_LITERAL
                || kind == XiniKind.DURATION_LITERAL || kind == XiniKind.SIZE_LITERAL
                || kind == XiniKind.UNIT_LITERAL || kind == XiniKind.STRING
                || kind == XiniKind.RAW_STRING || kind == XiniKind.TRUE || kind == XiniKind.FALSE) {
            this.singleToken(XiniKind.LITERAL_PATTERN);
            return;
        }
        if (kind == XiniKind.IDENT) {
            this.namePattern(this.qualifierEnd(this.parser().currentIndex()));
            return;
        }
        this.context.expected("a literal or a constant", null);
        this.complete(this.open(), XiniKind.ERROR);
    }

    /**
     * Completes one token as a pattern node.
     *
     * @param kind node kind
     * @return completed node
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @NotNull
    private CompletedMarker singleToken(@NotNull final XiniKind kind) {
        final Marker marker = this.open();
        this.bump();
        return this.complete(marker, Objects.requireNonNull(kind, "kind"));
    }

    /**
     * Reports and returns a zero-width missing-pattern node.
     *
     * @return recovery marker
     */
    @NotNull
    private CompletedMarker missingPattern() {
        this.context.expected("a pattern", null);
        return this.complete(this.open(), XiniKind.ERROR);
    }

    /**
     * Handles a refused recursive pattern without invoking framework overflow recovery.
     *
     * @return recovery marker covering one matched group or one token
     */
    @NotNull
    private CompletedMarker tooDeep() {
        final int index = this.parser().currentIndex();
        this.context.tooDeep(index, this.context.openChain() > ScriptContext.MAX_OPEN_CHAIN);
        final Marker error = this.open();
        final int closer = this.context.closer(index);
        if (closer > index) {
            do {
                this.bump();
            } while (!this.context.atBound() && this.parser().currentIndex() <= closer);
        } else if (!this.context.atBound()) {
            this.bump();
        }
        return this.complete(error, XiniKind.ERROR);
    }

    /**
     * Consumes one unexpected token into an error node.
     */
    private void consumeErrorToken() {
        final Marker error = this.open();
        this.bump();
        this.complete(error, XiniKind.ERROR);
    }

    /**
     * Skips malformed list content to a comma at the current level or the active bound.
     *
     * @param bound raw closer index
     */
    private void skipElement(final int bound) {
        int cursor = this.parser().currentIndex();
        while (cursor < bound) {
            if (this.context.kindAt(cursor) == XiniKind.COMMA) {
                break;
            }
            final int closer = this.context.closer(cursor);
            cursor = closer > cursor && closer < bound ? this.context.next(closer) : this.context.next(cursor);
        }
        this.context.skipTo(cursor);
    }

    /**
     * Finds the final {@code ::} of a dotted qualifier.
     *
     * @param start raw first-name index
     * @return separator index, or {@code -1}
     */
    private int qualifierEnd(final int start) {
        int cursor = this.context.next(start);
        while (this.context.kindAt(cursor) == XiniKind.DOT) {
            final int name = this.context.next(cursor);
            if (this.context.kindAt(name) != XiniKind.IDENT) {
                return -1;
            }
            cursor = this.context.next(name);
        }
        return this.context.kindAt(cursor) == XiniKind.COLON_COLON ? cursor : -1;
    }

    /**
     * Finds the token after every {@code :: name} part of a qualified name.
     *
     * @param separator first qualifier separator
     * @return raw index after the qualified name
     */
    private int afterQualifiedName(final int separator) {
        int cursor = this.context.next(separator);
        while (this.context.kindAt(cursor) == XiniKind.IDENT || this.context.kindAt(cursor) == XiniKind.ROOT) {
            final int next = this.context.next(cursor);
            if (this.context.kindAt(next) != XiniKind.COLON_COLON) {
                return next;
            }
            cursor = this.context.next(next);
        }
        return cursor;
    }
}
