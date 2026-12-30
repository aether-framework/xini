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

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URISyntaxException;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Objects;

/**
 * Resolves and reads resources below one class-path prefix without listing or scanning.
 *
 * <p>Lexical containment is checked before a canonical identity is constructed. Directory-shaped class-loader answers
 * are refused for both exploded directories and archives. A name that an exploded directory accepts only because the
 * file system ignores case does not exist, exactly as in an archive.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ClasspathSource implements RawSource {

    /**
     * Normalized member-root path without leading or trailing slash.
     */
    @NotNull
    private final String rootPath;

    /**
     * Resource access strategy supplied by the host.
     */
    @NotNull
    private final Access access;

    /**
     * Decoder applied after byte transport.
     */
    @NotNull
    private final SourceLoader decoder;

    /**
     * Byte-preserving loader with the same finite limit.
     */
    @NotNull
    private final SourceLoader transport;

    /**
     * Creates a source rooted at the package of an anchor class or interface.
     *
     * @param anchor the class whose resource access is used
     * @param decoder the file decoder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the anchor is primitive or an array
     */
    public ClasspathSource(@NotNull final Class<?> anchor, @NotNull final SourceLoader decoder) {
        Objects.requireNonNull(anchor, "anchor");
        if (anchor.isPrimitive() || anchor.isArray()) {
            throw new IllegalArgumentException("the anchor must be a class or interface: " + anchor.getName());
        }
        this.rootPath = anchor.getPackageName().replace('.', '/');
        this.access = new ClassAccess(anchor);
        this.decoder = Objects.requireNonNull(decoder, "decoder");
        this.transport = ByteTransport.loaderFor(this.decoder);
    }

    /**
     * Creates a source rooted below a class loader's prefix.
     *
     * @param loader the explicit resource loader
     * @param prefix the slash-separated member prefix
     * @param decoder the file decoder
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the prefix is malformed
     */
    public ClasspathSource(@NotNull final ClassLoader loader,
                           @NotNull final String prefix,
                           @NotNull final SourceLoader decoder) {
        this.rootPath = normalizePrefix(Objects.requireNonNull(prefix, "prefix"));
        this.access = new LoaderAccess(Objects.requireNonNull(loader, "loader"));
        this.decoder = Objects.requireNonNull(decoder, "decoder");
        this.transport = ByteTransport.loaderFor(this.decoder);
    }

    /**
     * Normalizes and validates one member prefix.
     *
     * @param prefix the supplied prefix
     * @return the normalized root, possibly empty
     * @throws IllegalArgumentException if a forbidden segment or character occurs
     */
    @NotNull
    private static String normalizePrefix(@NotNull final String prefix) {
        String normalized = prefix;
        if (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        if (normalized.endsWith("/") && !normalized.isEmpty()) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        final String reason;
        if (normalized.indexOf('\0') >= 0) {
            reason = "prefix contains a NUL character";
        } else if (normalized.indexOf('\\') >= 0) {
            reason = "prefix contains a backslash";
        } else {
            String found = null;
            if (!normalized.isEmpty()) {
                for (final String segment : LexicalPath.segments(normalized)) {
                    if (segment.isEmpty()) {
                        found = "empty path segment";
                        break;
                    }
                    if (".".equals(segment) || "..".equals(segment)) {
                        found = "prefix contains a '" + segment + "' segment";
                        break;
                    }
                }
            }
            reason = found;
        }
        if (reason != null) {
            throw new IllegalArgumentException("invalid class-path prefix: " + reason);
        }
        return normalized;
    }

    /**
     * Returns the class-path origin.
     *
     * @return {@link OriginKind#CLASSPATH}
     */
    @NotNull
    @Override
    public OriginKind origin() {
        return OriginKind.CLASSPATH;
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
     * Reports that class-path names never denote file-system locations.
     *
     * @return {@code false}
     */
    @Override
    public boolean answersAbsolute() {
        return false;
    }

    /**
     * Reports whether an identity lies under this member root.
     *
     * @param resource the identity to classify
     * @return {@code true} for an identity below the exact prefix
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @Override
    public boolean owns(@NotNull final ResourceId resource) {
        Objects.requireNonNull(resource, "resource");
        if (!"classpath".equals(resource.scheme())) {
            return false;
        }
        final String rest = rest(resource);
        return this.rootPath.isEmpty() ? rest.startsWith("/") : rest.startsWith("/" + this.rootPath + "/");
    }

    /**
     * Reports whether this member has the file an identity names.
     *
     * <p>Two loaders can share one prefix, so the prefix alone does not say which of them a file came from. Only the
     * member whose loader has the file holds it; the identity of a file no loader of the chain has, such as one a host
     * resolver hands out, is held by no class-path member.
     *
     * @param resource the identity to classify
     * @return {@code true} for an identity below the prefix whose file this member's loader has
     * @throws NullPointerException if {@code resource} is {@code null}
     * @since 0.2.0
     */
    @Override
    public boolean holds(@NotNull final ResourceId resource) {
        if (!this.owns(resource)) {
            return false;
        }
        final String path = this.pathBelowRoot(resource);
        return isValidPath(path) && this.exists(path);
    }

    /**
     * Resolves a lexical request below this member's root.
     *
     * @param request the request spelling
     * @param base an owned containing resource, or {@code null}
     * @return the resolution result; a malformed owned base is denied before any loader access
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @NotNull
    @Override
    public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
        Objects.requireNonNull(request, "request");
        if (base != null && !isValidPath(this.pathBelowRoot(base))) {
            return new ResourceLookup.Denied("base path leaves the class-path root");
        }
        final List<String> directory = base == null ? List.of() : directoryOf(pathBelowRoot(base));
        final LexicalPath lexical = LexicalPath.resolve(directory, request);
        return switch (lexical.outcome()) {
            case EMPTY -> new ResourceLookup.Invalid("empty request");
            case NUL -> new ResourceLookup.Invalid("request contains a NUL character");
            case BACKSLASH -> new ResourceLookup.Invalid("request contains a backslash; use '/' as the separator");
            case EMPTY_SEGMENT -> new ResourceLookup.Invalid("empty path segment");
            case ABSOLUTE, NO_NAME -> new ResourceLookup.NotFound(List.of());
            case ESCAPES -> base == null
                    ? new ResourceLookup.NotFound(List.of())
                    : new ResourceLookup.Denied("path leaves the class-path root");
            case OK -> {
                final ResourceId resource = this.id(lexical.path());
                yield this.exists(lexical.path())
                        ? new ResourceLookup.Found(resource)
                        : new ResourceLookup.NotFound(List.of(resource.canonical()));
            }
        };
    }

    /**
     * Tests existence while refusing directories and names that differ from the stored name by case.
     *
     * @param path the normalized path below the member root
     * @return {@code true} for a non-directory resource that can be opened
     */
    private boolean exists(@NotNull final String path) {
        final String name = this.fullName(path);
        final URL url = this.access.locate(name);
        if (isSpecial(url)) {
            // found, so that reading it gives the reason
            return !isMiscased(name, url);
        }
        final InputStream stream = this.access.open(name);
        if (stream == null) {
            return false;
        }
        try {
            stream.close();
        } catch (final IOException ignored) {
            // Existence does not depend on close success; a real read reports it.
        }
        return !this.isDirectory(name, url) && !isMiscased(name, url);
    }

    /**
     * Reports whether a resource is stored under a name that differs from the requested one by case.
     *
     * <p>An exploded directory on a file system that ignores case answers names an archive does not. Refusing them
     * gives both class-path shapes the same content. Such a directory keeps the requested spelling in the location, so
     * only a name that the location repeats unchanged is compared with the stored one. A loader may map a correct name
     * to a directory of another spelling, and a location whose stored names are unknown decides nothing.
     *
     * @param name the full class-path name
     * @param url the location of the resource, or {@code null}
     * @return {@code true} when the stored name differs by case
     */
    private static boolean isMiscased(@NotNull final String name, @Nullable final URL url) {
        final Path path = filePath(url);
        if (path == null) {
            return false;
        }
        final List<String> requested = LexicalPath.segments(name);
        final List<String> stored = StoredNames.tail(path, requested.size(), Cancellation.NONE);
        if (stored == null) {
            return false;
        }
        final int above = path.getNameCount() - stored.size();
        for (int index = 0; index < stored.size(); index++) {
            final String segment = requested.get(index);
            if (segment.equals(path.getName(above + index).toString())
                    && SpellingVerdict.ofPath(segment, stored.get(index)) == SpellingVerdict.CASE) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports a location that is a named pipe, a socket or a device of the file system, which is never opened.
     *
     * <p>An entry of an archive is none of these: it is read out of the archive.
     *
     * @param url the location of a resource, or {@code null}
     * @return {@code true} for a special file
     * @since 0.2.0
     */
    private static boolean isSpecial(@Nullable final URL url) {
        final Path path = filePath(url);
        if (path == null) {
            return false;
        }
        try {
            return Files.readAttributes(path, BasicFileAttributes.class).isOther();
        } catch (final IOException ignored) {
            // The loader answers for a location whose attributes cannot be read.
            return false;
        }
    }

    /**
     * Converts a file location to a path.
     *
     * @param url the location of a resource, or {@code null}
     * @return the path, or {@code null} for another protocol and for a URL that cannot become a path
     */
    @Nullable
    private static Path filePath(@Nullable final URL url) {
        if (url == null || !"file".equals(url.getProtocol())) {
            return null;
        }
        try {
            return Path.of(url.toURI());
        } catch (final URISyntaxException | IllegalArgumentException | FileSystemNotFoundException ignored) {
            // An unusual file URL has no path; callers fall back to the answers of the loader.
            return null;
        }
    }

    /**
     * Detects directory resources for exploded and archived class paths.
     *
     * @param name the full class-path name
     * @param url the location of the resource, or {@code null}
     * @return {@code true} when the loader answer is a directory
     */
    private boolean isDirectory(@NotNull final String name, @Nullable final URL url) {
        final Path path = filePath(url);
        if (path != null) {
            return Files.isDirectory(path);
        }
        final InputStream directory = this.access.open(name + "/");
        if (directory == null) {
            return false;
        }
        try {
            directory.close();
        } catch (final IOException ignored) {
            // The existence of the directory-shaped answer is sufficient.
        }
        return true;
    }

    /**
     * Reads a non-directory resource under the member root.
     *
     * @param resource the canonical identity
     * @param cancellation the cooperative token
     * @return exact bytes or an I/O-category problem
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
            return failed(resource, "not a class-path resource of this resolver: " + resource.canonical());
        }
        final String path = this.pathBelowRoot(resource);
        if (!isValidPath(path)) {
            return failed(resource, "no such resource");
        }
        final String name = this.fullName(path);
        final URL url = this.access.locate(name);
        if (isSpecial(url)) {
            return failed(resource, "not a regular file");
        }
        final InputStream opened = this.access.open(name);
        if (opened == null || this.isDirectory(name, url)) {
            if (opened != null) {
                try {
                    opened.close();
                } catch (final IOException ignored) {
                    // Absence remains the primary problem for a directory-shaped answer.
                }
            }
            return failed(resource, "no such resource");
        }
        try (InputStream stream = opened) {
            final PollingInputStream polling = new PollingInputStream(stream, cancellation);
            return ByteTransport.read(this.transport, resource.canonical(), polling);
        } catch (final IOException exception) {
            final String message = exception.getMessage();
            final String detail = exception.getClass().getSimpleName()
                    + (message == null || message.isEmpty() ? "" : ": " + message);
            return failed(resource, detail);
        }
    }

    /**
     * Checks that a canonical relative path contains only ordinary non-empty segments.
     *
     * @param path the path to validate
     * @return {@code true} when every segment names content
     */
    private static boolean isValidPath(@NotNull final String path) {
        if (path.isEmpty()) {
            return false;
        }
        for (final String segment : LexicalPath.segments(path)) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns a full class-path name for a path below the member root.
     *
     * @param path the normalized path below the root
     * @return the loader-facing name
     */
    @NotNull
    private String fullName(@NotNull final String path) {
        return this.rootPath.isEmpty() ? path : this.rootPath + "/" + path;
    }

    /**
     * Creates the hierarchical identity of a member-relative path.
     *
     * @param path the normalized path below the root
     * @return the canonical identity
     */
    @NotNull
    private ResourceId id(@NotNull final String path) {
        return ResourceId.parse("classpath:/" + this.fullName(path));
    }

    /**
     * Extracts the canonical remainder after the scheme delimiter.
     *
     * @param resource the identity
     * @return the scheme-specific remainder
     */
    @NotNull
    private static String rest(@NotNull final ResourceId resource) {
        return resource.canonical().substring(resource.scheme().length() + 1);
    }

    /**
     * Extracts the member-relative path of an owned identity.
     *
     * @param resource the owned identity
     * @return the path below the member root
     */
    @NotNull
    private String pathBelowRoot(@NotNull final ResourceId resource) {
        final String absolute = rest(resource).substring(1);
        return this.rootPath.isEmpty() ? absolute : absolute.substring(this.rootPath.length() + 1);
    }

    /**
     * Returns parent-directory segments for a member-relative file path.
     *
     * @param path the containing file path
     * @return its parent segments
     */
    @NotNull
    private static List<String> directoryOf(@NotNull final String path) {
        final int slash = path.lastIndexOf('/');
        return slash < 0 ? List.of() : LexicalPath.segments(path.substring(0, slash));
    }

    /**
     * Creates a stable I/O-category failure.
     *
     * @param resource the attempted identity
     * @param detail the stable detail
     * @return a failed raw read
     */
    @NotNull
    private static RawRead failed(@NotNull final ResourceId resource, @NotNull final String detail) {
        return RawRead.failed(new LoadProblem(resource.canonical(), LoadProblem.Kind.IO, -1, detail));
    }

    /**
     * Abstracts resource access by a class or explicit loader.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface Access {

        /**
         * Opens a resource by its full class-path name.
         *
         * @param name the slash-separated name
         * @return a stream, or {@code null} when absent
         */
        @Nullable
        InputStream open(@NotNull final String name);

        /**
         * Locates a resource by its full class-path name.
         *
         * @param name the slash-separated name
         * @return the URL, or {@code null} when unavailable
         */
        @Nullable
        URL locate(@NotNull final String name);
    }

    /**
     * Accesses resources through a class so named-module visibility remains the host's decision.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ClassAccess implements Access {

        /**
         * Host-supplied anchor.
         */
        @NotNull
        private final Class<?> anchor;

        /**
         * Stores the anchor.
         *
         * @param anchor the host class or interface
         */
        private ClassAccess(@NotNull final Class<?> anchor) {
            this.anchor = anchor;
        }

        /**
         * Opens an absolute resource through the anchor.
         *
         * @param name the full class-path name
         * @return a stream, or {@code null}
         */
        @Nullable
        @Override
        public InputStream open(@NotNull final String name) {
            return this.anchor.getResourceAsStream("/" + name);
        }

        /**
         * Locates an absolute resource through the anchor.
         *
         * @param name the full class-path name
         * @return the URL, or {@code null}
         */
        @Nullable
        @Override
        public URL locate(@NotNull final String name) {
            return this.anchor.getResource("/" + name);
        }
    }

    /**
     * Accesses resources through an explicit host class loader.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LoaderAccess implements Access {

        /**
         * Explicit resource loader.
         */
        @NotNull
        private final ClassLoader loader;

        /**
         * Stores the loader.
         *
         * @param loader the host loader
         */
        private LoaderAccess(@NotNull final ClassLoader loader) {
            this.loader = loader;
        }

        /**
         * Opens a resource by exact normalized name.
         *
         * @param name the full class-path name
         * @return a stream, or {@code null}
         */
        @Nullable
        @Override
        public InputStream open(@NotNull final String name) {
            return this.loader.getResourceAsStream(name);
        }

        /**
         * Locates a resource by exact normalized name.
         *
         * @param name the full class-path name
         * @return the URL, or {@code null}
         */
        @Nullable
        @Override
        public URL locate(@NotNull final String name) {
            return this.loader.getResource(name);
        }
    }
}
