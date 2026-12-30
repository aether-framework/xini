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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Combines resolver members so that every file keeps the member it came from.
 *
 * <p>The root of a load is asked of every member in configured order. A relative include is asked only of the member
 * that supplied the including file, and the file it names is read from the member that resolved it. Text without a
 * place of its own takes its includes from the one include member of the chain; two standalone members never reach
 * each other's file. The chain remembers which member resolved each identity; a second member that answers the same
 * identity is refused instead of read from the first. One load through
 * {@link de.splatgames.aether.xini.model.load.XiniResolvers#snapshot(ResourceResolver)} starts with an empty memory.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ChainResolver implements ResourceResolver, ImageLoader {

    /**
     * Refusal reason for an include of text when the chain has several include members.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final String SEVERAL_MEMBERS = "the root has no place of its own and the loader has several "
            + "places for its includes";

    /**
     * Refusal reason for an identity that a second member answers.
     *
     * @since 0.2.0
     */
    @NotNull
    public static final String SHARED_IDENTITY = "another member of the loader already supplies a file of this name";

    /**
     * Flat immutable resolver members in precedence order.
     */
    @NotNull
    private final List<ResourceResolver> members;

    /**
     * The member that resolved each identity, so that its file is read from there and its includes resolved there.
     *
     * @since 0.2.0
     */
    @NotNull
    private final ConcurrentMap<ResourceId, ResourceResolver> origins = new ConcurrentHashMap<>();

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
     * Reports whether a refusal reason means that an include could come from more than one member.
     *
     * @param reason the reason of a {@link ResourceLookup.Denied}
     * @return {@code true} for {@link #SEVERAL_MEMBERS} and {@link #SHARED_IDENTITY}
     * @throws NullPointerException if {@code reason} is {@code null}
     * @since 0.2.0
     */
    public static boolean isAmbiguity(@NotNull final String reason) {
        Objects.requireNonNull(reason, "reason");
        return SEVERAL_MEMBERS.equals(reason) || SHARED_IDENTITY.equals(reason);
    }

    /**
     * Resolves a request in the member that supplied the including file.
     *
     * <p>A request without a base, the root of a load, is asked of every member in configured order. A relative
     * include is resolved only by the member that resolved the including file, or, for an identity this chain never
     * resolved, by the first XINI member that holds it; a missing file there is absent and no later member is asked,
     * so a deleted local file is never replaced by a packaged one of the same name.
     *
     * <p>A base of a standalone member, text without a place of its own, is asked of the one include member of the
     * chain: a memory set, a class-path member or a host resolver. File-system members never answer it, and other
     * standalone members are not asked. With several include members the request is
     * {@link ResourceLookup.Denied denied} with {@link #SEVERAL_MEMBERS}, also for an optional include.
     *
     * <p>A base that no XINI member holds belongs to a host resolver and is asked of the host members in configured
     * order, because only the host knows which of them it came from. An identity found by a second member after
     * another one resolved it is denied with {@link #SHARED_IDENTITY}.
     *
     * <p>An absolute request with a base is resolved as {@link #resolveAbsolute(String, ResourceId)} resolves it. A
     * caller that asks the chain directly skips the drive and rooted-path refusals that a load applies before it.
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
            return this.resolveMembers(request, null, this.members);
        }
        if (IncludePathScanner.scan(request) instanceof final IncludePathCheck.Accepted accepted
                && accepted.form() != IncludePathCheck.Form.RELATIVE) {
            return this.resolveAbsolute(request, base);
        }
        final ResourceResolver origin = this.originOf(base);
        if (origin instanceof final SourceResolver source && source.source().isStandalone()) {
            return this.resolveForText(request, base, origin);
        }
        if (origin instanceof SourceResolver) {
            return this.resolveMembers(request, base, List.of(origin));
        }
        final List<ResourceResolver> hosts = new ArrayList<>(this.members.size());
        for (final ResourceResolver member : this.members) {
            if (!(member instanceof SourceResolver)) {
                hosts.add(member);
            }
        }
        return hosts.isEmpty() ? new ResourceLookup.NotFound(List.of()) : this.resolveMembers(request, base, hosts);
    }

    /**
     * Returns the member an identity came from.
     *
     * <p>The member that resolved it in this chain comes first; an identity the chain never resolved belongs to the
     * first XINI member that holds it, and to no member when none does.
     *
     * @param resource the identity
     * @return the member, or {@code null} for an identity of a host resolver
     * @since 0.2.0
     */
    @Nullable
    private ResourceResolver originOf(@NotNull final ResourceId resource) {
        final ResourceResolver known = this.origins.get(resource);
        if (known != null) {
            return known;
        }
        for (final ResourceResolver member : this.members) {
            if (member instanceof final SourceResolver source && source.source().holds(resource)) {
                return member;
            }
        }
        return null;
    }

    /**
     * Resolves an include of text in the one include member of the chain.
     *
     * @param request the relative request
     * @param base the identity of the text
     * @param text the standalone member of the text
     * @return the lookup of the one include member, a denial with {@link #SEVERAL_MEMBERS}, or absence
     * @since 0.2.0
     */
    @NotNull
    private ResourceLookup resolveForText(@NotNull final String request, @NotNull final ResourceId base,
                                          @NotNull final ResourceResolver text) {
        final List<ResourceResolver> others = new ArrayList<>(this.members.size());
        final List<ResourceResolver> places = new ArrayList<>(this.members.size());
        for (final ResourceResolver member : this.members) {
            if (member == text || member instanceof final SourceResolver source && source.source().isStandalone()) {
                continue;
            }
            others.add(member);
            if (!(member instanceof final SourceResolver source && source.source() instanceof FileSystemSource)) {
                places.add(member);
            }
        }
        if (places.size() > 1) {
            return new ResourceLookup.Denied(SEVERAL_MEMBERS);
        }
        if (places.size() == 1) {
            return this.resolveMembers(request, base, places);
        }
        return others.isEmpty() ? new ResourceLookup.NotFound(List.of()) : this.resolveMembers(request, base, others);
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
                : this.resolveMembers(request, base, visiting);
    }

    /**
     * Aggregates one already ordered resolver visit without duplicating precedence logic.
     *
     * @param request the request spelling
     * @param base the containing identity, or {@code null}
     * @param visiting eligible members in exact visit order
     * @return the first found or denied result, aggregate absence, or first invalid result; a found identity that
     *         another member resolved before is denied with {@link #SHARED_IDENTITY}
     * @throws NullPointerException if a member returns {@code null}
     */
    @NotNull
    private ResourceLookup resolveMembers(@NotNull final String request, @Nullable final ResourceId base,
                                          @NotNull final List<ResourceResolver> visiting) {
        final List<String> candidates = new ArrayList<>();
        ResourceLookup.Invalid firstInvalid = null;
        boolean sawNotFound = false;
        for (final ResourceResolver member : visiting) {
            final ResourceLookup lookup = Objects.requireNonNull(member.resolve(request, base),
                    "resolver returned null from resolve(...)");
            switch (lookup) {
                case final ResourceLookup.Found found -> {
                    final ResourceResolver previous = this.origins.putIfAbsent(found.resource(), member);
                    return previous == null || previous == member
                            ? found : new ResourceLookup.Denied(SHARED_IDENTITY);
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
     * Loads from the member that resolved the identity.
     *
     * <p>An identity this chain resolved is read from that member alone, so a file of one memory set or class loader
     * is never read from another that has a file of the same name. For an identity the chain never resolved, every XINI
     * member that holds it is asked in configured order before any host member, and host members are then asked in
     * configured order. An I/O-category failure falls through because it can mean that a member does not have the
     * concrete resource. Every content or limit failure is final. If all asked members fail, the first failure is
     * retained.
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
        final ResourceResolver origin = this.origins.get(resource);
        if (origin != null) {
            return loadFrom(origin, resource, cancellation);
        }
        LoadedFile firstFailure = null;
        for (final ResourceResolver member : this.members) {
            if (!(member instanceof final SourceResolver source) || !source.source().holds(resource)) {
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
            final LoadedFile file = loadFrom(member, resource, cancellation);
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
     * Reads one identity from one member.
     *
     * @param member the member to read from
     * @param resource the canonical identity
     * @param cancellation the cooperative token
     * @return the paired result of that member
     * @throws NullPointerException if the member returns {@code null}
     * @since 0.2.0
     */
    @NotNull
    private static LoadedFile loadFrom(@NotNull final ResourceResolver member, @NotNull final ResourceId resource,
                                       @NotNull final Cancellation cancellation) {
        if (member instanceof final SourceResolver source) {
            return source.loadFile(resource, cancellation);
        }
        final LoadResult result = Objects.requireNonNull(member.load(resource, cancellation),
                "resolver returned null from load(...)");
        return FileDecoder.derived(resource, result);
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
