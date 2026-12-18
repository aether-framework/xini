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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.resource.EnvironmentValue;
import de.splatgames.aether.nodes.source.resource.ListingResult;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Records resource identities resolved and loaded during one single-threaded conformance scenario.
 *
 * <p>An optional replacement lets a test change one resolution result after a trigger identity has been loaded. The
 * wrapper deliberately has no synchronization because every owning test constructs and uses it on one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RecordingResolver implements ResourceResolver {

    /**
     * Resolver providing all ordinary answers.
     */
    @NotNull
    private final ResourceResolver delegate;

    /**
     * Load counts in first-load order.
     */
    @NotNull
    private final Map<ResourceId, Integer> loads = new LinkedHashMap<>();

    /**
     * Found identities in resolution order, including duplicates.
     */
    @NotNull
    private final List<ResourceId> found = new ArrayList<>();

    /**
     * Every request with its base in call order, including duplicates and requests that found nothing.
     */
    @NotNull
    private final List<Request> requests = new ArrayList<>();

    /**
     * Trigger identity for the optional changed answer.
     */
    @Nullable
    private ResourceId replacementTrigger;

    /**
     * Exact request spelling whose answer may change.
     */
    @Nullable
    private String replacementRequest;

    /**
     * Replacement answer returned after the trigger's first load.
     */
    @Nullable
    private ResourceLookup replacement;

    /**
     * Creates a recording wrapper with no changed answer.
     *
     * @param delegate resolver to wrap
     * @throws NullPointerException if {@code delegate} is {@code null}
     */
    RecordingResolver(@NotNull final ResourceResolver delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    /**
     * Configures one resolution answer to change after a trigger's first load.
     *
     * @param trigger identity whose first load activates the replacement
     * @param request exact later request spelling
     * @param answer answer to return after activation
     * @throws NullPointerException if an argument is {@code null}
     */
    void replaceAfterLoad(@NotNull final ResourceId trigger,
                          @NotNull final String request,
                          @NotNull final ResourceLookup answer) {
        this.replacementTrigger = Objects.requireNonNull(trigger, "trigger");
        this.replacementRequest = Objects.requireNonNull(request, "request");
        this.replacement = Objects.requireNonNull(answer, "answer");
    }

    /**
     * Resolves through the delegate unless the configured changed answer is active.
     *
     * @param request request spelling
     * @param base containing resource, or {@code null}
     * @return selected lookup answer
     */
    @NotNull
    @Override
    public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
        Objects.requireNonNull(request, "request");
        this.requests.add(new Request(request, base));
        final ResourceLookup answer;
        if (request.equals(this.replacementRequest) && this.replacementTrigger != null
                && this.loads.getOrDefault(this.replacementTrigger, 0) > 0) {
            answer = Objects.requireNonNull(this.replacement, "replacement");
        } else {
            answer = this.delegate.resolve(request, base);
        }
        if (answer instanceof ResourceLookup.Found foundAnswer) {
            this.found.add(foundAnswer.resource());
        }
        return answer;
    }

    /**
     * Records and delegates one load.
     *
     * @param resource canonical resource identity
     * @param cancellation cooperative cancellation token
     * @return delegate load result
     */
    @NotNull
    @Override
    public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(cancellation, "cancellation");
        this.loads.merge(resource, 1, Integer::sum);
        return this.delegate.load(resource, cancellation);
    }

    /**
     * Delegates directory listing unchanged.
     *
     * @param directory canonical directory identity
     * @param cancellation cooperative cancellation token
     * @return delegate listing result
     */
    @NotNull
    @Override
    public ListingResult list(@NotNull final ResourceId directory, @NotNull final Cancellation cancellation) {
        return this.delegate.list(directory, cancellation);
    }

    /**
     * Delegates environment access unchanged.
     *
     * @param name exact environment variable name
     * @return delegate environment result
     */
    @NotNull
    @Override
    public EnvironmentValue environment(@NotNull final String name) {
        return this.delegate.environment(name);
    }

    /**
     * Returns how often one canonical identity was loaded.
     *
     * @param resource identity to inspect
     * @return non-negative load count
     */
    int loadCount(@NotNull final ResourceId resource) {
        return this.loads.getOrDefault(Objects.requireNonNull(resource, "resource"), 0);
    }

    /**
     * Returns identities that were loaded at least once in first-load order.
     *
     * @return immutable copy of loaded identities
     */
    @NotNull
    @Unmodifiable
    List<ResourceId> loaded() {
        return List.copyOf(this.loads.keySet());
    }

    /**
     * Returns all found identities in resolution order, including duplicate resolutions.
     *
     * @return immutable copy of found identities
     */
    @NotNull
    @Unmodifiable
    List<ResourceId> found() {
        return List.copyOf(this.found);
    }

    /**
     * Returns every request in call order with the base it was resolved against, whatever its answer.
     *
     * @return immutable copy of the requests
     */
    @NotNull
    @Unmodifiable
    List<Request> requests() {
        return List.copyOf(this.requests);
    }

    /**
     * One call of {@link #resolve(String, ResourceId)}: the spelling asked for and the resource it was relative to.
     *
     * @param request exact request spelling
     * @param base requesting resource, or {@code null} for a root request
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Request(@NotNull String request, @Nullable ResourceId base) {

        /**
         * Validates the request spelling.
         *
         * @throws NullPointerException if {@code request} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Request {
            Objects.requireNonNull(request, "request");
        }
    }
}
