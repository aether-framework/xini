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
 * Implements the exact-name enum conversion row.
 *
 * @param <E> enum type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EnumCodec<E extends Enum<E>> implements XiniCodec<E> {

    /**
     * Exact enum class.
     */
    @NotNull
    private final Class<E> type;

    /**
     * Creates one enum codec.
     *
     * @param type exact enum class
     */
    EnumCodec(@NotNull final Class<E> type) {
        this.type = type;
    }

    /**
     * Reads a string and matches one exact enum constant name.
     *
     * @param node source node
     * @return matched constant
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws XiniDecodeException if the node is foreign
     */
    @NotNull
    @Override
    public E decode(@NotNull final XiniNode node) {
        Objects.requireNonNull(node, "node");
        return XiniCodecs.access(node).read(this.type, false);
    }

    /**
     * Writes the enum constant as its exact name.
     *
     * @param value enum constant
     * @param out destination writer
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public void encode(@NotNull final E value, @NotNull final XiniNodeWriter out) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(out, "out").value(value);
    }

    /**
     * Returns a factory-style description containing the binary class name.
     *
     * @return codec description
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniCodecs.enumOf(" + this.type.getName() + ')';
    }
}
