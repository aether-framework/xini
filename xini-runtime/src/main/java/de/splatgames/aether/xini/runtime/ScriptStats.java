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

import de.splatgames.aether.nodes.runtime.EvaluationStats;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.time.Duration;
import java.util.Objects;

/**
 * Captures the resource accounting reported for one script run.
 *
 * <p>Counts and elapsed time are non-negative. {@link #none()} represents an executor response that reported no
 * counters; it does not claim that a run consumed no resources. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class ScriptStats {

    /**
     * Shared value for an executor response without counters.
     */
    @NotNull
    private static final ScriptStats NONE = new ScriptStats(0L, 0, 0L, 0L, Duration.ZERO);

    /**
     * Accepted guest work steps.
     */
    private final long steps;

    /**
     * Greatest simultaneously active guest call count.
     */
    private final int maxCallDepth;

    /**
     * Accepted language-defined allocation units.
     */
    private final long allocationUnits;

    /**
     * Accepted output characters.
     */
    private final long outputChars;

    /**
     * Non-negative elapsed time.
     */
    @NotNull
    private final Duration elapsed;

    /**
     * Stores validated counters.
     *
     * @param steps accepted work steps
     * @param maxCallDepth greatest active guest call count
     * @param allocationUnits accepted allocation units
     * @param outputChars accepted output characters
     * @param elapsed elapsed time
     * @throws NullPointerException if {@code elapsed} is {@code null}
     */
    private ScriptStats(final long steps, final int maxCallDepth, final long allocationUnits,
                        final long outputChars, @NotNull final Duration elapsed) {
        Objects.requireNonNull(elapsed, "elapsed");
        this.steps = steps;
        this.maxCallDepth = maxCallDepth;
        this.allocationUnits = allocationUnits;
        this.outputChars = outputChars;
        this.elapsed = elapsed;
    }

    /**
     * Creates statistics from explicit counters.
     *
     * @param steps accepted guest work steps
     * @param maxCallDepth greatest simultaneously active guest call count
     * @param allocationUnits accepted language-defined allocation units
     * @param outputChars accepted output characters
     * @param elapsed non-negative elapsed time
     * @return a new immutable statistics value
     * @throws NullPointerException if {@code elapsed} is {@code null}
     * @throws IllegalArgumentException if a counter or {@code elapsed} is negative
     */
    @NotNull
    @Contract(value = "_, _, _, _, _ -> new", pure = true)
    public static ScriptStats of(@Range(from = 0, to = Long.MAX_VALUE) final long steps,
                                 @Range(from = 0, to = Integer.MAX_VALUE) final int maxCallDepth,
                                 @Range(from = 0, to = Long.MAX_VALUE) final long allocationUnits,
                                 @Range(from = 0, to = Long.MAX_VALUE) final long outputChars,
                                 @NotNull final Duration elapsed) {
        requireNonNegative("steps", steps);
        if (maxCallDepth < 0) {
            throw new IllegalArgumentException("maxCallDepth must not be negative: " + maxCallDepth);
        }
        requireNonNegative("allocationUnits", allocationUnits);
        requireNonNegative("outputChars", outputChars);
        Objects.requireNonNull(elapsed, "elapsed");
        if (elapsed.isNegative()) {
            throw new IllegalArgumentException("elapsed must not be negative: " + elapsed);
        }
        return new ScriptStats(steps, maxCallDepth, allocationUnits, outputChars, elapsed);
    }

    /**
     * Copies counters reported by the framework evaluator.
     *
     * @param stats framework statistics
     * @return a new immutable XINI statistics value
     * @throws NullPointerException if {@code stats} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ScriptStats from(@NotNull final EvaluationStats stats) {
        Objects.requireNonNull(stats, "stats");
        return of(stats.steps(), stats.maxDepth(), stats.allocationUnits(), stats.outputChars(), stats.elapsed());
    }

    /**
     * Returns the shared marker for an executor response without counters.
     *
     * @return the zero-valued shared instance
     */
    @NotNull
    @Contract(pure = true)
    public static ScriptStats none() {
        return NONE;
    }

    /**
     * Returns accepted guest work steps.
     *
     * @return the non-negative step count
     */
    public @Range(from = 0, to = Long.MAX_VALUE) long steps() {
        return this.steps;
    }

    /**
     * Returns the greatest number of simultaneously active guest calls.
     *
     * @return the non-negative maximum depth
     */
    public @Range(from = 0, to = Integer.MAX_VALUE) int maxCallDepth() {
        return this.maxCallDepth;
    }

    /**
     * Returns accepted language-defined allocation units.
     *
     * @return the non-negative allocation count
     */
    public @Range(from = 0, to = Long.MAX_VALUE) long allocationUnits() {
        return this.allocationUnits;
    }

    /**
     * Returns accepted output characters.
     *
     * @return the non-negative output count
     */
    public @Range(from = 0, to = Long.MAX_VALUE) long outputChars() {
        return this.outputChars;
    }

    /**
     * Returns elapsed time observed for the run.
     *
     * @return the non-negative elapsed duration
     */
    @NotNull
    public Duration elapsed() {
        return this.elapsed;
    }

    /**
     * Rejects a negative long-valued counter.
     *
     * @param name counter name
     * @param value candidate value
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code value} is negative
     */
    private static void requireNonNegative(@NotNull final String name, final long value) {
        Objects.requireNonNull(name, "name");
        if (value < 0L) {
            throw new IllegalArgumentException(name + " must not be negative: " + value);
        }
    }

    /**
     * Compares every counter and elapsed time.
     *
     * @param other value to compare
     * @return whether all statistics are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ScriptStats that && this.steps == that.steps
                && this.maxCallDepth == that.maxCallDepth && this.allocationUnits == that.allocationUnits
                && this.outputChars == that.outputChars && this.elapsed.equals(that.elapsed));
    }

    /**
     * Hashes every counter and elapsed time in accessor order.
     *
     * @return a deterministic structural hash
     */
    @Override
    public int hashCode() {
        int result = Long.hashCode(this.steps);
        result = 31 * result + this.maxCallDepth;
        result = 31 * result + Long.hashCode(this.allocationUnits);
        result = 31 * result + Long.hashCode(this.outputChars);
        return 31 * result + this.elapsed.hashCode();
    }

    /**
     * Returns every counter without script data.
     *
     * @return the bounded statistics summary
     */
    @NotNull
    @Override
    public String toString() {
        return "ScriptStats[steps=" + this.steps + ", maxCallDepth=" + this.maxCallDepth
                + ", allocationUnits=" + this.allocationUnits + ", outputChars=" + this.outputChars
                + ", elapsed=" + this.elapsed + ']';
    }
}
