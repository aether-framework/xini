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

package de.splatgames.aether.xini.internal.bind;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Carries one successful nested record value or a failed binding marker.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BindOutcome {

    /**
     * Shared failed marker.
     */
    @NotNull
    private static final BindOutcome FAILED = new BindOutcome(null, false);

    /**
     * Bound value, or {@code null} on failure.
     */
    @Nullable
    private final Object value;

    /**
     * Whether any component received a secret value.
     */
    private final boolean secret;

    /**
     * Stores one outcome.
     *
     * @param value bound value, or {@code null}
     * @param secret secret-taint flag
     */
    private BindOutcome(@Nullable final Object value, final boolean secret) {
        this.value = value;
        this.secret = secret;
    }

    /**
     * Creates one successful outcome.
     *
     * @param value non-null bound record
     * @param secret whether its construction received a secret value
     * @return new successful outcome
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    static BindOutcome success(@NotNull final Object value, final boolean secret) {
        return new BindOutcome(Objects.requireNonNull(value, "value"), secret);
    }

    /**
     * Returns the shared failed outcome.
     *
     * @return failed marker
     */
    @NotNull
    static BindOutcome failed() {
        return FAILED;
    }

    /**
     * Reports whether binding produced a record.
     *
     * @return success flag
     */
    boolean succeeded() {
        return this.value != null;
    }

    /**
     * Returns the bound record.
     *
     * @return non-null value
     * @throws IllegalStateException if binding failed
     */
    @NotNull
    Object value() {
        if (this.value == null) {
            throw new IllegalStateException("binding failed");
        }
        return this.value;
    }

    /**
     * Reports whether construction received a secret value.
     *
     * @return secret-taint flag
     */
    boolean secret() {
        return this.secret;
    }

    /**
     * Returns a value-free outcome summary.
     *
     * @return status and secret-taint state
     */
    @NotNull
    @Override
    public String toString() {
        return this.value == null ? "BindOutcome[failed]" : "BindOutcome[success, secret=" + this.secret + ']';
    }
}
