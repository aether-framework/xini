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

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.UnitArithmetic;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeRules;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.Set;

/**
 * Types the binary operators of {@code duration}, {@code size} and every other type with units.
 *
 * <p>Here the two operands need not have one type: {@code 30s * 2} scales by a number and {@code 1h / 1min} gives one.
 * What exists is written in {@link UnitArithmetic}. Here the types of open operands are found and the
 * diagnostic is picked for a pair that does not exist:
 * <ul>
 *   <li>{@code XINI2307} when the operator has no such use at all: {@code d * d}, {@code 5 / d}, {@code d & d};</li>
 *   <li>{@code XINI2302} when it has one, but with another type at this place: {@code d + 5}, {@code d * 1.5}, or two
 *       different types with units.</li>
 * </ul>
 *
 * <p>An operand whose type is still open takes a type that fits at its place: the base type as the factor of a
 * multiplication and as the right side of a division, the type with units everywhere else. A number literal never
 * takes a type with units.
 *
 * <p>Both operands are poisoned after a report. An instance belongs to one body on one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnitOperators {

    /**
     * Fixed texts of the reserved words of scripts, which cannot stand after a dot as a postfix unit.
     */
    @NotNull private static final Set<String> SCRIPT_WORDS = XiniKindSets.SCRIPT_RESERVED_WORDS;

    /**
     * Report sink.
     */
    @NotNull private final CheckReports reports;
    /**
     * Type solver.
     */
    @NotNull private final Inference inference;

    /**
     * Stores the collaborators.
     *
     * @param reports report sink
     * @param inference type solver
     * @throws NullPointerException if an argument is {@code null}
     */
    UnitOperators(@NotNull final CheckReports reports, @NotNull final Inference inference) {
        this.reports = Objects.requireNonNull(reports, "reports");
        this.inference = Objects.requireNonNull(inference, "inference");
    }

    /**
     * Reports whether an operation is one with units.
     *
     * <p>That is one between a type with units and another one, a number, an open type or an operand that never yields.
     * Shifts do not, because their rule needs no type with units to say no. Neither does a pair like a
     * {@code duration} and a {@code string}, which is an ordinary mix.
     *
     * @param operator the operator
     * @param first resolved type of the left operand
     * @param second resolved type of the right operand
     * @return whether {@link #type} types the operation
     */
    static boolean applies(@NotNull final BinaryOperator operator, @NotNull final CheckType first,
                           @NotNull final CheckType second) {
        return operator != BinaryOperator.SHIFT_LEFT && operator != BinaryOperator.SHIFT_RIGHT
                && ((UnitArithmetic.of(first) != null && isPartner(second))
                || (UnitArithmetic.of(second) != null && isPartner(first)));
    }

    /**
     * Reports whether a type can stand beside a type with units.
     *
     * @param type resolved type of the other operand
     * @return whether it is a type with units, a number, a variable or {@code never}
     */
    private static boolean isPartner(@NotNull final CheckType type) {
        return switch (type.form()) {
            case NEVER, VARIABLE -> true;
            case ATOM -> UnitArithmetic.of(type) != null || isNumber(type);
            default -> false;
        };
    }

    /**
     * Reports whether a type is one of the number types, the unbounded ones included.
     *
     * @param type an atom
     * @return whether the type is an integer, a floating-point or a decimal type
     */
    private static boolean isNumber(@NotNull final CheckType type) {
        if (!TypeRules.isDisplayable(type)) {
            return false;
        }
        final XiniValueKind kind = Objects.requireNonNull(type.atom(), "atom").kind();
        return kind == XiniValueKind.INTEGER || kind == XiniValueKind.FLOAT || kind == XiniValueKind.DECIMAL;
    }

    /**
     * Types an operation for which {@link #applies} holds.
     *
     * @param operator the operator, no shift and neither {@code &&} nor {@code ||}
     * @param first resolved type of the left operand
     * @param second resolved type of the right operand
     * @param leftNode the left operand, whose spelling the help for a bare number writes back
     * @param rightNode the right operand
     * @param span the span of the operation
     * @return the type of the result; the error type after a report
     */
    @NotNull
    CheckType type(@NotNull final BinaryOperator operator, @NotNull final CheckType first,
                   @NotNull final CheckType second, @NotNull final Draft leftNode,
                   @NotNull final Draft rightNode, @NotNull final Span span) {
        final UnitArithmetic left = UnitArithmetic.of(first);
        final UnitArithmetic right = UnitArithmetic.of(second);
        final UnitArithmetic unit = Objects.requireNonNull(left != null ? left : right, "unit");
        final CheckType withUnit = unit.result(operator, unit.type(), unit.type());
        final CheckType withBase = left != null ? unit.result(operator, unit.type(), unit.base())
                : unit.result(operator, unit.base(), unit.type());
        if (left != null && right != null) {
            if (!left.type().equals(right.type())) {
                return this.doNotMix(operator, first, second, span, "convert one side with a function");
            }
            return withUnit != null ? withUnit : this.notDefined(operator, unit, first, second, span);
        }
        final CheckType other = left != null ? second : first;
        final Draft number = left != null ? rightNode : leftNode;
        if (withUnit == null && withBase == null) {
            return this.notDefined(operator, unit, first, second, span);
        }
        if (other.form() == CheckType.Form.NEVER) {
            // both `t / t` and `t / 2` exist; like any other operation it then has the type of the side it knows
            return withUnit == null ? withBase : withBase == null ? withUnit : unit.type();
        }
        if (other.form() != CheckType.Form.VARIABLE) {
            if (withBase != null && other.equals(unit.base())) {
                return withBase;
            }
            return this.wrongNumber(operator, unit, first, second, withBase != null, number, span);
        }
        if (withBase != null) {
            return this.inference.unifyOperands(unit.base(), other) != null ? withBase
                    : this.wrongNumber(operator, unit, first, second, true, number, span);
        }
        return this.inference.literals().obligations(other).isEmpty()
                && this.inference.unifyOperands(unit.type(), other) != null ? Objects.requireNonNull(withUnit, "type")
                : this.wrongNumber(operator, unit, first, second, false, number, span);
    }

    /**
     * Reports a number that stands where the operator needs something else.
     *
     * @param operator the operator
     * @param unit the arithmetic of the operand with units
     * @param first resolved type of the left operand
     * @param second resolved type of the right operand
     * @param scales whether a number of the base type would be right at this place
     * @param number the operand without units
     * @param span the span of the operation
     * @return the error type
     */
    @NotNull
    private CheckType wrongNumber(@NotNull final BinaryOperator operator, @NotNull final UnitArithmetic unit,
                                  @NotNull final CheckType first, @NotNull final CheckType second,
                                  final boolean scales, @NotNull final Draft number, @NotNull final Span span) {
        if (scales) {
            final CheckType plain = unit.type().equals(first) ? second : first;
            return this.doNotMix(operator, first, second, span, factor(unit)
                    + (TypeRules.isInteger(plain) ? "; convert it with `.to<" + unit.base().name() + ">()`" : ""));
        }
        if (operator == BinaryOperator.DIVIDE) {
            return this.notDefined(operator, unit, first, second, span);
        }
        final String written = this.reports.isMasked() ? null : written(unit.type(), number);
        if (written != null) {
            return this.doNotMix(operator, first, second, span, written.isEmpty() ? null : written);
        }
        return this.doNotMix(operator, first, second, span, "give the number a unit" + example(unit.type()));
    }

    /**
     * Writes a bare integer literal beside a quantity type back with the base unit of the type.
     *
     * <p>A decimal literal {@code 30} becomes the unit literal {@code 30t} and the postfix unit {@code 30.t}; the
     * postfix form is left out when the base unit is a reserved word of scripts. A hexadecimal, octal or binary
     * literal has no unit literal and no help.
     *
     * @param type the type with units
     * @param number the operand without units
     * @return the help; an empty text for a literal that cannot take a unit; {@code null} when the operand is no
     *         literal or the type no quantity type, so that the general help applies
     */
    @Nullable
    private static String written(@NotNull final CheckType type, @NotNull final Draft number) {
        final XiniUnit base = baseUnit(type);
        if (base == null || number.kind != Draft.Kind.LITERAL || number.obligation == null) {
            return null;
        }
        final String text = number.obligation.text();
        if (text.length() > 1 && text.charAt(0) == '0' && Character.isLetter(text.charAt(1))) {
            return "";
        }
        if (text.isEmpty() || !Character.isDigit(text.charAt(0)) || !text.chars().allMatch(UnitOperators::isDigit)) {
            return null;
        }
        final String literal = text + base.name();
        return SCRIPT_WORDS.contains(base.name()) ? "write `" + literal + "`"
                : "write `" + literal + "` or `" + text + "." + base.name() + "`";
    }

    /**
     * Reports whether a character belongs to the digits of a decimal integer literal.
     *
     * @param character the character
     * @return whether it is an ASCII digit or an underscore
     */
    private static boolean isDigit(final int character) {
        return character == '_' || (character >= '0' && character <= '9');
    }

    /**
     * Shows how a number gets a unit.
     *
     * @param type the type with units
     * @return an example to append, or nothing for a type whose units are not known here; a quantity type shows its
     *         base unit
     */
    @NotNull
    private static String example(@NotNull final CheckType type) {
        if (CheckType.DURATION.equals(type)) {
            return ", as in `5s`";
        }
        if (CheckType.SIZE.equals(type)) {
            return ", as in `5KB`";
        }
        final XiniUnit base = baseUnit(type);
        return base == null ? "" : ", as in `5" + base.name() + "`";
    }

    /**
     * Finds the base unit of a quantity type, the unit with the factor one.
     *
     * @param type a resolved type
     * @return the base unit, or {@code null} when the type is no quantity type
     */
    @Nullable
    static XiniUnit baseUnit(@NotNull final CheckType type) {
        final XiniType atom = type.form() == CheckType.Form.ATOM ? type.atom() : null;
        if (atom == null) {
            return null;
        }
        // a unit declaration has a bounded number of units, and exactly one of them is the base unit
        for (final XiniUnit unit : atom.units()) {
            if (unit.isBase()) {
                return unit;
            }
        }
        return null;
    }

    /**
     * Names the type of a factor.
     *
     * @param unit the arithmetic of the operand with units
     * @return the sentence
     */
    @NotNull
    private static String factor(@NotNull final UnitArithmetic unit) {
        return "the factor of a `" + unit.type().name() + "` is a `" + unit.base().name() + "`";
    }

    /**
     * Reports {@code XINI2302} and poisons the operands.
     *
     * @param operator the operator
     * @param first resolved type of the left operand
     * @param second resolved type of the right operand
     * @param span the span of the operation
     * @param help suggestion, or {@code null}
     * @return the error type
     */
    @NotNull
    private CheckType doNotMix(@NotNull final BinaryOperator operator, @NotNull final CheckType first,
                               @NotNull final CheckType second, @NotNull final Span span,
                               @Nullable final String help) {
        this.reports.doNotMix(span, this.inference.show(first), this.inference.show(second), operator.symbol(), help,
                CheckReports.declarations(first, second));
        return this.poison(first, second);
    }

    /**
     * Reports {@code XINI2307} and poisons the operands.
     *
     * @param operator the operator
     * @param unit the arithmetic of the operand with units
     * @param first resolved type of the left operand
     * @param second resolved type of the right operand
     * @param span the span of the operation
     * @return the error type
     */
    @NotNull
    private CheckType notDefined(@NotNull final BinaryOperator operator, @NotNull final UnitArithmetic unit,
                                 @NotNull final CheckType first, @NotNull final CheckType second,
                                 @NotNull final Span span) {
        final String name = unit.type().name();
        final String help = switch (operator) {
            case MULTIPLY, MULTIPLY_SATURATING -> factor(unit);
            case MULTIPLY_WRAPPING -> unit.wrapping() ? factor(unit) : null;
            case DIVIDE -> "a `" + name + "` can be divided, but nothing except a `" + name + "` is divided by one";
            default -> null;
        };
        this.reports.operatorNotDefined(span, operator.symbol(), name, help);
        return this.poison(first, second);
    }

    /**
     * Poisons both operands, so that their open types are not reported again.
     *
     * @param first resolved type of the left operand
     * @param second resolved type of the right operand
     * @return the error type
     */
    @NotNull
    private CheckType poison(@NotNull final CheckType first, @NotNull final CheckType second) {
        this.inference.poison(first);
        this.inference.poison(second);
        return CheckType.ERROR;
    }

    /**
     * Explains why an operator that was checked too early is not defined for a type with units.
     *
     * <p>Both operands of {@code a / b} had the same open type when the operation was typed, so its result was given
     * that type as well. When the type turns out to have units, the result would be a number and comes too late.
     *
     * @param operator the operator
     * @param type the type the operands ended with
     * @return the help, or {@code null} when the order of checking is not the cause
     */
    @Nullable
    static String lateHelp(@NotNull final BinaryOperator operator, @NotNull final CheckType type) {
        return operator == BinaryOperator.DIVIDE && UnitArithmetic.of(type) != null
                ? "write the type of the operands where they are declared" : null;
    }
}
