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

import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies the declaration chain of one non-root path within one load.
 *
 * <p>The full path participates in equality and hashing. Values are immutable and thread-safe.
 *
 * @param load containing load
 * @param path non-root key path
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public record KeyRef(@NotNull LoadKey load, @NotNull XiniPath path) {

    /**
     * Validates the required load and non-root key path.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code path} is the root path
     */
    @SuppressWarnings("RequireJavadocComplete")
    public KeyRef {
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(path, "path");
        if (path.isRoot()) {
            throw new IllegalArgumentException("a key reference requires a non-root path");
        }
    }

    /**
     * Returns a bounded query description without a value.
     *
     * @return the bounded key path
     */
    @NotNull
    @Override
    public String toString() {
        final String value = this.path.toString();
        if (value.length() <= 60) {
            return "KeyRef[" + value + ']';
        }
        int end = 60;
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return "KeyRef[" + value.substring(0, end) + "...]";
    }
}
