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
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.xini.syntax.diagnostic.ExpectedTexts;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Parses script statements, item declarations and structured section-level script bodies.
 *
 * <p>Items are accepted only in a lexer-delimited {@code script { }} region. Statement and declaration loops are
 * iterative, raw recovery scans move forward and poll cancellation, and recursive expression, pattern, type and block
 * entries remain guarded by their owning rule families. Script source is retained as inert syntax and is never
 * evaluated. Instances are confined to one parser thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptRules extends ParserBase<XiniKind> {

    /**
     * Maximum number of significant tokens consumed as one reserved generic-parameter list.
     */
    private static final int GENERIC_SCAN_LIMIT = 64;

    /**
     * Words of other languages that begin a declaration XINI writes in another way.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final List<String> BORROWED_ITEMS = List.of("class", "interface", "unsafe");

    /**
     * Words of other languages that stand in front of a parameter.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final List<String> BORROWED_PARAMETERS = List.of("ref", "move");

    /**
     * Shared bounded script-region state.
     */
    @NotNull
    private final ScriptContext context;

    /**
     * Expression grammar used by bodies and initializers.
     */
    @NotNull
    private final ExpressionRules expressions;

    /**
     * Block and control-flow grammar used by function bodies.
     */
    @NotNull
    private final BlockRules blocks;

    /**
     * Full script type grammar.
     */
    @NotNull
    private final ScriptTypeRules types;

    /**
     * Creates the mutually recursive statement and item rules.
     *
     * @param parser parser to drive
     * @param context shared bounded script state
     * @param expressions expression grammar
     * @param blocks block grammar
     * @param types type grammar
     * @throws NullPointerException if an argument is {@code null}
     */
    ScriptRules(@NotNull final Parser parser,
                @NotNull final ScriptContext context,
                @NotNull final ExpressionRules expressions,
                @NotNull final BlockRules blocks,
                @NotNull final ScriptTypeRules types) {
        super(Objects.requireNonNull(parser, "parser"), XiniKind.KINDS);
        this.context = Objects.requireNonNull(context, "context");
        this.expressions = Objects.requireNonNull(expressions, "expressions");
        this.blocks = Objects.requireNonNull(blocks, "blocks");
        this.types = Objects.requireNonNull(types, "types");
    }

    /**
     * Parses a section-level function body beginning at its parameter list.
     *
     * @param regionEnd exclusive lexer-provided body bound
     * @return whether the closing brace of the region was found behind a block that has none
     * @throws IllegalStateException if the cursor does not lie before {@code regionEnd}
     */
    boolean functionBody(final int regionEnd) {
        this.enterBody(regionEnd);
        boolean closed = false;
        try {
            if (this.context.kind() != XiniKind.L_PAREN
                    && this.context.kindAt(this.context.next(this.parser().currentIndex())) == XiniKind.L_PAREN) {
                this.consumeErrorToken();
            }
            final int parameters = this.parser().currentIndex();
            this.parameterList(false);
            final boolean result = this.context.kind() == XiniKind.ARROW;
            if (result) {
                this.bump();
                this.types.type();
            }
            this.reservedWhere();
            closed = this.context.closedBehindParameters(parameters, this.parser().currentIndex());
            if (this.context.kind() == XiniKind.EQUALS) {
                this.bump();
                final int saved = this.blocks.enterBody(true);
                try {
                    this.expressions.expression();
                } finally {
                    this.blocks.restoreContext(saved);
                }
            } else if (this.context.braceAt() != -1) {
                closed |= this.context.closedAfterRepair(this.context.braceAt());
                final int saved = this.blocks.enterBody(true);
                try {
                    this.blocks.body(ScriptContext.FUNCTION_HEADER);
                } finally {
                    this.blocks.restoreContext(saved);
                }
            } else if (this.context.kind() == XiniKind.L_BRACE) {
                this.context.skipTo(Integer.MAX_VALUE);
            } else {
                this.context.expectedBody("`=`, `->` or a block", ScriptContext.FUNCTION_HEADER, null,
                        this.context.atBound() ? result ? "{ todo() }" : "{ }" : null);
            }
            this.trailing("the end of the function");
        } finally {
            this.context.leave();
        }
        return closed;
    }

    /**
     * Parses a section-level check body beginning at its equals sign.
     *
     * @param regionEnd exclusive lexer-provided body bound
     * @throws IllegalStateException if the cursor does not lie before {@code regionEnd}
     */
    void checkBody(final int regionEnd) {
        this.enterBody(regionEnd);
        try {
            if (this.context.kind() != XiniKind.EQUALS
                    && this.context.kindAt(this.context.next(this.parser().currentIndex())) == XiniKind.EQUALS) {
                this.consumeErrorToken();
            }
            if (this.context.kind() == XiniKind.EQUALS) {
                this.bump();
            } else {
                this.context.expected("`=`", null);
            }
            final int saved = this.blocks.enterBody(false);
            try {
                this.expressions.expression();
            } finally {
                this.blocks.restoreContext(saved);
            }
            this.trailing("the end of the check");
        } finally {
            this.context.leave();
        }
    }

    /**
     * Parses every declaration in a top-level script item block.
     *
     * @param regionEnd exclusive raw bound before the block's lexer-marked closer
     * @return whether the closing brace of the region was found behind a block that has none
     * @throws IllegalStateException if the cursor does not lie before {@code regionEnd}
     */
    boolean itemBlock(final int regionEnd) {
        this.enterBody(regionEnd);
        boolean closed = false;
        try {
            this.blocks.bodyContext(false);
            final int start = this.parser().currentIndex();
            while (!this.context.atBound()) {
                this.context.poll(this.parser().currentIndex() - start);
                if (this.context.closesRegion()) {
                    closed = true;
                    continue;
                }
                final int before = this.parser().position();
                this.item();
                if (this.parser().position() == before && !this.context.atBound()) {
                    this.context.unexpected("an item", null, null);
                    this.consumeErrorToken();
                }
            }
        } finally {
            this.context.leave();
        }
        return closed;
    }

    /**
     * Parses and error-wraps an item encountered in statement position.
     *
     * @return completed enclosing error node
     */
    @NotNull
    CompletedMarker misplacedItem() {
        final int start = this.parser().currentIndex();
        if (!this.context.mayNest()) {
            this.context.tooDeep(start, this.context.openChain() > ScriptContext.MAX_OPEN_CHAIN);
            final Marker error = this.open();
            this.skipItem();
            return this.complete(error, XiniKind.ERROR);
        }
        this.context.report(Diagnostic.builder(XiniScriptSyntaxCodes.ITEM_OUTSIDE_SCRIPT_BLOCK,
                        XiniScriptSyntaxCodes.ITEM_OUTSIDE_SCRIPT_BLOCK.message())
                .label(Label.primary(this.context.span(start)))
                .help("move it into a `script { }` block")
                .build());
        final CompletedMarker item = this.item();
        final Marker error = item.precede();
        return this.complete(error, XiniKind.ERROR);
    }

    /**
     * Reports whether the cursor begins a script declaration.
     *
     * @return {@code true} for an attribute, visibility marker or declaration keyword
     */
    boolean startsItem() {
        return startsItemKind(this.context.kind());
    }

    /**
     * Enters one non-empty script region at the current cursor.
     *
     * @param regionEnd exclusive raw region end
     * @throws IllegalStateException if the interval precondition is broken
     */
    private void enterBody(final int regionEnd) {
        final int start = this.parser().currentIndex();
        if (start >= regionEnd) {
            throw new IllegalStateException("a structured body must start before its region end");
        }
        this.context.enter(start, regionEnd);
    }

    /**
     * Parses one declaration including its leading attributes and optional visibility.
     *
     * @return completed declaration or recovery node
     */
    @NotNull
    private CompletedMarker item() {
        final Marker declaration = this.open();
        this.attributes();
        final boolean pub;
        final boolean pubAllowed;
        final Marker publicToken;
        if (this.context.kind() == XiniKind.PUB) {
            final int publicIndex = this.parser().currentIndex();
            final int nextIndex = this.context.next(publicIndex);
            final XiniKind nextKind = this.context.kindAt(nextIndex);
            pubAllowed = nextKind == XiniKind.FN || nextKind == XiniKind.STRUCT || nextKind == XiniKind.ENUM
                    || nextKind == XiniKind.CONST || nextKind == XiniKind.TYPE || this.startsUnitDeclaration(nextIndex)
                    || nextKind == XiniKind.EOF;
            if (!pubAllowed) {
                this.reportExpectedAt(publicIndex, "`fn`, `struct`, `enum`, `const` or `type`",
                        "`pub` applies to `fn`, `struct`, `enum`, `const` and `type` items");
            }
            publicToken = this.open();
            this.bump();
            pub = true;
        } else {
            publicToken = null;
            pubAllowed = true;
            pub = false;
        }

        final XiniKind kind = this.context.kind();
        if (publicToken != null) {
            if (pubAllowed) {
                publicToken.abandon();
            } else {
                this.complete(publicToken, XiniKind.ERROR);
            }
        }

        return switch (kind) {
            case FN -> this.functionDeclaration(declaration, false);
            case STRUCT -> this.structDeclaration(declaration);
            case ENUM -> this.enumDeclaration(declaration);
            case CONST -> this.constDeclaration(declaration);
            case TYPE -> this.typeAliasDeclaration(declaration);
            case IMPL -> this.implDeclaration(declaration);
            case USE -> this.useDeclaration(declaration);
            case EXTERN -> this.externDeclaration(declaration);
            case IDENT -> this.identifierItem(declaration, pub);
            case LET -> this.invalidItem(declaration, "an item",
                    "statements stand in a function body or a computed value");
            case SEMI -> this.semicolonItem(declaration);
            default -> this.invalidItem(declaration, "an item", null);
        };
    }

    /**
     * Parses every consecutive item attribute.
     */
    private void attributes() {
        final int start = this.parser().currentIndex();
        while (this.context.kind() == XiniKind.AT || this.context.kind() == XiniKind.HASH) {
            this.context.poll(this.parser().currentIndex() - start);
            final int before = this.parser().position();
            if (this.context.kind() == XiniKind.HASH) {
                this.libraryAttribute();
            } else {
                this.attribute();
            }
            if (this.parser().position() == before && !this.context.atBound()) {
                this.consumeErrorToken();
            }
        }
    }

    /**
     * Parses one attribute and its optional plain-string argument list.
     */
    private void attribute() {
        final Marker attribute = this.open();
        this.bump();
        if (this.context.kind() != XiniKind.IDENT) {
            this.context.expected("an attribute name", null);
            this.complete(attribute, XiniKind.ERROR);
            return;
        }
        final int name = this.parser().currentIndex();
        final TokenInput tokens = this.parser().tokens();
        if (!tokens.textEquals(name, "volatile") && !tokens.textEquals(name, "deprecated")
                && !tokens.textEquals(name, "allow")) {
            final String spelling = "@" + cut(tokens.text(name), 60);
            this.context.report(Diagnostic.builder(XiniScriptSyntaxCodes.UNKNOWN_ATTRIBUTE,
                            XiniScriptSyntaxCodes.UNKNOWN_ATTRIBUTE.message(Arg.code("name", spelling)))
                    .label(Label.primary(this.context.span(name)))
                    .build());
        }
        this.bump();
        if (this.context.kind() == XiniKind.L_PAREN
                && this.context.closer(this.parser().currentIndex()) >= 0) {
            final int opener = this.parser().currentIndex();
            final int closer = this.context.closer(opener);
            this.bump();
            final int previous = this.context.narrow(closer);
            final int start = this.parser().currentIndex();
            while (!this.context.atBound()) {
                this.context.poll(this.parser().currentIndex() - start);
                if (this.context.kind() == XiniKind.STRING) {
                    this.bump();
                } else {
                    this.context.expected("a plain string", null);
                    this.skipToComma(closer);
                }
                if (this.context.kind() == XiniKind.COMMA) {
                    this.bump();
                } else if (!this.context.atBound()) {
                    this.context.expected("`,` or `)`", null);
                    this.skipToComma(closer);
                }
            }
            this.context.close(previous, opener);
        } else if (this.context.kind() == XiniKind.L_PAREN) {
            this.context.expected("`)`", null);
            this.consumeErrorToken();
        }
        this.complete(attribute, XiniKind.ATTRIBUTE);
    }

    /**
     * Parses one library attribute of the form {@code #[name]} or {@code #[name(key = "text", ...)]}.
     *
     * <p>The lexer produces the number sign only directly before a left bracket.
     *
     * @since 0.2.0
     */
    private void libraryAttribute() {
        final Marker attribute = this.open();
        this.bump();
        final int opener = this.parser().currentIndex();
        final int closer = this.context.closer(opener);
        if (this.context.kind() != XiniKind.L_BRACKET || closer < 0) {
            this.context.expected("an attribute that ends with `]`", null);
            this.complete(attribute, XiniKind.LIBRARY_ATTRIBUTE);
            if (this.context.kind() == XiniKind.L_BRACKET) {
                this.consumeErrorToken();
            }
            return;
        }
        this.bump();
        final int previous = this.context.narrow(closer);
        if (this.context.kind() == XiniKind.IDENT) {
            this.bump();
            if (this.context.kind() == XiniKind.L_PAREN
                    && this.context.closer(this.parser().currentIndex()) >= 0) {
                this.libraryArguments();
            }
            if (!this.context.atBound()) {
                this.context.expected("`]`", null);
                this.context.skipTo(closer);
            }
        } else {
            this.context.expected("an attribute name", null);
            this.context.skipTo(closer);
        }
        this.context.close(previous, opener);
        this.complete(attribute, XiniKind.LIBRARY_ATTRIBUTE);
    }

    /**
     * Parses the matched argument list of one library attribute.
     *
     * @since 0.2.0
     */
    private void libraryArguments() {
        final int opener = this.parser().currentIndex();
        final int closer = this.context.closer(opener);
        this.bump();
        final int previous = this.context.narrow(closer);
        final int start = this.parser().currentIndex();
        while (!this.context.atBound()) {
            this.context.poll(this.parser().currentIndex() - start);
            this.libraryArgument(closer);
            if (this.context.kind() == XiniKind.COMMA) {
                this.bump();
            } else if (!this.context.atBound()) {
                this.context.expected("`,` or `)`", null);
                this.skipOnLine(closer);
            }
        }
        this.context.close(previous, opener);
    }

    /**
     * Parses one named plain-string argument of a library attribute.
     *
     * @param closer raw closer of the argument list
     * @since 0.2.0
     */
    private void libraryArgument(final int closer) {
        if (this.context.kind() != XiniKind.IDENT) {
            this.context.expected("an argument name", null);
            this.skipToComma(closer);
            return;
        }
        this.bump();
        if (this.context.kind() != XiniKind.EQUALS) {
            this.context.expected("`=`", null);
            this.skipToComma(closer);
            return;
        }
        this.bump();
        if (this.context.kind() == XiniKind.STRING) {
            this.bump();
        } else {
            this.context.expected("a plain string", null);
            this.skipToComma(closer);
        }
    }

    /**
     * Parses one function declaration or implementation method.
     *
     * @param declaration open declaration marker
     * @param method whether {@code self} is accepted as the first parameter
     * @return completed function declaration
     */
    @NotNull
    private CompletedMarker functionDeclaration(@NotNull final Marker declaration, final boolean method) {
        final String borrowed = this.borrowedFunction();
        if (borrowed != null) {
            this.context.borrowedWord(borrowed, XiniKind.FN);
        } else {
            this.bump();
        }
        final int name = this.parser().currentIndex();
        this.requiredName();
        if (this.context.kind() == XiniKind.LT && this.jointFromPrevious()) {
            this.typeParameters();
        }
        this.parameterList(method);
        final boolean result = this.context.kind() == XiniKind.ARROW;
        if (result) {
            this.bump();
            this.types.type();
        }
        if (this.context.library()) {
            this.whereClause();
            if (this.context.kind() == XiniKind.SEMI) {
                this.bump();
                return this.complete(declaration, XiniKind.FN_DECL);
            }
        } else {
            this.reservedWhere();
        }
        final int saved = this.blocks.enterBody(true);
        try {
            if (this.context.braceAt() != -1) {
                this.blocks.body(ScriptContext.FUNCTION_HEADER);
            } else if (this.context.kind() == XiniKind.EQUALS) {
                this.bump();
                this.expressions.expression();
                this.itemSemicolon();
            } else {
                this.context.expectedBody(this.context.library() ? "a block, `=` or `;`" : "a block or `=`",
                        ScriptContext.FUNCTION_HEADER, this.noBody(name, null),
                        this.smallestBody(false, result ? "{ todo() }" : "{ }"));
            }
        } finally {
            this.blocks.restoreContext(saved);
        }
        return this.complete(declaration, XiniKind.FN_DECL);
    }

    /**
     * Parses one named-field structure declaration.
     *
     * @param declaration open declaration marker
     * @return completed structure declaration
     */
    @NotNull
    private CompletedMarker structDeclaration(@NotNull final Marker declaration) {
        this.bump();
        final int name = this.parser().currentIndex();
        this.requiredName();
        if (this.context.kind() == XiniKind.LT && this.jointFromPrevious()) {
            this.genericParameters();
        }
        final int opener = this.context.braceAt();
        if (opener == -1) {
            this.context.expectedBody("`{`", ScriptContext.LINE_END,
                    this.noBody(name, "tuple structs are not supported; declare named fields"),
                    this.smallestBody(false, "{ }"));
            this.skipItem();
            return this.complete(declaration, XiniKind.STRUCT_DECL);
        }
        this.fieldList(opener);
        return this.complete(declaration, XiniKind.STRUCT_DECL);
    }

    /**
     * Parses one enumeration declaration and its variants.
     *
     * @param declaration open declaration marker
     * @return completed enumeration declaration
     */
    @NotNull
    private CompletedMarker enumDeclaration(@NotNull final Marker declaration) {
        this.bump();
        final int name = this.parser().currentIndex();
        this.requiredName();
        if (this.context.kind() == XiniKind.LT && this.jointFromPrevious()) {
            this.typeParameters();
        }
        final int opener = this.context.braceAt();
        if (opener == -1) {
            this.context.expectedBody("`{`", ScriptContext.LINE_END, this.noBody(name, null),
                    this.smallestBody(false, "{ }"));
            this.skipItem();
            return this.complete(declaration, XiniKind.ENUM_DECL);
        }
        final int closer = this.context.closer(opener);
        this.context.openBrace(opener, ScriptContext.LINE_END);
        final int previous = this.context.narrow(closer);
        final int start = this.parser().currentIndex();
        while (!this.context.atBound()) {
            this.context.poll(this.parser().currentIndex() - start);
            final int before = this.parser().position();
            this.variant(closer);
            if (this.context.kind() == XiniKind.COMMA) {
                this.bump();
            } else if (!this.context.atBound()) {
                this.context.expected("`,` or `}`", null);
                this.skipOnLine(closer);
            }
            if (this.parser().position() == before && !this.context.atBound()) {
                this.consumeErrorToken();
            }
        }
        this.context.close(previous, opener);
        return this.complete(declaration, XiniKind.ENUM_DECL);
    }

    /**
     * Parses one constant declaration.
     *
     * @param declaration open declaration marker
     * @return completed constant declaration
     */
    @NotNull
    private CompletedMarker constDeclaration(@NotNull final Marker declaration) {
        this.bump();
        this.requiredName();
        if (this.context.kind() == XiniKind.COLON) {
            this.bump();
        } else {
            this.context.expected("`:`", "a constant needs a type");
        }
        this.types.type();
        if (this.context.library() && this.context.kind() == XiniKind.SEMI) {
            this.bump();
            return this.complete(declaration, XiniKind.CONST_DECL);
        }
        if (this.context.kind() == XiniKind.EQUALS) {
            this.bump();
        } else {
            this.context.expected("`=`", null);
        }
        final int saved = this.blocks.enterBody(false);
        try {
            this.expressions.expression();
        } finally {
            this.blocks.restoreContext(saved);
        }
        this.itemSemicolon();
        return this.complete(declaration, XiniKind.CONST_DECL);
    }

    /**
     * Parses one concrete type alias declaration.
     *
     * @param declaration open declaration marker
     * @return completed type alias declaration
     */
    @NotNull
    private CompletedMarker typeAliasDeclaration(@NotNull final Marker declaration) {
        this.bump();
        this.requiredName();
        if (this.context.kind() == XiniKind.LT && this.jointFromPrevious()) {
            this.typeParameters();
        }
        if (this.context.library() && this.context.kind() == XiniKind.SEMI) {
            this.bump();
            return this.complete(declaration, XiniKind.TYPE_ALIAS_DECL);
        }
        if (this.context.kind() == XiniKind.EQUALS) {
            this.bump();
        } else {
            this.context.expected("`=`", null);
        }
        this.types.type();
        this.itemSemicolon();
        return this.complete(declaration, XiniKind.TYPE_ALIAS_DECL);
    }

    /**
     * Parses one inherent implementation and its member declarations.
     *
     * <p>In a library file the receiver is any type; everywhere else it is one name.
     *
     * @param declaration open declaration marker
     * @return completed implementation declaration
     */
    @NotNull
    private CompletedMarker implDeclaration(@NotNull final Marker declaration) {
        this.bump();
        if (this.context.kind() == XiniKind.LT) {
            this.typeParameters();
        }
        if (this.context.library()) {
            this.types.type();
        } else {
            this.requiredName();
            if (this.context.kind() == XiniKind.LT) {
                this.genericParameters();
            }
        }
        if (this.context.kind() == XiniKind.FOR) {
            final int index = this.parser().currentIndex();
            this.reportReservedPhrase(index, "impl ... for", "trait implementations are reserved for a later version");
            final int brace = this.findLevelZero(XiniKind.L_BRACE, null);
            final Marker error = this.open();
            this.consumeUntil(brace);
            this.complete(error, XiniKind.ERROR);
        }
        final int opener = this.context.braceAt();
        if (opener == -1) {
            this.context.expectedBody("`{`", ScriptContext.LINE_END, null, this.smallestBody(true, "{ }"));
            this.skipItem();
            return this.complete(declaration, XiniKind.IMPL_DECL);
        }
        this.context.openBrace(opener, ScriptContext.LINE_END);
        final int previous = this.context.narrow(this.context.closer(opener));
        final int start = this.parser().currentIndex();
        while (!this.context.atBound()) {
            this.context.poll(this.parser().currentIndex() - start);
            final int before = this.parser().position();
            this.methodItem();
            if (this.parser().position() == before && !this.context.atBound()) {
                this.consumeErrorToken();
            }
        }
        this.context.close(previous, opener);
        return this.complete(declaration, XiniKind.IMPL_DECL);
    }

    /**
     * Parses one member of an implementation: a method, or in a library file also a constant.
     */
    private void methodItem() {
        final Marker method = this.open();
        this.attributes();
        if (this.context.kind() == XiniKind.PUB) {
            final Marker error = this.open();
            this.context.expected("`fn`", "methods are as visible as their type");
            this.bump();
            this.complete(error, XiniKind.ERROR);
        }
        if (this.context.kind() == XiniKind.FN || this.borrowedFunction() != null) {
            this.functionDeclaration(method, true);
        } else if (this.context.library() && this.context.kind() == XiniKind.CONST) {
            this.constDeclaration(method);
        } else {
            this.context.unexpected(this.context.library() ? "`fn` or `const`" : "`fn`", null, null);
            this.skipItem();
            this.complete(method, XiniKind.ERROR);
        }
    }

    /**
     * Parses one named-file item import.
     *
     * @param declaration open declaration marker
     * @return completed use declaration
     */
    @NotNull
    private CompletedMarker useDeclaration(@NotNull final Marker declaration) {
        this.bump();
        final int separator = this.qualifierEnd(this.parser().currentIndex());
        if (separator < 0) {
            this.context.expected("a module path", "`use` imports from a named file: `use app.base::Name;`");
        } else {
            final Marker qualifier = this.open();
            final int start = this.parser().currentIndex();
            while (!this.context.atBound() && this.parser().currentIndex() <= separator) {
                this.context.poll(this.parser().currentIndex() - start);
                if (this.context.kind() == XiniKind.IDENT) {
                    this.context.name();
                } else {
                    this.bump();
                }
            }
            this.complete(qualifier, XiniKind.TYPE_QUALIFIER);
        }
        this.requiredNameWithHelp("there are no glob imports");
        if (this.context.kind() == XiniKind.AS) {
            this.bump();
            this.requiredName();
        }
        if (this.context.kind() == XiniKind.COLON_COLON) {
            this.context.expected("`;`", "`use` imports one item of a module");
            this.skipItem();
        } else {
            this.itemSemicolon();
        }
        return this.complete(declaration, XiniKind.USE_DECL);
    }

    /**
     * Parses an external function or capability declaration.
     *
     * @param declaration open declaration marker
     * @return completed external declaration
     */
    @NotNull
    private CompletedMarker externDeclaration(@NotNull final Marker declaration) {
        this.bump();
        if (this.context.kind() == XiniKind.FN) {
            this.bump();
            this.requiredName();
            this.parameterList(false);
            if (this.context.kind() == XiniKind.ARROW) {
                this.bump();
                this.types.type();
            }
            if (this.context.kind() == XiniKind.L_BRACE
                    && this.context.closer(this.parser().currentIndex()) >= 0) {
                this.context.expected("`;`", "an `extern fn` is declared without a body");
                final Marker error = this.open();
                this.consumeMatchedGroup();
                this.complete(error, XiniKind.ERROR);
            } else {
                this.itemSemicolon();
            }
            return this.complete(declaration, XiniKind.EXTERN_FN_DECL);
        }
        if (this.context.kind() != XiniKind.IDENT) {
            this.context.expected("`fn`, `clock`, `random` or `env`", null);
            this.skipItem();
            return this.complete(declaration, XiniKind.EXTERN_CAPABILITY_DECL);
        }
        final int name = this.parser().currentIndex();
        final TokenInput tokens = this.parser().tokens();
        final boolean env = tokens.textEquals(name, "env");
        final boolean plain = tokens.textEquals(name, "clock") || tokens.textEquals(name, "random");
        if (!env && !plain) {
            this.context.expected("`fn`, `clock`, `random` or `env`", null);
            this.context.name();
            this.skipItem();
            return this.complete(declaration, XiniKind.EXTERN_CAPABILITY_DECL);
        }
        this.context.name();
        if (env) {
            this.stringArguments(true);
        } else if (this.context.kind() == XiniKind.L_PAREN
                && this.context.closer(this.parser().currentIndex()) >= 0) {
            this.context.expected("`;`", "`clock` and `random` capabilities take no arguments");
            final Marker error = this.open();
            this.consumeMatchedGroup();
            this.complete(error, XiniKind.ERROR);
        }
        this.itemSemicolon();
        return this.complete(declaration, XiniKind.EXTERN_CAPABILITY_DECL);
    }

    /**
     * Reports whether one cursor position begins a data-layer unit declaration.
     *
     * @param unit raw cursor position to inspect
     * @return whether the position has the unit declaration shape
     */
    private boolean startsUnitDeclaration(final int unit) {
        final int name = this.context.next(unit);
        final int delimiter = this.context.next(name);
        return this.context.kindAt(unit) == XiniKind.IDENT && this.parser().tokens().textEquals(unit, "unit")
                && this.context.kindAt(name) == XiniKind.IDENT
                && (this.context.kindAt(delimiter) == XiniKind.COLON
                || this.context.kindAt(delimiter) == XiniKind.L_BRACE);
    }

    /**
     * Finds the word that other languages have for {@code fn} at the cursor.
     *
     * @return the word in front of a name with parameters, or {@code null}
     * @since 0.2.0
     */
    @Nullable
    private String borrowedFunction() {
        final int index = this.parser().currentIndex();
        final String word = this.context.wordAt(index, ReservedWords.BORROWED_FUNCTION);
        return word != null && this.context.beforeName()
                && this.context.kindAt(this.context.next(this.context.next(index))) == XiniKind.L_PAREN ? word : null;
    }

    /**
     * Classifies a declaration-shaped identifier at item start.
     *
     * @param declaration open declaration marker
     * @param pub whether an invalid public marker preceded it
     * @return completed recovery declaration
     */
    @NotNull
    private CompletedMarker identifierItem(@NotNull final Marker declaration, final boolean pub) {
        final int unit = this.parser().currentIndex();
        if (this.startsUnitDeclaration(unit)) {
            this.context.report(Diagnostic.builder(XiniScriptSyntaxCodes.UNIT_DECLARATION_IN_SCRIPT,
                            XiniScriptSyntaxCodes.UNIT_DECLARATION_IN_SCRIPT.message())
                    .label(Label.primary(this.context.span(unit)))
                    .help("a unit declaration stands at file level, outside `script { }`")
                    .build());
            this.skipUnit();
            return this.complete(declaration, XiniKind.ERROR);
        }
        final String function = this.borrowedFunction();
        if (function != null) {
            return this.functionDeclaration(declaration, false);
        }
        if (ReservedWords.startsReservedItem(this.parser().tokens(), unit)
                || this.context.wordAt(unit, BORROWED_ITEMS) != null) {
            this.context.reportReserved(unit);
            this.skipItem();
            return this.complete(declaration, XiniKind.ERROR);
        }
        this.context.unexpected("an item", pub ? null : "declarations start with an item keyword", null);
        this.skipItem();
        return this.complete(declaration, XiniKind.ERROR);
    }

    /**
     * Parses one invalid item start and skips its declaration-shaped extent.
     *
     * @param declaration open declaration marker
     * @param expected fixed expected-syntax phrase
     * @param help optional repair guidance
     * @return completed recovery node
     */
    @NotNull
    private CompletedMarker invalidItem(@NotNull final Marker declaration,
                                        @NotNull final String expected,
                                        @Nullable final String help) {
        this.context.unexpected(expected, help, null);
        this.skipItem();
        return this.complete(declaration, XiniKind.ERROR);
    }

    /**
     * Retains one stray semicolon between declarations.
     *
     * @param declaration open declaration marker
     * @return completed recovery node
     */
    @NotNull
    private CompletedMarker semicolonItem(@NotNull final Marker declaration) {
        this.context.unexpected("an item", "an item that ends with `}` needs no `;`", null);
        this.bump();
        return this.complete(declaration, XiniKind.ERROR);
    }

    /**
     * Parses a parenthesized function parameter list.
     *
     * @param method whether a leading {@code self} is accepted
     */
    private void parameterList(final boolean method) {
        final boolean opened = this.context.kind() == XiniKind.L_PAREN
                && this.context.closer(this.parser().currentIndex()) >= 0;
        final int unopened = opened ? -1 : this.context.unopenedParameters();
        if (!opened && unopened < 0) {
            this.context.expected("`(`", null);
            return;
        }
        final Marker parameters = this.open();
        final int opener = this.parser().currentIndex();
        final int closer = opened ? this.context.closer(opener) : unopened;
        if (opened) {
            this.bump();
        } else {
            this.context.missingParameterOpener();
        }
        final int previous = this.context.narrow(closer);
        final int start = this.parser().currentIndex();
        boolean first = true;
        while (!this.context.atBound()) {
            this.context.poll(this.parser().currentIndex() - start);
            final int before = this.parser().position();
            if (method && first && this.context.kind() == XiniKind.SELF) {
                this.bump();
            } else if (method && first && this.context.kind() == XiniKind.MUT
                    && this.context.kindAt(this.context.next(this.parser().currentIndex())) == XiniKind.SELF) {
                if (this.context.library()) {
                    this.bump();
                    this.bump();
                } else {
                    final int mut = this.parser().currentIndex();
                    this.reportReservedPhrase(mut, "mut self",
                            "return a new value instead; methods take `self` by value");
                    final Marker error = this.open();
                    this.bump();
                    this.bump();
                    this.complete(error, XiniKind.ERROR);
                }
            } else if (this.context.kind() == XiniKind.SELF) {
                this.context.expected("a parameter name",
                        "`self` is the first parameter of a method in an `impl` block");
                this.consumeErrorToken();
            } else if (this.context.kind() == XiniKind.IDENT) {
                if (this.context.wordAt(this.parser().currentIndex(), BORROWED_PARAMETERS) != null
                        && this.context.beforeName()) {
                    this.context.usedName();
                }
                final Marker parameter = this.open();
                this.context.name();
                if (this.context.kind() == XiniKind.COLON) {
                    this.bump();
                } else {
                    this.context.expected("`:`", "parameters are annotated with their type");
                }
                this.types.type();
                this.complete(parameter, XiniKind.PARAM);
            } else {
                this.context.expected("a parameter name", null);
                this.skipToComma(closer);
            }
            first = false;
            if (this.context.kind() == XiniKind.COMMA) {
                this.bump();
            } else if (!this.context.atBound()) {
                this.context.expected("`,` or `)`", null);
                this.skipOnLine(closer);
            }
            if (this.parser().position() == before && !this.context.atBound()) {
                this.consumeErrorToken();
            }
        }
        if (opened) {
            this.context.close(previous, opener);
        } else {
            this.context.widen(previous);
            this.bump();
        }
        this.complete(parameters, XiniKind.PARAM_LIST);
    }

    /**
     * Parses one matched named-field list.
     *
     * @param opener opening brace, or the number of the list without one
     */
    private void fieldList(final int opener) {
        final int closer = this.context.closer(opener);
        this.context.openBrace(opener, ScriptContext.LINE_END);
        final int previous = this.context.narrow(closer);
        final int start = this.parser().currentIndex();
        while (!this.context.atBound()) {
            this.context.poll(this.parser().currentIndex() - start);
            final int before = this.parser().position();
            this.field();
            if (this.context.kind() == XiniKind.COMMA) {
                this.bump();
            } else if (!this.context.atBound()) {
                this.context.expected("`,` or `}`", null);
                this.skipOnLine(closer);
            }
            if (this.parser().position() == before && !this.context.atBound()) {
                this.consumeErrorToken();
            }
        }
        this.context.close(previous, opener);
    }

    /**
     * Parses one named and typed field declaration.
     */
    private void field() {
        final Marker field = this.open();
        if (this.context.kind() == XiniKind.IDENT) {
            this.context.name();
        } else {
            this.context.expected("a name", null);
            this.complete(field, XiniKind.ERROR);
            return;
        }
        if (this.context.kind() == XiniKind.COLON) {
            this.bump();
        } else {
            this.context.expected("`:`", null);
        }
        this.types.type();
        this.complete(field, XiniKind.FIELD_DECL);
    }

    /**
     * Parses one unit, tuple or named-field enumeration variant.
     *
     * @param enclosingCloser raw closer of the variant list
     */
    private void variant(final int enclosingCloser) {
        final Marker variant = this.open();
        this.requiredName();
        if (this.context.kind() == XiniKind.L_PAREN
                && this.context.closer(this.parser().currentIndex()) >= 0) {
            this.typeList(XiniKind.R_PAREN);
        } else if (this.context.braceAt() != -1) {
            this.fieldList(this.context.braceAt());
        }
        if (this.context.kind() == XiniKind.EQUALS) {
            this.context.expected("`,` or `}`", "explicit discriminants are not supported");
            this.skipToComma(enclosingCloser);
        }
        this.complete(variant, XiniKind.VARIANT);
    }

    /**
     * Parses a matched comma-separated type list.
     *
     * @param closerKind expected closer token kind
     */
    private void typeList(@NotNull final XiniKind closerKind) {
        final int opener = this.parser().currentIndex();
        final int closer = this.context.closer(opener);
        this.bump();
        final int previous = this.context.narrow(closer);
        final int start = this.parser().currentIndex();
        while (!this.context.atBound()) {
            this.context.poll(this.parser().currentIndex() - start);
            final int before = this.parser().position();
            this.types.type();
            if (this.context.kind() == XiniKind.COMMA) {
                this.bump();
            } else if (!this.context.atBound()) {
                this.context.expected("`,` or " + closerKind.kind().display(), null);
                this.skipOnLine(closer);
            }
            if (this.parser().position() == before && !this.context.atBound()) {
                this.consumeErrorToken();
            }
        }
        this.context.close(previous, opener);
    }

    /**
     * Parses one optional matched string-argument list.
     *
     * @param requireOne whether an empty list is malformed
     */
    private void stringArguments(final boolean requireOne) {
        if (this.context.kind() != XiniKind.L_PAREN
                || this.context.closer(this.parser().currentIndex()) < 0) {
            this.context.expected("a variable name string", null);
            this.complete(this.open(), XiniKind.ERROR);
            return;
        }
        final int opener = this.parser().currentIndex();
        final int closer = this.context.closer(opener);
        this.bump();
        final int previous = this.context.narrow(closer);
        final int start = this.parser().currentIndex();
        int count = 0;
        while (!this.context.atBound()) {
            this.context.poll(this.parser().currentIndex() - start);
            if (this.context.kind() == XiniKind.STRING) {
                this.bump();
                count++;
            } else {
                this.context.expected("a plain string", null);
                this.skipToComma(closer);
            }
            if (this.context.kind() == XiniKind.COMMA) {
                this.bump();
            } else if (!this.context.atBound()) {
                this.context.expected("`,` or `)`", null);
                this.skipOnLine(closer);
            }
        }
        if (requireOne && count == 0) {
            this.context.expected("a variable name string", null);
            this.complete(this.open(), XiniKind.ERROR);
        }
        this.context.close(previous, opener);
    }

    /**
     * Reports and consumes one reserved generic-parameter list.
     */
    private void genericParameters() {
        final int start = this.parser().currentIndex();
        this.context.report(Diagnostic.builder(XiniScriptSyntaxCodes.GENERICS_RESERVED,
                        XiniScriptSyntaxCodes.GENERICS_RESERVED.message())
                .label(Label.primary(this.context.span(start)))
                .help("write the concrete type")
                .build());
        this.context.skipTo(this.genericEnd(start));
    }

    /**
     * Finds the end of one angle-bracketed list without parsing it.
     *
     * <p>The scan stops behind the matching closer, before the next part of a declaration, or at its fixed token limit.
     *
     * @param start raw index of the opening angle bracket
     * @return exclusive raw end of the list
     * @since 0.2.0
     */
    private int genericEnd(final int start) {
        int cursor = start;
        int depth = 0;
        int count = 0;
        while (this.context.kindAt(cursor) != XiniKind.EOF && count < GENERIC_SCAN_LIMIT) {
            this.context.poll(count);
            final XiniKind kind = this.context.kindAt(cursor);
            if (kind == XiniKind.LT) {
                depth++;
            } else if (kind == XiniKind.GT) {
                depth--;
                if (depth == 0) {
                    cursor = this.context.next(cursor);
                    break;
                }
            } else if (depth <= 1 && cursor != start
                    && (kind == XiniKind.L_PAREN || kind == XiniKind.L_BRACE
                    || kind == XiniKind.EQUALS || kind == XiniKind.SEMI)) {
                break;
            }
            cursor = this.context.next(cursor);
            count++;
        }
        return cursor;
    }

    /**
     * Parses the type parameters of a library declaration, or rejects them as reserved in every other file.
     *
     * @since 0.2.0
     */
    private void typeParameters() {
        if (!this.context.library()) {
            this.genericParameters();
            return;
        }
        final int start = this.parser().currentIndex();
        final int end = this.genericEnd(start);
        final Marker parameters = this.open();
        this.bump();
        this.typeParameter();
        boolean reported = false;
        while (true) {
            final XiniKind kind = this.context.kind();
            if (kind == XiniKind.COMMA) {
                this.context.poll(this.parser().currentIndex() - start);
                this.bump();
                this.typeParameter();
            } else if (kind == XiniKind.GT) {
                this.bump();
                break;
            } else if (this.parser().currentIndex() >= end || kind == XiniKind.EOF) {
                if (!reported) {
                    this.context.expected("`,` or `>`", null);
                }
                break;
            } else {
                if (!reported) {
                    this.context.expected("`,` or `>`", null);
                    reported = true;
                }
                this.skipToSeparator(end);
            }
        }
        this.complete(parameters, XiniKind.TYPE_PARAM_LIST);
    }

    /**
     * Skips the tokens of a damaged type parameter up to the next separator of the list.
     *
     * <p>Nested angle brackets stay inside the skipped part, so the closer of the list is found again.
     *
     * @param end exclusive raw end of the list
     * @since 0.2.0
     */
    private void skipToSeparator(final int end) {
        final Marker error = this.open();
        int depth = 0;
        int distance = 0;
        while (this.parser().currentIndex() < end && this.context.kind() != XiniKind.EOF) {
            final XiniKind kind = this.context.kind();
            if (depth == 0 && (kind == XiniKind.COMMA || kind == XiniKind.GT)) {
                break;
            }
            if (kind == XiniKind.LT) {
                depth++;
            } else if (kind == XiniKind.GT) {
                depth--;
            }
            this.context.poll(distance++);
            this.bump();
        }
        this.complete(error, XiniKind.ERROR);
    }

    /**
     * Parses one type parameter and its optional bound.
     *
     * @since 0.2.0
     */
    private void typeParameter() {
        if (this.context.kind() != XiniKind.IDENT) {
            this.context.expected("a type parameter name", null);
            this.complete(this.open(), XiniKind.ERROR);
            return;
        }
        final Marker parameter = this.open();
        this.context.name();
        if (this.context.kind() == XiniKind.COLON) {
            this.bump();
            this.bound();
        }
        this.complete(parameter, XiniKind.TYPE_PARAM);
    }

    /**
     * Parses the name of one bound.
     *
     * @return whether a name was present
     * @since 0.2.0
     */
    private boolean bound() {
        if (this.context.kind() == XiniKind.IDENT) {
            this.context.name();
            return true;
        }
        this.context.expected("a bound", null);
        this.complete(this.open(), XiniKind.ERROR);
        return false;
    }

    /**
     * Parses the optional {@code where} clause behind the head of a library function.
     *
     * @since 0.2.0
     */
    private void whereClause() {
        if (this.context.kind() != XiniKind.IDENT
                || !this.parser().tokens().textEquals(this.parser().currentIndex(), "where")) {
            return;
        }
        final Marker clause = this.open();
        this.bump();
        if (this.context.kind() == XiniKind.IDENT) {
            this.context.name();
            if (this.context.kind() == XiniKind.COLON) {
                this.bump();
                if (!this.bound()) {
                    this.context.skipTo(this.clauseEnd());
                }
            } else {
                this.context.expected("`:`", null);
                this.context.skipTo(this.clauseEnd());
            }
        } else {
            this.context.expected("a type parameter name", null);
            this.context.skipTo(this.clauseEnd());
        }
        this.complete(clause, XiniKind.WHERE_CLAUSE);
    }

    /**
     * Finds the token behind a malformed clause: a function body, a semicolon or the next declaration.
     *
     * @return raw index of that token, or the active bound
     * @since 0.2.0
     */
    private int clauseEnd() {
        int cursor = this.parser().currentIndex();
        final int start = cursor;
        while (this.context.kindAt(cursor) != XiniKind.EOF) {
            this.context.poll(cursor - start);
            final XiniKind kind = this.context.kindAt(cursor);
            if (kind == XiniKind.EQUALS || kind == XiniKind.L_BRACE || kind == XiniKind.SEMI || startsItemKind(kind)) {
                return cursor;
            }
            cursor = this.context.after(cursor);
        }
        return cursor;
    }

    /**
     * Reports and skips a reserved {@code where} clause behind a declaration head.
     */
    private void reservedWhere() {
        if (this.context.kind() != XiniKind.IDENT
                || !this.parser().tokens().textEquals(this.parser().currentIndex(), "where")) {
            return;
        }
        final int index = this.parser().currentIndex();
        this.context.reportReserved(index);
        final int target = this.findLevelZero(XiniKind.EQUALS, XiniKind.L_BRACE);
        this.context.skipTo(target);
    }

    /**
     * Requires and consumes one identifier name.
     */
    private void requiredName() {
        this.requiredNameWithHelp("a name cannot be a reserved word");
    }

    /**
     * Requires one name with contextual repair guidance.
     *
     * <p>A rejected keyword is retained in recovery, while structural punctuation remains available to the rule that
     * owns it.
     *
     * @param help help used for a rejected token
     */
    private void requiredNameWithHelp(@NotNull final String help) {
        if (this.context.kind() == XiniKind.IDENT) {
            this.context.name();
            return;
        }
        this.context.expected("a name", help);
        if (XiniKindSets.SCRIPT_KEYWORDS.contains(this.context.kind().kind())) {
            this.consumeErrorToken();
        } else {
            this.complete(this.open(), XiniKind.ERROR);
        }
    }

    /**
     * Requires an item semicolon but preserves a following declaration for the item loop.
     */
    private void itemSemicolon() {
        if (this.context.kind() == XiniKind.SEMI) {
            this.bump();
        } else {
            this.context.expectedSemicolon("`;`",
                    "inside `script { }` a line terminator is whitespace; end the item with `;`",
                    this.context.atBound() || startsItemKind(this.context.kind()));
            this.complete(this.open(), XiniKind.ERROR);
        }
    }

    /**
     * Reports one reserved fixed phrase at its first token.
     *
     * @param index raw token index
     * @param phrase canonical phrase argument
     * @param help fixed repair guidance
     */
    private void reportReservedPhrase(final int index,
                                      @NotNull final String phrase,
                                      @NotNull final String help) {
        this.context.report(Diagnostic.builder(XiniScriptSyntaxCodes.RESERVED_FOR_LATER,
                        XiniScriptSyntaxCodes.RESERVED_FOR_LATER.message(Arg.code("word", phrase)))
                .label(Label.primary(this.context.span(index)))
                .help(help)
                .build());
    }

    /**
     * Reports an expected-syntax diagnostic anchored at the current token.
     *
     * @param index raw token index
     * @param expected fixed expected phrase
     * @param help repair guidance
     */
    private void reportExpectedAt(final int index,
                                  @NotNull final String expected,
                                  @NotNull final String help) {
        final String found = XiniKind.of(this.parser().tokens().kind(index)).kind().display();
        this.context.report(Diagnostic.builder(XiniScriptSyntaxCodes.EXPECTED_SYNTAX,
                        ExpectedTexts.expected(XiniScriptSyntaxCodes.EXPECTED_SYNTAX, expected, found))
                .label(Label.primary(this.context.span(index)))
                .help(help)
                .build());
    }

    /**
     * Reports and retains tokens remaining after a complete section-level body.
     *
     * @param expected fixed expected-end phrase
     */
    private void trailing(@NotNull final String expected) {
        if (this.context.atBound()) {
            return;
        }
        this.context.unexpected(expected, null, null);
        int cursor = this.parser().currentIndex();
        final int start = cursor;
        while (this.context.kindAt(cursor) != XiniKind.EOF) {
            this.context.poll(cursor - start);
            cursor = this.context.next(cursor);
        }
        this.context.skipTo(cursor);
    }

    /**
     * Says that the declaration on the line before has no body.
     *
     * @param name raw index of what stands in the place of the declared name
     * @param otherwise help for a declaration that goes on in its line, or {@code null}
     * @return the help for the missing body
     * @since 0.2.0
     */
    @Nullable
    private String noBody(final int name, @Nullable final String otherwise) {
        if (!this.context.startsLine() || XiniKind.of(this.parser().tokens().kind(name)) != XiniKind.IDENT) {
            return otherwise;
        }
        return "`" + this.parser().tokens().text(name) + "` has no body";
    }

    /**
     * Decides whether a declaration without an opening brace lacks its whole body.
     *
     * @param methods whether the body holds methods, so that a function belongs to it
     * @param body smallest body of the declaration
     * @return the body when the next declaration or the end follows, {@code null} when the inside of the body follows
     * @since 0.2.0
     */
    @Nullable
    private String smallestBody(final boolean methods, @NotNull final String body) {
        final XiniKind kind = this.context.kind();
        return this.context.atBound() || startsItemKind(kind) && !(methods && kind == XiniKind.FN) ? body : null;
    }

    /**
     * Skips one malformed item while preserving the next declaration start.
     */
    private void skipItem() {
        if (this.context.atBound()) {
            return;
        }
        int cursor = this.parser().currentIndex();
        final int start = cursor;
        boolean consumed = false;
        while (this.context.kindAt(cursor) != XiniKind.EOF) {
            this.context.poll(cursor - start);
            final XiniKind kind = this.context.kindAt(cursor);
            if ((consumed || this.context.startsLine(cursor)) && startsItemKind(kind)) {
                break;
            }
            final boolean block = kind == XiniKind.L_BRACE && this.context.closer(cursor) > cursor;
            cursor = this.context.after(cursor);
            if (kind == XiniKind.SEMI || block) {
                break;
            }
            consumed = true;
        }
        this.consumeUntil(cursor);
    }

    /**
     * Skips one data-layer unit declaration through its matched body when possible.
     */
    private void skipUnit() {
        int cursor = this.parser().currentIndex();
        final int start = cursor;
        while (this.context.kindAt(cursor) != XiniKind.EOF) {
            this.context.poll(cursor - start);
            final XiniKind kind = this.context.kindAt(cursor);
            if (cursor != this.parser().currentIndex() && startsItemKind(kind)) {
                break;
            }
            final boolean block = kind == XiniKind.L_BRACE && this.context.closer(cursor) > cursor;
            cursor = this.context.after(cursor);
            if (kind == XiniKind.SEMI || block) {
                break;
            }
        }
        this.consumeUntil(cursor);
    }

    /**
     * Skips what stands behind an element on the same line, up to the next comma.
     *
     * <p>On a later line the next element begins, and only the comma before it is missing.
     *
     * @param closer raw index of the closer of the list
     * @since 0.2.0
     */
    private void skipOnLine(final int closer) {
        if (!this.context.startsLine()) {
            this.skipToComma(closer);
        }
    }

    /**
     * Skips list content to a top-level comma or known closer.
     *
     * @param closer raw list closer
     */
    private void skipToComma(final int closer) {
        int cursor = this.parser().currentIndex();
        final int start = cursor;
        while (cursor < closer && this.context.kindAt(cursor) != XiniKind.COMMA) {
            this.context.poll(cursor - start);
            cursor = this.context.after(cursor);
        }
        this.context.skipTo(cursor);
    }

    /**
     * Consumes the matched group at the cursor without recursively parsing it.
     */
    private void consumeMatchedGroup() {
        this.consumeUntil(this.context.after(this.parser().currentIndex()));
    }

    /**
     * Consumes significant tokens up to one exclusive raw target.
     *
     * @param target exclusive raw target, or the active bound when negative
     */
    private void consumeUntil(final int target) {
        final int start = this.parser().currentIndex();
        if (target < 0) {
            while (!this.context.atBound()) {
                this.context.poll(this.parser().currentIndex() - start);
                this.bump();
            }
            return;
        }
        while (!this.context.atBound() && this.parser().currentIndex() < target) {
            this.context.poll(this.parser().currentIndex() - start);
            this.bump();
        }
    }

    /**
     * Finds the first level-zero target kind while jumping matched groups.
     *
     * @param first first target kind
     * @param second optional second target kind
     * @return raw target index, or the active bound
     */
    private int findLevelZero(@NotNull final XiniKind first, @Nullable final XiniKind second) {
        int cursor = this.parser().currentIndex();
        final int start = cursor;
        while (this.context.kindAt(cursor) != XiniKind.EOF) {
            this.context.poll(cursor - start);
            final XiniKind kind = this.context.kindAt(cursor);
            if (kind == first || kind == second) {
                return cursor;
            }
            cursor = this.context.after(cursor);
        }
        return cursor;
    }

    /**
     * Finds the qualifier separator of a use path.
     *
     * @param start raw first identifier index
     * @return raw {@code ::} index, or {@code -1}
     */
    private int qualifierEnd(final int start) {
        if (this.context.kindAt(start) != XiniKind.IDENT) {
            return -1;
        }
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

    /**
     * Tests whether the current token is joint with its raw predecessor.
     *
     * @return {@code true} when the predecessor carries the joint flag
     */
    private boolean jointFromPrevious() {
        final int index = this.parser().currentIndex();
        int previous = index - 1;
        final TokenInput tokens = this.parser().tokens();
        while (previous >= 0 && tokens.kind(previous).isTrivia()) {
            this.context.poll(index - previous);
            previous--;
        }
        return previous >= 0 && (tokens.flags(previous) & TokenFlags.JOINT_WITH_NEXT) != 0;
    }

    /**
     * Consumes one unexpected token in a recovery node.
     */
    private void consumeErrorToken() {
        final Marker error = this.open();
        this.bump();
        this.complete(error, XiniKind.ERROR);
    }

    /**
     * Tests token kinds that begin a script declaration.
     *
     * @param kind declaration kind
     * @return whether the kind starts an item
     */
    private static boolean startsItemKind(@NotNull final XiniKind kind) {
        return switch (kind) {
            case AT, HASH, PUB, FN, STRUCT, ENUM, CONST, TYPE, IMPL, USE, EXTERN -> true;
            default -> false;
        };
    }

    /**
     * Cuts source-derived identifier text without splitting a surrogate pair.
     *
     * @param text source text
     * @param limit maximum UTF-16 units
     * @return original or safely shortened text
     */
    @NotNull
    private static String cut(@NotNull final String text, final int limit) {
        if (text.length() <= limit) {
            return text;
        }
        int end = limit;
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end);
    }
}
