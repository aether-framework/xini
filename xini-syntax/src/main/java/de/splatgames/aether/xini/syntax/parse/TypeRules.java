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
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniTypeSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.Set;

/**
 * Parses type annotations and guarded recursive type references.
 *
 * <p>The grammar accepts qualified names, arbitrary non-empty generic argument lists and repeated optional markers.
 * Meaning, arity and known names are checked above the syntax layer. Every recursive reference enters a parser nesting
 * scope, and recovery retains malformed tokens in an error node.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TypeRules extends ParserBase<XiniKind> {

    /**
     * The names of the built-in types, as {@code de.splatgames.aether.xini.model.type.XiniType#builtIn} knows them.
     *
     * @since 0.2.0
     */
    private static final Set<String> BUILT_IN = Set.of("string", "char", "bool", "boolean", "i8", "i16", "i32", "int",
            "i64", "long", "u8", "u16", "u32", "u64", "f32", "float", "f64", "double", "bigint", "decimal", "duration",
            "period", "size", "date", "time", "datetime", "offsetdatetime", "path");

    /**
     * Number of tokens between cancellation polls.
     *
     * @since 0.2.0
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Shared line state used for bounded reports and raw lookups.
     */
    @NotNull
    private final LineContext line;

    /**
     * Whether malformed references currently belong to a unit-declaration head.
     */
    private boolean unitHead;

    /**
     * Whether the file may have a type of its own named {@code List} or {@code Map}, or {@code null} before the first
     * question.
     *
     * @since 0.2.0
     */
    @Nullable
    private Boolean ownCollection;

    /**
     * Whether the owning unit rule already reported the malformed head.
     */
    private boolean unitQuiet;

    /**
     * Creates type rules over the parser and line state of the containing grammar.
     *
     * @param parser parser to drive
     * @param line shared line state
     * @throws NullPointerException if an argument is {@code null}
     */
    TypeRules(@NotNull final Parser parser, @NotNull final LineContext line) {
        super(parser, XiniKind.KINDS);
        this.line = Objects.requireNonNull(line, "line");
    }

    /**
     * Parses a colon and its optional recovered type reference.
     */
    void annotation() {
        final Marker annotation = this.open();
        this.bump();
        final boolean complete = this.reference();
        if (this.line.onLine() && !this.rawAt(XiniKind.EQUALS)) {
            if (complete && !this.line.flagged()) {
                this.malformed("`=` or the end of the line");
            }
            final Marker error = this.open();
            while (this.line.onLine() && !this.rawAt(XiniKind.EQUALS)) {
                final int before = this.parser().position();
                this.bump();
                this.parser().requireAdvanced(before);
            }
            this.complete(error, XiniKind.ERROR);
        } else if (!complete) {
            this.complete(this.open(), XiniKind.ERROR);
        }
        this.complete(annotation, XiniKind.TYPE_ANNOTATION);
    }

    /**
     * Parses a unit declaration's colon and base-type reference without consuming following head tokens.
     *
     * @param quiet whether an earlier head error suppresses a type diagnostic
     * @return {@code true} when the complete syntactic reference was read
     */
    boolean baseType(final boolean quiet) {
        final Marker annotation = this.open();
        this.bump();
        this.unitHead = true;
        this.unitQuiet = quiet;
        final boolean complete;
        try {
            complete = this.reference();
        } finally {
            this.unitHead = false;
            this.unitQuiet = false;
        }
        if (!complete) {
            this.complete(this.open(), XiniKind.ERROR);
        }
        this.complete(annotation, XiniKind.TYPE_ANNOTATION);
        return complete;
    }

    /**
     * Parses one recursively nested type reference without crossing its physical line.
     *
     * <p>The starter check precedes nesting recovery. Invalid delimiters therefore remain ordinary line recovery rather
     * than becoming the framework's balanced overflow group, which could otherwise consume a later entry.
     *
     * @return {@code true} when the complete syntactic reference was read
     */
    private boolean reference() {
        if (!this.line.onLine() || !this.rawAt(XiniKind.IDENT)) {
            this.malformed("a type name", this.bracketedType());
            return false;
        }
        try (final NestingScope scope = this.nest()) {
            if (scope.overflowed()) {
                return false;
            }
            final Marker reference = this.open();
            final Marker qualifier = this.open();
            this.bump();
            boolean dotted = false;
            while (this.line.onLine() && this.rawAt(XiniKind.DOT)) {
                dotted = true;
                this.bump();
                if (!this.rawAt(XiniKind.IDENT)) {
                    this.malformed("a name");
                    qualifier.abandon();
                    this.complete(reference, XiniKind.TYPE_REFERENCE);
                    return false;
                }
                this.bump();
            }
            if (this.line.onLine() && this.rawAt(XiniKind.COLON_COLON)) {
                this.bump();
                this.complete(qualifier, XiniKind.TYPE_QUALIFIER);
                if (!this.rawAt(XiniKind.IDENT)) {
                    this.malformed("a type name");
                    this.complete(reference, XiniKind.TYPE_REFERENCE);
                    return false;
                }
                this.bump();
            } else {
                qualifier.abandon();
                if (dotted) {
                    this.malformed("`::`");
                    this.complete(reference, XiniKind.TYPE_REFERENCE);
                    return false;
                }
            }
            if (this.line.onLine() && this.rawAt(XiniKind.LT)) {
                final Marker arguments = this.open();
                this.bump();
                boolean argumentComplete = this.reference();
                while (argumentComplete && this.line.onLine() && this.rawAt(XiniKind.COMMA)) {
                    this.bump();
                    argumentComplete = this.reference();
                }
                if (!argumentComplete) {
                    if (this.line.onLine() && this.rawAt(XiniKind.GT)) {
                        final Marker error = this.open();
                        this.bump();
                        this.complete(error, XiniKind.ERROR);
                    }
                    this.complete(arguments, XiniKind.TYPE_ARGUMENTS);
                    this.complete(reference, XiniKind.TYPE_REFERENCE);
                    return false;
                }
                if (this.line.onLine() && this.rawAt(XiniKind.GT)) {
                    this.bump();
                } else {
                    this.malformed("`,` or `>`");
                    this.complete(arguments, XiniKind.TYPE_ARGUMENTS);
                    this.complete(reference, XiniKind.TYPE_REFERENCE);
                    return false;
                }
                this.complete(arguments, XiniKind.TYPE_ARGUMENTS);
            }
            while (this.line.onLine() && this.rawAt(XiniKind.QUESTION)) {
                this.bump();
            }
            this.complete(reference, XiniKind.TYPE_REFERENCE);
            return true;
        }
    }

    /**
     * Reports malformed type syntax at the current token or line insertion point.
     *
     * @param expected expected syntactic form
     */
    private void malformed(@NotNull final String expected) {
        this.malformed(expected, null);
    }

    /**
     * Reports one malformed type and what to write instead.
     *
     * @param expected expected grammar text
     * @param list the list type that a name in brackets means, or {@code null} for none
     * @since 0.2.0
     */
    @SuppressWarnings("CheckReturnValue")
    private void malformed(@NotNull final String expected, @Nullable final String list) {
        if ((this.line.onLine() && this.line.flagged()) || this.unitQuiet) {
            return;
        }
        final XiniTypeSyntaxCodes code = this.unitHead ? XiniTypeSyntaxCodes.MALFORMED_UNIT_DECLARATION
                : XiniTypeSyntaxCodes.MALFORMED_TYPE;
        final Diagnostic.Builder builder = Diagnostic.builder(code, code.message(this.unitHead
                        ? Arg.text("expected", expected) : Arg.text("problem", expected + " is missing here")))
                .label(Label.primary(this.line.onLine()
                        ? this.line.span(this.line.index()) : this.parser().insertionSpan()));
        if (list != null) {
            final Span opening = this.line.span(this.line.index());
            final Span closing = this.line.span(this.line.nextOnLine(this.line.nextOnLine(this.line.index())));
            builder.help("a list type is written `" + list + "`")
                    .suggest(TextFixes.likely("Change to `" + list + "`",
                            TextEdit.replace(Span.of(opening.unit(), opening.start(), closing.end()), list)));
        }
        this.line.report(builder.build());
    }

    /**
     * Returns the list type that is meant by a name in brackets, such as {@code [int]}.
     *
     * <p>Before the value a bracket has no token kind of its own, so the text decides. The type is given only when the
     * line has a complete type with it: the name is a built-in type, everything around the brackets is a {@code List}
     * or the value of a {@code Map} with string keys, and the value or the end of the line follows.
     *
     * @return the list type, or {@code null} when the position holds anything else
     * @since 0.2.0
     */
    @Nullable
    private String bracketedType() {
        if (this.unitHead || !this.line.onLine() || !"[".equals(this.line.text(this.line.index()))) {
            return null;
        }
        final int name = this.line.nextOnLine(this.line.index());
        if (name < 0 || !BUILT_IN.contains(this.line.text(name))) {
            return null;
        }
        final int closer = this.line.nextOnLine(name);
        return closer < 0 || !"]".equals(this.line.text(closer)) || !this.closes(closer, this.enclosing())
                || this.hidesCollection() ? null : "List<" + this.line.text(name) + ">";
    }

    /**
     * Counts the lists and maps that are open around the current token.
     *
     * @return the number, or {@code -1} when anything else stands between the colon and the token
     * @since 0.2.0
     */
    private int enclosing() {
        int depth = 0;
        int index = this.previous(this.line.index());
        while (index >= 0 && this.line.kindAt(index) != XiniKind.COLON) {
            String constructor = "List";
            if (this.line.kindAt(index) == XiniKind.COMMA) {
                constructor = "Map";
                index = this.previous(index);
                if (index < 0 || !"string".equals(this.line.text(index))) {
                    return -1;
                }
                index = this.previous(index);
            }
            if (index < 0 || this.line.kindAt(index) != XiniKind.LT) {
                return -1;
            }
            index = this.previous(index);
            if (index < 0 || !constructor.equals(this.line.text(index))) {
                return -1;
            }
            index = this.previous(index);
            depth++;
        }
        return index < 0 ? -1 : depth;
    }

    /**
     * Returns whether the type ends properly after a closing bracket.
     *
     * @param closer raw index of the bracket
     * @param depth number of open lists and maps, or {@code -1}
     * @return whether each of them is closed and the value or the end of the line follows
     * @since 0.2.0
     */
    private boolean closes(final int closer, final int depth) {
        int index = this.line.nextOnLine(closer);
        for (int level = 0; level <= depth; level++) {
            if (level > 0) {
                if (index < 0 || this.line.kindAt(index) != XiniKind.GT) {
                    return false;
                }
                index = this.line.nextOnLine(index);
            }
            if (index >= 0 && this.line.kindAt(index) == XiniKind.QUESTION) {
                index = this.line.nextOnLine(index);
            }
        }
        return depth >= 0 && (index < 0 || this.line.kindAt(index) == XiniKind.EQUALS);
    }

    /**
     * Returns the significant token before another one.
     *
     * @param index raw token index
     * @return raw index of the token before it, or {@code -1}
     * @since 0.2.0
     */
    private int previous(final int index) {
        int before = index - 1;
        while (before >= 0 && this.parser().tokens().kind(before).isTrivia()) {
            before--;
        }
        return before;
    }

    /**
     * Returns whether the file may have a type of its own named {@code List} or {@code Map}.
     *
     * <p>Every use of these names without type arguments counts, and so does a declaration. The tokens are read once
     * for a file.
     *
     * @return whether such a type is possible
     * @since 0.2.0
     */
    private boolean hidesCollection() {
        if (this.ownCollection == null) {
            this.ownCollection = this.findCollection();
        }
        return this.ownCollection;
    }

    /**
     * Reads the tokens of the file for {@link #hidesCollection()}.
     *
     * @return whether a type named {@code List} or {@code Map} is possible
     * @since 0.2.0
     */
    private boolean findCollection() {
        final TokenInput tokens = this.parser().tokens();
        boolean named = false;
        boolean declares = false;
        for (int index = 0; index < tokens.size(); index++) {
            if (index % POLL_INTERVAL == 0) {
                this.parser().options().cancellation().checkCancelled();
            }
            if (tokens.kind(index).isTrivia()) {
                continue;
            }
            if (named && this.line.kindAt(index) != XiniKind.LT) {
                return true;
            }
            named = tokens.textEquals(index, "List") || tokens.textEquals(index, "Map");
            if (named && declares) {
                return true;
            }
            declares = tokens.textEquals(index, "struct") || tokens.textEquals(index, "enum")
                    || tokens.textEquals(index, "unit");
        }
        return named;
    }

    /**
     * Reports whether the current raw token has one declaration kind.
     *
     * <p>Raw lookup avoids charging each enclosing generic level for the same malformed token. A consuming operation
     * resets parser fuel, but recovery may return through many nested references without consuming that token.
     *
     * @param kind declaration kind to match
     * @return {@code true} when the current raw token has {@code kind}
     */
    private boolean rawAt(@NotNull final XiniKind kind) {
        return this.line.kindAt(this.line.index()) == kind;
    }
}
