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

package de.splatgames.aether.xini.model.load.internal;

import de.splatgames.aether.nodes.source.load.BomPolicy;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.load.MalformedInputPolicy;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Transports every byte value through the framework loader by using ISO-8859-1 text.
 *
 * <p>The transport preserves the decoder's finite byte limit while keeping a byte-order mark as ordinary bytes. It is
 * the only resolver component that converts framework source text back to raw bytes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ByteTransport {

    /**
     * Prevents construction of the static adapter.
     *
     * @throws AssertionError always
     */
    private ByteTransport() {
        throw new AssertionError("no instances");
    }

    /**
     * Creates a byte-preserving loader with the decoder's byte limit.
     *
     * @param decoder the eventual file decoder
     * @return a strict ISO-8859-1 transport loader
     * @throws NullPointerException if {@code decoder} is {@code null}
     */
    @NotNull
    public static SourceLoader loaderFor(@NotNull final SourceLoader decoder) {
        Objects.requireNonNull(decoder, "decoder");
        return SourceLoader.strict()
                .withCharset(StandardCharsets.ISO_8859_1)
                .withBomPolicy(BomPolicy.KEEP)
                .withMalformedInput(MalformedInputPolicy.REPORT)
                .withMaxBytes(decoder.maxBytes());
    }

    /**
     * Converts a transported result into bytes or preserves its problem.
     *
     * @param transported the ISO-8859-1 transport result
     * @return the corresponding raw read
     * @throws NullPointerException if {@code transported} is {@code null}
     */
    @NotNull
    public static RawRead of(@NotNull final LoadResult transported) {
        Objects.requireNonNull(transported, "transported");
        return switch (transported) {
            case final LoadResult.Loaded loaded -> RawRead.bytes(loaded.text().name(),
                    loaded.text().asString().getBytes(StandardCharsets.ISO_8859_1));
            case final LoadResult.Failed failed -> RawRead.failed(failed.problem());
        };
    }

    /**
     * Reads a caller-owned stream through the byte-preserving loader without closing it.
     *
     * @param transport the byte-preserving loader
     * @param name the display name
     * @param in the caller-owned stream
     * @return the bytes or loading problem
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static RawRead read(@NotNull final SourceLoader transport,
                               @NotNull final String name,
                               @NotNull final InputStream in) {
        Objects.requireNonNull(transport, "transport");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(in, "in");
        return of(transport.read(name, in));
    }
}
