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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Holds the result of decoding one delimited XINI string token.
 *
 * <p>A decoded result alone carries text. Invalid escapes and malformed UTF-16 carry source-relative findings;
 * lexer-established untermination and block-opener failures carry none. Descriptions never include source or decoded
 * text, so they are safe to use before a caller knows whether the containing key is secret.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see StringLiterals
 */
@ApiStatus.Experimental
public final class DecodedString {

    /**
     * Terminal decoding category.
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
         * The value decoded successfully.
         */
        DECODED,
        /**
         * One or more escape sequences are invalid.
         */
        INVALID_ESCAPE,
        /**
         * The token lacks its closing delimiter.
         */
        UNTERMINATED,
        /**
         * A block opener is not followed by blanks and a line terminator.
         */
        MALFORMED_OPENER,
        /**
         * The token text contains an unpaired surrogate.
         */
        MALFORMED_TEXT
    }

    /**
     * Terminal category.
     */
    @NotNull
    private final Outcome outcome;
    /**
     * Decoded text, present exactly for a decoded outcome.
     */
    @Nullable
    private final String value;
    /**
     * Immutable source-relative observations.
     */
    @NotNull
    private final List<ValueFinding> findings;
    /**
     * Whether additional escape problems were omitted at the fixed cap.
     */
    private final boolean truncated;

    /**
     * Stores a validated decoding result.
     *
     * @param outcome terminal category
     * @param value decoded text, or {@code null}
     * @param findings source-relative observations
     * @param truncated whether further escape observations were dropped
     * @throws NullPointerException if {@code outcome}, {@code findings}, or a finding is {@code null}
     * @throws IllegalArgumentException if value, findings, or truncation do not match the outcome
     */
    DecodedString(@NotNull final Outcome outcome, @Nullable final String value,
                  @NotNull final List<ValueFinding> findings, final boolean truncated) {
        this.outcome = Objects.requireNonNull(outcome, "outcome");
        this.findings = List.copyOf(Objects.requireNonNull(findings, "findings"));
        this.value = value;
        this.truncated = truncated;
        final boolean valid = switch (outcome) {
            case DECODED -> value != null && !truncated && this.findings.size() <= 1
                    && this.findings.stream().allMatch(finding ->
                    finding.kind() == ValueFinding.Kind.SUSPICIOUS_ESCAPE);
            case INVALID_ESCAPE -> value == null && !this.findings.isEmpty()
                    && this.findings.size() <= StringLiterals.MAX_PROBLEMS
                    && this.findings.stream().allMatch(DecodedString::isEscapeProblem);
            case UNTERMINATED, MALFORMED_OPENER -> value == null && this.findings.isEmpty() && !truncated;
            case MALFORMED_TEXT -> value == null && this.findings.size() == 1 && !truncated
                    && this.findings.getFirst().kind() == ValueFinding.Kind.MALFORMED_UTF16;
        };
        if (!valid) {
            throw new IllegalArgumentException("value, findings, or truncation do not match " + outcome);
        }
        int previousEnd = -1;
        for (final ValueFinding finding : this.findings) {
            if (finding.start() < previousEnd) {
                throw new IllegalArgumentException("findings are not ascending and non-overlapping");
            }
            previousEnd = finding.end();
        }
    }

    /**
     * Returns the terminal category.
     *
     * @return the decoding outcome
     */
    @NotNull
    @Contract(pure = true)
    public Outcome outcome() {
        return this.outcome;
    }

    /**
     * Returns decoded text only after successful decoding.
     *
     * @return decoded well-formed text, or {@code null} for every non-decoded outcome
     */
    @Nullable
    @Contract(pure = true)
    public String value() {
        return this.value;
    }

    /**
     * Reports whether decoded text is available.
     *
     * @return whether the outcome is {@link Outcome#DECODED}
     */
    @Contract(pure = true)
    public boolean isDecoded() {
        return this.outcome == Outcome.DECODED;
    }

    /**
     * Returns source-relative findings in ascending range order.
     *
     * @return immutable observations
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<ValueFinding> findings() {
        return this.findings;
    }

    /**
     * Reports whether more than {@link StringLiterals#MAX_PROBLEMS} escape problems occurred.
     *
     * @return whether further problems were omitted
     */
    @Contract(pure = true)
    public boolean truncated() {
        return this.truncated;
    }

    /**
     * Compares the complete decoding result structurally.
     *
     * @param other candidate object
     * @return whether all four properties are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof DecodedString decoded)) {
            return false;
        }
        return this.outcome == decoded.outcome && Objects.equals(this.value, decoded.value)
                && this.findings.equals(decoded.findings) && this.truncated == decoded.truncated;
    }

    /**
     * Hashes the complete decoding result without exposing decoded text.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        int hash = this.outcome.name().hashCode();
        hash = 31 * hash + Objects.hashCode(this.value);
        hash = 31 * hash + this.findings.hashCode();
        return 31 * hash + Boolean.hashCode(this.truncated);
    }

    /**
     * Returns a source-text-free bounded summary.
     *
     * @return outcome and retained finding count
     */
    @NotNull
    @Override
    public String toString() {
        return "DecodedString[outcome=" + this.outcome + ", findings=" + this.findings.size() + "]";
    }

    /**
     * Reports whether a finding belongs to the invalid-escape outcome.
     *
     * @param finding observation to classify
     * @return whether it is one of the six escape problem kinds
     */
    private static boolean isEscapeProblem(@NotNull final ValueFinding finding) {
        return switch (finding.kind()) {
            case UNKNOWN_ESCAPE, MALFORMED_ESCAPE, CODE_POINT_OUT_OF_RANGE, SURROGATE_ESCAPE,
                    NUL_BEFORE_DIGIT, INTERPOLATION_ESCAPE -> true;
            default -> false;
        };
    }
}
