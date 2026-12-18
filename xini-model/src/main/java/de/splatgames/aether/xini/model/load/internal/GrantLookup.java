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
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Isolates resolver access used to turn a quoted override grant into a canonical resource identity.
 *
 * <p>The helper performs exactly one snapshot resolution and returns its answer unchanged. Its explicit blocking
 * boundary lets grant collection deduplicate normal forms before crossing into a host-selected resolver.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class GrantLookup {

    /**
     * Prevents construction of the static helper.
     */
    private GrantLookup() {
        throw new AssertionError("no instances");
    }

    /**
     * Resolves one checked request relative to the file that writes the grant.
     *
     * @param resources immutable resolver snapshot
     * @param request checked portable normal form
     * @param grantingResource canonical identity of the granting file
     * @return the snapshot's non-null lookup result
     * @throws NullPointerException if an argument or resolver answer is {@code null}
     */
    @NotNull
    @Blocking
    public static ResourceLookup resolve(@NotNull final ResourceSnapshot resources,
                                         @NotNull final String request,
                                         @NotNull final ResourceId grantingResource) {
        Objects.requireNonNull(resources, "resources");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(grantingResource, "grantingResource");
        return Objects.requireNonNull(resources.resolve(request, grantingResource), "resolver answer");
    }
}
