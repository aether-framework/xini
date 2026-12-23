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

import de.splatgames.aether.nodes.analysis.unify.Expectation;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.syntax.view.script.expression.BlockExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.BreakExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ClosureExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ClosureParamView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ForExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.LoopExprView;
import de.splatgames.aether.xini.syntax.view.script.pattern.PatternView;
import de.splatgames.aether.xini.syntax.view.script.expression.RangeExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ReturnExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.TryExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.WhileExprView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Types the forms that depend on the surrounding body or loop: closures, calls of values, loops, {@code return},
 * {@code break}, {@code continue} and {@code ?}.
 *
 * <p>The state is a stack of bodies, the outermost first a function, a method, a computed value or a check, and above
 * it one entry for every open closure. Each body keeps its own loops, so a {@code return} or a {@code ?} in a closure
 * belongs to the closure, and a {@code break} in a closure never reaches a loop around the closure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FlowTyping {

    /**
     * Names what a body is.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Owner {
        /**
         * A function, a method or a closure: it can return.
         */
        FUNCTION,
        /**
         * The value of a key.
         */
        VALUE,
        /**
         * A check.
         */
        CHECK
    }

    /**
     * One body that is being checked.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Body {
        /**
         * What the body is.
         */
        @NotNull private final Owner owner;
        /**
         * Type the body yields; not used for a value or a check, whose type is known at the end.
         */
        @NotNull private final CheckType result;
        /**
         * Open loops, innermost first.
         */
        @NotNull private final ArrayDeque<Loop> loops = new ArrayDeque<>();
        /**
         * Nodes of {@code ?} that wait for the type of a value or a check.
         */
        @NotNull private final List<Draft> pending = new ArrayList<>();
        /**
         * Whether a {@code return} or a {@code ?} leaves the body with a result.
         */
        private boolean left;

        /**
         * Creates a body without loops.
         *
         * @param owner what the body is
         * @param result the type it yields
         */
        private Body(@NotNull final Owner owner, @NotNull final CheckType result) {
            this.owner = owner;
            this.result = result;
        }
    }

    /**
     * One open loop.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Loop {
        /**
         * Type of the values that {@code break} carries, or {@code null} for a loop that yields nothing.
         */
        @Nullable private final CheckType target;
        /**
         * Whether a {@code break} leaves the loop.
         */
        private boolean broken;

        /**
         * Creates a loop that nothing leaves yet.
         *
         * @param target type of the values of {@code break}, or {@code null}
         */
        private Loop(@Nullable final CheckType target) {
            this.target = target;
        }
    }

    /**
     * Checker that types the parts.
     */
    @NotNull private final TypeChecker checker;
    /**
     * Environment, for the annotations of closures.
     */
    @NotNull private final CheckEnvironment environment;
    /**
     * Report sink.
     */
    @NotNull private final CheckReports reports;
    /**
     * Type solver.
     */
    @NotNull private final Inference inference;
    /**
     * Visible locals.
     */
    @NotNull private final LocalScopes scopes;
    /**
     * Checks that wait for the literal variables.
     */
    @NotNull private final List<Deferred> deferred;
    /**
     * Bodies that are being checked, innermost first.
     */
    @NotNull private final ArrayDeque<Body> bodies = new ArrayDeque<>();

    /**
     * Stores the collaborators.
     *
     * @param checker checker that types the parts
     * @param environment environment of the file
     * @param reports report sink
     * @param inference type solver
     * @param scopes visible locals
     * @param deferred checks that wait for the literal variables
     * @throws NullPointerException if an argument is {@code null}
     */
    FlowTyping(@NotNull final TypeChecker checker, @NotNull final CheckEnvironment environment,
               @NotNull final CheckReports reports, @NotNull final Inference inference,
               @NotNull final LocalScopes scopes, @NotNull final List<Deferred> deferred) {
        this.checker = Objects.requireNonNull(checker, "checker");
        this.environment = Objects.requireNonNull(environment, "environment");
        this.reports = Objects.requireNonNull(reports, "reports");
        this.inference = Objects.requireNonNull(inference, "inference");
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.deferred = Objects.requireNonNull(deferred, "deferred");
    }

    /**
     * Starts the outermost body.
     *
     * @param owner what the body is
     * @param result the type a function yields; ignored for a value and a check
     */
    void begin(@NotNull final Owner owner, @NotNull final CheckType result) {
        this.bodies.push(new Body(owner, result));
    }

    /**
     * Reports whether a closure is open.
     *
     * @return {@code true} inside a closure of the outermost body
     */
    boolean isInClosure() {
        return this.bodies.size() > 1;
    }

    /**
     * Returns the innermost body.
     *
     * @return the body
     */
    @NotNull
    private Body body() {
        return Objects.requireNonNull(this.bodies.peek(), "body");
    }

    // ---------------------------------------------------------------------------------------------- closures

    /**
     * Types a closure.
     *
     * <p>A parameter takes its annotation, otherwise the type an expected function type of the same arity gives it,
     * otherwise an open type that the uses in the body and the calls decide. The same holds for the result. An open
     * parameter takes part in the body without being fixed there: no literal makes it an {@code int} early. The result
     * of a body that never ends stays open as well, so that the closure fits a function type with any result; it
     * becomes {@code never} when the closure is called or the body around it ends and nothing else has decided it.
     *
     * @param view the closure
     * @param span its span
     * @param expected the expectation that flows in
     * @return the draft node, or poison for a type beyond the limits
     */
    @NotNull
    Draft closure(@NotNull final ClosureExprView view, @NotNull final Span span,
                  @NotNull final Expectation<CheckType> expected) {
        final CheckType wanted = expected instanceof final Expectation.Check<CheckType> check
                ? this.inference.resolve(check.expected()) : null;
        final List<ClosureParamView> parameters = view.parameters();
        final List<CheckType> given = wanted != null && wanted.form() == CheckType.Form.FUNCTION
                && wanted.arguments().size() == parameters.size() + 1 ? wanted.arguments() : null;
        final LocalScopes.Frame frame = this.scopes.openClosure();
        final List<CheckType> types = new ArrayList<>(parameters.size());
        final List<LocalScopes.Binding> hidden = new ArrayList<>(parameters.size());
        for (int index = 0; index < parameters.size(); index++) {
            this.environment.budget().step();
            final ClosureParamView parameter = parameters.get(index);
            final CheckType type;
            if (parameter.type() != null) {
                type = this.checker.annotation(parameter.type());
            } else if (given != null) {
                type = given.get(index);
            } else if (wanted != null && wanted.hasError()) {
                type = CheckType.ERROR;
            } else {
                type = this.inference.literals().fresh();
                this.inference.literals().hold(type);
            }
            types.add(type);
            hidden.add(this.parameter(parameter, type));
        }
        final List<Draft> leading = new ArrayList<>(0);
        for (int index = 0; index < parameters.size(); index++) {
            // the parameters come first among the locals, so the names inside patterns wait for all of them
            final PatternView pattern = parameters.get(index).pattern();
            if (pattern != null && PatternTyping.isComposite(pattern)) {
                leading.add(this.checker.patterns().leading(pattern, types.get(index), true,
                        this.checker.paths().read(hidden.get(index), pattern.syntax().span())));
            }
        }
        final boolean inferred = view.returnType() == null && given == null;
        final CheckType result;
        if (view.returnType() != null) {
            result = this.checker.annotation(view.returnType());
        } else {
            result = given != null ? given.getLast() : this.inference.site("closure result", span);
        }
        final Body body = new Body(Owner.FUNCTION, result);
        this.bodies.push(body);
        final ExprView bodyView = view.body();
        final Draft value = this.closureBody(bodyView, result, leading, span);
        this.bodies.pop();
        this.scopes.closeClosure();
        if (inferred && this.isNever(value) && !body.left) {
            this.inference.literals().diverge(result);
        } else if (bodyView == null) {
            this.inference.poison(result);
        }
        final CheckType type = this.inference.limited(
                this.inference.resolve(CheckType.functionOf(types, result)), span);
        final Draft node = Draft.with(Draft.Kind.CLOSURE, span, type, value);
        node.frame = frame;
        return node;
    }

    /**
     * Types the body of a closure, behind the statements that take its parameters apart.
     *
     * @param view the body, or {@code null} for malformed syntax
     * @param result the type it has to yield
     * @param leading the statements, usually none
     * @param span the span of the closure
     * @return the body, or a block that holds the statements and the body
     */
    @NotNull
    private Draft closureBody(@Nullable final ExprView view, @NotNull final CheckType result,
                              @NotNull final List<Draft> leading, @NotNull final Span span) {
        if (view == null) {
            return Draft.error(span);
        }
        if (leading.isEmpty()) {
            return this.checker.check(view, result, Inference.Style.MISMATCH);
        }
        final Draft body;
        // the block around the body is one level of the tree
        if (this.checker.enter(span)) {
            try {
                body = this.checker.check(view, result, Inference.Style.MISMATCH);
            } finally {
                this.checker.leave();
            }
        } else {
            body = Draft.error(span);
            this.inference.poison(result);
        }
        final Draft block = Draft.of(Draft.Kind.BLOCK, body.span, body.type);
        block.children.addAll(leading);
        block.children.add(body);
        block.flag = true;
        return block;
    }

    /**
     * Declares one parameter of a closure.
     *
     * @param view the parameter
     * @param type its type
     * @return the local, which no name reaches for a pattern and after a report
     */
    @NotNull
    private LocalScopes.Binding parameter(@NotNull final ClosureParamView view, @NotNull final CheckType type) {
        final PatternView pattern = view.pattern();
        final SyntaxToken token = PatternTyping.plainName(pattern);
        if (token == null) {
            if (pattern == null) {
                this.inference.poison(type);
            }
            return this.scopes.declareHidden(type, view.syntax().span(), true);
        }
        final String name = ScriptIdentifiers.normalize(token.text());
        final LocalScopes.Binding previous = this.scopes.findInBlock(name);
        if (previous != null) {
            this.reports.duplicate(token.span(), name, previous.span());
            return this.scopes.declareHidden(type, token.span(), true);
        }
        return this.scopes.declare(name, type, false, token.span(), true);
    }

    /**
     * Types the call of a value.
     *
     * @param callee the checked callee
     * @param name the name of the callee for reports
     * @param arguments the arguments
     * @param span the span of the call
     * @return the draft node, or poison after a report
     */
    @NotNull
    Draft callValue(@NotNull final Draft callee, @NotNull final String name, @NotNull final List<ExprView> arguments,
                    @NotNull final Span span) {
        final CheckType type = this.inference.known(callee);
        final Draft node = Draft.with(Draft.Kind.CALL_VALUE, span, CheckType.ERROR, callee);
        if (type.form() == CheckType.Form.FUNCTION) {
            node.type = this.inference.yielded(type.arguments().getLast());
            final CaretRecorder caret = this.checker.caret();
            if (caret != null) {
                caret.callee(span, callee.target instanceof final ConfigurationTarget.Key key
                        ? new CaretTypes.Callee.Key(key, type) : new CaretTypes.Callee.Value(name, type));
            }
            return this.checker.arguments(node, name, type.arguments().subList(0, type.arguments().size() - 1),
                    arguments) ? node : Draft.error(span);
        }
        if (type.form() == CheckType.Form.NEVER) {
            for (final ExprView argument : arguments) {
                node.children.add(this.checker.infer(argument));
            }
            return this.inference.strict(node);
        }
        this.checker.inferAll(arguments, 0);
        if (!type.hasError()) {
            this.reports.notCallable(callee.span, this.inference.show(type));
            this.inference.poison(type);
        }
        return Draft.error(span);
    }

    /**
     * Types a {@code return}.
     *
     * @param view the return expression
     * @param span its span
     * @return a node of type {@code never}; poison outside a function
     */
    @NotNull
    Draft returned(@NotNull final ReturnExprView view, @NotNull final Span span) {
        final ExprView value = view.value();
        final Body body = this.body();
        if (body.owner != Owner.FUNCTION) {
            if (value != null) {
                this.checker.infer(value);
            }
            return Draft.error(span);
        }
        final Draft node = Draft.of(Draft.Kind.RETURN, span, CheckType.NEVER);
        if (value == null) {
            this.inference.coerce(Draft.of(Draft.Kind.UNIT, span, CheckType.UNIT), body.result,
                    Inference.Style.MISMATCH);
            body.left = true;
            return node;
        }
        final Draft checked = this.checker.check(value, body.result, Inference.Style.MISMATCH);
        node.children.add(checked);
        body.left |= !this.isNever(checked);
        return node;
    }

    /**
     * Reports whether a node never yields a value.
     *
     * @param draft the node
     * @return {@code true} for the type {@code never}
     */
    private boolean isNever(@NotNull final Draft draft) {
        return this.inference.resolve(draft.type).form() == CheckType.Form.NEVER;
    }

    // ------------------------------------------------------------------------------------------------- loops

    /**
     * Types a {@code loop}.
     *
     * <p>The values of all {@code break} expressions have one type, which is the type of the loop. A loop that no
     * {@code break} leaves is {@code never}.
     *
     * @param view the loop
     * @param span its span
     * @param expected the expectation that flows in
     * @return the draft node
     */
    @NotNull
    Draft loop(@NotNull final LoopExprView view, @NotNull final Span span,
               @NotNull final Expectation<CheckType> expected) {
        final CheckType target = expected instanceof final Expectation.Check<CheckType> check ? check.expected()
                : this.inference.literals().fresh();
        final Loop loop = new Loop(target);
        final Draft body = this.round(view.body(), loop, span);
        final CheckType type;
        if (!loop.broken) {
            type = CheckType.NEVER;
        } else {
            type = this.inference.isPoisoned(target) ? CheckType.ERROR : target;
        }
        return Draft.with(Draft.Kind.LOOP, span, type, body);
    }

    /**
     * Types the repeated block of a loop.
     *
     * @param view the block, or {@code null} for malformed syntax
     * @param loop the loop
     * @param span the span of the loop
     * @return the checked block
     */
    @NotNull
    private Draft round(@Nullable final BlockExprView view, @NotNull final Loop loop, @NotNull final Span span) {
        if (view == null) {
            return Draft.error(span);
        }
        final Body body = this.body();
        body.loops.push(loop);
        final Draft checked = this.checker.check(view, CheckType.UNIT, Inference.Style.MISMATCH);
        body.loops.pop();
        return checked;
    }

    /**
     * Types a {@code while}.
     *
     * @param view the loop
     * @param span its span
     * @return the draft node
     */
    @NotNull
    Draft whileLoop(@NotNull final WhileExprView view, @NotNull final Span span) {
        final Draft node = Draft.of(Draft.Kind.WHILE, span, CheckType.UNIT);
        this.scopes.open();
        node.children.add(this.checker.condition(view.letCondition(), view.condition(), view.body(), span));
        node.children.add(this.round(view.body(), new Loop(null), span));
        this.scopes.close();
        return node;
    }

    /**
     * Types a {@code for} over a list, a map or a range.
     *
     * @param view the loop
     * @param span its span
     * @return the draft node
     */
    @NotNull
    Draft forLoop(@NotNull final ForExprView view, @NotNull final Span span) {
        final RangeExprView range = view.rangeExpression();
        final Draft node;
        final CheckType element;
        if (range != null) {
            node = Draft.of(Draft.Kind.FOR_RANGE, span, CheckType.UNIT);
            node.flag = range.isInclusive();
            element = this.range(range, node);
        } else {
            node = Draft.of(Draft.Kind.FOR_EACH, span, CheckType.UNIT);
            final ExprView iterable = view.iterable();
            final Draft value = iterable == null ? Draft.error(span) : this.checker.infer(iterable);
            node.children.add(value);
            element = this.element(value);
            node.element = element;
        }
        this.scopes.open();
        final PatternView pattern = view.pattern();
        final SyntaxToken token = PatternTyping.plainName(pattern);
        Draft leading = null;
        if (pattern != null && PatternTyping.isComposite(pattern)) {
            final LocalScopes.Binding hidden = this.scopes.declareHidden(element, pattern.syntax().span(), false);
            node.local = hidden.id();
            leading = this.checker.patterns().leading(pattern, element, false,
                    this.checker.paths().read(hidden, pattern.syntax().span()));
        } else if (token != null) {
            node.local = this.scopes.declare(ScriptIdentifiers.normalize(token.text()), element, false, token.span(),
                    false).id();
        }
        final Draft body = this.round(view.body(), new Loop(null), span);
        if (leading != null && body.kind == Draft.Kind.BLOCK) {
            body.children.addFirst(leading);
        }
        node.children.add(body);
        this.scopes.close();
        return node;
    }

    /**
     * Finds the type of the elements of an iterated value.
     *
     * @param value the checked value
     * @return the element type, or the error type after a report
     */
    @NotNull
    private CheckType element(@NotNull final Draft value) {
        final CheckType type = this.inference.known(value);
        return switch (type.form()) {
            case LIST -> type.arguments().getFirst();
            case MAP -> this.inference.limited(CheckType.tupleOf(type.arguments()), value.span);
            case NEVER, ERROR -> type;
            default -> {
                if (!type.hasError()) {
                    this.reports.operatorNotDefined(value.span, "for", this.inference.show(type), null);
                }
                this.inference.poison(type);
                yield CheckType.ERROR;
            }
        };
    }

    /**
     * Types the ends of a range and adds them to the node.
     *
     * @param view the range
     * @param node the node of the loop
     * @return the type of the values
     */
    @NotNull
    private CheckType range(@NotNull final RangeExprView view, @NotNull final Draft node) {
        final Span span = view.syntax().span();
        final Draft start = view.start() == null ? Draft.error(span) : this.checker.infer(view.start());
        final Draft end = view.end() == null ? Draft.error(span) : this.checker.infer(view.end());
        node.children.add(start);
        node.children.add(end);
        final CheckType type = this.isNever(start) ? end.type : start.type;
        if (!this.inference.coerce(end, type, Inference.Style.MISMATCH)) {
            return CheckType.ERROR;
        }
        this.deferred.add(new Deferred(Deferred.Kind.RANGE, null, null, type, span));
        return type;
    }

    /**
     * Types a {@code break}.
     *
     * @param view the break expression
     * @param span its span
     * @return a node of type {@code never}; poison outside a loop and for a value that the loop cannot take
     */
    @NotNull
    Draft broken(@NotNull final BreakExprView view, @NotNull final Span span) {
        final ExprView value = view.value();
        final Loop loop = this.body().loops.peek();
        if (loop == null || (loop.target == null && value != null)) {
            if (value != null) {
                this.checker.infer(value);
            }
            return Draft.error(span);
        }
        final Draft node = Draft.of(Draft.Kind.BREAK, span, CheckType.NEVER);
        if (value != null) {
            final Draft checked = this.checker.check(value, Objects.requireNonNull(loop.target, "target"),
                    Inference.Style.MISMATCH);
            node.children.add(checked);
            loop.broken |= !this.isNever(checked);
            return node;
        }
        loop.broken = true;
        if (loop.target != null) {
            this.inference.coerce(Draft.of(Draft.Kind.UNIT, span, CheckType.UNIT), loop.target,
                    Inference.Style.MISMATCH);
        }
        return node;
    }

    /**
     * Types a {@code continue}.
     *
     * @param span its span
     * @return a node of type {@code never}; poison outside a loop
     */
    @NotNull
    Draft continued(@NotNull final Span span) {
        return this.body().loops.isEmpty() ? Draft.error(span)
                : Draft.of(Draft.Kind.CONTINUE, span, CheckType.NEVER);
    }

    // ------------------------------------------------------------------------------------------ the operator ?

    /**
     * Types a {@code ?}.
     *
     * <p>In a function or closure the result type has to carry the failure, and a result type that is still open takes
     * the shape that the operand asks for. In a value or a check the body's type is judged by
     * {@link #finish(CheckType, boolean)}.
     *
     * @param view the expression
     * @param span its span
     * @return the draft node, or poison after a report
     */
    @NotNull
    Draft attempt(@NotNull final TryExprView view, @NotNull final Span span) {
        if (view.operand() == null) {
            return Draft.error(span);
        }
        final Draft operand = this.checker.infer(view.operand());
        final CheckType type = this.inference.known(operand);
        if (type.form() == CheckType.Form.ERROR) {
            return Draft.error(span);
        }
        final Body body = this.body();
        final boolean result = type.form() == CheckType.Form.RESULT;
        final Draft node = Draft.with(Draft.Kind.TRY, span, type, operand);
        node.mode = switch (body.owner) {
            case FUNCTION -> HirExpr.Try.Mode.RETURN;
            case VALUE -> result ? HirExpr.Try.Mode.TRAP : HirExpr.Try.Mode.YIELD_NONE;
            case CHECK -> HirExpr.Try.Mode.FAIL_CHECK;
        };
        if (type.form() == CheckType.Form.NEVER) {
            return node;
        }
        if (!result && type.form() != CheckType.Form.OPTIONAL) {
            this.reports.operatorNotDefined(span, "?", this.inference.show(type), null);
            this.inference.poison(type);
            return Draft.error(span);
        }
        node.type = type.arguments().getFirst();
        if (body.owner != Owner.FUNCTION) {
            body.pending.add(node);
            return node;
        }
        body.left = true;
        final CheckType returned = this.inference.resolve(body.result);
        if (returned.hasError()) {
            return node;
        }
        final CheckType open = this.inference.literals().fresh();
        final CheckType needed = result ? CheckType.resultOf(open, type.arguments().getLast())
                : CheckType.optionalOf(open);
        if (!type.hasError() && this.inference.unifyOperands(returned, needed) == null) {
            this.refuse(node, false);
            this.inference.poison(returned);
        }
        return node;
    }

    /**
     * Reports a {@code ?} whose failure the body cannot carry, and turns the node into poison that keeps its type.
     *
     * @param node the node of the {@code ?}
     * @param endless whether the body never ends, so that there is no type it could return the failure with
     */
    private void refuse(@NotNull final Draft node, final boolean endless) {
        final CheckType type = this.inference.resolve(node.children.getFirst().type);
        if (endless) {
            this.reports.tryNotAllowed(node.span, null, type.form() == CheckType.Form.RESULT
                    ? "handle the error with `??`" : "handle the missing value with `??`");
        } else if (type.form() == CheckType.Form.RESULT) {
            final String error = this.inference.show(type.arguments().getLast());
            this.reports.tryNotAllowed(node.span, "Result<_, " + error + ">",
                    "return a `Result` with this error type, or handle the error with `??`");
        } else {
            this.reports.tryNotAllowed(node.span, "_?",
                    "return an optional, or handle the missing value with `??`");
        }
        // what is open in the type stays unknown because of this mistake, also for a second `?` behind the first
        this.inference.poison(node.type);
        node.kind = Draft.Kind.ERROR;
    }

    /**
     * Returns how many {@code ?} of the innermost body wait to be judged.
     *
     * @return the number
     */
    int pending() {
        return this.body().pending.size();
    }

    /**
     * Drops the {@code ?} that were added after a point, because an error was reported for the expression around them.
     *
     * @param count how many to keep, an earlier answer of {@link #pending()} for the same body
     */
    void forget(final int count) {
        final List<Draft> pending = this.body().pending;
        pending.subList(count, pending.size()).clear();
    }

    /**
     * Ends the outermost body and judges each {@code ?} at the top level of a value or a check.
     *
     * <p>A {@code ?} on an optional in a value that never ends is refused as well, unless the expected type is
     * optional: there is no type to yield {@code None} with.
     *
     * @param result the type of the body
     * @param endless whether the body never yields a value, which the message then says
     */
    void finish(@NotNull final CheckType result, final boolean endless) {
        final Body body = this.bodies.pop();
        for (final Draft node : body.pending) {
            this.environment.budget().step();
            final CheckType type = this.inference.resolve(node.children.getFirst().type);
            final CheckType yielded = this.inference.resolve(result);
            if (node.mode == HirExpr.Try.Mode.TRAP || type.hasError() || yielded.hasError()) {
                continue;
            }
            final boolean allowed;
            if (body.owner == Owner.VALUE) {
                allowed = yielded.form() == CheckType.Form.OPTIONAL;
            } else {
                allowed = type.form() == CheckType.Form.RESULT && this.inference.unifyOperands(yielded,
                        CheckType.resultOf(CheckType.UNIT, CheckType.STRING)) != null
                        && this.inference.unifyOperands(type.arguments().getLast(), CheckType.STRING) != null;
            }
            if (!allowed) {
                this.refuse(node, endless);
            }
        }
    }
}
