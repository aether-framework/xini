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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.load.MalformedInputPolicy;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.xini.model.source.FileRead;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.Charset;
import java.util.Objects;

/**
 * Converts one raw read into matching framework and XINI results.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class FileDecoder {

    /**
     * Prevents construction of the static converter.
     *
     * @throws AssertionError always
     */
    private FileDecoder() {
        throw new AssertionError("no instances");
    }

    /**
     * Decodes bytes exactly once on success and creates their image.
     *
     * <p>After malformed or unmappable input, one replacement decode discovers a charset selected by a mark without
     * changing the stored strict failure.
     *
     * @param resource the canonical identity
     * @param origin the answering member kind
     * @param decoder the configured decoder
     * @param raw the bytes or acquisition problem
     * @return paired load and file-read results
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static LoadedFile decode(@NotNull final ResourceId resource,
                                    @NotNull final OriginKind origin,
                                    @NotNull final SourceLoader decoder,
                                    @NotNull final RawRead raw) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(decoder, "decoder");
        Objects.requireNonNull(raw, "raw");
        final LoadProblem acquisitionProblem = raw.problem();
        if (acquisitionProblem != null) {
            final LoadResult result = new LoadResult.Failed(acquisitionProblem, null);
            return new LoadedFile(result, new FileRead.Failed(resource, acquisitionProblem, decoder.charset()));
        }
        final byte[] bytes = Objects.requireNonNull(raw.bytes(), "raw.bytes()");
        final LoadResult result = decoder.decode(raw.name(), bytes);
        return switch (result) {
            case final LoadResult.Loaded loaded -> new LoadedFile(result,
                    new FileRead.Loaded(XiniFileImage.ofBytes(resource, origin, bytes, loaded)));
            case final LoadResult.Failed failed -> new LoadedFile(result,
                    new FileRead.Failed(resource, failed.problem(), effectiveCharset(decoder, raw.name(), bytes,
                            failed.problem())));
        };
    }

    /**
     * Converts a host resolver result into a derived image or charset-less failure.
     *
     * @param resource the canonical identity
     * @param result the host result
     * @return paired load and file-read results
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static LoadedFile derived(@NotNull final ResourceId resource, @NotNull final LoadResult result) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(result, "result");
        final FileRead read = switch (result) {
            case final LoadResult.Loaded loaded -> new FileRead.Loaded(
                    XiniFileImage.ofText(resource, OriginKind.HOST, loaded));
            case final LoadResult.Failed failed -> new FileRead.Failed(resource, failed.problem(), null);
        };
        return new LoadedFile(result, read);
    }

    /**
     * Determines the effective charset for a failed decode.
     *
     * @param decoder the configured decoder
     * @param name the source display name
     * @param bytes the exact bytes
     * @param problem the strict decoding problem
     * @return the mark-selected charset when discoverable, otherwise the configured charset
     */
    @NotNull
    private static Charset effectiveCharset(@NotNull final SourceLoader decoder,
                                            @NotNull final String name,
                                            @NotNull final byte @NotNull [] bytes,
                                            @NotNull final LoadProblem problem) {
        if (problem.kind() != LoadProblem.Kind.MALFORMED_INPUT
                && problem.kind() != LoadProblem.Kind.UNMAPPABLE_CHARACTER) {
            return decoder.charset();
        }
        final LoadResult replacement = decoder.withMalformedInput(MalformedInputPolicy.REPLACE)
                .withReplacementOnFailure(false)
                .decode(name, bytes);
        return replacement instanceof final LoadResult.Loaded loaded ? loaded.charset() : decoder.charset();
    }
}
