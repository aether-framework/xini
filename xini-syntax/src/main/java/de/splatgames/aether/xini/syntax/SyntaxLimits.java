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

package de.splatgames.aether.xini.syntax;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Carries bounded resource limits for the syntax layer of one file.
 *
 * <p>No limit has a sentinel that means unlimited. A frontend reports a file that exceeds any bound with
 * {@code XINI0040}; this value only carries the numbers. The conditional and condition nesting bounds are independent
 * of the general parser nesting bound, and whichever applicable limit is lower fires first. Instances are immutable
 * and thread-safe.
 *
 * <h2>Presets</h2>
 * The default preset has 1,000,000 tokens, mode depth 256, nesting 128, parser fuel 1,000,000, 50 repeated errors,
 * conditional nesting 64, condition nesting 64 and path depth 32. The strict preset has 100,000 tokens, mode depth
 * 32, nesting 32, parser fuel 100,000, 10 repeated errors, conditional nesting 8, condition nesting 16 and path
 * depth 8.
 *
 * <h2>Usage</h2>
 * Copies change one limit without modifying the source value.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=syntaxLimits :
 * final SyntaxLimits limits = SyntaxLimits.defaults()
 *         .withMaxTokens(200_000)
 *         .withMaxNesting(64);
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SyntaxLimits {

    /**
     * Largest accepted token limit, aligned with the underlying frontend capacity.
     */
    public static final int MAX_TOKENS_CEILING = 2_147_483_000;

    /**
     * Largest accepted lexer mode-stack depth, aligned with the underlying frontend capacity.
     */
    public static final int MAX_MODE_DEPTH_CEILING = 65_536;

    /**
     * Largest accepted nesting bound for recursive syntax constructs.
     */
    public static final int MAX_NESTING_CEILING = 512;

    /**
     * Smallest accepted parser fuel budget.
     */
    public static final int MIN_PARSER_FUEL = 16;

    /**
     * Smallest accepted repeated-error threshold.
     */
    public static final int MIN_REPEATED_ERRORS = 2;

    /**
     * Largest accepted repeated-error threshold.
     */
    public static final int MAX_REPEATED_ERRORS_CEILING = 10_000;

    /**
     * Largest accepted number of segments in one section or key path.
     */
    public static final int MAX_PATH_DEPTH_CEILING = 1_024;

    /**
     * Shared default limit set.
     */
    @NotNull
    private static final SyntaxLimits DEFAULTS = new SyntaxLimits(
            1_000_000, 256, 128, 1_000_000, 50, 64, 64, 32);

    /**
     * Shared stricter limit set for hosts that accept smaller source files.
     */
    @NotNull
    private static final SyntaxLimits STRICT = new SyntaxLimits(
            100_000, 32, 32, 100_000, 10, 8, 16, 8);

    /**
     * Maximum lexer-emitted tokens, excluding end of input.
     */
    private final int maxTokens;
    /**
     * Maximum frames on the lexer mode stack, including its base frame.
     */
    private final int maxModeDepth;
    /**
     * Maximum nested parser constructs open at once.
     */
    private final int maxNesting;
    /**
     * Maximum consecutive parser lookups that consume no input.
     */
    private final int maxParserFuel;
    /**
     * Maximum parser errors at one position before parsing is abandoned.
     */
    private final int maxRepeatedErrors;
    /**
     * Maximum conditional groups open at once.
     */
    private final int maxConditionalNesting;
    /**
     * Maximum nesting within one conditional expression.
     */
    private final int maxConditionNesting;
    /**
     * Maximum segments in one section or key path.
     */
    private final int maxPathDepth;

    /**
     * Creates an already validated immutable limit set.
     *
     * @param maxTokens maximum emitted tokens
     * @param maxModeDepth maximum lexer mode depth
     * @param maxNesting maximum parser nesting
     * @param maxParserFuel maximum parser fuel
     * @param maxRepeatedErrors maximum repeated errors
     * @param maxConditionalNesting maximum conditional nesting
     * @param maxConditionNesting maximum condition nesting
     * @param maxPathDepth maximum path depth
     */
    private SyntaxLimits(final int maxTokens,
                         final int maxModeDepth,
                         final int maxNesting,
                         final int maxParserFuel,
                         final int maxRepeatedErrors,
                         final int maxConditionalNesting,
                         final int maxConditionNesting,
                         final int maxPathDepth) {
        this.maxTokens = maxTokens;
        this.maxModeDepth = maxModeDepth;
        this.maxNesting = maxNesting;
        this.maxParserFuel = maxParserFuel;
        this.maxRepeatedErrors = maxRepeatedErrors;
        this.maxConditionalNesting = maxConditionalNesting;
        this.maxConditionNesting = maxConditionNesting;
        this.maxPathDepth = maxPathDepth;
    }

    /**
     * Returns the shared default limits.
     *
     * <p>The defaults are 1,000,000 tokens, mode depth 256, nesting 128, parser fuel 1,000,000, 50 repeated errors,
     * conditional nesting 64, condition nesting 64 and path depth 32.
     *
     * @return the immutable default value
     */
    @NotNull
    @Contract(pure = true)
    public static SyntaxLimits defaults() {
        return DEFAULTS;
    }

    /**
     * Returns the shared stricter limits.
     *
     * <p>The strict values are 100,000 tokens, mode depth 32, nesting 32, parser fuel 100,000, 10 repeated errors,
     * conditional nesting 8, condition nesting 16 and path depth 8.
     *
     * @return the immutable strict value
     */
    @NotNull
    @Contract(pure = true)
    public static SyntaxLimits strict() {
        return STRICT;
    }

    /**
     * Returns the maximum number of tokens emitted for one file, excluding the end-of-input token.
     *
     * @return the token limit, default 1,000,000 and strict 100,000, from 1 through {@value #MAX_TOKENS_CEILING}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = MAX_TOKENS_CEILING) int maxTokens() {
        return this.maxTokens;
    }

    /**
     * Returns a copy with a new token limit.
     *
     * <p>The default of 1000000 tokens admits about 170000 lines of the form {@code key = value} in one file, a few
     * megabytes. A host that reads larger generated files raises the limit.
     *
     * @param max the token limit from 1 through {@value #MAX_TOKENS_CEILING}
     * @return a new immutable limit set
     * @throws IllegalArgumentException if {@code max} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public SyntaxLimits withMaxTokens(@Range(from = 1, to = MAX_TOKENS_CEILING) final int max) {
        requireRange("maxTokens", max, 1, MAX_TOKENS_CEILING);
        return new SyntaxLimits(max, this.maxModeDepth, this.maxNesting, this.maxParserFuel,
                this.maxRepeatedErrors, this.maxConditionalNesting, this.maxConditionNesting, this.maxPathDepth);
    }

    /**
     * Returns the maximum frames on the lexer mode stack, including its base frame.
     *
     * @return the mode depth, default 256 and strict 32, from 1 through {@value #MAX_MODE_DEPTH_CEILING}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = MAX_MODE_DEPTH_CEILING) int maxModeDepth() {
        return this.maxModeDepth;
    }

    /**
     * Returns a copy with a new lexer mode-stack depth.
     *
     * @param max the mode depth from 1 through {@value #MAX_MODE_DEPTH_CEILING}
     * @return a new immutable limit set
     * @throws IllegalArgumentException if {@code max} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public SyntaxLimits withMaxModeDepth(@Range(from = 1, to = MAX_MODE_DEPTH_CEILING) final int max) {
        requireRange("maxModeDepth", max, 1, MAX_MODE_DEPTH_CEILING);
        return new SyntaxLimits(this.maxTokens, max, this.maxNesting, this.maxParserFuel,
                this.maxRepeatedErrors, this.maxConditionalNesting, this.maxConditionNesting, this.maxPathDepth);
    }

    /**
     * Returns the maximum parser constructs that may be nested at once.
     *
     * @return the nesting limit, default 128 and strict 32, from 1 through {@value #MAX_NESTING_CEILING}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = MAX_NESTING_CEILING) int maxNesting() {
        return this.maxNesting;
    }

    /**
     * Returns a copy with a new parser nesting limit.
     *
     * <p>The parser descends one call chain per nested construct. Up to 256 every construct fits a thread stack of
     * 1 MiB, and the default of 128 fits 512 KiB. Above 256, deeply nested calls and maps can need more: a host that
     * raises the limit past 256 parses on a thread with a larger stack, for example 16 MiB.
     *
     * @param max the nesting limit from 1 through {@value #MAX_NESTING_CEILING}
     * @return a new immutable limit set
     * @throws IllegalArgumentException if {@code max} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public SyntaxLimits withMaxNesting(@Range(from = 1, to = MAX_NESTING_CEILING) final int max) {
        requireRange("maxNesting", max, 1, MAX_NESTING_CEILING);
        return new SyntaxLimits(this.maxTokens, this.maxModeDepth, max, this.maxParserFuel,
                this.maxRepeatedErrors, this.maxConditionalNesting, this.maxConditionNesting, this.maxPathDepth);
    }

    /**
     * Returns the maximum consecutive parser lookups that may consume no input.
     *
     * @return the parser fuel, default 1,000,000 and strict 100,000, from {@value #MIN_PARSER_FUEL} through
     *         {@value Integer#MAX_VALUE}
     */
    @Contract(pure = true)
    public @Range(from = MIN_PARSER_FUEL, to = Integer.MAX_VALUE) int maxParserFuel() {
        return this.maxParserFuel;
    }

    /**
     * Returns a copy with a new parser fuel budget.
     *
     * @param max the fuel budget from {@value #MIN_PARSER_FUEL} through {@value Integer#MAX_VALUE}
     * @return a new immutable limit set
     * @throws IllegalArgumentException if {@code max} is below {@value #MIN_PARSER_FUEL}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public SyntaxLimits withMaxParserFuel(@Range(from = MIN_PARSER_FUEL, to = Integer.MAX_VALUE) final int max) {
        requireRange("maxParserFuel", max, MIN_PARSER_FUEL, Integer.MAX_VALUE);
        return new SyntaxLimits(this.maxTokens, this.maxModeDepth, this.maxNesting, max,
                this.maxRepeatedErrors, this.maxConditionalNesting, this.maxConditionNesting, this.maxPathDepth);
    }

    /**
     * Returns the maximum parser errors at one position before parsing is abandoned.
     *
     * @return the threshold, default 50 and strict 10, from {@value #MIN_REPEATED_ERRORS} through
     *         {@value #MAX_REPEATED_ERRORS_CEILING}
     */
    @Contract(pure = true)
    public @Range(from = MIN_REPEATED_ERRORS, to = MAX_REPEATED_ERRORS_CEILING) int maxRepeatedErrors() {
        return this.maxRepeatedErrors;
    }

    /**
     * Returns a copy with a new repeated-error threshold.
     *
     * @param max the threshold from {@value #MIN_REPEATED_ERRORS} through
     *            {@value #MAX_REPEATED_ERRORS_CEILING}
     * @return a new immutable limit set
     * @throws IllegalArgumentException if {@code max} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public SyntaxLimits withMaxRepeatedErrors(@Range(
            from = MIN_REPEATED_ERRORS,
            to = MAX_REPEATED_ERRORS_CEILING
    ) final int max) {
        requireRange("maxRepeatedErrors", max, MIN_REPEATED_ERRORS, MAX_REPEATED_ERRORS_CEILING);
        return new SyntaxLimits(this.maxTokens, this.maxModeDepth, this.maxNesting, this.maxParserFuel,
                max, this.maxConditionalNesting, this.maxConditionNesting, this.maxPathDepth);
    }

    /**
     * Returns the maximum {@code #if} groups open at once.
     *
     * @return the conditional nesting limit, default 64 and strict 8, from 1 through
     *         {@value #MAX_NESTING_CEILING}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = MAX_NESTING_CEILING) int maxConditionalNesting() {
        return this.maxConditionalNesting;
    }

    /**
     * Returns a copy with a new conditional-group nesting limit.
     *
     * @param max the limit from 1 through {@value #MAX_NESTING_CEILING}
     * @return a new immutable limit set
     * @throws IllegalArgumentException if {@code max} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public SyntaxLimits withMaxConditionalNesting(@Range(from = 1, to = MAX_NESTING_CEILING) final int max) {
        requireRange("maxConditionalNesting", max, 1, MAX_NESTING_CEILING);
        return new SyntaxLimits(this.maxTokens, this.maxModeDepth, this.maxNesting, this.maxParserFuel,
                this.maxRepeatedErrors, max, this.maxConditionNesting, this.maxPathDepth);
    }

    /**
     * Returns the maximum nesting within one {@code #if} condition.
     *
     * @return the condition nesting limit, default 64 and strict 16, from 1 through
     *         {@value #MAX_NESTING_CEILING}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = MAX_NESTING_CEILING) int maxConditionNesting() {
        return this.maxConditionNesting;
    }

    /**
     * Returns a copy with a new condition nesting limit.
     *
     * @param max the limit from 1 through {@value #MAX_NESTING_CEILING}
     * @return a new immutable limit set
     * @throws IllegalArgumentException if {@code max} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public SyntaxLimits withMaxConditionNesting(@Range(from = 1, to = MAX_NESTING_CEILING) final int max) {
        requireRange("maxConditionNesting", max, 1, MAX_NESTING_CEILING);
        return new SyntaxLimits(this.maxTokens, this.maxModeDepth, this.maxNesting, this.maxParserFuel,
                this.maxRepeatedErrors, this.maxConditionalNesting, max, this.maxPathDepth);
    }

    /**
     * Returns the maximum segments in one section or key path.
     *
     * @return the path depth, default 32 and strict 8, from 1 through {@value #MAX_PATH_DEPTH_CEILING}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = MAX_PATH_DEPTH_CEILING) int maxPathDepth() {
        return this.maxPathDepth;
    }

    /**
     * Returns a copy with a new path depth limit.
     *
     * @param max the path depth from 1 through {@value #MAX_PATH_DEPTH_CEILING}
     * @return a new immutable limit set
     * @throws IllegalArgumentException if {@code max} is outside the documented range
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public SyntaxLimits withMaxPathDepth(@Range(from = 1, to = MAX_PATH_DEPTH_CEILING) final int max) {
        requireRange("maxPathDepth", max, 1, MAX_PATH_DEPTH_CEILING);
        return new SyntaxLimits(this.maxTokens, this.maxModeDepth, this.maxNesting, this.maxParserFuel,
                this.maxRepeatedErrors, this.maxConditionalNesting, this.maxConditionNesting, max);
    }

    /**
     * Compares all eight limits by value.
     *
     * @param other the value to compare
     * @return {@code true} when every limit is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof final SyntaxLimits that
                && this.maxTokens == that.maxTokens
                && this.maxModeDepth == that.maxModeDepth
                && this.maxNesting == that.maxNesting
                && this.maxParserFuel == that.maxParserFuel
                && this.maxRepeatedErrors == that.maxRepeatedErrors
                && this.maxConditionalNesting == that.maxConditionalNesting
                && this.maxConditionNesting == that.maxConditionNesting
                && this.maxPathDepth == that.maxPathDepth;
    }

    /**
     * Returns a polynomial hash over all limits in declaration order.
     *
     * @return a hash consistent with {@link #equals(Object)}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        int result = this.maxTokens;
        result = 31 * result + this.maxModeDepth;
        result = 31 * result + this.maxNesting;
        result = 31 * result + this.maxParserFuel;
        result = 31 * result + this.maxRepeatedErrors;
        result = 31 * result + this.maxConditionalNesting;
        result = 31 * result + this.maxConditionNesting;
        result = 31 * result + this.maxPathDepth;
        return result;
    }

    /**
     * Returns all eight named limits in declaration order.
     *
     * @return a bounded value summary
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "SyntaxLimits[maxTokens=" + this.maxTokens
                + ", maxModeDepth=" + this.maxModeDepth
                + ", maxNesting=" + this.maxNesting
                + ", maxParserFuel=" + this.maxParserFuel
                + ", maxRepeatedErrors=" + this.maxRepeatedErrors
                + ", maxConditionalNesting=" + this.maxConditionalNesting
                + ", maxConditionNesting=" + this.maxConditionNesting
                + ", maxPathDepth=" + this.maxPathDepth + ']';
    }

    /**
     * Rejects a value outside one inclusive range with the public contract's stable message.
     *
     * @param name accessor-style limit name
     * @param value candidate value
     * @param from inclusive lower bound
     * @param to inclusive upper bound
     * @throws IllegalArgumentException if {@code value} is outside the range
     */
    private static void requireRange(@NotNull final String name, final int value, final int from, final int to) {
        if (value < from || value > to) {
            throw new IllegalArgumentException(name + " must be in [" + from + ", " + to + "]: " + value);
        }
    }
}
