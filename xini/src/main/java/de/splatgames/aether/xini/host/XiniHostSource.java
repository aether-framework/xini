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

package de.splatgames.aether.xini.host;

import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.internal.failure.Bounded;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Describes a root file that a framework resolver of the host answers.
 *
 * <p>The loader asks the resolver to resolve the request without a base; the resource it answers is the identity of
 * the root, whatever its scheme. A process that rebuilds a load it received from elsewhere names the root exactly as
 * the original load did, so file identities - and the quantity types and diagnostics tied to them - stay equal. The
 * resolver also stands first in the include chain, ahead of the resolvers of the loader and of
 * {@link XiniHostOptions}.
 *
 * <p>The loader saves no file of such a root: like a class-path resource, its content belongs to the host.
 *
 * <h2>Contract</h2>
 * Instances are immutable. Equality is identity, because resolvers have no value equality. {@link #toString()} shows
 * the request, shortened to one line, never content.
 *
 * <h2>Thread safety</h2>
 * Immutable and thread-safe. The resolver is called on the loading thread and has to be thread-safe when the loader
 * is shared.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniHostOptions
 */
@ApiStatus.Experimental
public final class XiniHostSource implements XiniSource {

    /**
     * Resolver that answers the root and stands first in the include chain.
     */
    @NotNull
    private final ResourceResolver resolver;

    /**
     * Root request, used verbatim.
     */
    @NotNull
    private final String request;

    /**
     * Stores a validated source.
     *
     * @param resolver the resolver of the root
     * @param request the root request
     */
    private XiniHostSource(@NotNull final ResourceResolver resolver, @NotNull final String request) {
        this.resolver = resolver;
        this.request = request;
    }

    /**
     * Describes the root that a resolver answers for a request.
     *
     * @param resolver the resolver that resolves the request and every include before the loader's own resolvers
     * @param request the root request, for example the canonical form of a resource identity
     * @return a new source
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the request is empty
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static XiniHostSource of(@NotNull final ResourceResolver resolver, @NotNull final String request) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(request, "request");
        if (request.isEmpty()) {
            throw new IllegalArgumentException("the request is empty");
        }
        return new XiniHostSource(resolver, request);
    }

    /**
     * Returns the resolver of the root.
     *
     * @return the resolver
     */
    @NotNull
    @Contract(pure = true)
    public ResourceResolver resolver() {
        return this.resolver;
    }

    /**
     * Returns the root request.
     *
     * @return the request
     */
    @NotNull
    @Contract(pure = true)
    public String request() {
        return this.request;
    }

    /**
     * Returns the root request as the source name.
     *
     * @return the request
     */
    @NotNull
    @Override
    public String name() {
        return this.request;
    }

    /**
     * Returns a summary with the request and no content.
     *
     * @return a summary
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniSource[host " + Bounded.tail(Bounded.oneLine(this.request)) + ']';
    }
}
