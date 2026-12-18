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
package de.splatgames.aether.xini.isolation.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Answers the files a worker received, under the identities the host loaded them with.
 *
 * <p>A request resolves against the parent of its including resource first and then as a canonical identity; it is
 * found only when the result is one of the received files. Every other request is "not found", and every other read
 * is refused as {@link ResourceResolvers#denyAll()} refuses it, so a worker never reaches a file system, a class path
 * or the network through a load.
 *
 * <h2>Thread safety</h2>
 * Immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MemoryResolver implements ResourceResolver {

    /**
     * Received texts by host identity.
     */
    @NotNull
    private final Map<ResourceId, SourceText> texts;

    /**
     * Copies the received texts.
     *
     * @param texts received texts by host identity
     * @throws NullPointerException if the map, a key or a value is {@code null}
     */
    public MemoryResolver(@NotNull final Map<ResourceId, SourceText> texts) {
        this.texts = Map.copyOf(Objects.requireNonNull(texts, "texts"));
    }

    /**
     * Resolves a request to a received file.
     *
     * @param request include text or canonical identity
     * @param base including resource, or {@code null} for the root
     * @return the found identity, or "not found"
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @NotNull
    @Override
    public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
        Objects.requireNonNull(request, "request");
        if (base != null) {
            final ResourceId parent = base.parent();
            if (parent != null) {
                final ResourceId relative = relative(parent, request);
                if (relative != null && this.texts.containsKey(relative)) {
                    return new ResourceLookup.Found(relative);
                }
            }
        }
        try {
            final ResourceId direct = ResourceId.parse(request);
            if (this.texts.containsKey(direct)) {
                return new ResourceLookup.Found(direct);
            }
        } catch (final IllegalArgumentException ignored) {
            // Not a canonical identity: only the relative form above could name a received file.
        }
        return new ResourceLookup.NotFound(List.of());
    }

    /**
     * Reads a received file, or refuses the read.
     *
     * @param resource the identity to read
     * @param cancellation token checked before the read
     * @return the received text, or the deny-all refusal
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if the token is cancelled
     */
    @NotNull
    @Override
    public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final SourceText text = this.texts.get(resource);
        if (text == null) {
            return ResourceResolvers.denyAll().load(resource, cancellation);
        }
        return new LoadResult.Loaded(text, StandardCharsets.UTF_8, false);
    }

    /**
     * Resolves a request against a directory identity without throwing.
     *
     * @param parent directory identity
     * @param request the request
     * @return the resolved identity, or {@code null} when the request does not form one
     */
    @Nullable
    private static ResourceId relative(@NotNull final ResourceId parent, @NotNull final String request) {
        try {
            return parent.resolve(request);
        } catch (final IllegalArgumentException ignored) {
            return null;
        }
    }
}
