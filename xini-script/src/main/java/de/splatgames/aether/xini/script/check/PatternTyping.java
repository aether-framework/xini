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
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.ValueVariant;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.NearNames;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.script.type.TypeTable;
import de.splatgames.aether.xini.syntax.view.script.pattern.BindingPatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.FieldPatternView;
import de.splatgames.aether.xini.syntax.view.script.expression.LiteralExprView;
import de.splatgames.aether.xini.syntax.view.script.pattern.LiteralPatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.NamePatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.OrPatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.PatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.RangePatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.StructPatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.TuplePatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.TupleStructPatternView;
import de.splatgames.aether.xini.syntax.view.script.pattern.WildcardPatternView;
import de.splatgames.aether.xini.syntax.view.script.expression.NameExprView;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import java.util.ArrayDeque;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Types the patterns of {@code match}, {@code if let}, {@code while let}, {@code let}, {@code for} and closures.
 *
 * <p>A pattern is typed against the type of the value it tests and declares its names in the innermost open block. A
 * pattern that can never fit is {@code XINI2405}. Every mistake gives poison, and the names of a pattern are declared
 * even then, so that the code that reads them causes no second report.
 *
 * <p>A name alone stands for a constant, a preprocessor symbol or a word of the language when one is visible, and
 * binds the value otherwise. Locals are never consulted, because a pattern compares with nothing that only a run
 * knows.
 *
 * <p>The alternatives of a pattern share their locals: the first one declares them, and a later one that binds another
 * set of names, or a name with another type, is {@code XINI2404}.
 *
 * <p>The instance is confined to the checker that owns it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PatternTyping {

    /**
     * Start of the help for a constructor of the language whose name the file has taken; the name follows.
     *
     * @since 0.2.0
     */
    @NotNull private static final String HIDDEN = "a name of this file hides the constructor; write `"
            + PreludeNames.path("");

    /**
     * A name that a pattern binds.
     *
     * @param local the local that holds the value, with its type
     * @param span the first place that binds it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Bound(@NotNull LocalScopes.Binding local, @NotNull Span span) {
    }

    /**
     * The names bound so far by a pattern or by one alternative of it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Names {
        /**
         * Names of the pattern around the alternative, or {@code null} for a whole pattern.
         */
        @Nullable private final Names outer;
        /**
         * Names of the first alternative, whose locals a further one shares, or {@code null}.
         */
        @Nullable private final Map<String, Bound> known;
        /**
         * Whether a name must differ from the names its block declares, as for the parameters of a closure.
         */
        private final boolean distinct;
        /**
         * Names bound here, in source order.
         */
        @NotNull private final Map<String, Bound> bound = new LinkedHashMap<>();
        /**
         * Explanation of the first name whose type differs from the first alternative, or {@code null}.
         */
        @Nullable private String difference;

        /**
         * Creates an empty set of names.
         *
         * @param outer names of the pattern around, or {@code null}
         * @param known names of the first alternative, or {@code null}
         * @param distinct whether a name must differ from the names its block declares
         */
        private Names(@Nullable final Names outer, @Nullable final Map<String, Bound> known, final boolean distinct) {
            this.outer = outer;
            this.known = known;
            this.distinct = distinct;
        }

        /**
         * Finds a name that this pattern binds already.
         *
         * @param name the normalised name
         * @return the name, or {@code null}
         */
        @Nullable
        private Bound find(@NotNull final String name) {
            for (Names names = this; names != null; names = names.outer) {
                final Bound found = names.bound.get(name);
                if (found != null) {
                    return found;
                }
            }
            return null;
        }

        /**
         * Finds the innermost further alternative whose first one binds a name.
         *
         * @param name the normalised name
         * @return the names of that alternative, or {@code null}
         */
        @Nullable
        private Names sharing(@NotNull final String name) {
            for (Names names = this; names != null; names = names.outer) {
                if (names.known != null && names.known.containsKey(name)) {
                    return names;
                }
            }
            return null;
        }
    }

    /**
     * Checker that counts the levels.
     */
    @NotNull private final TypeChecker checker;
    /**
     * Declarations of the program.
     */
    @NotNull private final TypeTable types;
    /**
     * Report sink.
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
     * Lookup of names and paths.
     */
    @NotNull private final PathTyping paths;
    /**
     * Declared fields of structs and variants.
     */
    @NotNull private final DataTyping data;
    /**
     * Visible locals.
     */
    @NotNull private final LocalScopes scopes;
    /**
     * Checks that wait for the literal variables.
     */
    @NotNull private final List<Deferred> deferred;

    /**
     * Stores the collaborators.
     *
     * @param checker checker that counts the levels
     * @param types declarations of the program
     * @param reports report sink
     * @param inference type solver
     * @param literals literal typing
     * @param paths lookup of names and paths
     * @param data declared fields of structs and variants
     * @param scopes visible locals
     * @param deferred checks that wait for the literal variables
     * @throws NullPointerException if an argument is {@code null}
     */
    PatternTyping(@NotNull final TypeChecker checker, @NotNull final TypeTable types,
                  @NotNull final CheckReports reports, @NotNull final Inference inference,
                  @NotNull final LiteralTyping literals, @NotNull final PathTyping paths,
                  @NotNull final DataTyping data, @NotNull final LocalScopes scopes,
                  @NotNull final List<Deferred> deferred) {
        this.checker = Objects.requireNonNull(checker, "checker");
        this.types = Objects.requireNonNull(types, "types");
        this.reports = Objects.requireNonNull(reports, "reports");
        this.inference = Objects.requireNonNull(inference, "inference");
        this.literals = Objects.requireNonNull(literals, "literals");
        this.paths = Objects.requireNonNull(paths, "paths");
        this.data = Objects.requireNonNull(data, "data");
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.deferred = Objects.requireNonNull(deferred, "deferred");
    }

    /**
     * Returns the name of a pattern that is one name and nothing else.
     *
     * @param view the pattern, or {@code null} for malformed syntax
     * @return the token of the name, or {@code null} for any other pattern
     */
    @Nullable
    static SyntaxToken plainName(@Nullable final PatternView view) {
        return view instanceof final BindingPatternView binding && binding.subPattern() == null
                ? binding.nameToken() : null;
    }

    /**
     * Reports whether a pattern takes a value apart, so that more than a single local is needed for it.
     *
     * @param view the pattern, or {@code null} for malformed syntax
     * @return {@code false} for a plain name, for {@code _} and for malformed syntax
     */
    static boolean isComposite(@Nullable final PatternView view) {
        return view != null && !(view instanceof WildcardPatternView)
                && !(view instanceof final BindingPatternView binding && binding.subPattern() == null);
    }

    /**
     * Types a pattern and declares its names in the innermost block.
     *
     * @param view the pattern
     * @param scrutinee the type of the tested value
     * @return the draft node
     */
    @NotNull
    Draft pattern(@NotNull final PatternView view, @NotNull final CheckType scrutinee) {
        return this.typed(view, scrutinee, new Names(null, null, false));
    }

    /**
     * Types the pattern of a statement that stands at the start of a block which has no syntax of its own.
     *
     * @param view the pattern
     * @param scrutinee the type of the value that is taken apart
     * @param distinct whether a name that the innermost block declares already is reported as a duplicate, as for the
     *         parameters of a closure
     * @param value the read of the value
     * @return a {@link Draft.Kind#DESTRUCTURE} node
     */
    @NotNull
    Draft leading(@NotNull final PatternView view, @NotNull final CheckType scrutinee, final boolean distinct,
                  @NotNull final Draft value) {
        final Span span = view.syntax().span();
        final Names names = new Names(null, null, distinct);
        final Draft node = Draft.of(Draft.Kind.DESTRUCTURE, span, CheckType.UNIT);
        // the block and the statement are one level each
        if (!this.checker.enter(span)) {
            node.children.add(this.abandoned(view, names));
        } else {
            try {
                if (this.checker.enter(span)) {
                    try {
                        node.children.add(this.typed(view, scrutinee, names));
                    } finally {
                        this.checker.leave();
                    }
                } else {
                    node.children.add(this.abandoned(view, names));
                }
            } finally {
                this.checker.leave();
            }
        }
        node.children.add(value);
        return node;
    }

    // ------------------------------------------------------------------------------------------- dispatch

    /**
     * Types one pattern: charges the budget, counts the level and dispatches on the syntax.
     *
     * @param view the pattern
     * @param scrutinee the type of the tested value
     * @param names the names bound so far
     * @return the draft node, or poison after a report
     */
    @NotNull
    private Draft typed(@NotNull final PatternView view, @NotNull final CheckType scrutinee,
                        @NotNull final Names names) {
        final Span span = view.syntax().span();
        if (TypeChecker.spansLines(view.syntax())) {
            this.reports.narrow(span, TypeChecker.firstLine(anchor(view)));
        }
        this.checker.step();
        if (!this.checker.enter(span)) {
            return this.abandoned(view, names);
        }
        final CaretRecorder caret = this.checker.caret();
        if (caret != null) {
            caret.expected(span, Expectation.check(scrutinee));
        }
        try {
            final Draft draft = switch (view) {
                case final WildcardPatternView _ -> Draft.of(Draft.Kind.WILDCARD, span, scrutinee);
                case final LiteralPatternView literal -> this.literal(literal, span, scrutinee);
                case final NamePatternView name -> this.path(name, span, scrutinee);
                case final BindingPatternView binding -> this.binding(binding, span, scrutinee, names);
                case final TuplePatternView tuple -> this.tuple(tuple, span, scrutinee, names);
                case final TupleStructPatternView call -> this.call(call, span, scrutinee, names);
                case final StructPatternView struct -> this.struct(struct, span, scrutinee, names);
                case final RangePatternView range -> this.range(range, span, scrutinee, names);
                case final OrPatternView either -> this.either(either, span, scrutinee, names);
            };
            if (draft.kind == Draft.Kind.ERROR) {
                // the pattern would have told the type of the value, so its absence is no mistake of its own
                this.inference.poison(scrutinee);
                return draft;
            }
            return isTest(draft) && this.hasNoValue(scrutinee) ? unmatched(draft) : draft;
        } finally {
            this.checker.leave();
        }
    }

    /**
     * Returns the token that stands for a pattern written over several lines.
     *
     * @param view the pattern
     * @return the operator of a range, else the first token
     * @since 0.2.0
     */
    @NotNull
    private static SyntaxToken anchor(@NotNull final PatternView view) {
        final SyntaxNode syntax = view.syntax();
        if (view instanceof RangePatternView) {
            for (int index = 0; index < syntax.elementCount(); index++) {
                if (syntax.element(index) instanceof final SyntaxToken token && token.text().startsWith("..")) {
                    return token;
                }
            }
        }
        return syntax.firstToken();
    }

    /**
     * Reports whether a pattern compares the value or takes it apart.
     *
     * @param draft the pattern
     * @return {@code false} for a pattern that leaves the test to the patterns inside it or has none
     */
    private static boolean isTest(@NotNull final Draft draft) {
        return draft.kind != Draft.Kind.WILDCARD && draft.kind != Draft.Kind.BINDING
                && draft.kind != Draft.Kind.EITHER;
    }

    /**
     * Reports whether a type has no value, so that nothing can be compared with one.
     *
     * @param type the type
     * @return {@code true} for {@code never}
     */
    private boolean hasNoValue(@NotNull final CheckType type) {
        return this.inference.resolve(type).form() == CheckType.Form.NEVER;
    }

    /**
     * Marks a pattern as one that never matches. That is no mistake: it stands beside the patterns that do, and the
     * values they leave over are still reported.
     *
     * @param pattern the pattern for a value that cannot exist
     * @return a {@link Draft.Kind#NEVER} node around it
     */
    @NotNull
    private static Draft unmatched(@NotNull final Draft pattern) {
        final Draft node = Draft.of(Draft.Kind.NEVER, pattern.span, CheckType.NEVER);
        node.children.add(pattern);
        return node;
    }

    /**
     * Types patterns whose place was reported, so that their names exist.
     *
     * @param views the patterns
     * @param span the span of the pattern around them
     * @param names the names bound so far
     * @return poison
     */
    @NotNull
    private Draft dropped(@NotNull final List<PatternView> views, @NotNull final Span span,
                          @NotNull final Names names) {
        for (final PatternView view : views) {
            this.typed(view, CheckType.ERROR, names);
        }
        return Draft.error(span);
    }

    /**
     * Declares the names of a pattern that is nested too deep to be typed.
     *
     * @param view the pattern
     * @param names the names bound so far
     * @return poison
     */
    @NotNull
    private Draft abandoned(@NotNull final PatternView view, @NotNull final Names names) {
        this.abandon(view.syntax(), names);
        for (final SyntaxNode node : view.syntax().descendants()) {
            this.checker.step();
            this.abandon(node, names);
        }
        return Draft.error(view.syntax().span());
    }

    /**
     * Declares the name that one part of an untyped pattern may bind; nothing is reported for it.
     *
     * @param node the part
     * @param names the names bound so far
     */
    private void abandon(@NotNull final SyntaxNode node, @NotNull final Names names) {
        final BindingPatternView binding = BindingPatternView.TYPE.cast(node);
        final FieldPatternView field = FieldPatternView.TYPE.cast(node);
        final SyntaxToken token = binding != null ? binding.nameToken()
                : field != null && field.isShorthand() ? field.nameToken() : null;
        if (token == null) {
            return;
        }
        final String name = ScriptIdentifiers.normalize(token.text());
        if (names.find(name) == null && names.sharing(name) == null) {
            final LocalScopes.Binding local = this.scopes.declare(name, CheckType.ERROR, false, token.span(), false);
            local.read();
            names.bound.put(name, new Bound(local, token.span()));
        }
    }

    /**
     * Requires that a pattern can match a value of a type.
     *
     * <p>For a type without a value every pattern is as good as another. The node then gets that type, and what its
     * own type left open is no mistake.
     *
     * @param draft the pattern, which becomes poison typed after {@code XINI2405}
     * @param scrutinee the type of the tested value
     * @return the same node
     */
    @NotNull
    private Draft fitted(@NotNull final Draft draft, @NotNull final CheckType scrutinee) {
        if (this.hasNoValue(scrutinee)) {
            if (!this.isBroken(draft)) {
                this.inference.poison(draft.type);
                draft.type = CheckType.NEVER;
                draft.obligation = null;
            }
        } else {
            this.inference.coerce(draft, scrutinee, Inference.Style.PATTERN);
        }
        return draft;
    }

    // ---------------------------------------------------------------------------------- names and literals

    /**
     * Binds a name to the tested value, or to the value a further alternative shares with the first one.
     *
     * @param token the name
     * @param name the normalised name of the local
     * @param span the span of the pattern
     * @param type the type of the tested value
     * @param names the names bound so far
     * @return a {@link Draft.Kind#BINDING} node, or poison for a name that is bound twice
     */
    @NotNull
    private Draft bind(@NotNull final SyntaxToken token, @NotNull final String name, @NotNull final Span span,
                       @NotNull final CheckType type, @NotNull final Names names) {
        final Bound repeated = names.find(name);
        if (repeated != null) {
            this.reports.repeatedBinding(token.span(), CheckReports.bounded(name), repeated.span());
            return Draft.error(span);
        }
        final Names sharing = names.sharing(name);
        final Bound bound;
        if (sharing != null) {
            bound = Objects.requireNonNull(Objects.requireNonNull(sharing.known, "known").get(name), "bound");
            this.unite(name, type, bound.local(), sharing);
            bound.local().renamedAs(LocalScopes.Renaming.NONE);
        } else {
            bound = new Bound(this.declare(token, name, type, names.distinct), token.span());
        }
        names.bound.put(name, bound);
        final Draft node = Draft.of(Draft.Kind.BINDING, span, type);
        node.local = bound.local().id();
        return node;
    }

    /**
     * Reports whether the match arm around a pattern, or the block around it, reads a plain name.
     *
     * @param pattern the syntax of the pattern
     * @param name the normalised name
     * @return {@code true} if an expression there is that name
     * @since 0.2.0
     */
    private boolean isRead(@NotNull final SyntaxNode pattern, @NotNull final String name) {
        SyntaxNode around = pattern;
        while (around.parent() != null && !around.kind().equals(XiniKind.MATCH_ARM.kind())
                && !around.kind().equals(XiniKind.BLOCK_EXPR.kind())) {
            around = around.parent();
        }
        final ArrayDeque<SyntaxNode> open = new ArrayDeque<>();
        open.push(around);
        while (!open.isEmpty()) {
            final SyntaxNode node = open.pop();
            this.checker.step();
            if (node.kind().equals(XiniKind.NAME_EXPR.kind())
                    && name.equals(PathTyping.plainName(new NameExprView(node)))) {
                return true;
            }
            node.children().forEach(open::push);
        }
        return false;
    }

    /**
     * Declares the local of a name.
     *
     * @param token the name
     * @param name the normalised name
     * @param type the type of the tested value
     * @param distinct whether a name that the block declares already is a duplicate
     * @return the local; one that no name reaches after {@code XINI2203}
     */
    @NotNull
    private LocalScopes.Binding declare(@NotNull final SyntaxToken token, @NotNull final String name,
                                        @NotNull final CheckType type, final boolean distinct) {
        final LocalScopes.Binding previous = distinct ? this.scopes.findInBlock(name) : null;
        if (previous != null) {
            this.reports.duplicate(token.span(), name, previous.span());
            return this.scopes.declareHidden(type, token.span(), false);
        }
        return this.scopes.declare(name, type, false, token.span(), false);
    }

    /**
     * Makes the types of one name in two alternatives one, or notes the difference. An alternative for a value that
     * cannot exist never gives the name its value, so the type of the other one counts.
     *
     * @param name the normalised name
     * @param type the type in the further alternative
     * @param local the local that the first alternative declared
     * @param names the names of the further alternative
     */
    private void unite(@NotNull final String name, @NotNull final CheckType type,
                       @NotNull final LocalScopes.Binding local, @NotNull final Names names) {
        final CheckType here = this.inference.resolve(type);
        final CheckType there = this.inference.resolve(local.type());
        if (there.form() == CheckType.Form.NEVER) {
            local.widen(type);
            return;
        }
        if (here.form() == CheckType.Form.NEVER) {
            return;
        }
        if (!here.hasError() && !there.hasError()) {
            if (this.inference.unifyOperands(there, here) != null) {
                return;
            }
            if (names.difference == null) {
                names.difference = "`" + CheckReports.bounded(name) + "` has type `" + this.inference.show(here)
                        + "` here and `" + this.inference.show(there) + "` in the first alternative";
            }
        }
        this.inference.poison(here);
        this.inference.poison(there);
    }

    /**
     * Types a name alone or a name with a pattern behind {@code @}.
     *
     * @param view the pattern
     * @param span its span
     * @param scrutinee the type of the tested value
     * @param names the names bound so far
     * @return the draft node
     */
    @NotNull
    private Draft binding(@NotNull final BindingPatternView view, @NotNull final Span span,
                          @NotNull final CheckType scrutinee, @NotNull final Names names) {
        final SyntaxToken token = view.nameToken();
        final PatternView inner = view.subPattern();
        if (token == null || token.text().isEmpty()) {
            return this.dropped(inner == null ? List.of() : List.of(inner), span, names);
        }
        if (inner != null) {
            final Draft node = this.bind(token, ScriptIdentifiers.normalize(token.text()), span, scrutinee, names);
            final Draft part = this.typed(inner, scrutinee, names);
            if (node.kind == Draft.Kind.BINDING) {
                node.children.add(part);
            }
            return node;
        }
        if (view.syntax().containsError()) {
            this.bind(token, ScriptIdentifiers.normalize(token.text()), span, scrutinee, names);
            return Draft.error(span);
        }
        final String name = ScriptIdentifiers.normalize(token.text());
        if (this.paths.isUndeclared(name)) {
            final Draft word = this.plainWord(name, span, scrutinee);
            if (word != null) {
                return word;
            }
            if (isWord(name)) {
                return this.libraryFunction(name, "constant", span);
            }
            if (Character.isUpperCase(name.codePointAt(0))) {
                this.reports.bindingLooksLikeVariant(token.span(), CheckReports.bounded(name),
                        CheckReports.bounded(this.variantPath(name, scrutinee)));
            }
        } else {
            final PathTyping.Target target = this.paths.visible(name, token.span());
            if (target != null && (target.constant() != null
                    || (target.item() != null && target.item().kind() == ItemKind.CONST))) {
                return this.constant(target, name, span, scrutinee);
            }
            if (target != null && isWord(name) && this.paths.isRanked()) {
                // a new variable of this name would match everything where the reader expects the word of the language
                return this.hidden(name, "constant", describe(target), span);
            }
        }
        return this.bind(token, ScriptIdentifiers.normalize(token.text()), span, scrutinee, names);
    }

    /**
     * Types a plain name that the file does not declare, if the language gives it a meaning.
     *
     * @param name the normalised name, which the file does not declare but may import from the library
     * @param span the span of the name
     * @param scrutinee the type of the tested value
     * @return the draft node, or {@code null} for a name that is no word of the language
     * @since 0.2.0
     */
    @Nullable
    private Draft plainWord(@NotNull final String name, @NotNull final Span span,
                            @NotNull final CheckType scrutinee) {
        final String member = this.paths.preludeName(name);
        final Draft word = this.word(member == null ? name : member, name, span, scrutinee);
        if (word != null && member != null) {
            this.paths.preludeAlias(name, member, span);
        }
        return word;
    }

    /**
     * Types a word that the language gives a meaning: {@code None}, {@code NaN}, {@code Infinity} and the constructors,
     * which need their value.
     *
     * @param name the normalised name in the library
     * @param written the name or the path as the file writes it, for a report
     * @param span the span of the name
     * @param scrutinee the type of the tested value
     * @return the draft node, or {@code null} for any other name
     */
    @Nullable
    private Draft word(@NotNull final String name, @NotNull final String written, @NotNull final Span span,
                       @NotNull final CheckType scrutinee) {
        if (name.equals("None")) {
            return this.fitted(Draft.of(Draft.Kind.OPTIONAL, span,
                    CheckType.optionalOf(this.inference.literals().fresh())), scrutinee);
        }
        if (name.equals("NaN") || name.equals("Infinity")) {
            return this.fitted(this.literals.number(name, span, Expectation.infer(), true), scrutinee);
        }
        if (DataTyping.isConstructor(name)) {
            this.reports.wrongArgumentCount(span, written, 1, 0);
            return Draft.error(span);
        }
        return null;
    }

    /**
     * Reports whether the language gives a name a meaning in a pattern, so that it is never a new variable.
     *
     * @param name the normalised name
     * @return whether it is {@code None}, {@code NaN}, {@code Infinity} or a constructor
     * @since 0.2.0
     */
    private static boolean isWord(@NotNull final String name) {
        return name.equals("None") || name.equals("NaN") || name.equals("Infinity") || DataTyping.isConstructor(name);
    }

    /**
     * Reports a name in a pattern that means something which is no pattern, with the repair for a hidden word.
     *
     * @param name the normalised name as written
     * @param wanted the kind that the position needs
     * @param kind the kind that the name has
     * @param span the span of the name
     * @return poison
     * @since 0.2.0
     */
    @NotNull
    private Draft hidden(@NotNull final String name, @NotNull final String wanted, @NotNull final String kind,
                         @NotNull final Span span) {
        if (DataTyping.isConstructor(name)) {
            this.reports.wrongKind(span, "tuple variant", kind, name, HIDDEN + name + "(...)`");
        } else if (name.equals("None")) {
            this.reports.wrongKind(span, wanted, kind, name, HIDDEN + "None`");
        } else if (isWord(name)) {
            this.reports.wrongKind(span, wanted, kind, name,
                    "a name of this file hides the number; rename the declaration or the import");
        } else {
            this.reports.wrongKind(span, wanted, kind, name);
        }
        return Draft.error(span);
    }

    /**
     * Reports a plain name in a pattern that means a function of the library.
     *
     * @param name the normalised name as written, for which {@link PathTyping#preludeName(String)} has an answer
     * @param wanted the kind that the position needs
     * @param span the span of the name
     * @return poison
     * @since 0.2.0
     */
    @NotNull
    private Draft libraryFunction(@NotNull final String name, @NotNull final String wanted,
                                  @NotNull final Span span) {
        final String member = this.paths.preludeName(name);
        if (member != null) {
            this.paths.preludeAlias(name, member, span);
        }
        return this.hidden(name, wanted, "built-in function", span);
    }

    /**
     * Writes the path of the variant that a capitalised name may be meant for.
     *
     * @param name the normalised name
     * @param scrutinee the type of the tested value
     * @return the path in the tested enum when it has such a variant, otherwise one in an unnamed enum
     */
    @NotNull
    private String variantPath(@NotNull final String name, @NotNull final CheckType scrutinee) {
        final XiniSymbol.Item owner = this.inference.resolve(scrutinee).declaration();
        final TypeTable.EnumType type = owner == null ? null : this.types.enumType(owner);
        if (type != null) {
            this.checker.step();
            if (type.variants().stream().anyMatch(variant -> variant.name().equals(name))) {
                return owner.name().text() + "::" + name;
            }
        }
        return "Enum::" + name;
    }

    /**
     * Types a path, or the name at an end of a range.
     *
     * @param view the pattern
     * @param span its span
     * @param scrutinee the type of the tested value
     * @return the draft node, or poison after a report
     */
    @NotNull
    private Draft path(@NotNull final NamePatternView view, @NotNull final Span span,
                       @NotNull final CheckType scrutinee) {
        if (view.syntax().containsError()) {
            return Draft.error(span);
        }
        if (!view.isQualified() && view.names().size() == 1) {
            final String name = ScriptIdentifiers.normalize(view.names().getFirst().text());
            final Draft word = this.paths.isUndeclared(name) ? this.plainWord(name, span, scrutinee) : null;
            if (word != null) {
                return word;
            }
            if (this.paths.isRanked() && this.paths.preludeName(name) != null) {
                return this.libraryFunction(name, "constant", span);
            }
        }
        if (PathTyping.isPrelude(view.qualifier()) && view.names().size() == 1) {
            final String member = this.paths.preludeMember(view.names().getFirst(), span);
            final Draft word = member == null ? Draft.error(span) : this.word(member, text(view), span, scrutinee);
            if (word != null) {
                return word;
            }
        }
        if (this.paths.isDynamicVariant(view)
                && ValueVariant.find(ScriptIdentifiers.normalize(view.names().getLast().text())) != null) {
            this.reports.wrongKind(span, "constant", "tuple variant", text(view));
            return Draft.error(span);
        }
        final PathTyping.Target target = this.paths.resolve(view.qualifier(), view.names(), span,
                NamePosition.CONSTANT, Expectation.check(scrutinee));
        return target == null ? Draft.error(span) : this.constant(target, text(view), span, scrutinee);
    }

    /**
     * Types a constant, a preprocessor symbol or a variant without fields.
     *
     * @param target what the name means
     * @param text the name or path for reports
     * @param span the span of the name
     * @param scrutinee the type of the tested value
     * @return the draft node, or poison after a report
     */
    @NotNull
    private Draft constant(@NotNull final PathTyping.Target target, @NotNull final String text,
                           @NotNull final Span span, @NotNull final CheckType scrutinee) {
        if (target.variant() < 0 && target.constant() == null && target.builtin() == null && (target.item() == null
                || target.method() != null || target.item().kind() != ItemKind.CONST)) {
            this.reports.wrongKind(span, "constant", describe(target), text);
            return Draft.error(span);
        }
        // the value a pattern compares with is a node of its own
        if (!this.checker.enter(span)) {
            return Draft.error(span);
        }
        final Draft draft;
        try {
            draft = this.paths.use(target, text, span, Expectation.infer());
        } finally {
            this.checker.leave();
        }
        final CheckType declared = draft.type;
        this.fitted(draft, scrutinee);
        if (draft.kind == Draft.Kind.CONSTANT) {
            // a constant that nothing can be compared with is a mistake for a value that cannot exist as well
            this.deferred.add(new Deferred(Deferred.Kind.OPERATOR, BinaryOperator.EQUAL, null,
                    draft.type.form() == CheckType.Form.NEVER ? declared : draft.type, span));
        }
        return draft;
    }

    /**
     * Types a literal.
     *
     * @param view the pattern
     * @param span its span
     * @param scrutinee the type of the tested value; a one-character string is a {@code char} when that is one, and
     *        a unit literal has it when it declares every unit name of the literal
     * @return the draft node, or poison after a report
     */
    @NotNull
    private Draft literal(@NotNull final LiteralPatternView view, @NotNull final Span span,
                          @NotNull final CheckType scrutinee) {
        final SyntaxToken token = view.token();
        final LiteralExprView.Form form = token == null ? null : LiteralTyping.form(token);
        if (token == null || form == null) {
            return Draft.error(span);
        }
        final boolean character = form == LiteralExprView.Form.STRING
                && CheckType.CHAR.equals(this.inference.resolve(scrutinee));
        final Expectation<CheckType> expected = character ? Expectation.check(CheckType.CHAR)
                : form == LiteralExprView.Form.UNIT ? Expectation.check(scrutinee) : Expectation.infer();
        return this.fitted(this.literals.literal(token, form, view.isNegative(), span, expected), scrutinee);
    }

    /**
     * Types a range.
     *
     * @param view the pattern
     * @param span its span
     * @param scrutinee the type of the tested value
     * @param names the names bound so far
     * @return the draft node, or poison after a report
     */
    @NotNull
    private Draft range(@NotNull final RangePatternView view, @NotNull final Span span,
                        @NotNull final CheckType scrutinee, @NotNull final Names names) {
        final Draft start = view.start() == null ? Draft.error(span) : this.typed(view.start(), scrutinee, names);
        // one report is enough when neither end fits
        final CheckType wanted = this.isBroken(start) ? CheckType.ERROR : scrutinee;
        final Draft end = view.end() == null ? Draft.error(span) : this.typed(view.end(), wanted, names);
        if (this.isBroken(start) || this.isBroken(end)) {
            return Draft.error(span);
        }
        if (!this.hasNoValue(scrutinee) && (!isBound(start) || !isBound(end))) {
            // a variant or `None` is an end only for a type that has no ranges
            final CheckType tested = this.inference.resolve(scrutinee);
            if (!view.syntax().containsError() && !tested.hasError()) {
                this.reports.rangePattern(span, this.inference.show(tested));
            }
            return Draft.error(span);
        }
        this.deferred.add(new Deferred(Deferred.Kind.RANGE_PATTERN, null, null, scrutinee, span));
        final BigInteger low = this.position(start, scrutinee);
        final BigInteger high = this.position(end, scrutinee);
        if (low != null && high != null && low.compareTo(high) >= (view.isInclusive() ? 1 : 0)) {
            this.reports.emptyRangePattern(span, view.syntax().text());
            return Draft.error(span);
        }
        final Draft node = Draft.of(Draft.Kind.RANGE, span, scrutinee);
        node.flag = view.isInclusive();
        node.children.add(start);
        node.children.add(end);
        return node;
    }

    /**
     * Reports whether a pattern was reported, or not read by the parser.
     *
     * @param draft the pattern
     * @return {@code true} for poison
     */
    private boolean isBroken(@NotNull final Draft draft) {
        return draft.kind == Draft.Kind.ERROR || this.inference.resolve(draft.type).hasError()
                || (draft.obligation != null && draft.obligation.failed());
    }

    /**
     * Reports whether a pattern is a literal, a constant or a symbol.
     *
     * @param draft the pattern
     * @return {@code true} when a range can hold it
     */
    private static boolean isBound(@NotNull final Draft draft) {
        return draft.kind == Draft.Kind.LITERAL || draft.kind == Draft.Kind.CONSTANT
                || draft.kind == Draft.Kind.SYMBOL;
    }

    /**
     * Returns the position of a literal end of a range.
     *
     * @param draft the end
     * @param scrutinee the type of the tested value
     * @return the position, or {@code null} for a constant, whose value is not looked at, and for other types
     */
    @Nullable
    private BigInteger position(@NotNull final Draft draft, @NotNull final CheckType scrutinee) {
        final XiniValue value = draft.kind != Draft.Kind.LITERAL ? null
                : draft.obligation != null ? draft.obligation.value() : draft.value;
        return value instanceof XiniValue.Int
                || (value != null && CheckType.CHAR.equals(this.inference.resolve(scrutinee)))
                ? CoverageSearch.position(value) : null;
    }

    // ------------------------------------------------------------------------------------------ composites

    /**
     * Fits a composite pattern to the tested value and tells what its parts are tested against.
     *
     * @param node the pattern, which gets its type
     * @param scrutinee the type of the tested value
     * @param form the form of type that the pattern takes apart
     * @param count the number of parts of that type
     * @return the type of each part; error types after {@code XINI2405}
     */
    @NotNull
    private List<CheckType> parts(@NotNull final Draft node, @NotNull final CheckType scrutinee,
                                  @NotNull final CheckType.Form form, final int count) {
        final CheckType tested = this.inference.resolve(scrutinee);
        node.type = scrutinee;
        if (tested.form() == form && tested.arguments().size() == count) {
            return tested.arguments();
        }
        if (tested.form() == CheckType.Form.NEVER) {
            return Collections.nCopies(count, CheckType.NEVER);
        }
        if (!tested.hasError()) {
            final List<CheckType> parts = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                parts.add(this.inference.literals().fresh());
            }
            node.type = switch (form) {
                case OPTIONAL -> CheckType.optionalOf(parts.getFirst());
                case RESULT -> CheckType.resultOf(parts.getFirst(), parts.getLast());
                default -> CheckType.tupleOf(parts);
            };
            if (this.inference.coerce(node, scrutinee, Inference.Style.PATTERN)) {
                return parts;
            }
        }
        return Collections.nCopies(count, CheckType.ERROR);
    }

    /**
     * Types a tuple, or {@code ()}, which the only value of its type always matches.
     *
     * @param view the pattern
     * @param span its span
     * @param scrutinee the type of the tested value
     * @param names the names bound so far
     * @return the draft node, or poison after a report
     */
    @NotNull
    private Draft tuple(@NotNull final TuplePatternView view, @NotNull final Span span,
                        @NotNull final CheckType scrutinee, @NotNull final Names names) {
        final List<PatternView> elements = view.elements();
        if (view.syntax().containsError()) {
            // the number of elements is not known
            return this.dropped(elements, span, names);
        }
        if (elements.size() < 2) {
            if (elements.isEmpty()) {
                return this.fitted(Draft.of(Draft.Kind.WILDCARD, span, CheckType.UNIT), scrutinee);
            }
            final CheckType tested = this.inference.resolve(scrutinee);
            if (!tested.hasError()) {
                // no value is a tuple of one element, so this is a mistake for a value that cannot exist as well
                this.reports.patternType(span, this.inference.show(tested), "(_,)");
            }
            return this.dropped(elements, span, names);
        }
        final Draft node = Draft.of(Draft.Kind.TUPLE, span, scrutinee);
        final List<CheckType> parts = this.parts(node, scrutinee, CheckType.Form.TUPLE, elements.size());
        for (int index = 0; index < elements.size(); index++) {
            node.children.add(this.typed(elements.get(index), parts.get(index), names));
        }
        return node;
    }

    /**
     * Types a name with patterns in parentheses: a constructor of the language or a tuple variant.
     *
     * @param view the pattern
     * @param span its span
     * @param scrutinee the type of the tested value
     * @param names the names bound so far
     * @return the draft node, or poison after a report
     */
    @NotNull
    private Draft call(@NotNull final TupleStructPatternView view, @NotNull final Span span,
                       @NotNull final CheckType scrutinee, @NotNull final Names names) {
        final NamePatternView path = view.name();
        final List<PatternView> elements = view.elements();
        if (path == null || path.syntax().containsError()) {
            return this.dropped(elements, span, names);
        }
        final String name = path.isQualified() || path.names().size() != 1 ? null
                : ScriptIdentifiers.normalize(path.names().getFirst().text());
        final Span nameSpan = path.syntax().span();
        final boolean library = PathTyping.isPrelude(path.qualifier()) && path.names().size() == 1;
        final String member = library ? this.paths.preludeMember(path.names().getFirst(), nameSpan)
                : name == null ? null : this.paths.preludeName(name);
        if (member == null && library) {
            return this.dropped(elements, span, names);
        }
        if (member != null && (DataTyping.isConstructor(member) || member.equals("None"))) {
            if (!library) {
                this.paths.preludeAlias(name, member, nameSpan);
            }
            return this.constructor(member, view, span, scrutinee, names);
        }
        if (member != null && !library && this.paths.isRanked()) {
            final Draft broken = this.libraryFunction(name, "tuple variant", nameSpan);
            this.dropped(elements, span, names);
            return broken;
        }
        final String text = text(path);
        if (this.paths.isDynamicVariant(path)) {
            return this.dynamic(path, view, span, scrutinee, names);
        }
        final PathTyping.Target target = this.paths.resolve(path.qualifier(), path.names(), nameSpan,
                NamePosition.TUPLE_PATTERN, Expectation.check(scrutinee));
        if (target == null) {
            return this.dropped(elements, span, names);
        }
        final TypeTable.Variant variant = target.variant() < 0 ? null : this.paths.variant(target);
        if (variant == null || variant.form() != TypeTable.Form.TUPLE) {
            final String kind = variant == null ? describe(target) : PathTyping.phrase(variant.form());
            if (name != null && this.paths.isRanked()) {
                this.hidden(name, "tuple variant", kind, nameSpan);
            } else {
                this.reports.wrongKind(nameSpan, "tuple variant", kind, text);
            }
            return this.dropped(elements, span, names);
        }
        final List<TypeTable.Field> fields = variant.fields();
        if (elements.size() != fields.size()) {
            if (!view.syntax().containsError()) {
                this.reports.wrongArgumentCount(span, text, fields.size(), elements.size());
            }
            return this.dropped(elements, span, names);
        }
        final XiniSymbol.Item item = Objects.requireNonNull(target.item(), "item");
        final Draft node = Draft.of(Draft.Kind.VARIANT, span, CheckType.declared(item));
        node.item = item;
        node.index = target.variant();
        this.fitted(node, scrutinee);
        for (int index = 0; index < elements.size(); index++) {
            this.part(node, index, elements.get(index), fields.get(index).type(), names);
        }
        return node;
    }

    /**
     * Types a variant of {@code Value} with a pattern for the value inside.
     *
     * @param path the name of the variant behind {@code Value::}
     * @param view the pattern
     * @param span its span
     * @param scrutinee the type of the tested value
     * @param names the names bound so far
     * @return the draft node, or poison after a report
     */
    @NotNull
    private Draft dynamic(@NotNull final NamePatternView path, @NotNull final TupleStructPatternView view,
                          @NotNull final Span span, @NotNull final CheckType scrutinee, @NotNull final Names names) {
        final List<PatternView> elements = view.elements();
        final SyntaxToken token = path.names().getLast();
        final ValueVariant variant = ValueVariant.find(ScriptIdentifiers.normalize(token.text()));
        if (variant == null) {
            this.reports.noMember(token.span(), token.text(), "Value", this.reports.showsHelp()
                    ? NearNames.closest(token.span(), ScriptIdentifiers.normalize(token.text()),
                    Arrays.stream(ValueVariant.values()).map(ValueVariant::text).toList()) : null);
            return this.dropped(elements, span, names);
        }
        if (elements.size() != 1) {
            if (!view.syntax().containsError()) {
                this.reports.wrongArgumentCount(span, text(path), 1, elements.size());
            }
            return this.dropped(elements, span, names);
        }
        final Draft node = Draft.of(Draft.Kind.DYNAMIC, span, CheckType.VALUE);
        node.index = List.of(ValueVariant.values()).indexOf(variant);
        this.fitted(node, scrutinee);
        node.children.add(this.typed(elements.getFirst(), variant.payload(), names));
        return node;
    }

    /**
     * Types {@code Some}, {@code Ok} and {@code Err} with a pattern for their value.
     *
     * @param name the normalised name
     * @param view the pattern
     * @param span its span
     * @param scrutinee the type of the tested value
     * @param names the names bound so far
     * @return the draft node, or poison after a report
     */
    @NotNull
    private Draft constructor(@NotNull final String name, @NotNull final TupleStructPatternView view,
                              @NotNull final Span span, @NotNull final CheckType scrutinee,
                              @NotNull final Names names) {
        final List<PatternView> elements = view.elements();
        final int wanted = name.equals("None") ? 0 : 1;
        if (wanted == 0 || elements.size() != wanted) {
            if (!view.syntax().containsError()) {
                this.reports.wrongArgumentCount(span, text(Objects.requireNonNull(view.name(), "view.name")), wanted,
                        elements.size());
            }
            return this.dropped(elements, span, names);
        }
        final boolean some = name.equals("Some");
        final Draft node = Draft.of(some ? Draft.Kind.OPTIONAL : Draft.Kind.RESULT, span, scrutinee);
        node.flag = name.equals("Ok");
        final List<CheckType> parts = some ? this.parts(node, scrutinee, CheckType.Form.OPTIONAL, 1)
                : this.parts(node, scrutinee, CheckType.Form.RESULT, 2);
        node.children.add(this.typed(elements.getFirst(), name.equals("Err") ? parts.getLast() : parts.getFirst(),
                names));
        return node;
    }

    /**
     * Types the pattern of one field and adds it to the node.
     *
     * @param node the node of the struct or variant
     * @param index the declaration index of the field
     * @param view the pattern of the field
     * @param type the declared type of the field
     * @param names the names bound so far
     */
    private void part(@NotNull final Draft node, final int index, @NotNull final PatternView view,
                      @NotNull final CheckType type, @NotNull final Names names) {
        final Span span = view.syntax().span();
        node.fields.add(index);
        // the record that holds the pattern of a field is one level of the tree
        if (!this.checker.enter(span)) {
            node.children.add(this.abandoned(view, names));
            return;
        }
        try {
            node.children.add(this.typed(view, type, names));
        } finally {
            this.checker.leave();
        }
    }

    /**
     * Types a struct or a variant with named fields.
     *
     * @param view the pattern
     * @param span its span
     * @param scrutinee the type of the tested value
     * @param names the names bound so far
     * @return the draft node, or poison after a report
     */
    @NotNull
    private Draft struct(@NotNull final StructPatternView view, @NotNull final Span span,
                         @NotNull final CheckType scrutinee, @NotNull final Names names) {
        final NamePatternView path = view.name();
        final PathTyping.Target target = path == null || path.syntax().containsError() ? null
                : this.paths.resolve(path.qualifier(), path.names(), path.syntax().span(), NamePosition.STRUCT,
                Expectation.check(scrutinee));
        final String text = path == null ? "" : text(path);
        final Span nameSpan = path == null ? span : path.syntax().span();
        final Draft node = Draft.of(Draft.Kind.STRUCT, span, CheckType.ERROR);
        final List<TypeTable.Field> declared = target == null ? null
                : this.data.declared(target, text, nameSpan, false, node);
        if (declared != null) {
            this.fitted(node, scrutinee);
        }
        final List<FieldPatternView> fields = view.fields();
        final GivenFields given = new GivenFields(this.reports, this.checker.budget(), text, declared,
                fields.stream().map(FieldPatternView::nameToken).filter(Objects::nonNull)
                        .map(token -> ScriptIdentifiers.normalize(token.text())).toList(),
                !view.hasRest() && !view.syntax().containsError());
        boolean valid = this.fields(fields, declared, node, given, names);
        if (declared == null) {
            return Draft.error(span);
        }
        if (view.syntax().containsError()) {
            // a field that the parser could not read is reported there; it is not missing as well
            valid = false;
        } else if (!view.hasRest()) {
            valid &= given.complete(nameSpan, null);
        }
        return valid ? node : Draft.error(span);
    }

    /**
     * Types the fields of a struct pattern in source order.
     *
     * @param fields the written fields
     * @param declared the declared fields, or {@code null} when they are unknown
     * @param node the node that receives the patterns
     * @param given counts and reports the fields
     * @param names the names bound so far
     * @return whether every field is well-formed, declared and given once
     */
    private boolean fields(@NotNull final List<FieldPatternView> fields, @Nullable final List<TypeTable.Field> declared,
                           @NotNull final Draft node, @NotNull final GivenFields given, @NotNull final Names names) {
        boolean valid = true;
        for (final FieldPatternView field : fields) {
            this.checker.step();
            final SyntaxToken token = field.nameToken();
            final String name = token == null ? null : ScriptIdentifiers.normalize(token.text());
            final Integer position = given.position(name);
            final CheckType type = position == null || declared == null ? CheckType.ERROR
                    : declared.get(position).type();
            final int index = position == null ? 0 : position;
            final String meant = name == null || !field.isShorthand() ? null : given.meant(name);
            // the arm reads the field by its right name, so that one is bound and offered
            final boolean renamed = meant != null && names.find(meant) == null && this.scopes.find(meant) == null
                    && this.isRead(field.syntax(), meant) && !this.isRead(field.syntax(), name);
            if (field.pattern() == null && position != null && given.isGiven(position)
                    && names.find(name) != null) {
                // the field was given already, which is the one mistake to report
                valid = false;
            } else if (field.pattern() != null) {
                this.part(node, index, field.pattern(), type, names);
            } else if (token != null && field.isShorthand()) {
                this.shorthand(node, index, token, renamed ? meant : name, type, names);
            } else {
                valid = false;
            }
            if (token == null) {
                valid = false;
                given.skip(null);
            } else {
                // a shorthand also names the local, which keeps its name
                valid &= given.give(token.span(), name,
                        near -> field.pattern() != null || renamed && near.equals(meant) ? near : near + ": " + name);
            }
        }
        return valid;
    }

    /**
     * Binds a field to a local of its own name and adds the pattern to the node.
     *
     * @param node the node of the struct or variant
     * @param index the declaration index of the field
     * @param token the name
     * @param name the normalised name of the local
     * @param type the declared type of the field
     * @param names the names bound so far
     */
    private void shorthand(@NotNull final Draft node, final int index, @NotNull final SyntaxToken token,
                           @NotNull final String name, @NotNull final CheckType type, @NotNull final Names names) {
        node.fields.add(index);
        // the field and the pattern that its name stands for are one level each
        final boolean field = this.checker.enter(token.span());
        final boolean pattern = field && this.checker.enter(token.span());
        final Draft bound = this.bind(token, name, token.span(), type, names);
        final LocalScopes.Binding local = this.scopes.find(name);
        if (local != null && local.span().equals(token.span())) {
            local.renamedAs(LocalScopes.Renaming.FIELD);
        }
        node.children.add(pattern ? bound : Draft.error(token.span()));
        if (pattern) {
            this.checker.leave();
        }
        if (field) {
            this.checker.leave();
        }
    }

    /**
     * Types alternatives, which have to bind the same names with the same types.
     *
     * @param view the pattern
     * @param span its span
     * @param scrutinee the type of the tested value
     * @param names the names bound so far, which receive those of the alternatives
     * @return the draft node, or poison after a report
     */
    @NotNull
    private Draft either(@NotNull final OrPatternView view, @NotNull final Span span,
                         @NotNull final CheckType scrutinee, @NotNull final Names names) {
        final List<PatternView> alternatives = view.alternatives();
        final Draft node = Draft.of(Draft.Kind.EITHER, span, scrutinee);
        final Names first = new Names(names, null, names.distinct);
        boolean valid = alternatives.size() >= 2;
        for (int index = 0; index < alternatives.size(); index++) {
            final PatternView alternative = alternatives.get(index);
            if (index == 0) {
                node.children.add(this.typed(alternative, scrutinee, first));
                continue;
            }
            final Names further = new Names(names, first.bound, names.distinct);
            node.children.add(this.typed(alternative, scrutinee, further));
            final String difference = difference(first, further);
            if (difference != null) {
                valid = false;
                // what the parser could not read may have bound the name
                if (!alternatives.getFirst().syntax().containsError() && !alternative.syntax().containsError()) {
                    this.reports.alternativesDiffer(alternative.syntax().span(), difference);
                }
            }
            further.bound.forEach(names.bound::putIfAbsent);
        }
        first.bound.forEach(names.bound::putIfAbsent);
        return valid ? node : Draft.error(span);
    }

    /**
     * Explains how the names of an alternative differ from those of the first one.
     *
     * @param first the names of the first alternative
     * @param further the names of the other one
     * @return the explanation, or {@code null} when they agree
     */
    @Nullable
    private static String difference(@NotNull final Names first, @NotNull final Names further) {
        if (further.difference != null) {
            return further.difference;
        }
        for (final String name : first.bound.keySet()) {
            if (!further.bound.containsKey(name)) {
                return "this alternative does not bind `" + CheckReports.bounded(name) + "`, the first one does";
            }
        }
        for (final String name : further.bound.keySet()) {
            if (!first.bound.containsKey(name)) {
                return "this alternative binds `" + CheckReports.bounded(name) + "`, the first one does not";
            }
        }
        return null;
    }

    // --------------------------------------------------------------------------------------------- reports

    /**
     * Names what a path means, for a report about its kind.
     *
     * @param target the meaning
     * @return the phrase
     */
    @NotNull
    private static String describe(@NotNull final PathTyping.Target target) {
        if (target.method() != null) {
            return target.method().hasSelf() ? "method" : "associated function";
        }
        return target.item() == null ? "constant" : target.item().kind().phrase();
    }

    /**
     * Writes a path the way a report shows it.
     *
     * @param view the path
     * @return the bounded, normalised text
     */
    @NotNull
    private static String text(@NotNull final NamePatternView view) {
        return PathTyping.pathText(view.qualifier(), view.names());
    }
}
