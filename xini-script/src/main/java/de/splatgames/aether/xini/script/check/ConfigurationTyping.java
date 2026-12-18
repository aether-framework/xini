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
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.name.ReadSet;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.KeyFacts;
import de.splatgames.aether.xini.script.type.WriteFacts;
import de.splatgames.aether.xini.syntax.view.script.expression.AnchorExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.CallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.FieldExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.IndexExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.LiteralExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.MethodCallExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.ParenExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.PrefixExprView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Types the paths of a body that lead into the configuration.
 *
 * <p>What a path refers to was decided before: the checker asks for the target by the exact span of the expression.
 * An expression that is no such path is left to the other classes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConfigurationTyping {

    /**
     * Methods that look for a key by a name that is known when the script runs.
     */
    private static final Set<String> SECTION_METHODS = BuiltinSignatures.standard().all().stream()
            .filter(row -> row.receiver() == BuiltinSignature.Receiver.SECTION)
            .map(BuiltinSignature::name).collect(Collectors.toUnmodifiableSet());

    /**
     * Checker that types the arguments and the assigned values.
     */
    @NotNull private final TypeChecker checker;
    /**
     * Resolved paths and key facts.
     */
    @NotNull private final ConfigurationFacts facts;
    /**
     * Report sink.
     */
    @NotNull private final CheckReports reports;
    /**
     * Type solver, for the display of types.
     */
    @NotNull private final Inference inference;
    /**
     * Typing of calls of a value.
     */
    @NotNull private final FlowTyping flow;
    /**
     * File of the body.
     */
    @NotNull private final ResourceId file;
    /**
     * Rules about who may write keys.
     */
    @NotNull private final EffectChecker effects;
    /**
     * Reads whose findings were reported.
     */
    @NotNull private final Set<Span> reported = new HashSet<>();
    /**
     * The key of the place whose write a report refused for what it is, or {@code null}; set by one check of a place.
     */
    @Nullable private ConfigurationTarget.Key refusedKey;

    /**
     * Stores the collaborators.
     *
     * @param checker checker that types the arguments
     * @param environment environment of the file, with the resolved paths and the key facts
     * @param reports report sink
     * @param inference type solver
     * @param flow typing of calls of a value
     * @param effects rules about who may write keys
     * @throws NullPointerException if an argument is {@code null}
     */
    ConfigurationTyping(@NotNull final TypeChecker checker, @NotNull final CheckEnvironment environment,
                        @NotNull final CheckReports reports, @NotNull final Inference inference,
                        @NotNull final FlowTyping flow, @NotNull final EffectChecker effects) {
        this.checker = Objects.requireNonNull(checker, "checker");
        this.facts = Objects.requireNonNull(environment, "environment").configuration();
        this.file = environment.file();
        this.reports = Objects.requireNonNull(reports, "reports");
        this.inference = Objects.requireNonNull(inference, "inference");
        this.flow = Objects.requireNonNull(flow, "flow");
        this.effects = Objects.requireNonNull(effects, "effects");
    }

    /**
     * Types an expression that is a path into the configuration, or a call whose callee is one.
     *
     * @param view the expression
     * @param span its span
     * @return the draft node, or {@code null} if the expression is something else
     */
    @Nullable
    Draft read(@NotNull final ExprView view, @NotNull final Span span) {
        return switch (view) {
            case final FieldExprView _ -> this.path(span, false);
            case final AnchorExprView _ -> this.path(span, false);
            case final NameExprView _ -> this.path(span, false);
            case final CallExprView call -> {
                final ExprView callee = call.callee();
                if (!(callee instanceof FieldExprView) && !(callee instanceof NameExprView)) {
                    yield null;
                }
                yield this.call(callee.syntax().span(), call.arguments(), span);
            }
            default -> null;
        };
    }

    /**
     * Reports whether an expression at a span is a configuration path, resolved or failed.
     *
     * @param span the exact span of the expression
     * @return whether the expression reads the configuration
     */
    boolean isRead(@NotNull final Span span) {
        return this.facts.reads().at(span) != null || this.facts.reads().failedAt(span);
    }

    /**
     * Types a method call whose receiver and name spell the path of a function in a section.
     *
     * @param view the call
     * @param span its span
     * @return the draft node, or {@code null} if the call is a call of a method
     */
    @Nullable
    Draft call(@NotNull final MethodCallExprView view, @NotNull final Span span) {
        final ExprView receiver = view.receiver();
        if (receiver == null || view.nameToken() == null) {
            return null;
        }
        final Span receiverSpan = receiver.syntax().span();
        final Span callee = Span.of(receiverSpan.unit(), receiverSpan.start(), view.nameToken().span().end());
        if (!view.typeArguments().isEmpty() && this.facts.reads().at(callee) instanceof ConfigurationTarget.Key) {
            this.checker.inferAll(view.arguments(), 0);
            this.reports.wrongKind(view.nameToken().span(), "function with type parameters", "function",
                    view.nameToken().text());
            return Draft.error(span);
        }
        return this.call(callee, view.arguments(), span);
    }

    /**
     * Types a call of a function in a section.
     *
     * @param callee span of the path
     * @param arguments the arguments
     * @param span span of the call
     * @return the draft node, or {@code null} if the callee is no path into the configuration
     */
    @Nullable
    private Draft call(@NotNull final Span callee, @NotNull final List<ExprView> arguments,
                       @NotNull final Span span) {
        final Draft function = this.path(callee, true);
        if (function == null) {
            return null;
        }
        final String name = function.target instanceof final ConfigurationTarget.Key key
                ? CheckReports.shown(key.path()) : "";
        return this.flow.callValue(function, name, arguments, span);
    }

    /**
     * Types a path.
     *
     * @param span its exact span
     * @param called whether the path is the callee of a call
     * @return the draft node, or {@code null} if there is no such path
     */
    @Nullable
    private Draft path(@NotNull final Span span, final boolean called) {
        final ConfigurationTarget target = this.facts.reads().at(span);
        if (target == null) {
            return this.facts.reads().failedAt(span) ? Draft.error(span) : null;
        }
        return switch (target) {
            case final ConfigurationTarget.Section section -> {
                final Draft node = Draft.of(Draft.Kind.SECTION_READ, span, CheckType.SECTION);
                node.target = section;
                yield node;
            }
            case final ConfigurationTarget.Key key -> this.key(key, span, called);
        };
    }

    /**
     * Types a read of a key or the mention of a function.
     *
     * @param key the key
     * @param span span of the path
     * @param called whether the path is the callee of a call
     * @return the draft node; its type is the error type when nothing is known about the key
     */
    @NotNull
    private Draft key(@NotNull final ConfigurationTarget.Key key, @NotNull final Span span, final boolean called) {
        final KeyFacts known = this.facts.facts(key);
        if (known == null) {
            return Draft.error(span);
        }
        final boolean first = this.reported.add(span);
        if (first) {
            this.report(key, known, span);
        }
        if (known.runs() && known.form() == KeyFacts.Form.MUT_FUNCTION) {
            if (!called && first) {
                this.reports.mutFunctionValue(span);
            }
            if (!called || !this.effects.call(span, key.path())) {
                final Draft node = Draft.error(span);
                node.target = key;
                return node;
            }
        }
        final Draft node = Draft.of(Draft.Kind.KEY_READ, span, known.type());
        node.target = key;
        return node;
    }

    // ---------------------------------------------------------------------------------------------- writes

    /**
     * Types an assignment whose place leads into the configuration.
     *
     * <p>At most one mistake of the place is reported, in this order: where the assignment stands, what it assigns, and
     * who may write that. The value is typed in any case.
     *
     * @param root the innermost receiver of the place
     * @param links the fields and indexes behind it, the outermost first
     * @param place the whole place
     * @param operator the operator of a compound assignment, or {@code null}
     * @param valueView the value
     * @param span the span of the statement
     * @return the statement node, or {@code null} if the place is no path into the configuration
     */
    @Nullable
    Draft write(@NotNull final ExprView root, @NotNull final List<ExprView> links, @NotNull final ExprView place,
                @Nullable final BinaryOperator operator, @NotNull final ExprView valueView,
                @NotNull final Span span) {
        final Site site = this.site(root, links);
        if (site == null) {
            return null;
        }
        for (final ExprView link : links.reversed()) {
            if (link instanceof final IndexExprView element && element.index() != null) {
                this.inference.poison(this.checker.infer(element.index()).type);
            }
        }
        if (root instanceof final MethodCallExprView call) {
            this.checker.inferAll(call.arguments(), 0);
        }
        this.refusedKey = null;
        final ConfigurationTarget.Key key = this.writable(site, root, links, place);
        final ConfigurationTarget.Key refused = this.refusedKey;
        final KeyFacts known = key == null ? null : this.facts.facts(key);
        if (known == null) {
            final Draft value = this.checker.infer(valueView);
            this.inference.poison(value.type);
            final KeyFacts refusedFacts = refused == null ? null : this.facts.facts(refused);
            if (refusedFacts == null || refusedFacts.form() != KeyFacts.Form.DATA) {
                return Draft.with(Draft.Kind.EXPR, span, CheckType.UNIT, value);
            }
            // the key stays named, so that the audit lists what the function can write although the load is refused
            final Draft kept = Draft.with(Draft.Kind.WRITE_KEY, span, CheckType.UNIT, value);
            kept.target = refused;
            kept.element = refusedFacts.type();
            kept.binary = operator;
            return kept;
        }
        final Draft node = Draft.of(Draft.Kind.WRITE_KEY, span, CheckType.UNIT);
        node.target = key;
        node.element = known.type();
        node.binary = operator;
        if (operator == null) {
            // a bare number takes its type from the key below, so that a mismatch names the key
            final Draft value = isNumber(valueView) ? this.checker.infer(valueView)
                    : this.checker.expression(valueView, Expectation.check(known.type()));
            this.inference.coerceWritten(value, known.type(), key.path());
            node.children.add(value);
            return node;
        }
        if (this.reported.add(site.span())) {
            this.report(key, known, site.span());
        }
        Draft operand = Draft.error(span);
        // the operation is one level of the tree, between the statement and the operand
        if (this.checker.enter(span)) {
            try {
                operand = this.checker.infer(valueView);
                final Draft current = Draft.of(Draft.Kind.KEY_READ, site.span(), known.type());
                current.target = key;
                this.inference.coerceWritten(this.checker.operation(operator, current, operand, span), known.type(),
                        key.path());
            } finally {
                this.checker.leave();
            }
        }
        node.children.add(operand);
        return node;
    }

    /**
     * Finds the part of a place that names a key or a section.
     *
     * @param root the innermost receiver of the place
     * @param links the fields and indexes behind it, the outermost first
     * @return what was found, or {@code null} if the place is no path into the configuration
     */
    @Nullable
    private Site site(@NotNull final ExprView root, @NotNull final List<ExprView> links) {
        final ReadSet reads = this.facts.reads();
        for (int index = 0; index <= links.size(); index++) {
            this.checker.step();
            final Span span = (index == links.size() ? root : links.get(index)).syntax().span();
            final ConfigurationTarget target = reads.writtenAt(span);
            if (target != null || reads.failedAt(span)) {
                return new Site(span, target, index > 0, false);
            }
        }
        if (root instanceof final MethodCallExprView call && call.receiver() != null && call.nameToken() != null
                && SECTION_METHODS.contains(ScriptIdentifiers.normalize(call.nameToken().text()))) {
            final Span receiver = unwrapped(call.receiver()).syntax().span();
            final Span written = call.receiver().syntax().span();
            final Span callee = Span.of(written.unit(), written.start(), call.nameToken().span().end());
            if (reads.at(receiver) instanceof final ConfigurationTarget.Section section && reads.at(callee) == null) {
                return new Site(root.syntax().span(), section, false, true);
            }
        }
        return null;
    }

    /**
     * Removes the parentheses around an expression.
     *
     * @param view the expression
     * @return the innermost expression that is written
     */
    @NotNull
    private static ExprView unwrapped(@NotNull final ExprView view) {
        ExprView current = view;
        while (current instanceof final ParenExprView paren && paren.inner() != null) {
            current = paren.inner();
        }
        return current;
    }

    /**
     * Tells whether an expression is nothing but a number without a unit.
     *
     * @param view the expression
     * @return {@code true} for an integer or a decimal literal, also with a minus or in parentheses
     */
    private static boolean isNumber(@NotNull final ExprView view) {
        final ExprView inner = unwrapped(view);
        final ExprView operand = inner instanceof final PrefixExprView prefix ? prefix.operand() : inner;
        return operand instanceof final LiteralExprView literal
                && (literal.form() == LiteralExprView.Form.INTEGER || literal.form() == LiteralExprView.Form.DECIMAL);
    }

    /**
     * Decides whether a place can be assigned, and reports why not.
     *
     * @param site what the place names
     * @param root the innermost receiver of the place
     * @param links the fields and indexes behind it, the outermost first
     * @param place the whole place
     * @return the key, or {@code null} after a report or if something was reported before
     */
    @Nullable
    private ConfigurationTarget.Key writable(@NotNull final Site site, @NotNull final ExprView root,
                                             @NotNull final List<ExprView> links, @NotNull final ExprView place) {
        for (final ExprView link : links) {
            this.checker.step();
            if (link instanceof final FieldExprView field && field.nameToken() == null && field.template() == null
                    || link instanceof final IndexExprView element && element.index() == null) {
                // the parser reported the missing name or index
                return null;
            }
        }
        final Span span = place.syntax().span();
        final boolean inClosure = this.effects.isInClosure();
        if (!this.effects.write(span) || site.target() == null) {
            if (inClosure && site.target() instanceof final ConfigurationTarget.Key key && !site.partial()
                    && !site.dynamic() && !(root instanceof NameExprView)) {
                this.refusedKey = key;
            }
            return null;
        }
        if (site.target() instanceof final ConfigurationTarget.Section section) {
            final SyntaxNode statement = place.syntax().parent();
            if (statement != null && statement.containsError()) {
                // the rest of the path may be in the part that the parser skipped
                return null;
            }
            this.reports.notWritable(span, site.dynamic() && root instanceof final MethodCallExprView call
                            ? CheckReports.bounded(call.receiver().syntax().text() + "." + call.nameToken().text()
                            + "(...)") : CheckReports.shown(section.path()),
                    site.dynamic() ? "value found at run time" : "section");
            return null;
        }
        final ConfigurationTarget.Key key = (ConfigurationTarget.Key) site.target();
        final String shown = CheckReports.shown(key.path());
        if (root instanceof NameExprView) {
            this.reports.notWritable(span, shown, "key named through a module");
            return null;
        }
        final KeyFacts known = this.facts.facts(key);
        final WriteFacts marks = this.facts.writeFacts(key);
        if (known == null || marks == null) {
            return null;
        }
        final String kind = switch (known.form()) {
            case COMPUTED -> "computed value";
            case FUNCTION, MUT_FUNCTION -> "function";
            case DATA -> site.partial() ? "part of a value" : null;
        };
        if (kind != null) {
            this.reports.notWritable(span, shown, kind);
            return null;
        }
        if (marks.readOnly()) {
            this.reports.readOnlyWrite(span, key.path());
            this.refusedKey = key;
            return null;
        }
        if (marks.finalIn() != null && marks.isFinalFor(this.file)) {
            this.reports.finalWrite(span, key.path(), marks.finalIn(), this.facts.moduleOf(marks.finalIn()));
            return null;
        }
        return key;
    }

    /**
     * Reports what the facts say about a read.
     *
     * @param key the key
     * @param known the facts
     * @param span span of the read
     */
    private void report(@NotNull final ConfigurationTarget.Key key, @NotNull final KeyFacts known,
                        @NotNull final Span span) {
        if (known.deprecated() != null) {
            this.reports.deprecatedRead(span, key.path(), known.deprecated());
        }
        if (!known.runs()) {
            this.reports.scriptDoesNotRun(span, key.path(), known.file(), this.facts.refusal(key));
        }
        if (!known.declared() && (known.form() == KeyFacts.Form.DATA || known.form() == KeyFacts.Form.COMPUTED)) {
            this.reports.undeclaredRead(span, key.path());
            if (!known.type().hasError()) {
                this.reports.explainType(span, key.path(), known.file(), this.inference.show(known.type()));
            }
        }
    }

    /**
     * Describes the part of an assigned place that leads into the configuration.
     *
     * @param span span of that part
     * @param target the key or the section, or {@code null} for a path that could not be resolved
     * @param partial whether the place goes on behind it
     * @param dynamic whether a method of the section picks the key when the script runs
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Site(@NotNull Span span, @Nullable ConfigurationTarget target, boolean partial, boolean dynamic) {
    }
}
