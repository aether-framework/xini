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
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.library.LibraryModules;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.source.FileRead;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Gates graph loads before parsing so file-count and total-byte limits bound retained input.
 *
 * <p>One instance belongs to one graph execution and is confined to its resolving thread. It memoizes every answer by
 * canonical resource identity. Once one file crosses the total-byte limit, every later new file is refused without a
 * read, making the outcome independent of later file sizes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class LoadGate implements ResourceResolver {

    /**
     * Load snapshot shared by the complete graph.
     */
    @NotNull
    private final ResourceSnapshot resources;
    /**
     * Finite graph limits.
     */
    @NotNull
    private final LoadLimits limits;
    /**
     * Optional query inputs replacing file content after resolution.
     */
    @NotNull
    private final Function<ResourceId, @Nullable XiniFileImage> seeded;
    /**
     * Memoized gate answers.
     */
    @NotNull
    private final Map<ResourceId, LoadResult> answers = new HashMap<>();
    /**
     * Images admitted for parsing.
     */
    @NotNull
    private final Map<ResourceId, XiniFileImage> images = new HashMap<>();
    /**
     * Budget refusals by target identity.
     */
    @NotNull
    private final Map<ResourceId, Refusal> refusals = new HashMap<>();
    /**
     * Underlying read failures by target identity.
     */
    @NotNull
    private final Map<ResourceId, FileRead.Failed> failures = new HashMap<>();
    /**
     * Library modules that failed their integrity check.
     *
     * @since 0.2.0
     */
    private final Set<ResourceId> damaged = new HashSet<>();
    /**
     * Include depth of every file entered, the root at zero.
     *
     * @since 0.2.0
     */
    @NotNull
    private final Map<ResourceId, Integer> depths = new HashMap<>();
    /**
     * Requests the include depth limit refused.
     *
     * @since 0.2.0
     */
    @NotNull
    private final Map<Request, TooDeep> tooDeep = new HashMap<>();
    /**
     * File containing the request answered last, which is the one a following load enters.
     *
     * @since 0.2.0
     */
    @Nullable
    private ResourceId includer;
    /**
     * Number of admitted files, including the root.
     */
    private int files = 1;
    /**
     * Raw bytes admitted so far.
     */
    private long total;
    /**
     * Whether a file has crossed the total-byte limit.
     */
    private boolean tripped;

    /**
     * Creates a fresh gate for one graph execution.
     *
     * @param resources one load's resource snapshot
     * @param limits finite load limits
     * @param rootBytes raw bytes of the already admitted root
     * @param seeded query input lookup for resolved identities
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code rootBytes} is negative
     */
    public LoadGate(@NotNull final ResourceSnapshot resources, @NotNull final LoadLimits limits,
                    final long rootBytes,
                    @NotNull final Function<ResourceId, @Nullable XiniFileImage> seeded) {
        this.resources = Objects.requireNonNull(resources, "resources");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.seeded = Objects.requireNonNull(seeded, "seeded");
        if (rootBytes < 0) {
            throw new IllegalArgumentException("rootBytes must not be negative: " + rootBytes);
        }
        this.total = rootBytes;
    }

    /**
     * Records the file the load starts with, so that a request for it is answered like one for any file already
     * entered.
     *
     * @param root identity of the root file
     * @throws NullPointerException if {@code root} is {@code null}
     * @since 0.2.0
     */
    void root(@NotNull final ResourceId root) {
        this.depths.put(Objects.requireNonNull(root, "root"), 0);
    }

    /**
     * Returns the file a request named when the include depth limit refused it.
     *
     * @param includer identity of the containing file
     * @param request language-level request
     * @return the refusal, or {@code null} when the depth limit did not refuse the request
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @Nullable
    TooDeep tooDeep(@NotNull final ResourceId includer, @NotNull final String request) {
        return this.tooDeep.get(new Request(Objects.requireNonNull(includer, "includer"),
                Objects.requireNonNull(request, "request")));
    }

    /**
     * Answers a request for a module of the standard library itself and delegates every other request to the load
     * snapshot. A snapshot that answers with a {@code xini:} identity is refused, since only the standard library
     * holds that name.
     *
     * <p>The depth limit of the host is applied here, to every file but the modules of the standard library: a file at
     * the limit is refused every include that would enter a new file. A cycle and a file already entered stay what
     * they are. With a limit of zero the snapshot is not asked at all.
     *
     * @param request language-level request
     * @param base containing resource, or {@code null}
     * @return memoized lookup result
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @NotNull
    @Blocking
    @Override
    public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
        Objects.requireNonNull(request, "request");
        if (request.startsWith(LibraryModules.SCHEME + ':')) {
            final String id = request.substring(LibraryModules.SCHEME.length() + 1);
            if (LibraryModules.isIncludable(id)) {
                return new ResourceLookup.Found(LibraryModules.resource(id));
            }
        }
        final int depth = base == null ? 0 : this.depths.getOrDefault(base, 0);
        final boolean atLimit = base != null && depth >= this.limits.maxIncludeDepth();
        if (atLimit && this.limits.maxIncludeDepth() == 0 && !IncludeRouting.isReservedScheme(request)) {
            return this.refuseDepth(base, request, null);
        }
        final ResourceLookup answer = this.resources.resolve(request, base);
        if (answer instanceof final ResourceLookup.Found found) {
            if (found.resource().canonical().startsWith(LibraryModules.SCHEME + ':')) {
                return new ResourceLookup.Invalid(IncludeRouting.RESERVED_SCHEME);
            }
            if (atLimit && !this.depths.containsKey(found.resource())) {
                return this.refuseDepth(base, request, found.resource());
            }
        }
        this.includer = base;
        return answer;
    }

    /**
     * Records a request the depth limit refuses and answers it so that nothing is loaded.
     *
     * @param base containing resource
     * @param request language-level request
     * @param target file the request named, or {@code null} when the snapshot was not asked
     * @return the answer for the traversal
     * @since 0.2.0
     */
    @NotNull
    private ResourceLookup refuseDepth(@NotNull final ResourceId base, @NotNull final String request,
                                       @Nullable final ResourceId target) {
        this.tooDeep.put(new Request(base, request), new TooDeep(target));
        return new ResourceLookup.Invalid("the include depth limit is reached");
    }

    /**
     * Loads or refuses one canonical target and memoizes the exact answer instance.
     *
     * @param resource target identity
     * @param cancellation cooperative cancellation token
     * @return admitted text or a loading problem
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Blocking
    @Override
    public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final LoadResult previous = this.answers.get(resource);
        if (previous != null) {
            return previous;
        }
        final String library = LibraryModules.moduleOf(resource);
        if (library != null) {
            return this.loadLibrary(resource, library);
        }
        if (this.files == this.limits.maxFiles()) {
            return this.refuse(resource, Refusal.FILES, this.limits.maxFiles());
        }
        if (this.tripped) {
            return this.refuse(resource, Refusal.TOTAL, this.limits.maxTotalBytes());
        }

        final XiniFileImage seed = this.seeded.apply(resource);
        final LoadResult result;
        final XiniFileImage image;
        if (seed != null) {
            if (!seed.resource().equals(resource)) {
                return this.failImage(resource, seed, LoadProblem.Kind.IO,
                        "seeded file identity does not match the requested file", -1);
            }
            if (seed.size() > this.limits.maxFileBytes()
                    || seed.text().length() > this.limits.maxFileBytes()) {
                return this.failImage(resource, seed, LoadProblem.Kind.TOO_LARGE,
                        "more than " + this.limits.maxFileBytes() + " bytes", this.limits.maxFileBytes());
            }
            image = seed;
            result = new LoadResult.Loaded(seed.text(), seed.charset(), false);
        } else {
            result = this.resources.load(resource, cancellation);
            final FileRead read = XiniResolvers.read(this.resources, resource, cancellation);
            if (read instanceof final FileRead.Failed failed) {
                this.failures.put(resource, failed);
                this.answers.put(resource, result);
                return result;
            }
            image = ((FileRead.Loaded) read).image();
            if (image.size() > this.limits.maxFileBytes()) {
                return this.failImage(resource, image, LoadProblem.Kind.TOO_LARGE,
                        "more than " + this.limits.maxFileBytes() + " bytes", this.limits.maxFileBytes());
            }
        }

        if (image.size() > this.limits.maxTotalBytes() - this.total) {
            this.tripped = true;
            return this.refuse(resource, Refusal.TOTAL, this.limits.maxTotalBytes());
        }
        this.files++;
        this.total += image.size();
        this.depths.put(resource, this.includer == null ? 1 : this.depths.getOrDefault(this.includer, 0) + 1);
        this.images.put(resource, image);
        this.answers.put(resource, result);
        return result;
    }

    /**
     * Admits a module of the standard library. Its text is fixed, compiled into XINI and small, so it counts toward
     * neither the file limit nor a byte limit of the host, and a budget that is used up does not refuse it.
     *
     * @param resource identity of the module
     * @param module module id
     * @return the text of the module, or the problem of a damaged one
     * @since 0.2.0
     */
    @NotNull
    private LoadResult loadLibrary(@NotNull final ResourceId resource, @NotNull final String module) {
        if (!LibraryModules.isIntact(module)) {
            final LoadProblem problem = new LoadProblem(resource.canonical(), LoadProblem.Kind.IO, -1,
                    "the standard library failed its integrity check");
            final LoadResult damaged = new LoadResult.Failed(problem, null);
            this.damaged.add(resource);
            this.answers.put(resource, damaged);
            return damaged;
        }
        final LoadResult.Loaded result = new LoadResult.Loaded(
                SourceText.of(resource.canonical(), LibraryModules.text(module)), StandardCharsets.UTF_8, false);
        this.images.put(resource, XiniFileImage.ofText(resource, OriginKind.LIBRARY, result));
        this.answers.put(resource, result);
        return result;
    }

    /**
     * Returns an image admitted for parsing without starting a read.
     *
     * @param resource canonical target identity
     * @return admitted image, or {@code null}
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @Nullable
    public XiniFileImage image(@NotNull final ResourceId resource) {
        return this.images.get(Objects.requireNonNull(resource, "resource"));
    }

    /**
     * Returns the budget that refused a target.
     *
     * @param resource canonical target identity
     * @return refusal kind, or {@code null}
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @Nullable
    public Refusal refusal(@NotNull final ResourceId resource) {
        return this.refusals.get(Objects.requireNonNull(resource, "resource"));
    }

    /**
     * Returns the underlying read failure of a target.
     *
     * @param resource canonical target identity
     * @return read failure, or {@code null}
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @Nullable
    public FileRead.Failed failure(@NotNull final ResourceId resource) {
        return this.failures.get(Objects.requireNonNull(resource, "resource"));
    }

    /**
     * Reports whether a target is a library module that failed its integrity check.
     *
     * @param resource canonical target identity
     * @return {@code true} for a damaged library module
     * @throws NullPointerException if {@code resource} is {@code null}
     * @since 0.2.0
     */
    public boolean isDamaged(@NotNull final ResourceId resource) {
        return this.damaged.contains(Objects.requireNonNull(resource, "resource"));
    }

    /**
     * Creates and stores one budget refusal.
     *
     * @param resource refused target
     * @param refusal refusal classification
     * @param limit configured limiting value
     * @return stored failed load result
     */
    @NotNull
    private LoadResult refuse(@NotNull final ResourceId resource, @NotNull final Refusal refusal,
                              final long limit) {
        final LoadProblem problem = new LoadProblem(resource.canonical(), LoadProblem.Kind.TOO_LARGE, limit,
                "load budget");
        final LoadResult result = new LoadResult.Failed(problem, null);
        this.refusals.put(resource, refusal);
        this.answers.put(resource, result);
        return result;
    }

    /**
     * Creates and stores a failure caused by an image that the gate cannot admit.
     *
     * @param resource requested target
     * @param image decoded or seeded image
     * @param kind loading-problem kind
     * @param detail stable failure detail
     * @param byteOffset applicable offset or limit
     * @return stored failed load result
     */
    @NotNull
    private LoadResult failImage(@NotNull final ResourceId resource, @NotNull final XiniFileImage image,
                                 @NotNull final LoadProblem.Kind kind, @NotNull final String detail,
                                 final long byteOffset) {
        final LoadProblem problem = new LoadProblem(resource.canonical(), kind, byteOffset, detail);
        final LoadResult result = new LoadResult.Failed(problem, null);
        this.failures.put(resource, new FileRead.Failed(resource, problem, image.charset()));
        this.answers.put(resource, result);
        return result;
    }

    /**
     * Identifies which graph-wide budget refused a target.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public enum Refusal {
        /**
         * The target would exceed the distinct-file limit.
         */
        FILES,
        /**
         * The target would exceed the total-byte limit.
         */
        TOTAL
    }

    /**
     * Identifies one include request.
     *
     * @param includer identity of the containing file
     * @param request language-level request
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Request(@NotNull ResourceId includer, @NotNull String request) {

        /**
         * Rejects null components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Request {
            Objects.requireNonNull(includer, "includer");
            Objects.requireNonNull(request, "request");
        }
    }

    /**
     * One request the include depth limit refused.
     *
     * @param target file the request named, or {@code null} when the snapshot was not asked
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record TooDeep(@Nullable ResourceId target) {
    }
}
