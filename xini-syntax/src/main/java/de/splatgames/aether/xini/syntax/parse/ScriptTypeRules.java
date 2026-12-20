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
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Parses every type form accepted by the XINI script language.
 *
 * <p>Named, tuple, parenthesized and function types share the active script-region bound. Recursive descent enters only
 * matched groups or an eight-level bracket-free chain, and every parser scope is checked before it is opened. Malformed
 * input yields recovery nodes and diagnostics rather than exceptions. Instances are confined to one parser thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptTypeRules extends ParserBase<XiniKind> {

    /**
     * Shared script-region and nesting state.
     */
    @NotNull
    private final ScriptContext context;

    /**
     * Creates type rules over one active parser.
     *
     * @param parser parser to drive
     * @param context shared script state
     * @throws NullPointerException if an argument is {@code null}
     */
    ScriptTypeRules(@NotNull final Parser parser, @NotNull final ScriptContext context) {
        super(Objects.requireNonNull(parser, "parser"), XiniKind.KINDS);
        this.context = Objects.requireNonNull(context, "context");
    }

    /**
     * Parses one complete script type.
     *
     * @return {@code true} when the complete type contains no parser recovery node
     * @throws IllegalStateException if the framework refuses a scope accepted by the explicit depth check
     */
    boolean type() {
        return this.guarded(this.context.openChain());
    }

    /**
     * Parses one type after an unbracketed recursive edge.
     *
     * @return whether the nested type is structurally complete
     */
    private boolean openType() {
        return this.guarded(this.context.openChain() + 1);
    }

    /**
     * Parses one type inside a matched group with a reset chain count.
     *
     * @return whether the nested type is structurally complete
     */
    private boolean groupedType() {
        return this.guarded(0);
    }

    /**
     * Opens a checked parser scope and dispatches one type atom.
     *
     * @param chain bracket-free recursion count for this entry
     * @return whether the type is structurally complete
     * @throws IllegalStateException if the framework refuses a scope accepted by the explicit depth check
     */
    private boolean guarded(final int chain) {
        final int saved = this.context.openChain();
        this.context.chain(chain);
        try {
            if (!this.context.mayNest()) {
                return this.tooDeep();
            }
            try (final NestingScope scope = this.nest()) {
                if (scope.overflowed()) {
                    throw new IllegalStateException("script depth precheck allowed a parser overflow");
                }
                return switch (this.context.kind()) {
                    case IDENT -> this.reference();
                    case L_PAREN -> this.parenthesizedOrTuple();
                    case FN -> this.function();
                    case BANG -> this.neverSpelling();
                    default -> this.missingType();
                };
            }
        } finally {
            this.context.chain(saved);
        }
    }

    /**
     * Parses one named, optionally qualified and parameterized type reference.
     *
     * @return whether every required component was present
     */
    private boolean reference() {
        final Marker reference = this.open();
        final int qualifierEnd = this.qualifierEnd(this.parser().currentIndex());
        if (qualifierEnd >= 0) {
            final Marker qualifier = this.open();
            final int start = this.parser().currentIndex();
            while (!this.context.atBound() && this.parser().currentIndex() <= qualifierEnd) {
                this.context.poll(this.parser().currentIndex() - start);
                if (this.context.kind() == XiniKind.IDENT) {
                    this.typeName();
                } else {
                    this.bump();
                }
            }
            this.complete(qualifier, XiniKind.TYPE_QUALIFIER);
            if (this.context.kind() != XiniKind.IDENT) {
                this.context.expected("a type name", null);
                this.complete(this.open(), XiniKind.ERROR);
                this.complete(reference, XiniKind.TYPE_REFERENCE);
                return false;
            }
        }
        this.typeName();

        boolean valid = true;
        if (this.context.kind() == XiniKind.LT) {
            final Marker arguments = this.open();
            this.bump();
            final int start = this.parser().currentIndex();
            if (this.context.kind() == XiniKind.GT) {
                this.context.expected("a type", null);
                this.complete(this.open(), XiniKind.ERROR);
                valid = false;
            } else {
                valid = this.groupedType();
                while (this.context.kind() == XiniKind.COMMA) {
                    this.context.poll(this.parser().currentIndex() - start);
                    this.bump();
                    if (this.context.kind() == XiniKind.GT) {
                        this.context.expected("a type", null);
                        this.complete(this.open(), XiniKind.ERROR);
                        valid = false;
                        break;
                    }
                    valid &= this.groupedType();
                }
            }
            if (this.context.kind() == XiniKind.GT) {
                this.bump();
            } else {
                this.context.expected("`,` or `>`", null);
                this.complete(this.open(), XiniKind.ERROR);
                valid = false;
            }
            this.complete(arguments, XiniKind.TYPE_ARGUMENTS);
        }
        this.optionalMarks();
        this.complete(reference, XiniKind.TYPE_REFERENCE);
        return valid;
    }

    /**
     * Parses a matched parenthesized, tuple or unit type.
     *
     * @return whether the type and every element are structurally complete
     */
    private boolean parenthesizedOrTuple() {
        final int opener = this.parser().currentIndex();
        final int closer = this.context.closer(opener);
        if (closer < 0) {
            this.context.expected("a closing `)`", null);
            final Marker error = this.open();
            this.bump();
            this.complete(error, XiniKind.ERROR);
            return false;
        }
        final Marker type = this.open();
        this.bump();
        final int previous = this.context.narrow(closer);
        final int start = this.parser().currentIndex();
        boolean valid = true;
        boolean tuple = this.context.atBound();
        int count = 0;
        boolean comma = false;
        if (!this.context.atBound()) {
            valid = this.groupedType();
            count = 1;
            if (this.context.kind() == XiniKind.COMMA) {
                tuple = true;
                while (this.context.kind() == XiniKind.COMMA) {
                    this.context.poll(this.parser().currentIndex() - start);
                    this.bump();
                    comma = true;
                    if (this.context.atBound()) {
                        break;
                    }
                    valid &= this.groupedType();
                    count++;
                    comma = false;
                }
            }
            if (!this.context.atBound()) {
                this.context.expected("`,` or `)`", null);
                this.context.skipTo(closer);
                valid = false;
            }
        }
        if (tuple && count == 1 && comma) {
            this.context.expected("a second element type", null);
            this.complete(this.open(), XiniKind.ERROR);
            valid = false;
        }
        this.context.widen(previous);
        this.bump();
        this.optionalMarks();
        this.complete(type, tuple ? XiniKind.TUPLE_TYPE : XiniKind.PAREN_TYPE);
        return valid;
    }

    /**
     * Parses a function type and its matched parameter list.
     *
     * <p>A missing opener asks for {@code (}; an existing but unmatched opener asks for its closing {@code )} instead.
     *
     * @return whether every required component was structurally complete
     */
    private boolean function() {
        final Marker function = this.open();
        this.bump();
        boolean valid = true;
        boolean arrow = false;
        if (this.context.kind() != XiniKind.L_PAREN) {
            this.context.expected("`(`", null);
            this.complete(this.open(), XiniKind.ERROR);
            valid = false;
        } else if (this.context.closer(this.parser().currentIndex()) < 0) {
            this.context.expected("a closing `)`", null);
            final Marker error = this.open();
            this.bump();
            this.complete(error, XiniKind.ERROR);
            valid = false;
        } else {
            final int closer = this.context.closer(this.parser().currentIndex());
            this.bump();
            final int previous = this.context.narrow(closer);
            final int start = this.parser().currentIndex();
            while (!this.context.atBound()) {
                this.context.poll(this.parser().currentIndex() - start);
                final int before = this.parser().position();
                valid &= this.groupedType();
                if (this.context.kind() == XiniKind.COMMA) {
                    this.bump();
                } else if (!this.context.atBound()) {
                    this.context.expected("`,` or `)`", null);
                    this.context.skipTo(closer);
                    valid = false;
                }
                if (this.parser().position() == before && !this.context.atBound()) {
                    final Marker error = this.open();
                    this.bump();
                    this.complete(error, XiniKind.ERROR);
                    valid = false;
                }
            }
            this.context.widen(previous);
            this.bump();
        }
        if (this.context.kind() == XiniKind.ARROW) {
            arrow = true;
            this.bump();
            valid &= this.openType();
        }
        if (!arrow) {
            this.optionalMarks();
        }
        this.complete(function, XiniKind.FUNCTION_TYPE);
        return valid;
    }

    /**
     * Reports the foreign never-type spelling and retains it in an error node.
     *
     * @return {@code false}
     */
    private boolean neverSpelling() {
        this.context.expected("a type", "the never type is written `never`");
        final Marker error = this.open();
        this.bump();
        this.complete(error, XiniKind.ERROR);
        return false;
    }

    /**
     * Reports a missing type and creates a zero-width recovery node.
     *
     * @return {@code false}
     */
    private boolean missingType() {
        this.context.expected("a type", null);
        this.complete(this.open(), XiniKind.ERROR);
        return false;
    }

    /**
     * Consumes one identifier in a type-name position and reserves {@code Self} outside library files.
     */
    private void typeName() {
        final int index = this.parser().currentIndex();
        if (!this.context.library() && this.parser().tokens().textEquals(index, "Self")) {
            this.context.report(Diagnostic.builder(XiniScriptSyntaxCodes.RESERVED_FOR_LATER,
                            XiniScriptSyntaxCodes.RESERVED_FOR_LATER.message(Arg.code("word", "Self")))
                    .label(Label.primary(this.context.span(index)))
                    .help("write the type's name")
                    .build());
        }
        this.context.name();
    }

    /**
     * Consumes every direct optional marker iteratively.
     */
    private void optionalMarks() {
        final int start = this.parser().currentIndex();
        while (this.context.kind() == XiniKind.QUESTION || this.context.kind() == XiniKind.QUESTION_QUESTION) {
            this.context.poll(this.parser().currentIndex() - start);
            this.bump();
        }
    }

    /**
     * Handles a refused recursive type without invoking framework overflow recovery.
     *
     * @return {@code false}
     */
    private boolean tooDeep() {
        final int index = this.parser().currentIndex();
        this.context.tooDeep(index, this.context.openChain() > ScriptContext.MAX_OPEN_CHAIN);
        final int target = this.refusedTypeEnd(index);
        if (target > index) {
            this.context.skipTo(target);
        } else {
            this.complete(this.open(), XiniKind.ERROR);
        }
        return false;
    }

    /**
     * Finds the exclusive recovery end of one refused type atom without recursive parsing.
     *
     * @param start raw index of the type atom
     * @return exclusive raw index at or before the active bound
     */
    private int refusedTypeEnd(final int start) {
        final int closer = this.context.closer(start);
        if (closer > start) {
            return this.context.next(closer);
        }
        if (this.context.kindAt(start) == XiniKind.FN) {
            return this.refusedFunctionEnd(start);
        }
        if (this.context.kindAt(start) != XiniKind.IDENT) {
            return this.context.next(start);
        }
        int cursor = this.context.next(start);
        if (this.context.kindAt(cursor) != XiniKind.LT) {
            return cursor;
        }
        int depth = 0;
        int distance = 0;
        do {
            this.context.poll(distance);
            final XiniKind kind = this.context.kindAt(cursor);
            if (kind == XiniKind.LT) {
                depth++;
            } else if (kind == XiniKind.GT) {
                depth--;
            }
            cursor = this.context.next(cursor);
            distance++;
        } while (this.context.kindAt(cursor) != XiniKind.EOF && depth > 0);
        return cursor;
    }

    /**
     * Finds the exclusive recovery end of one refused function type without recursive parsing.
     *
     * <p>Matched parameter and grouped return types are skipped as whole units. Generic delimiters are counted so a
     * comma in a return type argument does not end the function type.
     *
     * @param start raw index of the {@code fn} token
     * @return exclusive raw index at or before the active bound
     */
    private int refusedFunctionEnd(final int start) {
        int cursor = start;
        int angles = 0;
        int distance = 0;
        while (this.context.kindAt(cursor) != XiniKind.EOF) {
            this.context.poll(distance);
            final XiniKind kind = this.context.kindAt(cursor);
            if (angles == 0 && (kind == XiniKind.SEMI || kind == XiniKind.COMMA
                    || kind == XiniKind.R_PAREN || kind == XiniKind.GT)) {
                return cursor;
            }
            final int closer = this.context.closer(cursor);
            if (closer > cursor) {
                cursor = this.context.next(closer);
            } else {
                if (kind == XiniKind.LT) {
                    angles++;
                } else if (kind == XiniKind.GT && angles > 0) {
                    angles--;
                }
                cursor = this.context.next(cursor);
            }
            distance++;
        }
        return cursor;
    }

    /**
     * Finds a dotted qualifier ending in {@code ::} without consuming input.
     *
     * @param start raw index of the first identifier
     * @return raw index of the qualifier's {@code ::}, or {@code -1}
     */
    private int qualifierEnd(final int start) {
        int cursor = this.context.next(start);
        while (this.context.kindAt(cursor) == XiniKind.DOT) {
            this.context.poll(cursor - start);
            final int name = this.context.next(cursor);
            if (this.context.kindAt(name) != XiniKind.IDENT) {
                return -1;
            }
            cursor = this.context.next(name);
        }
        return this.context.kindAt(cursor) == XiniKind.COLON_COLON ? cursor : -1;
    }
}
