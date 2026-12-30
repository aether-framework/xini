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
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirPattern;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.BitSet;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Checks that a {@code match} covers every value and that each of its arms can be chosen.
 *
 * <p>The check works on finished patterns, because the type of a literal is settled only when the whole body is known.
 * Uncovered values are reported with examples. A match with a part that was already reported gets no further report.
 *
 * <p>Outside the standard library an enum of the library that later versions extend, such as {@code Value}, has one
 * more variant that no file can name. A match that covers every variant it can name, but has no arm that takes this
 * one, gets a warning instead of an error, because the match works until the library adds a variant. Inside the
 * library every variant is known.
 *
 * <p>The check is bounded. A match that exceeds the bound is an error, since accepting it would let a value without an
 * arm fail at run time; an arm that accepts everything makes the question go away.
 *
 * <p>The instance holds no state between two matches and is confined to the check of one body.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MatchChecker {

    /**
     * Largest number of units one search may use.
     */
    static final long MAX_WORK = 1L << 20;
    /**
     * Largest number of tested parts on the way to one value.
     */
    static final int MAX_COLUMNS = 512;
    /**
     * Largest number of examples in one report.
     */
    static final int MAX_WITNESSES = 3;
    /**
     * Number of nested constructors an example shows.
     */
    static final int MAX_WITNESS_DEPTH = 4;

    /**
     * Declarations of the program.
     */
    @NotNull private final TypeTable types;
    /**
     * Receives the reports.
     */
    @NotNull private final CheckReports reports;
    /**
     * Budget that bounds and cancels the surrounding check.
     */
    @NotNull private final Budget budget;
    /**
     * Builds the change that adds the missing arms, or gives {@code null}.
     *
     * @since 0.2.0
     */
    @NotNull private final BiFunction<HirExpr.Match, Result, Suggestion> repairs;
    /**
     * Whether the checked code belongs to the standard library, which knows every variant of its enums.
     *
     * @since 0.2.0
     */
    private final boolean library;
    /**
     * Tells whether an item around a place silences {@code XINI2409}.
     *
     * @since 0.2.0
     */
    @NotNull private final Predicate<Span> silenced;

    /**
     * Stores what the check needs.
     *
     * @param types the declarations of the program
     * @param reports receives the reports
     * @param budget the budget of the surrounding check
     * @param repairs builds the change that adds the missing arms, or gives {@code null}
     * @param library whether the checked code belongs to the standard library
     * @param silenced tells whether an item around a place silences {@code XINI2409}
     * @throws NullPointerException if an argument is {@code null}
     */
    private MatchChecker(@NotNull final TypeTable types, @NotNull final CheckReports reports,
                         @NotNull final Budget budget,
                         @NotNull final BiFunction<HirExpr.Match, Result, Suggestion> repairs, final boolean library,
                         @NotNull final Predicate<Span> silenced) {
        this.types = Objects.requireNonNull(types, "types");
        this.reports = Objects.requireNonNull(reports, "reports");
        this.budget = Objects.requireNonNull(budget, "budget");
        this.repairs = Objects.requireNonNull(repairs, "repairs");
        this.library = library;
        this.silenced = Objects.requireNonNull(silenced, "silenced");
    }

    /**
     * Creates a checker that offers a change for the missing arms.
     *
     * @param types the declarations of the program
     * @param reports receives the reports
     * @param budget the budget of the surrounding check
     * @param repairs builds the change that adds the missing arms or the catch-all arm, or gives {@code null}
     * @param library whether the checked code belongs to the standard library, which knows every variant of its
     *                enums
     * @param silenced tells whether an item around a place silences {@code XINI2409}
     * @return the checker
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static MatchChecker create(@NotNull final TypeTable types, @NotNull final CheckReports reports,
                               @NotNull final Budget budget,
                               @NotNull final BiFunction<HirExpr.Match, Result, Suggestion> repairs,
                               final boolean library, @NotNull final Predicate<Span> silenced) {
        return new MatchChecker(types, reports, budget, repairs, library, silenced);
    }

    /**
     * Creates a checker for code outside the standard library.
     *
     * @param types the declarations of the program
     * @param reports receives the reports
     * @param budget the budget of the surrounding check
     * @return the checker
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static MatchChecker create(@NotNull final TypeTable types, @NotNull final CheckReports reports,
                               @NotNull final Budget budget) {
        return new MatchChecker(types, reports, budget, (_, _) -> null, false, _ -> false);
    }

    /**
     * Checks one match and reports what is wrong with it.
     *
     * @param match the finished match
     */
    void match(@NotNull final HirExpr.Match match) {
        final CheckType scrutinee = match.scrutinee().type();
        final List<HirPattern> patterns = match.arms().stream().map(HirExpr.Match.Arm::pattern).toList();
        if (scrutinee.hasError() || scrutinee.form() == CheckType.Form.NEVER || this.hasError(patterns)) {
            return;
        }
        final BitSet guarded = new BitSet();
        for (int arm = 0; arm < match.arms().size(); arm++) {
            guarded.set(arm, match.arms().get(arm).guard() != null);
        }
        final Result result = analyse(this.types, this.budget, scrutinee, patterns, guarded, MAX_WORK, this.library);
        if (!result.complete()) {
            if (!hasCatchAll(patterns, guarded)) {
                this.reports.matchTooComplex(match.scrutinee().span());
            }
            return;
        }
        if (!result.witnesses().isEmpty()) {
            final String more = result.moreWitnesses() ? " and more" : "";
            this.reports.nonExhaustiveMatch(match.scrutinee().span(), result.witnesses().stream()
                    .map(witness -> "`" + witness + "`").collect(Collectors.joining(", ", "", more)),
                    this.reports.showsHelp() ? this.repairs.apply(match, result) : null);
        } else if (!result.later().isEmpty() && result.extended() != null
                && !this.silenced.test(match.scrutinee().span())) {
            this.reports.missingCatchAll(match.scrutinee().span(), false, result.extended(), result.later().stream()
                    .map(witness -> "`" + witness + "`").collect(Collectors.joining(", ")),
                    this.reports.showsHelp() ? this.repairs.apply(match, result) : null);
        }
        result.unreachable().stream().forEach(arm -> this.reports.unreachableArm(patterns.get(arm).span()));
    }

    /**
     * Reports whether a pattern accepts every value of its type.
     *
     * @param pattern the finished pattern
     * @return {@code true} when it always matches, and for a pattern with an error, which was reported already
     */
    boolean isIrrefutable(@NotNull final HirPattern pattern) {
        final Result result = this.refute(pattern, true);
        return result.complete() && result.witnesses().isEmpty();
    }

    /**
     * Checks the pattern of a {@code let}, a {@code for} or a closure parameter and reports one that may fail.
     *
     * <p>A pattern that is too large to decide is reported as that, because it may well match every value. Outside
     * the standard library a pattern that accepts every variant of today but not those that later versions add to an
     * enum of the library is {@code XINI2409}: it would become refutable, an error, with the next variant.
     *
     * @param pattern the finished pattern
     */
    void binding(@NotNull final HirPattern pattern) {
        final Result result = this.refute(pattern, this.library);
        if (!result.complete()) {
            this.reports.matchTooComplex(pattern.span());
        } else if (!result.witnesses().isEmpty()) {
            this.reports.refutablePattern(pattern.span());
        } else if (!result.later().isEmpty() && result.extended() != null && !this.silenced.test(pattern.span())) {
            this.reports.missingCatchAll(pattern.span(), true, result.extended(), result.later().stream()
                    .map(witness -> "`" + witness + "`").collect(Collectors.joining(", ")), null);
        }
    }

    /**
     * Finds the values a single pattern does not accept.
     *
     * @param pattern the finished pattern
     * @param library whether every variant of the enums of the library counts as known
     * @return what was found; nothing for a pattern with an error, which was reported already
     */
    @NotNull
    private Result refute(@NotNull final HirPattern pattern, final boolean library) {
        return acceptsAll(pattern) || this.hasError(List.of(pattern))
                ? new Result(true, List.of(), false, new BitSet(), List.of(), List.of(), null)
                : analyse(this.types, this.budget, pattern.type(), List.of(pattern), new BitSet(), MAX_WORK, library);
    }

    /**
     * Finds the uncovered values and the arms that are never chosen, with every variant of the library known.
     *
     * @param types the declarations of the program
     * @param budget the budget that bounds and cancels the search
     * @param scrutinee the resolved type of the tested value
     * @param patterns the finished patterns of the arms
     * @param guarded the positions of the arms with a guard
     * @param maxWork the largest number of units to use
     * @return what was found
     * @throws NullPointerException if a reference is {@code null}
     */
    @NotNull
    static Result analyse(@NotNull final TypeTable types, @NotNull final Budget budget,
                          @NotNull final CheckType scrutinee, @NotNull final List<HirPattern> patterns,
                          @NotNull final BitSet guarded, final long maxWork) {
        return analyse(types, budget, scrutinee, patterns, guarded, maxWork, true);
    }

    /**
     * Finds the uncovered values and the arms that are never chosen.
     *
     * @param types the declarations of the program
     * @param budget the budget that bounds and cancels the search
     * @param scrutinee the resolved type of the tested value
     * @param patterns the finished patterns of the arms
     * @param guarded the positions of the arms with a guard
     * @param maxWork the largest number of units to use
     * @param library whether the match belongs to the standard library; outside it an enum of the library that later
     *                versions extend has one more variant, which only a catch-all covers
     * @return what was found
     * @throws NullPointerException if a reference is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static Result analyse(@NotNull final TypeTable types, @NotNull final Budget budget,
                          @NotNull final CheckType scrutinee, @NotNull final List<HirPattern> patterns,
                          @NotNull final BitSet guarded, final long maxWork, final boolean library) {
        final CoverageSearch search = new CoverageSearch(types, budget, maxWork, hasCatchAll(patterns, guarded),
                library);
        if (!search.run(scrutinee, patterns, guarded)) {
            return new Result(false, List.of(), false, new BitSet(), List.of(), List.of(), null);
        }
        final List<String> witnesses = search.witnesses();
        final List<String> later = search.later();
        final BitSet unreachable = new BitSet();
        unreachable.set(0, patterns.size());
        unreachable.andNot(search.chosen());
        return new Result(true, witnesses.subList(0, Math.min(witnesses.size(), MAX_WITNESSES)),
                witnesses.size() > MAX_WITNESSES, unreachable, search.met(),
                later.subList(0, Math.min(later.size(), MAX_WITNESSES)), search.extended());
    }

    /**
     * Reports whether an arm without a guard accepts everything by its form alone.
     *
     * @param patterns the patterns of the arms
     * @param guarded the positions of the arms with a guard
     * @return {@code true} when such an arm exists
     */
    private static boolean hasCatchAll(@NotNull final List<HirPattern> patterns, @NotNull final BitSet guarded) {
        for (int arm = 0; arm < patterns.size(); arm++) {
            if (!guarded.get(arm) && acceptsAll(patterns.get(arm))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a pattern accepts everything by its form alone.
     *
     * <p>The nesting of patterns is bounded by the checker, so the recursion is too.
     *
     * @param pattern the pattern
     * @return {@code true} when no part of it tests anything
     */
    private static boolean acceptsAll(@NotNull final HirPattern pattern) {
        return switch (pattern) {
            case final HirPattern.Wildcard _ -> true;
            case final HirPattern.Binding binding -> binding.pattern() == null || acceptsAll(binding.pattern());
            case final HirPattern.Tuple tuple -> tuple.elements().stream().allMatch(MatchChecker::acceptsAll);
            case final HirPattern.Struct struct ->
                    struct.fields().stream().allMatch(field -> acceptsAll(field.pattern()));
            case final HirPattern.Or either -> either.alternatives().stream().anyMatch(MatchChecker::acceptsAll);
            case final HirPattern.Literal _, final HirPattern.Constant _, final HirPattern.Range _,
                    final HirPattern.OptionalOf _, final HirPattern.ResultOf _, final HirPattern.Variant _,
                    final HirPattern.DynamicValue _, final HirPattern.Never _, final HirPattern.Error _ -> false;
        };
    }

    /**
     * Reports whether a pattern, or any pattern inside it, stands for something that was reported already.
     *
     * @param patterns the patterns
     * @return {@code true} when an error is inside
     */
    private boolean hasError(@NotNull final List<HirPattern> patterns) {
        final ArrayDeque<HirPattern> pending = new ArrayDeque<>(patterns);
        while (!pending.isEmpty()) {
            final HirPattern pattern = pending.pop();
            this.budget.step();
            if (pattern.type().hasError()) {
                return true;
            }
            parts(pattern).forEach(pending::push);
        }
        return false;
    }

    /**
     * Lists the patterns directly inside a pattern.
     *
     * @param pattern the pattern
     * @return the inner patterns in source order
     */
    @NotNull
    private static List<HirPattern> parts(@NotNull final HirPattern pattern) {
        return switch (pattern) {
            case final HirPattern.Binding binding when binding.pattern() != null -> List.of(binding.pattern());
            case final HirPattern.Range range -> List.of(range.start(), range.end());
            case final HirPattern.Tuple tuple -> tuple.elements();
            case final HirPattern.OptionalOf optional when optional.value() != null -> List.of(optional.value());
            case final HirPattern.ResultOf result -> List.of(result.value());
            case final HirPattern.Struct struct ->
                    struct.fields().stream().map(HirPattern.FieldPattern::pattern).toList();
            case final HirPattern.Variant variant ->
                    variant.fields().stream().map(HirPattern.FieldPattern::pattern).toList();
            case final HirPattern.DynamicValue dynamic -> List.of(dynamic.value());
            case final HirPattern.Or either -> either.alternatives();
            case final HirPattern.Wildcard _, final HirPattern.Binding _, final HirPattern.Literal _,
                    final HirPattern.Constant _, final HirPattern.OptionalOf _, final HirPattern.Never _,
                    final HirPattern.Error _ -> List.of();
        };
    }

    /**
     * What a search found.
     *
     * @param complete whether the search ended within its bounds; the other components are empty otherwise
     * @param witnesses examples of uncovered values in the order of their declaration or size, at most
     *                  {@link #MAX_WITNESSES}; empty when every value is covered
     * @param moreWitnesses whether further examples exist
     * @param unreachable the positions of the arms that are never chosen
     * @param declared the declared types whose names the examples can hold
     * @param later examples of values that only the variants of later versions of a library enum make, at most
     *              {@link #MAX_WITNESSES}; empty inside the library and when a catch-all covers them
     * @param extended the name of the first library enum that later versions extend and that the search met, or
     *                 {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Result(boolean complete, @NotNull @Unmodifiable List<String> witnesses, boolean moreWitnesses,
                  @NotNull BitSet unreachable, @NotNull @Unmodifiable List<XiniSymbol.Item> declared,
                  @NotNull @Unmodifiable List<String> later, @Nullable String extended) {

        /**
         * Copies the collections.
         *
         * @throws NullPointerException if a reference is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Result {
            witnesses = List.copyOf(witnesses);
            unreachable = (BitSet) unreachable.clone();
            declared = List.copyOf(declared);
            later = List.copyOf(later);
        }
    }
}
