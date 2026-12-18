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
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.BiConsumer;

/**
 * Implements mapper-backed codecs without reflective access.
 *
 * @param <T> application value type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MapperCodec<T> implements XiniCodec<T> {

    /**
     * Section mapper used while decoding.
     */
    @NotNull
    private final XiniMapper<T> reader;

    /**
     * Application writer, or {@code null} for a read-only codec.
     */
    @Nullable
    private final BiConsumer<? super T, ? super XiniNodeWriter> writer;

    /**
     * Creates a mapper codec.
     *
     * @param reader section mapper
     * @param writer application writer, or {@code null}
     */
    MapperCodec(@NotNull final XiniMapper<T> reader,
                @Nullable final BiConsumer<? super T, ? super XiniNodeWriter> writer) {
        this.reader = reader;
        this.writer = writer;
    }

    /**
     * Maps the node's section and normalizes a null mapper result.
     *
     * @param node supplied node
     * @return mapped value
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws XiniDecodeException if the node is not a section or the mapper returns {@code null}
     */
    @NotNull
    @Override
    public T decode(@NotNull final XiniNode node) {
        Objects.requireNonNull(node, "node");
        final T value = this.reader.map(node.section());
        if (value == null) {
            throw new XiniDecodeException("the mapper returned no value");
        }
        return value;
    }

    /**
     * Invokes the application writer or rejects a read-only codec.
     *
     * @param value application value
     * @param out destination writer
     * @throws NullPointerException if an argument is {@code null}
     * @throws UnsupportedOperationException if no writer was supplied
     */
    @Override
    public void encode(@NotNull final T value, @NotNull final XiniNodeWriter out) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(out, "out");
        if (this.writer == null) {
            throw new UnsupportedOperationException("this codec only decodes");
        }
        this.writer.accept(value, out);
    }

    /**
     * Returns a value-free implementation summary.
     *
     * @return codec kind
     */
    @NotNull
    @Override
    public String toString() {
        return this.writer == null ? "XiniCodec.readOnly" : "XiniCodec.of";
    }
}
