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

package de.splatgames.aether.xini.model.library;

import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The texts that declare everything XINI supplies itself: the prelude and the capability modules.
 *
 * <p>The texts serve tools, which show a declaration or open the place it stands at. The checker does not parse them.
 * They are loaded at the first use and then kept. Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LibraryDoc
 */
@ApiStatus.Internal
public final class LibraryTexts {

    /**
     * Every part in its documented order.
     */
    @NotNull
    private static final List<LibraryPart> PARTS = LibraryPartIndex.parts();

    /**
     * The same parts by identity. Only looked up, never iterated.
     */
    @NotNull
    private static final Map<ResourceId, LibraryPart> BY_RESOURCE = byResource(PARTS);

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private LibraryTexts() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns every part of every library module.
     *
     * <p>The modules are ordered by their id. Within a module, the part {@code module} comes first and the others
     * follow by their identity.
     *
     * @return the parts, never empty
     */
    @NotNull
    @Contract(pure = true)
    public static @Unmodifiable List<LibraryPart> parts() {
        return PARTS;
    }

    /**
     * Finds the part with an identity.
     *
     * @param resource identity to look up, such as {@code xini:prelude/collections/list}
     * @return the part, or {@code null} when no library text has this identity
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static LibraryPart find(@NotNull final ResourceId resource) {
        return BY_RESOURCE.get(Objects.requireNonNull(resource, "resource"));
    }

    /**
     * Indexes parts by identity.
     *
     * @param parts parts with distinct identities
     * @return the index
     */
    @NotNull
    private static @Unmodifiable Map<ResourceId, LibraryPart> byResource(@NotNull final List<LibraryPart> parts) {
        final Map<ResourceId, LibraryPart> result = HashMap.newHashMap(parts.size());
        for (final LibraryPart part : parts) {
            result.put(part.resource(), part);
        }
        return Map.copyOf(result);
    }
}
