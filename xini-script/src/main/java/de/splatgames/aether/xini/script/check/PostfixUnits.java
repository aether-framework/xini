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
import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.UnitLiterals;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.UnitArithmetic;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeRules;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import de.splatgames.aether.xini.syntax.view.script.expression.ExprView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Applies a unit to an integer, the one operation behind the postfix form {@code e.u}.
 *
 * <p>{@code e.u} means {@code e * 1u}: the receiver is counted in the unit {@code u} of a type {@code M} over a base
 * type {@code B}. The unit is looked up in a fixed order: a built-in unit of {@code duration} or {@code size} first,
 * then the expected type and the operand beside the expression when they declare the name, then the one quantity type
 * in scope that declares it. The receiver must be an integer that {@code B} contains; it is widened to {@code B} by
 * the same conversion that {@code e.to<B>()} writes. An integer literal or symbol takes {@code B} as its type, so that
 * {@code 3_000_000_000.t} needs no suffix. The result is one multiplication {@code 1u * widened} of type {@code M}, so
 * no node of its own reaches the typed tree.
 *
 * <p>The instance is confined to the checker that owns it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PostfixUnits {

    /**
     * Longest receiver text that a help writes back as it is.
     */
    private static final int MAX_RECEIVER_TEXT = 40;
    /**
     * Most unit names compared with an unknown member name for a suggestion.
     */
    private static final int MAX_UNIT_CANDIDATES = 64;
    /**
     * Largest edit distance of a suggested unit name.
     */
    private static final int MAX_UNIT_DISTANCE = 2;
    /**
     * Shortest unit name that a longer unknown name is matched against by containment.
     */
    private static final int MIN_CONTAINED_LENGTH = 3;

    /**
     * The environment of the file, for the quantity types in scope and the importable ones.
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
     * Literal typing, whose unit literal evaluators are shared for the life of the checker.
     */
    @NotNull private final LiteralTyping literals;
    /**
     * The collector of what the script takes from files.
     */
    @NotNull private final References references;

    /**
     * Stores the collaborators.
     *
     * @param environment environment of the file
     * @param reports report sink
     * @param inference type solver
     * @param literals literal typing with the shared unit literal evaluators
     * @param references the collector of the references of the body
     */
    PostfixUnits(@NotNull final CheckEnvironment environment, @NotNull final CheckReports reports,
                 @NotNull final Inference inference, @NotNull final LiteralTyping literals,
                 @NotNull final References references) {
        this.environment = environment;
        this.reports = reports;
        this.inference = inference;
        this.literals = literals;
        this.references = references;
    }

    /**
     * The unit that a name stands for.
     *
     * @param type the type of the unit: {@code duration}, {@code size} or a quantity atom; for an ambiguous name
     *             the first quantity type in scope that declares it
     * @param unit the unit name
     * @param base the base type, {@code long} for {@code duration} and {@code size}
     * @param ambiguous whether several quantity types in scope declare the name, so that no unit applies
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Choice(@NotNull CheckType type, @NotNull String unit, @NotNull CheckType base, boolean ambiguous) {
    }

    /**
     * Looks up the unit of a name.
     *
     * @param unit the unit name
     * @param expected the expectation that flows into the expression
     * @param partner the resolved type of the operand beside the expression, or {@code null}
     * @param span the span that an ambiguity is reported at
     * @param argument the counted value as written, which the help of an ambiguity writes back
     * @param report whether an ambiguity is reported as {@code XINI2212}
     * @return the unit; a choice whose {@link Choice#ambiguous()} holds when several quantity types in scope declare
     *         the name; {@code null} when no type declares it
     */
    @Nullable
    Choice lookup(@NotNull final String unit, @NotNull final Expectation<CheckType> expected,
                  @Nullable final CheckType partner, @NotNull final Span span, @NotNull final ExprView argument,
                  final boolean report) {
        if (UnitLiteralShape.isDurationUnit(unit)) {
            return new Choice(CheckType.DURATION, unit, CheckType.LONG, false);
        }
        if (UnitLiteralShape.isSizeUnit(unit)) {
            return new Choice(CheckType.SIZE, unit, CheckType.LONG, false);
        }
        if (expected instanceof final Expectation.Check<CheckType> check) {
            final Choice chosen = this.declared(this.inference.resolve(check.expected()), unit);
            if (chosen != null) {
                return chosen;
            }
        }
        if (partner != null) {
            final Choice chosen = this.declared(this.inference.resolve(partner), unit);
            if (chosen != null) {
                return chosen;
            }
        }
        final List<CheckType> found = new ArrayList<>(2);
        for (final List<CheckType> rank : this.environment.quantityRanks()) {
            for (final CheckType candidate : rank) {
                if (found.size() < 2 && this.literals.declaresUnit(candidate, unit)) {
                    found.add(candidate);
                }
            }
            if (!found.isEmpty()) {
                break;
            }
        }
        if (found.isEmpty()) {
            return null;
        }
        if (found.size() > 1) {
            if (report) {
                this.reports.ambiguousUnit(span, unit, this.literals.candidate(found.get(0)),
                        this.literals.candidate(found.get(1)), argument(argument.syntax().text().strip()));
            }
            final Choice first = Objects.requireNonNull(this.declared(found.getFirst(), unit), "first");
            return new Choice(first.type(), unit, first.base(), true);
        }
        this.references.unit(unit, span);
        return this.declared(found.getFirst(), unit);
    }

    /**
     * Reports whether a quantity type in scope declares a unit of a name.
     *
     * @param unit the unit name
     * @return whether at least one quantity type in scope declares it
     */
    boolean declaredInScope(@NotNull final String unit) {
        for (final CheckType candidate : this.environment.quantitiesInScope()) {
            if (this.literals.declaresUnit(candidate, unit)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the unit of a quantity type that declares a name.
     *
     * @param type the resolved type
     * @param unit the unit name
     * @return the unit, or {@code null} when the type is no quantity type with this unit
     */
    @Nullable
    private Choice declared(@NotNull final CheckType type, @NotNull final String unit) {
        if (!this.literals.declaresUnit(type, unit)) {
            return null;
        }
        return new Choice(type, unit, Objects.requireNonNull(UnitArithmetic.of(type), "arithmetic").base(), false);
    }

    /**
     * Reports whether a receiver takes the base type as its own, as an integer literal or symbol does.
     *
     * <p>Only a literal or a symbol whose type is still an open variable of integer literals adapts; a local keeps
     * the type it was given at its declaration.
     *
     * @param receiver the inferred receiver, not yet defaulted
     * @return whether the receiver adapts to the base type
     */
    boolean adapts(@NotNull final Draft receiver) {
        if (receiver.kind != Draft.Kind.LITERAL && receiver.kind != Draft.Kind.SYMBOL) {
            return false;
        }
        final CheckType type = this.inference.resolve(receiver.type);
        final LiteralVariables variables = this.inference.literals();
        if (!variables.isVariable(type) || this.inference.isPoisoned(type)) {
            return false;
        }
        final List<LiteralVariables.Obligation> obligations = variables.obligations(type);
        if (obligations.isEmpty()) {
            return false;
        }
        for (final LiteralVariables.Obligation obligation : obligations) {
            if (obligation.kind() != LiteralVariables.Kind.INTEGER) {
                return false;
            }
        }
        return true;
    }

    /**
     * Applies a unit to a receiver.
     *
     * <p>An adapting receiver is given the base type, which reports {@code XINI2303} when it cannot hold the value.
     * Any other receiver is resolved now: an integer that the base type contains is widened, and everything else is
     * {@code XINI2323}. A size in {@code KB} is applied and reported as {@code XINI1034}.
     *
     * @param receiver the inferred receiver
     * @param receiverView the receiver as written, for the text of a help
     * @param choice the unit, not ambiguous
     * @param unitSpan the span of the unit name, which the factor of the product carries
     * @param span the span of the whole expression
     * @return the product of type {@link Choice#type()}, or poison after a report
     */
    @NotNull
    Draft apply(@NotNull final Draft receiver, @NotNull final ExprView receiverView, @NotNull final Choice choice,
                @NotNull final Span unitSpan, @NotNull final Span span) {
        final CheckType base = choice.base();
        final Draft widened;
        if (this.adapts(receiver)) {
            if (!this.inference.coerce(receiver, base, Inference.Style.MISMATCH)) {
                return Draft.error(span);
            }
            widened = receiver;
        } else {
            final CheckType type = this.inference.known(receiver);
            if (type.hasError()) {
                return Draft.error(span);
            }
            if (type.form() == CheckType.Form.NEVER) {
                return receiver;
            }
            if (!TypeRules.isInteger(type) || !contains(base, type)) {
                this.notAnInteger(receiver, receiverView, choice, type);
                this.inference.poison(type);
                return Draft.error(span);
            }
            widened = type.equals(base) ? receiver : BuiltinTyping.conversion(receiver, type, base, receiver.span);
        }
        if (CheckType.SIZE.equals(choice.type()) && "KB".equals(choice.unit())) {
            this.reports.decimalKilobyte(unitSpan);
        }
        final Draft node = Draft.of(Draft.Kind.BINARY, span, choice.type());
        node.binary = BinaryOperator.MULTIPLY;
        node.children.add(LiteralTyping.fixed(unitSpan, this.factor(choice), choice.type()));
        node.children.add(widened);
        return node;
    }

    /**
     * Reports a receiver that no unit applies to, as {@code XINI2323}, with the help that fits its type.
     *
     * @param receiver the resolved receiver
     * @param receiverView the receiver as written
     * @param choice the unit
     * @param type the resolved type of the receiver
     */
    void notAnInteger(@NotNull final Draft receiver, @NotNull final ExprView receiverView,
                      @NotNull final Choice choice, @NotNull final CheckType type) {
        final String text = receiverView.syntax().text().strip();
        final String unit = choice.unit();
        final String shownBase = this.inference.show(choice.base());
        final String help;
        if (TypeRules.isFloat(type)) {
            help = receiver.kind == Draft.Kind.LITERAL && isDecimal(text) && this.isWhole(choice, text + unit)
                    ? "write the unit literal `" + text + unit + "`"
                    : "round it first: `.round().to<" + shownBase + ">()`";
        } else if (UnitArithmetic.of(type) != null) {
            help = "count it by a division, for example `(" + name(text) + " / 1"
                    + (type.equals(choice.type()) ? unit : this.divisor(receiver, text, type)) + ")." + unit + "`";
        } else if (TypeRules.isInteger(type)) {
            help = "write `" + name(text) + ".to<" + shownBase + ">()." + unit + "`";
        } else {
            help = null;
        }
        this.reports.notAnInteger(receiverView.syntax().span(), shownBase, this.inference.show(type), help);
    }

    /**
     * Reports whether a unit literal is valid: a whole number of the base units of its type.
     *
     * @param choice the unit
     * @param literal the literal text with its unit
     * @return whether the literal evaluates to a value
     */
    private boolean isWhole(@NotNull final Choice choice, @NotNull final String literal) {
        final UnitLiteralShape shape = UnitLiteralShape.split(literal);
        if (shape == null) {
            return false;
        }
        final UnitLiterals evaluator = CheckType.DURATION.equals(choice.type()) ? UnitLiterals.DURATION
                : CheckType.SIZE.equals(choice.type()) ? UnitLiterals.SIZE : this.literals.evaluator(choice.type());
        return evaluator.evaluate(shape).outcome() == UnitLiterals.Outcome.VALUE;
    }

    /**
     * Returns the unit that a help divides a receiver by: the unit the receiver is written in when it is a unit
     * literal, else the smallest unit of its type.
     *
     * @param receiver the receiver
     * @param text the receiver as written
     * @param type the resolved type of the receiver
     * @return a unit name of the receiver's type
     */
    @NotNull
    private String divisor(@NotNull final Draft receiver, @NotNull final String text, @NotNull final CheckType type) {
        if (receiver.kind == Draft.Kind.LITERAL) {
            final UnitLiteralShape shape = UnitLiteralShape.split(text.startsWith("-") ? text.substring(1) : text);
            if (shape != null) {
                return shape.unit(shape.size() - 1);
            }
        }
        if (CheckType.DURATION.equals(type)) {
            return UnitLiteralShape.DURATION_UNITS.getLast();
        }
        if (CheckType.SIZE.equals(type)) {
            return UnitLiteralShape.SIZE_UNITS.getFirst();
        }
        final UnitLiterals evaluator = this.literals.evaluator(type);
        String smallest = firstUnit(type);
        BigInteger least = null;
        for (final String unit : evaluator.units()) {
            final BigInteger factor = evaluator.factor(unit);
            if (factor != null && (least == null || factor.compareTo(least) < 0)) {
                least = factor;
                smallest = unit;
            }
        }
        return smallest;
    }

    /**
     * Reports a name that is no member of an integer and no unit, as {@code XINI2209} with the nearest unit.
     *
     * @param span the span of the name
     * @param name the name
     * @param type display name of the receiver type
     */
    void unknown(@NotNull final Span span, @NotNull final String name, @NotNull final String type) {
        this.reports.noMemberOrUnit(span, name, type, this.unknownHelp(name));
    }

    /**
     * Finds the help for a name that no type in scope declares as a unit.
     *
     * <p>A unit that differs from the name only in case wins over every other candidate, the first in table order,
     * as for a value: {@code n.Kb} and {@code n.kb} suggest {@code kB}, not the spelling {@code KB} that warns. A name
     * of one letter gets no such help: {@code n.b} is far more often a member that does not exist than a byte count.
     *
     * @param name the name
     * @return the nearest unit name in scope, else the {@code use} of a visible type that declares the name, or
     *         {@code null}
     */
    @Nullable
    private String unknownHelp(@NotNull final String name) {
        String caseMatch = null;
        String caseOwner = null;
        String nearest = null;
        String owner = null;
        int best = MAX_UNIT_DISTANCE + 1;
        String contained = null;
        String containedOwner = null;
        int compared = 0;
        final List<CheckType> owners = new ArrayList<>();
        owners.add(CheckType.DURATION);
        owners.add(CheckType.SIZE);
        owners.addAll(this.environment.quantitiesInScope());
        for (final CheckType candidate : owners) {
            for (final String unit : this.units(candidate)) {
                if (compared++ >= MAX_UNIT_CANDIDATES) {
                    break;
                }
                if (caseMatch == null && name.length() > 1 && unit.equalsIgnoreCase(name)) {
                    caseMatch = unit;
                    caseOwner = candidate.name();
                }
                final int distance = EditDistance.distance(name, unit, MAX_UNIT_DISTANCE);
                // a distance as long as one of the names would suggest any short unit for any short name
                if (distance < best && distance < name.length() && distance < unit.length()) {
                    best = distance;
                    nearest = unit;
                    owner = candidate.name();
                }
                if (contained == null && unit.length() >= MIN_CONTAINED_LENGTH && name.contains(unit)) {
                    contained = unit;
                    containedOwner = candidate.name();
                }
            }
        }
        if (caseMatch != null) {
            return "`" + caseMatch + "` is a unit of `" + caseOwner + "`";
        }
        if (nearest != null) {
            return "`" + nearest + "` is a unit of `" + owner + "`";
        }
        if (contained != null) {
            return "`" + contained + "` is a unit of `" + containedOwner + "`";
        }
        final String importable = this.environment.importableQuantity(name);
        return importable == null ? null : "write `use " + importable + ";`";
    }

    /**
     * Lists the unit names of a type with units.
     *
     * @param type {@code duration}, {@code size} or a quantity type in scope
     * @return its unit names
     */
    @NotNull
    private List<String> units(@NotNull final CheckType type) {
        if (CheckType.DURATION.equals(type)) {
            return UnitLiteralShape.DURATION_UNITS;
        }
        if (CheckType.SIZE.equals(type)) {
            return UnitLiteralShape.SIZE_UNITS;
        }
        return this.literals.evaluator(type).units();
    }

    /**
     * Returns the value of one unit, what the literal {@code 1u} gives.
     *
     * @param choice the unit
     * @return a duration, a size or a quantity value
     */
    @NotNull
    private XiniValue factor(@NotNull final Choice choice) {
        if (CheckType.DURATION.equals(choice.type()) || CheckType.SIZE.equals(choice.type())) {
            return Objects.requireNonNull(LiteralClassifier.classify("1" + choice.unit()).value(), "unit value");
        }
        final BigInteger factor = Objects.requireNonNull(this.literals.evaluator(choice.type()).factor(choice.unit()),
                "factor");
        return XiniValue.of(XiniQuantity.of(choice.type().toKeyType(), factor));
    }

    /**
     * Reports whether a base type holds every value of an integer type.
     *
     * @param base the base type
     * @param type an integer type
     * @return whether the range of {@code type} lies inside the range of {@code base}
     */
    private static boolean contains(@NotNull final CheckType base, @NotNull final CheckType type) {
        final XiniType outer = base.atom();
        final XiniType inner = type.atom();
        if (outer == null || inner == null || outer.kind() != XiniValueKind.INTEGER) {
            return false;
        }
        final BigInteger outerMin = outer.minValue();
        final BigInteger outerMax = outer.maxValue();
        final BigInteger innerMin = inner.minValue();
        final BigInteger innerMax = inner.maxValue();
        return outerMin != null && outerMax != null && innerMin != null && innerMax != null
                && outerMin.compareTo(innerMin) <= 0 && innerMax.compareTo(outerMax) <= 0;
    }

    /**
     * Returns the first unit name of a type with units, for the division in a help.
     *
     * @param type {@code duration}, {@code size} or a quantity type
     * @return the first unit name
     */
    @NotNull
    private static String firstUnit(@NotNull final CheckType type) {
        if (CheckType.DURATION.equals(type)) {
            return UnitLiteralShape.DURATION_UNITS.getFirst();
        }
        if (CheckType.SIZE.equals(type)) {
            return UnitLiteralShape.SIZE_UNITS.getFirst();
        }
        final List<XiniUnit> units = Objects.requireNonNull(type.atom(), "atom").units();
        return units.isEmpty() ? "u" : units.getFirst().name();
    }

    /**
     * Returns the receiver text that a help may write back.
     *
     * @param text the receiver as written
     * @return the text when it is a name or a path of at most {@value #MAX_RECEIVER_TEXT} characters, else {@code e}
     */
    @NotNull
    private static String name(@NotNull final String text) {
        return text.length() <= MAX_RECEIVER_TEXT && isPath(text) ? text : "e";
    }

    /**
     * Returns the receiver text that the help of an ambiguity writes as the argument of a unit constructor.
     *
     * @param text the receiver as written
     * @return the text when it has at most {@value #MAX_RECEIVER_TEXT} characters on one line, else {@code ...}
     */
    @NotNull
    private static String argument(@NotNull final String text) {
        return text.length() <= MAX_RECEIVER_TEXT && text.indexOf('\n') < 0 && text.indexOf('\r') < 0 ? text
                : "...";
    }

    /**
     * Reports whether a text is a name or a dotted path of names, which a help may write back as source.
     *
     * @param text the receiver as written
     * @return whether every segment starts with a letter or {@code _} and goes on with letters, digits or {@code _}
     */
    private static boolean isPath(@NotNull final String text) {
        boolean start = true;
        for (int index = 0; index < text.length(); index++) {
            final char next = text.charAt(index);
            if (next == '.' && !start) {
                start = true;
            } else if (isAsciiLetter(next) || next == '_' || (!start && next >= '0' && next <= '9')) {
                start = false;
            } else {
                return false;
            }
        }
        return !start;
    }

    /**
     * Reports whether a text is a decimal number with a fraction and no suffix, which a unit literal can spell.
     *
     * @param text the receiver as written
     * @return whether the text is digits, one point and digits, with {@code _} between digits allowed
     */
    private static boolean isDecimal(@NotNull final String text) {
        final int point = text.indexOf('.');
        return point > 0 && isDigits(text, 0, point) && isDigits(text, point + 1, text.length());
    }

    /**
     * Reports whether a range of a text holds digits and separators and starts with a digit.
     *
     * @param text the text
     * @param from first index, inclusive
     * @param to last index, exclusive
     * @return whether the range is not empty, starts with a digit and holds only digits and {@code _}
     */
    private static boolean isDigits(@NotNull final String text, final int from, final int to) {
        if (from >= to || text.charAt(from) < '0' || text.charAt(from) > '9') {
            return false;
        }
        for (int index = from; index < to; index++) {
            final char next = text.charAt(index);
            if ((next < '0' || next > '9') && next != '_') {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a character is an ASCII letter.
     *
     * @param next the character
     * @return whether it is in {@code A-Z} or {@code a-z}
     */
    private static boolean isAsciiLetter(final char next) {
        return (next >= 'A' && next <= 'Z') || (next >= 'a' && next <= 'z');
    }
}
