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
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourcePolicy;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.resource.SymlinkPolicy;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.source.FileRead;
import de.splatgames.aether.xini.model.source.OriginKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies resolver-chain precedence and failure handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniResolversChainTest {

    /**
     * Temporary fixture parent.
     */
    @TempDir
    @NotNull
    private Path temporary;

    @Test
    @DisplayName("empty single nested null and snapshot members follow construction contracts")
    void constructionContracts() {
        final ResourceResolver one = XiniResolvers.memory(Map.of("a", new byte[0]), decoder());
        final ResourceResolver two = new FakeResolver(new ResourceLookup.NotFound(List.of("two")), loaded("two"));
        final ResourceResolver nested = XiniResolvers.chain(List.of(one, two));
        final ResourceResolver flat = XiniResolvers.chain(List.of(nested, new FakeResolver(
                new ResourceLookup.NotFound(List.of("three")), loaded("three"))));

        assertAll(
                () -> assertThat(XiniResolvers.chain(List.of())).isSameAs(ResourceResolvers.denyAll()),
                () -> assertThat(XiniResolvers.chain(List.of(one))).isSameAs(one),
                () -> assertThat(flat.toString()).isEqualTo("ChainResolver[3 members]"),
                () -> assertThatThrownBy(() -> XiniResolvers.chain(java.util.Arrays.asList(one, null)))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> XiniResolvers.chain(List.of(ResourceResolvers.snapshot(one))))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("the owner resolves first and denial ends search")
    void ownerFirstAndDenialEndsSearch() {
        final ResourceResolver memory = XiniResolvers.memory(Map.of("a.xini", new byte[0]), decoder());
        final AtomicInteger laterCalls = new AtomicInteger();
        final FakeResolver later = new FakeResolver(new ResourceLookup.Found(ResourceId.parse("host:/escape")),
                loaded("host"), laterCalls);
        final ResourceResolver chain = XiniResolvers.chain(List.of(later, memory));
        final ResourceLookup result = chain.resolve("..", ResourceId.parse("mem:/a.xini"));

        assertAll(
                () -> assertThat(result).isEqualTo(new ResourceLookup.Denied("path leaves the in-memory files")),
                () -> assertThat(laterCalls).hasValue(0));
    }

    @Test
    @DisplayName("not-found candidates aggregate in visit order and outrank invalid outcomes")
    void aggregatesCandidates() {
        final FakeResolver first = new FakeResolver(new ResourceLookup.NotFound(List.of("a", "b")), loaded("a"));
        final FakeResolver invalid = new FakeResolver(new ResourceLookup.Invalid("bad"), loaded("bad"));
        final FakeResolver last = new FakeResolver(new ResourceLookup.NotFound(List.of("c")), loaded("c"));
        final ResourceResolver chain = XiniResolvers.chain(List.of(first, invalid, last));

        assertThat(chain.resolve("x", null)).isEqualTo(new ResourceLookup.NotFound(List.of("a", "b", "c")));
        assertThat(XiniResolvers.chain(List.of(invalid, new FakeResolver(new ResourceLookup.Invalid("later"),
                loaded("later")))).resolve("x", null)).isEqualTo(new ResourceLookup.Invalid("bad"));
    }

    @Test
    @DisplayName("configured order selects the first found resolver")
    void configuredOrderWins() {
        final ResourceResolver memory = XiniResolvers.memory(Map.of("same.xini", new byte[]{'m'}), decoder());
        final FakeResolver host = new FakeResolver(new ResourceLookup.Found(ResourceId.parse("host:/same.xini")),
                loaded("h"));
        final ResourceLookup.Found found = (ResourceLookup.Found) XiniResolvers.chain(List.of(memory, host))
                .resolve("same.xini", null);

        assertThat(found.resource().canonical()).isEqualTo("mem:/same.xini");
    }

    @Test
    @DisplayName("an owning XINI member supplies content before a preceding host member")
    void owningXiniMemberPrecedesHostLoading() {
        final ResourceId identity = ResourceId.parse("mem:/app.xini");
        final FakeResolver host = new FakeResolver(new ResourceLookup.Found(identity), loaded("overlay"));
        final ResourceResolver memory = XiniResolvers.memory(
                Map.of("app.xini", "disk".getBytes(StandardCharsets.UTF_8)), decoder());
        final ResourceResolver chain = XiniResolvers.chain(List.of(host, memory));
        final ResourceLookup.Found found = (ResourceLookup.Found) chain.resolve("app.xini", null);
        final FileRead.Loaded read = (FileRead.Loaded) XiniResolvers.read(XiniResolvers.snapshot(chain),
                found.resource());

        assertAll(
                () -> assertThat(found.resource()).isEqualTo(identity),
                () -> assertThat(read.image().origin()).isEqualTo(OriginKind.MEMORY),
                () -> assertThat(read.image().text().asString()).isEqualTo("disk"));
    }

    @Test
    @DisplayName("I/O absence falls through to a host but malformed content does not")
    void loadFailureSelection() {
        final ResourceResolver missing = XiniResolvers.memory(name -> null, decoder());
        final AtomicInteger hostLoads = new AtomicInteger();
        final FakeResolver host = new FakeResolver(new ResourceLookup.NotFound(List.of()), loaded("host"), hostLoads);
        final ResourceResolver fallback = XiniResolvers.chain(List.of(missing, host));
        final FileRead.Loaded hostRead = (FileRead.Loaded) XiniResolvers.read(XiniResolvers.snapshot(fallback),
                ResourceId.parse("mem:/missing.xini"));

        final ResourceResolver malformed = XiniResolvers.memory(Map.of("bad", new byte[]{(byte) 0xFF}), decoder());
        final AtomicInteger blockedLoads = new AtomicInteger();
        final ResourceResolver stopping = XiniResolvers.chain(List.of(malformed,
                new FakeResolver(new ResourceLookup.NotFound(List.of()), loaded("unused"), blockedLoads)));
        final FileRead.Failed failed = (FileRead.Failed) XiniResolvers.read(XiniResolvers.snapshot(stopping),
                ResourceId.parse("mem:/bad"));

        assertAll(
                () -> assertThat(hostRead.image().origin()).isEqualTo(OriginKind.HOST),
                () -> assertThat(hostLoads).hasValue(1),
                () -> assertThat(failed.problem().kind()).isEqualTo(LoadProblem.Kind.MALFORMED_INPUT),
                () -> assertThat(blockedLoads).hasValue(0));
    }

    @Test
    @DisplayName("a missing relative include of a file is not answered by a later member")
    void fileIncluderDoesNotReachLaterMembers() throws IOException {
        final Path root = Files.createDirectories(this.temporary.resolve("root")).toRealPath();
        final Path includer = Files.writeString(root.resolve("main.xini"), "main");
        final Path classes = Files.createDirectories(this.temporary.resolve("classes/cfg"));
        Files.writeString(classes.resolve("other.xini"), "defaults");
        final ResourceResolver fileSystem = fileSystem(root);
        final ResourceResolver memory = XiniResolvers.memory(Map.of("other.xini", new byte[]{'m'}), decoder());
        try (URLClassLoader loader = new URLClassLoader(new URL[]{this.temporary.resolve("classes").toUri().toURL()},
                null)) {
            final ResourceResolver classpath = XiniResolvers.classpath(loader, "cfg", decoder());
            final ResourceResolver chain = XiniResolvers.chain(List.of(fileSystem, memory, classpath));
            final ResourceId base = ((ResourceLookup.Found) fileSystem.resolve(includer.toString(), null)).resource();

            assertThat(chain.resolve("other.xini", base)).isEqualTo(
                    new ResourceLookup.NotFound(List.of(ResourceId.file(root.resolve("other.xini")).canonical())));
        }
    }

    @Test
    @DisplayName("a file of one memory set resolves its includes in that set only")
    void memorySetIncluderStaysInItsSet() {
        final ResourceResolver first = XiniResolvers.memory(Map.of("a.xini", new byte[]{'a'}), decoder());
        final ResourceResolver second = XiniResolvers.memory(
                Map.of("b.xini", new byte[]{'b'}, "c.xini", new byte[]{'c'}), decoder());
        final ResourceResolver chain = XiniResolvers.chain(List.of(first, second));

        assertAll(
                () -> assertThat(chain.resolve("c.xini", ResourceId.parse("mem:/b.xini")))
                        .isEqualTo(new ResourceLookup.Found(ResourceId.parse("mem:/c.xini"))),
                () -> assertThat(chain.resolve("a.xini", ResourceId.parse("mem:/b.xini")))
                        .isEqualTo(new ResourceLookup.NotFound(List.of("mem:/a.xini"))),
                () -> assertThat(chain.resolve("b.xini", ResourceId.parse("mem:/a.xini")))
                        .isEqualTo(new ResourceLookup.NotFound(List.of("mem:/b.xini"))));
    }

    @Test
    @DisplayName("a base no XINI member holds is resolved by the host members only")
    void foreignBaseAsksHostMembersOnly() {
        final ResourceResolver memory = XiniResolvers.memory(Map.of("y.xini", new byte[]{'y'}), decoder());
        final FakeResolver host = new FakeResolver(new ResourceLookup.NotFound(List.of("host:/y.xini")),
                loaded("unused"));
        final ResourceResolver chain = XiniResolvers.chain(List.of(memory, host));

        assertThat(chain.resolve("y.xini", ResourceId.parse("host:/x.xini")))
                .isEqualTo(new ResourceLookup.NotFound(List.of("host:/y.xini")));
    }

    @Test
    @DisplayName("text takes its includes from the one include member; the disk and other text do not count")
    void standaloneIncluderUsesItsOnePlace() throws IOException {
        final Path root = Files.createDirectories(this.temporary.resolve("disk")).toRealPath();
        Files.writeString(root.resolve("db.xini"), "disk");
        final ResourceResolver text = XiniResolvers.standalone("root.xini", new byte[]{'r'}, decoder());
        final ResourceResolver other = XiniResolvers.standalone("other.xini", new byte[]{'o'}, decoder());
        final ResourceResolver set = XiniResolvers.memory(Map.of("db.xini", new byte[]{'d'}), decoder());
        final ResourceResolver chain = XiniResolvers.chain(List.of(text, other, fileSystem(root), set));
        final ResourceId base = ResourceId.parse("mem:/root.xini");

        assertAll(
                () -> assertThat(chain.resolve("root.xini", null)).isEqualTo(new ResourceLookup.Found(base)),
                () -> assertThat(chain.resolve("db.xini", base))
                        .isEqualTo(new ResourceLookup.Found(ResourceId.parse("mem:/db.xini"))),
                () -> assertThat(chain.resolve("nothere.xini", base))
                        .isEqualTo(new ResourceLookup.NotFound(List.of("mem:/nothere.xini"))),
                () -> assertThat(chain.resolve("other.xini", base))
                        .isEqualTo(new ResourceLookup.NotFound(List.of("mem:/other.xini"))),
                () -> assertThat(chain.resolve("extra.xini", ResourceId.parse("mem:/db.xini")))
                        .isEqualTo(new ResourceLookup.NotFound(List.of("mem:/extra.xini"))));
    }

    @Test
    @DisplayName("text with several include members refuses its includes and asks none of them")
    void standaloneIncluderWithSeveralPlacesIsRefused() {
        final ResourceResolver text = XiniResolvers.standalone("root.xini", new byte[]{'r'}, decoder());
        final ResourceResolver set = XiniResolvers.memory(Map.of("db.xini", new byte[]{'d'}), decoder());
        final AtomicInteger hostCalls = new AtomicInteger();
        final FakeResolver host = new FakeResolver(new ResourceLookup.Found(ResourceId.parse("host:/db.xini")),
                loaded("host"), hostCalls);
        final ResourceResolver chain = XiniResolvers.chain(List.of(text, set, host));
        final ResourceLookup lookup = chain.resolve("db.xini", ResourceId.parse("mem:/root.xini"));

        assertAll(
                () -> assertThat(lookup).isEqualTo(new ResourceLookup.Denied(
                        "the root has no place of its own and the loader has several places for its includes")),
                () -> assertThat(hostCalls).hasValue(0));
    }

    @Test
    @DisplayName("two class loaders below one prefix: the loader that has the includer answers its includes")
    void classLoadersSharingOnePrefixKeepTheirFiles() throws IOException {
        final Path empty = Files.createDirectories(this.temporary.resolve("first/p/sub"));
        final Path full = Files.createDirectories(this.temporary.resolve("second/p"));
        Files.writeString(full.resolve("x.xini"), "x");
        Files.writeString(full.resolve("y.xini"), "y");
        final Path nested = Files.createDirectories(this.temporary.resolve("third/p/sub"));
        Files.writeString(nested.resolve("z.xini"), "z");
        Files.writeString(nested.resolve("w.xini"), "w");
        try (URLClassLoader first = loader(this.temporary.resolve("first"));
             URLClassLoader second = loader(this.temporary.resolve("second"));
             URLClassLoader third = loader(this.temporary.resolve("third"))) {
            final ResourceResolver chain = XiniResolvers.chain(List.of(
                    XiniResolvers.classpath(first, "p", decoder()),
                    XiniResolvers.classpath(second, "p", decoder()),
                    XiniResolvers.classpath(third, "p/sub", decoder())));
            final ResourceSnapshot snapshot = XiniResolvers.snapshot(chain);
            final ResourceId x = ResourceId.parse("classpath:/p/x.xini");
            final ResourceId y = ResourceId.parse("classpath:/p/y.xini");
            final ResourceId z = ResourceId.parse("classpath:/p/sub/z.xini");

            assertAll(
                    () -> assertThat(empty).isDirectory(),
                    () -> assertThat(chain.resolve("y.xini", x)).isEqualTo(new ResourceLookup.Found(y)),
                    () -> assertThat(chain.resolve("w.xini", z))
                            .isEqualTo(new ResourceLookup.Found(ResourceId.parse("classpath:/p/sub/w.xini"))),
                    () -> assertThat(snapshot.resolve("x.xini", null)).isEqualTo(new ResourceLookup.Found(x)),
                    () -> assertThat(snapshot.resolve("y.xini", x)).isEqualTo(new ResourceLookup.Found(y)),
                    () -> assertThat(((FileRead.Loaded) XiniResolvers.read(snapshot, y)).image().text().asString())
                            .isEqualTo("y"));
        }
    }

    @Test
    @DisplayName("a host that hands out file and class-path identities answers their includes")
    void hostIdentitiesInXiniSchemesReachTheHost() throws IOException {
        final Path root = Files.createDirectories(this.temporary.resolve("granted")).toRealPath();
        final Path outside = Files.writeString(this.temporary.resolve("hosted.xini"), "hosted");
        Files.createDirectories(this.temporary.resolve("classes/p"));
        try (URLClassLoader classes = loader(this.temporary.resolve("classes"))) {
            final AtomicInteger hostCalls = new AtomicInteger();
            final ResourceId answer = ResourceId.parse("host:/next.xini");
            final ResourceResolver chain = XiniResolvers.chain(List.of(fileSystem(root),
                    XiniResolvers.classpath(classes, "p", decoder()),
                    new FakeResolver(new ResourceLookup.Found(answer), loaded("host"), hostCalls)));

            assertAll(
                    () -> assertThat(chain.resolve("next.xini", ResourceId.file(outside)))
                            .isEqualTo(new ResourceLookup.Found(answer)),
                    () -> assertThat(chain.resolve("next.xini", ResourceId.parse("classpath:/p/hosted.xini")))
                            .isEqualTo(new ResourceLookup.Found(answer)),
                    () -> assertThat(hostCalls).hasValue(2));
        }
    }

    @Test
    @DisplayName("a file is read from the memory set that resolved it, not from an earlier set of the same name")
    void fileIsReadFromTheMemberThatResolvedIt() {
        final ResourceResolver first = XiniResolvers.memory(
                Map.of("a.xini", "FROM-M1".getBytes(StandardCharsets.UTF_8)), decoder());
        final ResourceResolver second = XiniResolvers.memory(Map.of(
                "a.xini", "FROM-M2".getBytes(StandardCharsets.UTF_8),
                "c.xini", "c".getBytes(StandardCharsets.UTF_8)), decoder());
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(XiniResolvers.chain(List.of(first, second)));
        final ResourceId c = ResourceId.parse("mem:/c.xini");
        final ResourceId a = ResourceId.parse("mem:/a.xini");

        assertAll(
                () -> assertThat(snapshot.resolve("c.xini", null)).isEqualTo(new ResourceLookup.Found(c)),
                () -> assertThat(snapshot.resolve("a.xini", c)).isEqualTo(new ResourceLookup.Found(a)),
                () -> assertThat(((FileRead.Loaded) XiniResolvers.read(snapshot, a)).image().text().asString())
                        .isEqualTo("FROM-M2"));
    }

    @Test
    @DisplayName("a second member that answers an identity another member supplied is refused")
    void secondMemberOfOneIdentityIsRefused() {
        final ResourceResolver text = XiniResolvers.standalone("root.xini", new byte[]{'R'}, decoder());
        final ResourceResolver set = XiniResolvers.memory(Map.of(
                "root.xini", "M3ROOT".getBytes(StandardCharsets.UTF_8),
                "sub.xini", "s".getBytes(StandardCharsets.UTF_8)), decoder());
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(XiniResolvers.chain(List.of(text, set)));
        final ResourceId root = ResourceId.parse("mem:/root.xini");
        final ResourceId sub = ResourceId.parse("mem:/sub.xini");

        assertAll(
                () -> assertThat(snapshot.resolve("root.xini", null)).isEqualTo(new ResourceLookup.Found(root)),
                () -> assertThat(snapshot.resolve("sub.xini", root)).isEqualTo(new ResourceLookup.Found(sub)),
                () -> assertThat(snapshot.resolve("root.xini", sub)).isEqualTo(new ResourceLookup.Denied(
                        "another member of the loader already supplies a file of this name")),
                () -> assertThat(((FileRead.Loaded) XiniResolvers.read(snapshot, root)).image().text().asString())
                        .isEqualTo("R"));
    }

    @Test
    @DisplayName("a miscased class-path name lets the chain ask its next member")
    void miscasedClasspathNameContinuesChain() throws IOException {
        final Path root = Files.createDirectories(this.temporary.resolve("folding")).toRealPath();
        Files.createDirectories(root.resolve("cfg"));
        Files.writeString(root.resolve("cfg/base.xini"), "base");
        final ClassLoader loader = new ClassLoader(null) {

            /**
             * Opens the one resource in any case.
             *
             * @param name requested name
             * @return empty stream, or {@code null} for another name
             */
            @Nullable
            @Override
            public InputStream getResourceAsStream(@NotNull final String name) {
                return name.equalsIgnoreCase("cfg/base.xini") ? new ByteArrayInputStream(new byte[0]) : null;
            }

            /**
             * Locates the one resource in any case and keeps the spelling of the request.
             *
             * @param name requested name
             * @return location, or {@code null} for another name
             */
            @Nullable
            @Override
            public URL getResource(@NotNull final String name) {
                try {
                    return name.equalsIgnoreCase("cfg/base.xini") ? root.resolve(name).toUri().toURL() : null;
                } catch (final IOException exception) {
                    throw new AssertionError(exception);
                }
            }
        };
        final ResourceResolver chain = XiniResolvers.chain(List.of(
                XiniResolvers.classpath(loader, "cfg", decoder()),
                XiniResolvers.memory(Map.of("Base.xini", new byte[0]), decoder())));

        assertAll(
                () -> assertThat(chain.resolve("base.xini", null)).isEqualTo(
                        new ResourceLookup.Found(ResourceId.parse("classpath:/cfg/base.xini"))),
                () -> assertThat(chain.resolve("Base.xini", null)).isEqualTo(
                        new ResourceLookup.Found(ResourceId.parse("mem:/Base.xini"))));
    }

    @Test
    @DisplayName("a file-system denial ends chain resolution before an in-memory fallback")
    void fileSystemDenialEndsSearch() throws IOException {
        final Path root = Files.createDirectories(this.temporary.resolve("root")).toRealPath();
        final Path outside = Files.writeString(this.temporary.resolve("etc-passwd"), "outside");
        final ResourceResolver chain = XiniResolvers.chain(List.of(fileSystem(root),
                XiniResolvers.memory(Map.of("etc-passwd", "memory".getBytes(StandardCharsets.UTF_8)), decoder())));

        assertThat(chain.resolve(outside.toString(), null)).isInstanceOf(ResourceLookup.Denied.class);
    }

    @Test
    @DisplayName("a class-path includer delegates absolute requests to the file system")
    void classpathIncluderDelegatesAbsoluteRequestsToFileSystem() throws IOException {
        final Path root = Files.createDirectories(this.temporary.resolve("root")).toRealPath();
        final Path inside = Files.writeString(root.resolve("top.xini"), "top");
        final Path outside = Files.writeString(this.temporary.resolve("outside.xini"), "outside");
        final Path classes = Files.createDirectories(this.temporary.resolve("classes/cfg"));
        Files.writeString(classes.resolve("base.xini"), "base");
        final ResourceResolver fileSystem = fileSystem(root);
        try (URLClassLoader loader = new URLClassLoader(new URL[]{this.temporary.resolve("classes").toUri().toURL()},
                null)) {
            final ResourceResolver classpath = XiniResolvers.classpath(loader, "cfg", decoder());
            final ResourceResolver chain = XiniResolvers.chain(List.of(fileSystem, classpath));
            final ResourceId base = ResourceId.parse("classpath:/cfg/base.xini");

            assertAll(
                    () -> assertThat(chain.resolve(inside.toString(), base)).isInstanceOf(ResourceLookup.Found.class),
                    () -> assertThat(chain.resolve(outside.toString(), base))
                            .isInstanceOf(ResourceLookup.Denied.class));
        }
    }

    @Test
    @DisplayName("a memory includer that is missing its include asks neither the file system nor a host")
    void memoryIncluderStaysInItsMember() throws IOException {
        final Path root = Files.createDirectories(this.temporary.resolve("root")).toRealPath();
        final ResourceResolver chain = XiniResolvers.chain(List.of(fileSystem(root),
                XiniResolvers.memory(Map.of("base.xini", new byte[0]), decoder()), new FakeResolver(
                        new ResourceLookup.NotFound(List.of("classpath:/cfg/nothere.xini")), loaded("unused"))));

        assertThat(chain.resolve("nothere.xini", ResourceId.parse("mem:/base.xini"))).isEqualTo(
                new ResourceLookup.NotFound(List.of("mem:/nothere.xini")));
    }

    @Test
    @DisplayName("a host loads a file identity outside the file-system roots")
    void hostLoadsFileIdentityOutsideRoots() throws IOException {
        final Path root = Files.createDirectories(this.temporary.resolve("root")).toRealPath();
        final Path outside = Files.writeString(this.temporary.resolve("outside.xini"), "outside");
        final ResourceResolver chain = XiniResolvers.chain(List.of(fileSystem(root),
                new FakeResolver(new ResourceLookup.NotFound(List.of()), loaded("host"))));
        final FileRead.Loaded read = (FileRead.Loaded) XiniResolvers.read(XiniResolvers.snapshot(chain),
                ResourceId.file(outside));

        assertAll(
                () -> assertThat(read.image().origin()).isEqualTo(OriginKind.HOST),
                () -> assertThat(read.image().text().asString()).isEqualTo("host"));
    }

    /**
     * Creates a file-system resolver with one granted real root.
     *
     * @param root the granted root
     * @return the configured resolver
     */
    @NotNull
    private static ResourceResolver fileSystem(@NotNull final Path root) {
        return XiniResolvers.fileSystem(ResourcePolicy.builder()
                .allowRoot(root)
                .symlinks(SymlinkPolicy.FOLLOW_WITHIN_ROOTS)
                .loader(decoder())
                .build());
    }

    /**
     * Creates a class loader over one directory and no parent.
     *
     * @param directory the class-path directory
     * @return the loader, which the caller closes
     * @throws IOException if the directory has no URL
     */
    @NotNull
    private static URLClassLoader loader(@NotNull final Path directory) throws IOException {
        return new URLClassLoader(new URL[]{directory.toUri().toURL()}, null);
    }

    /**
     * Creates a small UTF-8 decoder.
     *
     * @return the decoder
     */
    @NotNull
    private static de.splatgames.aether.nodes.source.load.SourceLoader decoder() {
        return XiniResolvers.decoder(StandardCharsets.UTF_8, 64);
    }

    /**
     * Creates a host-loaded text result.
     *
     * @param text the text
     * @return the loaded result
     */
    @NotNull
    private static LoadResult loaded(@NotNull final String text) {
        return new LoadResult.Loaded(SourceText.of("host", text), StandardCharsets.UTF_8, false);
    }

    /**
     * Provides deterministic host resolution and loading answers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FakeResolver implements ResourceResolver {

        /**
         * Resolution answer.
         */
        @NotNull
        private final ResourceLookup lookup;

        /**
         * Loading answer.
         */
        @NotNull
        private final LoadResult result;

        /**
         * Counter incremented for either operation.
         */
        @NotNull
        private final AtomicInteger calls;

        /**
         * Creates an uncounted fake.
         *
         * @param lookup the resolution result
         * @param result the loading result
         */
        private FakeResolver(@NotNull final ResourceLookup lookup, @NotNull final LoadResult result) {
            this(lookup, result, new AtomicInteger());
        }

        /**
         * Creates a counted fake.
         *
         * @param lookup the resolution result
         * @param result the loading result
         * @param calls the shared counter
         */
        private FakeResolver(@NotNull final ResourceLookup lookup,
                             @NotNull final LoadResult result,
                             @NotNull final AtomicInteger calls) {
            this.lookup = lookup;
            this.result = result;
            this.calls = calls;
        }

        /**
         * Returns the configured resolution result.
         *
         * @param request the ignored request
         * @param base the ignored base
         * @return the configured result
         */
        @NotNull
        @Override
        public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
            this.calls.incrementAndGet();
            return this.lookup;
        }

        /**
         * Returns the configured loading result.
         *
         * @param resource the ignored identity
         * @param cancellation the ignored token
         * @return the configured result
         */
        @NotNull
        @Override
        public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
            this.calls.incrementAndGet();
            return this.result;
        }
    }
}
