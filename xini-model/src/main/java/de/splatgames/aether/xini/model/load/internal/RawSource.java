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
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.xini.model.source.OriginKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Defines byte-level resolution and reading for one XINI-owned resolver member.
 *
 * <p>Ownership is pure. Resolution receives either no base or one owned by the member. Reading reports file conditions
 * as values and propagates only cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public interface RawSource {

    /**
     * Returns the origin kind assigned to successful images.
     *
     * @return the member's origin
     */
    @NotNull
    OriginKind origin();

    /**
     * Returns the decoder applied after raw-byte acquisition.
     *
     * @return the immutable decoder
     */
    @NotNull
    SourceLoader decoder();

    /**
     * Reports whether this source can answer absolute file-system requests.
     *
     * @return {@code true} only for a file-system source with at least one granted root
     */
    boolean answersAbsolute();

    /**
     * Reports whether the resource identity belongs to this member.
     *
     * @param resource the identity to classify
     * @return {@code true} when this source can read the identity
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    boolean owns(@NotNull final ResourceId resource);

    /**
     * Reports whether this member holds the file behind an identity and therefore answers its relative includes.
     *
     * <p>A chain resolves a relative include only in the member that holds the including file. Ownership of a scheme
     * is not enough where several members share one: two memory members both own every {@code mem:/} identity, but
     * only the one that has the file holds it.
     *
     * @param resource the including identity
     * @return {@code true} when this member holds the file; by default the same as {@link #owns(ResourceId)}
     * @throws NullPointerException if {@code resource} is {@code null}
     * @since 0.2.0
     */
    default boolean holds(@NotNull final ResourceId resource) {
        return this.owns(resource);
    }

    /**
     * Reports whether this member holds one file that has no place of its own, such as text held by a host.
     *
     * <p>Such a member never answers an include. The relative includes of its file are resolved by the other members
     * of a chain in configured order, because the host chose those members as the places for it.
     *
     * @return {@code true} for a standalone member; {@code false} by default
     * @since 0.2.0
     */
    default boolean isStandalone() {
        return false;
    }

    /**
     * Resolves a request from an optional owned base.
     *
     * @param request the request spelling
     * @param base the owned containing resource, or {@code null}
     * @return the resolution outcome
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @NotNull
    @Blocking
    ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base);

    /**
     * Reads exact bytes or returns a loading problem.
     *
     * @param resource the canonical identity
     * @param cancellation the cooperative token
     * @return bytes or a loading problem
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Blocking
    RawRead read(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation);
}
