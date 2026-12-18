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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Adapts one byte-level XINI source to the framework resolver interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SourceResolver implements ResourceResolver, ImageLoader {

    /**
     * Byte-level source behind the adapter.
     */
    @NotNull
    private final RawSource source;

    /**
     * Creates an adapter for one source.
     *
     * @param source the byte-level source
     * @throws NullPointerException if {@code source} is {@code null}
     */
    public SourceResolver(@NotNull final RawSource source) {
        this.source = Objects.requireNonNull(source, "source");
    }

    /**
     * Returns the byte-level source for chain ownership checks.
     *
     * @return the adapted source
     */
    @NotNull
    public RawSource source() {
        return this.source;
    }

    /**
     * Resolves with the base only when this member owns it.
     *
     * @param request the request spelling
     * @param base the containing identity, or {@code null}
     * @return the member's result
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @NotNull
    @Override
    public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
        Objects.requireNonNull(request, "request");
        return this.source.resolve(request, base != null && this.source.owns(base) ? base : null);
    }

    /**
     * Loads decoded text through the same path used for image creation.
     *
     * @param resource the canonical identity
     * @param cancellation the cooperative token
     * @return decoded text or a problem
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
        return this.loadFile(resource, cancellation).result();
    }

    /**
     * Reads bytes and creates matching decoded and image results.
     *
     * @param resource the canonical identity
     * @param cancellation the cooperative token
     * @return the paired result
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public LoadedFile loadFile(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final RawRead raw = this.source.read(resource, cancellation);
        cancellation.checkCancelled();
        return FileDecoder.decode(resource, this.source.origin(), this.source.decoder(), raw);
    }

    /**
     * Returns a bounded origin summary.
     *
     * @return the adapter summary
     */
    @NotNull
    @Override
    public String toString() {
        return "SourceResolver[" + this.source.origin() + "]";
    }
}
