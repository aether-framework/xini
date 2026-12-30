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
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import de.splatgames.aether.xini.syntax.view.script.expression.LetConditionView;
import de.splatgames.aether.xini.syntax.view.script.expression.MatchArmView;
import de.splatgames.aether.xini.syntax.view.script.expression.MatchExprView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Types {@code match} and the conditions of {@code if let} and {@code while let}.
 *
 * <p>The tested value is typed first, outside of the blocks that hold the names, and an open literal in it takes its
 * default type, as it would when a {@code let} bound it. Each arm is a block of its own for the names of its pattern,
 * its guard and its body. Which values the arms leave over is decided later, when every literal has its type.
 *
 * <p>The instance is confined to the checker that owns it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MatchTyping {

    /**
     * Check function that new arms call.
     *
     * @since 0.2.0
     */
    private static final String TODO = "todo";
    /**
     * Cases that a pattern names without a type in front.
     *
     * @since 0.2.0
     */
    @NotNull private static final List<String> LIBRARY_CASES = List.of("Some", "None", "Ok", "Err");

    /**
     * Checker that types the expressions.
     */
    @NotNull private final TypeChecker checker;
    /**
     * Type solver.
     */
    @NotNull private final Inference inference;
    /**
     * Visible locals.
     */
    @NotNull private final LocalScopes scopes;
    /**
     * Typing of the patterns.
     */
    @NotNull private final PatternTyping patterns;
    /**
     * Names that the file sees.
     *
     * @since 0.2.0
     */
    @NotNull private final CheckEnvironment environment;
    /**
     * Syntax of every {@code match} that was typed, by its span.
     *
     * @since 0.2.0
     */
    @NotNull private final Map<Span, MatchExprView> views = new HashMap<>();

    /**
     * Stores the collaborators.
     *
     * @param checker checker that types the expressions
     * @param inference type solver
     * @param scopes visible locals
     * @param patterns typing of the patterns
     * @param environment names that the file sees
     * @throws NullPointerException if an argument is {@code null}
     */
    MatchTyping(@NotNull final TypeChecker checker, @NotNull final Inference inference,
                @NotNull final LocalScopes scopes, @NotNull final PatternTyping patterns,
                @NotNull final CheckEnvironment environment) {
        this.checker = Objects.requireNonNull(checker, "checker");
        this.inference = Objects.requireNonNull(inference, "inference");
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.patterns = Objects.requireNonNull(patterns, "patterns");
        this.environment = Objects.requireNonNull(environment, "environment");
    }

    /**
     * Builds the change that adds an arm for every missing case of a {@code match}.
     *
     * <p>Each new arm stops with {@code todo()}, so that it hides no case that the author has not thought about. A
     * match that covers every case of today but none of the variants that later versions of the library add gets one
     * arm {@code _}; that arm stops the script once such a variant arrives, so the change is never certain and never
     * preferred.
     *
     * @param match the checked expression
     * @param result its missing cases
     * @return the change, or {@code null} if not every case is known or the file cannot write one of them
     * @since 0.2.0
     */
    @Nullable
    Suggestion missingArms(@NotNull final HirExpr.Match match, @NotNull final MatchChecker.Result result) {
        final MatchExprView view = this.views.get(match.span());
        if (view == null || view.syntax().containsError() || result.moreWitnesses()
                || !this.checker.meansLibrary(TODO)) {
            return null;
        }
        if (result.witnesses().isEmpty()) {
            final List<MatchArmView> written = view.arms();
            final TextEdit[] edits = AddedParts.edits(view.syntax(),
                    written.isEmpty() ? null : written.getLast().syntax(), List.of(Witness.ANY + " => todo()"));
            return edits == null ? null : TextFixes.likely("Add a `_` arm that panics (todo())", edits);
        }
        final List<String> arms = new ArrayList<>();
        for (final String witness : result.witnesses()) {
            this.checker.step();
            if (witness.equals(Witness.ANY) || witness.length() > CheckReports.MAX_TEXT
                    || !this.isWritable(witness, result.declared()) || !this.namesLibraryCases(witness)) {
                return null;
            }
            arms.add(witness + " => todo()");
        }
        final List<MatchArmView> written = view.arms();
        final TextEdit[] edits = AddedParts.edits(view.syntax(), written.isEmpty() ? null : written.getLast().syntax(),
                arms);
        return edits == null ? null : TextFixes.likely("Add missing arms, each with `todo()`", edits);
    }

    /**
     * Reports whether the cases of the library that an example names still have their meaning here.
     *
     * @param witness the example
     * @return {@code false} if a local or an item of the file has the name of one of them
     * @since 0.2.0
     */
    private boolean namesLibraryCases(@NotNull final String witness) {
        return LIBRARY_CASES.stream().allMatch(name -> !witness.contains(name) || this.checker.meansLibrary(name));
    }

    /**
     * Reports whether the file reaches every type of an example by the name that the example uses.
     *
     * @param witness the example
     * @param declared the declared types that the examples can name
     * @return {@code false} for a type that is not imported or has another name here
     * @since 0.2.0
     */
    private boolean isWritable(@NotNull final String witness, @NotNull final List<XiniSymbol.Item> declared) {
        return declared.stream().filter(item -> witness.contains(item.name().text()))
                .allMatch(item -> item.name().text().equals(this.environment.typeName(item)));
    }

    /**
     * Types a {@code match}.
     *
     * <p>Every body is checked against the expected type; without an expectation the first body that yields a value
     * decides, and a later one that disagrees is reported there. Bodies that never yield take no part, so the order of
     * the arms does not change the type. A {@code match} whose bodies never yield is {@code never}, and so is one
     * without arms.
     *
     * @param view the expression
     * @param span its span
     * @param expected the expectation that flows into the bodies
     * @return a {@link Draft.Kind#MATCH} node
     */
    @NotNull
    Draft match(@NotNull final MatchExprView view, @NotNull final Span span,
                @NotNull final Expectation<CheckType> expected) {
        this.views.put(span, view);
        final Draft value = this.tested(view.scrutinee(), span);
        final CheckType target = expected instanceof final Expectation.Check<CheckType> check ? check.expected()
                : this.inference.literals().fresh();
        final Draft node = Draft.with(Draft.Kind.MATCH, span, target, value);
        // what the parser could not read may have been an arm
        node.flag = view.syntax().containsError();
        boolean allNever = !node.flag || !view.arms().isEmpty();
        for (final MatchArmView arm : view.arms()) {
            this.checker.step();
            final Draft draft = this.arm(arm, value.type, target);
            node.children.add(draft);
            allNever &= this.inference.resolve(draft.children.getLast().type).form() == CheckType.Form.NEVER;
        }
        if (allNever) {
            node.type = CheckType.NEVER;
        } else if (view.arms().isEmpty() || this.inference.isPoisoned(target)) {
            this.inference.poison(target);
            node.type = CheckType.ERROR;
        }
        return node;
    }

    /**
     * Types one arm.
     *
     * @param view the arm
     * @param scrutinee the type of the tested value
     * @param target the type of every body
     * @return a {@link Draft.Kind#MATCH_ARM} node whose last child is the body
     */
    @NotNull
    private Draft arm(@NotNull final MatchArmView view, @NotNull final CheckType scrutinee,
                      @NotNull final CheckType target) {
        final Span span = view.syntax().span();
        final Draft node = Draft.of(Draft.Kind.MATCH_ARM, span, CheckType.UNIT);
        if (!this.checker.enter(span)) {
            this.inference.poison(scrutinee);
            this.inference.poison(target);
            node.children.add(Draft.error(span));
            node.children.add(Draft.error(span));
            return node;
        }
        this.scopes.open();
        try {
            node.children.add(view.pattern() == null ? Draft.error(span)
                    : this.patterns.pattern(view.pattern(), scrutinee));
            if (view.guard() != null) {
                node.flag = true;
                node.children.add(this.checker.condition(view.guard()));
            }
            final Draft body = view.body() == null ? Draft.error(span)
                    : this.checker.check(view.body(), target, Inference.Style.MISMATCH);
            if (view.body() == null) {
                this.inference.poison(target);
            }
            node.children.add(body);
        } finally {
            this.scopes.close();
            this.checker.leave();
        }
        return node;
    }

    /**
     * Types the condition of an {@code if let} or a {@code while let} and declares its names in the innermost block.
     *
     * @param view the condition
     * @return a {@link Draft.Kind#MATCHES} node, or poison for a body that is too deep
     */
    @NotNull
    Draft condition(@NotNull final LetConditionView view) {
        final Span span = view.syntax().span();
        this.checker.step();
        if (!this.checker.enter(span)) {
            return Draft.error(span);
        }
        try {
            final Draft value = this.tested(view.value(), span);
            final Draft node = Draft.of(Draft.Kind.MATCHES, span, CheckType.BOOLEAN);
            // without the `=`, what the parser took for the value is as likely the block behind the condition
            final CheckType tested = view.syntax().token(XiniKind.EQUALS.kind()) == null ? CheckType.ERROR : value.type;
            node.children.add(view.pattern() == null ? Draft.error(span)
                    : this.patterns.pattern(view.pattern(), tested));
            node.children.add(value);
            return node;
        } finally {
            this.checker.leave();
        }
    }

    /**
     * Types a tested value.
     *
     * @param view the value, or {@code null} for malformed syntax
     * @param span the span of the expression around it
     * @return the draft node
     */
    @NotNull
    private Draft tested(@Nullable final ExprView view, @NotNull final Span span) {
        if (view == null) {
            return Draft.error(span);
        }
        final Draft value = this.checker.infer(view);
        this.inference.defaultNow(value.type);
        return value;
    }
}
