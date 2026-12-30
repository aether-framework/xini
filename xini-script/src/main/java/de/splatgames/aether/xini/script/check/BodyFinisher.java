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

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.value.Conformance;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirPattern;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.hir.ValueVariant;
import de.splatgames.aether.xini.script.hir.UnaryOperator;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.script.type.TypeMembers;
import de.splatgames.aether.xini.script.type.TypeRules;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.script.type.TypeVerdict;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Finishes a checked body: solves what is left open, runs the deferred checks and lints, and builds the typed tree.
 *
 * <p>The work runs in two steps after the checking pass.
 * <ol>
 *   <li><b>Finish.</b> Every unsolved literal variable takes its default type, every literal obligation is conformed
 *       to its final type and reported when it does not fit, the checks that had to wait are evaluated, a
 *       local or a position whose type stayed unsolved is reported, and the lints that need resolved types run:
 *       unused values, shadowing that changes a type, unused locals.</li>
 *   <li><b>Resolve.</b> The draft tree is rebuilt bottom-up as {@link HirExpr} and {@link HirStmt} records. Each node
 *       gets its resolved type, a type that stayed unsolved becomes {@link CheckType#ERROR}, and each literal gets its
 *       conformed value. The rebuild recurses only as deep as the draft tree, which the checking pass bounded.</li>
 * </ol>
 * Every rebuilt node charges the budget once, before the work.
 *
 * <p>The instance is confined to the checker that owns it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BodyFinisher {

    /**
     * Type solver.
     */
    @NotNull private final Inference inference;
    /**
     * Report sink.
     */
    @NotNull private final CheckReports reports;
    /**
     * Visible locals and their history.
     */
    @NotNull private final LocalScopes scopes;
    /**
     * Operator checks that waited for the literal variables.
     */
    @NotNull private final List<Deferred> deferred;
    /**
     * Expression statements ending in a semicolon.
     */
    @NotNull private final List<Draft> discarded;
    /**
     * Declarations that decide whether an enum can be a map key.
     */
    @NotNull private final TypeMembers members;
    /**
     * Check of the arms of a {@code match} and of patterns that have to match always.
     */
    @NotNull private final MatchChecker matches;
    /**
     * Budget charged per rebuilt node.
     */
    @NotNull private final Budget budget;
    /**
     * Whether a local at a place is reported when it hides a check function.
     *
     * @since 0.2.0
     */
    @NotNull private final Predicate<Span> reportsHidden;
    /**
     * Whether an item that the file sees has a name.
     *
     * @since 0.2.0
     */
    @NotNull private final Predicate<String> isItem;

    /**
     * Stores the state of the checking pass.
     *
     * @param inference type solver
     * @param reports report sink
     * @param scopes locals of the body
     * @param deferred operator checks that waited for the literal variables
     * @param discarded expression statements ending in a semicolon
     * @param members declarations that decide whether an enum can be a map key
     * @param matches check of the arms of a {@code match} and of patterns that have to match always
     * @param budget budget charged per rebuilt node
     * @param reportsHidden whether a local at a place is reported when it hides a check function
     * @param isItem whether an item that the file sees has a name
     * @throws NullPointerException if an argument is {@code null}
     */
    BodyFinisher(@NotNull final Inference inference, @NotNull final CheckReports reports,
                 @NotNull final LocalScopes scopes, @NotNull final List<Deferred> deferred,
                 @NotNull final List<Draft> discarded, @NotNull final TypeMembers members,
                 @NotNull final MatchChecker matches, @NotNull final Budget budget,
                 @NotNull final Predicate<Span> reportsHidden, @NotNull final Predicate<String> isItem) {
        this.inference = Objects.requireNonNull(inference, "inference");
        this.reports = Objects.requireNonNull(reports, "reports");
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.deferred = Objects.requireNonNull(deferred, "deferred");
        this.discarded = Objects.requireNonNull(discarded, "discarded");
        this.members = Objects.requireNonNull(members, "members");
        this.matches = Objects.requireNonNull(matches, "matches");
        this.budget = Objects.requireNonNull(budget, "budget");
        this.reportsHidden = Objects.requireNonNull(reportsHidden, "reportsHidden");
        this.isItem = Objects.requireNonNull(isItem, "isItem");
    }

    /**
     * Builds the change that marks a local as unused on purpose.
     *
     * @param binding the local that nothing reads
     * @return the change, or {@code null} if the new name could mean something else or stands at several places
     * @since 0.2.0
     */
    @Nullable
    private Suggestion marked(@NotNull final LocalScopes.Binding binding) {
        final String name = binding.id().name();
        final Span span = binding.span();
        if (binding.renaming() == LocalScopes.Renaming.NONE || span.end() - span.start() != name.length()) {
            return null;
        }
        final boolean field = binding.renaming() == LocalScopes.Renaming.FIELD;
        final String text = field ? name + ": _" : "_" + name;
        if (!field && (this.isItem.test(text)
                || this.scopes.bindings().stream().anyMatch(other -> other.id().name().equals(text)))) {
            return null;
        }
        return TextFixes.likely("Change to `" + text + "`", TextEdit.replace(span, text));
    }

    /**
     * Keeps the help that recommends {@code to_string()} only where that call works.
     *
     * <p>The help is only given in a file of version 1.1, where every value has {@code to_string}. A struct or an
     * enum that declares a method of that name hides it, so the call exists only when that method has the receiver as
     * its only parameter and a {@code string} result. Without an own method the one of {@code Any} applies.
     *
     * @param type the type of the interpolated value
     * @param help the help found when the value was met, or {@code null}
     * @return the help, or {@code null} when an own method of that name hides the recommended call or gives no string
     * @since 0.2.0
     */
    @Nullable
    private String textHelp(@NotNull final CheckType type, @Nullable final String help) {
        final XiniSymbol.Item declaration = type.declaration();
        if (help == null || declaration == null) {
            return help;
        }
        if (!(this.members instanceof final TypeTable table)) {
            return null;
        }
        final TypeTable.MethodType method = table.method(declaration, "to_string");
        if (method == null) {
            return help;
        }
        return method.hasSelf() && method.signature().parameterTypes().size() == 1
                && CheckType.STRING.equals(method.signature().result()) ? help : null;
    }

    /**
     * Runs the finish step.
     */
    void finish() {
        this.inference.defaultAll();
        this.conformLiterals();
        for (final Deferred check : this.deferred) {
            this.budget.step();
            this.evaluate(check);
        }
        for (final LocalScopes.Binding binding : this.scopes.bindings()) {
            this.budget.step();
            if (this.inference.claimUnsolved(binding.type())) {
                this.reports.cannotInfer(binding.span(), binding.id().name(), binding.takesType()
                        ? CheckReports.TYPE_AFTER_NAME : CheckReports.TYPE_AT_DECLARATION);
            }
        }
        for (final Inference.Site site : this.inference.sites()) {
            this.budget.step();
            if (this.inference.claimUnsolved(site)) {
                this.reports.cannotInfer(site.span(), null, CheckReports.TYPE_IN_VARIABLE);
            }
        }
        for (final Draft statement : this.discarded) {
            this.budget.step();
            final CheckType type = this.inference.resolve(statement.children.getFirst().type);
            if (type.form() != CheckType.Form.UNIT && type.form() != CheckType.Form.NEVER && !type.hasError()
                    && type.isResolved()) {
                this.reports.unused(statement.span, "this value");
            }
        }
        for (final LocalScopes.Shadow shadow : this.scopes.shadows()) {
            this.budget.step();
            final CheckType before = this.inference.resolve(shadow.previous().type());
            final CheckType after = this.inference.resolve(shadow.current().type());
            if (!before.hasError() && !after.hasError() && before.isResolved() && after.isResolved()
                    && !before.equals(after)) {
                this.reports.shadowChangesType(shadow.current().span(), shadow.current().id().name());
            }
        }
        for (final LocalScopes.Binding binding : this.scopes.bindings()) {
            this.budget.step();
            if (!binding.parameter() && binding.reads() == 0 && !binding.id().name().startsWith("_")) {
                this.reports.unusedVariable(binding.span(), binding.id().name(),
                        this.reports.showsHelp() ? this.marked(binding) : null);
            }
            if (PreludeNames.isCheckFunction(binding.id().name()) && this.reportsHidden.test(binding.span())) {
                this.reports.checkFunctionHidden(binding.span(), binding.id().name());
            }
        }
    }

    /**
     * Conforms every open literal obligation to the type its variable ended with.
     */
    private void conformLiterals() {
        for (final LiteralVariables.Obligation obligation : this.inference.literals().all()) {
            this.budget.step();
            if (obligation.failed()) {
                continue;
            }
            final CheckType type = this.inference.resolve(CheckType.variable(obligation.variable()));
            if (type.form() != CheckType.Form.ATOM) {
                obligation.fail();
                continue;
            }
            final Conformance conformance = LiteralTyping.conformNumber(obligation.value(), type);
            final Conformance.Outcome outcome = conformance == null ? Conformance.Outcome.MISMATCH
                    : conformance.outcome();
            switch (outcome) {
                case CONFORMS -> obligation.conform(Objects.requireNonNull(
                        Objects.requireNonNull(conformance, "conformance").value(), "value"));
                case OUT_OF_RANGE, NOT_EXACT -> {
                    this.reports.literalDoesNotFit(obligation.span(), obligation.text(), this.inference.show(type));
                    obligation.fail();
                }
                default -> {
                    this.reports.mismatch(obligation.span(), this.inference.show(type),
                            LiteralTyping.defaultName(obligation.value()));
                    obligation.fail();
                }
            }
        }
    }

    /**
     * Evaluates one deferred operator check against the final operand type.
     *
     * @param check the deferred check
     */
    private void evaluate(@NotNull final Deferred check) {
        final CheckType type = this.inference.resolve(check.type());
        if (type.hasError() || !type.isResolved()) {
            return;
        }
        switch (check.kind()) {
            case OPERATOR -> {
                final BinaryOperator operator = Objects.requireNonNull(check.binary(), "binary");
                if (!OperatorRules.definedFor(operator, type, this.members)) {
                    this.reports.operatorNotDefined(check.span(), operator.symbol(), this.inference.show(type),
                            UnitOperators.lateHelp(operator, type));
                }
            }
            case SHIFT_COUNT -> {
                final BinaryOperator operator = Objects.requireNonNull(check.binary(), "binary");
                if (!OperatorRules.isInteger(type)) {
                    this.reports.operatorNotDefined(check.span(), operator.symbol(), this.inference.show(type), null);
                }
            }
            case UNARY -> {
                final UnaryOperator operator = Objects.requireNonNull(check.unary(), "unary");
                if (operator == UnaryOperator.NEGATE && OperatorRules.isNeverNegative(type)) {
                    this.reports.negatedUnsigned(check.span(), this.inference.show(type));
                } else if (!OperatorRules.definedFor(operator, type)) {
                    this.reports.operatorNotDefined(check.span(), operator.symbol(), this.inference.show(type), null);
                }
            }
            case FLOAT_EQUALITY -> {
                if (OperatorRules.isFloat(type)) {
                    this.reports.floatEquality(check.span(),
                            Objects.requireNonNull(check.binary(), "binary").symbol(), this.inference.show(type));
                }
            }
            case MAP_KEY -> {
                final TypeVerdict verdict = type.form() == CheckType.Form.NEVER ? TypeVerdict.ACCEPTED
                        : TypeRules.mapKey(type, this.members);
                if (!verdict.isAccepted() && verdict.isReportable()) {
                    this.reports.notMapKey(check.span(), this.inference.show(type));
                }
            }
            case DISPLAYABLE -> {
                if (type.form() != CheckType.Form.NEVER && !TypeRules.isDisplayable(type)) {
                    this.reports.notDisplayable(check.span(), this.inference.show(type),
                            this.textHelp(type, check.help()));
                }
            }
            case RANGE -> {
                if (type.form() != CheckType.Form.NEVER && !OperatorRules.isInteger(type)
                        && !type.equals(CheckType.CHAR)) {
                    this.reports.mismatch(check.span(), "integer or char", this.inference.show(type));
                }
            }
            case RANGE_PATTERN -> {
                if (type.form() != CheckType.Form.NEVER && !isRangeable(type)) {
                    this.reports.rangePattern(check.span(), this.inference.show(type));
                }
            }
            case BOUND -> {
                final BuiltinSignature.Bound bound = Objects.requireNonNull(check.bound(), "bound");
                if (type.form() != CheckType.Form.NEVER && !bound.accepts(type, this.members)) {
                    this.reports.outsideBound(check.span(), bound, this.inference.show(type));
                }
            }
        }
    }

    /**
     * Rebuilds a binary operation. The operations that lean to the left of it are rebuilt by a loop, because a chain
     * such as {@code a + b + c} is as long as it is written.
     *
     * @param outermost the outermost operation
     * @param type its type
     * @return the typed node
     * @since 0.2.0
     */
    @NotNull
    private HirExpr chain(@NotNull final Draft outermost, @NotNull final CheckType type) {
        final List<Draft> links = new ArrayList<>();
        final List<CheckType> types = new ArrayList<>();
        links.add(outermost);
        types.add(type);
        Draft left = outermost.children.getFirst();
        while (left.kind == Draft.Kind.BINARY) {
            this.budget.step();
            links.add(left);
            types.add(this.inference.eliminate(left.type, left.span));
            left = left.children.getFirst();
        }
        HirExpr value = this.expression(left);
        for (int index = links.size() - 1; index >= 0; index--) {
            final Draft link = links.get(index);
            value = new HirExpr.Binary(Objects.requireNonNull(link.binary, "binary"), value,
                    this.expression(link.children.get(1)), types.get(index), link.span);
        }
        return value;
    }

    /**
     * Rebuilds a draft expression as a typed expression.
     *
     * @param draft the draft node
     * @return the typed node
     * @throws IllegalStateException if the node is a statement or a pattern, which an expression never is
     */
    @NotNull
    HirExpr expression(@NotNull final Draft draft) {
        this.budget.step();
        final CheckType type = this.inference.eliminate(draft.type, draft.span);
        return switch (draft.kind) {
            case LITERAL -> this.literal(draft, type);
            case UNIT -> new HirExpr.Unit(draft.span);
            case LOCAL -> new HirExpr.Local(Objects.requireNonNull(draft.local, "local"), type, draft.span);
            case CONSTANT -> new HirExpr.Constant(Objects.requireNonNull(draft.item, "item"), type, draft.span);
            case SYMBOL -> this.symbol(draft, type);
            case UNARY -> new HirExpr.Unary(Objects.requireNonNull(draft.unary, "unary"),
                    this.expression(draft.children.getFirst()), type, draft.span);
            case BINARY -> this.chain(draft, type);
            case BLOCK -> this.block(draft);
            case IF -> this.conditional(draft, type);
            case CALL -> new HirExpr.Call(Objects.requireNonNull(draft.item, "item"), this.expressions(draft.children),
                    type, draft.span);
            case RETURN -> new HirExpr.Return(draft.children.isEmpty() ? null
                    : this.expression(draft.children.getFirst()), draft.span);
            case LIST -> new HirExpr.ListOf(this.expressions(draft.children), type, draft.span);
            case MAP -> this.map(draft, type);
            case TUPLE -> new HirExpr.TupleOf(this.expressions(draft.children), type, draft.span);
            case OPTIONAL -> new HirExpr.OptionalOf(draft.children.isEmpty() ? null
                    : this.expression(draft.children.getFirst()), type, draft.span);
            case RESULT -> new HirExpr.ResultOf(draft.flag, this.expression(draft.children.getFirst()), type,
                    draft.span);
            case STRUCT -> new HirExpr.StructOf(Objects.requireNonNull(draft.item, "item"), this.fieldValues(draft),
                    draft.flag ? this.expression(draft.children.getLast()) : null, type, draft.span);
            case VARIANT -> new HirExpr.VariantOf(Objects.requireNonNull(draft.item, "item"), draft.index,
                    this.fieldValues(draft), type, draft.span);
            case FIELD -> new HirExpr.Field(this.expression(draft.children.getFirst()), draft.index, type, draft.span);
            case INDEX -> new HirExpr.Index(this.expression(draft.children.get(0)),
                    this.expression(draft.children.get(1)), type, draft.span);
            case COALESCE -> new HirExpr.Coalesce(this.expression(draft.children.get(0)),
                    this.expression(draft.children.get(1)), type, draft.span);
            case TEMPLATE -> new HirExpr.Interpolation(this.expressions(draft.children), draft.span);
            case CALL_METHOD -> new HirExpr.CallMethod(Objects.requireNonNull(draft.method, "method"),
                    this.expressions(draft.children), type, draft.span);
            case CALL_BUILTIN -> new HirExpr.CallBuiltin(Objects.requireNonNull(draft.builtin, "builtin"),
                    this.expressions(draft.children), draft.typeArgument, type, draft.span);
            case UPDATE_BUILTIN -> new HirExpr.UpdateBuiltin(Objects.requireNonNull(draft.builtin, "builtin"),
                    Objects.requireNonNull(draft.local, "local"), this.steps(draft, draft.index),
                    this.expressions(draft.children.subList(draft.index, draft.children.size())), type, draft.span);
            case FUNCTION -> new HirExpr.FunctionValue(Objects.requireNonNull(draft.item, "item"), type, draft.span);
            case CALL_VALUE -> new HirExpr.CallValue(this.expression(draft.children.getFirst()),
                    this.expressions(draft.children.subList(1, draft.children.size())), type, draft.span);
            case CLOSURE -> {
                final LocalScopes.Frame frame = Objects.requireNonNull(draft.frame, "frame");
                yield new HirExpr.Closure(frame.parameters(), frame.captures(), frame.locals(),
                        this.expression(draft.children.getFirst()), type, draft.span);
            }
            case TRY -> new HirExpr.Try(this.expression(draft.children.getFirst()),
                    Objects.requireNonNull(draft.mode, "mode"), type, draft.span);
            case LOOP -> new HirExpr.Loop(this.asBlock(draft.children.getFirst()), type, draft.span);
            case WHILE -> new HirExpr.While(this.expression(draft.children.get(0)),
                    this.asBlock(draft.children.get(1)), draft.span);
            case FOR_EACH -> new HirExpr.ForEach(draft.local, this.inference.eliminate(
                    Objects.requireNonNull(draft.element, "element"), draft.span),
                    this.expression(draft.children.get(0)), this.asBlock(draft.children.get(1)), draft.span);
            case FOR_RANGE -> new HirExpr.ForRange(draft.local, this.expression(draft.children.get(0)),
                    this.expression(draft.children.get(1)), draft.flag, this.asBlock(draft.children.get(2)),
                    draft.span);
            case BREAK -> new HirExpr.Break(draft.children.isEmpty() ? null
                    : this.expression(draft.children.getFirst()), draft.span);
            case CONTINUE -> new HirExpr.Continue(draft.span);
            case ERROR -> new HirExpr.Error(draft.span);
            case KEY_READ -> new HirExpr.KeyRead((ConfigurationTarget.Key) Objects.requireNonNull(draft.target,
                    "target"), type, draft.span);
            case SECTION_READ -> new HirExpr.SectionRead((ConfigurationTarget.Section) Objects.requireNonNull(
                    draft.target, "target"), draft.span);
            case CALL_HOST -> new HirExpr.CallHost(Objects.requireNonNull(draft.item, "item"),
                    this.expressions(draft.children), draft.flag, type, draft.span);
            case CALL_CAPABILITY -> new HirExpr.CallCapability(Objects.requireNonNull(draft.capability,
                    "capability"), this.expressions(draft.children), type, draft.span);
            case MATCH -> this.match(draft, type);
            case MATCHES -> new HirExpr.Matches(this.expression(draft.children.get(1)),
                    this.pattern(draft.children.get(0)), draft.span);
            case LET, DESTRUCTURE, ASSIGN, UPDATE, STEP_FIELD, STEP_INDEX, EXPR, MATCH_ARM, WILDCARD, BINDING, RANGE,
                    EITHER, NEVER, DYNAMIC, WRITE_KEY ->
                            throw new IllegalStateException("a statement or a pattern in expression position");
        };
    }

    /**
     * Rebuilds a draft node that must be a block, wrapping poison in an empty block.
     *
     * @param draft the draft node
     * @return the typed block
     */
    @NotNull
    HirExpr.Block asBlock(@NotNull final Draft draft) {
        if (draft.kind == Draft.Kind.BLOCK) {
            return this.block(draft);
        }
        this.budget.step();
        return new HirExpr.Block(List.of(), new HirExpr.Error(draft.span), CheckType.ERROR, draft.span);
    }

    /**
     * Rebuilds a block node.
     *
     * @param draft the draft block
     * @return the typed block
     */
    @NotNull
    private HirExpr.Block block(@NotNull final Draft draft) {
        final int count = draft.children.size();
        final int statementCount = draft.flag ? count - 1 : count;
        final List<HirStmt> statements = new ArrayList<>(statementCount);
        for (int index = 0; index < statementCount; index++) {
            statements.add(this.statement(draft.children.get(index)));
        }
        final HirExpr tail = draft.flag ? this.expression(draft.children.get(count - 1)) : null;
        return new HirExpr.Block(statements, tail, this.inference.eliminate(draft.type, draft.span), draft.span);
    }

    /**
     * Rebuilds a statement.
     *
     * @param draft the draft statement
     * @return the typed statement
     */
    @NotNull
    private HirStmt statement(@NotNull final Draft draft) {
        this.budget.step();
        if (draft.kind == Draft.Kind.UPDATE) {
            return this.update(draft);
        }
        if (draft.kind == Draft.Kind.DESTRUCTURE) {
            return this.destructure(draft);
        }
        final HirExpr value = this.expression(draft.children.getFirst());
        return switch (draft.kind) {
            case LET -> new HirStmt.Let(draft.local, draft.mutable && draft.local != null, value, draft.span);
            case ASSIGN -> new HirStmt.Assign(Objects.requireNonNull(draft.local, "local"), value, draft.span);
            case WRITE_KEY -> new HirStmt.WriteKey(
                    (ConfigurationTarget.Key) Objects.requireNonNull(draft.target, "target"),
                    Objects.requireNonNull(draft.element, "element"), draft.binary, value,
                    draft.span);
            default -> new HirStmt.Expr(value, draft.span);
        };
    }

    /**
     * Rebuilds a statement that takes a value apart and reports a pattern that may not match.
     *
     * @param draft the draft statement
     * @return the typed statement
     */
    @NotNull
    private HirStmt destructure(@NotNull final Draft draft) {
        final HirPattern pattern = this.pattern(draft.children.get(0));
        final HirExpr value = this.expression(draft.children.get(1));
        if (!value.type().hasError() && value.type().form() != CheckType.Form.NEVER) {
            this.matches.binding(pattern);
        }
        return new HirStmt.Destructure(pattern, value, draft.span);
    }

    /**
     * Rebuilds a {@code match} and reports the values it leaves over and the arms that are never chosen.
     *
     * @param draft the draft node
     * @param type the resolved type
     * @return the typed expression
     */
    @NotNull
    private HirExpr match(@NotNull final Draft draft, @NotNull final CheckType type) {
        final HirExpr scrutinee = this.expression(draft.children.getFirst());
        final List<HirExpr.Match.Arm> arms = new ArrayList<>(draft.children.size() - 1);
        for (final Draft arm : draft.children.subList(1, draft.children.size())) {
            this.budget.step();
            arms.add(new HirExpr.Match.Arm(this.pattern(arm.children.getFirst()),
                    arm.flag ? this.expression(arm.children.get(1)) : null, this.expression(arm.children.getLast()),
                    arm.span));
        }
        final HirExpr.Match match = new HirExpr.Match(scrutinee, arms, type, draft.span);
        if (!draft.flag) {
            this.matches.match(match);
        }
        return match;
    }

    // -------------------------------------------------------------------------------------------- patterns

    /**
     * Rebuilds a draft pattern as a typed pattern.
     *
     * @param draft the draft node
     * @return the typed pattern, or {@link HirPattern.Error} for one that was reported
     * @throws IllegalStateException if the node is no pattern
     */
    @NotNull
    private HirPattern pattern(@NotNull final Draft draft) {
        this.budget.step();
        final CheckType type = this.inference.eliminate(draft.type, draft.span);
        final Span span = draft.span;
        return switch (draft.kind) {
            case ERROR -> new HirPattern.Error(span);
            case WILDCARD -> new HirPattern.Wildcard(type, span);
            case BINDING -> new HirPattern.Binding(Objects.requireNonNull(draft.local, "local"),
                    draft.children.isEmpty() ? null : this.pattern(draft.children.getFirst()), type, span);
            case LITERAL -> this.literal(draft, type) instanceof final HirExpr.Literal literal
                    ? new HirPattern.Literal(literal.value(), type, span) : new HirPattern.Error(span);
            case CONSTANT -> type.hasError() ? new HirPattern.Error(span)
                    : new HirPattern.Constant(this.expression(draft), type, span);
            case SYMBOL -> this.symbol(draft, type) instanceof final HirExpr.Symbol symbol
                    ? new HirPattern.Constant(symbol, type, span) : new HirPattern.Error(span);
            case RANGE -> this.range(draft, type);
            case TUPLE -> {
                final List<HirPattern> elements = this.patterns(draft.children);
                yield type.form() != CheckType.Form.TUPLE ? new HirPattern.Error(span)
                        : new HirPattern.Tuple(elements, type, span);
            }
            case OPTIONAL -> {
                final HirPattern value = draft.children.isEmpty() ? null : this.pattern(draft.children.getFirst());
                yield type.form() != CheckType.Form.OPTIONAL ? new HirPattern.Error(span)
                        : new HirPattern.OptionalOf(value, type, span);
            }
            case RESULT -> {
                final HirPattern value = this.pattern(draft.children.getFirst());
                yield type.form() != CheckType.Form.RESULT ? new HirPattern.Error(span)
                        : new HirPattern.ResultOf(draft.flag, value, type, span);
            }
            case STRUCT -> {
                final List<HirPattern.FieldPattern> fields = this.fieldPatterns(draft);
                yield type.hasError() ? new HirPattern.Error(span)
                        : new HirPattern.Struct(Objects.requireNonNull(draft.item, "item"), fields, type, span);
            }
            case VARIANT -> {
                final List<HirPattern.FieldPattern> fields = this.fieldPatterns(draft);
                yield type.hasError() ? new HirPattern.Error(span)
                        : new HirPattern.Variant(Objects.requireNonNull(draft.item, "item"), draft.index, fields, type,
                        span);
            }
            case DYNAMIC -> {
                final HirPattern value = this.pattern(draft.children.getFirst());
                yield type.equals(CheckType.VALUE) ? new HirPattern.DynamicValue(ValueVariant.values()[draft.index],
                        value, span) : new HirPattern.Error(span);
            }
            case EITHER -> new HirPattern.Or(this.patterns(draft.children), type, span);
            case NEVER -> this.unmatched(draft);
            default -> throw new IllegalStateException("no pattern: " + draft.kind);
        };
    }

    /**
     * Rebuilds a pattern that tests a value whose type has none. What it tests for has no type of its own; only its
     * locals are left.
     *
     * @param draft the draft node
     * @return the pattern that matches nothing, or an error when a part of it was reported
     */
    @NotNull
    private HirPattern unmatched(@NotNull final Draft draft) {
        final Set<LocalId> locals = new LinkedHashSet<>();
        final ArrayDeque<Draft> pending = new ArrayDeque<>(draft.children);
        while (!pending.isEmpty()) {
            final Draft part = pending.pop();
            this.budget.step();
            if (part.kind == Draft.Kind.ERROR || this.inference.resolve(part.type).hasError()
                    || (part.obligation != null && part.obligation.failed())) {
                return new HirPattern.Error(draft.span);
            }
            if (part.kind == Draft.Kind.BINDING) {
                locals.add(Objects.requireNonNull(part.local, "local"));
            }
            part.children.reversed().forEach(pending::push);
        }
        return new HirPattern.Never(List.copyOf(locals), draft.span);
    }

    /**
     * Rebuilds a range.
     *
     * @param draft the draft node
     * @param type the resolved type
     * @return the typed pattern, or an error for a type without ranges and for an end that was reported
     */
    @NotNull
    private HirPattern range(@NotNull final Draft draft, @NotNull final CheckType type) {
        final HirPattern start = this.pattern(draft.children.get(0));
        final HirPattern end = this.pattern(draft.children.get(1));
        if (!isRangeable(type) || start instanceof HirPattern.Error || end instanceof HirPattern.Error) {
            return new HirPattern.Error(draft.span);
        }
        return new HirPattern.Range(start, end, draft.flag, type, draft.span);
    }

    /**
     * Reports whether a pattern can be a range of values of a type.
     *
     * @param type the resolved type
     * @return {@code true} for integers and {@code char}
     */
    private static boolean isRangeable(@NotNull final CheckType type) {
        return OperatorRules.isInteger(type) || type.equals(CheckType.CHAR);
    }

    /**
     * Rebuilds patterns in order.
     *
     * @param drafts the draft nodes
     * @return the typed patterns
     */
    @NotNull
    private List<HirPattern> patterns(@NotNull final List<Draft> drafts) {
        final List<HirPattern> result = new ArrayList<>(drafts.size());
        for (final Draft draft : drafts) {
            result.add(this.pattern(draft));
        }
        return result;
    }

    /**
     * Rebuilds the patterns of the fields of a struct or a variant.
     *
     * @param draft the draft node
     * @return the field patterns in source order
     */
    @NotNull
    private List<HirPattern.FieldPattern> fieldPatterns(@NotNull final Draft draft) {
        final List<HirPattern.FieldPattern> result = new ArrayList<>(draft.fields.size());
        for (int index = 0; index < draft.fields.size(); index++) {
            result.add(new HirPattern.FieldPattern(draft.fields.get(index), this.pattern(draft.children.get(index))));
        }
        return result;
    }

    // ------------------------------------------------------------------------------------------ statements

    /**
     * Rebuilds an assignment to a part of a local.
     *
     * @param draft the draft statement
     * @return the typed statement
     */
    @NotNull
    private HirStmt update(@NotNull final Draft draft) {
        return new HirStmt.Update(Objects.requireNonNull(draft.local, "local"),
                this.steps(draft, draft.children.size() - 1), draft.binary, this.expression(draft.children.getLast()),
                draft.span);
    }

    /**
     * Rebuilds the steps from a local to the part that changes.
     *
     * @param draft the node whose first children are the steps
     * @param count the number of steps
     * @return the steps in order
     */
    @NotNull
    private List<HirStmt.Update.Step> steps(@NotNull final Draft draft, final int count) {
        final List<HirStmt.Update.Step> path = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            this.budget.step();
            final Draft step = draft.children.get(index);
            final CheckType type = this.inference.eliminate(step.type, step.span);
            path.add(step.kind == Draft.Kind.STEP_FIELD ? new HirStmt.Update.Step.Field(step.index, type)
                    : new HirStmt.Update.Step.Index(this.expression(step.children.getFirst()), type));
        }
        return path;
    }

    /**
     * Rebuilds a conditional.
     *
     * @param draft the draft node
     * @param type the resolved type
     * @return the typed conditional
     */
    @NotNull
    private HirExpr conditional(@NotNull final Draft draft, @NotNull final CheckType type) {
        final int count = draft.children.size();
        final int pairs = (draft.flag ? count - 1 : count) / 2;
        final List<HirExpr.If.Branch> branches = new ArrayList<>(pairs);
        for (int index = 0; index < pairs; index++) {
            branches.add(new HirExpr.If.Branch(this.expression(draft.children.get(2 * index)),
                    this.asBlock(draft.children.get(2 * index + 1))));
        }
        final HirExpr.Block otherwise = draft.flag ? this.asBlock(draft.children.get(count - 1)) : null;
        return new HirExpr.If(branches, otherwise, type, draft.span);
    }

    /**
     * Rebuilds a map literal.
     *
     * @param draft the draft node
     * @param type the resolved type
     * @return the typed map
     */
    @NotNull
    private HirExpr map(@NotNull final Draft draft, @NotNull final CheckType type) {
        final int count = draft.children.size() / 2;
        final List<HirExpr.MapOf.Entry> entries = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            entries.add(new HirExpr.MapOf.Entry(this.expression(draft.children.get(2 * index)),
                    this.expression(draft.children.get(2 * index + 1))));
        }
        return new HirExpr.MapOf(entries, type, draft.span);
    }

    /**
     * Rebuilds the field values of a struct literal or a variant.
     *
     * @param draft the draft node
     * @return the field values in source order
     */
    @NotNull
    private List<HirExpr.FieldValue> fieldValues(@NotNull final Draft draft) {
        final List<HirExpr.FieldValue> values = new ArrayList<>(draft.fields.size());
        for (int index = 0; index < draft.fields.size(); index++) {
            values.add(new HirExpr.FieldValue(draft.fields.get(index), this.expression(draft.children.get(index))));
        }
        return values;
    }

    /**
     * Rebuilds expressions in order.
     *
     * @param drafts the draft nodes
     * @return the typed nodes
     */
    @NotNull
    private List<HirExpr> expressions(@NotNull final List<Draft> drafts) {
        final List<HirExpr> result = new ArrayList<>(drafts.size());
        for (final Draft draft : drafts) {
            result.add(this.expression(draft));
        }
        return result;
    }

    /**
     * Finds the final value of a literal node.
     *
     * @param draft the draft node
     * @return the conformed or fixed value, or {@code null} for a poisoned literal
     */
    @Nullable
    private XiniValue valueOf(@NotNull final Draft draft) {
        final LiteralVariables.Obligation obligation = draft.obligation;
        if (obligation == null) {
            return draft.value;
        }
        return obligation.failed() ? null : obligation.conformed();
    }

    /**
     * Rebuilds a literal.
     *
     * @param draft the draft node
     * @param type the resolved type
     * @return the typed literal, or an error node when the literal was poisoned
     */
    @NotNull
    private HirExpr literal(@NotNull final Draft draft, @NotNull final CheckType type) {
        final XiniValue value = this.valueOf(draft);
        if (value == null || type.form() != CheckType.Form.ATOM || !value.type().equals(type.atom())) {
            return new HirExpr.Error(draft.span);
        }
        return new HirExpr.Literal(value, type, draft.span);
    }

    /**
     * Rebuilds a preprocessor symbol read.
     *
     * @param draft the draft node
     * @param type the resolved type
     * @return the typed symbol read, or an error node when the read was poisoned
     */
    @NotNull
    private HirExpr symbol(@NotNull final Draft draft, @NotNull final CheckType type) {
        final XiniValue value = this.valueOf(draft);
        if (value == null || type.form() != CheckType.Form.ATOM || !value.type().equals(type.atom())) {
            return new HirExpr.Error(draft.span);
        }
        return new HirExpr.Symbol(Objects.requireNonNull(draft.symbol, "symbol"), value, type, draft.span);
    }
}
