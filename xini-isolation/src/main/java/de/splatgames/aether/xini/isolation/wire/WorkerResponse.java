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

package de.splatgames.aether.xini.isolation.wire;

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Carries one ordered outcome per target of an isolated request, and the outcomes of computed keys the worker settled
 * on the way.
 *
 * <p>The extras are advisory: a host may use them to answer later reads without another round trip, after it has
 * validated each against its own state, and may ignore them.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The outcome list is copied at construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniWire#RESPONSE
 */
@ApiStatus.Experimental
public final class WorkerResponse {

    /**
     * Ordered target outcomes.
     */
    @NotNull
    private final List<WireOutcome> outcomes;

    /**
     * Outcomes of further computed keys, in the order the worker gave them.
     */
    @NotNull
    private final List<WireExtra> extras;

    /**
     * Copies and validates a bounded non-empty outcome list and a bounded extra list.
     *
     * @param outcomes ordered target outcomes
     * @param extras outcomes of further computed keys
     * @throws NullPointerException if a list or an element is {@code null}
     * @throws IllegalArgumentException if the outcome list is empty, a list exceeds the execution-request target limit
     *                                  or two extras name one key
     */
    private WorkerResponse(@NotNull final List<WireOutcome> outcomes, @NotNull final List<WireExtra> extras) {
        Objects.requireNonNull(outcomes, "outcomes");
        Objects.requireNonNull(extras, "extras");
        if (outcomes.isEmpty() || outcomes.size() > ExecutionRequest.MAX_TARGETS) {
            throw new IllegalArgumentException("outcomes must contain between 1 and 1000000 elements");
        }
        if (extras.size() > ExecutionRequest.MAX_TARGETS) {
            throw new IllegalArgumentException("extras must contain at most 1000000 elements");
        }
        this.outcomes = List.copyOf(outcomes);
        this.extras = List.copyOf(extras);
        final Set<XiniPath> keys = new HashSet<>(this.extras.size());
        for (final WireExtra extra : this.extras) {
            if (!keys.add(extra.key())) {
                throw new IllegalArgumentException("extras name one key twice");
            }
        }
    }

    /**
     * Creates an immutable response without extras.
     *
     * @param outcomes ordered target outcomes
     * @return new response
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException if the list is empty or exceeds the execution-request target limit
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    public static WorkerResponse of(@NotNull final List<WireOutcome> outcomes) {
        return new WorkerResponse(outcomes, List.of());
    }

    /**
     * Creates an immutable response with the outcomes of further computed keys.
     *
     * @param outcomes ordered target outcomes
     * @param extras outcomes of computed keys that are no target, each key at most once
     * @return new response
     * @throws NullPointerException if a list or an element is {@code null}
     * @throws IllegalArgumentException if the outcome list is empty, a list exceeds
     *                                  {@link ExecutionRequest#MAX_TARGETS} elements or two extras name one key
     */
    @NotNull
    @Contract(value = "null, _ -> fail; _, null -> fail; _, _ -> new", pure = true)
    public static WorkerResponse of(@NotNull final List<WireOutcome> outcomes, @NotNull final List<WireExtra> extras) {
        return new WorkerResponse(outcomes, extras);
    }

    /**
     * Returns target outcomes in request order.
     *
     * @return immutable non-empty outcome list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<WireOutcome> outcomes() {
        return this.outcomes;
    }

    /**
     * Returns the outcomes of computed keys the worker settled besides the targets.
     *
     * @return immutable extras; empty when the worker sent none
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<WireExtra> extras() {
        return this.extras;
    }

    /**
     * Reports whether the response contains one outcome for every request target.
     *
     * @param request request to compare
     * @return whether target and outcome counts are equal
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @Contract(value = "null -> fail", pure = true)
    public boolean answers(@NotNull final WorkerRequest request) {
        return this.outcomes.size() == Objects.requireNonNull(request, "request").targets().size();
    }

    /**
     * Compares ordered outcomes and extras.
     *
     * @param other value to compare
     * @return whether both responses carry equal outcomes and extras
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final WorkerResponse that && this.outcomes.equals(that.outcomes)
                && this.extras.equals(that.extras));
    }

    /**
     * Hashes ordered outcomes and extras.
     *
     * @return deterministic structural hash; the hash of the outcome list for a response without extras
     */
    @Override
    public int hashCode() {
        return this.extras.isEmpty() ? this.outcomes.hashCode() : 31 * this.outcomes.hashCode()
                + this.extras.hashCode();
    }

    /**
     * Returns the outcome and extra counts without any payload.
     *
     * @return bounded response summary
     */
    @NotNull
    @Override
    public String toString() {
        return "WorkerResponse[outcomes=" + this.outcomes.size()
                + (this.extras.isEmpty() ? "" : ", extras=" + this.extras.size()) + ']';
    }
}
