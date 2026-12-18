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
 * Identifies the {@code local} entry of one non-root path within one file.
 *
 * <p>A {@code local} entry belongs to its file only. {@link KeyRef} identifies the public key of the same path, which
 * is unrelated to it. The full path participates in equality and hashing. Values are immutable and thread-safe.
 *
 * @param file file that holds the entry
 * @param path non-root key path
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniModelQueries#LOCAL_DECLARED_TYPE
 */
@ApiStatus.Experimental
public record LocalKeyRef(@NotNull FileKey file, @NotNull XiniPath path) {

    /**
     * Validates the required file and non-root key path.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code path} is the root path
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LocalKeyRef {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(path, "path");
        if (path.isRoot()) {
            throw new IllegalArgumentException("a local key reference requires a non-root path");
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
            return "LocalKeyRef[" + value + ']';
        }
        int end = 60;
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return "LocalKeyRef[" + value.substring(0, end) + "...]";
    }
}
