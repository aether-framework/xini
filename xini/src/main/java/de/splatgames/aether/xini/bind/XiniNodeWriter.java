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

package de.splatgames.aether.xini.bind;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Receives the value or child keys encoded by a {@link XiniCodec}.
 *
 * <p>A node is either one value or a set of keys. Calling {@link #value(Object)} twice, mixing value and key output, or
 * writing one key twice is rejected. Accepted values are XINI scalar carriers, enums, model values, and iteratively
 * validated lists and string-keyed maps of accepted non-null values. Collection nesting is limited to 64 levels.
 *
 * <p>The writer is confined to one encode call and is not thread-safe. Codecs do not retain it after
 * {@link XiniCodec#encode(Object, XiniNodeWriter)} returns.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodec#encode(Object, XiniNodeWriter)
 */
@ApiStatus.NonExtendable
public interface XiniNodeWriter {

    /**
     * Writes the node as one scalar or composite value.
     *
     * @param value accepted non-null Java or XINI value
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the value class is unsupported, collection members are invalid, collection
     *                                  nesting exceeds 64 levels, or a value was already written
     * @throws IllegalStateException if a key was already written
     */
    void value(@NotNull final Object value);

    /**
     * Writes one child key using the built-in value conversion.
     *
     * @param key one non-empty path segment
     * @param value accepted non-null Java or XINI value
     * @return the same writer
     * @throws NullPointerException if {@code key} or {@code value} is {@code null}
     * @throws IllegalArgumentException if the key is not one segment, the key was already written, or the value is
     *                                  unsupported
     * @throws IllegalStateException if a node value was already written
     */
    @NotNull
    XiniNodeWriter set(@NotNull final String key, @NotNull final Object value);

    /**
     * Writes one child key by encoding it through an explicit codec.
     *
     * @param <T> child value type
     * @param key one non-empty path segment
     * @param value non-null child value
     * @param codec codec used to encode the child
     * @return the same writer
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the key is not one segment or was already written
     * @throws IllegalStateException if a node value was already written
     */
    @NotNull
    <T> XiniNodeWriter set(@NotNull final String key, @NotNull final T value, @NotNull final XiniCodec<T> codec);
}
