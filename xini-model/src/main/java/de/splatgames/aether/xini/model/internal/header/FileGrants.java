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

package de.splatgames.aether.xini.model.internal.header;

import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Maps written quoted {@code open} targets of one file to canonical resource identities.
 *
 * <p>Only successfully resolved targets are retained. Lookups use the target text exactly as written after string
 * decoding; equivalent spellings may therefore be separate keys that map to the same identity. Instances are immutable
 * and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FileGrants {

    /**
     * Shared empty grant set.
     */
    @NotNull
    private static final FileGrants EMPTY = new FileGrants(Map.of());

    /**
     * Canonical identity by decoded target text in deterministic order.
     */
    @NotNull
    private final Map<String, ResourceId> targets;

    /**
     * Stores an immutable validated mapping.
     *
     * @param targets validated target map
     */
    private FileGrants(@NotNull final Map<String, ResourceId> targets) {
        this.targets = targets;
    }

    /**
     * Returns a grant set that resolves no target.
     *
     * @return shared empty grant set
     */
    @NotNull
    @Contract(pure = true)
    public static FileGrants empty() {
        return EMPTY;
    }

    /**
     * Copies resolved targets into deterministic text order.
     *
     * @param targets resolved target map
     * @return an immutable grant set
     * @throws NullPointerException if the map, a key or a value is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    static FileGrants of(@NotNull final Map<String, ResourceId> targets) {
        Objects.requireNonNull(targets, "targets");
        if (targets.isEmpty()) {
            return EMPTY;
        }
        final Map<String, ResourceId> copy = new TreeMap<>();
        for (final Map.Entry<String, ResourceId> entry : targets.entrySet()) {
            copy.put(Objects.requireNonNull(entry.getKey(), "target text"),
                    Objects.requireNonNull(entry.getValue(), "target resource"));
        }
        return new FileGrants(Map.copyOf(copy));
    }

    /**
     * Returns the canonical identity granted to one decoded quoted target.
     *
     * @param text decoded target text exactly as written
     * @return resolved resource identity, or {@code null} when unresolved
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public ResourceId target(@NotNull final String text) {
        return this.targets.get(Objects.requireNonNull(text, "text"));
    }

    /**
     * Compares the complete ordered target mapping.
     *
     * @param other value to compare
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final FileGrants that && this.targets.equals(that.targets));
    }

    /**
     * Hashes the complete ordered target mapping.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        return this.targets.hashCode();
    }

    /**
     * Returns a value-free target-count summary.
     *
     * @return bounded summary
     */
    @NotNull
    @Override
    public String toString() {
        return "FileGrants[" + this.targets.size() + (this.targets.size() == 1 ? " target]" : " targets]");
    }
}
