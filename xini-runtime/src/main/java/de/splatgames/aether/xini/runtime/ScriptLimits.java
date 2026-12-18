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

package de.splatgames.aether.xini.runtime;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.time.Duration;
import java.util.Objects;

/**
 * Defines finite resource bounds for one top-level script evaluation.
 *
 * <p>A top-level evaluation is one read of a computed key, including every computed key it evaluates inline, or one
 * host function call. No value means unlimited. Steps are the primary deterministic work bound; the deadline is a
 * finite backstop. Exactly {@code maxSteps()} accepted step charges complete, and the next charge traps. Call depth
 * counts simultaneously active guest calls. Allocation units are language-defined and charged before allocation.
 *
 * <p>The length limit applies to the largest string in UTF-16 units and the largest list or map in elements. A runtime
 * checks the limit before constructing the value. Script output is fixed at zero characters for the first language
 * version and is not configurable here. The evaluator's polling window and native stack size are execution settings,
 * not per-run language limits.
 *
 * <p>The limits bound the work of a script; they do not isolate it. An allocation unit is no number of bytes: one unit
 * may stand for up to 256 bytes of heap, so the 16,777,216 units of the ordinary preset allow about 4 GiB. A process
 * with less heap may run out of memory within the limits, and the {@link OutOfMemoryError} then reaches the caller. A
 * host that runs files it does not trust chooses fewer units or runs the scripts in a process of their own.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=scriptLimits :
 * final long maximumSteps = ScriptLimits.defaults()
 *         .withMaxSteps(10_000)
 *         .maxSteps();
 * return maximumSteps;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The ordinary and strict presets are shared immutable values; every
 * {@code with} method returns a new value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScriptLimits {

    /**
     * Maximum supported guest call depth.
     */
    public static final int MAX_CALL_DEPTH_CEILING = 100_000;

    /**
     * Maximum supported string, list or map length, leaving eight implementation-reserved array slots.
     */
    public static final int MAX_LENGTH_CEILING = 2_147_483_639;

    /**
     * Largest accepted deadline, keeping every evaluation under a finite one-hour backstop.
     */
    @NotNull
    public static final Duration MAX_DEADLINE = Duration.ofHours(1L);

    /**
     * Shared ordinary preset.
     */
    @NotNull
    private static final ScriptLimits DEFAULTS = new ScriptLimits(
            1_000_000L, 200, 16_777_216L, 1_048_576, Duration.ofSeconds(5L));

    /**
     * Shared stricter preset.
     */
    @NotNull
    private static final ScriptLimits STRICT = new ScriptLimits(
            100_000L, 32, 1_048_576L, 131_072, Duration.ofSeconds(1L));

    /**
     * Maximum accepted work-step count.
     */
    private final long maxSteps;

    /**
     * Maximum active guest call count.
     */
    private final int maxCallDepth;

    /**
     * Maximum language-defined allocation units.
     */
    private final long maxAllocationUnits;

    /**
     * Maximum string, list or map length.
     */
    private final int maxLength;

    /**
     * Positive finite elapsed-time backstop.
     */
    @NotNull
    private final Duration deadline;

    /**
     * Stores a fully validated limit set.
     *
     * @param maxSteps maximum work-step count
     * @param maxCallDepth maximum active guest calls
     * @param maxAllocationUnits maximum allocation units
     * @param maxLength maximum string, list or map length
     * @param deadline elapsed-time backstop
     * @throws NullPointerException if {@code deadline} is {@code null}
     */
    private ScriptLimits(final long maxSteps, final int maxCallDepth, final long maxAllocationUnits,
                         final int maxLength, @NotNull final Duration deadline) {
        Objects.requireNonNull(deadline, "deadline");
        this.maxSteps = maxSteps;
        this.maxCallDepth = maxCallDepth;
        this.maxAllocationUnits = maxAllocationUnits;
        this.maxLength = maxLength;
        this.deadline = deadline;
    }

    /**
     * Returns the ordinary finite limits.
     *
     * @return the shared default preset
     */
    @NotNull
    @Contract(pure = true)
    public static ScriptLimits defaults() {
        return DEFAULTS;
    }

    /**
     * Returns the stricter finite limits for untrusted or inexpensive work.
     *
     * @return the shared strict preset
     */
    @NotNull
    @Contract(pure = true)
    public static ScriptLimits strict() {
        return STRICT;
    }

    /**
     * Returns the maximum accepted work-step count.
     *
     * @return a positive finite step count
     */
    public @Range(from = 1, to = Long.MAX_VALUE) long maxSteps() {
        return this.maxSteps;
    }

    /**
     * Returns the maximum number of simultaneously active guest calls.
     *
     * @return the positive bounded call depth
     */
    public @Range(from = 1, to = MAX_CALL_DEPTH_CEILING) int maxCallDepth() {
        return this.maxCallDepth;
    }

    /**
     * Returns the maximum accepted language-defined allocation units.
     *
     * @return a positive finite allocation count
     */
    public @Range(from = 1, to = Long.MAX_VALUE) long maxAllocationUnits() {
        return this.maxAllocationUnits;
    }

    /**
     * Returns the maximum string length in UTF-16 units or list and map length in elements.
     *
     * @return the positive bounded length
     */
    public @Range(from = 1, to = MAX_LENGTH_CEILING) int maxLength() {
        return this.maxLength;
    }

    /**
     * Returns the positive elapsed-time backstop.
     *
     * @return a duration no greater than {@link #MAX_DEADLINE}
     */
    @NotNull
    public Duration deadline() {
        return this.deadline;
    }

    /**
     * Returns a copy with another step limit.
     *
     * @param steps the positive finite limit
     * @return a new limit set
     * @throws IllegalArgumentException if {@code steps} is below one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ScriptLimits withMaxSteps(@Range(from = 1, to = Long.MAX_VALUE) final long steps) {
        requireRange("maxSteps", steps, 1L, Long.MAX_VALUE);
        return new ScriptLimits(steps, this.maxCallDepth, this.maxAllocationUnits, this.maxLength, this.deadline);
    }

    /**
     * Returns a copy with another call-depth limit.
     *
     * @param depth the positive bounded limit
     * @return a new limit set
     * @throws IllegalArgumentException if {@code depth} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ScriptLimits withMaxCallDepth(
            @Range(from = 1, to = MAX_CALL_DEPTH_CEILING) final int depth) {
        requireRange("maxCallDepth", depth, 1L, MAX_CALL_DEPTH_CEILING);
        return new ScriptLimits(this.maxSteps, depth, this.maxAllocationUnits, this.maxLength, this.deadline);
    }

    /**
     * Returns a copy with another allocation-unit limit.
     *
     * @param units the positive finite limit
     * @return a new limit set
     * @throws IllegalArgumentException if {@code units} is below one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ScriptLimits withMaxAllocationUnits(
            @Range(from = 1, to = Long.MAX_VALUE) final long units) {
        requireRange("maxAllocationUnits", units, 1L, Long.MAX_VALUE);
        return new ScriptLimits(this.maxSteps, this.maxCallDepth, units, this.maxLength, this.deadline);
    }

    /**
     * Returns a copy with another string and collection length limit.
     *
     * @param length the positive bounded length
     * @return a new limit set
     * @throws IllegalArgumentException if {@code length} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ScriptLimits withMaxLength(@Range(from = 1, to = MAX_LENGTH_CEILING) final int length) {
        requireRange("maxLength", length, 1L, MAX_LENGTH_CEILING);
        return new ScriptLimits(this.maxSteps, this.maxCallDepth, this.maxAllocationUnits, length, this.deadline);
    }

    /**
     * Returns a copy with another positive finite elapsed-time backstop.
     *
     * @param deadline the duration from one nanosecond through {@link #MAX_DEADLINE}
     * @return a new limit set
     * @throws NullPointerException if {@code deadline} is {@code null}
     * @throws IllegalArgumentException if {@code deadline} is zero, negative or greater than the maximum
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ScriptLimits withDeadline(@NotNull final Duration deadline) {
        Objects.requireNonNull(deadline, "deadline");
        if (deadline.isZero() || deadline.isNegative() || deadline.compareTo(MAX_DEADLINE) > 0) {
            throw new IllegalArgumentException(
                    "deadline must be in [PT0.000000001S, " + MAX_DEADLINE + "]: " + deadline);
        }
        return new ScriptLimits(this.maxSteps, this.maxCallDepth, this.maxAllocationUnits, this.maxLength, deadline);
    }

    /**
     * Validates one inclusive numeric range.
     *
     * @param name property name
     * @param value candidate value
     * @param minimum inclusive lower bound
     * @param maximum inclusive upper bound
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code value} is outside the range
     */
    private static void requireRange(@NotNull final String name, final long value, final long minimum,
                                     final long maximum) {
        Objects.requireNonNull(name, "name");
        if (value < minimum || value > maximum) {
            throw new IllegalArgumentException(name + " must be in [" + minimum + ", " + maximum + "]: " + value);
        }
    }

    /**
     * Compares all five finite limits.
     *
     * @param other value to compare
     * @return whether all limits are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ScriptLimits that
                && this.maxSteps == that.maxSteps && this.maxCallDepth == that.maxCallDepth
                && this.maxAllocationUnits == that.maxAllocationUnits && this.maxLength == that.maxLength
                && this.deadline.equals(that.deadline));
    }

    /**
     * Hashes the five finite limits in accessor order.
     *
     * @return a deterministic structural hash
     */
    @Override
    public int hashCode() {
        int result = Long.hashCode(this.maxSteps);
        result = 31 * result + this.maxCallDepth;
        result = 31 * result + Long.hashCode(this.maxAllocationUnits);
        result = 31 * result + this.maxLength;
        return 31 * result + this.deadline.hashCode();
    }

    /**
     * Returns every configured limit without script data.
     *
     * @return the bounded limit summary
     */
    @NotNull
    @Override
    public String toString() {
        return "ScriptLimits[maxSteps=" + this.maxSteps + ", maxCallDepth=" + this.maxCallDepth
                + ", maxAllocationUnits=" + this.maxAllocationUnits + ", maxLength=" + this.maxLength
                + ", deadline=" + this.deadline + ']';
    }
}
