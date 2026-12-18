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

package de.splatgames.aether.xini.model.query;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies one load of a canonical root resource under a host-selected option label.
 *
 * <p>The resource is the identity returned by resolution, not a path-derived approximation. An empty option label is
 * appropriate when one evaluator performs one load. Values are immutable and thread-safe.
 *
 * @param root canonical root identity
 * @param options host label distinguishing option sets for one root
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public record LoadKey(@NotNull ResourceId root, @NotNull String options) {

    /**
     * Maximum UTF-16 length of the host option label.
     */
    public static final int MAX_OPTIONS_LENGTH = 64;

    /**
     * Validates required components and bounds the host label.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code options} exceeds 64 UTF-16 units
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LoadKey {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(options, "options");
        if (options.length() > MAX_OPTIONS_LENGTH) {
            throw new IllegalArgumentException("options must not exceed 64 UTF-16 units");
        }
    }

    /**
     * Creates the ordinary key for one load of a root.
     *
     * @param root canonical identity returned by the resolver
     * @return a new key with an empty option label
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static LoadKey of(@NotNull final ResourceId root) {
        return new LoadKey(root, "");
    }

    /**
     * Returns a bounded query description without file content.
     *
     * @return the canonical identity and optional host label
     */
    @NotNull
    @Override
    public String toString() {
        return "LoadKey[" + bounded(ModelReports.displayName(this.root))
                + (this.options.isEmpty() ? "" : "#" + this.options) + ']';
    }

    /**
     * Truncates canonical identity text without splitting a surrogate pair.
     *
     * @param value canonical identity
     * @return at most 63 UTF-16 units including an ellipsis
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 60) {
            return value;
        }
        int end = 60;
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}
