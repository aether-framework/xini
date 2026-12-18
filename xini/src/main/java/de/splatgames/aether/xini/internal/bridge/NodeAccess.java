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

package de.splatgames.aether.xini.internal.bridge;

import de.splatgames.aether.xini.model.value.XiniQuantity;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Map;

/**
 * Carries privileged binding operations from facade-created nodes to built-in codecs.
 *
 * <p>The interface deliberately names only JDK and model types so the acyclic facade package graph remains intact.
 * Implementations
 * may throw the facade's runtime access and binding exceptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public interface NodeAccess {

    /**
     * Reads the node as one supported scalar class.
     *
     * @param <T> result type
     * @param type exact target class
     * @param size whether a long target uses the byte-size conversion row
     * @return converted value
     * @throws RuntimeException if the node cannot be read
     */
    @NotNull
    <T> T read(@NotNull final Class<T> type, final boolean size);

    /**
     * Reads a quantity of one named type, as a strict quantity getter reads it.
     *
     * <p>A value of another quantity type is a type mismatch that names both types; any other value fails as
     * {@code getQuantity} fails.
     *
     * @param typeName name of the expected quantity type
     * @return the quantity
     * @throws NullPointerException if {@code typeName} is {@code null}
     * @throws RuntimeException if the node holds no quantity of that type
     */
    @NotNull
    XiniQuantity readQuantity(@NotNull final String typeName);

    /**
     * Returns facade-created nodes for a list value's elements.
     *
     * @return immutable element-node list in source order
     * @throws RuntimeException if the node is not a list value
     */
    @NotNull
    @Unmodifiable
    List<?> elements();

    /**
     * Returns facade-created nodes for a map value or a section's own keys.
     *
     * @return immutable insertion-ordered node map
     * @throws RuntimeException if the node is neither a map value nor a section
     */
    @NotNull
    @Unmodifiable
    Map<String, ?> entries();

    /**
     * Returns facade-created nodes for a record-valued map, including child sections.
     *
     * @return immutable insertion-ordered node map
     * @throws RuntimeException if the node is neither a map value nor a section
     */
    @NotNull
    @Unmodifiable
    Map<String, ?> recordEntries();

    /**
     * Binds a nested record at the node's section.
     *
     * @param type record class
     * @param lookup constructor and accessor lookup
     * @return bound record
     * @throws RuntimeException if nested binding fails
     */
    @NotNull
    Object bindRecord(@NotNull final Class<?> type, @NotNull final MethodHandles.Lookup lookup);
}
