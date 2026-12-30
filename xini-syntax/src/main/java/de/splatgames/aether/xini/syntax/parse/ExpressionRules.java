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
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import de.splatgames.aether.nodes.parse.grammar.ParserBase;
import de.splatgames.aether.nodes.parse.grammar.Pratt;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.ExpectedTexts;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPreprocessSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.BitSet;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Parses conditional expressions and the complete script expression grammar.
 *
 * <p>Condition parsing retains its restricted operator subset. Script parsing uses an independent left-shaped table,
 * bounded region lookups, a precomputed bracket table and explicit diagnostics for comparison chains. Operator and
 * postfix chains are iterative; recursive entries are bounded before the framework opens a nesting scope. A nesting
 * bound of 128 has been verified with a 512 KiB worker stack, a bound of 256 with a 1 MiB stack, and the published
 * ceiling of 512 with a 16 MiB stack; the lightest forms also reach 512 on 1 MiB. Each nesting level costs several
 * physical frames, so recursive entries keep their rarely used branches in helper methods.
 * Instances are confined to their parser thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExpressionRules extends ParserBase<XiniKind> {

    /**
     * Conceptual precedence of script postfix forms handled by the atom loop.
     */
    static final int POSTFIX_LEVEL = 13;

    /**
     * Highest precedence used by prefix operators.
     */
    static final int PREFIX_LEVEL = 12;

    /**
     * Multiplication, division and remainder precedence.
     */
    static final int MULTIPLICATIVE_LEVEL = 11;

    /**
     * Addition and subtraction precedence.
     */
    static final int ADDITIVE_LEVEL = 10;

    /**
     * Shift precedence.
     */
    static final int SHIFT_LEVEL = 9;

    /**
     * Bitwise conjunction precedence.
     */
    static final int BIT_AND_LEVEL = 8;

    /**
     * Bitwise exclusive-disjunction precedence.
     */
    static final int BIT_XOR_LEVEL = 7;

    /**
     * Bitwise disjunction precedence.
     */
    static final int BIT_OR_LEVEL = 6;

    /**
     * Equality and relational comparison precedence.
     */
    static final int COMPARISON_LEVEL = 5;

    /**
     * Logical conjunction precedence.
     */
    static final int AND_LEVEL = 4;

    /**
     * Logical disjunction precedence.
     */
    static final int OR_LEVEL = 3;

    /**
     * Null-coalescing precedence.
     */
    static final int COALESCE_LEVEL = 2;

    /**
     * Complete table used as the public operator inventory and by later statement parsing.
     */
    @NotNull
    static final OperatorTable OPERATORS = OperatorTable.builder(XiniKind.KINDS)
            .prefix(PREFIX_LEVEL, XiniKind.PREFIX_EXPR, XiniKind.MINUS, XiniKind.BANG)
            .infixLeft(MULTIPLICATIVE_LEVEL, XiniKind.BINARY_EXPR, XiniKind.STAR, XiniKind.SLASH,
                    XiniKind.PERCENT, XiniKind.STAR_PERCENT, XiniKind.STAR_PIPE)
            .infixLeft(ADDITIVE_LEVEL, XiniKind.BINARY_EXPR, XiniKind.PLUS, XiniKind.MINUS,
                    XiniKind.PLUS_PERCENT, XiniKind.MINUS_PERCENT, XiniKind.PLUS_PIPE, XiniKind.MINUS_PIPE)
            .infixLeft(SHIFT_LEVEL, XiniKind.BINARY_EXPR, XiniKind.SHL)
            .infixGlued(SHIFT_LEVEL, OperatorTable.Associativity.LEFT, XiniKind.BINARY_EXPR, XiniKind.SHR,
                    XiniKind.GT, XiniKind.GT)
            .infixLeft(BIT_AND_LEVEL, XiniKind.BINARY_EXPR, XiniKind.AMP)
            .infixLeft(BIT_XOR_LEVEL, XiniKind.BINARY_EXPR, XiniKind.CARET)
            .infixLeft(BIT_OR_LEVEL, XiniKind.BINARY_EXPR, XiniKind.PIPE)
            .infixNonAssociative(COMPARISON_LEVEL, XiniKind.BINARY_EXPR, XiniKind.EQ_EQ, XiniKind.BANG_EQ,
                    XiniKind.LT, XiniKind.LT_EQ, XiniKind.GT)
            .infixGlued(COMPARISON_LEVEL, OperatorTable.Associativity.NONE, XiniKind.BINARY_EXPR,
                    XiniKind.GT_EQ, XiniKind.GT, XiniKind.EQUALS)
            .infixLeft(AND_LEVEL, XiniKind.BINARY_EXPR, XiniKind.AMP_AMP)
            .infixLeft(OR_LEVEL, XiniKind.BINARY_EXPR, XiniKind.PIPE_PIPE)
            .infixRight(COALESCE_LEVEL, XiniKind.BINARY_EXPR, XiniKind.QUESTION_QUESTION)
            .build();

    /**
     * Restricted condition table with left-shaped comparisons for caller-owned chain diagnostics.
     */
    @NotNull
    static final OperatorTable CONDITION_OPERATORS = OperatorTable.builder(XiniKind.KINDS)
            .prefix(PREFIX_LEVEL, XiniKind.PREFIX_EXPR, XiniKind.BANG)
            .infixLeft(COMPARISON_LEVEL, XiniKind.BINARY_EXPR, XiniKind.EQ_EQ, XiniKind.BANG_EQ,
                    XiniKind.LT, XiniKind.LT_EQ, XiniKind.GT)
            .infixGlued(COMPARISON_LEVEL, OperatorTable.Associativity.LEFT, XiniKind.BINARY_EXPR,
                    XiniKind.GT_EQ, XiniKind.GT, XiniKind.EQUALS)
            .infixLeft(AND_LEVEL, XiniKind.BINARY_EXPR, XiniKind.AMP_AMP)
            .infixLeft(OR_LEVEL, XiniKind.BINARY_EXPR, XiniKind.PIPE_PIPE)
            .build();

    /**
     * Script table with left-shaped comparisons for XINI-owned chain diagnostics.
     */
    @NotNull
    static final OperatorTable SCRIPT_OPERATORS = OperatorTable.builder(XiniKind.KINDS)
            .prefix(PREFIX_LEVEL, XiniKind.PREFIX_EXPR, XiniKind.MINUS, XiniKind.BANG)
            .infixLeft(MULTIPLICATIVE_LEVEL, XiniKind.BINARY_EXPR, XiniKind.STAR, XiniKind.SLASH,
                    XiniKind.PERCENT, XiniKind.STAR_PERCENT, XiniKind.STAR_PIPE)
            .infixLeft(ADDITIVE_LEVEL, XiniKind.BINARY_EXPR, XiniKind.PLUS, XiniKind.MINUS,
                    XiniKind.PLUS_PERCENT, XiniKind.MINUS_PERCENT, XiniKind.PLUS_PIPE, XiniKind.MINUS_PIPE)
            .infixLeft(SHIFT_LEVEL, XiniKind.BINARY_EXPR, XiniKind.SHL)
            .infixGlued(SHIFT_LEVEL, OperatorTable.Associativity.LEFT, XiniKind.BINARY_EXPR, XiniKind.SHR,
                    XiniKind.GT, XiniKind.GT)
            .infixLeft(BIT_AND_LEVEL, XiniKind.BINARY_EXPR, XiniKind.AMP)
            .infixLeft(BIT_XOR_LEVEL, XiniKind.BINARY_EXPR, XiniKind.CARET)
            .infixLeft(BIT_OR_LEVEL, XiniKind.BINARY_EXPR, XiniKind.PIPE)
            .infixLeft(COMPARISON_LEVEL, XiniKind.BINARY_EXPR, XiniKind.EQ_EQ, XiniKind.BANG_EQ,
                    XiniKind.LT, XiniKind.LT_EQ, XiniKind.GT)
            .infixGlued(COMPARISON_LEVEL, OperatorTable.Associativity.LEFT, XiniKind.BINARY_EXPR,
                    XiniKind.GT_EQ, XiniKind.GT, XiniKind.EQUALS)
            .infixLeft(AND_LEVEL, XiniKind.BINARY_EXPR, XiniKind.AMP_AMP)
            .infixLeft(OR_LEVEL, XiniKind.BINARY_EXPR, XiniKind.PIPE_PIPE)
            .infixRight(COALESCE_LEVEL, XiniKind.BINARY_EXPR, XiniKind.QUESTION_QUESTION)
            .build();

    /**
     * Script table of a pattern-binding scrutinee, which stops before {@code &&} and {@code ||}.
     */
    @NotNull
    private static final OperatorTable LET_SCRUTINEE_OPERATORS =
            SCRIPT_OPERATORS.without(XiniKind.AMP_AMP.kind(), XiniKind.PIPE_PIPE.kind());

    /**
     * Script table that leaves the raw {@code GT GT EQUALS} spelling of right-shift assignment at the cursor.
     *
     * <p>The right-shift and plain greater-than registrations share its first token with that assignment spelling, so
     * both are absent while the bounded place immediately before {@code >>=} is parsed.
     */
    @NotNull
    private static final OperatorTable RIGHT_SHIFT_ASSIGNMENT_PLACE_OPERATORS =
            SCRIPT_OPERATORS.without(XiniKind.SHR.kind(), XiniKind.GT.kind());

    /**
     * Maximum unmatched-parenthesis chain entered before bounded recovery consumes the rest of the line.
     *
     * <p>Eight leaves the public minimum parser-fuel budget of 16 sufficient for nested repair and unwind.
     */
    private static final int MAX_UNMATCHED_PARENTHESES = 8;

    /**
     * Words of other languages that stand in front of a value.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final List<String> BORROWED_PREFIXES = List.of("new", "ref", "move", "unsafe");

    /**
     * Words of other languages for the empty value.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final List<String> EMPTY_VALUES = List.of("null", "nil");

    /**
     * Number types that a cast is offered as a conversion to.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final Set<String> CAST_TYPES = Set.of("double", "int", "long");
    /**
     * What may stand in front of the operand of a cast that can be rewritten.
     *
     * @since 0.2.0
     */
    private static final Set<XiniKind> CAST_STARTS = Set.of(XiniKind.SCRIPT_OPEN, XiniKind.L_BRACE,
            XiniKind.L_PAREN, XiniKind.COMMA, XiniKind.EQUALS, XiniKind.SEMI, XiniKind.FAT_ARROW, XiniKind.RETURN);
    /**
     * What may stand behind the type of a cast that can be rewritten, where the end of the region reads as
     * {@link XiniKind#EOF}.
     *
     * @since 0.2.0
     */
    private static final Set<XiniKind> CAST_ENDS = Set.of(XiniKind.EOF, XiniKind.R_BRACE,
            XiniKind.R_PAREN, XiniKind.COMMA, XiniKind.SEMI);
    /**
     * Operators whose result has the type of a number.
     *
     * @since 0.2.0
     */
    private static final Set<XiniKind> ARITHMETIC = Set.of(XiniKind.PLUS, XiniKind.MINUS, XiniKind.STAR,
            XiniKind.SLASH, XiniKind.PERCENT);
    /**
     * What an operand may have besides names, groups and operators.
     *
     * @since 0.2.0
     */
    private static final Set<XiniKind> CAST_PARTS = Set.of(XiniKind.DOT, XiniKind.COLON_COLON,
            XiniKind.INT_LITERAL, XiniKind.FLOAT_LITERAL, XiniKind.COMMA);
    /**
     * Largest number of tokens that are read back from a cast.
     *
     * @since 0.2.0
     */
    private static final int MAX_CAST_OPERAND = 64;

    /**
     * Raw token index of the comparison already seen at the current condition level.
     */
    private int compared = -1;

    /**
     * Current parenthesis and prefix nesting around a condition operand.
     */
    private int nesting;

    /**
     * Raw indexes of unmatched opening parentheses needed for bounded recovery and limit reporting.
     */
    @NotNull
    private final BitSet unmatchedParentheses = new BitSet();

    /**
     * Number of unmatched parenthesis levels around the current condition atom.
     */
    private int unmatchedDepth;

    /**
     * First unmatched opener beyond the effective condition-depth limit, or {@code -1}.
     */
    private int conditionLimitOpener = -1;

    /**
     * Whether the current condition atom follows a forbidden comparison chain.
     */
    private boolean chainedComparison;

    /**
     * Shared physical-line state.
     */
    @NotNull
    private final LineContext line;

    /**
     * Whether the current condition already owns or inherits a diagnostic.
     */
    private boolean reported;

    /**
     * Effective condition nesting limit after reserving one framework parser level.
     */
    private final int maxConditionNesting;

    /**
     * Stable atom callback used by every condition Pratt invocation.
     */
    @NotNull
    private final Pratt.Atom conditionAtom = ignored -> this.conditionAtom();

    /**
     * Bound and recovery state for a structured script body.
     */
    @NotNull
    private final ScriptContext context;

    /**
     * Pattern grammar used by closures and block expressions.
     */
    @NotNull
    private final PatternRules patterns;

    /**
     * Named-type grammar used by closure signatures and method type arguments.
     */
    @NotNull
    private final ScriptTypeRules scriptTypes;

    /**
     * Block and statement grammar mutually recursive with expressions.
     */
    @NotNull
    private final BlockRules blocks;
    /**
     * Raw index of the first token of the last condition that started, or {@code -1} before the first one.
     *
     * @since 0.2.0
     */
    private int conditionStart = -1;

    /**
     * Statement and declaration rules mutually recursive with expressions.
     */
    @NotNull
    private final ScriptRules items;

    /**
     * Stable atom callback used by every script Pratt invocation.
     */
    @NotNull
    private final Pratt.Atom scriptAtom = ignored -> this.scriptAtom();

    /**
     * Raw index of the comparison already seen in the current script Pratt run.
     */
    private int scriptCompared = -1;

    /**
     * Whether the current script atom is the first operand of its Pratt run.
     */
    private boolean firstScriptOperand = true;

    /**
     * Whether one chained-comparison diagnostic was already raised in the current run.
     */
    private boolean scriptChainReported;

    /**
     * Whether struct literals are forbidden directly in the current control-flow head.
     */
    private boolean noStruct;

    /**
     * Whether the primary most recently returned to the postfix loop can still be a dotted symbol.
     */
    private boolean lastPrimarySymbolShaped;

    /**
     * Whether the primary most recently returned to the postfix loop is still a repeated {@code super} prefix.
     */
    private boolean lastPrimarySuperPath;

    /**
     * Creates expression rules over one parser and physical-line tracker.
     *
     * @param parser parser to drive
     * @param line shared physical-line state
     * @param maxConditionNesting configured condition nesting limit
     * @throws NullPointerException if {@code parser} or {@code line} is {@code null}
     */
    ExpressionRules(@NotNull final Parser parser, @NotNull final LineContext line,
                    final int maxConditionNesting) {
        this(parser, line, maxConditionNesting, false);
    }

    /**
     * Creates expression rules that optionally accept the declaration forms of library files.
     *
     * @param parser parser to drive
     * @param line shared physical-line state
     * @param maxConditionNesting configured condition nesting limit
     * @param library whether the forms of library files are accepted
     * @throws NullPointerException if {@code parser} or {@code line} is {@code null}
     * @since 0.2.0
     */
    ExpressionRules(@NotNull final Parser parser, @NotNull final LineContext line,
                    final int maxConditionNesting, final boolean library) {
        super(Objects.requireNonNull(parser, "parser"), XiniKind.KINDS);
        this.line = Objects.requireNonNull(line, "line");
        this.maxConditionNesting = Math.min(maxConditionNesting, parser.options().maxNesting() - 1);
        this.context = new ScriptContext(parser, line, library);
        this.patterns = new PatternRules(parser, this.context);
        this.scriptTypes = new ScriptTypeRules(parser, this.context);
        this.blocks = new BlockRules(parser, this.context, this, this.patterns, this.scriptTypes);
        this.items = new ScriptRules(parser, this.context, this, this.blocks, this.scriptTypes);
        this.blocks.items(this.items);
    }

    /**
     * Returns the declaration and statement rules bound to the same parser.
     *
     * @return shared item rules
     */
    @NotNull
    ScriptRules items() {
        return this.items;
    }

    /**
     * Parses every remaining significant token of the physical line into one condition node.
     *
     * @param quiet whether another diagnostic already owns the line
     */
    void condition(final boolean quiet) {
        final Marker condition = this.open();
        this.reported = quiet;
        this.scanFlags();
        Pratt.expression(this.parser(), CONDITION_OPERATORS, this.conditionAtom);
        if (this.line.onLine()) {
            final Marker error = this.open();
            final XiniKind kind = this.current();
            if (OPERATORS.operatorTokens().contains(kind.kind()) || kind == XiniKind.EQUALS
                    || kind == XiniKind.SLASH_EQ) {
                this.invalid(this.line.span(this.line.index()),
                        "operator " + kind.kind().display() + " is not part of the condition language",
                        kind == XiniKind.EQUALS ? "equality is written `==`" : null);
            } else {
                this.invalid(this.line.span(this.line.index()),
                        "expected an operator or the end of the line, found "
                                + ExpectedTexts.phrase(kind.kind().display()),
                        "to keep this line as a comment, write `# ...` or `; ...`");
            }
            do {
                this.bump();
            } while (this.line.onLine());
            this.complete(error, XiniKind.ERROR);
        }
        this.complete(condition, XiniKind.CONDITION);
    }

    /**
     * Parses the statement body of a computed value inside an exclusive raw-token region.
     *
     * <p>A missing-tail diagnostic is emitted only when the final recovered statement ends in a semicolon. A malformed
     * final statement owns its own syntax diagnostic and does not cascade to an earlier terminator.
     *
     * @param regionStart first significant body token
     * @param regionEnd exclusive raw region end
     * @return whether the closing brace of the value was found behind a block that has none, and was consumed
     */
    boolean valueBody(final int regionStart, final int regionEnd) {
        this.context.enter(regionStart, regionEnd);
        try {
            this.blocks.bodyContext(false);
            if (this.symbolBody(regionStart, regionEnd)) {
                return false;
            }
            final int closer = this.context.regionCloser();
            final int previous = closer < 0 ? -1 : this.context.narrow(closer);
            this.blocks.statements();
            if (!this.blocks.hasTail() && this.blocks.lastStatementToken() >= 0) {
                final int token = this.blocks.lastStatementToken();
                Diagnostic.Builder missing = Diagnostic.builder(XiniScriptSyntaxCodes.MISSING_TAIL_EXPRESSION,
                                XiniScriptSyntaxCodes.MISSING_TAIL_EXPRESSION.message())
                        .label(Label.primary(this.rawSpan(token)));
                if (this.blocks.endsInValue()) {
                    missing = missing.help("remove the last `;`");
                }
                if (this.blocks.endsInTypedValue()) {
                    // whether the value fits the type of the key is not known here
                    missing = missing.suggest(TextFixes.likely("Remove last `;`",
                            TextEdit.delete(this.rawSpan(token))));
                }
                this.context.report(missing.build());
            }
            this.trailingScriptTokens();
            if (closer < 0) {
                return false;
            }
            this.context.widen(previous);
            return this.context.closesRegion();
        } finally {
            this.context.leave();
        }
    }

    /**
     * Parses a whole-body dotted symbol shape whose words need semantic classification.
     *
     * @param regionStart first significant body token
     * @param regionEnd exclusive raw body bound
     * @return {@code true} when the complete body was consumed as a symbol-shaped chain
     */
    private boolean symbolBody(final int regionStart, final int regionEnd) {
        final TokenInput tokens = this.parser().tokens();
        int word = regionStart;
        if (!isSymbolWord(this.context.kindAt(word))) {
            return false;
        }
        final XiniKind firstKind = this.context.kindAt(word);
        if (firstKind == XiniKind.SELF || firstKind == XiniKind.SUPER || firstKind == XiniKind.ROOT) {
            return false;
        }
        boolean needsExemption = firstKind != XiniKind.IDENT
                || ReservedWords.classify(tokens, word) != ReservedWords.NONE;
        int cursor = this.context.next(word);
        int inspected = 0;
        this.context.poll(inspected);
        while (cursor < regionEnd) {
            inspected++;
            this.context.poll(inspected);
            if (this.context.kindAt(cursor) != XiniKind.DOT
                    || (tokens.flags(word) & TokenFlags.JOINT_WITH_NEXT) == 0
                    || (tokens.flags(cursor) & TokenFlags.JOINT_WITH_NEXT) == 0) {
                return false;
            }
            final int nextWord = this.context.next(cursor);
            if (nextWord >= regionEnd || !isSymbolWord(this.context.kindAt(nextWord))) {
                return false;
            }
            needsExemption |= this.context.kindAt(nextWord) != XiniKind.IDENT
                    || ReservedWords.classify(tokens, nextWord) != ReservedWords.NONE;
            word = nextWord;
            cursor = this.context.next(word);
        }
        if (!needsExemption) {
            return false;
        }

        final Marker name = this.open();
        this.context.exemptName();
        CompletedMarker expression = this.complete(name, XiniKind.NAME_EXPR);
        while (!this.context.atBound()) {
            final Marker field = expression.precede();
            this.bump();
            this.context.exemptName();
            expression = this.complete(field, XiniKind.FIELD_EXPR);
        }
        return true;
    }

    /**
     * Tests whether a token may be one word of a preprocessor-symbol-shaped body.
     *
     * @param kind token declaration
     * @return whether the token is an identifier or non-boolean keyword
     */
    private static boolean isSymbolWord(@NotNull final XiniKind kind) {
        return kind == XiniKind.IDENT || (kind != XiniKind.TRUE && kind != XiniKind.FALSE
                && XiniKindSets.SCRIPT_KEYWORDS.contains(kind.kind()));
    }

    /**
     * Parses one expression body without crossing its lexer-provided region.
     *
     * @param regionStart first significant body token
     * @param regionEnd exclusive raw region end
     * @param function whether return is valid in the body
     */
    void lineBody(final int regionStart, final int regionEnd, final boolean function) {
        this.context.enter(regionStart, regionEnd);
        try {
            this.blocks.bodyContext(function);
            this.expression();
            this.trailingScriptTokens();
        } finally {
            this.context.leave();
        }
    }

    /**
     * Reports whether a jump may consume a following brace as its operand.
     *
     * @return {@code true} outside an ambiguous control-flow head
     */
    boolean braceOperandAllowed() {
        return !this.noStruct;
    }

    /**
     * Parses an expression entered through a matched bracket and resets bracket-free state.
     *
     * @return completed expression or recovery node
     */
    @NotNull
    CompletedMarker expression() {
        return this.scriptExpression(0, false, SCRIPT_OPERATORS);
    }

    /**
     * Remembers where the condition of a control-flow form starts.
     *
     * @param index raw index of its first token
     * @since 0.2.0
     */
    void conditionStartsAt(final int index) {
        this.conditionStart = index;
    }

    /**
     * Parses an expression reached without a matched bracket and increments the open chain.
     *
     * @return completed expression or recovery node
     */
    @NotNull
    CompletedMarker expressionOpen() {
        return this.scriptExpression(this.context.openChain() + 1, this.noStruct, SCRIPT_OPERATORS);
    }

    /**
     * Parses a control-flow head where a direct struct literal is ambiguous with the body.
     *
     * @return completed expression or recovery node
     */
    @NotNull
    CompletedMarker expressionNoStruct() {
        return this.scriptExpression(this.context.openChain() + 1, true, SCRIPT_OPERATORS);
    }

    /**
     * Parses the matched value of a pattern-binding condition.
     *
     * <p>An unparenthesised {@code &&} or {@code ||} directly after the value is reserved for a later language
     * version. It is reported, and the rest of the expression is parsed so that recovery stays local.
     *
     * @return completed expression or recovery node
     */
    @NotNull
    CompletedMarker letScrutinee() {
        final CompletedMarker value = this.scriptExpression(this.context.openChain() + 1, true,
                LET_SCRUTINEE_OPERATORS);
        final XiniKind next = this.context.kind();
        if (next == XiniKind.AMP_AMP || next == XiniKind.PIPE_PIPE) {
            this.context.reportReservedScrutineeOperator(this.parser().currentIndex(),
                    next == XiniKind.AMP_AMP ? "&&" : "||");
            this.bump();
            this.expressionNoStruct();
        }
        return value;
    }

    /**
     * Parses one assignment place without letting its level-zero operator enter Pratt parsing.
     *
     * @param rightShiftEquals whether the following operator has the raw {@code GT GT EQUALS} spelling
     * @return completed place candidate or recovery node
     */
    @NotNull
    CompletedMarker assignmentPlace(final boolean rightShiftEquals) {
        return this.scriptExpression(this.context.openChain(), false,
                rightShiftEquals ? RIGHT_SHIFT_ASSIGNMENT_PLACE_OPERATORS : SCRIPT_OPERATORS);
    }

    /**
     * Runs one script Pratt parser while preserving all state of an enclosing run.
     *
     * @param chain chain count for the nested run
     * @param forbidStruct whether direct struct literals are diagnosed
     * @param operators table governing the current level-zero operator run
     * @return completed expression or recovery node
     */
    @NotNull
    private CompletedMarker scriptExpression(final int chain, final boolean forbidStruct,
                                             @NotNull final OperatorTable operators) {
        final ScriptState saved = new ScriptState(this.context.openChain(), this.noStruct, this.scriptCompared,
                this.firstScriptOperand, this.scriptChainReported);
        this.context.chain(chain);
        this.noStruct = forbidStruct;
        this.scriptCompared = -1;
        this.firstScriptOperand = true;
        this.scriptChainReported = false;
        try {
            if (!this.context.mayNest()) {
                return this.refusedExpression(chain > ScriptContext.MAX_OPEN_CHAIN);
            }
            final CompletedMarker expression = Pratt.expression(this.parser(), operators, this.scriptAtom);
            return expression == null ? this.complete(this.open(), XiniKind.ERROR) : expression;
        } finally {
            this.restore(saved);
        }
    }

    /**
     * Restores the script parsing state saved around a nested Pratt run.
     *
     * @param saved state captured before the run
     */
    private void restore(@NotNull final ScriptState saved) {
        this.context.chain(saved.chain());
        this.noStruct = saved.noStruct();
        this.scriptCompared = saved.compared();
        this.firstScriptOperand = saved.first();
        this.scriptChainReported = saved.chainReported();
    }

    /**
     * Script parsing state saved around one nested Pratt run.
     *
     * @param chain open bracket-free chain count
     * @param noStruct whether direct struct literals are diagnosed
     * @param compared raw index of the comparison already seen, or {@code -1}
     * @param first whether the next atom is the first operand
     * @param chainReported whether the comparison chain was already reported
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ScriptState(int chain, boolean noStruct, int compared, boolean first, boolean chainReported) {
    }

    /**
     * Produces a bounded recovery node instead of entering an unsafe recursive expression run.
     *
     * @param chain whether the fixed bracket-free chain bound was exceeded
     * @return recovery node covering one token or matched group
     */
    @NotNull
    private CompletedMarker refusedExpression(final boolean chain) {
        final int index = this.parser().currentIndex();
        this.context.tooDeep(index, chain);
        final Marker error = this.open();
        final int end = this.context.after(index);
        while (!this.context.atBound() && this.parser().currentIndex() < end) {
            this.bump();
        }
        return this.complete(error, XiniKind.ERROR);
    }

    /**
     * Parses one total script atom and its iterative postfix chain.
     *
     * @return completed expression or recovery node
     */
    @NotNull
    private CompletedMarker scriptAtom() {
        if (this.context.atBound()) {
            this.context.expected("an expression", null);
            this.firstScriptOperand = false;
            return this.complete(this.open(), XiniKind.ERROR);
        }
        final int index = this.parser().currentIndex();
        final boolean chained = this.updateScriptComparison(index);
        this.firstScriptOperand = false;
        final CompletedMarker special = this.specialAtom(index);
        if (special != null) {
            return special;
        }

        final int primaryStart = this.parser().currentIndex();
        this.lastPrimarySymbolShaped = false;
        this.lastPrimarySuperPath = false;
        CompletedMarker expression = switch (this.context.kind()) {
            case INT_LITERAL, FLOAT_LITERAL, DURATION_LITERAL, SIZE_LITERAL, UNIT_LITERAL,
                    TRUE, FALSE, STRING, RAW_STRING, TEXT_BLOCK, RAW_TEXT_BLOCK -> this.literal();
            case TEMPLATE_START -> this.template();
            case IDENT -> this.blocks.startsBorrowedMatch(this.noStruct) ? this.blocks.blockLike() : this.name();
            case SELF, SUPER, ROOT -> this.anchor();
            case L_PAREN -> this.parenthesizedOrTuple();
            case L_BRACKET -> this.listOrMap();
            case L_BRACE -> this.blocks.block();
            case IF, MATCH, LOOP, WHILE, FOR -> this.blocks.blockLike();
            case PIPE, PIPE_PIPE -> this.closure();
            case RETURN, BREAK, CONTINUE -> this.blocks.jump();
            case LET -> this.unexpectedPrimary("an expression", "a `let` stands at the start of a statement");
            default -> this.unexpectedPrimary("an expression", null);
        };
        final PostfixResult postfix = this.postfix(
                expression, this.lastPrimarySymbolShaped, this.lastPrimarySuperPath, primaryStart);
        expression = postfix.expression();
        return chained ? this.complete(expression.precede(), XiniKind.ERROR) : expression;
    }

    /**
     * Parses the atoms that are not primaries: lexical errors, rejected reference prefixes and stray openers.
     *
     * @param index raw index of the atom's first token
     * @return completed recovery node, or {@code null} when the atom is a primary
     */
    @Nullable
    private CompletedMarker specialAtom(final int index) {
        if (this.context.kind() == XiniKind.ERROR_TOKEN) {
            final Marker error = this.open();
            this.bump();
            return this.complete(error, XiniKind.ERROR);
        }
        final Prefix prefix = this.prefix(index, false);
        return prefix == Prefix.NONE ? null : this.rejectedPrefixes(prefix);
    }

    /**
     * Reports whether a word of another language stands before the value that it belongs to, as in {@code new Port(1)}.
     *
     * @return {@code true} for {@code new}, {@code ref} or {@code move} in front of a name, {@code move} in front of a
     *         closure, and {@code unsafe} in front of a block
     * @since 0.2.0
     */
    private boolean startsBorrowedPrefix() {
        final String word = this.context.wordAt(this.parser().currentIndex(), BORROWED_PREFIXES);
        if (word == null || this.context.atBound()) {
            return false;
        }
        final XiniKind next = this.context.kindAt(this.context.next(this.parser().currentIndex()));
        return switch (word) {
            case "unsafe" -> next == XiniKind.L_BRACE;
            case "move" -> next == XiniKind.PIPE || next == XiniKind.PIPE_PIPE || this.context.beforeName();
            default -> this.context.beforeName();
        };
    }

    /**
     * Something in front of a value that belongs to no expression of XINI.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private enum Prefix {

        /**
         * No such thing.
         */
        NONE,

        /**
         * The sign of a reference, as in {@code &port}.
         */
        SIGN,

        /**
         * A word, as in {@code new Port(1)}.
         */
        WORD,

        /**
         * An opening bracket without its closing one.
         */
        OPENER
    }

    /**
     * Finds out what stands in front of a value.
     *
     * @param index raw index of the token at the cursor
     * @param row whether a word stands before the token already, so that the next word belongs to it in any case
     * @return the kind of prefix, or {@link Prefix#NONE} where a value begins
     * @since 0.2.0
     */
    @NotNull
    private Prefix prefix(final int index, final boolean row) {
        final XiniKind kind = this.context.kind();
        if (kind == XiniKind.AMP || kind == XiniKind.AMP_AMP || kind == XiniKind.STAR) {
            return Prefix.SIGN;
        }
        if (row ? this.context.wordAt(index, BORROWED_PREFIXES) != null : this.startsBorrowedPrefix()) {
            return Prefix.WORD;
        }
        return this.unmatchedOpener(kind, index) ? Prefix.OPENER : Prefix.NONE;
    }

    /**
     * Reports what stands in front of a value, each kind once, and retains it with the value.
     *
     * <p>A row of them is read in a loop, because a file can hold as many as it likes.
     *
     * @param first the prefix at the cursor
     * @return one error node with the prefixes and the primary behind them
     * @since 0.2.0
     */
    @NotNull
    private CompletedMarker rejectedPrefixes(@NotNull final Prefix first) {
        final Marker error = this.open();
        final int start = this.parser().currentIndex();
        final Set<Prefix> reported = EnumSet.noneOf(Prefix.class);
        Prefix prefix = first;
        while (prefix != Prefix.NONE) {
            final int index = this.parser().currentIndex();
            this.context.poll(index - start);
            if (reported.add(prefix)) {
                this.reportPrefix(prefix, index);
            }
            if (prefix == Prefix.WORD) {
                this.context.errorToken();
            } else {
                this.bump();
            }
            prefix = this.prefix(this.parser().currentIndex(), reported.contains(Prefix.WORD));
        }
        if (!this.context.atBound()) {
            this.scriptAtom();
        }
        return this.complete(error, XiniKind.ERROR);
    }

    /**
     * Reports one prefix.
     *
     * @param prefix its kind
     * @param index raw index of its token, which the cursor is at
     * @throws IllegalArgumentException if {@code prefix} is {@link Prefix#NONE}
     * @since 0.2.0
     */
    private void reportPrefix(@NotNull final Prefix prefix, final int index) {
        switch (prefix) {
            case SIGN -> this.context.report(ReservedWords.report(this.context.kind() == XiniKind.STAR ? "*" : "&",
                    this.rawSpan(index)));
            case WORD -> this.context.reportReserved(index);
            case OPENER -> this.context.expected(this.expectedCloser(this.context.kind()), null);
            case NONE -> throw new IllegalArgumentException("nothing to report");
        }
    }

    /**
     * Parses one literal token.
     *
     * @return completed literal expression
     */
    @NotNull
    private CompletedMarker literal() {
        final Marker literal = this.open();
        this.bump();
        return this.complete(literal, XiniKind.LITERAL_EXPR);
    }

    /**
     * Parses a qualified or unqualified name expression.
     *
     * @return completed name expression
     */
    @NotNull
    private CompletedMarker name() {
        final Marker name = this.open();
        final int start = this.parser().currentIndex();
        final int separator = this.nameQualifierEnd(start);
        final String empty = separator >= 0 || this.context.kindAt(this.context.next(start)) == XiniKind.L_PAREN
                ? null : this.context.wordAt(start, EMPTY_VALUES);
        if (empty != null) {
            this.context.report(ReservedWords.emptyValue(empty, this.rawSpan(start)));
            this.context.errorToken();
            return this.complete(name, XiniKind.NAME_EXPR);
        }
        this.context.usedName();
        if (separator >= 0) {
            while (!this.context.atBound() && this.parser().currentIndex() <= separator) {
                if (this.context.kind() == XiniKind.IDENT) {
                    this.context.usedName();
                } else {
                    this.bump();
                }
            }
            if (this.context.kind() != XiniKind.IDENT && this.context.kind() != XiniKind.ROOT) {
                this.context.expected("a name", this.reservedNameHelp(this.context.kind()));
                this.complete(this.open(), XiniKind.ERROR);
            } else {
                if (this.context.kind() == XiniKind.IDENT) {
                    this.context.usedName();
                } else {
                    this.bump();
                }
                while (this.context.kind() == XiniKind.COLON_COLON) {
                    this.bump();
                    if (this.context.kind() != XiniKind.IDENT && this.context.kind() != XiniKind.ROOT) {
                        this.context.expected("a name", this.reservedNameHelp(this.context.kind()));
                        this.complete(this.open(), XiniKind.ERROR);
                        break;
                    }
                    if (this.context.kind() == XiniKind.IDENT) {
                        this.context.usedName();
                    } else {
                        this.bump();
                    }
                }
            }
        } else {
            this.lastPrimarySymbolShaped = true;
        }
        return this.complete(name, XiniKind.NAME_EXPR);
    }

    /**
     * Parses one anchor keyword.
     *
     * @return completed anchor expression
     */
    @NotNull
    private CompletedMarker anchor() {
        final boolean superAnchor = this.context.kind() == XiniKind.SUPER;
        final Marker anchor = this.open();
        this.bump();
        this.lastPrimarySuperPath = superAnchor;
        return this.complete(anchor, XiniKind.ANCHOR_EXPR);
    }

    /**
     * Parses a parenthesized expression, tuple, or unit value.
     *
     * <p>When an inner expression is malformed, recovery retains the known matching closer and wraps only the tokens
     * before it in an error node.
     *
     * @return completed expression or over-depth recovery node
     */
    @NotNull
    private CompletedMarker parenthesizedOrTuple() {
        final int opener = this.parser().currentIndex();
        final int closer = this.context.closer(opener);
        if (!this.groupMayNest(opener)) {
            return this.tooDeepGroup(opener);
        }
        final Marker group = this.open();
        this.bump();
        final int previousBound = this.context.narrow(closer);
        if (this.context.atBound()) {
            this.context.close(previousBound, opener);
            return this.complete(group, XiniKind.TUPLE_EXPR);
        }
        final int inner = this.parser().currentIndex();
        this.expression();
        if (this.context.kind() != XiniKind.COMMA) {
            if (!this.context.atBound()) {
                this.blocks.expectedBehind(opener == this.conditionStart ? inner : -1, "`)`");
                this.context.skipTo(closer);
            }
            this.context.close(previousBound, opener);
            return this.complete(group, XiniKind.PAREN_EXPR);
        }

        return this.tupleTail(group, opener, previousBound);
    }

    /**
     * Parses the remaining elements of a tuple whose first element and first comma are known.
     *
     * @param group marker of the open group
     * @param opener raw index of the opening parenthesis
     * @param previousBound bound to restore before the closer
     * @return completed tuple
     */
    @NotNull
    private CompletedMarker tupleTail(@NotNull final Marker group, final int opener, final int previousBound) {
        final int closer = this.context.closer(opener);
        int elementCount = 1;
        while (this.context.kind() == XiniKind.COMMA) {
            this.bump();
            if (this.context.atBound()) {
                break;
            }
            this.expression();
            elementCount++;
            if (this.context.kind() != XiniKind.COMMA && !this.context.atBound()) {
                this.context.expected("`,` or `)`", null);
                if (!this.context.startsLine()) {
                    this.skipListElement(closer);
                }
            }
        }
        if (elementCount == 1) {
            this.context.expected("a second tuple element", null);
            this.complete(this.open(), XiniKind.ERROR);
        }
        if (!this.context.atBound()) {
            this.context.expected("`,` or `)`", null);
            this.context.skipTo(closer);
        }
        this.context.close(previousBound, opener);
        return this.complete(group, XiniKind.TUPLE_EXPR);
    }

    /**
     * Parses a list or square-bracketed map expression.
     *
     * @return completed list, map or recovery node
     */
    @NotNull
    private CompletedMarker listOrMap() {
        final int opener = this.parser().currentIndex();
        final int closer = this.context.closer(opener);
        if (!this.groupMayNest(opener)) {
            return this.tooDeepGroup(opener);
        }
        final Marker collection = this.open();
        this.bump();
        final int previousBound = this.context.narrow(closer);
        if (this.context.atBound()) {
            this.context.close(previousBound, opener);
            return this.complete(collection, XiniKind.LIST_EXPR);
        }
        if (this.context.kind() == XiniKind.COLON) {
            this.bump();
            if (!this.context.atBound()) {
                this.context.expected("`]`", null);
                this.context.skipTo(closer);
            }
            this.context.close(previousBound, opener);
            return this.complete(collection, XiniKind.MAP_EXPR);
        }

        CompletedMarker first = this.expression();
        final boolean map = this.context.kind() == XiniKind.COLON;
        if (map) {
            final Marker entry = first.precede();
            this.bump();
            this.expression();
            first = this.complete(entry, XiniKind.MAP_ENTRY_EXPR);
        }
        while (!this.context.atBound()) {
            if (this.context.kind() != XiniKind.COMMA) {
                this.context.expected("`,` or `]`", null);
                if (!this.context.startsLine()) {
                    this.skipListElement(closer);
                    if (this.context.kind() != XiniKind.COMMA) {
                        break;
                    }
                }
            }
            if (this.context.kind() == XiniKind.COMMA) {
                this.bump();
            }
            if (this.context.atBound()) {
                break;
            }
            final int before = this.parser().position();
            if (map) {
                final Marker entry = this.open();
                this.expression();
                if (this.context.kind() == XiniKind.COLON) {
                    this.bump();
                    this.expression();
                } else {
                    this.context.expected("`:` in a map entry", null);
                    this.complete(this.open(), XiniKind.ERROR);
                }
                this.complete(entry, XiniKind.MAP_ENTRY_EXPR);
            } else {
                this.expression();
                if (this.context.kind() == XiniKind.COLON) {
                    this.context.expected("`,` or `]`", null);
                    if (!this.context.startsLine()) {
                        this.skipListElement(closer);
                    }
                }
            }
            if (this.parser().position() == before && !this.context.atBound()) {
                this.consumeErrorToken();
            }
        }
        this.context.close(previousBound, opener);
        return this.complete(collection, map ? XiniKind.MAP_EXPR : XiniKind.LIST_EXPR);
    }

    /**
     * Parses an interpolating string expression.
     *
     * @return completed template expression
     */
    @NotNull
    private CompletedMarker template() {
        final Marker template = this.open();
        final int opener = this.parser().currentIndex();
        final int closer = this.context.closer(opener);
        this.bump();
        if (closer < 0) {
            if (!this.context.atBound()) {
                final Marker error = this.open();
                int distance = 0;
                while (!this.context.atBound()) {
                    this.context.poll(distance);
                    this.bump();
                    distance++;
                }
                this.complete(error, XiniKind.ERROR);
            }
            return this.complete(template, XiniKind.TEMPLATE_EXPR);
        }
        final int previousBound = this.context.narrow(closer);
        while (!this.context.atBound()) {
            final XiniKind kind = this.context.kind();
            if (kind == XiniKind.TEMPLATE_TEXT) {
                this.bump();
            } else if (kind == XiniKind.ERROR_TOKEN) {
                this.consumeErrorToken();
            } else if (kind == XiniKind.INTERPOLATION_OPEN
                    && this.context.closer(this.parser().currentIndex()) >= 0) {
                this.interpolation();
            } else {
                this.context.expected("string text or an interpolation", null);
                this.consumeErrorToken();
            }
        }
        this.context.close(previousBound, opener);
        return this.complete(template, XiniKind.TEMPLATE_EXPR);
    }

    /**
     * Parses one matched template interpolation.
     */
    private void interpolation() {
        final Marker interpolation = this.open();
        final int opener = this.parser().currentIndex();
        final int closer = this.context.closer(opener);
        this.bump();
        final int previousBound = this.context.narrow(closer);
        this.expression();
        if (this.context.kind() == XiniKind.COLON && this.context.closes(closer, opener)) {
            final int colon = this.parser().currentIndex();
            this.context.report(Diagnostic.builder(XiniScriptSyntaxCodes.FORMAT_SPECIFICATION_RESERVED,
                            XiniScriptSyntaxCodes.FORMAT_SPECIFICATION_RESERVED.message())
                    .label(Label.primary(this.rawSpan(colon)))
                    .help("format with a method, for example `.to_string().pad_start(4, \"0\")`")
                    .build());
            this.context.skipTo(closer);
        } else if (!this.context.atBound()) {
            this.context.expected("`}`", null);
            this.context.skipTo(closer);
        }
        this.context.close(previousBound, opener);
        this.complete(interpolation, XiniKind.INTERPOLATION);
    }

    /**
     * Parses a closure expression and restores outer jump context afterwards.
     *
     * @return completed closure expression
     */
    @NotNull
    private CompletedMarker closure() {
        final Marker closure = this.open();
        if (this.context.kind() == XiniKind.PIPE_PIPE) {
            this.bump();
        } else {
            this.bump();
            while (!this.context.atBound() && this.context.kind() != XiniKind.PIPE) {
                final int before = this.parser().position();
                if (this.closureParameterBoundary(this.context.kind())) {
                    break;
                }
                final Marker parameter = this.open();
                this.patterns.patternNoAlternatives();
                if (this.context.kind() == XiniKind.COLON) {
                    this.bump();
                    this.scriptTypes.type();
                }
                this.complete(parameter, XiniKind.CLOSURE_PARAM);
                if (this.context.kind() == XiniKind.COMMA) {
                    this.bump();
                } else if (this.context.kind() != XiniKind.PIPE) {
                    this.context.expected("`,` or `|`", null);
                    break;
                }
                if (this.parser().position() == before && !this.context.atBound()) {
                    this.consumeErrorToken();
                }
            }
            if (this.context.kind() == XiniKind.PIPE) {
                this.bump();
            } else {
                this.context.expected("`|`", null);
                this.complete(this.open(), XiniKind.ERROR);
            }
        }

        final int savedContext = this.blocks.enterClosure();
        try {
            if (this.context.kind() == XiniKind.ARROW) {
                this.bump();
                this.scriptTypes.type();
                if (this.context.braceAt() != -1) {
                    this.blocks.block();
                } else {
                    this.context.expected("a block", null);
                    this.complete(this.open(), XiniKind.ERROR);
                }
            } else {
                this.expressionOpen();
            }
        } finally {
            this.blocks.restoreContext(savedContext);
        }
        return this.complete(closure, XiniKind.CLOSURE_EXPR);
    }

    /**
     * Applies every postfix expression step without recursion.
     *
     * @param initial completed primary
     * @param initialSymbolShaped whether the primary may be a dotted symbol name
     * @param initialSuperPath whether the primary is a repeated {@code super} prefix
     * @param primaryStart raw index of the primary's first token
     * @return final expression and retained name-chain shape
     * @throws NullPointerException if {@code initial} is {@code null}
     */
    @NotNull
    private PostfixResult postfix(@NotNull final CompletedMarker initial, final boolean initialSymbolShaped,
                                  final boolean initialSuperPath, final int primaryStart) {
        CompletedMarker expression = Objects.requireNonNull(initial, "initial");
        boolean symbolShaped = initialSymbolShaped;
        boolean superPath = initialSuperPath;
        while (!this.context.atBound()) {
            final int brace = this.context.braceAt();
            final boolean fields = brace != -1 && expression.kind().equals(XiniKind.NAME_EXPR.kind())
                    && (brace >= 0 && !this.noStruct || this.structShaped(brace));
            if (brace < -1 && (!fields || this.noStruct)) {
                // a block without its opening brace begins behind the expression, whatever its first token is
                break;
            }
            if (this.context.kind() == XiniKind.AS) {
                expression = this.castError(expression);
                break;
            }
            if (fields) {
                if (this.noStruct) {
                    this.reportStructInHead(primaryStart);
                }
                expression = this.structLiteral(expression);
                symbolShaped = false;
                superPath = false;
                continue;
            }
            if (this.context.kind() == XiniKind.DOT) {
                final PostfixResult field = this.fieldOrMethod(expression, symbolShaped, superPath);
                if (field.expression() == expression) {
                    break;
                }
                expression = field.expression();
                symbolShaped = field.symbolShaped();
                superPath = field.superPath();
                continue;
            }
            if (this.context.kind() == XiniKind.L_PAREN
                    && this.context.closer(this.parser().currentIndex()) >= 0) {
                expression = this.argumentList(expression);
                symbolShaped = false;
                superPath = false;
                continue;
            }
            if (this.context.kind() == XiniKind.L_BRACKET
                    && this.context.closer(this.parser().currentIndex()) >= 0) {
                expression = this.indexSuffix(expression);
                symbolShaped = false;
                superPath = false;
                continue;
            }
            if (this.context.kind() == XiniKind.QUESTION) {
                final Marker attempt = expression.precede();
                this.bump();
                expression = this.complete(attempt, XiniKind.TRY_EXPR);
                symbolShaped = false;
                superPath = false;
                continue;
            }
            break;
        }
        return new PostfixResult(expression, symbolShaped, superPath);
    }

    /**
     * Reports and retains a cast spelled with {@code as}.
     *
     * @param operand completed operand
     * @return error node holding the operand and the cast
     */
    @NotNull
    private CompletedMarker castError(@NotNull final CompletedMarker operand) {
        final Marker error = operand.precede();
        final int cast = this.parser().currentIndex();
        final int typeIndex = this.context.next(cast);
        final int afterType = this.context.next(typeIndex);
        final String type = this.context.kindAt(typeIndex) == XiniKind.IDENT
                && this.context.kindAt(afterType) != XiniKind.DOT
                && this.context.kindAt(afterType) != XiniKind.COLON_COLON
                && this.context.kindAt(afterType) != XiniKind.LT
                && this.context.kindAt(afterType) != XiniKind.QUESTION
                ? cut(this.parser().tokens().text(typeIndex), 60) : "T";
        final Diagnostic.Builder builder = Diagnostic.builder(XiniScriptSyntaxCodes.AS_CAST,
                        XiniScriptSyntaxCodes.AS_CAST.message(Arg.code("type", type)))
                .label(Label.primary(this.rawSpan(cast)))
                .help("convert with `.to<T>()`, `.try_to<T>()` or a `*_to` form");
        final String conversion = type.equals("string") ? ".to_string()"
                : CAST_TYPES.contains(type) ? ".to<" + type + ">()" : null;
        final Suggestion change = conversion == null ? null : this.conversion(cast, typeIndex, afterType, conversion);
        if (change != null) {
            final Diagnostic.Builder _ = builder.suggest(change);
        }
        this.context.report(builder.build());
        this.bump();
        this.scriptTypes.type();
        return this.complete(error, XiniKind.ERROR);
    }

    /**
     * Builds the change that writes a cast as a conversion.
     *
     * <p>Only an arithmetic operand with a name in it is read here, back to where it starts. Everything else, such as
     * a comparison, a text or a quantity, may have no such conversion, and a comment would be lost.
     *
     * @param cast raw index of the word {@code as}
     * @param type raw index of the target type
     * @param behind raw index of the token behind the type
     * @param conversion the call that converts
     * @return the change, or {@code null} where it could be wrong
     * @since 0.2.0
     */
    @Nullable
    private Suggestion conversion(final int cast, final int type, final int behind,
                                  @NotNull final String conversion) {
        if (!CAST_ENDS.contains(this.context.kindAt(behind))) {
            return null;
        }
        for (int index = cast + 1; index < type; index++) {
            if (!isBlank(this.rawKind(index))) {
                return null;
            }
        }
        int last = cast - 1;
        while (last > 0 && isBlank(this.rawKind(last))) {
            last--;
        }
        if (this.parser().tokens().kind(last).isTrivia()) {
            return null;
        }
        boolean named = false;
        boolean compound = false;
        int depth = 0;
        int first = -1;
        for (int index = last; index >= 0 && cast - index <= MAX_CAST_OPERAND; index--) {
            final XiniKind kind = this.rawKind(index);
            if (this.parser().tokens().kind(index).isTrivia()) {
                continue;
            }
            if (kind == XiniKind.R_PAREN) {
                depth++;
            } else if (kind == XiniKind.L_PAREN && depth > 0) {
                depth--;
            } else if (depth == 0 && CAST_STARTS.contains(kind)) {
                final Span target = this.rawSpan(type);
                final int end = this.rawSpan(last).end();
                if (!named || first < 0) {
                    return null;
                }
                final String title = "Convert with `" + conversion + "`";
                return compound ? TextFixes.likely(title,
                        TextEdit.insert(target.unit(), this.rawSpan(first).start(), "("),
                        TextEdit.replace(Span.of(target.unit(), end, target.end()), ")" + conversion))
                        : TextFixes.likely(title,
                        TextEdit.replace(Span.of(target.unit(), end, target.end()), conversion));
            } else if (kind == XiniKind.IDENT || kind == XiniKind.SELF) {
                named = true;
            } else if (ARITHMETIC.contains(kind)) {
                compound |= depth == 0;
            } else if (!CAST_PARTS.contains(kind)) {
                return null;
            }
            first = index;
        }
        return null;
    }

    /**
     * Reports whether a token is only space between two others.
     *
     * @param kind the kind of the token
     * @return {@code true} for blanks and line ends
     * @since 0.2.0
     */
    private static boolean isBlank(@NotNull final XiniKind kind) {
        return kind == XiniKind.WHITESPACE || kind == XiniKind.NEWLINE;
    }

    /**
     * Parses one index step on a completed receiver.
     *
     * @param receiver completed receiver expression
     * @return completed index expression
     */
    @NotNull
    private CompletedMarker indexSuffix(@NotNull final CompletedMarker receiver) {
        final Marker index = receiver.precede();
        final int opener = this.parser().currentIndex();
        final int closer = this.context.closer(opener);
        if (!this.groupMayNest(opener)) {
            this.tooDeepGroup(opener);
        } else {
            this.bump();
            final int previousBound = this.context.narrow(closer);
            this.expression();
            if (!this.context.atBound()) {
                this.context.expected("`]`", null);
                this.context.skipTo(closer);
            }
            this.context.close(previousBound, opener);
        }
        return this.complete(index, XiniKind.INDEX_EXPR);
    }

    /**
     * Parses one field, tuple-index or method-call step.
     *
     * <p>A generic method opener is joint with its name, so whitespace before {@code <} remains available to comparison
     * parsing rather than being reclassified by type look-ahead.
     *
     * @param receiver completed receiver expression
     * @param symbolShaped whether the chain can still denote a dotted symbol
     * @param superPath whether the chain is still a repeated {@code super} prefix
     * @return completed postfix expression and updated name-chain shape
     */
    @NotNull
    private PostfixResult fieldOrMethod(@NotNull final CompletedMarker receiver, final boolean symbolShaped,
                                        final boolean superPath) {
        final int dot = this.parser().currentIndex();
        final int name = this.context.next(dot);
        final XiniKind nameKind = this.context.kindAt(name);
        final boolean symbolStep = symbolShaped && this.jointSymbolStep(dot);
        final boolean reserved = XiniKindSets.SCRIPT_KEYWORDS.contains(nameKind.kind());
        final boolean acceptedKeyword = reserved && nameKind != XiniKind.TRUE && nameKind != XiniKind.FALSE
                && (symbolStep || (superPath && nameKind == XiniKind.SUPER));
        final boolean accepted = nameKind == XiniKind.IDENT || nameKind == XiniKind.INT_LITERAL
                || nameKind == XiniKind.STRING || nameKind == XiniKind.RAW_STRING
                || nameKind == XiniKind.TEMPLATE_START || acceptedKeyword;
        if (!accepted) {
            final Marker error = receiver.precede();
            this.bump();
            this.context.expected("a name", reserved ? this.quotedSegmentHelp(name) : null,
                    reserved ? this.context.quotedSegmentFix(name, this.parser().tokens().text(name).toString())
                            : null);
            return new PostfixResult(this.complete(error, XiniKind.ERROR), false, false);
        }

        final int afterName = this.context.next(name);
        // `.name::<T>` is how another language writes type arguments, with or without a call; read it as `.name<T>`
        final boolean turbofish = nameKind == XiniKind.IDENT
                && this.context.kindAt(afterName) == XiniKind.COLON_COLON
                && this.context.kindAt(this.context.next(afterName)) == XiniKind.LT;
        final boolean genericMethod = turbofish || this.context.kindAt(afterName) == XiniKind.LT
                && (this.parser().tokens().flags(name) & TokenFlags.JOINT_WITH_NEXT) != 0
                && this.methodTypeArguments(afterName);
        if (nameKind == XiniKind.IDENT
                && ((this.context.kindAt(afterName) == XiniKind.L_PAREN
                && this.context.closer(afterName) >= 0) || genericMethod)) {
            final Marker method = receiver.precede();
            this.bump();
            this.context.name();
            if (turbofish) {
                this.context.report(ReservedWords.turbofish(this.parser().tokens().text(name).toString(),
                        this.context.span(afterName)));
                this.bump();
            }
            if (this.context.kind() == XiniKind.LT) {
                this.typeArguments();
            }
            if (this.context.kind() == XiniKind.L_PAREN
                    && this.context.closer(this.parser().currentIndex()) >= 0) {
                this.argumentList(null);
            }
            return new PostfixResult(this.complete(method, XiniKind.METHOD_CALL_EXPR), false, false);
        }

        final Marker field = receiver.precede();
        this.bump();
        if (nameKind == XiniKind.TEMPLATE_START) {
            this.template();
        } else {
            if (nameKind == XiniKind.INT_LITERAL) {
                final String text = this.parser().tokens().text(name);
                if (text.length() > 1 && text.charAt(0) == '0') {
                    this.context.expected("a tuple index without a leading zero", null);
                }
            }
            if (nameKind == XiniKind.IDENT) {
                if (symbolStep) {
                    this.context.exemptName();
                } else {
                    this.context.name();
                }
            } else if (acceptedKeyword) {
                this.context.exemptName();
            } else {
                this.bump();
            }
        }
        return new PostfixResult(this.complete(field, XiniKind.FIELD_EXPR),
                symbolStep && (nameKind == XiniKind.IDENT || acceptedKeyword),
                superPath && nameKind == XiniKind.SUPER);
    }

    /**
     * Tests whether one dot is joint with both surrounding significant tokens.
     *
     * @param dot raw index of the dot token
     * @return whether no trivia separates the dot from either name
     */
    private boolean jointSymbolStep(final int dot) {
        final TokenInput tokens = this.parser().tokens();
        int previous = dot - 1;
        while (previous >= 0 && tokens.kind(previous).isTrivia()) {
            this.context.poll(dot - previous);
            previous--;
        }
        return previous >= 0
                && (tokens.flags(previous) & TokenFlags.JOINT_WITH_NEXT) != 0
                && (tokens.flags(dot) & TokenFlags.JOINT_WITH_NEXT) != 0;
    }

    /**
     * Parses a named struct literal around an already completed name expression.
     *
     * @param name completed struct name
     * @return completed struct literal
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    private CompletedMarker structLiteral(@NotNull final CompletedMarker name) {
        final Marker struct = Objects.requireNonNull(name, "name").precede();
        final int opener = this.context.braceAt();
        final int closer = this.context.closer(opener);
        this.context.openBrace(opener, ScriptContext.LINE_END);
        final int previousBound = this.context.narrow(closer);
        while (!this.context.atBound()) {
            final int before = this.parser().position();
            if (this.context.kind() == XiniKind.DOT_DOT) {
                final Marker base = this.open();
                this.bump();
                this.expression();
                this.complete(base, XiniKind.STRUCT_BASE);
                if (this.context.kind() == XiniKind.COMMA) {
                    this.bump();
                }
                if (!this.context.atBound()) {
                    this.context.expected("`}`", null);
                    this.context.skipTo(closer);
                }
                break;
            }
            final Marker field = this.open();
            if (this.context.kind() == XiniKind.IDENT) {
                this.context.name();
                if (this.context.kind() == XiniKind.COLON) {
                    this.bump();
                    this.expression();
                }
                this.complete(field, XiniKind.FIELD_INIT);
            } else {
                this.context.expected("a field name or `..`", null);
                this.complete(field, XiniKind.ERROR);
            }
            if (this.context.kind() == XiniKind.COMMA) {
                this.bump();
            } else if (!this.context.atBound()) {
                this.context.expected("`,` or `}`", null);
                if (!this.context.startsLine()) {
                    this.skipListElement(closer);
                }
            }
            if (this.parser().position() == before && !this.context.atBound()) {
                this.consumeErrorToken();
            }
        }
        this.context.close(previousBound, opener);
        return this.complete(struct, XiniKind.STRUCT_EXPR);
    }

    /**
     * Parses a matched argument-list node, wrapped in a call node when a callee is given.
     *
     * @param callee completed callee of a call expression, or {@code null} for a method call
     * @return completed call expression, or the argument list when there is no callee
     */
    @NotNull
    private CompletedMarker argumentList(@Nullable final CompletedMarker callee) {
        final Marker call = callee == null ? null : callee.precede();
        final Marker arguments = this.open();
        final int opener = this.parser().currentIndex();
        final int closer = this.context.closer(opener);
        if (!this.groupMayNest(opener)) {
            this.tooDeepGroup(opener);
            return this.finishArguments(arguments, call);
        }
        this.bump();
        final int previousBound = this.context.narrow(closer);
        while (!this.context.atBound()) {
            final int before = this.parser().position();
            this.expression();
            if (this.context.kind() == XiniKind.COMMA) {
                this.bump();
            } else if (!this.context.atBound()) {
                this.context.expected("`,` or `)`", null);
                if (!this.context.startsLine()) {
                    this.skipListElement(closer);
                }
            }
            if (this.parser().position() == before && !this.context.atBound()) {
                this.consumeErrorToken();
            }
        }
        this.context.close(previousBound, opener);
        return this.finishArguments(arguments, call);
    }

    /**
     * Completes an argument list and, for a call, the call around it.
     *
     * @param arguments open argument-list marker
     * @param call open call marker, or {@code null}
     * @return completed call expression, or the argument list
     */
    @NotNull
    private CompletedMarker finishArguments(@NotNull final Marker arguments, @Nullable final Marker call) {
        final CompletedMarker list = this.complete(arguments, XiniKind.ARG_LIST);
        return call == null ? list : this.complete(call, XiniKind.CALL_EXPR);
    }

    /**
     * Parses method-call type arguments recognized by bounded lookahead.
     */
    private void typeArguments() {
        final Marker arguments = this.open();
        this.bump();
        this.scriptTypes.type();
        while (this.context.kind() == XiniKind.COMMA) {
            this.bump();
            this.scriptTypes.type();
        }
        if (this.context.kind() == XiniKind.GT) {
            this.bump();
        } else {
            this.context.expected("`,` or `>`", null);
            this.complete(this.open(), XiniKind.ERROR);
        }
        this.complete(arguments, XiniKind.TYPE_ARGUMENTS);
    }

    /**
     * Recognizes a complete bounded type-argument list followed by a matched call opener.
     *
     * <p>The iterative look-ahead accepts named and grouped type tokens consumed by {@link ScriptTypeRules}. It jumps
     * matched parentheses, tracks nested angle lists explicitly and leaves detailed validation to the real type parser.
     *
     * @param less raw index of the opening less-than token
     * @return whether the sequence has the method-call shape
     */
    private boolean methodTypeArguments(final int less) {
        final boolean[] content = new boolean[ScriptContext.TYPE_ARGUMENT_LOOKAHEAD + 1];
        int cursor = less;
        int inspected = 0;
        int angleDepth = 0;
        while (inspected < ScriptContext.TYPE_ARGUMENT_LOOKAHEAD) {
            cursor = this.context.next(cursor);
            inspected++;
            this.context.poll(inspected);
            final XiniKind kind = this.context.kindAt(cursor);
            if (kind == XiniKind.EOF) {
                return false;
            }
            if (kind == XiniKind.L_PAREN) {
                final int closer = this.context.closer(cursor);
                if (closer < 0) {
                    return false;
                }
                while (cursor < closer && inspected < ScriptContext.TYPE_ARGUMENT_LOOKAHEAD) {
                    cursor = this.context.next(cursor);
                    inspected++;
                    this.context.poll(inspected);
                    if (this.context.kindAt(cursor) == XiniKind.EOF) {
                        return false;
                    }
                }
                if (cursor != closer) {
                    return false;
                }
                content[angleDepth] = true;
            } else if (kind == XiniKind.LT) {
                if (!content[angleDepth] || angleDepth + 1 >= content.length) {
                    return false;
                }
                angleDepth++;
                content[angleDepth] = false;
            } else if (kind == XiniKind.COMMA) {
                if (!content[angleDepth]) {
                    return false;
                }
                content[angleDepth] = false;
            } else if (kind == XiniKind.GT) {
                if (!content[angleDepth]) {
                    return false;
                }
                if (angleDepth == 0) {
                    final int opener = this.context.next(cursor);
                    return this.context.kindAt(opener) == XiniKind.L_PAREN
                            && this.context.closer(opener) >= 0;
                }
                content[angleDepth] = false;
                angleDepth--;
                content[angleDepth] = true;
            } else if (isMethodTypeToken(kind)) {
                content[angleDepth] = true;
            } else {
                return false;
            }
        }
        return false;
    }

    /**
     * Tests one non-delimiter token admitted by method type-argument look-ahead.
     *
     * @param kind candidate token kind
     * @return whether the real type parser can consume the token in some type form
     */
    private static boolean isMethodTypeToken(@NotNull final XiniKind kind) {
        return kind == XiniKind.IDENT || kind == XiniKind.COLON_COLON || kind == XiniKind.QUESTION;
    }

    /**
     * Reports a direct struct literal in a control-flow head.
     *
     * @param rawIndex raw index of the name node's first token
     */
    private void reportStructInHead(final int rawIndex) {
        this.context.report(Diagnostic.builder(XiniScriptSyntaxCodes.STRUCT_LITERAL_IN_HEAD,
                        XiniScriptSyntaxCodes.STRUCT_LITERAL_IN_HEAD.message())
                .label(Label.primary(this.rawSpan(rawIndex)))
                .help("write `(Name { ... })`")
                .build());
    }

    /**
     * Tests whether the first struct tokens disambiguate a literal from a control-flow block.
     *
     * @param opener raw brace index, or the number of a block without an opening brace
     * @return whether a struct literal begins there
     */
    private boolean structShaped(final int opener) {
        final int first = opener < 0 ? ~opener : this.context.next(opener);
        if (this.context.kindAt(first) == XiniKind.DOT_DOT) {
            return true;
        }
        if (this.context.kindAt(first) != XiniKind.IDENT) {
            return false;
        }
        final XiniKind second = this.context.kindAt(this.context.next(first));
        return second == XiniKind.COLON || second == XiniKind.COMMA;
    }

    /**
     * Reports and returns a zero-width primary recovery node.
     *
     * @param expected fixed expected construct
     * @param help optional repair guidance
     * @return recovery node
     * @throws NullPointerException if {@code expected} is {@code null}
     */
    @NotNull
    private CompletedMarker unexpectedPrimary(@NotNull final String expected, @Nullable final String help) {
        this.context.expected(Objects.requireNonNull(expected, "expected"), help);
        return this.complete(this.open(), XiniKind.ERROR);
    }

    /**
     * Returns repair guidance for a keyword that stands where a field name follows a dot.
     *
     * <p>A path such as {@code self.type} is answered with {@code write self."type"}; a receiver that is not a plain
     * dotted path gets the general guidance.
     *
     * @param name raw index of the keyword
     * @return quoted-segment guidance
     * @since 0.2.0
     */
    @NotNull
    private String quotedSegmentHelp(final int name) {
        final String quoted = this.context.quotedSegment(name, this.parser().tokens().text(name).toString());
        return quoted != null ? quoted : ScriptContext.GENERAL_QUOTED_SEGMENT_HELP;
    }

    /**
     * Returns repair guidance when a rejected name token is a reserved word.
     *
     * @param kind rejected name-token kind
     * @return quoted-segment guidance, or {@code null} for a non-keyword token
     */
    @Nullable
    private String reservedNameHelp(@NotNull final XiniKind kind) {
        return XiniKindSets.SCRIPT_KEYWORDS.contains(kind.kind()) ? ScriptContext.GENERAL_QUOTED_SEGMENT_HELP : null;
    }

    /**
     * Reports whether a matched group may open another expression run.
     *
     * @param opener raw opener index
     * @return whether parser nesting remains available
     */
    private boolean groupMayNest(final int opener) {
        if (this.parser().depth() < this.parser().options().maxNesting()) {
            return true;
        }
        this.context.tooDeep(opener, false);
        return false;
    }

    /**
     * Consumes a refused matched group into one error node.
     *
     * @param opener raw opener index
     * @return recovery node
     */
    @NotNull
    private CompletedMarker tooDeepGroup(final int opener) {
        this.context.tooDeep(opener, false);
        final Marker error = this.open();
        final int end = this.context.after(opener);
        while (!this.context.atBound() && this.parser().currentIndex() < end) {
            this.bump();
        }
        return this.complete(error, XiniKind.ERROR);
    }

    /**
     * Updates script comparison-chain state before one operand is parsed.
     *
     * @param operand raw index of the operand token
     * @return whether the resulting operand must be wrapped in an error node
     */
    private boolean updateScriptComparison(final int operand) {
        if (this.firstScriptOperand) {
            return false;
        }
        final TokenInput tokens = this.parser().tokens();
        int operator = operand - 1;
        while (operator >= 0) {
            this.context.poll(operand - operator);
            if (tokens.kind(operator).isTrivia()) {
                operator--;
                continue;
            }
            final XiniKind kind = this.rawKind(operator);
            if (kind == XiniKind.MINUS || kind == XiniKind.BANG) {
                operator--;
                continue;
            }
            if (kind == XiniKind.AMP_AMP || kind == XiniKind.PIPE_PIPE
                    || kind == XiniKind.QUESTION_QUESTION) {
                this.scriptCompared = -1;
                this.scriptChainReported = false;
                return false;
            }
            if (!this.isScriptComparison(operator, kind)) {
                return false;
            }
            if (this.scriptCompared >= 0 && !this.scriptChainReported) {
                this.scriptChainReported = true;
                this.context.report(Diagnostic.builder(XiniScriptSyntaxCodes.CHAINED_COMPARISON,
                                XiniScriptSyntaxCodes.CHAINED_COMPARISON.message())
                        .label(Label.primary(this.comparisonSpan(operator)))
                        .secondary(this.comparisonSpan(this.scriptCompared), "the first comparison")
                        .help("group one comparison in parentheses or join two with `&&`")
                        .build());
                this.scriptCompared = operator;
                return true;
            }
            this.scriptCompared = operator;
            return false;
        }
        return false;
    }

    /**
     * Tests whether a raw operator component introduces a script comparison.
     *
     * @param index raw component index
     * @param kind declaration kind
     * @return whether this is a comparison rather than part of a right shift
     */
    private boolean isScriptComparison(final int index, @NotNull final XiniKind kind) {
        if (kind == XiniKind.EQ_EQ || kind == XiniKind.BANG_EQ || kind == XiniKind.LT
                || kind == XiniKind.LT_EQ || kind == XiniKind.EQUALS) {
            return true;
        }
        if (kind != XiniKind.GT) {
            return false;
        }
        final TokenInput tokens = this.parser().tokens();
        return index == 0 || this.rawKind(index - 1) != XiniKind.GT
                || (tokens.flags(index - 1) & TokenFlags.JOINT_WITH_NEXT) == 0;
    }

    /**
     * Finds the final {@code ::} of an identifier's dotted qualifier.
     *
     * @param start raw first identifier index
     * @return separator index, or {@code -1}
     */
    private int nameQualifierEnd(final int start) {
        int cursor = this.context.next(start);
        boolean dotted = false;
        while (this.context.kindAt(cursor) == XiniKind.DOT) {
            final int name = this.context.next(cursor);
            if (this.context.kindAt(name) != XiniKind.IDENT) {
                return -1;
            }
            cursor = this.context.next(name);
            dotted = true;
        }
        // `receiver.method::<T>` is a method with another language's type arguments, not a qualified name
        if (dotted && this.context.kindAt(cursor) == XiniKind.COLON_COLON
                && this.context.kindAt(this.context.next(cursor)) == XiniKind.LT) {
            return -1;
        }
        return this.context.kindAt(cursor) == XiniKind.COLON_COLON ? cursor : -1;
    }

    /**
     * Skips malformed list content to a comma or the raw closer.
     *
     * @param bound raw closer index
     */
    private void skipListElement(final int bound) {
        int cursor = this.parser().currentIndex();
        while (cursor < bound && this.context.kindAt(cursor) != XiniKind.COMMA) {
            cursor = this.context.after(cursor);
        }
        this.context.skipTo(cursor);
    }

    /**
     * Reports and wraps tokens left after a complete body expression.
     */
    private void trailingScriptTokens() {
        if (this.context.atBound()) {
            return;
        }
        this.context.unexpected("an operator or the end of the expression", null, null);
        int cursor = this.parser().currentIndex();
        while (this.context.kindAt(cursor) != XiniKind.EOF) {
            final int next = this.context.next(cursor);
            if (next == cursor) {
                break;
            }
            cursor = next;
        }
        this.context.skipTo(cursor);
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
     * Tests an unmatched script-local opener.
     *
     * @param kind current declaration kind
     * @param index raw token index
     * @return whether no matching closer exists
     */
    private boolean unmatchedOpener(@NotNull final XiniKind kind, final int index) {
        return (kind == XiniKind.L_PAREN || kind == XiniKind.L_BRACKET || kind == XiniKind.L_BRACE)
                && this.context.closer(index) < 0;
    }

    /**
     * Describes the closer required by an opener kind.
     *
     * @param kind opener kind
     * @return fixed expected-syntax phrase
     */
    @NotNull
    private String expectedCloser(@NotNull final XiniKind kind) {
        return switch (kind) {
            case L_PAREN -> "a closing `)`";
            case L_BRACKET -> "a closing `]`";
            case L_BRACE -> "a closing `}`";
            default -> "a closing delimiter";
        };
    }

    /**
     * Tests whether a token ends a malformed closure parameter scan.
     *
     * @param kind token kind
     * @return whether no parameter can begin there
     */
    private boolean closureParameterBoundary(@NotNull final XiniKind kind) {
        return kind == XiniKind.L_BRACE || kind == XiniKind.R_BRACE || kind == XiniKind.FAT_ARROW
                || kind == XiniKind.SEMI || kind == XiniKind.R_PAREN || kind == XiniKind.R_BRACKET;
    }

    /**
     * Maps a raw token to its XINI declaration.
     *
     * @param index raw token index
     * @return declaration kind or error-token fallback
     */
    @NotNull
    private XiniKind rawKind(final int index) {
        final XiniKind kind = XiniKind.of(this.parser().tokens().kind(index));
        return kind == null ? XiniKind.ERROR_TOKEN : kind;
    }

    /**
     * Returns the source span of one raw token.
     *
     * @param index raw token index
     * @return exact token span
     */
    @NotNull
    private Span rawSpan(final int index) {
        final TokenInput tokens = this.parser().tokens();
        return Span.of(tokens.unitId(index), tokens.start(index), tokens.end(index));
    }

    /**
     * Cuts a source-derived identifier without splitting a surrogate pair.
     *
     * @param text identifier text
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

    /**
     * Finds lexer-owned failures before condition parsing and resets per-condition state.
     */
    private void scanFlags() {
        final TokenInput tokens = this.parser().tokens();
        final int[] openers = new int[Math.max(MAX_UNMATCHED_PARENTHESES + 1, this.maxConditionNesting + 1)];
        int openDepth = 0;
        this.unmatchedParentheses.clear();
        boolean first = true;
        for (int index = this.line.index(); index < tokens.size(); index++) {
            if ((index & 1_023) == 0) {
                this.parser().options().cancellation().checkCancelled();
            }
            if (tokens.kind(index).isTrivia()) {
                continue;
            }
            final XiniKind kind = this.line.kindAt(index);
            if (kind == XiniKind.EOF
                    || (!first && (tokens.flags(index) & TokenFlags.AT_LINE_START) != 0)) {
                break;
            }
            first = false;
            if ((tokens.flags(index) & (TokenFlags.MALFORMED | TokenFlags.UNTERMINATED)) != 0) {
                this.reported = true;
            }
            if (kind == XiniKind.L_PAREN) {
                if (openDepth < openers.length) {
                    openers[openDepth] = index;
                }
                openDepth++;
            } else if (kind == XiniKind.R_PAREN && openDepth > 0) {
                openDepth--;
            }
        }
        final int trackedOpeners = Math.min(openDepth, openers.length);
        for (int index = 0; index < trackedOpeners; index++) {
            this.unmatchedParentheses.set(openers[index]);
        }
        this.conditionLimitOpener = openDepth > this.maxConditionNesting
                ? openers[this.maxConditionNesting]
                : -1;
        this.compared = -1;
        this.nesting = 0;
        this.unmatchedDepth = 0;
        this.chainedComparison = false;
    }

    /**
     * Updates condition comparison state and counts prefix bangs directly before an operand.
     *
     * @param index raw token index of the operand
     * @return number of prefix bangs around the operand
     */
    private int operandContext(final int index) {
        final TokenInput tokens = this.parser().tokens();
        int bangs = 0;
        int at = index - 1;
        while (at >= 0) {
            if (tokens.kind(at).isTrivia()) {
                at--;
                continue;
            }
            final XiniKind kind = this.line.kindAt(at);
            if (kind == XiniKind.BANG) {
                bangs++;
                at--;
                continue;
            }
            if (kind == XiniKind.AMP_AMP || kind == XiniKind.PIPE_PIPE) {
                this.compared = -1;
            } else if (isComparison(kind)) {
                if (this.compared >= 0 && this.compared != at && !this.reported) {
                    this.reported = true;
                    this.chainedComparison = true;
                    this.line.report(Diagnostic.builder(XiniPreprocessSyntaxCodes.INVALID_CONDITION,
                                    XiniPreprocessSyntaxCodes.INVALID_CONDITION.message(
                                            Arg.text("reason", "comparison operators cannot be chained")))
                            .label(Label.primary(this.comparisonSpan(at)))
                            .secondary(this.comparisonSpan(this.compared), "the first comparison")
                            .help("group one comparison in parentheses or join two with `&&`")
                            .build());
                }
                this.compared = at;
            }
            break;
        }
        return bangs;
    }

    /**
     * Parses one total condition atom without returning a missing result to the Pratt driver.
     *
     * @return completed expression or recovery marker
     */
    @NotNull
    private CompletedMarker conditionAtom() {
        if (!this.line.onLine()) {
            this.invalid(this.parser().insertionSpan(), "expected an operand, found the end of the line", null);
            return this.complete(this.open(), XiniKind.ERROR);
        }
        final int index = this.line.index();
        final XiniKind kind = this.line.kindAt(index);
        this.chainedComparison = false;
        final int bangs = this.operandContext(index);
        if (this.nesting + bangs + (kind == XiniKind.L_PAREN ? 1 : 0) > this.maxConditionNesting) {
            this.reportConditionTooDeep(index);
            final Marker error = this.open();
            do {
                this.bump();
            } while (this.line.onLine());
            return this.complete(error, XiniKind.ERROR);
        }
        if (kind == XiniKind.L_PAREN && this.unmatchedParentheses.get(index)
                && this.unmatchedDepth >= MAX_UNMATCHED_PARENTHESES) {
            if (this.conditionLimitOpener >= 0) {
                this.reportConditionTooDeep(this.conditionLimitOpener);
            }
            final Marker error = this.open();
            do {
                this.bump();
            } while (this.line.onLine());
            return this.complete(error, XiniKind.ERROR);
        }
        if (this.line.flagged()) {
            final Marker error = this.open();
            this.bump();
            return this.complete(error, XiniKind.ERROR);
        }
        final CompletedMarker expression = switch (kind) {
            case TRUE, FALSE, INT_LITERAL, STRING, RAW_STRING -> this.literal();
            case MINUS -> this.negativeInteger(index);
            case L_PAREN -> this.conditionParenthesized(bangs);
            case FLOAT_LITERAL, DURATION_LITERAL, SIZE_LITERAL, UNIT_LITERAL -> this.unsupportedLiteral(index, kind);
            default -> this.isWord(kind) ? this.word(index) : this.unexpectedOperand(index, kind);
        };
        if (!this.chainedComparison) {
            return expression;
        }
        final Marker error = expression.precede();
        return this.complete(error, XiniKind.ERROR);
    }

    /**
     * Reports the effective condition-depth limit once at the offending opener.
     *
     * @param index raw token index of the opener beyond the limit
     */
    private void reportConditionTooDeep(final int index) {
        if (!this.reported) {
            this.reported = true;
            this.line.report(XiniPreprocessSyntaxCodes.CONDITION_TOO_DEEP,
                    XiniPreprocessSyntaxCodes.CONDITION_TOO_DEEP.message(
                            Arg.number("limit", this.maxConditionNesting)), this.line.span(index));
        }
    }

    /**
     * Parses a minus sign followed by an integer condition literal.
     *
     * @param index raw index of the minus sign
     * @return completed prefix or recovery marker
     */
    @NotNull
    private CompletedMarker negativeInteger(final int index) {
        final int next = this.line.nextOnLine(index);
        if (next >= 0 && this.line.kindAt(next) == XiniKind.INT_LITERAL
                && (this.parser().tokens().flags(next) & TokenFlags.MALFORMED) == 0) {
            final Marker prefix = this.open();
            this.bump();
            final Marker literal = this.open();
            this.bump();
            this.complete(literal, XiniKind.LITERAL_EXPR);
            return this.complete(prefix, XiniKind.PREFIX_EXPR);
        }
        this.invalid(this.line.span(index), "`-` is allowed only before an integer literal",
                "a condition has no arithmetic");
        final Marker error = this.open();
        this.bump();
        return this.complete(error, XiniKind.ERROR);
    }

    /**
     * Parses one parenthesized condition while isolating comparison-chain state.
     *
     * @param bangs number of prefix bangs before the opening parenthesis
     * @return completed parenthesized marker
     */
    @NotNull
    private CompletedMarker conditionParenthesized(final int bangs) {
        final int opening = this.line.index();
        final Marker paren = this.open();
        this.bump();
        final int outerCompared = this.compared;
        final int outerNesting = this.nesting;
        final int outerUnmatchedDepth = this.unmatchedDepth;
        this.compared = -1;
        this.nesting += bangs + 1;
        if (this.unmatchedParentheses.get(opening)) {
            this.unmatchedDepth++;
        }
        Pratt.expression(this.parser(), CONDITION_OPERATORS, this.conditionAtom);
        this.compared = outerCompared;
        this.nesting = outerNesting;
        this.unmatchedDepth = outerUnmatchedDepth;
        if (this.line.onLine() && this.current() == XiniKind.R_PAREN) {
            this.bump();
        } else {
            final boolean onLine = this.line.onLine();
            this.invalid(onLine ? this.line.span(this.line.index()) : this.parser().insertionSpan(),
                    "expected `)`", null);
            if (onLine) {
                final Marker error = this.open();
                do {
                    this.bump();
                } while (this.line.onLine());
                this.complete(error, XiniKind.ERROR);
            } else {
                this.complete(this.open(), XiniKind.ERROR);
            }
        }
        return this.complete(paren, XiniKind.PAREN_EXPR);
    }

    /**
     * Reports and retains a literal outside the condition subset.
     *
     * @param index raw token index
     * @param kind rejected literal kind
     * @return completed recovery marker
     */
    @NotNull
    private CompletedMarker unsupportedLiteral(final int index, @NotNull final XiniKind kind) {
        this.invalid(this.line.span(index), "a condition takes integer, string and boolean literals, found a "
                + kind.kind().display(), null);
        final Marker error = this.open();
        this.bump();
        return this.complete(error, XiniKind.ERROR);
    }

    /**
     * Reports a token that cannot begin a condition operand without consuming it.
     *
     * @param index raw token index
     * @param kind unexpected token kind
     * @return zero-width recovery marker
     */
    @NotNull
    private CompletedMarker unexpectedOperand(final int index, @NotNull final XiniKind kind) {
        this.invalid(this.line.span(index), "expected an operand, found " + ExpectedTexts.phrase(kind.kind().display()),
                null);
        return this.complete(this.open(), XiniKind.ERROR);
    }

    /**
     * Parses a condition symbol or the special {@code defined(...)} form.
     *
     * @param index raw token index of the first word
     * @return completed expression marker
     */
    @NotNull
    private CompletedMarker word(final int index) {
        if (this.line.kindAt(index) == XiniKind.IDENT && this.line.text(index).equals("defined")) {
            final int next = this.line.nextOnLine(index);
            if (next >= 0 && this.line.kindAt(next) == XiniKind.L_PAREN) {
                final Marker defined = this.open();
                this.bump();
                this.bump();
                if (this.line.onLine() && this.isWord(this.current()) && !this.line.flagged()) {
                    this.symbol();
                } else {
                    this.invalid(this.line.onLine() ? this.line.span(this.line.index())
                            : this.parser().insertionSpan(), "expected a symbol name in `defined( )`", null);
                    this.complete(this.open(), XiniKind.ERROR);
                }
                if (this.line.onLine() && this.current() == XiniKind.R_PAREN) {
                    this.bump();
                } else {
                    this.invalid(this.line.onLine() ? this.line.span(this.line.index())
                            : this.parser().insertionSpan(), "expected `)` after the symbol name", null);
                    this.complete(this.open(), XiniKind.ERROR);
                }
                return this.complete(defined, XiniKind.DEFINED_EXPR);
            }
            this.invalid(this.line.span(index), "`defined` needs parentheses",
                    "write `defined(NAME)` or use `#ifdef NAME`");
            final Marker error = this.open();
            this.bump();
            if (this.line.onLine() && this.isWord(this.current()) && !this.line.flagged()) {
                this.symbol();
            }
            return this.complete(error, XiniKind.ERROR);
        }
        return this.symbol();
    }

    /**
     * Parses a jointly dotted condition symbol and remaps keyword parts to identifiers.
     *
     * @return completed symbol marker
     */
    @NotNull
    private CompletedMarker symbol() {
        final Marker symbol = this.open();
        this.parser().bumpRemap(XiniKind.IDENT.kind());
        while (this.line.onLine() && this.current() == XiniKind.DOT) {
            final int dot = this.line.index();
            final int next = this.line.nextOnLine(dot);
            final TokenInput tokens = this.parser().tokens();
            if (next < 0 || !this.isWord(this.line.kindAt(next))
                    || (tokens.flags(dot) & TokenFlags.JOINT_WITH_NEXT) == 0
                    || (tokens.flags(dot - 1) & TokenFlags.JOINT_WITH_NEXT) == 0
                    || (tokens.flags(next) & (TokenFlags.MALFORMED | TokenFlags.UNTERMINATED)) != 0) {
                break;
            }
            this.bump();
            this.parser().bumpRemap(XiniKind.IDENT.kind());
        }
        return this.complete(symbol, XiniKind.SYMBOL_REF);
    }

    /**
     * Tests token kinds accepted as a condition symbol word.
     *
     * @param kind token kind
     * @return whether the token can be remapped to an identifier
     */
    private boolean isWord(@NotNull final XiniKind kind) {
        return kind == XiniKind.IDENT || kind == XiniKind.UNDERSCORE
                || (kind != XiniKind.TRUE && kind != XiniKind.FALSE
                && XiniKindSets.SCRIPT_KEYWORDS.contains(kind.kind()));
    }

    /**
     * Returns the complete source span of a comparison operator component.
     *
     * @param index raw index of the final operator component
     * @return complete source span of the comparison operator
     */
    @NotNull
    private Span comparisonSpan(final int index) {
        final TokenInput tokens = this.parser().tokens();
        if (this.rawKind(index) == XiniKind.EQUALS && index > 0 && this.rawKind(index - 1) == XiniKind.GT
                && (tokens.flags(index - 1) & TokenFlags.JOINT_WITH_NEXT) != 0) {
            return Span.of(tokens.unitId(index - 1), tokens.start(index - 1), tokens.end(index));
        }
        return this.rawSpan(index);
    }

    /**
     * Tests whether a raw operator component belongs to the comparison level.
     *
     * @param kind operator component kind
     * @return whether the kind introduces a comparison
     */
    private static boolean isComparison(@NotNull final XiniKind kind) {
        return kind == XiniKind.EQ_EQ || kind == XiniKind.BANG_EQ || kind == XiniKind.LT
                || kind == XiniKind.LT_EQ || kind == XiniKind.GT || kind == XiniKind.EQUALS;
    }

    /**
     * Tests whether a token belongs to any binary script operator row.
     *
     * @param kind declaration kind
     * @return whether the token can continue a binary expression
     */
    static boolean isBinaryOperator(@NotNull final XiniKind kind) {
        return SCRIPT_OPERATORS.operatorTokens().contains(kind.kind()) || kind == XiniKind.EQUALS;
    }

    /**
     * Reports the first parser-owned problem of the current condition.
     *
     * @param span primary source span
     * @param reason fixed non-secret-bearing reason
     * @param help optional repair guidance
     */
    private void invalid(@NotNull final Span span, @NotNull final String reason, @Nullable final String help) {
        if (this.reported || this.line.truncatedHere()) {
            return;
        }
        this.reported = true;
        final Diagnostic.Builder builder = Diagnostic.builder(XiniPreprocessSyntaxCodes.INVALID_CONDITION,
                        XiniPreprocessSyntaxCodes.INVALID_CONDITION.message(Arg.text("reason", reason)))
                .label(Label.primary(span));
        this.line.report(help == null ? builder.build() : builder.help(help).build());
    }

    /**
     * Holds the result of one iterative postfix pass.
     *
     * @param expression completed final expression
     * @param symbolShaped whether the chain still has dotted-symbol shape
     * @param superPath whether the chain remains a repeated {@code super} path
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PostfixResult(@NotNull CompletedMarker expression, boolean symbolShaped, boolean superPath) {
    }
}
