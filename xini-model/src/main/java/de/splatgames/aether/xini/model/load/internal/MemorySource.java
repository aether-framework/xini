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
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.xini.model.source.OriginKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Reads byte arrays from an immutable map or a live host function under {@code mem:/} identities.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class MemorySource implements RawSource {

    /**
     * Function returning current bytes by normalized name.
     */
    @NotNull
    private final Function<? super String, byte[]> files;

    /**
     * Decoder and finite byte limit.
     */
    @NotNull
    private final SourceLoader decoder;

    /**
     * Whether the source holds one file without a place for others.
     *
     * @since 0.2.0
     */
    private final boolean standalone;

    /**
     * Creates a live memory source.
     *
     * @param files the thread-safe byte supplier, returning {@code null} for absence
     * @param decoder the file decoder
     * @throws NullPointerException if an argument is {@code null}
     */
    public MemorySource(@NotNull final Function<? super String, byte[]> files,
                        @NotNull final SourceLoader decoder) {
        this(files, decoder, false);
    }

    /**
     * Creates a memory source that may stand alone.
     *
     * <p>A standalone source answers only a request without an including file; the includes of its file are left to
     * the other members of a chain.
     *
     * @param files the thread-safe byte supplier, returning {@code null} for absence
     * @param decoder the file decoder
     * @param standalone whether the source holds one file without a place for others
     * @throws NullPointerException if {@code files} or {@code decoder} is {@code null}
     * @since 0.2.0
     */
    public MemorySource(@NotNull final Function<? super String, byte[]> files,
                        @NotNull final SourceLoader decoder,
                        final boolean standalone) {
        this.files = Objects.requireNonNull(files, "files");
        this.decoder = Objects.requireNonNull(decoder, "decoder");
        this.standalone = standalone;
    }

    /**
     * Validates and copies an immutable map into a live lookup function.
     *
     * @param files the names and byte arrays to copy
     * @return a function over normalized names
     * @throws NullPointerException if the map, a key or a value is {@code null}
     * @throws IllegalArgumentException if a name is invalid or duplicates another normalized name
     */
    @NotNull
    public static Function<String, byte[]> ofMap(@NotNull final Map<String, byte[]> files) {
        Objects.requireNonNull(files, "files");
        final Map<String, byte[]> copy = new HashMap<>();
        for (final Map.Entry<String, byte[]> entry : files.entrySet()) {
            final String original = Objects.requireNonNull(entry.getKey(), "key");
            final byte[] bytes = Objects.requireNonNull(entry.getValue(), "value");
            final String name = original.startsWith("/") ? original.substring(1) : original;
            final String reason = invalidNameReason(name);
            if (reason != null) {
                throw new IllegalArgumentException("invalid in-memory file name: " + reason);
            }
            if (copy.putIfAbsent(name, bytes.clone()) != null) {
                throw new IllegalArgumentException("duplicate in-memory file name: " + name);
            }
        }
        return copy::get;
    }

    /**
     * Returns a validation reason for one normalized name.
     *
     * @param name the normalized candidate
     * @return a reason, or {@code null} when valid
     */
    @Nullable
    private static String invalidNameReason(@NotNull final String name) {
        if (name.isEmpty()) {
            return "empty name";
        }
        if (name.indexOf('\0') >= 0) {
            return "name contains a NUL character";
        }
        if (name.indexOf('\\') >= 0) {
            return "name contains a backslash";
        }
        for (final String segment : LexicalPath.segments(name)) {
            if (segment.isEmpty()) {
                return "empty path segment";
            }
            if (".".equals(segment) || "..".equals(segment)) {
                return "path contains a '" + segment + "' segment";
            }
        }
        return null;
    }

    /**
     * Returns the memory origin.
     *
     * @return {@link OriginKind#MEMORY}
     */
    @NotNull
    @Override
    public OriginKind origin() {
        return OriginKind.MEMORY;
    }

    /**
     * Returns the configured decoder.
     *
     * @return the decoder
     */
    @NotNull
    @Override
    public SourceLoader decoder() {
        return this.decoder;
    }

    /**
     * Reports that in-memory names never denote file-system locations.
     *
     * @return {@code false}
     */
    @Override
    public boolean answersAbsolute() {
        return false;
    }

    /**
     * Reports whether an identity belongs to the hierarchical memory scheme.
     *
     * @param resource the identity to classify
     * @return {@code true} for {@code mem:/} identities
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @Override
    public boolean owns(@NotNull final ResourceId resource) {
        Objects.requireNonNull(resource, "resource");
        return "mem".equals(resource.scheme()) && rest(resource).startsWith("/");
    }

    /**
     * Reports whether the identity names a file this source has right now.
     *
     * @param resource the including identity
     * @return {@code true} when the identity is owned and the file is present
     * @throws NullPointerException if {@code resource} is {@code null}
     * @since 0.2.0
     */
    @Override
    public boolean holds(@NotNull final ResourceId resource) {
        if (!this.owns(resource)) {
            return false;
        }
        final String path = pathOf(resource);
        return invalidNameReason(path) == null && this.files.apply(path) != null;
    }

    /**
     * Reports whether this source holds one file without a place for others.
     *
     * @return the flag given at construction
     * @since 0.2.0
     */
    @Override
    public boolean isStandalone() {
        return this.standalone;
    }

    /**
     * Resolves one lexical request below the memory-file root.
     *
     * @param request the exact request
     * @param base an owned containing identity, or {@code null}
     * @return the resolution outcome; a malformed owned base is denied before the file function is called, and a
     *         standalone source finds nothing for a request with a base
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @NotNull
    @Override
    public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
        Objects.requireNonNull(request, "request");
        if (this.standalone && base != null) {
            return new ResourceLookup.NotFound(List.of());
        }
        if (base != null && invalidNameReason(pathOf(base)) != null) {
            return new ResourceLookup.Denied("base path leaves the in-memory files");
        }
        final List<String> directory = base == null ? List.of() : directoryOf(pathOf(base));
        final LexicalPath lexical = LexicalPath.resolve(directory, request);
        return switch (lexical.outcome()) {
            case EMPTY -> new ResourceLookup.Invalid("empty request");
            case NUL -> new ResourceLookup.Invalid("request contains a NUL character");
            case BACKSLASH -> new ResourceLookup.Invalid("request contains a backslash; use '/' as the separator");
            case EMPTY_SEGMENT -> new ResourceLookup.Invalid("empty path segment");
            case ABSOLUTE, NO_NAME -> new ResourceLookup.NotFound(List.of());
            case ESCAPES -> base == null
                    ? new ResourceLookup.NotFound(List.of())
                    : new ResourceLookup.Denied("path leaves the in-memory files");
            case OK -> {
                final ResourceId resource = id(lexical.path());
                yield this.files.apply(lexical.path()) == null
                        ? new ResourceLookup.NotFound(List.of(resource.canonical()))
                        : new ResourceLookup.Found(resource);
            }
        };
    }

    /**
     * Reads current bytes for a canonical memory identity.
     *
     * @param resource the identity to read
     * @param cancellation the cooperative token
     * @return current bytes or an I/O-category absence problem
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public RawRead read(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        if (!this.owns(resource)) {
            return failed(resource, "not an in-memory resource: " + resource.canonical());
        }
        final String path = pathOf(resource);
        if (invalidNameReason(path) != null) {
            return failed(resource, "no such file");
        }
        final byte[] bytes = this.files.apply(path);
        return bytes == null ? failed(resource, "no such file") : RawRead.bytes(resource.canonical(), bytes);
    }

    /**
     * Extracts the scheme-specific remainder.
     *
     * @param resource the identity
     * @return the remainder beginning after the colon
     */
    @NotNull
    private static String rest(@NotNull final ResourceId resource) {
        return resource.canonical().substring(resource.scheme().length() + 1);
    }

    /**
     * Extracts a normalized memory path without its leading slash.
     *
     * @param resource the owned identity
     * @return the relative path
     */
    @NotNull
    private static String pathOf(@NotNull final ResourceId resource) {
        final String rest = rest(resource);
        return rest.startsWith("/") ? rest.substring(1) : rest;
    }

    /**
     * Returns directory segments for a containing file path.
     *
     * @param path the normalized file path
     * @return the parent segments
     */
    @NotNull
    private static List<String> directoryOf(@NotNull final String path) {
        final int slash = path.lastIndexOf('/');
        return slash < 0 ? List.of() : LexicalPath.segments(path.substring(0, slash));
    }

    /**
     * Creates a canonical memory identity.
     *
     * @param path the normalized path
     * @return the identity
     */
    @NotNull
    private static ResourceId id(@NotNull final String path) {
        return ResourceId.parse("mem:/" + path);
    }

    /**
     * Creates a stable I/O-category problem.
     *
     * @param resource the attempted identity
     * @param detail the stable detail
     * @return a failed raw read
     */
    @NotNull
    private static RawRead failed(@NotNull final ResourceId resource, @NotNull final String detail) {
        return RawRead.failed(new LoadProblem(resource.canonical(), LoadProblem.Kind.IO, -1, detail));
    }
}
