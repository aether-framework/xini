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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Applies one codec to every element of an ordered list value.
 *
 * @param <T> element type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ListCodec<T> implements XiniCodec<List<T>> {

    /**
     * Element codec.
     */
    @NotNull
    private final XiniCodec<T> element;

    /**
     * Creates one list codec.
     *
     * @param element element codec
     */
    ListCodec(@NotNull final XiniCodec<T> element) {
        this.element = element;
    }

    /**
     * Decodes source-order element nodes.
     *
     * @param node list node
     * @return immutable decoded list
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws XiniDecodeException if the node is foreign, is not a list, or an element codec returns {@code null}
     */
    @NotNull
    @Override
    public List<T> decode(@NotNull final XiniNode node) {
        Objects.requireNonNull(node, "node");
        final List<?> nodes = XiniCodecs.access(node).elements();
        final List<T> result = new ArrayList<>(nodes.size());
        for (int index = 0; index < nodes.size(); index++) {
            final Object candidate = nodes.get(index);
            if (!(candidate instanceof final XiniNode elementNode)) {
                throw new XiniDecodeException("built-in codecs decode only nodes created by XINI");
            }
            final T value = this.element.decode(elementNode);
            if (value == null) {
                throw new XiniDecodeException("the element codec returned no value at [" + index + "]");
            }
            result.add(value);
        }
        return List.copyOf(result);
    }

    /**
     * Encodes every element into one captured value and writes the resulting list.
     *
     * @param value ordered non-null element list
     * @param out destination writer
     * @throws NullPointerException if an argument or element is {@code null}
     * @throws IllegalArgumentException if an element codec writes keys or no value
     */
    @Override
    public void encode(@NotNull final List<T> value, @NotNull final XiniNodeWriter out) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(out, "out");
        final List<Object> encoded = new ArrayList<>(value.size());
        for (int index = 0; index < value.size(); index++) {
            final T elementValue = Objects.requireNonNull(value.get(index), "element " + index);
            final ValueCapture capture = new ValueCapture();
            this.element.encode(elementValue, capture);
            encoded.add(capture.result());
        }
        out.value(List.copyOf(encoded));
    }

    /**
     * Returns a nested factory-style description.
     *
     * @return codec description
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniCodecs.listOf(" + this.element + ')';
    }
}
