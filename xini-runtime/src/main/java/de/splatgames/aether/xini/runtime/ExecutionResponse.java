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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Carries one executor outcome per requested target in request order.
 *
 * <p>A response is non-empty and bounded by {@link ExecutionRequest#MAX_TARGETS}. It does not retain the request;
 * {@link #answers(ExecutionRequest)} validates the cardinality expected at an untrusted executor boundary. Outcome
 * values remain available through their typed variants, while the string representation reports only a count.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable. The outcomes list is an immutable snapshot; thread safety of nested trusted causes follows
 * the cause itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class ExecutionResponse {

    /**
     * Outcomes in request order.
     */
    @NotNull
    private final List<ScriptOutcome> outcomes;

    /**
     * Stores one validated immutable outcome list.
     *
     * @param outcomes outcomes in request order
     * @throws NullPointerException if {@code outcomes} is {@code null}
     */
    private ExecutionResponse(@NotNull final List<ScriptOutcome> outcomes) {
        this.outcomes = Objects.requireNonNull(outcomes, "outcomes");
    }

    /**
     * Creates a response from outcomes in request order.
     *
     * @param outcomes one outcome per requested target
     * @return a new immutable response
     * @throws NullPointerException if {@code outcomes} or an element is {@code null}
     * @throws IllegalArgumentException if the list is empty or contains more than
     *         {@link ExecutionRequest#MAX_TARGETS} entries
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ExecutionResponse of(@NotNull final List<ScriptOutcome> outcomes) {
        Objects.requireNonNull(outcomes, "outcomes");
        if (outcomes.isEmpty() || outcomes.size() > ExecutionRequest.MAX_TARGETS) {
            throw new IllegalArgumentException("outcomes must contain between 1 and 1000000 values: "
                    + outcomes.size());
        }
        final List<ScriptOutcome> copied = new ArrayList<>(outcomes.size());
        int index = 0;
        for (final ScriptOutcome outcome : outcomes) {
            if (index >= ExecutionRequest.MAX_TARGETS) {
                throw new IllegalArgumentException("outcomes must contain at most 1000000 values");
            }
            copied.add(Objects.requireNonNull(outcome, "outcomes[" + index + "]"));
            index++;
        }
        return new ExecutionResponse(List.copyOf(copied));
    }

    /**
     * Creates a single-target response.
     *
     * @param outcome target outcome
     * @return a new immutable response
     * @throws NullPointerException if {@code outcome} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ExecutionResponse of(@NotNull final ScriptOutcome outcome) {
        Objects.requireNonNull(outcome, "outcome");
        return new ExecutionResponse(List.of(outcome));
    }

    /**
     * Returns outcomes in request order.
     *
     * @return the immutable non-empty outcome list
     */
    @NotNull
    @Unmodifiable
    public List<ScriptOutcome> outcomes() {
        return this.outcomes;
    }

    /**
     * Returns the outcome at one target index.
     *
     * @param index zero-based target index
     * @return the corresponding outcome
     * @throws IndexOutOfBoundsException if {@code index} is outside the response
     */
    @NotNull
    public ScriptOutcome outcome(final int index) {
        return this.outcomes.get(index);
    }

    /**
     * Returns the only outcome in a single-target response.
     *
     * @return the sole outcome
     * @throws IllegalStateException if the response contains more than one outcome
     */
    @NotNull
    public ScriptOutcome single() {
        if (this.outcomes.size() != 1) {
            throw new IllegalStateException("single outcome required, but response has " + this.outcomes.size());
        }
        return this.outcomes.getFirst();
    }

    /**
     * Reports whether this response has exactly one outcome per request target.
     *
     * @param request request whose cardinality to verify
     * @return whether the outcome and target counts match
     * @throws NullPointerException if {@code request} is {@code null}
     */
    public boolean answers(@NotNull final ExecutionRequest request) {
        Objects.requireNonNull(request, "request");
        return this.outcomes.size() == request.targets().size();
    }

    /**
     * Compares outcomes in request order.
     *
     * @param other value to compare
     * @return whether both responses contain equal outcome lists
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ExecutionResponse that
                && this.outcomes.equals(that.outcomes));
    }

    /**
     * Hashes outcomes in request order.
     *
     * @return a deterministic structural hash
     */
    @Override
    public int hashCode() {
        return this.outcomes.hashCode();
    }

    /**
     * Returns the outcome count without rendering nested values.
     *
     * @return the payload-free response summary
     */
    @NotNull
    @Override
    public String toString() {
        return "ExecutionResponse[outcomes=" + this.outcomes.size() + ']';
    }
}
