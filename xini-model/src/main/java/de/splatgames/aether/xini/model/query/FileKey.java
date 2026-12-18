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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies one file within one model load.
 *
 * <p>Both components use structural equality, making freshly built equal keys hit the same query memo. Values are
 * immutable and thread-safe.
 *
 * @param load containing load
 * @param resource canonical file identity
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public record FileKey(@NotNull LoadKey load, @NotNull ResourceId resource) {

    /**
     * Rejects null components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FileKey {
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(resource, "resource");
    }

    /**
     * Reports whether the resource is the load root.
     *
     * @return {@code true} when both canonical identities are equal
     */
    @Contract(pure = true)
    public boolean isRoot() {
        return this.resource.equals(this.load.root());
    }

    /**
     * Returns a bounded query description without file content.
     *
     * @return the canonical resource identity
     */
    @NotNull
    @Override
    public String toString() {
        final String value = this.resource.canonical();
        if (value.length() <= 60) {
            return "FileKey[" + value + ']';
        }
        int end = 60;
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return "FileKey[" + value.substring(0, end) + "...]";
    }
}
