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

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Implements one built-in scalar getter row.
 *
 * @param <T> scalar carrier type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScalarCodec<T> implements XiniCodec<T> {

    /**
     * Exact Java carrier class.
     */
    @NotNull
    private final Class<T> type;

    /**
     * Whether the long carrier uses the size conversion row.
     */
    private final boolean size;

    /**
     * Stable factory-style description.
     */
    @NotNull
    private final String description;

    /**
     * Creates one scalar codec.
     *
     * @param type exact carrier class
     * @param size size-row flag
     * @param description stable description
     */
    ScalarCodec(@NotNull final Class<T> type, final boolean size, @NotNull final String description) {
        this.type = type;
        this.size = size;
        this.description = description;
    }

    /**
     * Reads the scalar through the facade-created node carrier.
     *
     * @param node source node
     * @return converted scalar
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws XiniDecodeException if the node is foreign
     */
    @NotNull
    @Override
    public T decode(@NotNull final XiniNode node) {
        Objects.requireNonNull(node, "node");
        return XiniCodecs.access(node).read(this.type, this.size);
    }

    /**
     * Writes the scalar unchanged.
     *
     * @param value scalar value
     * @param out destination writer
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public void encode(@NotNull final T value, @NotNull final XiniNodeWriter out) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(out, "out").value(value);
    }

    /**
     * Returns the stable built-in constant description.
     *
     * @return factory-style description
     */
    @NotNull
    @Override
    public String toString() {
        return this.description;
    }
}
