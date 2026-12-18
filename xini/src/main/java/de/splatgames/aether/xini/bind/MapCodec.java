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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Applies one codec to ordered map entries or a section's direct keys.
 *
 * @param <T> map value type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MapCodec<T> implements XiniCodec<Map<String, T>> {

    /**
     * Entry-value codec.
     */
    @NotNull
    private final XiniCodec<T> value;

    /**
     * Creates one map codec.
     *
     * @param value entry-value codec
     */
    MapCodec(@NotNull final XiniCodec<T> value) {
        this.value = value;
    }

    /**
     * Decodes insertion-ordered entry nodes.
     *
     * @param node map or section node
     * @return unmodifiable insertion-ordered map
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws XiniDecodeException if the node is foreign, has neither supported shape, or a codec returns {@code null}
     */
    @NotNull
    @Override
    public Map<String, T> decode(@NotNull final XiniNode node) {
        Objects.requireNonNull(node, "node");
        final Map<String, ?> nodes = this.value instanceof RecordCodec<?>
                ? XiniCodecs.access(node).recordEntries() : XiniCodecs.access(node).entries();
        final LinkedHashMap<String, T> result = new LinkedHashMap<>();
        for (final Map.Entry<String, ?> entry : nodes.entrySet()) {
            if (!(entry.getValue() instanceof final XiniNode valueNode)) {
                throw new XiniDecodeException("built-in codecs decode only nodes created by XINI");
            }
            final T decoded = this.value.decode(valueNode);
            if (decoded == null) {
                throw new XiniDecodeException("the value codec returned no value at [\"" + entry.getKey() + "\"]");
            }
            result.put(entry.getKey(), decoded);
        }
        return Collections.unmodifiableMap(result);
    }

    /**
     * Encodes map entries as child keys in caller iteration order.
     *
     * @param value string-keyed map
     * @param out destination writer
     * @throws NullPointerException if an argument, key, or value is {@code null}
     * @throws IllegalArgumentException if a key is not one path segment
     */
    @Override
    public void encode(@NotNull final Map<String, T> value, @NotNull final XiniNodeWriter out) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(out, "out");
        for (final Map.Entry<String, T> entry : value.entrySet()) {
            out.set(Objects.requireNonNull(entry.getKey(), "map key"),
                    Objects.requireNonNull(entry.getValue(), "map value"), this.value);
        }
    }

    /**
     * Returns a nested factory-style description.
     *
     * @return codec description
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniCodecs.mapOf(" + this.value + ')';
    }
}
