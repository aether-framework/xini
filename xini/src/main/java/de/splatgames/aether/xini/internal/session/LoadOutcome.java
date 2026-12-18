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

package de.splatgames.aether.xini.internal.session;

import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.state.PublishedState;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents either one published state or the diagnostics that prevented publication.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LoadOutcome {

    /**
     * Published state after success.
     */
    @Nullable
    private final PublishedState state;

    /**
     * Rendered failure after an unsuccessful load.
     */
    @Nullable
    private final Failure failure;

    /**
     * Stores exactly one branch.
     *
     * @param state loaded state or null
     * @param failure failure or null
     */
    private LoadOutcome(@Nullable final PublishedState state, @Nullable final Failure failure) {
        this.state = state;
        this.failure = failure;
    }

    /**
     * Creates a successful outcome.
     *
     * @param state published state
     * @return a new loaded outcome
     * @throws NullPointerException if {@code state} is {@code null}
     */
    @NotNull
    static LoadOutcome loaded(@NotNull final PublishedState state) {
        return new LoadOutcome(Objects.requireNonNull(state, "state"), null);
    }

    /**
     * Creates a failed outcome.
     *
     * @param failure rendered failure
     * @return a new failed outcome
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    @NotNull
    static LoadOutcome failed(@NotNull final Failure failure) {
        return new LoadOutcome(null, Objects.requireNonNull(failure, "failure"));
    }

    /**
     * Reports whether a state was published.
     *
     * @return whether loading succeeded
     */
    public boolean isLoaded() {
        return this.state != null;
    }

    /**
     * Returns the published state.
     *
     * @return the loaded state
     * @throws IllegalStateException if loading failed
     */
    @NotNull
    public PublishedState state() {
        if (this.state == null) {
            throw new IllegalStateException("a failed load has no published state");
        }
        return this.state;
    }

    /**
     * Returns the rendered failure.
     *
     * @return the load failure
     * @throws IllegalStateException if loading succeeded
     */
    @NotNull
    public Failure failure() {
        if (this.failure == null) {
            throw new IllegalStateException("a loaded outcome has no failure");
        }
        return this.failure;
    }
}
