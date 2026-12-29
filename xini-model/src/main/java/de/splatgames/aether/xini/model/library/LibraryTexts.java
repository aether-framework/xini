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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The texts that declare everything XINI supplies itself: the prelude and the capability modules.
 *
 * <p>The texts serve tools, which show a declaration or open the place it stands at. The checker does not parse them.
 * They are loaded at the first use and then kept. Thread-safe.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LibraryDoc
 */
@ApiStatus.Experimental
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
     * How many numbers each major version of the language takes in the number that orders versions, which is
     * {@code (major - 1) * MINORS_PER_MAJOR + minor}. The same form is read by the language server
     * ({@code de.splatgames.aether.xini.lsp.internal.LibraryVersion}) and by the check of the library in the
     * architecture tests.
     */
    public static final int MINORS_PER_MAJOR = 10_000;

    /**
     * Stage mark of a whole module, on a line of its own.
     */
    @NotNull
    private static final Pattern MODULE_STABLE =
            Pattern.compile("(?m)^#!\\[stable\\(version = \"([1-9][0-9]{0,3})\\.(0|[1-9][0-9]{0,3})\"\\)]$");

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
     * Returns the language version that introduced the module of a part.
     *
     * <p>The stage mark {@code #![stable(version = "major.minor")]} states it once, in the first part of the module.
     * The result orders all versions: it is the minor number for a version of XINI 1, and every version of a later
     * major ranks above all of them.
     *
     * @param part part of a library module
     * @return a number that orders the versions, {@code 0} when the module has no part here or no stage mark
     * @throws NullPointerException if {@code part} is {@code null}
     */
    @Contract(pure = true)
    public static int moduleMinor(@NotNull final LibraryPart part) {
        return moduleMinor(PARTS, Objects.requireNonNull(part, "part"));
    }

    /**
     * Returns the language version that introduced the module of a part, for a given list of parts.
     *
     * @param parts parts to search, the first part of each module before its others
     * @param part part of a module
     * @return a number that orders the versions, {@code 0} when the module has no part here or no stage mark
     */
    static int moduleMinor(@NotNull final List<LibraryPart> parts, @NotNull final LibraryPart part) {
        for (final LibraryPart each : parts) {
            if (each.module().equals(part.module())) {
                final Matcher mark = MODULE_STABLE.matcher(each.text());
                return mark.find()
                        ? (Integer.parseInt(mark.group(1)) - 1) * MINORS_PER_MAJOR + Integer.parseInt(mark.group(2))
                        : 0;
            }
        }
        return 0;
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
