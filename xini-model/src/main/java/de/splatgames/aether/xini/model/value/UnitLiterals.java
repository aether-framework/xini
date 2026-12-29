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

package de.splatgames.aether.xini.model.value;

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.syntax.lex.UnitLiteralShape;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.math.BigInteger;
import java.util.List;
import java.util.Objects;

/**
 * Evaluates and prints amount-and-unit literals against one unit table.
 *
 * <p>Evaluation is exact: fractions are accepted only when they produce a whole base-unit count. Unit names are
 * case-sensitive, compounds require strictly descending factors, and only the final part may contain a fraction. Every
 * malformed or out-of-range text produces an {@link Evaluation}; no malformed text throws.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=unitLiterals :
 * final UnitLiterals.Evaluation evaluation = UnitLiterals.DURATION.evaluate("1h30min");
 * final BigInteger count = evaluation.count();
 * if (count == null) {
 *     throw new IllegalStateException(evaluation.outcome().name());
 * }
 * return List.of(evaluation.outcome(), count, UnitLiterals.DURATION.print(count));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Performance</h2>
 * Evaluation is iterative and performs one exact-name lookup per part without scanning the unit table. Integer and
 * fractional digit runs are counted before an arbitrary-precision value is constructed; at most 84 significant digits
 * per part are converted. A single source value is bounded by the caller's source-size limit, so no cancellation
 * overload is provided.
 *
 * <p>Instances are immutable and thread-safe. The published unit list is immutable and sorted by descending factor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class UnitLiterals {

    /**
     * Built-in nanosecond duration literals, accepting signs and compounds.
     */
    @NotNull
    public static final UnitLiterals DURATION = new UnitLiterals(UnitTable.DURATION, XiniType.DURATION, true, true,
            BigInteger.valueOf(Long.MIN_VALUE), BigInteger.valueOf(Long.MAX_VALUE));

    /**
     * Built-in byte-size literals, accepting one unsigned part.
     */
    @NotNull
    public static final UnitLiterals SIZE = new UnitLiterals(UnitTable.SIZE, XiniType.SIZE, false, false,
            BigInteger.ZERO, BigInteger.valueOf(Long.MAX_VALUE));

    /**
     * Unit table in descending-factor order.
     */
    @NotNull
    private final UnitTable table;
    /**
     * Type represented by successful counts.
     */
    @NotNull
    private final XiniType type;
    /**
     * Whether a leading sign is accepted.
     */
    private final boolean signAllowed;
    /**
     * Whether more than one part is accepted.
     */
    private final boolean compoundAllowed;
    /**
     * Inclusive count lower bound.
     */
    @NotNull
    private final BigInteger minimum;
    /**
     * Inclusive count upper bound.
     */
    @NotNull
    private final BigInteger maximum;
    /**
     * Stores one validated evaluator policy.
     *
     * @param table unit table
     * @param type represented type
     * @param signAllowed whether either sign is accepted
     * @param compoundAllowed whether compounds are accepted
     * @param minimum inclusive count lower bound
     * @param maximum inclusive count upper bound
     */
    private UnitLiterals(@NotNull final UnitTable table, @NotNull final XiniType type, final boolean signAllowed,
                         final boolean compoundAllowed, @NotNull final BigInteger minimum,
                         @NotNull final BigInteger maximum) {
        this.table = table;
        this.type = type;
        this.signAllowed = signAllowed;
        this.compoundAllowed = compoundAllowed;
        this.minimum = minimum;
        this.maximum = maximum;
    }

    /**
     * Returns an evaluator for a built-in or declared quantity type.
     *
     * <p>Optionality is ignored. Duration and size return the shared instances. A quantity creates an evaluator whose
     * range is the inclusive range of its sized integer base type.
     *
     * @param type a duration, size, or quantity type
     * @return the corresponding evaluator
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if the non-optional type has no units
     */
    @NotNull
    @Contract(pure = true)
    public static UnitLiterals of(@NotNull final XiniType type) {
        Objects.requireNonNull(type, "type");
        final XiniType required = type.nonOptional();
        if (required.equals(XiniType.DURATION)) {
            return DURATION;
        }
        if (required.equals(XiniType.SIZE)) {
            return SIZE;
        }
        if (required.kind() != XiniValueKind.QUANTITY) {
            throw new IllegalArgumentException(preview(required.name()) + " has no units");
        }
        final XiniType base = Objects.requireNonNull(required.baseType(), "quantity baseType");
        return new UnitLiterals(UnitTable.of(required), required, true, true,
                Objects.requireNonNull(base.minValue(), "baseType.minValue"),
                Objects.requireNonNull(base.maxValue(), "baseType.maxValue"));
    }

    /**
     * Returns an evaluator for factors in a quantity declaration.
     *
     * <p>The copied immutable table may be empty and need not contain a base unit. Evaluation accepts compounds but no
     * sign, and successful counts lie between zero and the inclusive maximum of {@code baseType}. The represented type
     * returned by {@link #type()} is the supplied integer base type. Canonical printing throws
     * {@link IllegalStateException} when no factor-one unit is present.
     *
     * @param baseType a non-optional sized integer type
     * @param units units already resolved above the factor being evaluated
     * @return a new exact factor evaluator
     * @throws NullPointerException if an argument or unit is {@code null}
     * @throws IllegalArgumentException if {@code baseType} is not a non-optional sized integer or two units share
     *         a name
     */
    @NotNull
    @Contract(pure = true)
    public static UnitLiterals forFactors(@NotNull final XiniType baseType,
                                          @NotNull final List<XiniUnit> units) {
        Objects.requireNonNull(units, "units");
        validateFactorBase(baseType);
        return new UnitLiterals(UnitTable.of(units), baseType, false, true, BigInteger.ZERO,
                Objects.requireNonNull(baseType.maxValue(), "baseType.maxValue"));
    }

    /**
     * Starts an empty incremental table for source-ordered factor evaluation.
     *
     * <p>Add each resolved unit before evaluating factors that may name it. The table uses an exact-name map and a
     * descending-factor index, so extending a declaration does not rebuild its existing prefix. This mutable helper is
     * not thread-safe and is intended for one declaration reader.
     *
     * @param baseType a non-optional sized integer type
     * @return a new empty factor table
     * @throws NullPointerException if {@code baseType} is {@code null}
     * @throws IllegalArgumentException if {@code baseType} is not a non-optional sized integer
     */
    @NotNull
    @Contract(pure = true)
    public static FactorTable forFactors(@NotNull final XiniType baseType) {
        return new FactorTable(baseType);
    }

    /**
     * Returns the non-optional represented type.
     *
     * @return the immutable type
     */
    @NotNull
    public XiniType type() {
        return this.type;
    }

    /**
     * Returns unit names in descending-factor order, with the base unit last.
     *
     * @return the immutable ordered unit names
     */
    @NotNull
    public @Unmodifiable List<String> units() {
        return this.table.names();
    }

    /**
     * Finds the factor of a case-exact unit name.
     *
     * <p>The operation is linear in the number of units and does not copy the supplied characters.
     *
     * @param unit the candidate unit name
     * @return the positive factor, or {@code null} when the name is unknown
     * @throws NullPointerException if {@code unit} is {@code null}
     */
    @Nullable
    public BigInteger factor(@NotNull final CharSequence unit) {
        Objects.requireNonNull(unit, "unit");
        final int index = this.table.indexOf(unit);
        return index < 0 ? null : this.table.factor(index);
    }

    /**
     * Evaluates an already split amount-and-unit shape.
     *
     * <p>The first failed rule determines the result: sign policy, part count, unknown units, descending order and
     * fraction placement, bounded amounts, whole-base-unit conversion, then the total range. Any shape is accepted as
     * an argument; units need not belong to its syntactic category.
     *
     * @param shape the split source spelling
     * @return a value or the first failed rule
     * @throws NullPointerException if {@code shape} is {@code null}
     */
    @NotNull
    public Evaluation evaluate(@NotNull final UnitLiteralShape shape) {
        Objects.requireNonNull(shape, "shape");
        if (shape.signed() && !this.signAllowed) {
            return failure(Outcome.SIGN_NOT_ALLOWED, -1);
        }
        if (!this.compoundAllowed && shape.size() > 1) {
            return failure(Outcome.TOO_MANY_PARTS, 1);
        }

        final BigInteger[] unitFactors = new BigInteger[shape.size()];
        final String source = shape.text();
        for (int index = 0; index < shape.size(); index++) {
            final BigInteger factor = this.table.factorOf(shape.unit(index));
            if (factor == null) {
                return failure(Outcome.UNKNOWN_UNIT, index);
            }
            unitFactors[index] = factor;
        }
        for (int index = 0; index < shape.size(); index++) {
            final BigInteger factor = unitFactors[index];
            if (index > 0 && factor.compareTo(unitFactors[index - 1]) >= 0) {
                return failure(Outcome.NOT_DESCENDING, index);
            }
            if (shape.hasFraction(index) && index < shape.size() - 1) {
                return failure(Outcome.FRACTION_NOT_LAST, index);
            }
        }

        BigInteger total = BigInteger.ZERO;
        for (int index = 0; index < shape.size(); index++) {
            final int amountStart = shape.amountStart(index);
            final int amountEnd = shape.unitStart(index);
            final int point = source.indexOf('.', amountStart, amountEnd);
            final int integerEnd = point < 0 ? amountEnd : point;
            final int integerDigits = countDigits(source, amountStart, integerEnd);
            if (integerDigits > 20) {
                return failure(Outcome.OUT_OF_RANGE, index);
            }
            final BigInteger factor = unitFactors[index];
            BigInteger part = digits(source, amountStart, integerEnd).multiply(factor);
            if (point >= 0) {
                int significantEnd = amountEnd;
                while (significantEnd > point + 1) {
                    final char character = source.charAt(significantEnd - 1);
                    if (character == '0' || character == '_') {
                        significantEnd--;
                    } else {
                        break;
                    }
                }
                final int fractionDigits = countDigits(source, point + 1, significantEnd);
                if (fractionDigits > 64) {
                    return failure(Outcome.NOT_WHOLE, index);
                }
                if (fractionDigits > 0) {
                    final BigInteger numerator = digits(source, point + 1, significantEnd).multiply(factor);
                    final BigInteger denominator = BigInteger.TEN.pow(fractionDigits);
                    final BigInteger[] quotient = numerator.divideAndRemainder(denominator);
                    if (quotient[1].signum() != 0) {
                        return failure(Outcome.NOT_WHOLE, index);
                    }
                    part = part.add(quotient[0]);
                }
            }
            total = total.add(part);
        }
        if (shape.negative()) {
            total = total.negate();
        }
        if (total.compareTo(this.minimum) < 0 || total.compareTo(this.maximum) > 0) {
            return failure(Outcome.OUT_OF_RANGE, -1);
        }
        return new Evaluation(Outcome.VALUE, total, -1);
    }

    /**
     * Splits and evaluates complete text.
     *
     * @param text the complete candidate spelling
     * @return {@link Outcome#NOT_UNIT_SHAPED} when splitting fails, otherwise the evaluated shape
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public Evaluation evaluate(@NotNull final CharSequence text) {
        Objects.requireNonNull(text, "text");
        final UnitLiteralShape shape = UnitLiteralShape.split(text);
        return shape == null ? failure(Outcome.NOT_UNIT_SHAPED, -1) : this.evaluate(shape);
    }

    /**
     * Prints one amount in the largest unit that divides the count exactly.
     *
     * <p>The represented type's range is not checked.
     *
     * @param count the exact base-unit count
     * @return the canonical amount and unit without a separator
     * @throws NullPointerException if {@code count} is {@code null}
     * @throws IllegalStateException if no unit factor one is available as a base unit
     */
    @NotNull
    public String print(@NotNull final BigInteger count) {
        return this.table.print(Objects.requireNonNull(count, "count"));
    }

    /**
     * Prints a count in the units of a literal it was written as.
     *
     * <p>The units of the literal are filled from the largest down. When they cannot spell the count with whole
     * amounts, the result is one amount with a fraction in the smallest of them that holds the count as a finite
     * decimal, and when none does, or the text is no literal of these units, that of {@link #print(BigInteger)}.
     *
     * @param count the exact base-unit count
     * @param written the literal the count was written as, or {@code null} when unknown
     * @return an amount and unit, or several of them, that evaluate to the count
     * @throws NullPointerException if {@code count} is {@code null}
     * @throws IllegalStateException if the result needs a base unit and none is available
     * @since 0.2.0
     */
    @NotNull
    String printLike(@NotNull final BigInteger count, @Nullable final String written) {
        Objects.requireNonNull(count, "count");
        return this.table.printLike(count, UnitTable.writtenUnits(written));
    }

    /**
     * Prints a count as one exact amount in the smallest of some units that holds it as a finite decimal.
     *
     * <p>The amount carries no trailing zeros and no separators, and a whole amount no fraction: {@code 2500000}
     * bytes in {@code MB} print as {@code 2.5MB}, {@code 2000000} as {@code 2MB}. A count of zero prints as zero in the
     * smallest known unit. Names that are no unit here are skipped. The represented type's range is not checked.
     *
     * @param count the exact base-unit count
     * @param units the candidate case-sensitive unit names, in any order
     * @return the amount and unit, or {@code null} when no given unit holds the count as a finite decimal
     * @throws NullPointerException if {@code count} or {@code units} is {@code null}
     * @since 0.2.0
     */
    @Nullable
    public String printAmount(@NotNull final BigInteger count, @NotNull final List<? extends CharSequence> units) {
        Objects.requireNonNull(count, "count");
        Objects.requireNonNull(units, "units");
        final int index = this.table.decimalIndex(count, units);
        return index < 0 ? null : this.table.amount(count, index).toPlainString() + this.table.name(index);
    }

    /**
     * Prints an exact count in one requested case-sensitive unit.
     *
     * @param count the exact base-unit count
     * @param unit the requested case-sensitive unit name
     * @return the integral amount and unit, or {@code null} when the factor does not divide the count
     * @throws NullPointerException if {@code count} or {@code unit} is {@code null}
     * @throws IllegalArgumentException if the unit is unknown
     */
    @Nullable
    public String print(@NotNull final BigInteger count, @NotNull final CharSequence unit) {
        Objects.requireNonNull(count, "count");
        Objects.requireNonNull(unit, "unit");
        final int index = this.table.indexOf(unit);
        if (index < 0) {
            throw new IllegalArgumentException("unknown unit " + preview(unit));
        }
        final BigInteger factor = this.table.factor(index);
        final BigInteger[] quotient = count.divideAndRemainder(factor);
        return quotient[1].signum() == 0 ? quotient[0] + this.table.name(index) : null;
    }

    /**
     * Compares evaluators by their represented type.
     *
     * @param other the candidate object
     * @return whether the candidate represents an equal type
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof UnitLiterals literals && this.type.equals(literals.type));
    }

    /**
     * Hashes the represented type used by equality.
     *
     * @return the type hash
     */
    @Override
    public int hashCode() {
        return this.type.hashCode();
    }

    /**
     * Returns a bounded description without counts or source text.
     *
     * @return the represented type name
     */
    @NotNull
    @Override
    public String toString() {
        return "UnitLiterals[" + preview(this.type.name()) + "]";
    }

    /**
     * Validates the integer base shared by immutable and incremental factor evaluators.
     *
     * @param baseType candidate represented type
     * @throws NullPointerException if {@code baseType} is {@code null}
     * @throws IllegalArgumentException if {@code baseType} is not a non-optional sized integer
     */
    private static void validateFactorBase(@NotNull final XiniType baseType) {
        Objects.requireNonNull(baseType, "baseType");
        if (baseType.isOptional() || baseType.kind() != XiniValueKind.INTEGER
                || baseType.minValue() == null || baseType.maxValue() == null) {
            throw new IllegalArgumentException(preview(baseType.name()) + " is not a non-optional sized integer type");
        }
    }

    /**
     * Counts ASCII digits in a validated amount range.
     *
     * @param text source text
     * @param start inclusive range start
     * @param end exclusive range end
     * @return number of characters other than separators
     */
    private static int countDigits(@NotNull final String text, final int start, final int end) {
        int count = 0;
        for (int index = start; index < end; index++) {
            if (text.charAt(index) != '_') {
                count++;
            }
        }
        return count;
    }

    /**
     * Converts a validated, bounded digit range without allocating a digit copy.
     *
     * @param text source text
     * @param start inclusive range start
     * @param end exclusive range end
     * @return the exact non-negative integer
     */
    @NotNull
    private static BigInteger digits(@NotNull final String text, final int start, final int end) {
        BigInteger result = BigInteger.ZERO;
        for (int index = start; index < end; index++) {
            final char character = text.charAt(index);
            if (character != '_') {
                result = result.multiply(BigInteger.TEN).add(BigInteger.valueOf(character - '0'));
            }
        }
        return result;
    }

    /**
     * Creates a failed evaluation without a count.
     *
     * @param outcome failure outcome
     * @param part offending part or {@code -1}
     * @return the evaluation
     */
    @NotNull
    private static Evaluation failure(@NotNull final Outcome outcome, final int part) {
        return new Evaluation(outcome, null, part);
    }

    /**
     * Bounds a user-controlled name for an exception or description.
     *
     * @param text arbitrary text
     * @return at most 64 UTF-16 units, with an ellipsis when cut
     */
    @NotNull
    private static String preview(@NotNull final CharSequence text) {
        if (text.length() <= 64) {
            return text.toString();
        }
        int end = 64;
        if (Character.isHighSurrogate(text.charAt(end - 1)) && end < text.length()
                && Character.isLowSurrogate(text.charAt(end))) {
            end--;
        }
        return text.subSequence(0, end) + "…";
    }

    /**
     * Extends one declaration's factor table without rebuilding its resolved prefix.
     *
     * <p>Instances retain exact case-sensitive names and descending factors. They are mutable and not thread-safe;
     * callers add units and evaluate factors on one source-ordered declaration only.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public static final class FactorTable {
        /**
         * Incremental name and factor index.
         */
        @NotNull
        private final UnitTable table;
        /**
         * Shared factor evaluator over the incremental index.
         */
        @NotNull
        private final UnitLiterals evaluator;

        /**
         * Creates a checked empty table.
         *
         * @param baseType non-optional sized integer type
         * @throws NullPointerException if {@code baseType} is {@code null}
         * @throws IllegalArgumentException if {@code baseType} is not a non-optional sized integer
         */
        private FactorTable(@NotNull final XiniType baseType) {
            validateFactorBase(baseType);
            this.table = UnitTable.incremental();
            this.evaluator = new UnitLiterals(this.table, baseType, false, true, BigInteger.ZERO,
                    Objects.requireNonNull(baseType.maxValue(), "baseType.maxValue"));
        }

        /**
         * Adds one resolved unit that later factors may name.
         *
         * @param unit resolved unit with an unused exact name
         * @throws NullPointerException if {@code unit} is {@code null}
         * @throws IllegalArgumentException if a unit with the same exact name was already added
         */
        public void add(@NotNull final XiniUnit unit) {
            this.table.add(unit);
        }

        /**
         * Evaluates an amount against the units resolved so far.
         *
         * @param shape split source spelling
         * @return a value or the first failed factor rule
         * @throws NullPointerException if {@code shape} is {@code null}
         */
        @NotNull
        public Evaluation evaluate(@NotNull final UnitLiteralShape shape) {
            return this.evaluator.evaluate(shape);
        }
    }

    /**
     * Carries the first rule outcome, an optional exact count and an optional offending part.
     *
     * <p>The count is present exactly for {@link Outcome#VALUE}. Part {@code -1} means that no single part is
     * responsible. The description omits the count because it may be derived from secret source text.
     *
     * @param outcome the first rule outcome
     * @param count exact base-unit count for {@link Outcome#VALUE}, otherwise {@code null}
     * @param part zero-based offending part, or {@code -1}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record Evaluation(@NotNull Outcome outcome, @Nullable BigInteger count, int part) {
        /**
         * Validates the count relation and part sentinel.
         *
         * @throws NullPointerException if {@code outcome} is {@code null}
         * @throws IllegalArgumentException if count presence or {@code part} violates the contract
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Evaluation {
            Objects.requireNonNull(outcome, "outcome");
            if ((outcome == Outcome.VALUE) != (count != null)) {
                throw new IllegalArgumentException("count is present exactly for VALUE");
            }
            if (part < -1) {
                throw new IllegalArgumentException("part must be at least -1");
            }
        }

        /**
         * Returns a summary without the source-derived count.
         *
         * @return outcome and part only
         */
        @NotNull
        @Override
        public String toString() {
            return "Evaluation[outcome=" + this.outcome + ", part=" + this.part + "]";
        }
    }

    /**
     * Names every terminal result of unit-literal evaluation.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Outcome {
        /**
         * Evaluation produced an exact in-range count.
         */
        VALUE,
        /**
         * Text did not split as an amount-and-unit shape.
         */
        NOT_UNIT_SHAPED,
        /**
         * The evaluator does not permit a leading sign.
         */
        SIGN_NOT_ALLOWED,
        /**
         * The evaluator accepts one part but received more.
         */
        TOO_MANY_PARTS,
        /**
         * A case-exact unit name is absent from the table.
         */
        UNKNOWN_UNIT,
        /**
         * A unit factor does not strictly descend.
         */
        NOT_DESCENDING,
        /**
         * A non-final amount contains a fraction.
         */
        FRACTION_NOT_LAST,
        /**
         * A fraction cannot produce a whole base-unit count.
         */
        NOT_WHOLE,
        /**
         * An amount or total lies outside the represented type.
         */
        OUT_OF_RANGE
    }
}
