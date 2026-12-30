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

import java.util.Objects;

/**
 * Describes one source-positioned observation made while a value is decoded or inferred.
 *
 * <p>The primary and optional related ranges are half-open UTF-16 offsets. Before inference they may be relative to a
 * token; {@link #shifted(int)} converts both ranges to a containing source coordinate system. Payload presence is fixed
 * by {@link Kind}; source-derived payloads are deliberately omitted from {@link #toString()}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param kind observation category
 * @param start inclusive primary UTF-16 offset
 * @param end exclusive primary UTF-16 offset
 * @param relatedStart inclusive related offset, or {@link #NO_RANGE}
 * @param relatedEnd exclusive related offset, or {@link #NO_RANGE}
 * @param first first source or type payload, according to {@code kind}
 * @param second second type payload, according to {@code kind}
 * @param literal literal-classification payload, according to {@code kind}
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public record ValueFinding(@NotNull Kind kind, int start, int end, int relatedStart, int relatedEnd,
                           @Nullable String first, @Nullable String second, @Nullable LiteralFinding literal) {

    /**
     * Marks both endpoints of an absent related range.
     */
    public static final int NO_RANGE = -1;

    /**
     * Validates ranges and the payload shape required by the observation kind.
     *
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if a range or payload shape is invalid
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ValueFinding {
        Objects.requireNonNull(kind, "kind");
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("primary range requires 0 <= start <= end");
        }
        final boolean noRelated = relatedStart == NO_RANGE && relatedEnd == NO_RANGE;
        final boolean validRelated = relatedStart >= 0 && relatedEnd >= relatedStart;
        if (!noRelated && !validRelated) {
            throw new IllegalArgumentException("related range must be absent or satisfy 0 <= start <= end");
        }
        final boolean validPayload = switch (kind) {
            case LITERAL -> first != null && second == null && literal != null && noRelated;
            case SUSPICIOUS_ESCAPE, BARE_ELEMENT, UNIT_ELEMENT ->
                    first != null && second == null && literal == null && noRelated;
            case ELEMENT_TYPE_MISMATCH -> first != null && second != null && literal == null && validRelated;
            case DUPLICATE_MAP_KEY -> first != null && second == null && literal == null && validRelated;
            case UNKNOWN_ESCAPE, MALFORMED_ESCAPE, CODE_POINT_OUT_OF_RANGE, SURROGATE_ESCAPE,
                    NUL_BEFORE_DIGIT, INTERPOLATION_ESCAPE, MALFORMED_UTF16 ->
                    first == null && second == null && literal == null && noRelated;
        };
        if (!validPayload) {
            throw new IllegalArgumentException("payload does not match " + kind);
        }
    }

    /**
     * Reports whether the observation prevents construction of a value.
     *
     * @return {@code false} only for literal lints and suspicious path escapes
     */
    @Contract(pure = true)
    public boolean isError() {
        return this.kind != Kind.LITERAL && this.kind != Kind.SUSPICIOUS_ESCAPE;
    }

    /**
     * Reports whether a supporting source range is present.
     *
     * @return whether {@code relatedStart} is non-negative
     */
    @Contract(pure = true)
    public boolean hasRelated() {
        return this.relatedStart >= 0;
    }

    /**
     * Moves the primary and present related ranges by a signed delta.
     *
     * @param delta signed UTF-16 offset adjustment
     * @return a new finding in the shifted coordinate system
     * @throws IllegalArgumentException if an adjusted endpoint is negative or overflows an {@code int}
     */
    @NotNull
    @Contract(pure = true)
    public ValueFinding shifted(final int delta) {
        final int shiftedStart = shiftedOffset(this.start, delta);
        final int shiftedEnd = shiftedOffset(this.end, delta);
        final int shiftedRelatedStart = this.hasRelated() ? shiftedOffset(this.relatedStart, delta) : NO_RANGE;
        final int shiftedRelatedEnd = this.hasRelated() ? shiftedOffset(this.relatedEnd, delta) : NO_RANGE;
        return new ValueFinding(this.kind, shiftedStart, shiftedEnd, shiftedRelatedStart, shiftedRelatedEnd,
                this.first, this.second, this.literal);
    }

    /**
     * Compares every range and payload component structurally.
     *
     * @param other candidate object
     * @return whether every component is equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ValueFinding finding)) {
            return false;
        }
        return this.kind == finding.kind && this.start == finding.start && this.end == finding.end
                && this.relatedStart == finding.relatedStart && this.relatedEnd == finding.relatedEnd
                && Objects.equals(this.first, finding.first) && Objects.equals(this.second, finding.second)
                && Objects.equals(this.literal, finding.literal);
    }

    /**
     * Hashes all components without depending on enum identity hashes.
     *
     * @return a deterministic structural hash
     */
    @Override
    public int hashCode() {
        int hash = this.kind.name().hashCode();
        hash = 31 * hash + this.start;
        hash = 31 * hash + this.end;
        hash = 31 * hash + this.relatedStart;
        hash = 31 * hash + this.relatedEnd;
        hash = 31 * hash + Objects.hashCode(this.first);
        hash = 31 * hash + Objects.hashCode(this.second);
        if (this.literal != null) {
            hash = 31 * hash + this.literal.kind().name().hashCode();
            hash = 31 * hash + Objects.hashCode(this.literal.subject());
            hash = 31 * hash + Objects.hashCode(this.literal.detail());
        }
        return hash;
    }

    /**
     * Returns a source-text-free description of the kind and primary range.
     *
     * @return the bounded description
     */
    @NotNull
    @Override
    public String toString() {
        return "ValueFinding[kind=" + this.kind + ", " + this.start + ".." + this.end + "]";
    }

    /**
     * Adds an offset while translating overflow and a negative result into one contract failure.
     *
     * @param offset non-negative endpoint
     * @param delta requested adjustment
     * @return adjusted non-negative endpoint
     * @throws IllegalArgumentException if the result is negative or outside the {@code int} range
     */
    private static int shiftedOffset(final int offset, final int delta) {
        final int result;
        try {
            result = Math.addExact(offset, delta);
        } catch (final ArithmeticException exception) {
            throw new IllegalArgumentException("shifted offset is outside the int range", exception);
        }
        if (result < 0) {
            throw new IllegalArgumentException("shifted offset is negative");
        }
        return result;
    }

    /**
     * Names the closed set of value observations understood by the model diagnostic binder.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Kind {
        /**
         * A context-free literal-classification lint.
         */
        LITERAL,
        /**
         * An escape is absent from the supported table.
         */
        UNKNOWN_ESCAPE,
        /**
         * An escape is incomplete or has malformed hexadecimal digits.
         */
        MALFORMED_ESCAPE,
        /**
         * A Unicode escape names a value above U+10FFFF.
         */
        CODE_POINT_OUT_OF_RANGE,
        /**
         * A Unicode escape names an unpaired surrogate.
         */
        SURROGATE_ESCAPE,
        /**
         * A null escape is followed directly by an ASCII digit.
         */
        NUL_BEFORE_DIGIT,
        /**
         * A reserved interpolation escape was encountered.
         */
        INTERPOLATION_ESCAPE,
        /**
         * A decoded ordinary string resembles a drive path containing an active escape.
         */
        SUSPICIOUS_ESCAPE,
        /**
         * A composite element is text without quotes.
         */
        BARE_ELEMENT,
        /**
         * A complete unit-shaped composite element whose kind depends on the path's declared type.
         */
        UNIT_ELEMENT,
        /**
         * A live composite element cannot share one inferred type with earlier elements.
         */
        ELEMENT_TYPE_MISMATCH,
        /**
         * A decoded map key repeats an earlier key in the same map.
         */
        DUPLICATE_MAP_KEY,
        /**
         * Source text contains an unpaired UTF-16 surrogate.
         */
        MALFORMED_UTF16
    }
}
