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
import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.ClassifiedLiteral;
import de.splatgames.aether.xini.model.value.Conformance;
import de.splatgames.aether.xini.model.value.DecodedString;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.LiteralFinding;
import de.splatgames.aether.xini.model.value.StringLiterals;
import de.splatgames.aether.xini.model.value.UnitLiterals;
import de.splatgames.aether.xini.model.value.ValueFinding;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import de.splatgames.aether.xini.syntax.view.value.StringValueView;
import de.splatgames.aether.xini.syntax.view.script.expression.LiteralExprView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Types the literal forms of a script body and adapts numbers to their position.
 *
 * <p>Number classification, adaptation and string decoding are implemented once, by the value chapter of the model;
 * the typing here calls them and maps their outcomes to script diagnostics. An unsuffixed number is adaptable: with an
 * expected type that is an atom it conforms to that type at once, and without one it becomes a literal variable with
 * an obligation (see {@link LiteralVariables}). A suffixed number, a boolean, a duration, a size and a string have a
 * type of their own.
 *
 * <p>A unit literal gets its quantity type from the expected type when that type declares every unit name of the
 * literal, and otherwise from the one quantity type in scope that declares them all. Its value is evaluated by the
 * model's unit literal rules, with one evaluator per quantity type for the life of the instance.
 *
 * <p>No script parser stage reports a malformed escape of a string literal, so the decoding here is where an unknown
 * escape, a malformed Unicode escape, a surrogate escape and a code point beyond U+10FFFF are found; they are
 * reported with the value chapter's codes. The mapping of a finding to a code mirrors the one the model applies to
 * configuration values.
 *
 * <p>Text a script controls is charged to the budget before it is decoded: one step for every 64 UTF-16 units.
 *
 * <p>The instance is confined to the checker that owns it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LiteralTyping {

    /**
     * Number of UTF-16 units that cost one budget step.
     */
    private static final int UNITS_PER_STEP = 64;
    /**
     * Most unit names compared with an unknown one for a suggestion.
     */
    private static final int MAX_UNIT_CANDIDATES = 64;
    /**
     * Largest edit distance of a suggested unit name.
     */
    private static final int MAX_UNIT_DISTANCE = 2;
    /**
     * Help for a unit name that a duration or a size spells differently, by the mistaken name.
     */
    private static final Map<String, String> BUILT_IN_SPELLINGS = Map.ofEntries(
            Map.entry("sec", "seconds of a `duration` are `s`"),
            Map.entry("second", "seconds of a `duration` are `s`"),
            Map.entry("seconds", "seconds of a `duration` are `s`"),
            Map.entry("minute", "minutes of a `duration` are `min`"),
            Map.entry("minutes", "minutes of a `duration` are `min`"),
            Map.entry("mins", "minutes of a `duration` are `min`"),
            Map.entry("hour", "hours of a `duration` are `h`"),
            Map.entry("hours", "hours of a `duration` are `h`"),
            Map.entry("hr", "hours of a `duration` are `h`"),
            Map.entry("msec", "milliseconds of a `duration` are `ms`"),
            Map.entry("millis", "milliseconds of a `duration` are `ms`"),
            Map.entry("byte", "bytes of a `size` are `B`"),
            Map.entry("bytes", "bytes of a `size` are `B`"));
    /**
     * Report sink.
     */
    @NotNull private final CheckReports reports;
    /**
     * Type solver.
     */
    @NotNull private final Inference inference;
    /**
     * Budget charged for literal text.
     */
    @NotNull private final Budget budget;
    /**
     * Quantity types in scope, asked for on the first unit literal.
     */
    @NotNull private final Supplier<List<CheckType>> quantities;
    /**
     * The same types by rank, of which the first with a type for the literal decides.
     *
     * @since 0.2.0
     */
    @NotNull private final Supplier<List<List<CheckType>>> ranks;
    /**
     * How the file spells a quantity type that is in scope.
     */
    @NotNull private final Function<CheckType, String> spellings;
    /**
     * Whether a quantity type with errors in its declaration resolved a unit of a name.
     */
    @NotNull private final Predicate<String> withheld;

    /**
     * Told about each unit that the search of the types in scope found, because no expectation named its type.
     */
    @NotNull private final BiConsumer<String, Span> scoped;
    /**
     * Unit literal evaluators by quantity type, created on first use.
     */
    @NotNull private final Map<CheckType, UnitLiterals> evaluators = new HashMap<>();

    /**
     * Stores the collaborators.
     *
     * @param reports report sink
     * @param inference type solver
     * @param budget budget charged for literal text
     * @param quantities the quantity types in scope, see {@link CheckEnvironment#quantitiesInScope()}
     * @param ranks the same types by rank, see {@link CheckEnvironment#quantityRanks()}
     * @param spellings how the file writes one of them
     * @param withheld whether a quantity type with errors in its declaration resolved a unit of a name
     * @param scoped told about a unit that was found by the search of the types in scope
     * @throws NullPointerException if an argument is {@code null}
     */
    LiteralTyping(@NotNull final CheckReports reports, @NotNull final Inference inference,
                  @NotNull final Budget budget, @NotNull final Supplier<List<CheckType>> quantities,
                  @NotNull final Supplier<List<List<CheckType>>> ranks,
                  @NotNull final Function<CheckType, String> spellings,
                  @NotNull final Predicate<String> withheld, @NotNull final BiConsumer<String, Span> scoped) {
        this.reports = Objects.requireNonNull(reports, "reports");
        this.inference = Objects.requireNonNull(inference, "inference");
        this.budget = Objects.requireNonNull(budget, "budget");
        this.quantities = Objects.requireNonNull(quantities, "quantities");
        this.ranks = Objects.requireNonNull(ranks, "ranks");
        this.spellings = Objects.requireNonNull(spellings, "spellings");
        this.withheld = Objects.requireNonNull(withheld, "withheld");
        this.scoped = Objects.requireNonNull(scoped, "scoped");
    }

    /**
     * Types one literal expression.
     *
     * @param view the literal
     * @param span the span of the literal
     * @param expected the expectation that flows into the literal
     * @return the draft node; poison after a diagnostic or a syntax error
     */
    @NotNull
    Draft literal(@NotNull final LiteralExprView view, @NotNull final Span span,
                  @NotNull final Expectation<CheckType> expected) {
        final SyntaxToken token = view.token();
        final LiteralExprView.Form form = view.form();
        return token == null || form == null ? Draft.error(span) : this.literal(token, form, false, span, expected);
    }

    /**
     * Types one literal given by its token.
     *
     * @param token the token of the literal
     * @param form the form of the literal
     * @param negative whether a {@code -} stands before a number, a duration, a size or a unit literal
     * @param span the span of the literal, the sign included
     * @param expected the expectation that flows into the literal
     * @return the draft node; poison after a diagnostic or a syntax error
     */
    @NotNull
    Draft literal(@NotNull final SyntaxToken token, @NotNull final LiteralExprView.Form form, final boolean negative,
                  @NotNull final Span span, @NotNull final Expectation<CheckType> expected) {
        final String text = negative ? "-" + token.text() : token.text();
        this.budget.step(text.length() / UNITS_PER_STEP);
        return switch (form) {
            case TRUE -> fixed(span, XiniValue.of(true), CheckType.BOOLEAN);
            case FALSE -> fixed(span, XiniValue.of(false), CheckType.BOOLEAN);
            case INTEGER -> this.number(text, span, expected, false);
            case DECIMAL -> this.number(text, span, expected, true);
            case DURATION -> this.temporal(text, span, CheckType.DURATION);
            case SIZE -> this.temporal(text, span, CheckType.SIZE);
            case STRING, RAW_STRING, TEXT_BLOCK, RAW_TEXT_BLOCK -> this.string(token, form, span, expected);
            case UNIT -> this.unit(text, span, expected);
        };
    }

    /**
     * Reports whether a minus directly before a literal belongs to it.
     *
     * @param form the form of the literal, or {@code null} when it is not known
     * @return whether the form is a number, a duration, a size or a unit literal
     */
    static boolean takesSign(@Nullable final LiteralExprView.Form form) {
        return form == LiteralExprView.Form.INTEGER || form == LiteralExprView.Form.DECIMAL
                || form == LiteralExprView.Form.DURATION || form == LiteralExprView.Form.SIZE
                || form == LiteralExprView.Form.UNIT;
    }

    /**
     * Finds the form of a literal in a pattern, which has a view of its own without this answer.
     *
     * @param token the token of the literal
     * @return the form that {@link LiteralExprView#form()} gives the same token, or {@code null} for a token that is
     *         no literal of a pattern
     */
    @Nullable
    static LiteralExprView.Form form(@NotNull final SyntaxToken token) {
        return switch (XiniKind.of(token.kind())) {
            case INT_LITERAL -> LiteralExprView.Form.INTEGER;
            case FLOAT_LITERAL -> LiteralExprView.Form.DECIMAL;
            case DURATION_LITERAL -> LiteralExprView.Form.DURATION;
            case SIZE_LITERAL -> LiteralExprView.Form.SIZE;
            case UNIT_LITERAL -> LiteralExprView.Form.UNIT;
            case TRUE -> LiteralExprView.Form.TRUE;
            case FALSE -> LiteralExprView.Form.FALSE;
            case STRING -> LiteralExprView.Form.STRING;
            case RAW_STRING -> LiteralExprView.Form.RAW_STRING;
            default -> null;
        };
    }

    /**
     * Types a number given as source text.
     *
     * @param text the digits, a leading {@code -} included
     * @param span the span reported for the literal
     * @param expected the expectation that flows into the literal
     * @param decimalForm whether the token is a decimal literal, which selects the type named when it is out of range
     * @return the draft node; poison after a diagnostic
     */
    @NotNull
    Draft number(@NotNull final String text, @NotNull final Span span,
                 @NotNull final Expectation<CheckType> expected, final boolean decimalForm) {
        final ClassifiedLiteral classified = LiteralClassifier.classify(text);
        boolean outOfRange = false;
        for (final LiteralFinding finding : classified.findings()) {
            switch (finding.kind()) {
                case LOWERCASE_LONG_SUFFIX -> this.reports.lowercaseLongSuffix(span);
                case DOUBLE_SUFFIX_LOOKS_LIKE_UNIT -> this.reports.doubleSuffixLooksLikeUnit(span, text,
                        Objects.requireNonNull(finding.detail(), "detail"));
                case NUMBER_OUT_OF_RANGE -> outOfRange = true;
                default -> {
                }
            }
        }
        final XiniValue value = classified.value();
        if (value == null) {
            if (outOfRange) {
                this.reports.literalDoesNotFit(span, text, decimalForm ? "double" : "long");
            }
            return Draft.error(span);
        }
        if (!(value instanceof XiniValue.Int) && !(value instanceof XiniValue.Real)) {
            this.reports.bug(span, "a number literal was classified as " + value.kind());
            return Draft.error(span);
        }
        if (!value.isAdaptable()) {
            return fixed(span, value, CheckType.of(value.type()));
        }
        return this.adaptable(value, text, span, expected, Draft.Kind.LITERAL, null);
    }

    /**
     * Types a duration or size literal, which has a type of its own.
     *
     * @param text token text
     * @param span the span of the literal
     * @param type {@link CheckType#DURATION} or {@link CheckType#SIZE}
     * @return the draft node; poison after a diagnostic
     */
    @NotNull
    private Draft temporal(@NotNull final String text, @NotNull final Span span, @NotNull final CheckType type) {
        final ClassifiedLiteral classified = LiteralClassifier.classify(text);
        final XiniValue value = classified.value();
        if (value == null || !type.atom().equals(value.type())) {
            // the classifier takes a literal that breaks a unit rule for text, so the rule is asked for here
            final boolean size = CheckType.SIZE.equals(type);
            final UnitLiterals.Outcome outcome =
                    (size ? UnitLiterals.SIZE : UnitLiterals.DURATION).evaluate(text).outcome();
            if (outcome == UnitLiterals.Outcome.VALUE
                    || !this.refusedUnit(outcome, text, span, type.name(), size ? "B" : "ns")) {
                this.reports.bug(span, "a literal of type " + type.name() + " was " + outcome);
            }
            return Draft.error(span);
        }
        for (final LiteralFinding finding : classified.findings()) {
            if (finding.kind() == LiteralFinding.Kind.DECIMAL_KILOBYTE) {
                this.reports.decimalKilobyte(span);
            }
        }
        return fixed(span, value, type);
    }

    /**
     * Types a unit literal of a quantity type and evaluates it.
     *
     * <p>The value is the count of base units, without the source spelling, so two spellings of one amount give
     * equal nodes. A literal whose units break the order or fraction rules is {@code XINI2324}, and one whose count
     * the base type cannot hold is {@code XINI2303}.
     *
     * @param text token text, a leading {@code -} included
     * @param span the span of the literal
     * @param expected the expectation that flows into the literal
     * @return the draft node; poison after a diagnostic
     */
    @NotNull
    private Draft unit(@NotNull final String text, @NotNull final Span span,
                       @NotNull final Expectation<CheckType> expected) {
        final UnitLiteralShape shape = UnitLiteralShape.split(text);
        if (shape == null) {
            this.reports.bug(span, "a unit literal token does not split into amounts and units");
            return Draft.error(span);
        }
        final CheckType type = this.quantityOf(shape, span, expected);
        if (type == null) {
            return Draft.error(span);
        }
        final UnitLiterals evaluator = this.evaluator(type);
        final UnitLiterals.Evaluation evaluation = evaluator.evaluate(shape);
        final BigInteger count = evaluation.count();
        if (evaluation.outcome() == UnitLiterals.Outcome.VALUE) {
            return fixed(span, XiniValue.of(XiniQuantity.of(evaluator.type(), Objects.requireNonNull(count,
                    "count"))), type);
        }
        if (!this.refusedUnit(evaluation.outcome(), text, span, type.name(), evaluator.units().getLast())) {
            this.reports.bug(span, "a unit literal of a declared quantity type was " + evaluation.outcome());
        }
        return Draft.error(span);
    }

    /**
     * Reports a unit literal of a known type that breaks a rule of amounts and units.
     *
     * @param outcome the rule it breaks
     * @param text token text, a leading {@code -} included
     * @param span the span of the literal
     * @param type display name of the type
     * @param baseUnit name of the smallest unit of the type
     * @return whether the outcome is a mistake of the file; {@code false} without a report for an outcome that a
     *         literal of a known type cannot have
     * @since 0.2.0
     */
    private boolean refusedUnit(@NotNull final UnitLiterals.Outcome outcome, @NotNull final String text,
                                @NotNull final Span span, @NotNull final String type,
                                @NotNull final String baseUnit) {
        switch (outcome) {
            case NOT_DESCENDING -> this.reports.malformedUnitLiteral(span, text, type,
                    "units not in descending order",
                    "write the amounts from the largest unit to the smallest, each unit at most once");
            case FRACTION_NOT_LAST -> this.reports.malformedUnitLiteral(span, text, type,
                    "a fraction before the last amount", "write a fraction in only the last amount");
            case NOT_WHOLE -> this.reports.malformedUnitLiteral(span, text, type,
                    "a fraction that is no whole number of `" + baseUnit + "`", null);
            case TOO_MANY_PARTS -> this.reports.malformedUnitLiteral(span, text, type, "more than one amount",
                    "write one amount with one unit, such as `1.5MB`");
            // only a size has no sign
            case OUT_OF_RANGE, SIGN_NOT_ALLOWED -> this.reports.literalDoesNotFit(span, text, type);
            case VALUE, NOT_UNIT_SHAPED, UNKNOWN_UNIT -> {
                return false;
            }
        }
        return true;
    }

    /**
     * Decides the quantity type of a unit literal by rule Q2: the expected type when it declares every unit name,
     * else the one quantity type in scope that does, where an own type of the file comes before an imported one.
     *
     * @param shape the split literal
     * @param span the span of the literal
     * @param expected the expectation that flows into the literal
     * @return the quantity type, or {@code null} after a report or under an expectation that is already an error
     */
    @Nullable
    private CheckType quantityOf(@NotNull final UnitLiteralShape shape, @NotNull final Span span,
                                 @NotNull final Expectation<CheckType> expected) {
        if (expected instanceof final Expectation.Check<CheckType> check) {
            CheckType target = this.inference.resolve(check.expected());
            if (target.hasError()) {
                return null;
            }
            if (target.form() == CheckType.Form.OPTIONAL) {
                // the literal has the type inside one `?`; the ordinary rule for an optional follows
                target = this.inference.resolve(target.arguments().getFirst());
            }
            if (this.declaresAll(target, shape)) {
                return target;
            }
        }
        for (final List<CheckType> rank : this.ranks.get()) {
            final List<CheckType> found = rank.stream().filter(type -> this.declaresAll(type, shape)).limit(2).toList();
            if (found.size() > 1) {
                this.reports.ambiguousUnit(span, shape.unit(0), this.candidate(found.get(0)),
                        this.candidate(found.get(1)));
                return null;
            }
            if (!found.isEmpty()) {
                for (int index = 0; index < shape.size(); index++) {
                    this.scoped.accept(shape.unit(index), span);
                }
                return found.getFirst();
            }
        }
        this.undeclared(shape, span);
        return null;
    }

    /**
     * Reports a unit literal whose units no quantity type in scope declares together.
     *
     * <p>The candidates in scope are narrowed unit by unit, so the unit reported by {@code XINI2211} is the first one
     * that no candidate left declares together with the units before it.
     *
     * @param shape the split literal
     * @param span the span of the literal
     * @since 0.2.0
     */
    private void undeclared(@NotNull final UnitLiteralShape shape, @NotNull final Span span) {
        final List<CheckType> inScope = this.quantities.get();
        List<CheckType> candidates = inScope;
        for (int index = 0; index < shape.size(); index++) {
            final String unit = shape.unit(index);
            final List<CheckType> remaining = new ArrayList<>(candidates.size());
            for (final CheckType candidate : candidates) {
                if (this.evaluator(candidate).factor(unit) != null) {
                    remaining.add(candidate);
                }
            }
            if (remaining.isEmpty()) {
                if (this.withheld.test(unit)) {
                    // a declaration with errors resolved this unit; its own report is the only one
                    return;
                }
                if (index == 0 && isCompoundSize(shape)) {
                    // the lexer knows a size by its one amount, so a size with several looks like a quantity
                    this.refusedUnit(UnitLiterals.Outcome.TOO_MANY_PARTS, shape.text(), span, CheckType.SIZE.name(),
                            "B");
                    return;
                }
                final boolean declared = this.isDeclared(unit, inScope);
                this.reports.unknownUnit(span, unit, declared ? index == 1 ? shape.unit(0) : "" : null,
                        this.unitHelp(unit, inScope));
                return;
            }
            candidates = remaining;
        }
    }

    /**
     * Reports whether a literal has several amounts and every unit is one of {@code size}.
     *
     * @param shape the split literal
     * @return whether the literal was meant as a size
     * @since 0.2.0
     */
    private static boolean isCompoundSize(@NotNull final UnitLiteralShape shape) {
        for (int index = 0; index < shape.size(); index++) {
            if (UnitLiterals.SIZE.factor(shape.unit(index)) == null) {
                return false;
            }
        }
        return shape.size() > 1;
    }

    /**
     * Reports whether a type is a quantity type that declares every unit name of a unit-literal token.
     *
     * @param type the resolved type
     * @param token the token of the unit literal, without a sign
     * @return whether a literal under this expectation gets this type by rule Q2 step 1
     */
    boolean declaresAll(@NotNull final CheckType type, @NotNull final SyntaxToken token) {
        final String text = token.text();
        this.budget.step(text.length() / UNITS_PER_STEP);
        final UnitLiteralShape shape = UnitLiteralShape.split(text);
        return shape != null && this.declaresAll(type, shape);
    }

    /**
     * Reports whether a unit-literal token has a type without help from the operand beside it, without a report.
     *
     * @param token the token of the unit literal, without a sign
     * @param expected the expectation the literal would see
     * @return whether rule Q2 step 1 or step 3 gives it exactly one type
     */
    boolean typesAlone(@NotNull final SyntaxToken token, @NotNull final Expectation<CheckType> expected) {
        final String text = token.text();
        this.budget.step(text.length() / UNITS_PER_STEP);
        final UnitLiteralShape shape = UnitLiteralShape.split(text);
        if (shape == null) {
            return false;
        }
        if (expected instanceof final Expectation.Check<CheckType> check
                && this.declaresAll(this.inference.resolve(check.expected()), shape)) {
            return true;
        }
        int found = 0;
        for (final CheckType candidate : this.quantities.get()) {
            if (this.declaresAll(candidate, shape) && ++found > 1) {
                return false;
            }
        }
        return found == 1;
    }

    /**
     * Reports whether a type is a quantity type that declares every unit name of a literal.
     *
     * @param type the resolved type
     * @param shape the split literal
     * @return whether rule Q2 step 1 gives the literal this type
     */
    private boolean declaresAll(@NotNull final CheckType type, @NotNull final UnitLiteralShape shape) {
        final XiniType atom = type.form() == CheckType.Form.ATOM ? type.atom() : null;
        if (atom == null || atom.kind() != XiniValueKind.QUANTITY || atom.isOptional() || atom.units().isEmpty()) {
            return false;
        }
        final UnitLiterals evaluator = this.evaluator(type);
        for (int index = 0; index < shape.size(); index++) {
            if (evaluator.factor(shape.unit(index)) == null) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a type is a quantity type that declares a unit name.
     *
     * @param type the resolved type
     * @param unit the unit name
     * @return whether the type is a quantity atom with units, one of them named {@code unit}
     */
    boolean declaresUnit(@NotNull final CheckType type, @NotNull final String unit) {
        final XiniType atom = type.form() == CheckType.Form.ATOM ? type.atom() : null;
        return atom != null && atom.kind() == XiniValueKind.QUANTITY && !atom.isOptional() && !atom.units().isEmpty()
                && this.evaluator(type).factor(unit) != null;
    }

    /**
     * Returns the evaluator of a quantity type, creating it on first use.
     *
     * @param type a quantity atom with units
     * @return its evaluator
     */
    @NotNull
    UnitLiterals evaluator(@NotNull final CheckType type) {
        return this.evaluators.computeIfAbsent(type, quantity -> UnitLiterals.of(quantity.toKeyType()));
    }

    /**
     * Describes a quantity type for {@code XINI2212}.
     *
     * @param type the quantity type in scope
     * @return its display name, the way the file writes it and its declaring file
     */
    @NotNull
    CheckReports.Candidate candidate(@NotNull final CheckType type) {
        return new CheckReports.Candidate(type.name(), this.spellings.apply(type), type.origin());
    }

    /**
     * Reports whether some quantity type in scope declares a unit name.
     *
     * @param unit the unit name
     * @param inScope the quantity types in scope
     * @return whether one of them has the unit
     */
    private boolean isDeclared(@NotNull final String unit, @NotNull final List<CheckType> inScope) {
        for (final CheckType candidate : inScope) {
            if (this.evaluator(candidate).factor(unit) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Finds the help for a unit name that no quantity type in scope declares at all.
     *
     * @param unit the unit name
     * @param inScope the quantity types in scope
     * @return the nearest unit name in scope, or the spelling of a duration or size unit; {@code null} when there is
     *         none, and also when a type declares the unit, because the headline then says what is wrong
     */
    @Nullable
    private String unitHelp(@NotNull final String unit, @NotNull final List<CheckType> inScope) {
        String nearest = null;
        int best = MAX_UNIT_DISTANCE + 1;
        int compared = 0;
        for (final CheckType candidate : inScope) {
            for (final String name : this.evaluator(candidate).units()) {
                if (name.equals(unit)) {
                    return null;
                }
                if (compared < MAX_UNIT_CANDIDATES) {
                    compared++;
                    final int distance = EditDistance.distance(unit, name, MAX_UNIT_DISTANCE);
                    if (distance < best) {
                        best = distance;
                        nearest = name;
                    }
                }
            }
        }
        return nearest != null ? "did you mean `" + nearest + "`?" : BUILT_IN_SPELLINGS.get(unit);
    }

    /**
     * Types a string literal, and a one-character string where a {@code char} is expected.
     *
     * @param token the string token
     * @param form the string form
     * @param span the span of the literal
     * @param expected the expectation that flows into the literal
     * @return the draft node; poison after a diagnostic or a syntax error
     */
    @NotNull
    private Draft string(@NotNull final SyntaxToken token, @NotNull final LiteralExprView.Form form,
                         @NotNull final Span span, @NotNull final Expectation<CheckType> expected) {
        final DecodedString decoded = StringLiterals.decode(StringValueView.Form.valueOf(form.name()), token.text());
        if (decoded.outcome() == DecodedString.Outcome.INVALID_ESCAPE) {
            this.escapes(token.span(), decoded, token.text());
            return Draft.error(span);
        }
        if (!decoded.isDecoded()) {
            return Draft.error(span);
        }
        this.escapes(token.span(), decoded, token.text());
        final XiniValue text = XiniValue.of(decoded.value());
        final CheckType target = expected instanceof final Expectation.Check<CheckType> check
                ? this.inference.resolve(check.expected()) : null;
        if (target == null || !CheckType.CHAR.equals(target)) {
            return fixed(span, text, CheckType.STRING);
        }
        if (form != LiteralExprView.Form.STRING) {
            this.reports.mismatch(span, "char", "string");
            return Draft.error(span);
        }
        final Conformance conformed = LiteralClassifier.conform(text, XiniType.CHAR);
        if (conformed.conforms()) {
            return fixed(span, Objects.requireNonNull(conformed.value(), "value"), CheckType.CHAR);
        }
        if (conformed.outcome() == Conformance.Outcome.CHAR_LENGTH) {
            this.reports.charLength(span, conformed.count());
        } else {
            this.reports.mismatch(span, "char", "string");
        }
        return Draft.error(span);
    }

    /**
     * Reports the escape findings of a decoded string.
     *
     * @param tokenSpan the span of the decoded source
     * @param decoded the decoding result
     */
    void escapes(@NotNull final Span tokenSpan, @NotNull final DecodedString decoded) {
        this.escapes(tokenSpan, decoded, null);
    }

    /**
     * Reports the escape findings of a decoded string that a raw string can replace.
     *
     * @param tokenSpan the span of the decoded source
     * @param decoded the decoding result
     * @param text the source of the whole string, or {@code null} for a part of one
     * @since 0.2.0
     */
    private void escapes(@NotNull final Span tokenSpan, @NotNull final DecodedString decoded,
                         @Nullable final String text) {
        for (final ValueFinding finding : decoded.findings()) {
            final Span at = Span.of(tokenSpan.unit(), tokenSpan.start() + finding.start(),
                    tokenSpan.start() + finding.end());
            switch (finding.kind()) {
                case UNKNOWN_ESCAPE, MALFORMED_ESCAPE, CODE_POINT_OUT_OF_RANGE, SURROGATE_ESCAPE,
                        NUL_BEFORE_DIGIT -> this.reports.unknownEscape(at, finding.kind(), text == null ? null
                        : TextFixes.backslash(tokenSpan.unit(), text, tokenSpan.start(), finding.start()));
                case SUSPICIOUS_ESCAPE -> this.reports.suspiciousEscape(at,
                        Objects.requireNonNull(finding.first(), "first"));
                default -> {
                }
            }
        }
    }

    /**
     * Adapts an adaptable number to its position.
     *
     * <p>With an expectation that resolves to an atom the number conforms at once: success gives that type, a value
     * out of range or inexact is {@code XINI2303}, anything else is {@code XINI2301} with the literal's default type
     * as the found type. With an expectation of another shape, except an unsolved variable, it is {@code XINI2301}.
     * Without an expectation, or with a variable, the node gets a fresh literal variable that carries the obligation.
     * So does a number where text or the empty value is expected; whoever expects it reports the value as a whole.
     *
     * @param value the classified, adaptable value
     * @param text the text shown in a diagnostic: the literal, or the name of a symbol
     * @param span the span of the literal or the name
     * @param expected the expectation that flows into the literal
     * @param kind {@link Draft.Kind#LITERAL} or {@link Draft.Kind#SYMBOL}
     * @param symbol the symbol for a {@link Draft.Kind#SYMBOL} node, otherwise {@code null}
     * @return the draft node; poison after a diagnostic
     */
    @NotNull
    Draft adaptable(@NotNull final XiniValue value, @NotNull final String text, @NotNull final Span span,
                    @NotNull final Expectation<CheckType> expected, @NotNull final Draft.Kind kind,
                    @Nullable final XiniSymbol.Constant symbol) {
        if (expected instanceof final Expectation.Check<CheckType> check) {
            final CheckType target = this.inference.resolve(check.expected());
            if (target.hasError()) {
                return Draft.error(span);
            }
            // no number is a text or the empty value; the whole value is reported, with the way to convert it
            final boolean open = target.equals(CheckType.STRING) || target.form() == CheckType.Form.UNIT;
            if (!open && target.form() == CheckType.Form.ATOM) {
                final Conformance conformed = conformNumber(value, target);
                final Conformance.Outcome outcome = conformed == null ? Conformance.Outcome.MISMATCH
                        : conformed.outcome();
                switch (outcome) {
                    case CONFORMS -> {
                        final Draft draft = Draft.of(kind, span, target);
                        draft.value = Objects.requireNonNull(conformed, "conformed").value();
                        draft.symbol = symbol;
                        return draft;
                    }
                    case OUT_OF_RANGE, NOT_EXACT -> this.reports.literalDoesNotFit(span, text, target.name());
                    default -> this.reports.mismatch(span, target.name(), defaultName(value));
                }
                return Draft.error(span);
            }
            if (!open && target.form() != CheckType.Form.VARIABLE) {
                final CheckType inner = target.form() == CheckType.Form.OPTIONAL ? target.arguments().getFirst() : null;
                final Conformance wrapped = inner == null ? null : conformNumber(value, inner);
                this.reports.mismatch(span, this.inference.show(target), defaultName(value),
                        wrapped != null && wrapped.conforms()
                                ? "write `Some(" + this.reports.quoted(text) + ")`" : null);
                return Draft.error(span);
            }
        }
        final LiteralVariables.Kind numberKind = value instanceof XiniValue.Real
                ? LiteralVariables.Kind.DECIMAL : LiteralVariables.Kind.INTEGER;
        final LiteralVariables.Obligation obligation = this.inference.literals().create(value, text, span, numberKind);
        final Draft draft = Draft.of(kind, span, CheckType.variable(obligation.variable()));
        draft.obligation = obligation;
        draft.symbol = symbol;
        return draft;
    }

    /**
     * Conforms an adaptable number to a type, if the type is numeric.
     *
     * <p>The model's conformance accepts a bare number for a text key, because an unquoted {@code 8080} is text at the
     * configuration level. In a script a number is never a string, a character, a boolean or a quantity, so only the
     * numeric kinds are asked.
     *
     * @param value the adaptable number
     * @param type the resolved target type
     * @return the conformance, or {@code null} when the type is not an integer, floating-point or decimal atom
     */
    @Nullable
    static Conformance conformNumber(@NotNull final XiniValue value, @NotNull final CheckType type) {
        if (type.form() != CheckType.Form.ATOM || type.declaration() != null) {
            return null;
        }
        final XiniType atom = Objects.requireNonNull(type.atom(), "atom");
        final XiniValueKind kind = atom.kind();
        if (kind != XiniValueKind.INTEGER && kind != XiniValueKind.FLOAT && kind != XiniValueKind.DECIMAL) {
            return null;
        }
        return LiteralClassifier.conform(value, atom);
    }

    /**
     * Names the type an adaptable number takes without any context.
     *
     * @param value the classified value
     * @return {@code double}, {@code int} or {@code long}
     */
    @NotNull
    static String defaultName(@NotNull final XiniValue value) {
        if (value instanceof XiniValue.Real) {
            return "double";
        }
        return value.type().equals(XiniType.INT) ? "int" : "long";
    }

    /**
     * Creates a literal node whose value and type are known.
     *
     * @param span the span of the literal
     * @param value the value
     * @param type the atom type of the value
     * @return a {@link Draft.Kind#LITERAL} node
     */
    @NotNull
    static Draft fixed(@NotNull final Span span, @NotNull final XiniValue value, @NotNull final CheckType type) {
        final Draft draft = Draft.of(Draft.Kind.LITERAL, span, type);
        draft.value = value;
        return draft;
    }
}
