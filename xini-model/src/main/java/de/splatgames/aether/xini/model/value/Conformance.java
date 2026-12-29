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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes whether a value conforms to one declared type.
 *
 * <p>A conforming result contains the value after any permitted literal adaptation. A failure contains the first
 * offending leaf, its non-optional expected type and a bounded structural position inside a composite. Failure
 * renderings never include the offending value, so masked values remain confidential.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LiteralClassifier#conform(XiniValue, XiniType)
 */
@ApiStatus.Experimental
public final class Conformance {

    /**
     * Names the terminal result of declaration conformance.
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
         * The value conforms and a resulting value is available.
         */
        CONFORMS,
        /**
         * The stored value kind or fixed type differs from the declared type.
         */
        MISMATCH,
        /**
         * A compatible value lies outside the declared type's range.
         */
        OUT_OF_RANGE,
        /**
         * A numeric value is not represented exactly by the declared type.
         */
        NOT_EXACT,
        /**
         * An empty value was supplied for a non-string type.
         */
        EMPTY,
        /**
         * Character text contains another number of code points than one.
         */
        CHAR_LENGTH,
        /**
         * Text does not satisfy the declared path or URI grammar.
         */
        INVALID_TEXT,
        /**
         * Text names no variant of the declared enum.
         */
        UNKNOWN_VARIANT,
        /**
         * A unit name does not belong to the declared quantity type.
         */
        UNKNOWN_UNIT,
        /**
         * A compound quantity literal does not use strictly descending unit factors.
         */
        UNITS_NOT_DESCENDING,
        /**
         * A non-final amount of a compound quantity literal has a fraction.
         */
        FRACTION_NOT_LAST
    }

    /**
     * Terminal category.
     */
    @NotNull
    private final Outcome outcome;
    /**
     * Conformed value, present only for success.
     */
    @Nullable
    private final XiniValue value;
    /**
     * First offending value, present only for failure.
     */
    @Nullable
    private final XiniValue offending;
    /**
     * Non-optional expected type at the failure.
     */
    @Nullable
    private final XiniType expected;
    /**
     * Bounded composite position, empty at the root.
     */
    @NotNull
    private final String at;
    /**
     * Code-point count or offending unit-part index, otherwise negative one.
     */
    private final int count;

    /**
     * Stores one validated result shape.
     *
     * @param outcome terminal category
     * @param value successful value, or {@code null}
     * @param offending failed leaf, or {@code null}
     * @param expected expected type at failure, or {@code null}
     * @param at structural position
     * @param count character count, offending unit-part index, or negative one
     */
    private Conformance(@NotNull final Outcome outcome, @Nullable final XiniValue value,
                        @Nullable final XiniValue offending, @Nullable final XiniType expected,
                        @NotNull final String at, final int count) {
        this.outcome = outcome;
        this.value = value;
        this.offending = offending;
        this.expected = expected;
        this.at = at;
        this.count = count;
    }

    /**
     * Creates a successful conformance result.
     *
     * @param value conformed value
     * @return new successful result
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    static Conformance conforming(@NotNull final XiniValue value) {
        return new Conformance(Outcome.CONFORMS, Objects.requireNonNull(value, "value"), null, null, "", -1);
    }

    /**
     * Creates a failed conformance result.
     *
     * @param outcome failure category
     * @param offending failed leaf
     * @param expected non-optional expected type
     * @param at structural position
     * @param count character count, offending unit-part index, or negative one
     * @return new failed result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code outcome} is success, {@code expected} is optional, the count does not
     *                                  match the outcome, or the position is unreasonably large
     */
    @NotNull
    @Contract(value = "_, _, _, _, _ -> new", pure = true)
    static Conformance failure(@NotNull final Outcome outcome, @NotNull final XiniValue offending,
                               @NotNull final XiniType expected, @NotNull final String at, final int count) {
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(offending, "offending");
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(at, "at");
        if (outcome == Outcome.CONFORMS) {
            throw new IllegalArgumentException("a failure needs a failure outcome");
        }
        if (expected.isOptional()) {
            throw new IllegalArgumentException("a failure expected type must be non-optional");
        }
        final boolean counted = outcome == Outcome.CHAR_LENGTH || outcome == Outcome.UNKNOWN_UNIT
                || outcome == Outcome.UNITS_NOT_DESCENDING || outcome == Outcome.FRACTION_NOT_LAST;
        if (counted != (count >= 0)) {
            throw new IllegalArgumentException("count is present exactly for CHAR_LENGTH and the unit outcomes");
        }
        if (at.length() > 1_000_000) {
            throw new IllegalArgumentException("a conformance position is at most 1000000 UTF-16 units");
        }
        return new Conformance(outcome, null, offending, expected, at, count);
    }

    /**
     * Returns the terminal category.
     *
     * @return conformance or one precise failure category
     */
    @NotNull
    @Contract(pure = true)
    public Outcome outcome() {
        return this.outcome;
    }

    /**
     * Reports whether a conformed value is available.
     *
     * @return whether {@link #outcome()} is {@link Outcome#CONFORMS}
     */
    @Contract(pure = true)
    public boolean conforms() {
        return this.outcome == Outcome.CONFORMS;
    }

    /**
     * Returns the conformed value.
     *
     * @return the adapted or unchanged value, or {@code null} for failure
     */
    @Nullable
    @Contract(pure = true)
    public XiniValue value() {
        return this.value;
    }

    /**
     * Returns the first leaf that failed.
     *
     * @return the offending leaf, or {@code null} for success
     */
    @Nullable
    @Contract(pure = true)
    public XiniValue offending() {
        return this.offending;
    }

    /**
     * Returns the type expected at the failed leaf.
     *
     * @return the non-optional type, or {@code null} for success
     */
    @Nullable
    @Contract(pure = true)
    public XiniType expected() {
        return this.expected;
    }

    /**
     * Returns the position of a failed leaf within the input value.
     *
     * @return an outer-to-inner list or map position, or the empty string at the root and on success
     */
    @NotNull
    @Contract(pure = true)
    public String at() {
        return this.at;
    }

    /**
     * Returns the observed character count or the offending amount index of a unit literal.
     *
     * @return the code-point count for {@link Outcome#CHAR_LENGTH}, the zero-based amount index for
     *         {@link Outcome#UNKNOWN_UNIT}, {@link Outcome#UNITS_NOT_DESCENDING}, or
     *         {@link Outcome#FRACTION_NOT_LAST}, otherwise {@code -1}
     */
    @Contract(pure = true)
    public int count() {
        return this.count;
    }

    /**
     * Compares every result component structurally.
     *
     * @param other value to compare
     * @return whether all result facts are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final Conformance that
                && this.outcome == that.outcome && this.count == that.count
                && Objects.equals(this.value, that.value) && Objects.equals(this.offending, that.offending)
                && Objects.equals(this.expected, that.expected) && this.at.equals(that.at));
    }

    /**
     * Hashes every result component structurally.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        int hash = this.outcome.name().hashCode();
        hash = 31 * hash + Objects.hashCode(this.value);
        hash = 31 * hash + Objects.hashCode(this.offending);
        hash = 31 * hash + Objects.hashCode(this.expected);
        hash = 31 * hash + this.at.hashCode();
        return 31 * hash + this.count;
    }

    /**
     * Returns a bounded summary without rendering either held value.
     *
     * @return success, or failure position and expected type
     */
    @NotNull
    @Override
    public String toString() {
        if (this.conforms()) {
            return "Conformance[CONFORMS]";
        }
        return "Conformance[" + this.outcome + (this.at.isEmpty() ? "" : " at " + this.at)
                + ", expected " + Objects.requireNonNull(this.expected, "expected").name() + ']';
    }
}
