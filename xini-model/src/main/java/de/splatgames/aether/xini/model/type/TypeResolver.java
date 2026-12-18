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

package de.splatgames.aether.xini.model.type;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Resolves script-declared type names for the scope of one file.
 *
 * <p>Implementations are pure and deterministic. For a non-null unqualified name they return either a named type or
 * {@code null}, and never throw. A result is never built in, a list, a map, optional or a quantity; those forms are
 * resolved by the model. The model passes a separately configured resolver for each file.
 *
 * <h2>Thread safety</h2>
 * The interface imposes no synchronization. An implementation documents its own thread-safety policy; immutable
 * implementations are suitable for concurrent model analyses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TypeRef
 */
@ApiStatus.Experimental
@ApiStatus.OverrideOnly
public interface TypeResolver {

    /**
     * A stateless resolver that declares no types or enum variants.
     */
    @NotNull
    TypeResolver NONE = new TypeResolver() {
        /*
         * Resolves no declared name and rejects a null argument.
         */
        @Nullable
        @Override
        @SuppressWarnings("RequireJavadocPresent")
        public XiniType resolve(@NotNull final String name) {
            Objects.requireNonNull(name, "name");
            return null;
        }

        /*
         * Finds no enum declaration and rejects a null argument.
         */
        @Nullable
        @Override
        @SuppressWarnings("RequireJavadocPresent")
        public @Unmodifiable List<String> enumVariants(@NotNull final String name) {
            Objects.requireNonNull(name, "name");
            return null;
        }

        /*
         * Returns the stable diagnostic name of the empty resolver.
         */
        @NotNull
        @Override
        @SuppressWarnings("RequireJavadocPresent")
        public String toString() {
            return "TypeResolver.NONE";
        }
    };

    /**
     * Resolves one unqualified name in the current file's script type namespace.
     *
     * @param name the non-null unqualified name
     * @return a non-optional named type, or {@code null} when no declaration has that name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    XiniType resolve(@NotNull final String name);

    /**
     * Returns the variant names of an enum declaration in declaration order.
     *
     * <p>An implementation that does not expose enum declarations inherits a result of {@code null}. A non-null result
     * is immutable and contains no null elements.
     *
     * @param name the non-null unqualified name
     * @return the immutable declaration-order variants, or {@code null} when the name is not an enum
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    default @Unmodifiable List<String> enumVariants(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return null;
    }
}
