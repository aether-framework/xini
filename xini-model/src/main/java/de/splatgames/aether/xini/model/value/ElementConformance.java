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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Locates one failed element conformance inside a composite source value.
 *
 * <p>The half-open range uses absolute UTF-16 offsets in the source document. The held conformance is always a failure;
 * its offending value is intentionally omitted from {@link #toString()} because it may belong to a secret key.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param start inclusive absolute UTF-16 offset
 * @param end exclusive absolute UTF-16 offset
 * @param conformance failed element conformance
 * @author Erik Pförtner
 * @since 0.1.0
 * @see InferredValue#elementFailures()
 */
@ApiStatus.Experimental
public record ElementConformance(@Range(from = 0, to = Integer.MAX_VALUE) int start,
                                 @Range(from = 0, to = Integer.MAX_VALUE) int end,
                                 @NotNull Conformance conformance) {

    /**
     * Validates the half-open range and failed result.
     *
     * @throws NullPointerException if {@code conformance} is {@code null}
     * @throws IllegalArgumentException if {@code start} is negative, {@code end} precedes {@code start}, or the result
     *                                  conforms
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ElementConformance {
        Objects.requireNonNull(conformance, "conformance");
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("element range requires 0 <= start <= end");
        }
        if (conformance.conforms()) {
            throw new IllegalArgumentException("element conformance must be a failure");
        }
    }

    /**
     * Returns a bounded value-free description of the range and failure category.
     *
     * @return range and conformance outcome without source text
     */
    @NotNull
    @Override
    public String toString() {
        return "ElementConformance[" + this.start + ".." + this.end + ", "
                + this.conformance.outcome() + ']';
    }
}
