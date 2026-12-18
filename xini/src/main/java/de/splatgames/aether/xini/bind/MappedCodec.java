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
import java.util.function.Function;

/**
 * Applies bidirectional application conversions around another codec.
 *
 * @param <T> underlying value type
 * @param <R> mapped value type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MappedCodec<T, R> implements XiniCodec<R> {

    /**
     * Underlying codec.
     */
    @NotNull
    private final XiniCodec<T> source;

    /**
     * Decode-side conversion.
     */
    @NotNull
    private final Function<? super T, ? extends R> to;

    /**
     * Encode-side conversion.
     */
    @NotNull
    private final Function<? super R, ? extends T> from;

    /**
     * Creates one mapped codec.
     *
     * @param source underlying codec
     * @param to decode conversion
     * @param from encode conversion
     */
    MappedCodec(@NotNull final XiniCodec<T> source, @NotNull final Function<? super T, ? extends R> to,
                @NotNull final Function<? super R, ? extends T> from) {
        this.source = source;
        this.to = to;
        this.from = from;
    }

    /**
     * Decodes then applies the outward conversion.
     *
     * @param node source node
     * @return converted result
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws XiniDecodeException if decoding fails or conversion returns {@code null}
     */
    @NotNull
    @Override
    public R decode(@NotNull final XiniNode node) {
        Objects.requireNonNull(node, "node");
        final R value = this.to.apply(this.source.decode(node));
        if (value == null) {
            throw new XiniDecodeException("the conversion returned no value");
        }
        return value;
    }

    /**
     * Applies the inward conversion then delegates encoding.
     *
     * @param value mapped value
     * @param out destination writer
     * @throws NullPointerException if an argument or the conversion result is {@code null}
     */
    @Override
    public void encode(@NotNull final R value, @NotNull final XiniNodeWriter out) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(out, "out");
        final T converted = this.from.apply(value);
        this.source.encode(Objects.requireNonNull(converted, "the conversion returned no value"), out);
    }

    /**
     * Returns a value-free composition summary.
     *
     * @return mapped codec description
     */
    @NotNull
    @Override
    public String toString() {
        return this.source + ".map";
    }
}
