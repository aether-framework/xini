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
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Decodes a configuration node and encodes the corresponding application value.
 *
 * <p>A codec is the explicit zero-reflection binding path. Decoding rejects data by throwing
 * {@link XiniDecodeException}; an enclosing binding turns the rejection into {@code XINI5055}. Encoding writes either
 * one value or child keys to the supplied writer. A user codec determines its own thread safety. Codecs returned by
 * {@link XiniCodecs} are immutable and thread-safe.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=bindCodec :
 * final XiniCodec<PortRange> rangeCodec = XiniCodec.of(
 *         section -> new PortRange(section.getInt("first"), section.getInt("last")),
 *         (range, out) -> out.set("first", range.first()).set("last", range.last()));
 * final BindOptions options = BindOptions.defaults().withCodec(PortRange.class, rangeCodec);
 * final XiniConfig config = Xini.parse("#xini 1\n[server.range]\nfirst = 9000\nlast = 9002\n");
 * final RangeServer server = config.section("server").bind(RangeServer.class, options);
 * return server.range();
 * }
 * <!-- @formatter:on -->
 *
 * @param <T> application value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCodecs
 */
public interface XiniCodec<T> {

    /**
     * Decodes one configuration node.
     *
     * @param node node supplied by binding
     * @return non-null decoded value
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws XiniDecodeException if the node cannot be decoded
     * @throws de.splatgames.aether.xini.exception.XiniBindException if a built-in record codec cannot bind the node
     * section
     */
    @NotNull
    T decode(@NotNull final XiniNode node);

    /**
     * Encodes one application value.
     *
     * @param value non-null value to encode
     * @param out writer for the encoded node
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the value cannot be represented
     * @throws UnsupportedOperationException if the codec is decode-only
     */
    void encode(@NotNull final T value, @NotNull final XiniNodeWriter out);

    /**
     * Creates a section-mapper codec with an explicit writer.
     *
     * @param <T> application value type
     * @param reader section mapper used for decoding
     * @param writer encoder receiving the value and node writer
     * @return a new codec
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static <T> XiniCodec<T> of(@NotNull final XiniMapper<T> reader,
                               @NotNull final BiConsumer<? super T, ? super XiniNodeWriter> writer) {
        Objects.requireNonNull(reader, "reader");
        Objects.requireNonNull(writer, "writer");
        return new MapperCodec<>(reader, writer);
    }

    /**
     * Creates a section-mapper codec that rejects encoding.
     *
     * @param <T> application value type
     * @param reader section mapper used for decoding
     * @return a new decode-only codec
     * @throws NullPointerException if {@code reader} is {@code null}
     */
    @NotNull
    static <T> XiniCodec<T> readOnly(@NotNull final XiniMapper<T> reader) {
        return new MapperCodec<>(Objects.requireNonNull(reader, "reader"), null);
    }

    /**
     * Maps the application side of the codec in both directions.
     *
     * @param <R> mapped value type
     * @param to conversion from the decoded value
     * @param from conversion to the encoded value
     * @return a new mapped codec
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    default <R> XiniCodec<R> map(@NotNull final Function<? super T, ? extends R> to,
                                 @NotNull final Function<? super R, ? extends T> from) {
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(from, "from");
        return new MappedCodec<>(this, to, from);
    }
}
