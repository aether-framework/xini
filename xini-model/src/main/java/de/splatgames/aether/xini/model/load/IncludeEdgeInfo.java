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

package de.splatgames.aether.xini.model.load;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.load.internal.PrefixedRequest;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.Set;

/**
 * Describes one include directive processed by a load graph.
 *
 * <p>The written path is decoded source spelling, while the request is the validated normal form handed to the
 * resolver. A skipped edge is always an absent optional include. A failed edge carries exactly one failure kind and may
 * carry a bounded resolver detail; no field contains source-file content. Edge instances are immutable and thread-safe.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=includeGraphEdges :
 * final SourceLoader decoder = XiniResolvers.decoder(
 *         StandardCharsets.UTF_8, LoadLimits.defaults().maxFileBytes());
 * final ResourceResolver files = XiniResolvers.memory(Map.of(
 *         "app.xini", "#xini 1\n#include 'base.xini'\n".getBytes(StandardCharsets.UTF_8),
 *         "base.xini", "#xini 1\nname = base\n".getBytes(StandardCharsets.UTF_8)), decoder);
 * final ResourceSnapshot resources = XiniResolvers.snapshot(files);
 * final ResourceLookup.Found root = (ResourceLookup.Found) resources.resolve("app.xini", null);
 * final LoadKey key = LoadKey.of(root.resource());
 * final QueryEvaluator evaluator = QueryEvaluator.builder()
 *         .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
 *         .build();
 * final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
 * final IncludeEdgeInfo edge = graph.edges().getFirst();
 * return edge.outcome() + " -> " + edge.target();
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniSourceGraph#edges()
 */
@ApiStatus.Experimental
public final class IncludeEdgeInfo {

    /**
     * File containing the directive.
     */
    @NotNull
    private final ResourceId includer;
    /**
     * Span of the quoted path literal.
     */
    @NotNull
    private final Span directive;
    /**
     * Decoded source spelling.
     */
    @NotNull
    private final String written;
    /**
     * Validated resolver request.
     */
    @NotNull
    private final String request;
    /**
     * Whether absence is allowed.
     */
    private final boolean optional;
    /**
     * Result of processing the request.
     */
    @NotNull
    private final Outcome outcome;
    /**
     * Canonical target when resolution found one.
     */
    @Nullable
    private final ResourceId target;
    /**
     * Failure classification for failed edges.
     */
    @Nullable
    private final Failure failure;
    /**
     * Bounded resolver or read detail.
     */
    @Nullable
    private final String detail;

    /**
     * Stores one validated edge.
     *
     * @param includer file containing the directive
     * @param directive span of the path literal
     * @param written decoded path as written
     * @param request validated resolver request
     * @param optional whether absence is allowed
     * @param outcome processing outcome
     * @param target canonical target, or {@code null}
     * @param failure failure kind, or {@code null}
     * @param detail bounded failure detail, or {@code null}
     */
    private IncludeEdgeInfo(@NotNull final ResourceId includer, @NotNull final Span directive,
                            @NotNull final String written, @NotNull final String request, final boolean optional,
                            @NotNull final Outcome outcome, @Nullable final ResourceId target,
                            @Nullable final Failure failure, @Nullable final String detail) {
        this.includer = includer;
        this.directive = directive;
        this.written = written;
        this.request = request;
        this.optional = optional;
        this.outcome = outcome;
        this.target = target;
        this.failure = failure;
        this.detail = detail;
    }

    /**
     * Creates a validated include edge.
     *
     * @param includer file containing the directive
     * @param directive span of the path literal, including quotes
     * @param written decoded path as written
     * @param request validated normal form handed to the resolver
     * @param optional whether the directive uses {@code #include?}
     * @param outcome processing outcome
     * @param target canonical target, or {@code null} when no target was found
     * @param failure failure kind, non-null exactly for {@link Outcome#FAILED}
     * @param detail resolver or read detail, at most 200 UTF-16 units and only for a failed edge
     * @return a new immutable edge
     * @throws NullPointerException if a non-null argument is {@code null}
     * @throws IllegalArgumentException if the outcome, target, failure, optional flag or detail are inconsistent
     */
    @NotNull
    @Contract(value = "_, _, _, _, _, _, _, _, _ -> new", pure = true)
    public static IncludeEdgeInfo of(@NotNull final ResourceId includer, @NotNull final Span directive,
                                     @NotNull final String written, @NotNull final String request,
                                     final boolean optional, @NotNull final Outcome outcome,
                                     @Nullable final ResourceId target, @Nullable final Failure failure,
                                     @Nullable final String detail) {
        Objects.requireNonNull(includer, "includer");
        Objects.requireNonNull(directive, "directive");
        Objects.requireNonNull(written, "written");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(outcome, "outcome");
        if ((outcome == Outcome.FAILED) != (failure != null)) {
            throw new IllegalArgumentException("failure must be non-null exactly for FAILED");
        }
        if ((outcome == Outcome.ENTERED || outcome == Outcome.CACHED) && target == null) {
            throw new IllegalArgumentException("entered and cached edges require a target");
        }
        if (outcome == Outcome.SKIPPED && (!optional || target != null)) {
            throw new IllegalArgumentException("skipped edges require an optional directive without a target");
        }
        if (detail != null && outcome != Outcome.FAILED) {
            throw new IllegalArgumentException("detail is valid only for a failed edge");
        }
        if (detail != null && detail.length() > 200) {
            throw new IllegalArgumentException("detail must contain at most 200 UTF-16 units");
        }
        return new IncludeEdgeInfo(includer, directive, written, request, optional, outcome, target, failure, detail);
    }

    /**
     * Returns the file that contains the directive.
     *
     * @return immutable canonical file identity
     */
    @NotNull
    @Contract(pure = true)
    public ResourceId includer() {
        return this.includer;
    }

    /**
     * Returns the span of the path literal including its quotes.
     *
     * @return immutable source span
     */
    @NotNull
    @Contract(pure = true)
    public Span directive() {
        return this.directive;
    }

    /**
     * Returns the decoded path exactly as represented by the literal.
     *
     * @return decoded source spelling
     */
    @NotNull
    @Contract(pure = true)
    public String written() {
        return this.written;
    }

    /**
     * Returns the validated normal form handed to the resolver.
     *
     * @return resolver request
     */
    @NotNull
    @Contract(pure = true)
    public String request() {
        return this.request;
    }

    /**
     * Reports whether the directive permits an absent target.
     *
     * @return {@code true} for {@code #include?}
     */
    @Contract(pure = true)
    public boolean isOptional() {
        return this.optional;
    }

    /**
     * Returns what the load made of the request.
     *
     * @return processing outcome
     */
    @NotNull
    @Contract(pure = true)
    public Outcome outcome() {
        return this.outcome;
    }

    /**
     * Returns the canonical target identity when resolution found one.
     *
     * @return canonical target, or {@code null} when no identity was found
     */
    @Nullable
    @Contract(pure = true)
    public ResourceId target() {
        return this.target;
    }

    /**
     * Returns the reason a failed edge could not be loaded.
     *
     * @return failure kind exactly for {@link Outcome#FAILED}; otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public Failure failure() {
        return this.failure;
    }

    /**
     * Returns a bounded resolver or read reason without source content.
     *
     * @return detail of at most 200 UTF-16 units, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String detail() {
        return this.detail;
    }

    /**
     * Reports whether the target document is available in the source graph.
     *
     * @return {@code true} for entered and cached edges
     */
    @Contract(pure = true)
    public boolean isLoaded() {
        return this.outcome == Outcome.ENTERED || this.outcome == Outcome.CACHED;
    }

    /**
     * Compares every edge component structurally.
     *
     * @param other value to compare
     * @return whether all components are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final IncludeEdgeInfo that
                && this.optional == that.optional
                && this.includer.equals(that.includer)
                && this.directive.equals(that.directive)
                && this.written.equals(that.written)
                && this.request.equals(that.request)
                && this.outcome == that.outcome
                && Objects.equals(this.target, that.target)
                && this.failure == that.failure
                && Objects.equals(this.detail, that.detail));
    }

    /**
     * Hashes the directive first so edges from one includer remain distributed.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        int result = this.directive.hashCode();
        result = 31 * result + this.includer.hashCode();
        result = 31 * result + this.written.hashCode();
        result = 31 * result + this.request.hashCode();
        result = 31 * result + Boolean.hashCode(this.optional);
        result = 31 * result + this.outcome.name().hashCode();
        result = 31 * result + Objects.hashCode(this.target);
        result = 31 * result + (this.failure == null ? 0 : this.failure.name().hashCode());
        return 31 * result + Objects.hashCode(this.detail);
    }

    /**
     * Returns a bounded source-free edge summary.
     *
     * @return outcome, optional failure and bounded request
     */
    @NotNull
    @Override
    public String toString() {
        return "IncludeEdgeInfo[" + this.outcome + (this.failure == null ? "" : "/" + this.failure) + ' '
                + bounded(this.request) + ']';
    }

    /**
     * Bounds request text without splitting a surrogate pair.
     *
     * @param value request text
     * @return text of at most 60 units plus an ellipsis when truncated
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 60) {
            return value;
        }
        int end = 60;
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }

    /**
     * Classifies how an include request affected the graph.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Outcome {
        /**
         * The target was read, parsed and entered for the first time.
         */
        ENTERED,
        /**
         * The canonical target had already been entered.
         */
        CACHED,
        /**
         * An absent optional target was ignored without a diagnostic.
         */
        SKIPPED,
        /**
         * The request failed and produces a diagnostic.
         */
        FAILED
    }

    /**
     * Classifies the reason a failed include edge was rejected.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Failure {
        /**
         * The resolver rejected the request shape; reported as {@code XINI1401}.
         */
        INVALID_REQUEST,
        /**
         * A mandatory target was absent; reported as {@code XINI1403}.
         */
        NOT_FOUND,
        /**
         * The target lies outside allowed roots; reported as {@code XINI1404}.
         */
        DENIED,
        /**
         * The target could not be read; reported as {@code XINI1405}.
         */
        UNREADABLE,
        /**
         * The target bytes could not be decoded; reported as {@code XINI0010}.
         */
        MALFORMED,
        /**
         * One target exceeds the per-file byte limit; reported as {@code XINI1409}.
         */
        FILE_TOO_LARGE,
        /**
         * The edge closes an include cycle; reported as {@code XINI1406}.
         */
        CYCLE,
        /**
         * The edge exceeds the include-depth limit; reported as {@code XINI1407}.
         */
        TOO_DEEP,
        /**
         * The target exceeds the file-count limit; reported as {@code XINI1408}.
         */
        TOO_MANY_FILES,
        /**
         * The target exceeds the total-byte limit; reported as {@code XINI1412}.
         */
        TOTAL_TOO_LARGE,
        /**
         * The target starts with the reserved prefix {@code xini:}; reported as {@code XINI1417}.
         */
        RESERVED_SCHEME,
        /**
         * The target is a module of the standard library that failed its integrity check; reported as
         * {@code XINI1421}.
         *
         * @since 0.2.0
         */
        LIBRARY_DAMAGED,
        /**
         * The target names no module of the standard library; reported as {@code XINI1418}.
         *
         * @since 0.2.0
         */
        UNKNOWN_LIBRARY_MODULE,
        /**
         * The target starts with {@code xini} in some case and is not a request for a module; reported as
         * {@code XINI1420}.
         *
         * @since 0.2.0
         */
        MALFORMED_LIBRARY_REQUEST,
        /**
         * The target starts with a prefix that no host registered; reported as {@code XINI1419}.
         *
         * @since 0.2.0
         */
        UNKNOWN_PREFIX,
        /**
         * The target could come from more than one member of the loader; reported as {@code XINI1423}.
         *
         * @since 0.2.0
         */
        AMBIGUOUS;

        /**
         * Reports whether a file at version 1.1 reads a written path as a prefixed request.
         *
         * @param written decoded path as written
         * @return {@code true} when the path starts with a prefix
         * @throws NullPointerException if {@code written} is {@code null}
         * @since 0.2.0
         */
        @ApiStatus.Internal
        @Contract(pure = true)
        public static boolean isPrefixed(@NotNull final String written) {
            return PrefixedRequest.classify(written, Set.of()) != null;
        }

        /**
         * Returns why a file at version 1.1 refuses a prefixed request before anything is resolved.
         *
         * @param written decoded path as written
         * @return the failure, or {@code null} when the path has no prefix or the request is accepted
         * @throws NullPointerException if {@code written} is {@code null}
         * @since 0.2.0
         */
        @ApiStatus.Internal
        @Nullable
        @Contract(pure = true)
        public static Failure ofPrefixed(@NotNull final String written) {
            return switch (PrefixedRequest.classify(written, Set.of())) {
                case final PrefixedRequest.UnknownModule unknown -> UNKNOWN_LIBRARY_MODULE;
                case final PrefixedRequest.Malformed malformed -> MALFORMED_LIBRARY_REQUEST;
                case final PrefixedRequest.UnknownPrefix unknown -> UNKNOWN_PREFIX;
                case null, default -> null;
            };
        }
    }
}
