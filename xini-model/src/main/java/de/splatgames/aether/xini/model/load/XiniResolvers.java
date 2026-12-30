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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.BomPolicy;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.load.MalformedInputPolicy;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourcePolicy;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.load.internal.ChainResolver;
import de.splatgames.aether.xini.model.load.internal.ClasspathSource;
import de.splatgames.aether.xini.model.load.internal.FileDecoder;
import de.splatgames.aether.xini.model.load.internal.FileSystemSource;
import de.splatgames.aether.xini.model.load.internal.IncludePathScanner;
import de.splatgames.aether.xini.model.load.internal.LoadSession;
import de.splatgames.aether.xini.model.load.internal.MemorySource;
import de.splatgames.aether.xini.model.load.internal.SourceResolver;
import de.splatgames.aether.xini.model.source.FileRead;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Creates XINI resolvers and the single resource snapshot used by one load.
 *
 * <p>File-system members retain the framework's root jail and link policy while capturing raw bytes. Memory members
 * accept bytes rather than pre-decoded strings. Class-path members stay below an explicit package or prefix, never list
 * or scan, and never answer absolute requests. A chain asks every member in configured order for a request without an
 * including file and stops on the first found or denied answer. A relative include is resolved only by the member that
 * holds the including file; see {@link #chain(List)}.
 *
 * <h2>Include requests</h2>
 * {@link #checkIncludePath(String)} validates decoded include text before resolution. Callers pass only an accepted
 * normal form and the including resource to the load snapshot. A request with an including resource is refused when it
 * is malformed or not already in normal form. Absolute requests skip class-path and in-memory members. A drive request
 * on a file system without drives is denied with {@code "drive letters exist only on Windows file systems"}; a rooted
 * request from a non-file resource on a system with drives is denied with {@code "this path names no drive"}; and a
 * chain without a granted file-system root or host resolver answers {@code "no file-system root is granted"}. A root
 * file is resolved with a {@code null} base and is exempt because its spelling belongs to the host platform.
 *
 * <h2>Snapshot contract</h2>
 * {@link #snapshot(ResourceResolver)} wraps the resolver in a first-wins session before applying the framework memo.
 * The decoded text and {@link FileRead} therefore always come from the same physical read, including under concurrent
 * access. A missing, unreadable, oversized or malformed resource is returned as {@link FileRead.Failed}; cancellation
 * propagates.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=resolveAndRead :
 * final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, 1_048_576L);
 * final ResourceResolver files = XiniResolvers.memory(Map.of(
 *         "app.xini", "#xini 1\n[server]\nport = 8080\n".getBytes(StandardCharsets.UTF_8)), decoder);
 * final ResourceSnapshot snapshot = XiniResolvers.snapshot(XiniResolvers.chain(List.of(files)));
 * final ResourceLookup lookup = snapshot.resolve("app.xini", null);
 * if (lookup instanceof final ResourceLookup.Found found) {
 *     final FileRead read = XiniResolvers.read(snapshot, found.resource());
 *     return switch (read) {
 *         case FileRead.Loaded loaded -> loaded.image().contentHash().hex();
 *         case FileRead.Failed failed -> failed.problem().detail();
 *     };
 * }
 * return "not found";
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The factory is stateless. Every returned resolver is immutable and thread-safe provided that a function supplied to
 * {@link #memory(Function, SourceLoader)} and every host resolver obeys its thread-safety contract. Snapshots are
 * thread-safe. Every byte source is bounded by its decoder's finite byte limit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FileRead
 */
@ApiStatus.Experimental
public final class XiniResolvers {

    /**
     * Scheme used by XINI class-path identities.
     */
    public static final String CLASSPATH_SCHEME = "classpath";

    /**
     * Scheme used by XINI in-memory identities.
     */
    public static final String MEMORY_SCHEME = "mem";

    /**
     * Prevents construction of the static factory container.
     *
     * @throws AssertionError always
     */
    private XiniResolvers() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks and normalizes one decoded include-path literal without accessing a resolver.
     *
     * <p>The length check bounds validation to {@link IncludePathCheck#MAX_LENGTH} UTF-16 units. Every non-null string,
     * including text with lone surrogates, produces an accepted or rejected value and never a malformed-input
     * exception. The result is independent of the host operating system.
     *
     * @param written the exact path text after string-literal decoding
     * @return the accepted normal form or first rejection
     * @throws NullPointerException if {@code written} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static IncludePathCheck checkIncludePath(@NotNull final String written) {
        return IncludePathScanner.scan(Objects.requireNonNull(written, "written"));
    }

    /**
     * Creates XINI's strict, mark-detecting decoder with a finite encoded-byte limit.
     *
     * <p>This limit bounds the read and is independent of {@link LoadLimits#maxFileBytes()}, which is checked on the
     * bytes already read. Give both the same value.
     *
     * @param charset the charset used when no byte-order mark selects one
     * @param maxBytes the maximum encoded bytes, including a mark, in {@code [0, 2147483639]}
     * @return a new immutable source loader
     * @throws NullPointerException if {@code charset} is {@code null}
     * @throws IllegalArgumentException if {@code maxBytes} is outside the documented range
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static SourceLoader decoder(@NotNull final Charset charset,
                                       @Range(from = 0, to = 2_147_483_639L) final long maxBytes) {
        Objects.requireNonNull(charset, "charset");
        return SourceLoader.strict()
                .withCharset(charset)
                .withBomPolicy(BomPolicy.DETECT)
                .withMalformedInput(MalformedInputPolicy.REPORT)
                .withMaxBytes(maxBytes);
    }

    /**
     * Creates a raw-byte-capturing file-system resolver.
     *
     * <p>The supplied roots and symbolic-link policy are enforced by the framework resolver. Listing and environment
     * grants are intentionally ignored. A policy with no roots denies every request. Callers resolve the root file's
     * real path and grant its real parent directory before starting a load.
     *
     * @param policy the roots, symbolic-link handling and decoder
     * @return a new immutable resolver
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ResourceResolver fileSystem(@NotNull final ResourcePolicy policy) {
        return fileSystem(policy, Map.of());
    }

    /**
     * Creates a raw-byte-capturing file-system resolver that also accepts other spellings of its roots.
     *
     * <p>A policy grants the real path of a directory only. A host can name the same directory through a symbolic
     * link, or through a short name on Windows. An absolute request below such a spelling is resolved below the real
     * path. The policy still decides about every file, so a spelling that leads outside its roots is denied.
     *
     * @param policy the roots, symbolic-link handling and decoder
     * @param spellings the real path by each other absolute normalized spelling of a granted directory
     * @return a new immutable resolver
     * @throws NullPointerException if an argument, a key or a value is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static ResourceResolver fileSystem(@NotNull final ResourcePolicy policy,
                                              @NotNull final Map<Path, Path> spellings) {
        return new SourceResolver(new FileSystemSource(
                Objects.requireNonNull(policy, "policy"), Objects.requireNonNull(spellings, "spellings")));
    }

    /**
     * Creates a class-path resolver rooted at an anchor's package.
     *
     * <p>A name is found only in its stored case, also in an exploded directory on a file system that ignores case, so
     * a directory and an archive answer alike.
     *
     * @param anchor the class or interface through which resources are accessed
     * @param decoder the decoder and byte limit
     * @return a new immutable resolver
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code anchor} is primitive or an array
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static ResourceResolver classpath(@NotNull final Class<?> anchor,
                                             @NotNull final SourceLoader decoder) {
        return new SourceResolver(new ClasspathSource(anchor, decoder));
    }

    /**
     * Creates a class-path resolver rooted at an explicit loader prefix.
     *
     * <p>One leading and one trailing slash are removed. Empty, dot and parent segments, backslashes and NUL characters
     * are rejected. An empty prefix means the loader root.
     *
     * <p>A name is found only in its stored case, also in an exploded directory on a file system that ignores case, so
     * a directory and an archive answer alike.
     *
     * @param loader the explicit class loader
     * @param prefix the slash-separated member root
     * @param decoder the decoder and byte limit
     * @return a new immutable resolver
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code prefix} is malformed
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static ResourceResolver classpath(@NotNull final ClassLoader loader,
                                             @NotNull final String prefix,
                                             @NotNull final SourceLoader decoder) {
        return new SourceResolver(new ClasspathSource(loader, prefix, decoder));
    }

    /**
     * Creates a resolver over an immutable copied set of in-memory files.
     *
     * <p>Names use slash separators; one leading slash is ignored. Empty, dot and parent segments, backslashes and NUL
     * characters are rejected. Arrays and the map are copied before the method returns.
     *
     * @param files normalized names mapped to exact encoded bytes
     * @param decoder the decoder and byte limit
     * @return a new immutable resolver
     * @throws NullPointerException if an argument, key or value is {@code null}
     * @throws IllegalArgumentException if a name is invalid or duplicates another normalized name
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static ResourceResolver memory(@NotNull final Map<String, byte[]> files,
                                          @NotNull final SourceLoader decoder) {
        Objects.requireNonNull(decoder, "decoder");
        return new SourceResolver(new MemorySource(MemorySource.ofMap(files), decoder));
    }

    /**
     * Creates a resolver for one file that has no place of its own, such as configuration text a host holds.
     *
     * <p>The file's identity is {@code mem:/} followed by the name, and a request without an including file finds it
     * under its name. The member answers no include. In a {@link #chain(List) chain} the relative includes of this
     * file are resolved, relative to the directory of the name, by the one include member of the chain: the one memory
     * member, class-path member or host resolver besides the file-system members, which never answer them. With
     * several such members each of these includes is denied, so even an {@code #include?} is reported rather than
     * skipped; the host then loads the file from the member it belongs to. Two standalone members of one chain never
     * reach each other's file, and neither counts as an include member. The name follows the rules of
     * {@link #memory(Map, SourceLoader)} and the array is copied before the method returns.
     *
     * @param name the normalized file name
     * @param bytes the exact encoded bytes
     * @param decoder the decoder and byte limit
     * @return a new immutable resolver
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the name is invalid
     * @since 0.2.0
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static ResourceResolver standalone(@NotNull final String name, @NotNull final byte[] bytes,
                                              @NotNull final SourceLoader decoder) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(decoder, "decoder");
        return new SourceResolver(new MemorySource(MemorySource.ofMap(Map.of(name, bytes)), decoder, true));
    }

    /**
     * Creates a resolver over a live in-memory byte supplier.
     *
     * <p>The function receives a normalized name without a leading slash and returns current bytes or {@code null}. It
     * may be called from any thread and must be thread-safe. A returned array is read synchronously and is neither
     * changed nor retained beyond that read. Function exceptions propagate. A snapshot fixes the first observed bytes.
     *
     * @param files the live byte supplier
     * @param decoder the decoder and byte limit
     * @return a new immutable resolver
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static ResourceResolver memory(
            @NotNull final Function<? super String, byte @Nullable []> files,
            @NotNull final SourceLoader decoder) {
        Objects.requireNonNull(files, "files");
        Objects.requireNonNull(decoder, "decoder");
        return new SourceResolver(new MemorySource(files, decoder));
    }

    /**
     * Combines resolver members in precedence order.
     *
     * <p>A request without an including file, the root of a load, is asked of the members in order; the first found
     * or denied answer wins and absences are collected. The chain remembers which member resolved each file and reads
     * the file from that member only. A relative include is resolved only by the member that supplied the including
     * file: a file-system file's include is looked up on disk, a memory file's in its own set, a class-path file's
     * through its own loader below its own prefix. For a file the chain did not resolve itself, the owner is the first
     * XINI member that actually has it: a class-path member whose loader has the resource, a file-system member whose
     * granted root contains the path, a memory member whose set has the name. When the owner does not have the
     * include, the include is absent, so an {@code #include?} is skipped and an {@code #include} is reported as
     * missing; no later member answers in its place. The includes of a file that no XINI member has, whatever the
     * scheme of its identity, are asked of the host resolvers in order. The relative includes of a
     * {@link #standalone(String, byte[], SourceLoader) standalone} file follow the one-member rule described there.
     * Absolute requests are asked of every member that can name a file-system location.
     *
     * <p>When a second member resolves an identity that another member already supplied in the same chain, the lookup
     * is denied rather than reading either file, because one identity names one file in a load. A chain built here and
     * used outside {@link #snapshot(ResourceResolver)} keeps remembering across lookups; each snapshot starts with a
     * fresh record.
     *
     * <p>A host that wants one include to come from several places supplies one host resolver that implements that
     * search for the identities it hands out.
     *
     * <p>Nested XINI chains are flattened in place. An empty list returns the shared deny-all resolver and one member
     * is returned unchanged. A resource snapshot cannot be embedded because one load owns exactly one outer snapshot.
     *
     * @param members the resolver members in precedence order
     * @return the deny-all resolver, the single member, or a new flat chain
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException if a member is a resource snapshot
     */
    @NotNull
    @Contract(pure = true)
    public static ResourceResolver chain(@NotNull final List<? extends ResourceResolver> members) {
        Objects.requireNonNull(members, "members");
        final List<ResourceResolver> flattened = new ArrayList<>();
        for (final ResourceResolver member : members) {
            Objects.requireNonNull(member, "member");
            if (member instanceof ResourceSnapshot) {
                throw new IllegalArgumentException("a snapshot cannot be a member of a chain");
            }
            if (member instanceof final ChainResolver chain) {
                flattened.addAll(chain.members());
            } else {
                flattened.add(member);
            }
        }
        return switch (flattened.size()) {
            case 0 -> ResourceResolvers.denyAll();
            case 1 -> flattened.getFirst();
            default -> new ChainResolver(flattened);
        };
    }

    /**
     * Creates the single memoizing resource snapshot for one load.
     *
     * <p>Resolution and loading are supported. Listing and environment access remain denied by the load-session
     * delegate. The returned value is a plain framework snapshot, so all include processing can reuse it directly.
     *
     * @param resolver the complete resolver chain
     * @return a new independent snapshot
     * @throws NullPointerException if {@code resolver} is {@code null}
     * @throws IllegalArgumentException if {@code resolver} is already a snapshot
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ResourceSnapshot snapshot(@NotNull final ResourceResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        if (resolver instanceof ResourceSnapshot) {
            throw new IllegalArgumentException("the resolver is already a snapshot; one load uses one snapshot");
        }
        return ResourceResolvers.snapshot(new LoadSession(resolver));
    }

    /**
     * Reads one file through a load snapshot and returns its image or problem.
     *
     * <p>A snapshot made by {@link #snapshot(ResourceResolver)} returns the identical first-wins result on repeated
     * calls. A framework snapshot made elsewhere yields an image with
     * {@link de.splatgames.aether.xini.model.source.OriginKind#HOST} origin for loaded text and an unknown charset for
     * failures.
     *
     * @param snapshot the one snapshot of the load
     * @param resource the canonical identity to read
     * @param cancellation the cooperative token
     * @return the non-null file-read result
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Blocking
    public static FileRead read(@NotNull final ResourceSnapshot snapshot,
                                @NotNull final ResourceId resource,
                                @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(cancellation, "cancellation");
        final LoadResult result = snapshot.load(resource, cancellation);
        if (snapshot.delegate() instanceof final LoadSession session) {
            final FileRead stored = session.readOf(resource, result);
            if (stored != null) {
                return stored;
            }
        }
        return FileDecoder.derived(resource, result).read();
    }

    /**
     * Reads one file without a cancellable host token.
     *
     * @param snapshot the one snapshot of the load
     * @param resource the canonical identity to read
     * @return the non-null file-read result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Blocking
    public static FileRead read(@NotNull final ResourceSnapshot snapshot, @NotNull final ResourceId resource) {
        return read(snapshot, resource, Cancellation.NONE);
    }
}
