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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.unify.Expectation;
import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.view.AstView;
import de.splatgames.aether.xini.model.library.LibraryModules;
import de.splatgames.aether.xini.script.check.internal.CheckAccess;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.HirMethod;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.hir.MethodRef;
import de.splatgames.aether.xini.script.hir.UnaryOperator;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.XiniEdge;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.name.internal.NameAccess;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import de.splatgames.aether.xini.syntax.view.script.body.FunctionBodyView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ConstDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ImplDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamListView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamView;
import de.splatgames.aether.xini.syntax.view.script.expression.AnchorExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.BinaryExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.BlockExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.BreakExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.CallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ClosureExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ContinueExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.FieldExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ForExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.IfArmView;
import de.splatgames.aether.xini.syntax.view.script.expression.IfExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.IndexExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.LetConditionView;
import de.splatgames.aether.xini.syntax.view.script.expression.ListExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.LiteralExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.LoopExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MapExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MatchExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MethodCallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ParenExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.PrefixExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ReturnExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.StructExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.TemplateExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.TryExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.TupleExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.WhileExprView;
import de.splatgames.aether.xini.syntax.view.script.pattern.PatternView;
import de.splatgames.aether.xini.syntax.view.script.statement.AssignStmtView;
import de.splatgames.aether.xini.syntax.view.script.statement.EmptyStmtView;
import de.splatgames.aether.xini.syntax.view.script.statement.ExprStmtView;
import de.splatgames.aether.xini.syntax.view.script.statement.LetStmtView;
import de.splatgames.aether.xini.syntax.view.script.statement.StmtView;
import de.splatgames.aether.xini.syntax.view.script.type.TypeView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Checks one script body and lowers it to the typed tree.
 *
 * <p>The checker is bidirectional and local to one body. An expectation carries the type that a position wants down
 * into an expression, and a unification table solves the types of locals and adaptable literals inside the body;
 * nothing is inferred across keys or functions, and every signature is read from the load's type table. Nothing widens:
 * an operator needs the same type on both sides, and an unsuffixed literal takes the type of its position or of its
 * partner operand.
 *
 * <h2>Usage</h2>
 * One checker checks one body. Build a {@link CheckEnvironment} for the file, create the checker and hand it the
 * declaration of an item function:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=checkItemFunction :
 * final CheckEnvironment environment = CheckEnvironment.of(file, scopes, types, symbols,
 *         annotation -> CheckType.ERROR, diagnostics, Budget.builder().build());
 * final HirFunction checked = TypeChecker.create(environment).checkFunction(function, declaration);
 * return checked.body().type().name();
 * }
 * <!-- @formatter:on -->
 *
 * <p>A closure in the typed tree names the locals it reads from outside. For the function
 * {@code fn scale(factor: int) -> fn(int) -> int = |x| x * factor;} the list is {@code factor}:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=listCaptures :
 * final HirFunction checked = TypeChecker.create(environment).checkFunction(function, declaration);
 * final HirExpr.Closure closure = (HirExpr.Closure) checked.body();
 * return closure.captures().stream().map(LocalId::name).toList();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Malformed input never throws. Every problem is a diagnostic in the environment's sink and a poison node
 *       ({@link HirExpr.Error} or a node of the error type) in the tree; poison suppresses follow-up findings.</li>
 *   <li>Only a budget or cancellation abort propagates, as the stackless
 *       {@link de.splatgames.aether.nodes.control.BudgetExceededException} or
 *       {@link de.splatgames.aether.nodes.control.CancelledException}. The budget is charged once for every
 *       expression, statement and rebuilt node, which also polls cancellation at the budget's check interval.</li>
 *   <li>Integer overflow is a run-time trap, not a check error: {@code p: u8 = 200 + 100} type-checks. The only
 *       folding is the negative literal: {@code -128} is one literal that fits {@code i8}, while {@code -(128)}
 *       is not.</li>
 *   <li>The same input gives the same tree and the same diagnostics in the same order.</li>
 *   <li>An adaptable literal that has no expected type becomes {@code int}, {@code long} or {@code double} when it is
 *       bound by {@code let}; in an operator it takes the type of the other operand. A value that only {@code u64}
 *       holds needs the expected type {@code u64} ({@code XINI2303} otherwise).</li>
 * </ul>
 *
 * <h2>Limits</h2>
 * The parser's nesting limit bounds brackets and blocks only; operator chains, prefix chains and call chains are built
 * by loops and can be thousands of links long. The checker therefore counts every level of the typed tree, and a body
 * deeper than {@link #MAX_DEPTH} is reported once as {@code XINI2118} at the first node that was not entered. The one
 * exception is a chain of binary operations along its left side: its links are typed in a loop and count as one level,
 * and {@link de.splatgames.aether.xini.script.hir.HirExpr.Binary} compares, hashes and prints such a chain in a loop as
 * well. At most {@link #MAX_DIAGNOSTICS} diagnostics are reported per checker; the rest are dropped and typing goes on.
 *
 * <h2>Not yet supported</h2>
 * Functions of host modules and quantity unit literals produce an internal-bug diagnostic and a
 * poison node. So does an anchored path, other than the {@code self} of a method, that the
 * {@linkplain CheckEnvironment#configuration() configuration} of the environment does not list.
 * No load reaches the checker with such a form.
 *
 * <h2>Thread safety</h2>
 * The instance and its environment are not thread-safe. Two checkers on two threads, each with its own environment,
 * are independent.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CheckEnvironment
 * @see HirFunction
 */
@ApiStatus.Experimental
public final class TypeChecker {

    static {
        CheckAccess.register(new Calls());
    }

    /**
     * Number of levels of the typed tree that a body may have; a chain of binary operations counts as one.
     */
    public static final int MAX_DEPTH = 256;
    /**
     * Number of diagnostics one checker reports; further ones are dropped.
     */
    public static final int MAX_DIAGNOSTICS = 4_096;

    /**
     * Environment of the file.
     */
    @NotNull private final CheckEnvironment environment;
    /**
     * Budget charged per node.
     */
    @NotNull private final Budget budget;
    /**
     * Report sink with the diagnostic cap.
     */
    @NotNull private final CheckReports reports;
    /**
     * Type solver.
     */
    @NotNull private final Inference inference;
    /**
     * Literal typing.
     */
    @NotNull private final LiteralTyping literals;
    /**
     * Typing of names, paths and calls.
     */
    @NotNull private final PathTyping paths;
    /**
     * Typing of the binary operators of types with units.
     */
    @NotNull private final UnitOperators units;
    /**
     * Typing of literals of composite types, constructors, {@code ??} and interpolation.
     */
    @NotNull private final DataTyping data;
    /**
     * Typing of patterns.
     */
    @NotNull private final PatternTyping patterns;
    /**
     * Typing of {@code match} and of conditions with a pattern.
     */
    @NotNull private final MatchTyping matches;
    /**
     * Typing of field and index access, method calls and assigned places.
     */
    @NotNull private final MemberTyping members;
    /**
     * Typing of closures, calls of values, loops and jumps.
     */
    @NotNull private final FlowTyping flow;
    /**
     * Typing of configuration paths.
     */
    @NotNull private final ConfigurationTyping configuration;
    /**
     * Rules about who may write keys.
     */
    @NotNull private final EffectChecker effects;
    /**
     * Visible locals.
     */
    @NotNull private final LocalScopes scopes = new LocalScopes();

    /**
     * What this body takes from files, recorded where names resolve.
     */
    @NotNull private final References references;
    /**
     * Application of a unit, asked which names are units.
     */
    @NotNull private final PostfixUnits postfixUnits;
    /**
     * Span of the postfix-unit operand that is typed next with the type of the operand beside it, or {@code null}.
     */
    @Nullable private Span partnerSpan;
    /**
     * Resolved type of the operand beside {@link #partnerSpan}, or {@code null}.
     */
    @Nullable private CheckType partnerType;
    /**
     * Typing of built-in functions, methods and constants.
     */
    @NotNull private final BuiltinTyping builtins;
    /**
     * Checks that wait for the literal variables.
     */
    @NotNull private final List<Deferred> deferred = new ArrayList<>();
    /**
     * Expression statements that end in a semicolon.
     */
    @NotNull private final List<Draft> discarded = new ArrayList<>();
    /**
     * Collector of what is known at a caret, or {@code null} for an ordinary check.
     */
    @Nullable private final CaretRecorder caret;
    /**
     * Current level of the typed tree.
     */
    private int depth;
    /**
     * Whether {@code XINI2118} was reported.
     */
    private boolean depthReported;
    /**
     * The link of an operator chain that is typed already and waits for the operation above it, or {@code null}.
     */
    @Nullable private BinaryExprView linkView;
    /**
     * The draft of {@link #linkView}, or {@code null}.
     */
    @Nullable private Draft linkDraft;
    /**
     * Whether the link in {@link #linkView} goes over several lines.
     */
    private boolean linkLines;
    /**
     * The link of a chain that is typed next with the span in {@link #linkSpan}, or {@code null}.
     */
    @Nullable private BinaryExprView spannedLink;
    /**
     * The span of {@link #spannedLink}, or {@code null}.
     */
    @Nullable private Span linkSpan;
    /**
     * Whether a body was checked already.
     */
    private boolean used;
    /**
     * Block or line of the function being checked, or {@code null} outside one.
     */
    @Nullable private SyntaxNode functionBody;

    /**
     * Stores the environment.
     *
     * @param environment environment of the file
     */
    private TypeChecker(@NotNull final CheckEnvironment environment) {
        this.environment = environment;
        this.references = new References(environment);
        this.budget = environment.budget();
        this.reports = new CheckReports(environment.diagnostics(), environment.isMasked(),
                environment.keepsStarts());
        final Conversions conversions = new Conversions(environment.types(), environment.minor());
        this.inference = new Inference(this.reports, conversions,
                name -> PreludeNames.isHidden(environment.scopes(), environment.file(), name));
        this.literals = new LiteralTyping(this.reports, this.inference, this.budget, environment::quantitiesInScope,
                environment::quantityRanks, environment::spelling, environment::poisonedDeclares,
                this.references::unit);
        this.builtins = new BuiltinTyping(this, environment.types(), conversions, this.reports, this.inference,
                this.scopes, this.deferred, environment.minor());
        this.units = new UnitOperators(this.reports, this.inference);
        this.data = new DataTyping(this, environment, this.reports, this.inference, this.literals, this.deferred);
        this.flow = new FlowTyping(this, environment, this.reports, this.inference, this.scopes, this.deferred);
        final PostfixUnits postfix = new PostfixUnits(environment, this.reports, this.inference, this.literals,
                this.references);
        this.postfixUnits = postfix;
        this.paths = new PathTyping(this, environment, this.reports, this.inference, this.literals, this.scopes,
                this.data, this.flow, postfix);
        this.patterns = new PatternTyping(this, environment.types(), this.reports, this.inference, this.literals,
                this.paths, this.data, this.scopes, this.deferred);
        this.matches = new MatchTyping(this, this.inference, this.scopes, this.patterns,
                environment);
        this.effects = new EffectChecker(this.reports, this.flow);
        this.configuration = new ConfigurationTyping(this, environment, this.reports, this.inference, this.flow,
                this.effects);
        this.members = new MemberTyping(this, environment.types(), this.reports, this.inference, this.paths,
                this.scopes, this.configuration, postfix);
        this.caret = environment.caret();
        if (this.caret != null) {
            this.caret.attach(this.inference, this.scopes, this.effects);
        }
    }

    /**
     * Returns the collector of what is known at a caret.
     *
     * @return the collector, or {@code null} for an ordinary check
     * @since 0.2.0
     */
    @Nullable
    CaretRecorder caret() {
        return this.caret;
    }

    /**
     * Returns the collector of what this body takes from files.
     *
     * @return the collector, which the parts of the checker record into
     */
    @NotNull
    References references() {
        return this.references;
    }

    /**
     * Creates a checker for one body.
     *
     * @param environment the environment of the file the body belongs to
     * @return a new checker
     * @throws NullPointerException if {@code environment} is {@code null}
     */
    @NotNull
    public static TypeChecker create(@NotNull final CheckEnvironment environment) {
        return new TypeChecker(Objects.requireNonNull(environment, "environment"));
    }

    /**
     * Checks an item function against its signature.
     *
     * <p>The signature comes from the load's type table. When the table rejected the declaration, for example as the
     * second one of its name, every parameter and the result are typed with the error type, nothing is reported for the
     * signature again, and the returned function carries an error signature. Parameters are the locals {@code 0} to
     * {@code n - 1} in declaration order. The body is the block or the expression of a line body, checked against the
     * result type; {@code return} is allowed.
     *
     * @param function the function's symbol
     * @param declaration the function's syntax
     * @return the checked function, with poison where a diagnostic was reported
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code function} is not an {@code fn} item or belongs to another file
     * @throws IllegalStateException if this checker has checked a body already
     * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the budget is exhausted
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public HirFunction checkFunction(@NotNull final XiniSymbol.Item function, @NotNull final FnDeclView declaration) {
        return this.function(function, declaration, false);
    }

    /**
     * Checks an item function that the caller knows to be the accepted one of its name.
     *
     * <p>The result equals that of {@link #checkFunction(XiniSymbol.Item, FnDeclView)}, which compares the position of
     * the declaration with the accepted one. The declaration may therefore stand in an edited copy of the file.
     *
     * @param function the function's symbol
     * @param declaration the function's syntax
     * @return the checked function, with poison where a diagnostic was reported
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code function} is not an {@code fn} item or belongs to another file
     * @throws IllegalStateException if this checker has checked a body already
     * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the budget is exhausted
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    HirFunction checkFirstFunction(@NotNull final XiniSymbol.Item function,
                                          @NotNull final FnDeclView declaration) {
        return this.function(function, declaration, true);
    }

    /**
     * Checks an item function against its signature.
     *
     * @param function the function's symbol
     * @param declaration the function's syntax
     * @param first whether the caller knows that the signature belongs to the declaration
     * @return the checked function
     * @throws NullPointerException if a symbol or a declaration is missing
     * @throws IllegalArgumentException if {@code function} is not an {@code fn} item or belongs to another file
     */
    @NotNull
    private HirFunction function(@NotNull final XiniSymbol.Item function, @NotNull final FnDeclView declaration,
                                 final boolean first) {
        Objects.requireNonNull(function, "function");
        Objects.requireNonNull(declaration, "declaration");
        if (function.kind() != ItemKind.FN) {
            throw new IllegalArgumentException("not a function item: " + function.kind());
        }
        if (!function.file().equals(this.environment.file())) {
            throw new IllegalArgumentException("the function belongs to another file");
        }
        this.begin();
        final SyntaxToken token = declaration.nameToken();
        final Span accepted = first ? null : this.environment.scopes().spanOf(function);
        // two functions of one name have equal symbols, and the signature belongs to the accepted one
        final FunctionSignature declared = token != null && accepted != null && !accepted.equals(token.span()) ? null
                : this.environment.types().signature(function);
        final Callable checked = this.callable(declaration, declared, function.name().text(), false);
        return new HirFunction(function, checked.signature(), checked.parameters(), checked.body(), this.localIds(),
                declaration.syntax().span());
    }

    /**
     * Checks a method or an associated function against its signature.
     *
     * <p>The signature comes from the load's type table, which accepts the first method of a name. For a later one
     * everything is typed with the error type as {@link #checkFunction(XiniSymbol.Item, FnDeclView)} does. A method is
     * a later one when its script block declares the name for the type before it, or when its receiver or the names of
     * its parameters differ from the accepted one. The receiver of a method is the local {@code 0} with
     * the name {@code self}; it is immutable, and nothing is reported when the body does not use it.
     *
     * @param owner the struct or enum the method is declared for
     * @param declaration the method's syntax
     * @return the checked method, with poison where a diagnostic was reported
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code owner} is neither a struct nor an enum, or belongs to another module
     * @throws IllegalStateException if this checker has checked a body already
     * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the budget is exhausted
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public HirMethod checkMethod(@NotNull final XiniSymbol.Item owner, @NotNull final FnDeclView declaration) {
        return this.method(owner, declaration, false);
    }

    /**
     * Checks a method or an associated function that the caller knows to be the first one of its name.
     *
     * <p>The result equals that of {@link #checkMethod(XiniSymbol.Item, FnDeclView)}, which reads the script block of
     * the declaration to find that out. Reading it for each method of a type takes time that grows with the square of
     * their number; the queries of a load hold an index instead.
     *
     * @param owner the struct or enum the method is declared for
     * @param declaration the method's syntax, the first one of its name in the active blocks of the file
     * @return the checked method, with poison where a diagnostic was reported
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code owner} is neither a struct nor an enum, or belongs to another module
     * @throws IllegalStateException if this checker has checked a body already
     * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the budget is exhausted
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    public HirMethod checkFirstMethod(@NotNull final XiniSymbol.Item owner, @NotNull final FnDeclView declaration) {
        return this.method(owner, declaration, true);
    }

    /**
     * Checks a method or an associated function against its signature.
     *
     * @param owner the struct or enum the method is declared for
     * @param declaration the method's syntax
     * @param first whether the declaration is known to be the first one of its name
     * @return the checked method
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code owner} is neither a struct nor an enum, or belongs to another module
     */
    @NotNull
    private HirMethod method(@NotNull final XiniSymbol.Item owner, @NotNull final FnDeclView declaration,
                             final boolean first) {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(declaration, "declaration");
        if (owner.kind() != ItemKind.STRUCT && owner.kind() != ItemKind.ENUM) {
            throw new IllegalArgumentException("not a struct or an enum: " + owner.kind());
        }
        if (!NameAccess.moduleFiles(this.environment.scopes(), this.environment.file()).contains(owner.file())) {
            throw new IllegalArgumentException("the type belongs to another module");
        }
        this.begin();
        this.effects.begin(EffectChecker.Place.METHOD);
        final SyntaxToken token = declaration.nameToken();
        // a declaration without a name was reported by the parser and goes by the name of its type
        final String name = token == null || token.text().isEmpty() ? owner.name().text()
                : ScriptIdentifiers.normalize(token.text());
        final boolean receiver = declaration.parameters() != null && declaration.parameters().selfToken() != null;
        final TypeTable.MethodType declared = token == null ? null : this.environment.types().method(owner, name);
        final Callable checked = this.callable(declaration,
                declared == null || (!first && !this.isAccepted(declaration, declared, receiver)) ? null
                        : declared.signature(),
                name, receiver);
        return new HirMethod(new MethodRef(owner, name), checked.signature(), checked.parameters(), checked.body(),
                this.localIds(), declaration.syntax().span());
    }

    /**
     * Reports whether the accepted method of a name can be the one that a declaration stands for.
     *
     * <p>The table keeps the accepted signature only, not its place. A script block is active as a whole, so an earlier
     * declaration of the same block was accepted instead of this one. A block before it may be inactive; a declaration
     * there is told apart by the receiver and the names of the parameters.
     *
     * @param declaration the method's syntax
     * @param accepted the accepted method of the same name
     * @param receiver whether the declaration starts with {@code self}
     * @return {@code false} when another declaration was accepted
     */
    private boolean isAccepted(@NotNull final FnDeclView declaration, @NotNull final TypeTable.MethodType accepted,
                               final boolean receiver) {
        final Set<String> names = new LinkedHashSet<>();
        if (receiver) {
            names.add(PathTyping.RECEIVER);
        }
        if (declaration.parameters() != null) {
            for (final ParamView parameter : declaration.parameters().parameters()) {
                if (parameter.nameToken() != null) {
                    names.add(ScriptIdentifiers.normalize(parameter.nameToken().text()));
                }
            }
        }
        if (accepted.hasSelf() != receiver || !List.copyOf(names).equals(accepted.signature().parameters().stream()
                .map(FunctionSignature.Parameter::name).toList())) {
            return false;
        }
        final SyntaxNode own = declaration.syntax().parent();
        final ImplDeclView implementation = own == null ? null : ImplDeclView.TYPE.cast(own);
        final SyntaxNode block = own == null ? null : own.parent();
        if (implementation == null || implementation.typeNameToken() == null || block == null) {
            return true;
        }
        final String target = ScriptIdentifiers.normalize(implementation.typeNameToken().text());
        for (final SyntaxNode node : block.children()) {
            final ImplDeclView candidate = ImplDeclView.TYPE.cast(node);
            if (candidate == null || candidate.typeNameToken() == null
                    || !ScriptIdentifiers.normalize(candidate.typeNameToken().text()).equals(target)) {
                continue;
            }
            for (final FnDeclView method : candidate.methods()) {
                this.budget.step();
                if (method.nameToken() != null
                        && ScriptIdentifiers.normalize(method.nameToken().text()).equals(accepted.name())) {
                    // the first one of the name decides
                    return method.syntax().span().equals(declaration.syntax().span());
                }
            }
        }
        return true;
    }

    /**
     * The checked parts that functions and methods have in common.
     *
     * @param signature the signature, the error signature for a rejected declaration
     * @param parameters the parameters in declaration order, the receiver first
     * @param body the typed body
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Callable(@NotNull FunctionSignature signature, @NotNull List<LocalId> parameters,
                            @NotNull HirExpr body) {
    }

    /**
     * Checks the body of a function or method.
     *
     * @param declaration the syntax
     * @param declared the accepted signature, or {@code null} for a rejected declaration
     * @param name the name for the error signature
     * @param receiver whether the declaration starts with {@code self}
     * @return the checked parts
     */
    @NotNull
    private Callable callable(@NotNull final FnDeclView declaration, @Nullable final FunctionSignature declared,
                              @NotNull final String name, final boolean receiver) {
        final Span span = declaration.syntax().span();
        final Map<String, Span> parameterSpans = new LinkedHashMap<>();
        if (receiver && declaration.parameters() != null && declaration.parameters().selfToken() != null) {
            parameterSpans.put(PathTyping.RECEIVER, declaration.parameters().selfToken().span());
        }
        if (declaration.parameters() != null) {
            for (final ParamView parameter : declaration.parameters().parameters()) {
                final SyntaxToken token = parameter.nameToken();
                if (token != null) {
                    parameterSpans.putIfAbsent(ScriptIdentifiers.normalize(token.text()), token.span());
                }
            }
        }
        final FunctionSignature signature;
        if (declared != null) {
            signature = declared;
        } else {
            final List<FunctionSignature.Parameter> poisoned = new ArrayList<>();
            for (final String parameter : parameterSpans.keySet()) {
                poisoned.add(new FunctionSignature.Parameter(parameter, CheckType.ERROR));
            }
            signature = FunctionSignature.of(name, poisoned, CheckType.ERROR);
        }
        this.scopes.open();
        final List<LocalId> parameterIds = new ArrayList<>();
        for (final FunctionSignature.Parameter parameter : signature.parameters()) {
            final LocalScopes.Binding binding = this.scopes.declare(parameter.name(), parameter.type(), false,
                    parameterSpans.getOrDefault(parameter.name(), span), true);
            parameterIds.add(binding.id());
        }
        this.inference.resultBehind(resultPlace(declaration));
        return new Callable(signature, parameterIds, this.function(declaration.block(), declaration.expression(),
                signature.result(), declaration.returnType() != null, span));
    }

    /**
     * Checks the block or the line of a function against its result type and closes the block of its parameters.
     *
     * @param block the block, or {@code null}
     * @param line the expression of a line body, or {@code null}
     * @param result the result type
     * @param written whether the declaration names the result type
     * @param span the span of the declaration
     * @return the typed body; an error node when the parser found neither form
     */
    @NotNull
    private HirExpr function(@Nullable final BlockExprView block, @Nullable final ExprView line,
                             @NotNull final CheckType result, final boolean written, @NotNull final Span span) {
        this.flow.begin(FlowTyping.Owner.FUNCTION, result);
        // the value of a body that was not read, or that leaves early without one, does not give the result type
        final SyntaxNode read = block != null ? block.syntax() : line != null ? line.syntax() : null;
        this.functionBody = read;
        final Inference.Style style = written || read != null && unfinished(read) ? Inference.Style.MISMATCH
                : Inference.Style.RESULT;
        final Draft body;
        if (block != null) {
            body = this.check(block, result, style);
        } else if (line != null) {
            body = this.check(line, result, style);
        } else {
            body = Draft.error(span);
        }
        this.scopes.close();
        this.flow.finish(result, false);
        final BodyFinisher finisher = this.finisher();
        finisher.finish();
        return finisher.expression(body);
    }

    /**
     * Reports whether a function body has a part that the parser could not read, or a {@code return} without a value.
     *
     * @param body the block or the expression of the body
     * @return {@code true} if the type of the body says nothing about the result of the function
     */
    private static boolean unfinished(@NotNull final SyntaxNode body) {
        for (final SyntaxNode node : body.descendants()) {
            final XiniKind kind = XiniKind.of(node.kind());
            if (kind == XiniKind.ERROR || kind == XiniKind.RETURN_EXPR && new ReturnExprView(node).value() == null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks a function in a section, which may be a {@code mut fn}, against its type.
     *
     * <p>The parameters are the first locals, in declaration order. A name that is used twice is reported, and the
     * second parameter keeps its place without a name. A line body becomes the tail of an empty block. {@code return}
     * is allowed.
     *
     * @param function the syntax behind the name of the function
     * @param type the function type, with one argument per parameter and the result last
     * @param writing whether the function is a {@code mut fn}, which may assign keys and call others of its kind
     * @return the checked block and its locals, the parameters first
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code type} is no function type with the number of parameters written
     * @throws IllegalStateException if this checker has checked a body already
     * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the budget is exhausted
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public CheckedBody checkKeyFunction(@NotNull final FunctionBodyView function, @NotNull final CheckType type,
                                        final boolean writing) {
        Objects.requireNonNull(function, "function");
        Objects.requireNonNull(type, "type");
        final List<ParamView> parameters = function.parameters() == null ? List.of()
                : function.parameters().parameters();
        if (type.form() != CheckType.Form.FUNCTION || type.arguments().size() != parameters.size() + 1) {
            throw new IllegalArgumentException("not the type of the function");
        }
        this.begin();
        this.effects.begin(writing ? EffectChecker.Place.MUT_FUNCTION : EffectChecker.Place.FUNCTION);
        this.scopes.open();
        final Map<String, Span> names = new HashMap<>();
        for (int index = 0; index < parameters.size(); index++) {
            this.budget.step();
            final SyntaxToken token = parameters.get(index).nameToken();
            final CheckType declared = type.arguments().get(index);
            if (token == null) {
                this.scopes.declareHidden(declared, parameters.get(index).syntax().span(), true);
                continue;
            }
            final String name = ScriptIdentifiers.normalize(token.text());
            final Span first = names.putIfAbsent(name, token.span());
            if (first == null) {
                this.scopes.declare(name, declared, false, token.span(), true);
            } else {
                this.reports.duplicate(token.span(), name, first);
                this.scopes.declareHidden(declared, token.span(), true);
            }
        }
        final HirExpr body = this.function(function.block(), function.expression(), type.arguments().getLast(),
                function.returnType() != null, function.syntax().span());
        return new CheckedBody(body instanceof final HirExpr.Block block ? block
                : new HirExpr.Block(List.of(), body, body.type(), body.span()), this.localIds(),
                this.references.list());
    }

    /**
     * Checks a body that is not a function: the statements and the tail of a computed value, a check or a constant.
     *
     * <p>A missing tail gives an error tail without a diagnostic, because the parser reported it. A {@code return}
     * inside is poison without a diagnostic for the same reason. The kind decides what a {@code ?} at the top level of
     * the body does, see {@link BodyKind}. The type of the body comes from {@code expected}. Without an expectation a
     * check has to give a {@code boolean} or a {@code Result<(), string>}, and {@code XINI2318} is reported otherwise.
     *
     * @param kind what the body computes
     * @param statements the statements in source order
     * @param tail the value expression, or {@code null}
     * @param span the span of the whole body
     * @param expected the expectation for the body's value
     * @return the checked block and its locals
     * @throws NullPointerException if an argument other than {@code tail} is {@code null}
     * @throws IllegalStateException if this checker has checked a body already
     * @throws de.splatgames.aether.nodes.control.BudgetExceededException if the budget is exhausted
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public CheckedBody checkBody(@NotNull final BodyKind kind, @NotNull final List<StmtView> statements,
                                 @Nullable final ExprView tail, @NotNull final Span span,
                                 @NotNull final Expectation<CheckType> expected) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(statements, "statements");
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(expected, "expected");
        final List<StmtView> copied = List.copyOf(statements);
        this.begin();
        this.scopes.open();
        this.effects.begin(switch (kind) {
            case VALUE -> EffectChecker.Place.VALUE;
            case CHECK -> EffectChecker.Place.CHECK;
            case CONSTANT -> EffectChecker.Place.CONSTANT;
        });
        if (kind == BodyKind.CONSTANT) {
            final SyntaxNode declaration = tail == null ? null : tail.syntax().parent();
            final SyntaxToken name = declaration == null || !declaration.kind().equals(XiniKind.CONST_DECL.kind())
                    ? null : new ConstDeclView(declaration).nameToken();
            this.paths.help().beginConstant(name == null ? null : ScriptIdentifiers.normalize(name.text()),
                    name == null ? null : declaration);
        }
        this.flow.begin(kind == BodyKind.CHECK ? FlowTyping.Owner.CHECK : FlowTyping.Owner.VALUE, CheckType.ERROR);
        this.budget.step();
        final Draft body;
        if (this.enter(span)) {
            try {
                body = this.block(copied, tail, span, expected, true);
            } finally {
                this.leave();
            }
        } else {
            body = Draft.error(span);
        }
        final boolean endless = this.inference.resolve(body.type).form() == CheckType.Form.NEVER;
        if (expected instanceof final Expectation.Check<CheckType> check) {
            this.inference.coerce(body, check.expected(), Inference.Style.MISMATCH);
            this.flow.finish(check.expected(), endless);
        } else {
            if (kind == BodyKind.CHECK) {
                this.verdict(body, tail == null ? span : tail.syntax().span());
            }
            this.flow.finish(body.type, endless);
        }
        if (kind == BodyKind.CONSTANT) {
            this.effects.constant(body, this.budget);
        }
        this.scopes.close();
        final BodyFinisher finisher = this.finisher();
        finisher.finish();
        return new CheckedBody(finisher.asBlock(body), this.localIds(), this.references.list());
    }

    /**
     * Requires that the body of a check gives a verdict.
     *
     * <p>A result has to be {@code Result<(), string>}, and everything else has to be a {@code boolean}.
     *
     * @param body the body, which becomes poison after a report
     * @param span the span of the value that the body gives
     */
    private void verdict(@NotNull final Draft body, @NotNull final Span span) {
        final Draft value = Draft.of(Draft.Kind.EXPR, span, body.type);
        final boolean result = this.inference.resolve(body.type).form() == CheckType.Form.RESULT;
        this.inference.coerce(value, result ? CheckType.resultOf(CheckType.UNIT, CheckType.STRING)
                : CheckType.BOOLEAN, Inference.Style.CHECK);
        body.type = value.type;
    }

    /**
     * Marks the checker as used.
     *
     * @throws IllegalStateException if a body was checked already
     */
    private void begin() {
        if (this.used) {
            throw new IllegalStateException("a type checker checks one body");
        }
        this.used = true;
    }

    /**
     * Creates the finishing pass over the state of this checker.
     *
     * @return the finisher
     */
    @NotNull
    private BodyFinisher finisher() {
        return new BodyFinisher(this.inference, this.reports, this.scopes, this.deferred, this.discarded,
                this.environment.types(), MatchChecker.create(this.environment.types(), this.reports, this.budget,
                this.matches::missingArms, isLibrary(this.environment.file()),
                at -> this.environment.isAllowed(PreludeNames.MISSING_CATCH_ALL, at)),
                this.budget, at -> this.environment.minor() >= PreludeNames.RANKED_SINCE
                && !this.environment.isAllowed(PreludeNames.SHADOWED_CHECK, at),
                name -> this.environment.scopes().resolve(this.environment.file(), name, XiniNamespace.VALUE)
                        .resolution() instanceof Resolution.Found<XiniSymbol>);
    }

    /**
     * Reports whether a file belongs to the standard library, which knows every variant of its own enums.
     *
     * @param file identity of the checked file
     * @return {@code true} for an identity under the scheme {@code xini:}
     */
    static boolean isLibrary(@NotNull final ResourceId file) {
        return file.canonical().startsWith(LibraryModules.SCHEME + ':');
    }

    /**
     * Lists the identities of all locals in index order.
     *
     * @return the identities
     */
    @NotNull
    private List<LocalId> localIds() {
        final List<LocalId> ids = new ArrayList<>();
        for (final LocalScopes.Binding binding : this.scopes.bindings()) {
            ids.add(binding.id());
        }
        return ids;
    }

    /**
     * Enters one level of the tree.
     *
     * @param span span of the node about to be entered
     * @return {@code false} when the depth limit is reached; {@code XINI2118} was reported once
     */
    boolean enter(@NotNull final Span span) {
        if (this.depth >= MAX_DEPTH) {
            if (!this.depthReported) {
                this.depthReported = true;
                this.reports.tooDeep(span, MAX_DEPTH);
            }
            return false;
        }
        this.depth++;
        return true;
    }

    /**
     * Finds where a function can name its result type.
     *
     * @param declaration the function
     * @return the span of its parameter list, or {@code null} if it has none or if an arrow follows already
     */
    @Nullable
    private static Span resultPlace(@NotNull final FnDeclView declaration) {
        final ParamListView parameters = declaration.parameters();
        final SyntaxToken last = parameters == null ? null : parameters.syntax().lastToken();
        final SyntaxToken next = last == null ? null : last.nextToken();
        return next == null || next.kind().equals(XiniKind.ARROW.kind()) ? null : parameters.syntax().span();
    }

    /**
     * Reports whether a short name still means what the library declares.
     *
     * @param name a name of the prelude
     * @return {@code false} if a visible local or an item of the file has the name
     */
    boolean meansLibrary(@NotNull final String name) {
        return this.scopes.bindings().stream().noneMatch(binding -> name.equals(binding.id().name()))
                && !(this.environment.scopes().resolve(this.environment.file(), name, XiniNamespace.VALUE)
                instanceof ScriptScopes.Lookup(Resolution.Found<XiniSymbol> _, final XiniEdge edge)
                && edge != XiniEdge.PRELUDE);
    }

    /**
     * Charges the budget for one unit of work that is no expression of its own.
     */
    void step() {
        this.budget.step();
    }

    /**
     * Returns the budget of the body.
     *
     * @return the budget
     * @since 0.2.0
     */
    @NotNull
    Budget budget() {
        return this.budget;
    }

    /**
     * Returns the typing of built-in functions, methods and constants.
     *
     * @return the helper of this checker
     */
    @NotNull
    BuiltinTyping builtins() {
        return this.builtins;
    }

    /**
     * Returns the typing of names, paths and calls.
     *
     * @return the typing of names
     */
    @NotNull
    PathTyping paths() {
        return this.paths;
    }

    /**
     * Returns the typing of patterns.
     *
     * @return the typing of patterns
     */
    @NotNull
    PatternTyping patterns() {
        return this.patterns;
    }

    /**
     * Returns the typing of closures, loops and jumps.
     *
     * @return the typing of closures, loops and jumps
     */
    @NotNull
    FlowTyping flow() {
        return this.flow;
    }

    /**
     * Leaves the level that {@link #enter(Span)} entered.
     */
    void leave() {
        this.depth--;
    }

    /**
     * Checks an expression against a type and coerces the result.
     *
     * @param view the expression
     * @param expected the expected type
     * @param style which diagnostic a mismatch reports
     * @return the draft node
     */
    @NotNull
    Draft check(@NotNull final ExprView view, @NotNull final CheckType expected,
                @NotNull final Inference.Style style) {
        final Draft draft = this.expression(view, Expectation.check(expected));
        this.inference.coerce(draft, expected, style);
        return draft;
    }

    /**
     * Checks an expression without an expectation.
     *
     * @param view the expression
     * @return the draft node
     */
    @NotNull
    Draft infer(@NotNull final ExprView view) {
        return this.expression(view, Expectation.infer());
    }

    /**
     * Checks a condition.
     *
     * @param view the condition
     * @return the draft node, coerced to {@code boolean} with {@code XINI2313} on failure; no expectation flows in,
     *         because no literal adapts to {@code boolean}
     */
    @NotNull
    Draft condition(@NotNull final ExprView view) {
        final Draft draft = this.infer(view);
        if (this.caret != null) {
            this.caret.expected(view.syntax().span(), Expectation.check(CheckType.BOOLEAN));
        }
        // the syntax error offers `==`; what stands in front of the `=` is no condition of its own
        if (stoppedAtEquals(view)) {
            return Draft.error(view.syntax().span());
        }
        this.inference.coerce(draft, CheckType.BOOLEAN, Inference.Style.BOOLEAN);
        return draft;
    }

    /**
     * Reports whether a condition is only the part in front of an {@code =}.
     *
     * @param view the condition
     * @return {@code true} if the next token behind the expression, inside its parentheses, is {@code =}
     */
    private static boolean stoppedAtEquals(@NotNull final ExprView view) {
        ExprView inner = view;
        while (inner instanceof final ParenExprView group && group.inner() != null) {
            inner = group.inner();
        }
        SyntaxToken next = inner.syntax().lastToken();
        do {
            next = next == null ? null : next.nextToken();
        } while (next != null && next.kind().isTrivia());
        return next != null && XiniKind.of(next.kind()) == XiniKind.EQUALS;
    }

    /**
     * Checks a condition that may be a pattern, whose names the innermost block receives.
     *
     * @param pattern the condition with a pattern, or {@code null}
     * @param plain the condition without one, or {@code null}
     * @param block the block behind the condition, or {@code null} when the condition stopped before one; then the
     *              syntax error is the only report, because the type of half a condition says nothing
     * @param span the span to use for poison when the syntax has neither
     * @return the draft node
     */
    @NotNull
    Draft condition(@Nullable final LetConditionView pattern, @Nullable final ExprView plain,
                    @Nullable final BlockExprView block, @NotNull final Span span) {
        if (pattern != null) {
            return this.matches.condition(pattern);
        }
        if (plain != null && block == null) {
            this.halfCondition(plain);
            return Draft.error(span);
        }
        return plain == null ? Draft.error(span) : this.condition(plain);
    }

    /**
     * Reads the names of a condition whose rest is missing.
     *
     * <p>The operands before the last {@code &&} or {@code ||} are complete and stay conditions; what follows it may
     * have any type.
     *
     * @param view the part of the condition that was read
     */
    private void halfCondition(@NotNull final ExprView view) {
        ExprView rest = view;
        while (rest instanceof final BinaryExprView binary && isShortCircuit(binary)) {
            final ExprView left = binary.left();
            final ExprView right = binary.right();
            if (left == null || right == null) {
                break;
            }
            final Draft _ = this.condition(left);
            rest = right;
        }
        final Draft _ = this.infer(rest);
    }

    /**
     * Reports whether an operator combines two conditions.
     *
     * @param view the operation
     * @return {@code true} for {@code &&} and {@code ||}
     */
    private static boolean isShortCircuit(@NotNull final BinaryExprView view) {
        final SyntaxToken token = view.operator();
        final XiniKind kind = token == null ? null : XiniKind.of(token.kind());
        final BinaryOperator operator = kind == null ? null : binaryOperator(kind);
        return operator != null && operator.isShortCircuit();
    }

    /**
     * Types one expression: charges the budget, counts the level and dispatches on the syntax.
     *
     * @param view the expression
     * @param expected the expectation that flows in
     * @return the draft node; poison for a syntax error, an unsupported form or a body that is too deep
     */
    @NotNull
    Draft expression(@NotNull final ExprView view, @NotNull final Expectation<CheckType> expected) {
        if (view.equals(this.linkView)) {
            final Draft link = Objects.requireNonNull(this.linkDraft, "linkDraft");
            this.linkView = null;
            this.linkDraft = null;
            return link;
        }
        // a link of a chain is as deep as the chain is long, and finding its first token walks all the way down
        final Span span = view.equals(this.spannedLink)
                ? Objects.requireNonNull(this.linkSpan, "linkSpan") : view.syntax().span();
        this.spannedLink = null;
        this.budget.step();
        // an expression that did not parse was reported; that its type is unclear is no further mistake
        if (view.syntax().child(XiniKind.ERROR.kind()) != null) {
            this.reports.damaged(span, view instanceof BlockExprView);
        }
        if (this.expressionSpansLines(view)) {
            this.reports.narrow(span, mark(view.syntax()));
        }
        if (!this.enter(span)) {
            return Draft.error(span);
        }
        if (this.caret != null) {
            this.caret.visit(span);
            this.caret.expected(span, expected);
        }
        try {
            if (view instanceof final BinaryExprView binary) {
                this.links(binary, expected);
            }
            final Draft read = this.configuration.read(view, span);
            final Draft draft = read != null ? read : this.dispatch(view, span, expected);
            draft.postfix = postfix(view);
            draft.written = span;
            return draft;
        } finally {
            this.leave();
        }
    }

    /**
     * Types the links of a flat chain of operators below the outermost one, innermost first, so that a chain such as
     * {@code a + b + c} is as deep as one operation however long it is written.
     *
     * <p>The parser reads such a chain by a loop into a tree that leans to the left, so neither the nesting limit nor
     * the stack may be charged per link. Every link but the outermost one is typed here and handed to the next one,
     * which takes it as its left operand. Each link gets the expectation that its parent would give it.
     *
     * @param outermost the outermost operation of the chain
     * @param expected the expectation of the whole chain
     */
    private void links(@NotNull final BinaryExprView outermost, @NotNull final Expectation<CheckType> expected) {
        if (!(outermost.left() instanceof final BinaryExprView first) || first.equals(this.linkView)) {
            return;
        }
        final List<BinaryExprView> links = new ArrayList<>();
        final List<Expectation<CheckType>> wanted = new ArrayList<>();
        BinaryExprView parent = outermost;
        Expectation<CheckType> of = expected;
        while (parent.left() instanceof final BinaryExprView link) {
            of = linkExpectation(parent, link, of);
            links.add(link);
            wanted.add(of);
            parent = link;
        }
        boolean lines = false;
        final Span innermost = links.getLast().syntax().span();
        for (int index = links.size() - 1; index >= 0; index--) {
            final BinaryExprView link = links.get(index);
            final SyntaxToken last = Objects.requireNonNull(link.syntax().lastToken(), "lastToken");
            this.spannedLink = link;
            this.linkSpan = Span.of(innermost.unit(), TextRange.of(innermost.range().start(), last.range().end()));
            lines = index == links.size() - 1 ? spansLines(link.syntax()) : lines || spansLinesBesideLeft(link);
            final Draft draft = this.expression(link, wanted.get(index));
            this.linkView = link;
            this.linkDraft = draft;
            this.linkLines = lines;
        }
    }

    /**
     * Reports whether an expression goes over several lines. An operation whose left operand is the link just inferred
     * only reads what is written beside that operand, so that a chain is read once and not once per link.
     *
     * @param view the expression
     * @return {@code true} if a line ends inside it
     */
    private boolean expressionSpansLines(@NotNull final ExprView view) {
        if (this.linkView != null && view instanceof final BinaryExprView binary
                && this.linkView.equals(binary.left())) {
            return this.linkLines || spansLinesBesideLeft(binary);
        }
        return spansLines(view.syntax());
    }

    /**
     * Reports whether a line ends inside an operation outside its left operand.
     *
     * @param view the operation
     * @return {@code true} if a line ends in its operator, its right operand or between them
     */
    private static boolean spansLinesBesideLeft(@NotNull final BinaryExprView view) {
        final SyntaxNode syntax = view.syntax();
        for (int index = 1; index < syntax.elementCount(); index++) {
            final SyntaxElement element = syntax.element(index);
            if (element instanceof final SyntaxNode node && spansLines(node.text())
                    || element instanceof final SyntaxToken token && spansLines(token.text())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the expectation that an operation gives its left operand when that is an operation too.
     *
     * @param parent the operation
     * @param left its left operand
     * @param expected the expectation of the operation
     * @return the expectation of the left operand, as {@link #operand} gives it
     */
    @NotNull
    private static Expectation<CheckType> linkExpectation(@NotNull final BinaryExprView parent,
                                                          @NotNull final BinaryExprView left,
                                                          @NotNull final Expectation<CheckType> expected) {
        final BinaryOperator outer = operatorOf(parent);
        final BinaryOperator inner = operatorOf(left);
        return outer != null && inner != null && takesExpectation(outer) && takesExpectation(inner)
                ? expected : Expectation.infer();
    }

    /**
     * Returns the operator of an operation.
     *
     * @param view the operation
     * @return the operator, or {@code null} for a missing or an unsupported one
     */
    @Nullable
    private static BinaryOperator operatorOf(@NotNull final BinaryExprView view) {
        final SyntaxToken token = view.operator();
        final XiniKind kind = token == null ? null : XiniKind.of(token.kind());
        return kind == null ? null : binaryOperator(kind);
    }

    /**
     * Reports whether a piece of source goes over several lines, without the blank lines and comments around it. A
     * report about such a piece marks one part of it.
     *
     * @param node the piece of source
     * @return {@code true} if a line ends inside it
     * @throws NullPointerException if {@code node} is {@code null}
     * @since 0.2.0
     */
    public static boolean spansLines(@NotNull final SyntaxNode node) {
        return spansLines(node.text());
    }

    /**
     * Reports whether a text holds a line break, which is a line feed or a carriage return.
     *
     * @param text the text
     * @return {@code true} if a line ends inside it
     * @throws NullPointerException if {@code text} is {@code null}
     * @since 0.2.0
     */
    public static boolean spansLines(@NotNull final String text) {
        return text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0;
    }

    /**
     * Returns where a report about a piece of source that goes over several lines points: at the part of an expression
     * or a statement that stands for it, and at the first token of everything else, as far as its first line goes.
     *
     * @param node the piece of source, which has a token
     * @return the mark, which lies on one line
     * @throws NullPointerException if {@code node} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    public static Span mark(@NotNull final SyntaxNode node) {
        final SyntaxToken token;
        if (ExprView.TYPE.accepts(node.kind())) {
            token = anchor(ExprView.TYPE.cast(node));
        } else if (StmtView.TYPE.accepts(node.kind())) {
            token = anchor(StmtView.TYPE.cast(node));
        } else {
            token = Objects.requireNonNull(node.firstToken(), "firstToken");
        }
        return firstLine(token);
    }

    /**
     * Returns the span of a token up to its first line break, which a text in triple quotes has inside it.
     *
     * @param token the token
     * @return its span, or the part of it that lies on its first line
     * @throws NullPointerException if {@code token} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static Span firstLine(@NotNull final SyntaxToken token) {
        final String text = token.text();
        int length = 0;
        while (length < text.length() && text.charAt(length) != '\n' && text.charAt(length) != '\r') {
            length++;
        }
        final Span span = token.span();
        return length == text.length() ? span : new Span(span.unit(), span.start(), span.start() + length);
    }

    /**
     * Returns the token that stands for an expression in a report: the operator of an operation, the name of a
     * member, a call or a struct, the parenthesis of a call of a computed value, and the first token of everything
     * else, which is the keyword of {@code if},
     * {@code match} and of a loop.
     *
     * @param view the expression, which has a token
     * @return the token
     * @since 0.2.0
     */
    @NotNull
    private static SyntaxToken anchor(@NotNull final ExprView view) {
        final SyntaxToken token = switch (view) {
            case final BinaryExprView binary -> binary.operator();
            case final MethodCallExprView call -> call.nameToken();
            case final FieldExprView field -> field.nameToken();
            case final TryExprView attempt -> attempt.syntax().lastToken();
            case final NameExprView name -> name.names().isEmpty() ? null : name.names().getLast();
            case final CallExprView call -> {
                final ExprView callee = call.callee();
                if (callee instanceof NameExprView || callee instanceof FieldExprView) {
                    yield anchor(callee);
                }
                // the call of a computed value: the callee can be another call, which is not the one that is wrong
                final SyntaxNode list = call.syntax().child(XiniKind.ARG_LIST.kind());
                yield list == null ? null : list.firstToken();
            }
            case final StructExprView struct -> {
                final NameExprView name = struct.name();
                yield name == null ? null : anchor(name);
            }
            default -> null;
        };
        return token != null ? token : Objects.requireNonNull(view.syntax().firstToken(), "firstToken");
    }

    /**
     * Returns the token that stands for a statement in a report: the operator of an assignment, what stands for the
     * expression of an expression statement, and the first token of every other statement.
     *
     * @param view the statement, which has a token
     * @return the token
     * @since 0.2.0
     */
    @NotNull
    private static SyntaxToken anchor(@NotNull final StmtView view) {
        if (view instanceof final AssignStmtView assign) {
            final SyntaxToken operator = assign.operator();
            if (operator != null) {
                return operator;
            }
        }
        if (view instanceof final ExprStmtView statement) {
            final ExprView expression = statement.expression();
            if (expression != null) {
                return anchor(expression);
            }
        }
        return Objects.requireNonNull(view.syntax().firstToken(), "firstToken");
    }

    /**
     * Types one expression by its syntax.
     *
     * @param view the expression, which reads no key
     * @param span its span
     * @param expected the expectation that flows in
     * @return the draft node; poison for a syntax error or an unsupported form
     */
    @NotNull
    private Draft dispatch(@NotNull final ExprView view, @NotNull final Span span,
                           @NotNull final Expectation<CheckType> expected) {
        return switch (view) {
            case final LiteralExprView literal -> this.literals.literal(literal, span, expected);
            case final PrefixExprView prefix -> this.prefix(prefix, span, expected);
            case final BinaryExprView binary -> this.binary(binary, span, expected);
            case final NameExprView name -> this.paths.value(name, span, expected);
            case final ParenExprView paren -> paren.inner() == null
                    ? Draft.error(span) : this.expression(paren.inner(), expected);
            case final TupleExprView tuple -> this.data.tuple(tuple, span, expected);
            case final ListExprView list -> this.data.list(list, span, expected);
            case final MapExprView map -> this.data.map(map, span, expected);
            case final StructExprView struct -> this.data.struct(struct, span, expected);
            case final TemplateExprView template -> this.data.template(template, span);
            case final FieldExprView field -> this.members.field(field, span, expected, this.takePartner(span));
            case final IndexExprView index -> this.members.index(index, span);
            case final BlockExprView block -> {
                final Draft node = this.block(block.statements(), block.tail(), span, expected, false);
                // what the parser could not read may have been the value, and it was reported already
                node.closing = unfinished(block.syntax()) ? null : this.environment.keepsStarts()
                        ? block.syntax().span() : BlockValues.closingBrace(block.syntax());
                node.result = BlockValues.givesResult(block.syntax(), this.functionBody);
                node.library = node.result && !node.flag && this.meansLibrary("todo") && this.meansLibrary("None");
                yield node;
            }
            case final IfExprView conditional -> this.conditional(conditional, span, expected);
            case final MatchExprView match -> this.matches.match(match, span, expected);
            case final CallExprView call -> this.paths.call(call, span, expected);
            case final ReturnExprView returned -> this.flow.returned(returned, span);
            case final MethodCallExprView call -> this.members.method(call, span);
            case final AnchorExprView anchor -> this.paths.anchor(anchor, span);
            case final ClosureExprView closure -> this.flow.closure(closure, span, expected);
            case final LoopExprView loop -> this.flow.loop(loop, span, expected);
            case final WhileExprView loop -> this.flow.whileLoop(loop, span);
            case final ForExprView loop -> this.flow.forLoop(loop, span);
            case final BreakExprView jump -> this.flow.broken(jump, span);
            case final ContinueExprView _ -> this.flow.continued(span);
            case final TryExprView attempt -> this.flow.attempt(attempt, span);
            default -> this.unsupported(view, span);
        };
    }

    /**
     * Tells how a method call can be written behind an expression.
     *
     * @param view the expression
     * @return {@link Draft.Postfix#DIRECT} for the forms that end in a name, a literal or a bracket
     */
    @NotNull
    private static Draft.Postfix postfix(@NotNull final ExprView view) {
        return switch (view) {
            case final LiteralExprView _ -> Draft.Postfix.DIRECT;
            case final NameExprView _ -> Draft.Postfix.DIRECT;
            case final ParenExprView _ -> Draft.Postfix.DIRECT;
            case final TupleExprView _ -> Draft.Postfix.DIRECT;
            case final ListExprView _ -> Draft.Postfix.DIRECT;
            case final MapExprView _ -> Draft.Postfix.DIRECT;
            case final StructExprView _ -> Draft.Postfix.DIRECT;
            case final TemplateExprView _ -> Draft.Postfix.DIRECT;
            case final FieldExprView _ -> Draft.Postfix.DIRECT;
            case final IndexExprView _ -> Draft.Postfix.DIRECT;
            case final CallExprView _ -> Draft.Postfix.DIRECT;
            case final MethodCallExprView _ -> Draft.Postfix.DIRECT;
            case final TryExprView _ -> Draft.Postfix.DIRECT;
            default -> Draft.Postfix.PARENTHESES;
        };
    }

    /**
     * Reports a form that a later stage implements and returns poison.
     *
     * @param view the unsupported syntax
     * @param span its span
     * @return a poison node
     */
    @NotNull
    Draft unsupported(@NotNull final AstView view, @NotNull final Span span) {
        this.reports.bug(span, "the type checker does not support " + XiniKind.of(view.syntax().kind()).name()
                + " yet");
        return Draft.error(span);
    }

    // ---------------------------------------------------------------------------------------------- operators

    /**
     * Types a prefix expression, folding a minus and the number, duration or size literal behind it into one literal.
     *
     * @param view the prefix expression
     * @param span its span
     * @param expected the expectation that flows in
     * @return the draft node
     */
    @NotNull
    private Draft prefix(@NotNull final PrefixExprView view, @NotNull final Span span,
                         @NotNull final Expectation<CheckType> expected) {
        final SyntaxToken token = view.operator();
        final ExprView operand = view.operand();
        if (token == null || operand == null) {
            return Draft.error(span);
        }
        final XiniKind kind = XiniKind.of(token.kind());
        if (kind == XiniKind.MINUS && operand instanceof final LiteralExprView literal
                && literal.token() != null && LiteralTyping.takesSign(literal.form())) {
            this.budget.step();
            return this.literals.literal(literal.token(), literal.form(), true, span, expected);
        }
        final UnaryOperator operator = kind == XiniKind.MINUS ? UnaryOperator.NEGATE : UnaryOperator.NOT;
        final Draft value = this.infer(operand);
        final Draft node = Draft.with(Draft.Kind.UNARY, span, CheckType.ERROR, value);
        node.unary = operator;
        final CheckType type = this.inference.resolve(value.type);
        if (type.hasError()) {
            return node;
        }
        if (type.form() == CheckType.Form.NEVER) {
            node.type = type;
            return node;
        }
        if (type.form() == CheckType.Form.VARIABLE) {
            this.deferred.add(new Deferred(Deferred.Kind.UNARY, null, operator, type, span));
            node.type = type;
        } else if (operator == UnaryOperator.NEGATE && OperatorRules.isNeverNegative(type)) {
            this.reports.negatedUnsigned(span, this.inference.show(type));
        } else if (OperatorRules.definedFor(operator, type)) {
            node.type = type;
        } else {
            this.reports.operatorNotDefined(span, operator.symbol(), this.inference.show(type), null);
            this.inference.poison(type);
        }
        return node;
    }

    /**
     * Types a binary expression.
     *
     * <p>A unit literal among the operands gets its type from the other operand when that one has a quantity type
     * declaring every unit of the literal (rule Q2 step 2), so the other operand is typed first; see
     * {@link #operands}.
     *
     * @param view the binary expression
     * @param span its span
     * @param expected the expectation that flows in, which only a unit-literal operand of an arithmetic operator sees
     * @return the draft node
     */
    @NotNull
    private Draft binary(@NotNull final BinaryExprView view, @NotNull final Span span,
                         @NotNull final Expectation<CheckType> expected) {
        final SyntaxToken token = view.operator();
        final ExprView leftView = view.left();
        final ExprView rightView = view.right();
        final XiniKind kind = token == null ? null : XiniKind.of(token.kind());
        final BinaryOperator operator = kind == null ? null : binaryOperator(kind);
        if (operator == null || leftView == null || rightView == null) {
            if (kind == XiniKind.QUESTION_QUESTION) {
                return this.data.coalesce(leftView, rightView, span);
            }
            if (leftView != null) {
                this.infer(leftView);
            }
            if (rightView != null) {
                this.infer(rightView);
            }
            return Draft.error(span);
        }
        if (operator.isShortCircuit()) {
            final Draft node = Draft.of(Draft.Kind.BINARY, span, CheckType.BOOLEAN);
            node.binary = operator;
            node.children.add(this.condition(leftView));
            node.children.add(this.condition(rightView));
            return node;
        }
        final List<Draft> operands = this.operands(operator, leftView, rightView, expected);
        return this.operation(operator, operands.getFirst(), operands.getLast(), span);
    }

    /**
     * Types the two operands of an arithmetic or comparison operator.
     *
     * <p>An operand is special when it is a unit literal or a postfix unit {@code n.u} that reads no key. Without a
     * special operand both are inferred, left before right. With one, the other operand is typed first and lends its
     * type when it is a quantity type declaring the units; otherwise the special operand sees the outer expectation
     * under an arithmetic operator and nothing under a comparison. With two, a unit literal that has a type on its own
     * goes first unless the left operand is one too, and lends its type to the other; else the left one goes first
     * and is the one reported.
     *
     * @param operator the operator, not {@code &&} or {@code ||}
     * @param leftView the left operand
     * @param rightView the right operand
     * @param expected the expectation of the whole operation
     * @return the left and the right draft node
     */
    @NotNull
    private List<Draft> operands(@NotNull final BinaryOperator operator, @NotNull final ExprView leftView,
                                 @NotNull final ExprView rightView, @NotNull final Expectation<CheckType> expected) {
        final boolean leftSpecial = this.isSpecial(leftView);
        final boolean rightSpecial = this.isSpecial(rightView);
        final Expectation<CheckType> outer = takesExpectation(operator) ? expected : Expectation.infer();
        if (!leftSpecial && !rightSpecial) {
            final Draft left = this.operand(leftView, outer);
            return List.of(left, this.operand(rightView, outer));
        }
        if (!leftSpecial) {
            final Draft left = this.operand(leftView, outer);
            return List.of(left, this.besides(rightView, left, outer));
        }
        if (!rightSpecial) {
            final Draft right = this.operand(rightView, outer);
            return List.of(this.besides(leftView, right, outer), right);
        }
        final SyntaxToken leftUnit = this.unitLiteral(leftView);
        final SyntaxToken rightUnit = this.unitLiteral(rightView);
        final boolean leftAlone = leftUnit != null && this.literals.typesAlone(leftUnit, outer);
        final boolean rightAlone = rightUnit != null && this.literals.typesAlone(rightUnit, outer);
        if (leftAlone || !rightAlone) {
            final Draft left = this.expression(leftView, outer);
            return List.of(left, this.besides(rightView, left, outer));
        }
        final Draft right = this.expression(rightView, outer);
        return List.of(this.besides(leftView, right, outer), right);
    }

    /**
     * Reports whether an operand is a unit literal or a postfix unit, which takes the type of the operand beside it.
     *
     * @param view the operand
     * @return whether the operand is typed after the other one
     */
    private boolean isSpecial(@NotNull final ExprView view) {
        return this.unitLiteral(view) != null || this.postfixUnit(view) != null;
    }

    /**
     * Types a special operand after the operand beside it.
     *
     * @param view the unit literal or postfix unit
     * @param other the operand typed first
     * @param outer the expectation the operand sees otherwise
     * @return the draft node
     */
    @NotNull
    private Draft besides(@NotNull final ExprView view, @NotNull final Draft other,
                          @NotNull final Expectation<CheckType> outer) {
        final SyntaxToken literal = this.unitLiteral(view);
        if (literal != null) {
            return this.expression(view, this.partner(other, literal, outer));
        }
        final FieldExprView postfix = this.postfixUnit(view);
        if (postfix == null) {
            return this.expression(view, outer);
        }
        final Span savedSpan = this.partnerSpan;
        final CheckType savedType = this.partnerType;
        this.partnerSpan = postfix.syntax().span();
        this.partnerType = this.inference.resolve(other.type);
        try {
            return this.expression(view, outer);
        } finally {
            this.partnerSpan = savedSpan;
            this.partnerType = savedType;
        }
    }

    /**
     * Takes the type of the operand beside a postfix unit when the access at a span is the one waiting for it.
     *
     * @param span the span of the field access being typed
     * @return the partner type, or {@code null}
     */
    @Nullable
    private CheckType takePartner(@NotNull final Span span) {
        if (this.partnerSpan == null || !this.partnerSpan.equals(span)) {
            return null;
        }
        final CheckType type = this.partnerType;
        this.partnerSpan = null;
        this.partnerType = null;
        return type;
    }

    /**
     * Finds the postfix unit that an operand is: a field access {@code n.u}, bare, negated or in parentheses, whose
     * name is a unit of a quantity type in scope that is no unit of {@code duration} or {@code size} and which reads no
     * configuration key; any other access is an ordinary operand.
     *
     * @param view the operand
     * @return the access, or {@code null} when the operand is none
     */
    @Nullable
    private FieldExprView postfixUnit(@NotNull final ExprView view) {
        ExprView current = view;
        while (current instanceof final ParenExprView paren) {
            this.budget.step();
            current = paren.inner();
        }
        if (current instanceof final PrefixExprView prefix && prefix.operator() != null
                && XiniKind.of(Objects.requireNonNull(prefix.operator(), "operator").kind()) == XiniKind.MINUS) {
            current = prefix.operand();
        }
        if (!(current instanceof final FieldExprView field) || field.form() != FieldExprView.Form.NAME
                || field.receiver() == null) {
            return null;
        }
        final SyntaxToken token = field.nameToken();
        if (token == null || this.configuration.isRead(field.syntax().span())) {
            return null;
        }
        final String name = ScriptIdentifiers.normalize(token.text());
        return UnitLiteralShape.isDurationUnit(name) || UnitLiteralShape.isSizeUnit(name)
                || !this.postfixUnits.declaredInScope(name) ? null : field;
    }

    /**
     * Types an operand that is no unit literal.
     *
     * <p>An operand that is itself an arithmetic operation sees the expectation of the whole, so that every
     * unit literal of a chain such as {@code 3sec + 3sec + 3sec} is typed by the same type; any other operand is
     * inferred.
     *
     * @param view the operand
     * @param nested the expectation that reaches an operand of an arithmetic operation
     * @return the draft node
     */
    @NotNull
    private Draft operand(@NotNull final ExprView view, @NotNull final Expectation<CheckType> nested) {
        ExprView current = view;
        while (current instanceof final ParenExprView paren && paren.inner() != null) {
            this.budget.step();
            current = paren.inner();
        }
        if (current instanceof final BinaryExprView binary && binary.operator() != null) {
            final XiniKind kind = XiniKind.of(Objects.requireNonNull(binary.operator(), "operator").kind());
            final BinaryOperator operator = kind == null ? null : binaryOperator(kind);
            if (operator != null && takesExpectation(operator)) {
                return this.expression(view, nested);
            }
        }
        return this.infer(view);
    }

    /**
     * Reports whether the expectation of an operation reaches its unit-literal operands.
     *
     * @param operator the operator
     * @return {@code true} for the arithmetic operators that a quantity type has
     */
    private static boolean takesExpectation(@NotNull final BinaryOperator operator) {
        return switch (operator) {
            case ADD, SUBTRACT, REMAINDER, ADD_WRAPPING, SUBTRACT_WRAPPING, ADD_SATURATING, SUBTRACT_SATURATING,
                    MULTIPLY, MULTIPLY_WRAPPING, MULTIPLY_SATURATING, DIVIDE -> true;
            default -> false;
        };
    }

    /**
     * Finds the unit literal that an operand is: bare, negated or in parentheses.
     *
     * <p>A negation of a parenthesised literal is an operation on an expression and is no literal. The parentheses are
     * unwrapped by a loop that charges the budget.
     *
     * @param view the operand
     * @return the token of the unit literal, or {@code null} when the operand is none
     */
    @Nullable
    private SyntaxToken unitLiteral(@NotNull final ExprView view) {
        ExprView current = view;
        while (current instanceof final ParenExprView paren) {
            this.budget.step();
            current = paren.inner();
        }
        if (current instanceof final PrefixExprView prefix && prefix.operator() != null
                && XiniKind.of(Objects.requireNonNull(prefix.operator(), "operator").kind()) == XiniKind.MINUS) {
            current = prefix.operand();
        }
        return current instanceof final LiteralExprView literal && literal.form() == LiteralExprView.Form.UNIT
                ? literal.token() : null;
    }

    /**
     * Gives a unit literal the type of the operand beside it, rule Q2 step 2.
     *
     * @param other the operand typed first
     * @param literal the token of the unit literal
     * @param outer the expectation the literal sees otherwise
     * @return the type of {@code other} when it declares every unit of the literal, the error type when it is an
     *         error already, so that nothing is reported twice, else {@code outer}
     */
    @NotNull
    private Expectation<CheckType> partner(@NotNull final Draft other, @NotNull final SyntaxToken literal,
                                           @NotNull final Expectation<CheckType> outer) {
        final CheckType type = this.inference.resolve(other.type);
        if (type.hasError()) {
            return Expectation.check(CheckType.ERROR);
        }
        return this.literals.declaresAll(type, literal) ? Expectation.check(type) : outer;
    }

    /**
     * Maps an operator token to its operator.
     *
     * @param kind the token kind
     * @return the operator, or {@code null} for a token that is no supported binary operator
     */
    @Nullable
    private static BinaryOperator binaryOperator(@NotNull final XiniKind kind) {
        return switch (kind) {
            case PLUS -> BinaryOperator.ADD;
            case MINUS -> BinaryOperator.SUBTRACT;
            case STAR -> BinaryOperator.MULTIPLY;
            case SLASH -> BinaryOperator.DIVIDE;
            case PERCENT -> BinaryOperator.REMAINDER;
            case PLUS_PERCENT -> BinaryOperator.ADD_WRAPPING;
            case MINUS_PERCENT -> BinaryOperator.SUBTRACT_WRAPPING;
            case STAR_PERCENT -> BinaryOperator.MULTIPLY_WRAPPING;
            case PLUS_PIPE -> BinaryOperator.ADD_SATURATING;
            case MINUS_PIPE -> BinaryOperator.SUBTRACT_SATURATING;
            case STAR_PIPE -> BinaryOperator.MULTIPLY_SATURATING;
            case AMP -> BinaryOperator.BIT_AND;
            case PIPE -> BinaryOperator.BIT_OR;
            case CARET -> BinaryOperator.BIT_XOR;
            case SHL -> BinaryOperator.SHIFT_LEFT;
            case SHR -> BinaryOperator.SHIFT_RIGHT;
            case EQ_EQ -> BinaryOperator.EQUAL;
            case BANG_EQ -> BinaryOperator.NOT_EQUAL;
            case LT -> BinaryOperator.LESS;
            case LT_EQ -> BinaryOperator.LESS_EQUAL;
            case GT -> BinaryOperator.GREATER;
            case GT_EQ -> BinaryOperator.GREATER_EQUAL;
            case AMP_AMP -> BinaryOperator.AND;
            case PIPE_PIPE -> BinaryOperator.OR;
            default -> null;
        };
    }

    /**
     * Maps a compound assignment token to the operator it applies.
     *
     * @param kind the token kind
     * @return the operator, or {@code null} for a token that is no compound assignment
     */
    @Nullable
    private static BinaryOperator compoundOperator(@NotNull final XiniKind kind) {
        return switch (kind) {
            case PLUS_EQ -> BinaryOperator.ADD;
            case MINUS_EQ -> BinaryOperator.SUBTRACT;
            case STAR_EQ -> BinaryOperator.MULTIPLY;
            case SLASH_EQ -> BinaryOperator.DIVIDE;
            case PERCENT_EQ -> BinaryOperator.REMAINDER;
            case AMP_EQ -> BinaryOperator.BIT_AND;
            case PIPE_EQ -> BinaryOperator.BIT_OR;
            case CARET_EQ -> BinaryOperator.BIT_XOR;
            case SHL_EQ -> BinaryOperator.SHIFT_LEFT;
            case SHR_EQ -> BinaryOperator.SHIFT_RIGHT;
            default -> null;
        };
    }

    /**
     * Types an arithmetic, bitwise, shift or comparison operation on two checked operands.
     *
     * @param operator the operator, not {@code &&} or {@code ||}
     * @param left the left operand
     * @param right the right operand
     * @param span the span of the whole operation
     * @return the {@link Draft.Kind#BINARY} node; poison typed when a diagnostic was reported
     */
    @NotNull
    Draft operation(@NotNull final BinaryOperator operator, @NotNull final Draft left,
                    @NotNull final Draft right, @NotNull final Span span) {
        final Draft node = Draft.of(Draft.Kind.BINARY, span, CheckType.ERROR);
        node.binary = operator;
        node.children.add(left);
        node.children.add(right);
        final CheckType first = this.inference.resolve(left.type);
        final CheckType second = this.inference.resolve(right.type);
        if (this.caret != null
                && (operator == BinaryOperator.EQUAL || operator == BinaryOperator.NOT_EQUAL)) {
            // an operand that is still being typed has no type, the other one says what it has to be
            if (!first.hasError() && first.isResolved()) {
                this.caret.expected(right.span, Expectation.check(first));
            }
            if (!second.hasError() && second.isResolved()) {
                this.caret.expected(left.span, Expectation.check(second));
            }
        }
        if (first.hasError() || second.hasError()) {
            this.inference.poison(first);
            this.inference.poison(second);
            return node;
        }
        if (operator == BinaryOperator.SHIFT_LEFT || operator == BinaryOperator.SHIFT_RIGHT) {
            node.type = this.shift(operator, first, second, span);
            return node;
        }
        if (UnitOperators.applies(operator, first, second)) {
            node.type = this.units.type(operator, first, second, left, right, span);
            return node;
        }
        final CheckType common = this.mix(operator, first, second, span);
        if (common == null) {
            this.inference.poison(first);
            this.inference.poison(second);
            return node;
        }
        if (common.form() == CheckType.Form.NEVER) {
            node.type = common;
            return node;
        }
        final boolean equality = operator == BinaryOperator.EQUAL || operator == BinaryOperator.NOT_EQUAL;
        if (common.form() == CheckType.Form.VARIABLE || (equality && !common.isResolved())) {
            this.deferred.add(new Deferred(Deferred.Kind.OPERATOR, operator, null, common, span));
        } else if (!OperatorRules.definedFor(operator, common, this.environment.types())) {
            this.reports.operatorNotDefined(span, operator.symbol(), this.inference.show(common), null);
            this.inference.poison(common);
            return node;
        }
        if (equality) {
            this.deferred.add(new Deferred(Deferred.Kind.FLOAT_EQUALITY, operator, null, common, span));
        }
        node.type = operator.isComparison() ? CheckType.BOOLEAN : common;
        return node;
    }

    /**
     * Finds the common type of two operands.
     *
     * <p>Equal types give that type. An unsolved literal variable adapts to a concrete partner when its literals
     * allow it, and two literal variables become one. A string and a literal or a value of another type meeting in
     * {@code +} is {@code XINI2307} with a hint to interpolate, while a type that is still open becomes a string; any
     * other pair is {@code XINI2302}.
     *
     * @param operator the operator
     * @param first resolved type of the left operand
     * @param second resolved type of the right operand
     * @param span the span of the operation
     * @return the common type, or {@code null} after a report
     */
    @Nullable
    private CheckType mix(@NotNull final BinaryOperator operator, @NotNull final CheckType first,
                          @NotNull final CheckType second, @NotNull final Span span) {
        if (first.form() == CheckType.Form.NEVER) {
            return second;
        }
        if (second.form() == CheckType.Form.NEVER) {
            return first;
        }
        if (operator == BinaryOperator.ADD) {
            final boolean firstString = CheckType.STRING.equals(first);
            final boolean secondString = CheckType.STRING.equals(second);
            if (firstString != secondString && !this.isOpen(firstString ? second : first)) {
                this.reports.operatorNotDefined(span, operator.symbol(),
                        this.inference.show(firstString ? second : first),
                        "join text by interpolation: `\"...\\{x}\"`");
                return null;
            }
        }
        final CheckType common = this.inference.unifyOperands(first, second, span);
        if (common == null) {
            this.reports.doNotMix(span, this.inference.show(first), this.inference.show(second), operator.symbol(),
                    null, CheckReports.declarations(first, second));
        }
        return common == null || common.hasError() ? null : common;
    }

    /**
     * Types a shift: the left operand decides the type, the count may be any integer.
     *
     * @param operator {@code <<} or {@code >>}
     * @param value resolved type of the shifted operand
     * @param count resolved type of the count
     * @param span the span of the operation
     * @return the type of the shifted operand, or the error type after a report
     */
    @NotNull
    private CheckType shift(@NotNull final BinaryOperator operator, @NotNull final CheckType value,
                            @NotNull final CheckType count, @NotNull final Span span) {
        if (value.form() == CheckType.Form.NEVER) {
            return CheckType.NEVER;
        }
        boolean valid = true;
        if (value.form() == CheckType.Form.VARIABLE) {
            this.deferred.add(new Deferred(Deferred.Kind.OPERATOR, operator, null, value, span));
        } else if (!OperatorRules.definedFor(operator, value, this.environment.types())) {
            this.reports.operatorNotDefined(span, operator.symbol(), this.inference.show(value), null);
            valid = false;
        }
        if (count.form() == CheckType.Form.NEVER) {
            return valid ? value : CheckType.ERROR;
        }
        if (count.form() == CheckType.Form.VARIABLE) {
            this.deferred.add(new Deferred(Deferred.Kind.SHIFT_COUNT, operator, null, count, span));
        } else if (!OperatorRules.isInteger(count)) {
            this.reports.operatorNotDefined(span, operator.symbol(), this.inference.show(count), null);
            valid = false;
        }
        if (!valid) {
            this.inference.poison(value);
            this.inference.poison(count);
        }
        return valid ? value : CheckType.ERROR;
    }

    /**
     * Reports whether a type is a variable that no literal restricts.
     *
     * @param type the resolved type
     * @return {@code true} for a variable without literals
     */
    private boolean isOpen(@NotNull final CheckType type) {
        return type.form() == CheckType.Form.VARIABLE && this.inference.literals().obligations(type).isEmpty();
    }

    // ---------------------------------------------------------------------------------------------- calls

    /**
     * Types the arguments from a position on without an expectation, so that names inside are still reported.
     *
     * <p>The call they belong to was reported, so a type that stays open in them is not reported again.
     *
     * @param arguments the arguments
     * @param from index of the first argument to type
     */
    void inferAll(@NotNull final List<ExprView> arguments, final int from) {
        for (int index = from; index < arguments.size(); index++) {
            this.inference.poison(this.infer(arguments.get(index)).type);
        }
    }

    /**
     * Checks the arguments of a call against the parameter types and adds them to the node.
     *
     * <p>A wrong number of arguments is {@code XINI2305}; the arguments that have a parameter are still checked and the
     * others typed, and the node gets no children. An argument that never yields makes the node {@code never}.
     *
     * @param node the node of the call
     * @param name the name of the callee for the report
     * @param parameters the parameter types
     * @param arguments the arguments
     * @return whether the number of arguments is right
     */
    boolean arguments(@NotNull final Draft node, @NotNull final String name,
                      @NotNull final List<CheckType> parameters, @NotNull final List<ExprView> arguments) {
        if (parameters.size() != arguments.size()) {
            this.reports.wrongArgumentCount(node.span, name, parameters.size(), arguments.size());
            final int common = Math.min(parameters.size(), arguments.size());
            for (int index = 0; index < common; index++) {
                this.check(arguments.get(index), parameters.get(index), Inference.Style.MISMATCH);
            }
            this.inferAll(arguments, common);
            return false;
        }
        for (int index = 0; index < arguments.size(); index++) {
            node.children.add(this.check(arguments.get(index), parameters.get(index), Inference.Style.MISMATCH));
        }
        this.inference.strict(node);
        return true;
    }

    // --------------------------------------------------------------------------------------------- blocks

    /**
     * Types a block.
     *
     * @param statements the statements
     * @param tail the value expression, or {@code null}
     * @param span the span of the block
     * @param expected the expectation for the value of the block
     * @param requireTail whether a missing tail is a syntax error that gets an error tail
     * @return the {@link Draft.Kind#BLOCK} node
     */
    @NotNull
    private Draft block(@NotNull final List<StmtView> statements, @Nullable final ExprView tail,
                        @NotNull final Span span, @NotNull final Expectation<CheckType> expected,
                        final boolean requireTail) {
        this.scopes.open();
        final Draft node = Draft.of(Draft.Kind.BLOCK, span, CheckType.UNIT);
        for (final StmtView statement : statements) {
            final Draft draft = this.statement(statement);
            if (draft != null) {
                node.children.add(draft);
            }
        }
        Draft value = null;
        if (tail != null) {
            if (BlockValues.isStatement(tail) && this.wantsValue(expected)) {
                // checked against the expected type it would be marked as a whole; the block lacks the value
                final Draft inferred = this.infer(tail);
                if (this.inference.resolve(inferred.type).form() == CheckType.Form.NEVER) {
                    value = inferred;
                } else {
                    node.children.add(Draft.with(Draft.Kind.EXPR, tail.syntax().span(), CheckType.UNIT, inferred));
                }
            } else {
                value = this.expression(tail, expected);
            }
        }
        if (value != null) {
            node.children.add(value);
            node.flag = true;
            node.type = value.type;
        } else if (requireTail) {
            // the parser has reported the last `;`, so its value is not reported as unused as well
            if (!node.children.isEmpty() && !this.discarded.isEmpty()
                    && this.discarded.getLast() == node.children.getLast()) {
                this.discarded.removeLast();
            }
            node.children.add(Draft.error(span));
            node.flag = true;
            node.type = CheckType.ERROR;
        } else if (!node.children.isEmpty()) {
            final Draft last = node.children.getLast();
            if (last.kind == Draft.Kind.EXPR
                    && this.inference.resolve(last.children.getFirst().type).form() == CheckType.Form.NEVER) {
                node.type = CheckType.NEVER;
            }
        }
        this.scopes.close();
        return node;
    }

    /**
     * Tells whether an expectation asks for a value other than {@code ()}.
     *
     * @param expected the expectation
     * @return {@code true} for a known type that is neither {@code ()} nor poisoned
     */
    private boolean wantsValue(@NotNull final Expectation<CheckType> expected) {
        if (!(expected instanceof final Expectation.Check<CheckType> check)) {
            return false;
        }
        final CheckType wanted = this.inference.resolve(check.expected());
        return wanted.form() != CheckType.Form.UNIT && !wanted.hasError();
    }

    /**
     * Types one statement.
     *
     * @param view the statement
     * @return the statement node, or {@code null} for an empty statement
     */
    @Nullable
    private Draft statement(@NotNull final StmtView view) {
        // a link of a chain is as deep as the chain is long, and finding its first token walks all the way down
        final Span span = view.equals(this.spannedLink)
                ? Objects.requireNonNull(this.linkSpan, "linkSpan") : view.syntax().span();
        this.spannedLink = null;
        this.budget.step();
        if (view instanceof EmptyStmtView) {
            return null;
        }
        if (spansLines(view.syntax())) {
            this.reports.narrow(span, mark(view.syntax()));
        }
        if (!this.enter(span)) {
            return Draft.with(Draft.Kind.EXPR, span, CheckType.UNIT, Draft.error(span));
        }
        if (this.caret != null) {
            this.caret.visit(span);
        }
        try {
            return switch (view) {
                case final LetStmtView let -> this.let(let, span);
                case final AssignStmtView assign -> this.assign(assign, span);
                case final ExprStmtView expression -> this.expressionStatement(expression, span);
                default -> null;
            };
        } finally {
            this.leave();
        }
    }

    /**
     * Types an expression statement.
     *
     * @param view the statement
     * @param span its span
     * @return the statement node
     */
    @NotNull
    private Draft expressionStatement(@NotNull final ExprStmtView view, @NotNull final Span span) {
        final ExprView expression = view.expression();
        final Draft value = expression == null ? Draft.error(span) : this.infer(expression);
        final Draft node = Draft.with(Draft.Kind.EXPR, span, CheckType.UNIT, value);
        if (view.hasSemicolon()) {
            this.discarded.add(node);
        }
        return node;
    }

    /**
     * Lowers an annotation of the body and queues the check of every map key in it.
     *
     * <p>The key of a {@code Map} in an annotation has to be a type that a map can be keyed by, exactly as the key of
     * a map literal; the check waits until the types of the body are known, because a key may be a declared type.
     *
     * @param view the annotation
     * @return the lowered type, or {@link CheckType#ERROR} after a report
     */
    @NotNull
    CheckType annotation(@NotNull final TypeView view) {
        this.references.annotation(view);
        final CheckType type = this.environment.annotations().lower(view);
        final ArrayDeque<CheckType> pending = new ArrayDeque<>();
        pending.push(type);
        while (!pending.isEmpty()) {
            final CheckType current = pending.pop();
            if (current.form() == CheckType.Form.MAP && !current.arguments().getFirst().hasError()) {
                this.deferred.add(new Deferred(Deferred.Kind.MAP_KEY, null, null, current.arguments().getFirst(),
                        view.syntax().span()));
            }
            current.arguments().forEach(pending::push);
        }
        return type;
    }

    /**
     * Types a {@code let} statement.
     *
     * @param view the statement
     * @param span its span
     * @return the statement node
     */
    @NotNull
    private Draft let(@NotNull final LetStmtView view, @NotNull final Span span) {
        final PatternView pattern = view.pattern();
        final SyntaxToken nameToken = PatternTyping.plainName(pattern);
        final TypeView typeView = view.type();
        final CheckType annotated = typeView == null ? null : this.annotation(typeView);
        final ExprView valueView = view.value();
        final Draft value;
        if (valueView == null) {
            value = Draft.error(span);
        } else if (annotated != null) {
            value = this.check(valueView, annotated, Inference.Style.MISMATCH);
        } else {
            value = this.infer(valueView);
        }
        final CheckType type = annotated != null ? annotated : value.type;
        if (annotated == null) {
            this.inference.defaultNow(type);
        }
        if (pattern != null && PatternTyping.isComposite(pattern)) {
            final Draft node = Draft.of(Draft.Kind.DESTRUCTURE, span, CheckType.UNIT);
            node.children.add(this.patterns.pattern(pattern, type));
            node.children.add(value);
            return node;
        }
        final Draft node = Draft.with(Draft.Kind.LET, span, CheckType.UNIT, value);
        if (nameToken != null) {
            final LocalScopes.Binding binding = this.scopes.declare(ScriptIdentifiers.normalize(nameToken.text()),
                    type, view.isMutable(), nameToken.span(), false);
            if (!view.isMutable()) {
                binding.changeableByMut();
            }
            node.local = binding.id();
            node.mutable = view.isMutable();
        }
        return node;
    }

    /**
     * Types an assignment statement.
     *
     * <p>Parentheses around the whole place have no meaning, so {@code (x) = 1} assigns the local as {@code x = 1}
     * does.
     *
     * @param view the statement
     * @param span its span
     * @return the statement node
     */
    @NotNull
    private Draft assign(@NotNull final AssignStmtView view, @NotNull final Span span) {
        ExprView place = view.place();
        while (place instanceof final ParenExprView paren) {
            this.budget.step();
            place = paren.inner();
        }
        final ExprView valueView = view.value();
        final SyntaxToken token = view.operator();
        if (place == null || valueView == null || token == null) {
            return Draft.with(Draft.Kind.EXPR, span, CheckType.UNIT, Draft.error(span));
        }
        final BinaryOperator operator = view.isCompound() ? compoundOperator(XiniKind.of(token.kind())) : null;
        if (view.isCompound() && operator == null) {
            this.unsupported(view, span);
            return Draft.with(Draft.Kind.EXPR, span, CheckType.UNIT, Draft.error(span));
        }
        final String name = place instanceof final NameExprView nameView ? PathTyping.plainName(nameView) : null;
        if (name == null) {
            return this.members.assign(place, operator, valueView, span);
        }
        final Span placeSpan = place.syntax().span();
        final LocalScopes.Binding local = this.scopes.find(name);
        if (local == null) {
            final ScriptScopes.Lookup lookup = this.environment.scopes().resolve(this.environment.file(), name,
                    XiniNamespace.VALUE);
            if (lookup.resolution() instanceof Resolution.Found<XiniSymbol>) {
                this.reports.notMutable(placeSpan, name, "only a local declared `let mut` can be assigned");
            } else {
                this.paths.lookup(null, name, placeSpan, NamePosition.ASSIGN, null);
            }
        }
        if (local != null && this.members.lacksMut(local)) {
            final CheckType wanted = this.inference.wanted(local.type());
            this.inference.poison(local.type());
            final List<Diagnostic> outer = this.reports.hold();
            final Draft value = this.infer(valueView);
            this.reports.release(outer, () -> this.members.notMutable(local, placeSpan,
                    this.inference.accepts(wanted, value.type)));
            this.inference.poison(value.type);
            return Draft.with(Draft.Kind.EXPR, span, CheckType.UNIT, value);
        }
        if (local == null || !this.members.isWritable(local, placeSpan)) {
            final Draft value = this.infer(valueView);
            this.inference.poison(value.type);
            return Draft.with(Draft.Kind.EXPR, span, CheckType.UNIT, value);
        }
        final Draft value;
        if (operator != null) {
            final Draft current = this.paths.read(local, placeSpan);
            if (this.enter(span)) {
                try {
                    // the synthesised binary node is one level of the tree
                    final Draft operand = this.isSpecial(valueView)
                            ? this.besides(valueView, current, Expectation.infer()) : this.infer(valueView);
                    value = this.operation(operator, current, operand, span);
                } finally {
                    this.leave();
                }
            } else {
                value = Draft.error(span);
            }
            this.inference.coerce(value, local.type(), Inference.Style.MISMATCH);
        } else {
            value = this.check(valueView, local.type(), Inference.Style.MISMATCH);
        }
        final Draft node = Draft.with(Draft.Kind.ASSIGN, span, CheckType.UNIT, value);
        node.local = local.id();
        return node;
    }

    /**
     * Types an {@code if} chain.
     *
     * <p>With an {@code else} block every block is checked against the expected type; without an expectation a fresh
     * variable stands for it, so the first block that is not {@code never} decides and a later block that disagrees is
     * reported at that block. Without an {@code else} block every block must be {@code ()} and so is the {@code if}.
     *
     * @param view the conditional
     * @param span its span
     * @param expected the expectation that flows in
     * @return the {@link Draft.Kind#IF} node
     */
    @NotNull
    private Draft conditional(@NotNull final IfExprView view, @NotNull final Span span,
                              @NotNull final Expectation<CheckType> expected) {
        final BlockExprView otherwise = view.elseBlock();
        if (view.arms().isEmpty()) {
            return Draft.error(span);
        }
        final CheckType target;
        if (otherwise == null) {
            target = CheckType.UNIT;
        } else if (expected instanceof final Expectation.Check<CheckType> check) {
            target = check.expected();
        } else {
            target = this.inference.literals().fresh();
        }
        final Draft node = Draft.of(Draft.Kind.IF, span, target);
        boolean allNever = true;
        for (final IfArmView arm : view.arms()) {
            this.budget.step();
            final Span armSpan = arm.syntax().span();
            final BlockExprView block = arm.block();
            final Draft body;
            if (this.enter(armSpan)) {
                // the names of a pattern are visible in this branch only
                this.scopes.open();
                try {
                    // the branch record is one level of the tree
                    node.children.add(this.condition(arm.letCondition(), arm.condition(), block, armSpan));
                    body = block == null ? Draft.error(armSpan) : this.check(block, target,
                            Inference.Style.MISMATCH);
                } finally {
                    this.scopes.close();
                    this.leave();
                }
            } else {
                node.children.add(Draft.error(armSpan));
                body = Draft.error(armSpan);
            }
            node.children.add(body);
            allNever &= this.inference.resolve(body.type).form() == CheckType.Form.NEVER;
        }
        if (otherwise == null) {
            node.type = CheckType.UNIT;
            return node;
        }
        final Draft body = this.check(otherwise, target, Inference.Style.MISMATCH);
        node.children.add(body);
        node.flag = true;
        allNever &= this.inference.resolve(body.type).form() == CheckType.Form.NEVER;
        if (allNever) {
            node.type = CheckType.NEVER;
        } else {
            node.type = this.inference.isPoisoned(target) ? CheckType.ERROR : target;
        }
        return node;
    }

    /**
     * Gives the script implementation the members of this package that the public API does not show.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Calls implements CheckAccess.Calls {

        /**
         * Creates the implementation that {@link CheckAccess} holds.
         */
        Calls() {
        }

        @Override
        @NotNull
        public CheckEnvironment withWholeStarts(@NotNull final CheckEnvironment environment) {
            return environment.withWholeStarts();
        }

        @Override
        @NotNull
        public CheckEnvironment withCaret(@NotNull final CheckEnvironment environment,
                @NotNull final CaretRecorder recorder) {
            return environment.withCaret(recorder);
        }

        @Override
        @NotNull
        public HirFunction checkFirstFunction(@NotNull final TypeChecker checker,
                @NotNull final XiniSymbol.Item function, @NotNull final FnDeclView declaration) {
            return checker.checkFirstFunction(function, declaration);
        }

        @Override
        @NotNull
        public HirMethod checkFirstMethod(@NotNull final TypeChecker checker, @NotNull final XiniSymbol.Item owner,
                @NotNull final FnDeclView declaration) {
            return checker.checkFirstMethod(owner, declaration);
        }

        @Override
        @NotNull
        public Span firstLine(@NotNull final SyntaxToken token) {
            return TypeChecker.firstLine(token);
        }
    }
}
