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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Carries the outcome of one computed key a worker evaluated beyond the targets of a request.
 *
 * <p>A worker that evaluates a target also settles the computed keys the target read. It may return their outcomes,
 * so that a host answers later reads of them without another round trip. An extra is a plain result: a value or
 * nothing, without key writes. The host accepts it only for a computed key of its own state and validates it like an
 * answer to a target.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param key computed key the outcome belongs to
 * @param outcome outcome of the key, of kind {@link WireOutcome.Kind#VALUE} or {@link WireOutcome.Kind#NOTHING}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WorkerResponse#extras()
 */
@ApiStatus.Experimental
public record WireExtra(@NotNull XiniPath key, @NotNull WireOutcome outcome) {

    /**
     * Validates the key and the form of the outcome.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code key} is the root, or the outcome is neither a value nor nothing or
     *                                  carries writes
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WireExtra {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(outcome, "outcome");
        if (key.isRoot()) {
            throw new IllegalArgumentException("an extra key is never the root");
        }
        if (outcome.kind() != WireOutcome.Kind.VALUE && outcome.kind() != WireOutcome.Kind.NOTHING) {
            throw new IllegalArgumentException("an extra carries a value or nothing");
        }
        if (!outcome.writes().isEmpty()) {
            throw new IllegalArgumentException("an extra carries no writes");
        }
    }

    /**
     * Names the key and the shape of the outcome, never a value.
     *
     * @return for example {@code WireExtra[a.b, WireOutcome[VALUE, nodes=1, reads=0, secret=false]]}
     */
    @NotNull
    @Override
    public String toString() {
        return "WireExtra[" + this.key + ", " + this.outcome + ']';
    }
}
