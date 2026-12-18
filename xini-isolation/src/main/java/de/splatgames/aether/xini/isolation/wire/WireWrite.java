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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Carries one key a mutating function wrote in a worker, with the value the call left there.
 *
 * <p>The value is revealed, as in {@link de.splatgames.aether.xini.runtime.KeyWrite}: the secret flag tells whether the
 * written key is secret, and the host masks the value wherever it shows it. A write never commits anything by itself;
 * the host validates it against its own program and commits it through its ordinary write transaction.
 *
 * <p>The string form names the path and the flag, never the value.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param path written key, never the root
 * @param value revealed encoded value, or {@code null} when the call left an optional key absent
 * @param secret whether the written key is secret
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WireOutcome#writes()
 */
@ApiStatus.Experimental
public record WireWrite(@NotNull XiniPath path, @Nullable WireValue value, boolean secret) {

    /**
     * Validates one write.
     *
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is the root or {@code value} is secret-wrapped
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WireWrite {
        Objects.requireNonNull(path, "path");
        if (path.isRoot()) {
            throw new IllegalArgumentException("a written key is never the root");
        }
        if (value != null && value.isSecret()) {
            throw new IllegalArgumentException("a written value must be revealed");
        }
    }

    /**
     * Compares path, value and flag.
     *
     * @param other value to compare
     * @return whether every component is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final WireWrite that && this.secret == that.secret
                && this.path.equals(that.path) && Objects.equals(this.value, that.value));
    }

    /**
     * Hashes the components, collapsing the value of a secret write to its node count.
     *
     * @return deterministic structural hash that cannot tell equal-shape secret values apart
     */
    @Override
    public int hashCode() {
        final Object valueHash = this.secret && this.value != null ? this.value.nodeCount() : this.value;
        return Objects.hash(this.path, valueHash, this.secret);
    }

    /**
     * Names the path and whether the key is secret, never the value.
     *
     * @return for example {@code WireWrite[a.b, secret=false]}
     */
    @NotNull
    @Override
    public String toString() {
        return "WireWrite[" + this.path + ", secret=" + this.secret + ']';
    }
}
