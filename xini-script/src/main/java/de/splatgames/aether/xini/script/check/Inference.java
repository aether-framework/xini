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

import de.splatgames.aether.nodes.analysis.unify.InferenceVar;
import de.splatgames.aether.nodes.analysis.unify.TableSnapshot;
import de.splatgames.aether.nodes.analysis.unify.UnificationTable;
import de.splatgames.aether.nodes.analysis.unify.Unifier;
import de.splatgames.aether.nodes.analysis.unify.UnifyResult;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.Conformance;
import de.splatgames.aether.xini.script.name.Repair;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeRules;
import de.splatgames.aether.xini.script.type.XiniTypeStructure;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Solves the types of one body: unification, literal adaptation and the coercion of a found type to an expected one.
 *
 * <p>The rules, in one place:
 * <ul>
 *   <li>a type that resolves to {@code never} or to the error type is accepted everywhere, silently;</li>
 *   <li>every other pair goes through the unifier, and each literal variable that it bound is then asked whether every
 *       literal it stands for conforms to the new type. A value that is merely out of range or inexact is accepted and
 *       reported at the literal at once; any other disagreement undoes the unification;</li>
 *   <li>the obligations and marks of a variable move to the root that replaced it;</li>
 *   <li>the open variables of a type that met a mistake are <b>poisoned</b>: they are never reported and end as the
 *       error type;</li>
 *   <li>a position without any clue, such as an empty list, gets a <b>site</b>: a variable that is reported once as
 *       {@code XINI2304} when the body ends and nothing solved it;</li>
 *   <li>every type that is constructed or handed out is tested against the structural limit, and {@code XINI2300} is
 *       reported once.</li>
 * </ul>
 * Nothing here throws for malformed input; a failed coercion reports through {@link CheckReports} and poisons the
 * draft node.
 *
 * <p>The instance is confined to the checker that owns it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Inference {

    /**
     * Title of the change that returns the value of the last statement.
     *
     * @since 0.2.0
     */
    private static final String RETURN_VALUE = "Return this value";
    /**
     * Title of the change that adds a {@code return} with a made-up value.
     *
     * @since 0.2.0
     */
    private static final String ADD_RETURN = "Add 'return' statement";
    /**
     * Tells which diagnostic a failed coercion reports.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Style {
        /**
         * {@code XINI2301}: expected and found type.
         */
        MISMATCH,
        /**
         * {@code XINI2301} for the value of a function that names no result type.
         *
         * @since 0.2.0
         */
        RESULT,
        /**
         * {@code XINI2313}: a boolean was required.
         */
        BOOLEAN,
        /**
         * {@code XINI2405}: the types of the tested value and of the pattern.
         */
        PATTERN,
        /**
         * {@code XINI2606}: the types of a written value and of the key.
         */
        WRITE,
        /**
         * {@code XINI2318}: the type of a check that gives no verdict.
         */
        CHECK
    }

    /**
     * Tells how a unification ended.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Outcome {
        /**
         * The types are one.
         */
        UNIFIED,
        /**
         * The types disagree, or would contain themselves.
         */
        MISMATCH,
        /**
         * The common type exceeds a limit of the unifier.
         */
        TOO_LARGE
    }

    /**
     * Position whose type only its use can tell.
     *
     * @param span its span
     * @param type the variable that stands for the type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Site(@NotNull Span span, @NotNull CheckType type) {
    }

    /**
     * Report sink.
     */
    @NotNull private final CheckReports reports;
    /**
     * Conversions between built-in types, for the help of a mismatch.
     *
     * @since 0.2.0
     */
    @NotNull private final Conversions conversions;
    /**
     * Unifier over the body's table.
     */
    @NotNull private final Unifier<CheckType> unifier;
    /**
     * Literal obligations.
     */
    @NotNull private final LiteralVariables literals;
    /**
     * Type renderer.
     */
    @NotNull private final TypeDisplay display;
    /**
     * Positions without a clue, in creation order.
     */
    @NotNull private final List<Site> sites = new ArrayList<>();
    /**
     * Indices of the roots reported as unsolved.
     */
    @NotNull private final Set<Integer> unsolved = new HashSet<>();
    /**
     * Whether {@code XINI2300} was reported.
     */
    private boolean tooLargeReported;

    /**
     * Span of the parameters of the function that is checked, or {@code null}.
     *
     * @since 0.2.0
     */
    @Nullable private Span resultPlace;

    /**
     * Creates the solver for one body.
     *
     * @param reports report sink
     * @param conversions conversions between built-in types
     * @param hidden tells whether the name of a built-in type means another type in the file
     * @throws NullPointerException if an argument is {@code null}
     */
    Inference(@NotNull final CheckReports reports, @NotNull final Conversions conversions,
              @NotNull final Predicate<? super String> hidden) {
        this.reports = Objects.requireNonNull(reports, "reports");
        this.conversions = Objects.requireNonNull(conversions, "conversions");
        final UnificationTable<CheckType> table = UnificationTable.create();
        this.unifier = Unifier.of(table, XiniTypeStructure.INSTANCE);
        this.literals = new LiteralVariables(this.unifier);
        this.display = new TypeDisplay(this.unifier, this.literals, hidden);
    }

    /**
     * Returns the literal obligations.
     *
     * @return the obligation store of this body
     */
    @NotNull
    LiteralVariables literals() {
        return this.literals;
    }

    /**
     * Returns the unifier.
     *
     * @return the unifier of this body
     */
    @NotNull
    Unifier<CheckType> unifier() {
        return this.unifier;
    }

    /**
     * Substitutes every bound variable of a type.
     *
     * @param type type that may hold variables
     * @return the type with bound variables replaced; unbound ones are canonical roots
     */
    @NotNull
    CheckType resolve(@NotNull final CheckType type) {
        return type.isResolved() ? type : this.unifier.resolve(type);
    }

    /**
     * Renders a type for a message.
     *
     * @param type type that may hold variables
     * @return its display name
     */
    @NotNull
    String show(@NotNull final CheckType type) {
        return this.display.of(type);
    }

    /**
     * Replaces everything unsolved by the error type, so that no variable leaves the checker, and a type beyond the
     * structural limit as well.
     *
     * @param type type that may hold variables
     * @param span span of the node that has the type
     * @return a type without variables
     */
    @NotNull
    CheckType eliminate(@NotNull final CheckType type, @NotNull final Span span) {
        final CheckType resolved = this.resolve(type);
        return resolved.isResolved() ? this.limited(resolved, span) : CheckType.ERROR;
    }

    /**
     * Tests a constructed type against the structural limit.
     *
     * @param type the constructed type
     * @param span span of the expression that constructs it
     * @return the type, or the error type when it is too large; {@code XINI2300} is reported once per body
     */
    @NotNull
    CheckType limited(@NotNull final CheckType type, @NotNull final Span span) {
        if (type.withinLimits()) {
            return type;
        }
        this.tooLarge(span);
        this.poison(type);
        return CheckType.ERROR;
    }

    /**
     * Gives a node the type {@code never} when one of its children never yields.
     *
     * @param node the node, whose children are all evaluated before it yields
     * @return the same node
     */
    @NotNull
    Draft strict(@NotNull final Draft node) {
        for (final Draft child : node.children) {
            if (this.resolve(child.type).form() == CheckType.Form.NEVER) {
                node.type = CheckType.NEVER;
                break;
            }
        }
        return node;
    }

    /**
     * Reports {@code XINI2300} unless it was reported for this body.
     *
     * @param span span of the offending expression
     */
    private void tooLarge(@NotNull final Span span) {
        if (!this.tooLargeReported) {
            this.tooLargeReported = true;
            this.reports.typeTooLarge(span);
        }
    }

    /**
     * Creates a variable for a position that says nothing about its own type.
     *
     * @param span span of the position
     * @return a type that holds a fresh variable, reported as {@code XINI2304} when it stays unsolved
     */
    @NotNull
    CheckType site(@NotNull final Span span) {
        final CheckType type = this.literals.fresh();
        this.site(span, type);
        return type;
    }

    /**
     * Records a position that stands for a type after the positions inside it, which are reported first when nothing
     * decides the type.
     *
     * @param span the span to report at
     * @param type the type
     */
    void site(@NotNull final Span span, @NotNull final CheckType type) {
        this.sites.add(new Site(span, type));
    }

    /**
     * Returns the positions created by {@link #site}.
     *
     * @return an unmodifiable copy in creation order
     */
    @NotNull
    List<Site> sites() {
        return List.copyOf(this.sites);
    }

    /**
     * Claims the report about the unsolved variables of a type.
     *
     * @param type type that may hold variables
     * @return whether the type holds an open variable that nothing was reported for; every open variable of the type
     *         counts as reported from now on
     */
    boolean claimUnsolved(@NotNull final CheckType type) {
        boolean claimed = false;
        for (final InferenceVar root : this.literals.open(type)) {
            if (!this.literals.isPoisoned(root)) {
                claimed |= this.unsolved.add(root.index());
            }
        }
        return claimed;
    }

    /**
     * Claims the report about a position whose type nothing decided.
     *
     * <p>A position is reported as a whole. An empty map leaves the types of its keys and of its values open; when one
     * of them was reported where it is used, or met another mistake, the other one adds nothing.
     *
     * @param site the position
     * @return whether the position is to be reported; its open variables count as reported from now on in any case
     */
    boolean claimUnsolved(@NotNull final Site site) {
        final CheckType type = this.resolve(site.type());
        boolean covered = type.hasError();
        for (final InferenceVar root : this.literals.open(type)) {
            covered |= this.literals.isPoisoned(root) || this.unsolved.contains(root.index());
        }
        return this.claimUnsolved(type) && !covered;
    }

    /**
     * Marks the open variables of a type that met a reported mistake.
     *
     * @param type type that may hold variables
     */
    void poison(@NotNull final CheckType type) {
        this.literals.poison(type);
    }

    /**
     * Reports whether a type is an open variable that met a reported mistake.
     *
     * @param type type to inspect
     * @return whether it is an open, poisoned variable
     */
    boolean isPoisoned(@NotNull final CheckType type) {
        final CheckType resolved = this.resolve(type);
        return resolved.form() == CheckType.Form.VARIABLE
                && this.literals.isPoisoned(Objects.requireNonNull(resolved.variable(), "variable"));
    }

    /**
     * Finds the type of an operand whose shape an operation needs now.
     *
     * <p>A literal variable takes its default and a poisoned variable the error type. Any other open variable is
     * reported as {@code XINI2304} at the operand.
     *
     * @param draft the operand
     * @return the resolved type, which is no variable
     */
    @NotNull
    CheckType known(@NotNull final Draft draft) {
        final CheckType type = this.resolve(draft.type);
        if (type.form() != CheckType.Form.VARIABLE) {
            return type;
        }
        final InferenceVar root = Objects.requireNonNull(type.variable(), "variable");
        if (!this.literals.isPoisoned(root) && this.literals.defaultType(type) == null) {
            if (draft.local == null) {
                this.reports.cannotInfer(draft.span, null, CheckReports.TYPE_IN_VARIABLE);
            } else {
                this.reports.cannotInfer(draft.span, draft.local.name(), CheckReports.TYPE_AT_DECLARATION);
            }
            this.literals.poison(type);
        }
        this.settle(root);
        return this.resolve(type);
    }

    /**
     * Finds the type that the call of a value yields.
     *
     * <p>The result of a closure whose body never ends stays open, so that a use as another function type can still
     * decide it. A call is the use that needs to know: a result that is still open then becomes {@code never}.
     *
     * @param result the result type of the called value
     * @return the result type, {@code never} when the call is known not to yield
     */
    @NotNull
    CheckType yielded(@NotNull final CheckType result) {
        final CheckType type = this.resolve(result);
        if (type.form() == CheckType.Form.VARIABLE && CheckType.NEVER.equals(this.literals.defaultType(type))) {
            this.settle(Objects.requireNonNull(type.variable(), "variable"));
        }
        return this.resolve(type);
    }

    /**
     * Gives the literal variables of a type their default types now.
     *
     * <p>A variable below a function type or marked as held stays open, because a later call may still decide it, and
     * so does a poisoned one.
     *
     * @param type type of a just-checked initialiser
     */
    void defaultNow(@NotNull final CheckType type) {
        final Set<CheckType> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        final ArrayDeque<CheckType> pending = new ArrayDeque<>();
        pending.add(this.resolve(type));
        while (!pending.isEmpty()) {
            final CheckType part = pending.removeLast();
            if (part.isResolved() || part.form() == CheckType.Form.FUNCTION || !visited.add(part)) {
                continue;
            }
            if (part.form() != CheckType.Form.VARIABLE) {
                pending.addAll(part.arguments());
                continue;
            }
            final InferenceVar root = Objects.requireNonNull(part.variable(), "variable");
            if (!this.literals.isPoisoned(root) && !this.literals.isHeld(root)) {
                this.settle(root);
            }
        }
    }

    /**
     * Gives every open literal variable its default type and every poisoned variable the error type, in creation
     * order.
     */
    void defaultAll() {
        for (final InferenceVar variable : this.literals.variables()) {
            this.settle(this.unifier.table().root(variable));
        }
    }

    /**
     * Binds an open root to the error type when it is poisoned and to its default type when it has one.
     *
     * @param root a root
     */
    private void settle(@NotNull final InferenceVar root) {
        final UnificationTable<CheckType> table = this.unifier.table();
        if (table.isBound(root)) {
            return;
        }
        final CheckType fallback = this.literals.isPoisoned(root) ? CheckType.ERROR
                : this.literals.defaultType(CheckType.variable(root));
        if (fallback != null) {
            table.bind(root, fallback);
        }
    }

    /**
     * Decides whether a variable may be bound to a type.
     *
     * <p>A variable without obligations accepts any type. Otherwise the type must be an atom and every obligation must
     * conform to it; a value that is out of range or not exact is admissible and reported by {@link #commit}.
     *
     * @param obligations the obligations of the variable
     * @param type the resolved type
     * @return whether the variable may stand for the type
     */
    private static boolean admissible(@NotNull final List<LiteralVariables.Obligation> obligations,
                                      @NotNull final CheckType type) {
        for (final LiteralVariables.Obligation obligation : obligations) {
            if (type.form() != CheckType.Form.ATOM) {
                return false;
            }
            if (obligation.failed()) {
                continue;
            }
            final Conformance conformed = LiteralTyping.conformNumber(obligation.value(), type);
            if (conformed == null || (conformed.outcome() != Conformance.Outcome.CONFORMS
                    && conformed.outcome() != Conformance.Outcome.OUT_OF_RANGE
                    && conformed.outcome() != Conformance.Outcome.NOT_EXACT)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports the literals that the type of their variable cannot hold, as {@code XINI2303}.
     *
     * @param obligations admissible obligations
     * @param type the resolved type their variable was bound to
     */
    private void commit(@NotNull final List<LiteralVariables.Obligation> obligations, @NotNull final CheckType type) {
        for (final LiteralVariables.Obligation obligation : obligations) {
            if (obligation.failed()) {
                continue;
            }
            final Conformance conformed = LiteralTyping.conformNumber(obligation.value(), type);
            if (conformed != null && conformed.outcome() != Conformance.Outcome.CONFORMS) {
                this.reports.literalDoesNotFit(obligation.span(), obligation.text(), this.show(type));
                obligation.fail();
            }
        }
    }

    /**
     * Makes two types one, as far as the literals behind their variables allow it.
     *
     * @param expected resolved expected type
     * @param found resolved found type
     * @return how it ended; unless it is {@link Outcome#UNIFIED}, nothing changed
     */
    @NotNull
    private Outcome unify(@NotNull final CheckType expected, @NotNull final CheckType found) {
        return this.unify(expected, found, true);
    }

    /**
     * Makes two types one, or only finds out whether that is possible.
     *
     * @param expected resolved expected type
     * @param found resolved found type
     * @param commit whether a success is kept; otherwise nothing changes in any case
     * @return how it ended
     */
    @NotNull
    private Outcome unify(@NotNull final CheckType expected, @NotNull final CheckType found, final boolean commit) {
        final List<InferenceVar> roots = new ArrayList<>(this.literals.open(expected));
        roots.addAll(this.literals.open(found));
        final UnificationTable<CheckType> table = this.unifier.table();
        final TableSnapshot snapshot = table.snapshot();
        final UnifyResult<CheckType> result = this.unifier.unify(expected, found);
        if (!result.isUnified()) {
            table.rollbackTo(snapshot);
            return result instanceof UnifyResult.TooLarge<CheckType> ? Outcome.TOO_LARGE : Outcome.MISMATCH;
        }
        for (final InferenceVar root : roots) {
            final CheckType bound = this.unifier.resolve(CheckType.variable(root));
            if (bound.form() != CheckType.Form.VARIABLE && !admissible(this.literals.owned(root), bound)) {
                table.rollbackTo(snapshot);
                return Outcome.MISMATCH;
            }
        }
        if (!commit) {
            table.rollbackTo(snapshot);
            return Outcome.UNIFIED;
        }
        table.commit(snapshot);
        for (final InferenceVar root : roots) {
            final CheckType bound = this.unifier.resolve(CheckType.variable(root));
            if (bound.form() == CheckType.Form.VARIABLE) {
                this.literals.move(root, Objects.requireNonNull(bound.variable(), "variable"));
                continue;
            }
            this.commit(this.literals.owned(root), bound);
            if (this.literals.isPoisoned(root)) {
                this.literals.poison(bound);
            }
            if (this.literals.isHeld(root)) {
                this.literals.hold(bound);
            }
        }
        return Outcome.UNIFIED;
    }

    /**
     * Makes two resolved types one, binding literal variables where the literals allow it.
     *
     * @param first first resolved type
     * @param second second resolved type
     * @return the common type, or {@code null} when the two do not mix; nothing is reported in that case
     */
    @Nullable
    CheckType unifyOperands(@NotNull final CheckType first, @NotNull final CheckType second) {
        return this.unify(first, second) == Outcome.UNIFIED ? this.resolve(first) : null;
    }

    /**
     * Makes two operand types one and reports a pair whose common type is beyond the limits.
     *
     * @param first first resolved type
     * @param second second resolved type
     * @param span the span of the operation
     * @return the common type; {@code null} when the two do not mix, nothing is reported then; the error type after
     *         the report of a type that is too large
     */
    @Nullable
    CheckType unifyOperands(@NotNull final CheckType first, @NotNull final CheckType second,
                            @NotNull final Span span) {
        final Outcome outcome = this.unify(first, second);
        if (outcome == Outcome.TOO_LARGE) {
            this.tooLarge(span);
            return CheckType.ERROR;
        }
        return outcome == Outcome.UNIFIED ? this.resolve(first) : null;
    }

    /**
     * Checks that a draft node can stand where a type is expected.
     *
     * <p>On failure a diagnostic is reported according to {@code style} and the node's type becomes the error type, so
     * an enclosing coercion stays silent. The open variables of both types are then poisoned, and also when one of the
     * types has an error already.
     *
     * @param draft the node
     * @param expected the expected type
     * @param style which diagnostic a failure reports
     * @return whether the node fits
     */
    boolean coerce(@NotNull final Draft draft, @NotNull final CheckType expected, @NotNull final Style style) {
        return this.coerce(draft, expected, style, null);
    }

    /**
     * Checks that a written value has the type of the key, and reports {@code XINI2606} if not.
     *
     * @param draft the value
     * @param expected the type of the key
     * @param path path of the key
     * @return whether the value fits
     */
    boolean coerceWritten(@NotNull final Draft draft, @NotNull final CheckType expected,
                          @NotNull final XiniPath path) {
        return this.coerce(draft, expected, Style.WRITE, path);
    }

    /**
     * Checks that a draft node can stand where a type is expected, with the key that receives it.
     *
     * @param draft the node
     * @param expected the expected type
     * @param style which diagnostic a failure reports
     * @param path path of the written key for {@link Style#WRITE}, otherwise {@code null}
     * @return whether the node fits
     */
    private boolean coerce(@NotNull final Draft draft, @NotNull final CheckType expected, @NotNull final Style style,
                           @Nullable final XiniPath path) {
        final CheckType found = this.resolve(draft.type);
        final CheckType wanted = this.resolve(expected);
        if (found.form() == CheckType.Form.NEVER) {
            return true;
        }
        final Outcome outcome = found.hasError() || wanted.hasError() ? null : this.unify(wanted, found);
        if (outcome == Outcome.UNIFIED) {
            return true;
        }
        if (outcome == Outcome.TOO_LARGE) {
            this.tooLarge(draft.span);
        } else if (outcome == Outcome.MISMATCH) {
            this.mismatched(draft.valueSource(), found, wanted, style, path);
        }
        this.poison(found);
        this.poison(wanted);
        if (outcome != null) {
            draft.type = CheckType.ERROR;
        }
        return outcome == null;
    }

    /**
     * Reports a value of the wrong type at the smallest part that is wrong: the value that a block passes on, or the
     * closing brace of a block that ends without one. A block whose brace is not written was reported by the parser.
     *
     * @param value the node that gives the value
     * @param found its resolved type
     * @param wanted the resolved expected type
     * @param style which diagnostic the failure reports
     * @param path path of the written key for {@link Style#WRITE}, otherwise {@code null}
     * @since 0.2.0
     */
    private void mismatched(@NotNull final Draft value, @NotNull final CheckType found,
                            @NotNull final CheckType wanted, @NotNull final Style style,
                            @Nullable final XiniPath path) {
        final boolean empty = value.kind == Draft.Kind.BLOCK && !value.flag;
        final Span span = empty ? value.closing : value.span;
        if (span == null) {
            return;
        }
        if (empty && value.result) {
            this.reports.missingReturn(span, this.show(wanted), this.returns(value, span, wanted));
        } else if (style == Style.BOOLEAN) {
            this.reports.expectedBoolean(span, this.show(found), comparisonHelp(this.defaulted(found)));
        } else if (style == Style.PATTERN) {
            this.reports.patternType(span, this.show(wanted), this.show(found));
        } else if (style == Style.CHECK) {
            this.reports.checkResult(span, this.show(found));
        } else {
            final Repair repair = this.repair(value, found, wanted, style);
            if (style == Style.WRITE && path != null) {
                this.reports.writtenType(span, path, this.show(wanted), this.show(found), repair);
            } else {
                this.reports.mismatch(span, this.show(wanted), this.show(found), repair,
                        CheckReports.declarations(wanted, found));
            }
        }
    }

    /**
     * Returns the changes that give a body its result: returning the value of the last statement if it fits, and a
     * {@code return} with a value made up for the type, which the author types over.
     *
     * @param block the block without a value
     * @param closing span of its closing brace
     * @param wanted the result type
     * @return the changes, each inserting one text
     * @since 0.2.0
     */
    @NotNull
    private List<Suggestion> returns(@NotNull final Draft block, @NotNull final Span closing,
                                     @NotNull final CheckType wanted) {
        final List<Suggestion> fixes = new ArrayList<>(2);
        final Draft last = block.children.isEmpty() ? null : block.children.getLast();
        if (last != null && last.kind == Draft.Kind.EXPR) {
            final CheckType type = this.resolve(last.children.getFirst().type);
            if (type.form() != CheckType.Form.UNIT && type.form() != CheckType.Form.NEVER && !type.hasError()
                    && this.probe(wanted, type)) {
                fixes.add(TextFixes.likely(RETURN_VALUE,
                        TextEdit.insert(last.span.unit(), last.span.start(), "return ")));
            }
        }
        final String value = BlockValues.placeholder(wanted);
        if (block.library || !value.equals("None") && !value.equals(BlockValues.UNWRITTEN)) {
            fixes.add(TextFixes.likely(ADD_RETURN,
                    TextEdit.insert(closing.unit(), closing.start(), "return " + value + "; ")));
        }
        return fixes;
    }

    /**
     * Finds how a value of the wrong type is written correctly.
     *
     * @param value the value
     * @param found its resolved type
     * @param wanted the resolved expected type
     * @param style which diagnostic the failure reports
     * @return the help and the change, or {@code null} when none would be accepted or shown
     * @since 0.2.0
     */
    @Nullable
    private Repair repair(@NotNull final Draft value, @NotNull final CheckType found,
                                @NotNull final CheckType wanted, @NotNull final Style style) {
        if (wanted.form() == CheckType.Form.OPTIONAL && this.probe(wanted.arguments().getFirst(), found)) {
            return new Repair("write `Some(..)` around the value");
        }
        if (!this.reports.showsHelp()) {
            return null;
        }
        if (style == Style.RESULT) {
            return this.isResultType(found) ? this.resultType(this.show(found)) : null;
        }
        final CheckType from = this.defaulted(found);
        // a number written into the script is corrected there and not converted
        if (from == null || found.form() == CheckType.Form.VARIABLE && !wanted.equals(CheckType.STRING)) {
            return null;
        }
        // a text written into the script would have to be another text, not be read as a value
        if (value.kind == Draft.Kind.LITERAL && from.equals(CheckType.STRING)) {
            return null;
        }
        final String shown = this.show(wanted);
        final String call = this.conversions.call(from, wanted, shown);
        return Repair.of(this.conversions.mismatchHelp(from, wanted, shown, value.postfix),
                call == null ? null : converted(value, call, from.equals(CheckType.INT)
                        && wanted.equals(CheckType.LONG)));
    }

    /**
     * Builds the change that converts a value.
     *
     * @param value the value
     * @param call the call that converts it
     * @param exact whether the call keeps every value
     * @return the change, or {@code null} where no call can be written
     * @since 0.2.0
     */
    @Nullable
    private static Suggestion converted(@NotNull final Draft value, @NotNull final String call, final boolean exact) {
        final Span span = value.written;
        if (span == null || value.postfix == Draft.Postfix.NONE) {
            return null;
        }
        final boolean direct = value.postfix == Draft.Postfix.DIRECT;
        final TextEdit behind = TextEdit.insert(span.unit(), span.end(), (direct ? "" : ")") + call);
        final TextEdit[] edits = direct ? new TextEdit[] {behind}
                : new TextEdit[] {TextEdit.insert(span.unit(), span.start(), "("), behind};
        final String title = "Convert with `" + call + "`";
        return exact ? TextFixes.certain(title, edits) : TextFixes.likely(title, edits);
    }

    /**
     * Offers to write the result type of a function.
     *
     * @param shown the type as a message shows it
     * @return the help, with the change if the place is known and the type is not shortened
     * @since 0.2.0
     */
    @NotNull
    private Repair resultType(@NotNull final String shown) {
        final String help = "add the result type: `-> " + shown + "`";
        final Span place = this.resultPlace;
        return place == null || shown.contains("...") ? new Repair(help)
                : new Repair(help, TextFixes.likely("Add result type `-> " + shown + "`",
                TextEdit.insert(place.unit(), place.end(), " -> " + shown)));
    }

    /**
     * Tells where the function that is checked can name its result type.
     *
     * @param parameters the span of its parameter list, or {@code null}
     * @since 0.2.0
     */
    void resultBehind(@Nullable final Span parameters) {
        this.resultPlace = parameters;
    }

    /**
     * Finds how a number is made a condition.
     *
     * @param type the type of the condition, or {@code null} when it is open
     * @return the help, or {@code null} for a type that is no number
     * @since 0.2.0
     */
    @Nullable
    private static String comparisonHelp(@Nullable final CheckType type) {
        if (type == null) {
            return null;
        }
        // `!=` between floating-point values is a mistake of its own
        return TypeRules.isInteger(type) ? "write a comparison, for example `a != 0`"
                : TypeRules.isFloat(type) ? "write a comparison, for example `a > 0`" : null;
    }

    /**
     * Gives an open type the one that its literals take when nothing else decides.
     *
     * @param type a resolved type
     * @return the type, or {@code null} when an open type has no literals
     * @since 0.2.0
     */
    @Nullable
    private CheckType defaulted(@NotNull final CheckType type) {
        return type.form() == CheckType.Form.VARIABLE ? this.literals.defaultType(type) : type;
    }

    /**
     * Returns the type that a local has when nothing else decides it.
     *
     * @param type the type of the local
     * @return the resolved type, or {@code null} if it is open and has no literals
     * @since 0.2.0
     */
    @Nullable
    CheckType wanted(@NotNull final CheckType type) {
        return this.defaulted(this.resolve(type));
    }

    /**
     * Tells whether a value could be assigned to a place, without deciding any type.
     *
     * @param wanted the type of the place, or {@code null} if it is not known
     * @param value the type of the value
     * @return {@code true} if the value fits
     * @since 0.2.0
     */
    boolean accepts(@Nullable final CheckType wanted, @NotNull final CheckType value) {
        return wanted != null && this.probe(this.resolve(wanted), this.resolve(value));
    }

    /**
     * Reports whether a type can be written as the result of a function by the name that a message shows.
     *
     * <p>That is certain for the built-in types and what is composed of them; a declared type may need an import.
     *
     * @param type a resolved type
     * @return {@code true} if every part of the type is built in and known
     * @since 0.2.0
     */
    private boolean isResultType(@NotNull final CheckType type) {
        final ArrayDeque<CheckType> open = new ArrayDeque<>();
        open.push(type);
        while (!open.isEmpty()) {
            final CheckType part = this.defaulted(open.pop());
            if (part == null) {
                return false;
            }
            switch (part.form()) {
                case ATOM -> {
                    if (!TypeRules.isDisplayable(part) || UnitOperators.baseUnit(part) != null) {
                        return false;
                    }
                }
                case OPTIONAL, LIST, MAP, TUPLE, RESULT -> part.arguments().forEach(open::push);
                default -> {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Tells whether two types could become one, without making them one.
     *
     * @param expected resolved expected type
     * @param found resolved found type
     * @return whether the pair unifies and the literals behind its variables allow the result
     */
    private boolean probe(@NotNull final CheckType expected, @NotNull final CheckType found) {
        return this.unify(expected, found, false) == Outcome.UNIFIED;
    }
}
