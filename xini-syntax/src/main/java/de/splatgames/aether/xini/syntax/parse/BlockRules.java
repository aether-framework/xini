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
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Parses script blocks, statements and control-flow expressions.
 *
 * <p>The statement loop is the single seam that later statement forms extend. Block-like expressions at statement
 * start end at their closing brace, while the same forms remain ordinary operands elsewhere. Directly parsed forms
 * open a prechecked nesting scope because they do not pass through Pratt parsing. Loop and function context is explicit
 * and restored around every nested body. Instances are confined to one parser thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BlockRules extends ParserBase<XiniKind> {

    /**
     * No loop may receive a jump.
     */
    private static final int LOOP_NONE = 0;

    /**
     * An unconditional loop may receive a valued break.
     */
    private static final int LOOP_VALUE = 1;

    /**
     * A conditional loop accepts only valueless jumps.
     */
    private static final int LOOP_OTHER = 2;

    /**
     * Tokens that begin a statement and continue none.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final KindSet STATEMENT_STARTS = XiniKind.KINDS.setOf(XiniKind.LET, XiniKind.RETURN, XiniKind.BREAK,
            XiniKind.CONTINUE, XiniKind.IF, XiniKind.MATCH, XiniKind.FOR, XiniKind.WHILE, XiniKind.LOOP,
            XiniKind.IDENT);

    /**
     * Words of other languages that declare a variable.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final List<String> BORROWED_LET = List.of("var", "val");

    /**
     * Types in lower case that other languages write in front of a variable.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final List<String> SMALL_TYPES = List.of("short", "byte", "bigint", "bool", "boolean", "char",
            "date", "datetime", "decimal", "double", "duration", "f32", "f64", "float", "i8", "i16", "i32", "i64",
            "int", "long", "offsetdatetime", "path", "period", "size", "string", "time", "u8", "u16", "u32", "u64",
            "uri");

    /**
     * Expressions that give a value other than {@code ()}, which their shape alone proves.
     *
     * <p>A call and a name can give {@code ()}, and a parenthesised or a tuple expression can be {@code ()}.
     *
     * @since 0.2.0
     */
    @NotNull private static final KindSet SURE_VALUES = XiniKind.KINDS.setOf(XiniKind.LITERAL_EXPR,
            XiniKind.TEMPLATE_EXPR, XiniKind.BINARY_EXPR, XiniKind.PREFIX_EXPR, XiniKind.LIST_EXPR,
            XiniKind.MAP_EXPR, XiniKind.STRUCT_EXPR, XiniKind.CLOSURE_EXPR, XiniKind.RANGE_EXPR, XiniKind.FIELD_EXPR,
            XiniKind.INDEX_EXPR);

    /**
     * Expressions of {@link #SURE_VALUES} that may still have the type {@code ()}, such as the element of a list.
     *
     * @since 0.2.0
     */
    @NotNull private static final KindSet UNTYPED_VALUES = XiniKind.KINDS.setOf(XiniKind.FIELD_EXPR,
            XiniKind.INDEX_EXPR);

    /**
     * Shared script-region state.
     */
    @NotNull
    private final ScriptContext context;

    /**
     * Expression rules used for every head and body expression.
     */
    @NotNull
    private final ExpressionRules expressions;

    /**
     * Pattern rules used by bindings, loops and match arms.
     */
    @NotNull
    private final PatternRules patterns;

    /**
     * Type rules used by typed local bindings.
     */
    @NotNull
    private final ScriptTypeRules types;

    /**
     * Statement and item rules installed after mutually recursive construction.
     */
    @Nullable
    private ScriptRules items;

    /**
     * Whether return is valid in the current body.
     */
    private boolean functionContext;

    /**
     * Kind of loop targeted by a jump in the current body.
     */
    private int loopContext = LOOP_NONE;

    /**
     * Whether the most recent statement-list parse ended in a tail expression.
     */
    private boolean tail;

    /**
     * Raw index of the final statement terminator when no tail exists.
     */
    private int lastStatementToken = -1;

    /**
     * Raw index of the latest terminator behind an expression that is surely a value without it.
     *
     * @since 0.2.0
     */
    private int valueSemicolon = -1;

    /**
     * Whether the expression in front of {@link #valueSemicolon} surely has another type than {@code ()}.
     *
     * @since 0.2.0
     */
    private boolean typedValue;

    /**
     * Creates block rules over one parser and the mutually recursive rule families.
     *
     * @param parser parser to drive
     * @param context shared script state
     * @param expressions expression rules
     * @param patterns pattern rules
     * @param types type rules
     * @throws NullPointerException if an argument is {@code null}
     */
    BlockRules(@NotNull final Parser parser,
               @NotNull final ScriptContext context,
               @NotNull final ExpressionRules expressions,
               @NotNull final PatternRules patterns,
               @NotNull final ScriptTypeRules types) {
        super(Objects.requireNonNull(parser, "parser"), XiniKind.KINDS);
        this.context = Objects.requireNonNull(context, "context");
        this.expressions = Objects.requireNonNull(expressions, "expressions");
        this.patterns = Objects.requireNonNull(patterns, "patterns");
        this.types = Objects.requireNonNull(types, "types");
    }

    /**
     * Installs the mutually recursive statement and item rules once construction is complete.
     *
     * @param items rules bound to the same parser and context
     * @throws NullPointerException if {@code items} is {@code null}
     * @throws IllegalStateException if rules were already installed
     */
    void items(@NotNull final ScriptRules items) {
        if (this.items != null) {
            throw new IllegalStateException("script item rules are already installed");
        }
        this.items = Objects.requireNonNull(items, "items");
    }

    /**
     * Parses statements and an optional tail expression through the active bound.
     *
     * <p>A block-like statement needs no semicolon: a following token that starts a {@code let} or an expression
     * belongs to the next statement. Every recovery branch consumes a token before continuing, including an unmatched
     * block opener that produced a zero-width error.
     */
    void statements() {
        this.tail = false;
        this.lastStatementToken = -1;
        final int start = this.parser().currentIndex();
        while (!this.context.atBound()) {
            this.context.poll(this.parser().currentIndex() - start);
            final int before = this.parser().position();
            final ScriptRules itemRules = this.requireItems();
            if (this.context.kind() == XiniKind.LET || this.startsBorrowedLet()) {
                this.letStatement();
                continue;
            }
            if (this.startsTypedVariable()) {
                this.typedVariable();
                continue;
            }
            if (itemRules.startsItem()) {
                itemRules.misplacedItem();
                continue;
            }
            if (!isBlockLikeStart(this.context.kind()) && !this.startsBorrowedMatch(false)
                    && this.assignmentStatement()) {
                continue;
            }
            if (this.context.kind() == XiniKind.SEMI) {
                final Marker empty = this.open();
                this.lastStatementToken = this.parser().currentIndex();
                this.bump();
                this.complete(empty, XiniKind.EMPTY_STMT);
                continue;
            }

            final boolean blockLike = isBlockLikeStart(this.context.kind()) || this.startsBorrowedMatch(false);
            final CompletedMarker expression = blockLike ? this.scopedBlockLike() : this.expressions.expression();
            if (this.context.atBound()) {
                this.tail = true;
                return;
            }
            this.finishExpressionStatement(expression, blockLike, before);
        }
    }

    /**
     * Reports whether a variable is declared with the word of another language.
     *
     * @return {@code true} for {@code var} or {@code val} in front of a name, of {@code mut} or of a tuple of names
     * @since 0.2.0
     */
    private boolean startsBorrowedLet() {
        final int word = this.parser().currentIndex();
        final int next = this.context.next(word);
        if (this.context.wordAt(word, BORROWED_LET) == null || this.context.startsLine(next)) {
            return false;
        }
        return switch (this.context.kindAt(next)) {
            case IDENT, MUT, UNDERSCORE -> true;
            case L_PAREN -> {
                if (this.context.closer(next) < 0) {
                    yield false;
                }
                final XiniKind behind = this.context.kindAt(this.context.after(next));
                yield behind == XiniKind.EQUALS || behind == XiniKind.COLON;
            }
            default -> false;
        };
    }

    /**
     * Reports whether a variable is declared with its type in front of its name.
     *
     * @return {@code true} for a type, a name and an {@code =} on one line
     * @since 0.2.0
     */
    private boolean startsTypedVariable() {
        final int type = this.parser().currentIndex();
        if (this.context.kind() != XiniKind.IDENT || !this.context.beforeName()) {
            return false;
        }
        final int equals = this.context.next(this.context.next(type));
        return this.context.kindAt(equals) == XiniKind.EQUALS && !this.context.startsLine(equals)
                && (this.context.wordAt(type, SMALL_TYPES) != null
                || Character.isUpperCase(this.parser().tokens().text(type).charAt(0)));
    }

    /**
     * Parses a variable whose type stands in front of its name as the {@code let} that is meant.
     *
     * <p>A type that XINI does not have is reported as such and not a second time for its place.
     *
     * @since 0.2.0
     */
    private void typedVariable() {
        final Marker binding = this.open();
        if (ReservedWords.classify(this.parser().tokens(), this.parser().currentIndex()) == ReservedWords.NONE) {
            this.context.unexpected("`let`", "a variable is declared as `let name: type = value;`", null);
        }
        this.types.type();
        this.patterns.pattern();
        this.bump();
        this.expressions.expression();
        this.statementSemicolon();
        this.complete(binding, XiniKind.LET_STMT);
    }

    /**
     * Parses one {@code let} statement, also one that begins with {@code var} or {@code val}.
     *
     * <p>{@code var} and {@code val} in front of a name are read as {@code let mut}, so that a later assignment is no
     * second error. In front of anything else they are read as {@code let}, because {@code mut} stands before a single
     * name only.
     */
    private void letStatement() {
        final Marker binding = this.open();
        final int word = this.parser().currentIndex();
        final String borrowed = this.context.wordAt(word, BORROWED_LET);
        if (borrowed != null) {
            final boolean named = this.context.kindAt(this.context.next(word)) == XiniKind.IDENT;
            this.context.borrowedWord(borrowed, named ? XiniKind.MUT : XiniKind.LET);
        } else {
            this.bump();
        }
        if (this.context.kind() == XiniKind.MUT) {
            this.bump();
            if (this.context.kind() == XiniKind.IDENT) {
                final Marker pattern = this.open();
                this.context.usedName();
                this.complete(pattern, XiniKind.BINDING_PATTERN);
            } else {
                this.context.expected("a name", "`mut` stands directly before a single name");
                this.patterns.pattern();
            }
        } else {
            this.patterns.pattern();
        }
        if (this.context.kind() == XiniKind.COLON) {
            this.bump();
            this.types.type();
        }
        if (this.context.kind() == XiniKind.EQUALS) {
            this.bump();
        } else {
            this.context.expected("`=`", "a `let` needs a value");
        }
        this.expressions.expression();
        this.statementSemicolon();
        this.complete(binding, XiniKind.LET_STMT);
    }

    /**
     * Parses one assignment statement when the statement is assignment-shaped.
     *
     * @return whether an assignment was parsed
     */
    private boolean assignmentStatement() {
        final int operator = this.scanAssignment();
        if (operator < 0) {
            return false;
        }
        final Marker assignment = this.open();
        final boolean rightShiftEquals = this.context.kindAt(operator) == XiniKind.GT;
        final int previous = this.context.narrow(operator);
        this.expressions.assignmentPlace(rightShiftEquals);
        if (this.beginsStatement()) {
            this.context.widen(previous);
            this.missingSemicolon("`;`");
            this.complete(assignment, XiniKind.EXPR_STMT);
            return true;
        }
        if (!this.context.atBound()) {
            this.context.expected("an assignment operator",
                    "only a local, a field, an index or a key path can be assigned");
            this.context.skipTo(operator);
        }
        this.context.widen(previous);
        if (this.context.kind() == XiniKind.GT) {
            this.parser().bumpGlued(XiniKind.SHR_EQ.kind(), 3);
        } else {
            this.bump();
        }
        this.expressions.expression();
        this.statementSemicolon();
        this.complete(assignment, XiniKind.ASSIGN_STMT);
        return true;
    }

    /**
     * Completes an expression statement and recovers from a missing terminator.
     *
     * @param expression completed expression
     * @param blockLike whether the expression is block-like
     * @param before parser position before the statement
     */
    private void finishExpressionStatement(@NotNull final CompletedMarker expression, final boolean blockLike,
                                           final int before) {
        final Marker statement = expression.precede();
        if (this.context.kind() == XiniKind.SEMI) {
            this.lastStatementToken = this.parser().currentIndex();
            if (SURE_VALUES.contains(expression.kind())) {
                this.valueSemicolon = this.lastStatementToken;
                this.typedValue = !UNTYPED_VALUES.contains(expression.kind());
            }
            this.bump();
            this.complete(statement, XiniKind.EXPR_STMT);
            return;
        }
        this.complete(statement, XiniKind.EXPR_STMT);
        this.lastStatementToken = -1;
        if (blockLike) {
            if (this.context.kind() != XiniKind.LET && !startsExpression(this.context.kind())) {
                this.context.expected("`;` or the end of the block",
                        "wrap the block expression in parentheses to use its value");
                this.skipStatement();
            }
            if (this.parser().position() == before && !this.context.atBound()) {
                this.consumeErrorToken();
            }
            return;
        }
        if (this.parser().position() != before && this.missingSemicolon(
                this.context.startsLine() ? "`;`" : "`;` or the end of the block")) {
            return;
        }
        this.skipStatement();
        if (this.parser().position() == before && !this.context.atBound()) {
            this.consumeErrorToken();
        }
    }

    /**
     * Parses a matched braced block.
     *
     * @return completed block or an error node when the opener is unmatched
     */
    @NotNull
    CompletedMarker block() {
        return this.block(ScriptContext.LINE_END);
    }

    /**
     * Parses a braced block whose opening brace may be missing.
     *
     * @param place where a missing brace belongs, for example {@link ScriptContext#LINE_END}
     * @return completed block or an error node when no block begins here
     * @since 0.2.0
     */
    @NotNull
    private CompletedMarker block(@NotNull final String place) {
        final int opener = this.context.braceAt();
        if (opener == -1) {
            this.expectedBody("a block");
            return this.complete(this.open(), XiniKind.ERROR);
        }
        return this.block(opener, place);
    }

    /**
     * Parses the rest of a block whose start is known.
     *
     * @param opener opening brace at the cursor, or number of a block without one that begins at or before the cursor
     * @param place where a missing brace belongs
     * @return completed block
     * @since 0.2.0
     */
    @NotNull
    private CompletedMarker block(final int opener, @NotNull final String place) {
        final Marker block = this.open();
        this.context.openBrace(opener, place);
        final int previousBound = this.context.narrow(this.context.closer(opener));
        final int savedChain = this.context.openChain();
        final boolean savedTail = this.tail;
        final int savedLastStatementToken = this.lastStatementToken;
        this.context.chain(0);
        this.statements();
        this.tail = savedTail;
        this.lastStatementToken = savedLastStatementToken;
        this.context.chain(savedChain);
        this.context.close(previousBound, opener);
        return this.complete(block, XiniKind.BLOCK_EXPR);
    }

    /**
     * Reports that a block is missing or lacks its opening brace.
     *
     * @param expected fixed grammar phrase
     * @since 0.2.0
     */
    private void expectedBody(@NotNull final String expected) {
        this.context.expectedBody(expected, ScriptContext.LINE_END, null, this.context.atBound() ? "{ }" : null);
    }

    /**
     * Parses a block-like expression at its keyword or opening brace.
     *
     * @return completed expression or recovery node
     */
    @NotNull
    CompletedMarker blockLike() {
        return switch (this.context.kind()) {
            case L_BRACE -> this.block();
            case IF -> this.ifExpression();
            case MATCH, IDENT -> this.matchExpression();
            case LOOP -> this.loopExpression();
            case WHILE -> this.whileExpression();
            case FOR -> this.forExpression();
            default -> {
                this.context.expected("a block expression", null);
                yield this.complete(this.open(), XiniKind.ERROR);
            }
        };
    }

    /**
     * Opens the parser scope that a directly parsed block-like expression does not receive from Pratt parsing.
     *
     * @return completed expression or bounded depth-recovery node
     */
    @NotNull
    CompletedMarker scopedBlockLike() {
        return this.scoped(null);
    }

    /**
     * Parses the body of a function, whose opening brace may be missing, in a parser scope of its own.
     *
     * @param place where a missing brace belongs
     * @return completed block or bounded depth-recovery node
     * @since 0.2.0
     */
    @NotNull
    CompletedMarker body(@NotNull final String place) {
        return this.scoped(place);
    }

    /**
     * Parses a block-like expression or a body in a parser scope.
     *
     * @param place where the brace of a body belongs when it is missing, or {@code null} for an expression
     * @return completed expression or bounded depth-recovery node
     * @throws IllegalStateException if the framework refuses a scope accepted by the explicit depth check
     * @since 0.2.0
     */
    @NotNull
    private CompletedMarker scoped(@Nullable final String place) {
        if (this.parser().depth() >= this.parser().options().maxNesting()) {
            return this.refusedBlockLike();
        }
        try (final NestingScope scope = this.nest()) {
            if (scope.overflowed()) {
                throw new IllegalStateException("script depth precheck allowed a parser overflow");
            }
            return place == null ? this.blockLike() : this.block(place);
        }
    }

    /**
     * Retains one refused directly parsed expression without entering framework overflow recovery.
     *
     * @return recovery node covering a matched group or the introducing keyword
     */
    @NotNull
    private CompletedMarker refusedBlockLike() {
        final int index = this.parser().currentIndex();
        this.context.tooDeep(index, false);
        final Marker error = this.open();
        final int behind = this.context.after(index);
        while (!this.context.atBound() && this.parser().currentIndex() < behind) {
            this.context.poll(this.parser().currentIndex() - index);
            this.bump();
        }
        return this.complete(error, XiniKind.ERROR);
    }

    /**
     * Parses a return, break or continue expression.
     *
     * @return completed jump expression
     */
    @NotNull
    CompletedMarker jump() {
        final XiniKind keyword = this.context.kind();
        final int keywordIndex = this.parser().currentIndex();
        final Marker jump = this.open();
        if (keyword == XiniKind.RETURN && !this.functionContext) {
            this.report(XiniScriptSyntaxCodes.RETURN_OUTSIDE_FUNCTION, keywordIndex);
        } else if ((keyword == XiniKind.BREAK || keyword == XiniKind.CONTINUE)
                && this.loopContext == LOOP_NONE) {
            this.report(XiniScriptSyntaxCodes.JUMP_OUTSIDE_LOOP, keywordIndex);
        }
        this.bump();
        if (keyword != XiniKind.CONTINUE && startsExpression(this.context.kind())
                && (this.context.kind() != XiniKind.L_BRACE || this.expressions.braceOperandAllowed())) {
            final int operand = this.parser().currentIndex();
            if (keyword == XiniKind.BREAK && this.loopContext == LOOP_OTHER) {
                this.report(XiniScriptSyntaxCodes.JUMP_OUTSIDE_LOOP, operand);
            }
            this.expressions.expressionOpen();
        }
        final XiniKind node = keyword == XiniKind.RETURN ? XiniKind.RETURN_EXPR
                : keyword == XiniKind.BREAK ? XiniKind.BREAK_EXPR : XiniKind.CONTINUE_EXPR;
        return this.complete(jump, node);
    }

    /**
     * Returns whether the most recently parsed statement list has a tail expression.
     *
     * @return {@code true} when its final child is an expression node
     */
    boolean hasTail() {
        return this.tail;
    }

    /**
     * Returns the token to label for a missing tail expression.
     *
     * @return final statement terminator index, or {@code -1}
     */
    int lastStatementToken() {
        return this.lastStatementToken;
    }

    /**
     * Reports whether the last statement is an expression that surely is the value of the body without its terminator.
     *
     * <p>The type of a call or of a name is unknown while parsing, so such a statement does not count.
     *
     * @return {@code true} if removing {@link #lastStatementToken()} gives the body a value
     * @since 0.2.0
     */
    boolean endsInValue() {
        return this.lastStatementToken >= 0 && this.lastStatementToken == this.valueSemicolon;
    }

    /**
     * Reports whether that value surely has another type than {@code ()}, so that the body was meant to have it.
     *
     * @return {@code true} if {@link #endsInValue()} holds and the form of the expression says what it is
     * @since 0.2.0
     */
    boolean endsInTypedValue() {
        return this.typedValue && this.endsInValue();
    }

    /**
     * Sets the function and loop context at a script-body entry.
     *
     * @param function whether returns are accepted
     */
    void bodyContext(final boolean function) {
        this.functionContext = function;
        this.loopContext = LOOP_NONE;
    }

    /**
     * Enters a declaration body and returns the encoded previous context.
     *
     * @param function whether returns are accepted
     * @return context token for {@link #restoreContext(int)}
     */
    int enterBody(final boolean function) {
        final int saved = (this.functionContext ? 4 : 0) | this.loopContext;
        this.bodyContext(function);
        return saved;
    }

    /**
     * Records a statement terminator for missing-tail diagnostics.
     *
     * @param rawIndex raw semicolon index
     */
    void statementTerminated(final int rawIndex) {
        this.tail = false;
        this.lastStatementToken = rawIndex;
    }

    /**
     * Reports the semicolon that is missing behind a statement.
     *
     * @param expected fixed grammar phrase
     * @return whether the next statement begins at the current token, so that nothing has to be skipped
     * @since 0.2.0
     */
    private boolean missingSemicolon(@NotNull final String expected) {
        final boolean begins = this.beginsStatement();
        this.context.expectedSemicolon(expected, null, begins);
        if (begins) {
            this.statementTerminated(-1);
        }
        return begins;
    }

    /**
     * Reports whether a statement begins at the current token, on a later line than the token before it.
     *
     * @return whether the token is the first of its line and can go on with no expression
     * @since 0.2.0
     */
    private boolean beginsStatement() {
        return STATEMENT_STARTS.contains(this.context.kind().kind()) && this.context.startsLine();
    }

    /**
     * Requires a statement semicolon and skips malformed trailing statement text.
     */
    void statementSemicolon() {
        if (this.context.kind() == XiniKind.SEMI) {
            final int token = this.parser().currentIndex();
            this.bump();
            this.statementTerminated(token);
            return;
        }
        if (this.missingSemicolon("`;`")) {
            return;
        }
        int cursor = this.parser().currentIndex();
        final int start = cursor;
        while (this.context.kindAt(cursor) != XiniKind.EOF
                && this.context.kindAt(cursor) != XiniKind.SEMI) {
            this.context.poll(cursor - start);
            cursor = this.context.after(cursor);
        }
        this.context.skipTo(cursor);
        if (this.context.kind() == XiniKind.SEMI) {
            final int token = this.parser().currentIndex();
            final Marker error = this.open();
            this.bump();
            this.complete(error, XiniKind.ERROR);
            this.statementTerminated(token);
        }
    }

    /**
     * Enters a closure body and returns the encoded previous context.
     *
     * @return context token for {@link #restoreContext(int)}
     */
    int enterClosure() {
        final int saved = (this.functionContext ? 4 : 0) | this.loopContext;
        this.functionContext = true;
        this.loopContext = LOOP_NONE;
        return saved;
    }

    /**
     * Restores a context token returned by {@link #enterClosure()}.
     *
     * @param saved encoded function and loop context
     */
    void restoreContext(final int saved) {
        this.functionContext = (saved & 4) != 0;
        this.loopContext = saved & 3;
    }

    /**
     * Parses a flat if/else-if/else expression.
     *
     * @return completed if expression
     */
    @NotNull
    private CompletedMarker ifExpression() {
        final Marker expression = this.open();
        final int start = this.parser().currentIndex();
        boolean first = true;
        String borrowed = null;
        while (first || borrowed != null || (this.context.kind() == XiniKind.ELSE
                && this.elseIf(this.context.next(this.parser().currentIndex())))) {
            this.context.poll(this.parser().currentIndex() - start);
            final Marker arm = this.open();
            if (borrowed != null) {
                this.context.borrowedWord(borrowed, XiniKind.IF);
            } else {
                if (!first) {
                    this.bump();
                }
                this.bump();
            }
            first = false;
            this.requiredBlock(this.condition());
            this.complete(arm, XiniKind.IF_ARM);
            borrowed = this.context.beforeValue()
                    ? this.context.wordAt(this.parser().currentIndex(), ReservedWords.BORROWED_ELSE_IF) : null;
        }
        if (this.context.kind() == XiniKind.ELSE) {
            final Marker arm = this.open();
            this.bump();
            if (this.context.braceAt() != -1) {
                this.block();
            } else {
                this.expectedBody("`if` or a block");
                this.complete(this.open(), XiniKind.ERROR);
            }
            this.complete(arm, XiniKind.ELSE_ARM);
        }
        return this.complete(expression, XiniKind.IF_EXPR);
    }

    /**
     * Reports whether another condition follows an {@code else}.
     *
     * @param index raw index of the token behind it
     * @return whether an {@code if} stands there that is not the first statement of a block without its brace
     * @since 0.2.0
     */
    private boolean elseIf(final int index) {
        return this.context.kindAt(index) == XiniKind.IF && this.context.braceAt(index) == -1;
    }

    /**
     * Parses an ordinary or pattern-binding control-flow condition.
     *
     * @return raw index of the first token of an ordinary condition, or {@code -1} for one that binds a pattern
     */
    private int condition() {
        if (this.context.kind() != XiniKind.LET) {
            final int start = this.parser().currentIndex();
            this.expressions.conditionStartsAt(start);
            this.expressions.expressionNoStruct();
            return start;
        }
        final Marker condition = this.open();
        this.bump();
        this.patterns.pattern();
        if (this.context.kind() == XiniKind.EQUALS) {
            this.bump();
        } else {
            this.context.expected("`=`", null);
        }
        this.expressions.letScrutinee();
        this.complete(condition, XiniKind.LET_CONDITION);
        return -1;
    }

    /**
     * Reports whether the cursor is at the word that other languages have for {@code match}.
     *
     * @param head whether the head of a block is read, where the brace behind {@code switch(a)} begins that block and
     *        the word is the name of a function
     * @return {@code true} for {@code switch} in front of a value
     * @since 0.2.0
     */
    boolean startsBorrowedMatch(final boolean head) {
        final int word = this.parser().currentIndex();
        return this.context.wordAt(word, ReservedWords.BORROWED_MATCH) != null && this.context.beforeValue()
                && !(head && this.context.kindAt(this.context.next(word)) == XiniKind.L_PAREN);
    }

    /**
     * Reports whether a body begins with a case of another language.
     *
     * @param opener raw index of the opening brace
     * @return {@code true} for {@code case} or {@code default} without the arrow of an arm behind it
     * @since 0.2.0
     */
    private boolean startsCase(final int opener) {
        final int word = this.context.next(opener);
        return this.context.wordAt(word, List.of("case", "default")) != null
                && this.context.kindAt(this.context.next(word)) != XiniKind.FAT_ARROW;
    }

    /**
     * Parses a match expression and every arm inside its matched brace.
     *
     * @return completed match expression
     */
    @NotNull
    private CompletedMarker matchExpression() {
        final Marker match = this.open();
        final String borrowed = this.context.wordAt(this.parser().currentIndex(), ReservedWords.BORROWED_MATCH);
        if (borrowed != null) {
            this.context.borrowedWord(borrowed, XiniKind.MATCH);
        } else {
            this.bump();
        }
        this.expressions.expressionNoStruct();
        final int opener = this.context.braceAt();
        if (borrowed != null && opener == this.parser().currentIndex() && this.startsCase(opener)) {
            // the cases have another form than arms, and the word says already what to write
            this.context.skipTo(this.context.after(opener));
            return this.complete(match, XiniKind.ERROR);
        }
        if (opener == -1) {
            this.expectedBody("`{`");
            this.complete(this.open(), XiniKind.ERROR);
            return this.complete(match, XiniKind.MATCH_EXPR);
        }
        final int closer = this.context.closer(opener);
        this.context.openBrace(opener, ScriptContext.LINE_END);
        final int previousBound = this.context.narrow(closer);
        final int savedChain = this.context.openChain();
        final int start = this.parser().currentIndex();
        this.context.chain(0);
        while (!this.context.atBound()) {
            this.context.poll(this.parser().currentIndex() - start);
            final int before = this.parser().position();
            this.matchArm(closer);
            if (this.parser().position() == before && !this.context.atBound()) {
                this.consumeErrorToken();
            }
        }
        this.context.chain(savedChain);
        this.context.close(previousBound, opener);
        return this.complete(match, XiniKind.MATCH_EXPR);
    }

    /**
     * Parses one match arm through its optional trailing comma.
     *
     * @param bound raw arm-list closer
     */
    private void matchArm(final int bound) {
        final Marker arm = this.open();
        this.patterns.pattern();
        int condition = -1;
        if (this.context.kind() == XiniKind.IF) {
            final Marker guard = this.open();
            this.bump();
            condition = this.parser().currentIndex();
            this.expressions.conditionStartsAt(condition);
            this.expressions.expressionOpen();
            this.complete(guard, XiniKind.MATCH_GUARD);
        }
        if (this.context.kind() != XiniKind.FAT_ARROW) {
            this.expectedBehind(condition, "`=>`");
            this.skipArm(bound);
            this.complete(arm, XiniKind.MATCH_ARM);
            return;
        }
        this.bump();
        final boolean unopened = this.context.braceAt() < -1;
        final boolean blockLike = unopened || isBlockLikeStart(this.context.kind());
        if (unopened) {
            this.body(ScriptContext.LINE_END);
        } else if (blockLike) {
            this.scopedBlockLike();
        } else {
            this.expressions.expression();
        }
        if (this.context.kind() == XiniKind.COMMA) {
            this.bump();
        } else if (!this.context.atBound() && !blockLike) {
            this.context.expected("`,` or `}`", null);
            if (!this.context.startsLine()) {
                this.skipArm(bound);
            }
        }
        this.complete(arm, XiniKind.MATCH_ARM);
    }

    /**
     * Parses an unconditional loop expression.
     *
     * @return completed loop expression
     */
    @NotNull
    private CompletedMarker loopExpression() {
        final Marker loop = this.open();
        this.bump();
        this.loopBlock(LOOP_VALUE, -1);
        return this.complete(loop, XiniKind.LOOP_EXPR);
    }

    /**
     * Parses a conditional loop expression.
     *
     * @return completed while expression
     */
    @NotNull
    private CompletedMarker whileExpression() {
        final Marker loop = this.open();
        this.bump();
        this.loopBlock(LOOP_OTHER, this.condition());
        return this.complete(loop, XiniKind.WHILE_EXPR);
    }

    /**
     * Parses an iteration expression with an optional explicit range.
     *
     * @return completed for expression
     */
    @NotNull
    private CompletedMarker forExpression() {
        final Marker loop = this.open();
        this.bump();
        this.patterns.pattern();
        if (this.context.kind() == XiniKind.IN) {
            this.bump();
        } else {
            this.context.expected("`in`", null);
        }
        final CompletedMarker iterable = this.expressions.expressionNoStruct();
        if (this.context.kind() == XiniKind.DOT_DOT || this.context.kind() == XiniKind.DOT_DOT_EQ) {
            final Marker range = iterable.precede();
            this.bump();
            this.expressions.expressionNoStruct();
            this.complete(range, XiniKind.RANGE_EXPR);
        }
        this.loopBlock(LOOP_OTHER, -1);
        return this.complete(loop, XiniKind.FOR_EXPR);
    }

    /**
     * Parses a required loop block under a temporary jump context.
     *
     * @param loopKind loop-context constant
     * @param condition raw index of the first token of an ordinary condition in front, or {@code -1}
     */
    private void loopBlock(final int loopKind, final int condition) {
        final int saved = this.loopContext;
        this.loopContext = loopKind;
        try {
            this.requiredBlock(condition);
        } finally {
            this.loopContext = saved;
        }
    }

    /**
     * Parses a matched required block or inserts a zero-width error node.
     *
     * @param condition raw index of the first token of an ordinary condition in front, or {@code -1}
     */
    private void requiredBlock(final int condition) {
        if (this.context.braceAt() != -1) {
            this.block();
            return;
        }
        // a sign at the start of a block without its brace reads as an operator of the condition
        final int begun = condition < 0 ? -1 : this.context.blockInCondition(condition);
        if (begun != -1) {
            this.block(begun, ScriptContext.LINE_END);
            return;
        }
        if (this.assignsInCondition(condition)) {
            this.expectedBehind(condition, "a block");
        } else {
            this.expectedBody("a block");
        }
        this.complete(this.open(), XiniKind.ERROR);
    }

    /**
     * Reports what is missing behind a condition, or that its equals sign was meant to compare.
     *
     * @param condition raw index of the first token of an ordinary condition in front, or {@code -1}
     * @param expected fixed description of what has to follow the condition
     * @since 0.2.0
     */
    void expectedBehind(final int condition, @NotNull final String expected) {
        if (this.assignsInCondition(condition)) {
            this.context.expected(expected, "compare with `==`", TextFixes.likely("Compare with `==`",
                    TextEdit.replace(this.context.span(this.parser().currentIndex()), "==")));
        } else {
            this.context.expected(expected, null);
        }
    }

    /**
     * Reports whether the parser stopped at an equals sign that was meant to compare.
     *
     * <p>A condition that compares already is left out, because a second comparison is an error, and so is a pattern
     * in front of the sign, which belongs to an {@code if let}. The types of both sides are unknown here.
     *
     * @param condition raw index of the first token of an ordinary condition in front, or {@code -1}
     * @return {@code true} if {@code ==} in this place continues the condition
     * @since 0.2.0
     */
    private boolean assignsInCondition(final int condition) {
        if (condition < 0 || this.context.kind() != XiniKind.EQUALS) {
            return false;
        }
        final int end = this.parser().currentIndex();
        final XiniKind next = this.context.kindAt(this.context.next(end));
        if (next == XiniKind.L_BRACE || !startsExpression(next)) {
            return false;
        }
        int before = -1;
        int called = -1;
        for (int cursor = condition; cursor < end; cursor = this.context.next(cursor)) {
            this.context.poll(cursor - condition);
            final XiniKind kind = this.context.kindAt(cursor);
            if (isComparison(kind)) {
                return false;
            }
            if (kind == XiniKind.L_PAREN && this.context.closer(cursor) > cursor
                    && this.context.next(this.context.closer(cursor)) == end) {
                called = before;
            }
            before = cursor;
        }
        return !this.isPattern(called < 0 ? before : called, called >= 0) && !this.comparesBehind(end);
    }

    /**
     * Reports whether the left side of an equals sign is the pattern of an optional value or of a result.
     *
     * @param name raw index of the last name on the left side, or of any other token
     * @param called whether parentheses follow the name
     * @return {@code true} for a name that begins with a capital letter and has parentheses, and for {@code None}
     * @since 0.2.0
     */
    private boolean isPattern(final int name, final boolean called) {
        if (this.context.kindAt(name) != XiniKind.IDENT) {
            return false;
        }
        final String text = this.parser().tokens().text(name).toString();
        return called ? Character.isUpperCase(text.codePointAt(0)) : text.equals("None");
    }

    /**
     * Reports whether the operand behind an equals sign is compared or assigned again.
     *
     * @param equals raw index of the sign
     * @return {@code true} if another such sign follows before the operand ends
     * @since 0.2.0
     */
    private boolean comparesBehind(final int equals) {
        int cursor = this.context.next(equals);
        while (true) {
            this.context.poll(cursor - equals);
            final XiniKind kind = this.context.kindAt(cursor);
            if (kind == XiniKind.EQUALS || isComparison(kind)) {
                return true;
            }
            switch (kind) {
                case EOF, SEMI, L_BRACE, R_BRACE, R_PAREN, R_BRACKET, FAT_ARROW, AMP_AMP, PIPE_PIPE -> {
                    return false;
                }
                default -> cursor = this.context.after(cursor);
            }
        }
    }

    /**
     * Reports whether a token compares two values.
     *
     * @param kind the kind of the token
     * @return {@code true} for one of the six comparisons
     * @since 0.2.0
     */
    private static boolean isComparison(@NotNull final XiniKind kind) {
        return switch (kind) {
            case EQ_EQ, BANG_EQ, LT, LT_EQ, GT, GT_EQ -> true;
            default -> false;
        };
    }

    /**
     * Scans one statement for its first level-zero assignment operator.
     *
     * <p>Matched bracket groups are jumped forward. The scan stops before control-flow forms whose own pattern binding
     * may contain an equals sign, so every token is inspected at its own nesting level at most once.
     *
     * @return raw operator index, or {@code -1} when the statement is not assignment-shaped
     */
    private int scanAssignment() {
        int cursor = this.parser().currentIndex();
        final int start = cursor;
        while (this.context.kindAt(cursor) != XiniKind.EOF) {
            this.context.poll(cursor - start);
            final XiniKind kind = this.context.kindAt(cursor);
            final int flags = this.parser().tokens().flags(cursor);
            if ((flags & (TokenFlags.MALFORMED | TokenFlags.UNTERMINATED)) != 0
                    || kind == XiniKind.ERROR_TOKEN || kind == XiniKind.SEMI
                    || kind == XiniKind.IF || kind == XiniKind.WHILE) {
                return -1;
            }
            if (this.context.closer(cursor) > cursor) {
                cursor = this.context.after(cursor);
                continue;
            }
            if (kind == XiniKind.GT) {
                final int second = this.context.next(cursor);
                final int equals = this.context.next(second);
                if (this.context.kindAt(second) == XiniKind.GT
                        && this.context.kindAt(equals) == XiniKind.EQUALS
                        && (this.parser().tokens().flags(cursor) & TokenFlags.JOINT_WITH_NEXT) != 0
                        && (this.parser().tokens().flags(second) & TokenFlags.JOINT_WITH_NEXT) != 0) {
                    return cursor;
                }
            }
            if (XiniKindSets.ASSIGNMENT_OPERATORS.contains(kind.kind())) {
                if (kind != XiniKind.EQUALS) {
                    return cursor;
                }
                int previous = cursor - 1;
                while (previous >= start && this.parser().tokens().kind(previous).isTrivia()) {
                    this.context.poll(cursor - previous);
                    previous--;
                }
                if (previous < start || this.context.kindAt(previous) != XiniKind.GT
                        || (this.parser().tokens().flags(previous) & TokenFlags.JOINT_WITH_NEXT) == 0) {
                    return cursor;
                }
            }
            cursor = this.context.next(cursor);
        }
        return -1;
    }

    /**
     * Returns the installed mutually recursive statement rules.
     *
     * @return non-null item rules
     * @throws IllegalStateException if construction did not install the rules
     */
    @NotNull
    private ScriptRules requireItems() {
        if (this.items == null) {
            throw new IllegalStateException("script item rules were not installed");
        }
        return this.items;
    }

    /**
     * Skips malformed statement text to a semicolon or the active bound.
     */
    private void skipStatement() {
        int cursor = this.parser().currentIndex();
        final int start = cursor;
        while (this.context.kindAt(cursor) != XiniKind.EOF
                && this.context.kindAt(cursor) != XiniKind.SEMI) {
            this.context.poll(cursor - start);
            cursor = this.context.after(cursor);
        }
        this.context.skipTo(cursor);
        if (this.context.kind() == XiniKind.SEMI) {
            final Marker error = this.open();
            this.lastStatementToken = this.parser().currentIndex();
            this.bump();
            this.complete(error, XiniKind.ERROR);
        }
    }

    /**
     * Skips a malformed match arm to its next top-level comma or the arm-list bound.
     *
     * @param bound raw arm-list closer
     */
    private void skipArm(final int bound) {
        int cursor = this.parser().currentIndex();
        final int start = cursor;
        while (cursor < bound && this.context.kindAt(cursor) != XiniKind.COMMA) {
            this.context.poll(cursor - start);
            cursor = this.context.after(cursor);
        }
        this.context.skipTo(cursor);
        if (this.context.kind() == XiniKind.COMMA) {
            this.bump();
        }
    }

    /**
     * Reports one context diagnostic at a raw token index.
     *
     * @param code diagnostic declaration
     * @param rawIndex labelled raw token index
     * @throws NullPointerException if {@code code} is {@code null}
     */
    private void report(@NotNull final XiniScriptSyntaxCodes code, final int rawIndex) {
        Objects.requireNonNull(code, "code");
        this.context.report(Diagnostic.builder(code, code.message())
                .label(Label.primary(this.span(rawIndex)))
                .build());
    }

    /**
     * Creates a source span for one raw token.
     *
     * @param rawIndex raw token index
     * @return token span
     */
    @NotNull
    private Span span(final int rawIndex) {
        return Span.of(this.parser().tokens().unitId(rawIndex), this.parser().tokens().start(rawIndex),
                this.parser().tokens().end(rawIndex));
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
     * Tests whether a token begins a block-like expression.
     *
     * @param kind declaration kind
     * @return whether statement parsing applies the block-like termination rule
     */
    private static boolean isBlockLikeStart(@NotNull final XiniKind kind) {
        return kind == XiniKind.L_BRACE || kind == XiniKind.IF || kind == XiniKind.MATCH
                || kind == XiniKind.LOOP || kind == XiniKind.WHILE || kind == XiniKind.FOR;
    }

    /**
     * Tests whether a token can begin an expression, such as the operand of a jump or the statement after a block.
     *
     * @param kind declaration kind
     * @return whether an expression begins here
     */
    private static boolean startsExpression(@NotNull final XiniKind kind) {
        return switch (kind) {
            case INT_LITERAL, FLOAT_LITERAL, DURATION_LITERAL, SIZE_LITERAL, UNIT_LITERAL,
                    STRING, RAW_STRING, TEXT_BLOCK, RAW_TEXT_BLOCK, TEMPLATE_START,
                    TRUE, FALSE, IDENT, SELF, SUPER, ROOT, L_PAREN, L_BRACKET, L_BRACE,
                    IF, MATCH, LOOP, WHILE, FOR, PIPE, PIPE_PIPE, MINUS, BANG,
                    RETURN, BREAK, CONTINUE -> true;
            default -> false;
        };
    }
}
