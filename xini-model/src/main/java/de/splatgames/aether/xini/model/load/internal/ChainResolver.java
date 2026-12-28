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
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.xini.model.load.IncludePathCheck;
import de.splatgames.aether.xini.model.source.FileRead;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Combines resolver members while preserving owner-first relative resolution and configured precedence.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ChainResolver implements ResourceResolver, ImageLoader {

    /**
     * Flat immutable resolver members in precedence order.
     */
    @NotNull
    private final List<ResourceResolver> members;

    /**
     * Creates a flat chain with at least two members.
     *
     * @param members the validated members
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException if fewer than two members are supplied
     */
    public ChainResolver(@NotNull final List<? extends ResourceResolver> members) {
        Objects.requireNonNull(members, "members");
        this.members = List.copyOf(members);
        if (this.members.size() < 2) {
            throw new IllegalArgumentException("a resolver chain has at least two members");
        }
    }

    /**
     * Returns flat members for construction-time chain flattening.
     *
     * @return the unmodifiable member list
     */
    @NotNull
    public @Unmodifiable List<ResourceResolver> members() {
        return this.members;
    }

    /**
     * Resolves a request in the member that holds the including file.
     *
     * <p>A request without a base, the root of a load, is asked of every member in configured order. A relative
     * include is resolved only by the first XINI member that holds the including file; a missing file there is absent
     * and no later member is asked, so a deleted local file is never replaced by a packaged one of the same name. A
     * base that a standalone member holds, a file without a place of its own, is asked of the other members in
     * configured order. A base that no XINI member holds belongs to a host resolver; it is asked of the host members
     * in configured order, because only the host knows which of them it came from. An absolute request with a base
     * is resolved as {@link #resolveAbsolute(String, ResourceId)} resolves it.
     *
     * @param request the request spelling
     * @param base the containing identity, or {@code null}
     * @return the first found or denied result, aggregate absence, or first invalid result
     * @throws NullPointerException if {@code request} is null or a member returns null
     */
    @NotNull
    @Override
    public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
        Objects.requireNonNull(request, "request");
        if (base == null) {
            return resolveMembers(request, null, this.members);
        }
        if (IncludePathScanner.scan(request) instanceof final IncludePathCheck.Accepted accepted
                && accepted.form() != IncludePathCheck.Form.RELATIVE) {
            return this.resolveAbsolute(request, base);
        }
        ResourceResolver standalone = null;
        ResourceResolver owner = null;
        for (final ResourceResolver member : this.members) {
            if (member instanceof final SourceResolver source && source.source().holds(base)) {
                if (source.source().isStandalone()) {
                    standalone = member;
                } else {
                    owner = member;
                }
                break;
            }
        }
        if (owner != null) {
            return resolveMembers(request, base, List.of(owner));
        }
        final List<ResourceResolver> visiting = new ArrayList<>(this.members.size());
        for (final ResourceResolver member : this.members) {
            if (standalone != null ? member != standalone : !(member instanceof SourceResolver)) {
                visiting.add(member);
            }
        }
        return visiting.isEmpty() ? new ResourceLookup.NotFound(List.of()) : resolveMembers(request, base, visiting);
    }

    /**
     * Resolves an absolute file-system request without consulting class-path or in-memory members.
     *
     * <p>Host resolvers remain eligible because only the host knows what locations they represent. XINI-owned members
     * are eligible only when their source reports a granted file-system root. Configured order is retained.
     *
     * @param request the validated absolute request
     * @param base the including identity, or {@code null}
     * @return the aggregated lookup or a denial when no member can name a file-system location
     * @throws NullPointerException if {@code request} is {@code null} or a member returns {@code null}
     */
    @NotNull
    public ResourceLookup resolveAbsolute(@NotNull final String request, @Nullable final ResourceId base) {
        Objects.requireNonNull(request, "request");
        final List<ResourceResolver> visiting = new ArrayList<>(this.members.size());
        for (final ResourceResolver member : this.members) {
            if (!(member instanceof final SourceResolver source) || source.source().answersAbsolute()) {
                visiting.add(member);
            }
        }
        return visiting.isEmpty()
                ? new ResourceLookup.Denied(IncludeRouting.NO_ROOT)
                : resolveMembers(request, base, visiting);
    }

    /**
     * Aggregates one already ordered resolver visit without duplicating precedence logic.
     *
     * @param request the request spelling
     * @param base the containing identity, or {@code null}
     * @param visiting eligible members in exact visit order
     * @return the first found or denied result, aggregate absence, or first invalid result
     * @throws NullPointerException if a member returns {@code null}
     */
    @NotNull
    private static ResourceLookup resolveMembers(@NotNull final String request, @Nullable final ResourceId base,
                                                  @NotNull final List<ResourceResolver> visiting) {
        final List<String> candidates = new ArrayList<>();
        ResourceLookup.Invalid firstInvalid = null;
        boolean sawNotFound = false;
        for (final ResourceResolver member : visiting) {
            final ResourceLookup lookup = Objects.requireNonNull(member.resolve(request, base),
                    "resolver returned null from resolve(...)");
            switch (lookup) {
                case final ResourceLookup.Found found -> {
                    return found;
                }
                case final ResourceLookup.Denied denied -> {
                    return denied;
                }
                case final ResourceLookup.NotFound notFound -> {
                    sawNotFound = true;
                    candidates.addAll(notFound.tried());
                }
                case final ResourceLookup.Invalid invalid -> {
                    if (firstInvalid == null) {
                        firstInvalid = invalid;
                    }
                }
            }
        }
        return sawNotFound ? new ResourceLookup.NotFound(candidates) : Objects.requireNonNull(firstInvalid);
    }

    /**
     * Loads decoded text through the same selection used for image creation.
     *
     * @param resource the canonical identity
     * @param cancellation the cooperative token
     * @return decoded text or a loading problem
     * @throws NullPointerException if an argument or member result is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
        return this.loadFile(resource, cancellation).result();
    }

    /**
     * Loads from owning XINI members before host members.
     *
     * <p>A XINI member is eligible only for an identity it owns; every eligible XINI member is asked in
     * configured order
     * before any host member. Host members are then asked in configured order. An I/O-category failure falls through
     * because it can mean that a member does not own the concrete resource. Every content or limit failure is final. If
     * all asked members fail, the first failure is retained.
     *
     * @param resource the canonical identity
     * @param cancellation the cooperative token
     * @return the selected paired result
     * @throws NullPointerException if an argument or member result is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public LoadedFile loadFile(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(cancellation, "cancellation");
        LoadedFile firstFailure = null;
        for (final ResourceResolver member : this.members) {
            if (!(member instanceof final SourceResolver source) || !source.source().owns(resource)) {
                continue;
            }
            final LoadedFile file = source.loadFile(resource, cancellation);
            if (file.result() instanceof LoadResult.Loaded) {
                return file;
            }
            final LoadResult.Failed failed = (LoadResult.Failed) file.result();
            if (failed.problem().kind() != LoadProblem.Kind.IO) {
                return file;
            }
            if (firstFailure == null) {
                firstFailure = file;
            }
        }
        for (final ResourceResolver member : this.members) {
            if (member instanceof SourceResolver) {
                continue;
            }
            final LoadResult result = Objects.requireNonNull(member.load(resource, cancellation),
                    "resolver returned null from load(...)");
            final LoadedFile file = FileDecoder.derived(resource, result);
            if (file.result() instanceof LoadResult.Loaded) {
                return file;
            }
            if (firstFailure == null) {
                firstFailure = file;
            }
        }
        if (firstFailure != null) {
            return firstFailure;
        }
        final LoadProblem problem = new LoadProblem(resource.canonical(), LoadProblem.Kind.IO, -1,
                "no resolver of the chain owns this resource");
        return new LoadedFile(new LoadResult.Failed(problem, null), new FileRead.Failed(resource, problem, null));
    }

    /**
     * Returns a bounded member-count summary.
     *
     * @return the chain summary
     */
    @NotNull
    @Override
    public String toString() {
        return "ChainResolver[" + this.members.size() + " members]";
    }
}
