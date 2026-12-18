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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Identifies one source supplied to an isolated XINI run.
 *
 * <p>The key selects the source in the worker task context. The resource retains the host's canonical identity because
 * the process framework reconstructs worker source units from names and text alone. The mode is the already-decided
 * effective script mode; the worker never grants itself a more permissive mode.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param key non-empty task source key of at most 1,024 UTF-16 units
 * @param resource canonical host resource identity
 * @param mode effective script mode
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public record WireFile(@NotNull String key, @NotNull ResourceId resource, @NotNull ScriptMode mode) {

    /**
     * Validates the source key and required metadata.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code key} is empty or longer than 1,024 UTF-16 units
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WireFile {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(mode, "mode");
        if (key.isEmpty() || key.length() > 1_024) {
            throw new IllegalArgumentException("key must contain between 1 and 1024 characters");
        }
    }

    /**
     * Compares every source identity component.
     *
     * @param other candidate source metadata
     * @return whether every component is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public final boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final WireFile that && this.key.equals(that.key)
                && this.resource.equals(that.resource) && this.mode == that.mode);
    }

    /**
     * Hashes source metadata without an enum identity contribution.
     *
     * @return deterministic structural hash
     */
    @Override
    public final int hashCode() {
        return Objects.hash(this.key, this.resource, this.mode.name());
    }
}
