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
import de.splatgames.aether.nodes.source.resource.ResourcePolicy;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.xini.model.source.OriginKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Uses the framework file-system sandbox to obtain exact bytes.
 *
 * <p>A byte-preserving transport policy retains roots and symbolic-link handling. Listing and environment grants are
 * deliberately omitted because file loading never uses either capability.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class FileSystemSource implements RawSource {

    /**
     * Decoder applied after the sandboxed byte transport.
     */
    @NotNull
    private final SourceLoader decoder;

    /**
     * Framework resolver enforcing roots and link policy.
     */
    @NotNull
    private final ResourceResolver resolver;

    /**
     * Whether the sandbox grants at least one file-system root.
     */
    private final boolean absolute;

    /**
     * The allowed roots, in the order the load named them.
     */
    @NotNull
    private final List<Path> roots;

    /**
     * The real path of each directory that the host named by another spelling.
     */
    @NotNull
    private final Map<Path, Path> spellings;

    /**
     * Rebuilds a policy whose roots are named by their real paths only.
     *
     * @param policy the host's roots, links and decoder policy
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    public FileSystemSource(@NotNull final ResourcePolicy policy) {
        this(policy, Map.of());
    }

    /**
     * Rebuilds a policy around a byte-preserving transport loader.
     *
     * @param policy the host's roots, links and decoder policy
     * @param spellings real path by absolute normalized spelling of a granted directory
     * @throws NullPointerException if an argument is {@code null}
     */
    public FileSystemSource(@NotNull final ResourcePolicy policy, @NotNull final Map<Path, Path> spellings) {
        Objects.requireNonNull(policy, "policy");
        this.spellings = Map.copyOf(Objects.requireNonNull(spellings, "spellings"));
        this.decoder = policy.loader();
        this.absolute = !policy.roots().isEmpty();
        this.roots = List.copyOf(policy.roots());
        ResourcePolicy.Builder builder = ResourcePolicy.builder()
                .symlinks(policy.symlinks())
                .loader(ByteTransport.loaderFor(this.decoder));
        for (final Path root : policy.roots()) {
            builder = builder.allowRoot(root);
        }
        this.resolver = ResourceResolvers.fileSystem(builder.build());
    }

    /**
     * Returns the file-system origin.
     *
     * @return {@link OriginKind#FILE}
     */
    @NotNull
    @Override
    public OriginKind origin() {
        return OriginKind.FILE;
    }

    /**
     * Returns the decoder from the host policy.
     *
     * @return the decoder
     */
    @NotNull
    @Override
    public SourceLoader decoder() {
        return this.decoder;
    }

    /**
     * Reports whether at least one root can contain an absolute request.
     *
     * @return {@code true} when the policy grants a root
     */
    @Override
    public boolean answersAbsolute() {
        return this.absolute;
    }

    /**
     * Reports whether an identity uses the file scheme.
     *
     * @param resource the identity to classify
     * @return {@code true} for a file identity
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @Override
    public boolean owns(@NotNull final ResourceId resource) {
        Objects.requireNonNull(resource, "resource");
        return "file".equals(resource.scheme());
    }

    /**
     * Reports whether an identity names a file below one of the granted roots.
     *
     * <p>Every {@code file:} identity has this scheme, also one a host resolver hands out, so the scheme alone does not
     * make a file this member's. A file below a granted root is; a path outside them is this member's only when the
     * sandbox admits it, as it admits the target of a permitted link. A member without roots holds every file identity.
     *
     * @param resource the identity to classify
     * @return {@code true} for a file identity this member's sandbox grants
     * @throws NullPointerException if {@code resource} is {@code null}
     * @since 0.2.0
     */
    @Override
    public boolean holds(@NotNull final ResourceId resource) {
        if (!this.owns(resource)) {
            return false;
        }
        if (this.roots.isEmpty()) {
            return true;
        }
        final Path path = resource.toPath();
        if (path != null && this.roots.stream().anyMatch(path::startsWith)) {
            return true;
        }
        return this.resolver.resolve(resource.canonical(), null) instanceof ResourceLookup.Found;
    }

    /**
     * Delegates sandboxed resolution.
     *
     * <p>An absolute request below a spelling of a granted directory is passed on below the real path of that
     * directory. The sandbox alone decides about the result, so a spelling never widens what it grants.
     *
     * @param request the request spelling
     * @param base an owned file identity, or {@code null}
     * @return the framework resolution result
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @NotNull
    @Override
    public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
        return this.resolver.resolve(this.real(Objects.requireNonNull(request, "request")), base);
    }

    /**
     * Replaces the spelling of a granted directory at the start of an absolute request by its real path.
     *
     * <p>The longest matching spelling wins. A request that already lies below a granted root stays as written.
     *
     * @param request the request spelling
     * @return the request below the real path, or {@code request} itself when no spelling applies
     */
    @NotNull
    private String real(@NotNull final String request) {
        if (this.spellings.isEmpty()) {
            return request;
        }
        final Path path;
        try {
            path = Path.of(request);
        } catch (final InvalidPathException _) {
            return request;
        }
        if (!path.isAbsolute() || this.roots.stream().anyMatch(path::startsWith)) {
            return request;
        }
        Path spelling = null;
        for (final Path candidate : this.spellings.keySet()) {
            if (path.startsWith(candidate)
                    && (spelling == null || candidate.getNameCount() > spelling.getNameCount())) {
                spelling = candidate;
            }
        }
        return spelling == null ? request : this.spellings.get(spelling).resolve(spelling.relativize(path)).toString();
    }

    /**
     * Loads exact bytes through the sandbox and its bounded cancellation stream.
     *
     * <p>A resource that exists and is no regular file is refused before it is opened: opening a named pipe without a
     * writer blocks in the operating system, where no cancellation reaches the read.
     *
     * @param resource the canonical file identity
     * @param cancellation the cooperative token
     * @return exact bytes or the framework problem
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public RawRead read(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final RawRead special = this.special(resource);
        final RawRead read = special != null ? special : ByteTransport.of(this.resolver.load(resource, cancellation));
        return read.renamed(displayName(read.name(), this.roots));
    }

    /**
     * Refuses a resource inside the sandbox that is no regular file, without opening it.
     *
     * <p>The sandbox is asked before the refusal, so nothing is learned about a path outside the granted roots. The
     * check and the later open are two steps; a file that is replaced between them is not covered.
     *
     * @param resource the canonical file identity
     * @return the refusal, or {@code null} when the sandbox has to read or refuse the resource itself
     * @since 0.2.0
     */
    @Nullable
    private RawRead special(@NotNull final ResourceId resource) {
        final Path path = resource.toPath();
        if (path == null || !this.owns(resource)) {
            return null;
        }
        final BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(path, BasicFileAttributes.class);
        } catch (final IOException _) {
            // The sandbox gives the reason for a file whose attributes cannot be read.
            return null;
        }
        if (attributes.isRegularFile()
                || !(this.resolver.resolve(resource.canonical(), null) instanceof ResourceLookup.Found)) {
            return null;
        }
        return RawRead.failed(new LoadProblem(path.toString(), LoadProblem.Kind.IO, -1,
                attributes.isDirectory() ? "is a directory" : "not a regular file"));
    }

    /**
     * Returns the name a file is shown by in every message and location of a load.
     *
     * <p>A file below the first root is named by its path relative to that root, so the root file of a load is named
     * by its own file name and no directory above the root is revealed. A file below a later root is named
     * {@code [root N]/relative}, where {@code N} is the one-based position of that root, which cannot be mistaken for
     * a path below the first root. The separator is always {@code /}. A name that lies below no root, or that is no
     * path, is reduced to its last segment. Two files of one load never share a name: the relative path is unique
     * below one root and the prefix tells the roots apart.
     *
     * @param name the name the transport gave the file, normally an absolute path
     * @param roots the allowed roots in load order
     * @return the display name
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static String displayName(@NotNull final String name, @NotNull final List<Path> roots) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(roots, "roots");
        final Path path;
        try {
            path = Path.of(name).normalize();
        } catch (final InvalidPathException _) {
            return name;
        }
        if (!path.isAbsolute()) {
            return name;
        }
        for (int index = 0; index < roots.size(); index++) {
            final Path root = roots.get(index).normalize();
            if (path.startsWith(root) && !path.equals(root)) {
                final String relative = root.relativize(path).toString().replace('\\', '/');
                return index == 0 ? relative : "[root " + (index + 1) + "]/" + relative;
            }
        }
        final Path last = path.getFileName();
        return last == null ? name : last.toString();
    }
}
