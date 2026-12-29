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
import de.splatgames.aether.xini.model.source.FileRead;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.FileSystems;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Keeps the first paired image and text result for every identity in one load.
 *
 * <p>Physical reads occur outside locks. Concurrent duplicate reads race at one atomic insertion; every caller receives
 * the winning result instance. Cancellation leaves the map untouched. The load graph's finite file budget bounds the
 * number of entries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class LoadSession implements ResourceResolver {

    /**
     * Resolver wrapped by this load session.
     */
    @NotNull
    private final ResourceResolver wrapped;

    /**
     * Whether the host default file system uses drive letters.
     */
    private final boolean drives;

    /**
     * First paired result per canonical identity.
     */
    @NotNull
    private final ConcurrentMap<ResourceId, LoadedFile> files = new ConcurrentHashMap<>();

    /**
     * Creates an empty session over one resolver.
     *
     * @param wrapped the resolver used for uncached work
     * @throws NullPointerException if {@code wrapped} is {@code null}
     */
    public LoadSession(@NotNull final ResourceResolver wrapped) {
        this(wrapped, "\\".equals(FileSystems.getDefault().getSeparator()));
    }

    /**
     * Creates an empty session with an explicit drive model for deterministic routing tests.
     *
     * @param wrapped the resolver used for uncached work
     * @param drives whether the host file system has drive letters
     * @throws NullPointerException if {@code wrapped} is {@code null}
     */
    public LoadSession(@NotNull final ResourceResolver wrapped, final boolean drives) {
        Objects.requireNonNull(wrapped, "wrapped");
        // every load remembers on its own which member each file came from
        this.wrapped = wrapped instanceof final ChainResolver chain ? new ChainResolver(chain.members()) : wrapped;
        this.drives = drives;
    }

    /**
     * Resolves a root request unchanged or gates an include request without adding a second cache.
     *
     * <p>A {@code null} base identifies a root file whose spelling belongs to the host platform and is delegated
     * unchanged. A non-null base identifies an include; its request must be a validated normal form and absolute forms
     * are routed only to members that can name file-system locations.
     *
     * @param request the request spelling
     * @param base the containing identity, or {@code null} for a root request
     * @return the delegate's non-null result or a routing refusal
     * @throws NullPointerException if {@code request} is null or the delegate returns null
     */
    @NotNull
    @Override
    public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
        Objects.requireNonNull(request, "request");
        if (base == null) {
            return Objects.requireNonNull(this.wrapped.resolve(request, null),
                    "resolver returned null from resolve(...)");
        }
        return IncludeRouting.resolve(this.wrapped, request, base, this.drives);
    }

    /**
     * Returns the first result stored for an identity.
     *
     * @param resource the canonical identity
     * @param cancellation the cooperative token
     * @return the winning framework result instance
     * @throws NullPointerException if an argument or delegate result is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(cancellation, "cancellation");
        final LoadedFile known = this.files.get(resource);
        if (known != null) {
            return known.result();
        }
        final LoadedFile fresh;
        if (this.wrapped instanceof final ImageLoader imageLoader) {
            fresh = imageLoader.loadFile(resource, cancellation);
        } else {
            final LoadResult result = Objects.requireNonNull(this.wrapped.load(resource, cancellation),
                    "resolver returned null from load(...)");
            fresh = FileDecoder.derived(resource, result);
        }
        final LoadedFile previous = this.files.putIfAbsent(resource, fresh);
        return (previous == null ? fresh : previous).result();
    }

    /**
     * Returns the image result paired with an exact framework result instance.
     *
     * <p>Identity comparison is intentional: it proves that the snapshot memo and this session selected the same
     * physical read rather than merely equal text.
     *
     * @param resource the canonical identity
     * @param result the framework result returned by the snapshot
     * @return the paired read, or {@code null} when the result does not belong to the stored entry
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    @SuppressWarnings("ReferenceEquality")
    public FileRead readOf(@NotNull final ResourceId resource, @NotNull final LoadResult result) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(result, "result");
        final LoadedFile stored = this.files.get(resource);
        return stored != null && stored.result() == result ? stored.read() : null;
    }
}
