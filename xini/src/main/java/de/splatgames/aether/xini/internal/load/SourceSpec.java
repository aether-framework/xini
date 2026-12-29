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

package de.splatgames.aether.xini.internal.load;

import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.xini.internal.access.LoadResults;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.session.ClasspathMember;
import de.splatgames.aether.xini.internal.session.LoadRoot;
import de.splatgames.aether.xini.internal.session.SourceTexts;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Implements source descriptors created by the public factories and hides their content in every summary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SourceSpec implements XiniSource {

    /**
     * Internal source shapes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Kind {
        /**
         * Native file path.
         */
        FILE("file"),
        /**
         * Facade-encoded text.
         */
        TEXT("text"),
        /**
         * Caller-encoded bytes.
         */
        BYTES("bytes"),
        /**
         * Live memory-file lookup.
         */
        MEMORY("memory"),
        /**
         * Class-path resource lookup.
         */
        RESOURCE("resource"),
        /**
         * A root answered by a host resolver.
         */
        HOST("host");

        /**
         * Stable lower-case display label.
         */
        @NotNull
        private final String label;

        /**
         * Stores one display label.
         *
         * @param label lower-case label
         */
        Kind(@NotNull final String label) {
            this.label = label;
        }
    }

    /**
     * Source shape.
     */
    @NotNull
    private final Kind kind;

    /**
     * Public path spelling or normalized memory name.
     */
    @NotNull
    private final String name;

    /**
     * Native path for the file shape.
     */
    @Nullable
    private final Path file;

    /**
     * Immutable encoded bytes for text and byte shapes.
     */
    private final byte @Nullable [] bytes;

    /**
     * Live set for the memory shape.
     */
    @Nullable
    private final XiniMemoryFiles files;

    /**
     * Class-path member for a resource shape.
     */
    @Nullable
    private final ClasspathMember resourceMember;

    /**
     * Name below the member root for a resource shape.
     */
    @Nullable
    private final String resourceRequest;

    /**
     * Forced level for unnamed text.
     */
    @Nullable
    private final XiniLevel forcedLevel;

    /**
     * Host resolver of a host root, or null for every other shape.
     */
    @Nullable
    private final ResourceResolver resolver;

    /**
     * Stores one validated source descriptor.
     *
     * @param kind source shape
     * @param name public source name
     * @param file native path or null
     * @param bytes immutable bytes or null
     * @param files live memory set or null
     * @param resourceMember class-path member or null
     * @param resourceRequest member-relative request or null
     * @param forcedLevel forced level or null
     * @param resolver host resolver or null
     */
    private SourceSpec(@NotNull final Kind kind, @NotNull final String name, @Nullable final Path file,
                       @Nullable final byte[] bytes, @Nullable final XiniMemoryFiles files,
                       @Nullable final ClasspathMember resourceMember, @Nullable final String resourceRequest,
                       @Nullable final XiniLevel forcedLevel, @Nullable final ResourceResolver resolver) {
        this.kind = kind;
        this.name = name;
        this.file = file;
        this.bytes = bytes;
        this.files = files;
        this.resourceMember = resourceMember;
        this.resourceRequest = resourceRequest;
        this.forcedLevel = forcedLevel;
        this.resolver = resolver;
    }

    /**
     * Creates a file descriptor.
     *
     * @param file default-file-system path
     * @return a new source descriptor
     */
    @NotNull
    public static SourceSpec file(@NotNull final Path file) {
        return new SourceSpec(Kind.FILE, file.toString(), file, null, null, null, null, null, null);
    }

    /**
     * Creates a validated UTF-8 text descriptor.
     *
     * @param name memory name
     * @param text Java text
     * @param forceXini whether to force XINI level
     * @return a new source descriptor
     * @throws IllegalArgumentException if a string is malformed
     */
    @NotNull
    public static SourceSpec text(@NotNull final String name, @NotNull final String text, final boolean forceXini) {
        final String normalized = SourceTexts.memoryName(name);
        SourceTexts.requireWellFormed(text, "text");
        return new SourceSpec(Kind.TEXT, normalized, null, text.getBytes(StandardCharsets.UTF_8), null, null, null,
                forceXini ? XiniLevel.XINI : null, null);
    }

    /**
     * Creates a validated copied byte descriptor.
     *
     * @param name memory name
     * @param bytes caller bytes
     * @return a new source descriptor
     */
    @NotNull
    public static SourceSpec bytes(@NotNull final String name, @NotNull final byte[] bytes) {
        final String normalized = SourceTexts.memoryName(name);
        return new SourceSpec(Kind.BYTES, normalized, null, bytes.clone(), null, null, null, null, null);
    }

    /**
     * Returns the path of a file source.
     *
     * @return requested path, or null for every other kind
     */
    @Nullable
    public Path file() {
        return this.file;
    }

    /**
     * Returns the same source holding other bytes.
     *
     * <p>A configuration loaded from text or bytes keeps its saved content this way. The descriptor the caller holds
     * never changes.
     *
     * @param saved new content, owned by the result
     * @return a new source descriptor
     * @throws NullPointerException if {@code saved} is {@code null}
     * @throws IllegalStateException if this source does not hold its content itself
     */
    @NotNull
    public SourceSpec withBytes(@NotNull final byte[] saved) {
        if (this.bytes == null) {
            throw new IllegalStateException("the source does not hold its content: " + this.kind.label);
        }
        return new SourceSpec(this.kind, this.name, this.file, Objects.requireNonNull(saved, "saved"), this.files,
                this.resourceMember, this.resourceRequest, this.forcedLevel, this.resolver);
    }

    /**
     * Returns the bytes this source holds itself.
     *
     * @return content of a text or byte source, or null for every other source
     */
    public byte @Nullable [] heldBytes() {
        return this.bytes;
    }

    /**
     * Returns the in-memory files this source reads.
     *
     * @return live file set, or null for a source of another kind
     */
    @Nullable
    public XiniMemoryFiles memoryFiles() {
        return this.files;
    }

    /**
     * Creates a root descriptor that a host resolver answers.
     *
     * @param resolver the resolver that resolves the request and stands first in the include chain
     * @param request the root request, used verbatim
     * @return a new descriptor
     */
    @NotNull
    static SourceSpec host(@NotNull final ResourceResolver resolver, @NotNull final String request) {
        return new SourceSpec(Kind.HOST, request, null, null, null, null, null, null, resolver);
    }

    /**
     * Returns the descriptor behind a facade-created source.
     *
     * @param source a source of {@link XiniSource} or of {@link de.splatgames.aether.xini.host.XiniHostSource}
     * @return the descriptor
     * @throws IllegalArgumentException if the facade did not create the source
     */
    @NotNull
    static SourceSpec of(@NotNull final XiniSource source) {
        if (source instanceof final SourceSpec spec) {
            return spec;
        }
        if (source instanceof final de.splatgames.aether.xini.host.XiniHostSource hosted) {
            return host(hosted.resolver(), hosted.request());
        }
        throw new IllegalArgumentException("the source was not created by XiniSource");
    }

    /**
     * Validates and normalizes a memory source name without constructing a descriptor.
     *
     * @param name slash-separated memory name
     * @return normalized name without a leading slash
     * @throws IllegalArgumentException if the name is malformed or not well-formed UTF-16
     */
    @NotNull
    public static String memoryName(@NotNull final String name) {
        return SourceTexts.memoryName(name);
    }

    /**
     * Creates a live memory-file descriptor.
     *
     * @param files live file set
     * @param name memory name
     * @return a new source descriptor
     */
    @NotNull
    public static SourceSpec memory(@NotNull final XiniMemoryFiles files, @NotNull final String name) {
        final String normalized = SourceTexts.memoryName(name);
        return new SourceSpec(Kind.MEMORY, normalized, null, null, files, null, null, null, null);
    }

    /**
     * Creates a class-path resource descriptor.
     *
     * @param member validated class-path member
     * @param request normalized name below the member root
     * @return a new source descriptor
     */
    @NotNull
    public static SourceSpec resource(@NotNull final ClasspathMember member, @NotNull final String request) {
        final String prefix = member.prefix();
        final String display = "classpath:/" + (prefix.isEmpty() ? "" : prefix + '/') + request;
        return new SourceSpec(Kind.RESOURCE, display, null, null, null, member, request, null, null);
    }

    /**
     * Validates a non-absolute class-path resource name.
     *
     * @param name caller-provided slash-separated name
     * @return the unchanged validated name
     * @throws IllegalArgumentException if the name is empty, malformed, absolute, or contains a forbidden segment
     */
    @NotNull
    public static String resourceName(@NotNull final String name) {
        SourceTexts.requireWellFormed(name, "name");
        String reason = null;
        if (name.isEmpty()) {
            reason = "empty name";
        } else if (name.startsWith("/")) {
            reason = "leading slash";
        } else if (name.endsWith("/")) {
            reason = "trailing slash";
        } else if (name.indexOf('\\') >= 0) {
            reason = "backslash";
        } else if (name.indexOf('\0') >= 0) {
            reason = "NUL character";
        } else {
            final String[] segments = name.split("/", -1);
            for (final String segment : segments) {
                if (segment.isEmpty()) {
                    reason = "empty path segment";
                    break;
                }
                if (".".equals(segment) || "..".equals(segment)) {
                    reason = "'" + segment + "' path segment";
                    break;
                }
            }
        }
        if (reason != null) {
            throw new IllegalArgumentException("invalid class-path resource name: " + reason);
        }
        return name;
    }

    /**
     * Builds the internal root read by a new load session.
     *
     * @return a new immutable root descriptor
     */
    @NotNull
    public LoadRoot root() {
        return switch (this.kind) {
            case FILE -> LoadRoot.file(Objects.requireNonNull(this.file, "file"));
            case TEXT -> {
                final byte[] stored = Objects.requireNonNull(this.bytes, "bytes");
                yield LoadRoot.memoryUtf8Root(this.name, candidate -> candidate.equals(this.name) ? stored : null,
                        this.forcedLevel);
            }
            case BYTES -> {
                final byte[] stored = Objects.requireNonNull(this.bytes, "bytes");
                yield LoadRoot.memoryRoot(this.name, candidate -> candidate.equals(this.name) ? stored : null, null);
            }
            case MEMORY -> {
                final XiniMemoryFiles memory = Objects.requireNonNull(this.files, "files");
                yield LoadRoot.memory(this.name, candidate -> LoadResults.stored(memory, candidate), null);
            }
            case RESOURCE -> LoadRoot.resource(Objects.requireNonNull(this.resourceMember, "resourceMember"),
                    Objects.requireNonNull(this.resourceRequest, "resourceRequest"));
            case HOST -> LoadRoot.resolved(Objects.requireNonNull(this.resolver, "resolver"), this.name);
        };
    }

    /**
     * Returns the original path spelling or normalized memory name.
     *
     * @return the content-free source name
     */
    @NotNull
    @Override
    public String name() {
        return this.name;
    }

    /**
     * Returns source kind and a bounded, single-line name without content.
     *
     * @return a bounded content-free summary
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniSource[" + this.kind.label + ' ' + Bounded.tail(Bounded.oneLine(this.name)) + ']';
    }
}
