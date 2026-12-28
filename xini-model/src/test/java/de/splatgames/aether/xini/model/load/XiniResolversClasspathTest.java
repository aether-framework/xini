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

import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import java.util.concurrent.TimeUnit;
import java.time.Duration;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies class-path resolver containment, archive behavior and limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniResolversClasspathTest {

    /**
     * Temporary class-path fixture root.
     */
    @TempDir
    @NotNull
    private Path temporary;

    @Test
    @DisplayName("directory and jar loaders resolve normalized special names and refuse directories")
    void resolvesAcrossLoaderShapes() throws IOException {
        final Path directory = this.temporary.resolve("classes");
        Files.createDirectories(directory.resolve("cfg/sub"));
        Files.writeString(directory.resolve("cfg/a b#%.xini"), "value\r\n", StandardCharsets.UTF_8);
        Files.writeString(directory.resolve("cfg/sub/other.xini"), "other", StandardCharsets.UTF_8);
        final Path withDirectories = this.writeJar("with.jar", true);
        final Path withoutDirectories = this.writeJar("without.jar", false);

        for (final URL url : List.of(directory.toUri().toURL(), withDirectories.toUri().toURL(),
                withoutDirectories.toUri().toURL())) {
            try (URLClassLoader loader = new URLClassLoader(new URL[]{url}, null)) {
                final ResourceResolver resolver = XiniResolvers.classpath(loader, "/cfg/", decoder(64));
                final ResourceLookup.Found found = (ResourceLookup.Found) resolver.resolve("a b#%.xini", null);
                final ResourceLookup.Found normalized = (ResourceLookup.Found) resolver.resolve(
                        "./sub/../a b#%.xini", ResourceId.parse("classpath:/cfg/other.xini"));
                final FileRead.Loaded read = (FileRead.Loaded) XiniResolvers.read(
                        XiniResolvers.snapshot(resolver), found.resource());
                final FileRead directoryRead = XiniResolvers.read(XiniResolvers.snapshot(resolver),
                        ResourceId.parse("classpath:/cfg/sub"));

                assertAll(
                        () -> assertThat(found.resource().canonical()).isEqualTo("classpath:/cfg/a b#%.xini"),
                        () -> assertThat(normalized.resource()).isEqualTo(found.resource()),
                        () -> assertThat(read.image().origin()).isEqualTo(OriginKind.CLASSPATH),
                        () -> assertThat(read.image().text().asString()).isEqualTo("value\r\n"),
                        () -> assertThat(resolver.resolve("sub", null)).isInstanceOf(ResourceLookup.NotFound.class),
                        () -> assertThat(((FileRead.Failed) directoryRead).problem().detail())
                                .isEqualTo("no such resource"),
                        () -> assertThat(resolver.resolve("/cfg/a b#%.xini", null))
                                .isEqualTo(new ResourceLookup.NotFound(List.of())));
            }
        }
    }

    @Test
    @DisplayName("class-path transport preserves marks and reports malformed detected encodings")
    void markedAndMalformedResourcesUseByteTransport() throws IOException {
        final Path directory = this.temporary.resolve("classes");
        Files.createDirectories(directory.resolve("cfg"));
        Files.write(directory.resolve("cfg/marked.xini"), new byte[]{
                (byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'v', 'a', 'l', 'u', 'e'});
        Files.write(directory.resolve("cfg/malformed.xini"), new byte[]{
                (byte) 0xFF, (byte) 0xFE, 'a', 0, 'b'});
        try (URLClassLoader loader = new URLClassLoader(new URL[]{directory.toUri().toURL()}, null)) {
            final ResourceResolver resolver = XiniResolvers.classpath(loader, "cfg", decoder(16));
            final ResourceId marked = ((ResourceLookup.Found) resolver.resolve("marked.xini", null)).resource();
            final ResourceId malformed = ((ResourceLookup.Found) resolver.resolve("malformed.xini", null)).resource();
            final FileRead.Loaded loaded = (FileRead.Loaded) XiniResolvers.read(XiniResolvers.snapshot(resolver),
                    marked);
            final FileRead.Failed failed = (FileRead.Failed) XiniResolvers.read(XiniResolvers.snapshot(resolver),
                    malformed);

            assertAll(
                    () -> assertThat(loaded.image().bomLength()).isEqualTo(3),
                    () -> assertThat(loaded.image().mark()).containsExactly((byte) 0xEF, (byte) 0xBB, (byte) 0xBF),
                    () -> assertThat(loaded.image().isReproducible()).isTrue(),
                    () -> assertThat(failed.problem().kind()).isEqualTo(LoadProblem.Kind.MALFORMED_INPUT),
                    () -> assertThat(failed.problem().byteOffset()).isEqualTo(4),
                    () -> assertThat(failed.charset()).isEqualTo(StandardCharsets.UTF_16LE));
        }
    }

    @Test
    @DisplayName("relative requests cannot leave and return to the class-path member root")
    void relativeRequestStaysBelowRoot() throws IOException {
        final Path directory = this.temporary.resolve("classes");
        Files.createDirectories(directory.resolve("cfg"));
        Files.writeString(directory.resolve("cfg/a.xini"), "a", StandardCharsets.UTF_8);
        try (URLClassLoader loader = new URLClassLoader(new URL[]{directory.toUri().toURL()}, null)) {
            final ResourceResolver resolver = XiniResolvers.classpath(loader, "cfg", decoder(32));
            final ResourceId base = ResourceId.parse("classpath:/cfg/a.xini");

            assertAll(
                    () -> assertThat(resolver.resolve("../other/x.xini", base)).isEqualTo(
                            new ResourceLookup.Denied("path leaves the class-path root")),
                    () -> assertThat(resolver.resolve("../../../cfg/a.xini", base)).isEqualTo(
                            new ResourceLookup.Denied("path leaves the class-path root")),
                    () -> assertThat(resolver.resolve("../a.xini", null))
                            .isEqualTo(new ResourceLookup.NotFound(List.of())));
        }
    }

    @Test
    @DisplayName("a nested class-path root gives resources identities below that root")
    void nestedRoot() throws IOException {
        final Path directory = this.temporary.resolve("classes");
        Files.createDirectories(directory.resolve("cfg/nested"));
        Files.writeString(directory.resolve("cfg/nested/value.xini"), "nested");
        try (URLClassLoader loader = new URLClassLoader(new URL[]{directory.toUri().toURL()}, null)) {
            final ResourceResolver resolver = XiniResolvers.classpath(loader, "cfg/nested", decoder(16));
            final ResourceLookup.Found found = (ResourceLookup.Found) resolver.resolve("value.xini", null);

            assertAll(
                    () -> assertThat(found.resource()).isEqualTo(ResourceId.parse("classpath:/cfg/nested/value.xini")),
                    () -> assertThat(((FileRead.Loaded) XiniResolvers.read(XiniResolvers.snapshot(resolver),
                            found.resource())).image().text().asString()).isEqualTo("nested"));
        }
    }

    @Test
    @DisplayName("anchor form reads a resource next to its class and rejects non-class anchors")
    void anchorFormAndValidation() {
        final ResourceResolver resolver = XiniResolvers.classpath(XiniResolversClasspathTest.class, decoder(64));
        final ResourceLookup.Found found = (ResourceLookup.Found) resolver.resolve("classpath-fixture.xini", null);
        final FileRead.Loaded read = (FileRead.Loaded) XiniResolvers.read(
                XiniResolvers.snapshot(resolver), found.resource());

        assertAll(
                () -> assertThat(read.image().text().asString()).isEqualTo("anchor = true\n"),
                () -> assertThatThrownBy(() -> XiniResolvers.classpath(int.class, decoder(8)))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniResolvers.classpath(String[].class, decoder(8)))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("class-path prefixes validate separators and segments")
    void validatesPrefixes() {
        final ClassLoader loader = this.getClass().getClassLoader();
        assertAll(
                () -> assertThat(XiniResolvers.classpath(loader, "/cfg/", decoder(8))).isNotNull(),
                () -> assertThatThrownBy(() -> XiniResolvers.classpath(loader, "a//b", decoder(8)))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniResolvers.classpath(loader, "../x", decoder(8)))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniResolvers.classpath(loader, "a\\b", decoder(8)))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("class-path reads stop one byte beyond the configured limit")
    void readStopsOneByteBeyondLimit() {
        final CountingLoader loader = new CountingLoader();
        final ResourceResolver resolver = XiniResolvers.classpath(loader, "cfg", decoder(16));
        final ResourceId resource = ((ResourceLookup.Found) resolver.resolve("large.xini", null)).resource();
        final FileRead.Failed failed = (FileRead.Failed) XiniResolvers.read(
                XiniResolvers.snapshot(resolver), resource);

        assertAll(
                () -> assertThat(failed.problem().kind()).isEqualTo(LoadProblem.Kind.TOO_LARGE),
                () -> assertThat(failed.problem().byteOffset()).isEqualTo(16),
                () -> assertThat(loader.delivered).hasValueLessThanOrEqualTo(17));
    }

    @Test
    @DisplayName("an empty class-path resource loads at a zero-byte limit")
    void loadsAtExactLimit() {
        final ResourceResolver resolver = XiniResolvers.classpath(new AnyResourceLoader(), "cfg", decoder(0));
        final ResourceId resource = ((ResourceLookup.Found) resolver.resolve("empty.xini", null)).resource();

        assertThat(XiniResolvers.read(XiniResolvers.snapshot(resolver), resource)).isInstanceOf(FileRead.Loaded.class);
    }

    @Test
    @DisplayName("a non-empty class-path resource loads exactly at the byte limit")
    void loadsNonEmptyResourceAtExactLimit() {
        final ResourceResolver resolver = XiniResolvers.classpath(new ExactLimitLoader(), "cfg", decoder(3));
        final ResourceId resource = ((ResourceLookup.Found) resolver.resolve("exact.xini", null)).resource();

        assertThat(XiniResolvers.read(XiniResolvers.snapshot(resolver), resource)).isInstanceOf(FileRead.Loaded.class);
    }

    @Test
    @DisplayName("cancellation before a class-path read propagates without opening content")
    void cancelledBeforeRead() {
        final CountingLoader loader = new CountingLoader();
        final ResourceResolver resolver = XiniResolvers.classpath(loader, "cfg", decoder(16));
        assertThatThrownBy(() -> XiniResolvers.read(XiniResolvers.snapshot(resolver),
                ResourceId.parse("classpath:/cfg/large.xini"), () -> true)).isInstanceOf(CancelledException.class);
        assertThat(loader.delivered).hasValue(0);
    }

    @Test
    @DisplayName("cancellation during a class-path read stops the polling stream")
    void cancelledDuringRead() {
        final CountingLoader loader = new CountingLoader();
        final ResourceResolver resolver = XiniResolvers.classpath(loader, "cfg", decoder(10 * 1_048_576L));
        final ResourceId resource = ((ResourceLookup.Found) resolver.resolve("large.xini", null)).resource();

        assertAll(
                () -> assertThatThrownBy(() -> XiniResolvers.read(XiniResolvers.snapshot(resolver), resource,
                        () -> loader.delivered.get() >= 1_048_576)).isInstanceOf(CancelledException.class),
                () -> assertThat(loader.delivered.get()).isGreaterThanOrEqualTo(1_048_576));
    }

    @Test
    @DisplayName("an owned base with non-content segments is denied before class-path lookup")
    void rejectsMalformedOwnedBase() {
        final ResourceResolver resolver = XiniResolvers.classpath(new AnyResourceLoader(), "cfg", decoder(16));
        final ResourceId base = ResourceId.parse("classpath:/cfg/../other/x.xini");

        assertThat(resolver.resolve("secret.xini", base)).isEqualTo(
                new ResourceLookup.Denied("base path leaves the class-path root"));
    }

    @Test
    @DisplayName("an unusual file URL still uses a directory-shaped resource answer")
    void refusesDirectoryWhenFileUrlCannotBecomePath() {
        final ResourceResolver resolver = XiniResolvers.classpath(new UnusualFileUrlLoader(), "cfg", decoder(16));

        assertThat(resolver.resolve("dir", null)).isEqualTo(
                new ResourceLookup.NotFound(List.of("classpath:/cfg/dir")));
    }

    @Test
    @DisplayName("directory and jar loaders find a resource by its stored spelling only")
    void miscasedNamesAreAbsentAcrossLoaderShapes() throws IOException {
        final Path directory = this.temporary.resolve("classes");
        Files.createDirectories(directory.resolve("cfg/sub"));
        Files.writeString(directory.resolve("cfg/sub/other.xini"), "other", StandardCharsets.UTF_8);
        final Path jar = this.writeJar("case.jar", true);

        for (final URL url : List.of(directory.toUri().toURL(), jar.toUri().toURL())) {
            try (URLClassLoader loader = new URLClassLoader(new URL[]{url}, null)) {
                final ResourceResolver resolver = XiniResolvers.classpath(loader, "cfg", decoder(64));

                assertAll(
                        () -> assertThat(resolver.resolve("sub/other.xini", null)).isEqualTo(
                                new ResourceLookup.Found(ResourceId.parse("classpath:/cfg/sub/other.xini"))),
                        () -> assertThat(resolver.resolve("sub/Other.xini", null)).isEqualTo(
                                new ResourceLookup.NotFound(List.of("classpath:/cfg/sub/Other.xini"))),
                        () -> assertThat(resolver.resolve("Sub/other.xini", null)).isEqualTo(
                                new ResourceLookup.NotFound(List.of("classpath:/cfg/Sub/other.xini"))));
            }
        }
    }

    @Test
    @DisplayName("a loader that ignores case does not make a miscased name exist")
    void caseFoldingLoaderDoesNotFindMiscasedName() throws IOException {
        final CaseFoldingLoader loader = new CaseFoldingLoader(this.writeClassFile(), false);
        final ResourceResolver resolver = XiniResolvers.classpath(loader, "cfg", decoder(64));

        assertAll(
                () -> assertThat(resolver.resolve("base.xini", null)).isEqualTo(
                        new ResourceLookup.Found(ResourceId.parse("classpath:/cfg/base.xini"))),
                () -> assertThat(resolver.resolve("Base.xini", null)).isEqualTo(
                        new ResourceLookup.NotFound(List.of("classpath:/cfg/Base.xini"))));
    }

    @Test
    @DisplayName("a loader that maps a name to a directory of another case finds the exact name")
    void mappedDirectoryOfAnotherCase() throws IOException {
        final Path root = this.writeClassFile();
        final ClassLoader loader = new ClassLoader(null) {

            /**
             * Opens the one mapped resource.
             *
             * @param name requested name
             * @return content, or {@code null} for another name
             */
            @Nullable
            @Override
            public InputStream getResourceAsStream(@NotNull final String name) {
                return "CFG/base.xini".equals(name) ? new ByteArrayInputStream(new byte[]{'b'}) : null;
            }

            /**
             * Locates the one mapped resource below a directory with a name of its own.
             *
             * @param name requested name
             * @return stored location, or {@code null} for another name
             */
            @Nullable
            @Override
            public URL getResource(@NotNull final String name) {
                try {
                    return "CFG/base.xini".equals(name) ? root.resolve("cfg/base.xini").toUri().toURL() : null;
                } catch (final IOException exception) {
                    throw new AssertionError(exception);
                }
            }
        };

        assertThat(XiniResolvers.classpath(loader, "CFG", decoder(64)).resolve("base.xini", null)).isEqualTo(
                new ResourceLookup.Found(ResourceId.parse("classpath:/CFG/base.xini")));
    }

    @Test
    @DisplayName("a location without a real path keeps the answer of the loader")
    void locationWithoutRealPathCountsAsFound() throws IOException {
        final CaseFoldingLoader loader = new CaseFoldingLoader(this.writeClassFile(), true);
        final ResourceResolver resolver = XiniResolvers.classpath(loader, "cfg", decoder(64));

        assertThat(resolver.resolve("Base.xinix", null)).isEqualTo(
                new ResourceLookup.Found(ResourceId.parse("classpath:/cfg/Base.xinix")));
    }

    @Test
    @DisplayName("a regular resource is found although its file URL cannot become a path")
    void unusualFileUrlOfRegularResource() {
        final ResourceResolver resolver = XiniResolvers.classpath(new UnusualFileUrlLoader(), "cfg", decoder(16));

        assertThat(resolver.resolve("file.xini", null)).isEqualTo(
                new ResourceLookup.Found(ResourceId.parse("classpath:/cfg/file.xini")));
    }

    @Test
    @DisplayName("a snapshot asks the loader for the location of a resource once")
    void snapshotLocatesOnce() throws IOException {
        final CaseFoldingLoader loader = new CaseFoldingLoader(this.writeClassFile(), false);
        final ResourceResolver resolver = XiniResolvers.snapshot(
                XiniResolvers.classpath(loader, "cfg", decoder(64)));

        final ResourceLookup first = resolver.resolve("base.xini", null);
        final ResourceLookup second = resolver.resolve("base.xini", null);

        assertAll(
                () -> assertThat(second).isEqualTo(first),
                () -> assertThat(loader.located).hasValue(1));
    }

    /**
     * Writes the one file served by {@link CaseFoldingLoader}.
     *
     * @return the real class-path root
     * @throws IOException if writing fails
     */
    @NotNull
    private Path writeClassFile() throws IOException {
        final Path root = Files.createDirectories(this.temporary.resolve("folding")).toRealPath();
        Files.createDirectories(root.resolve("cfg"));
        Files.writeString(root.resolve("cfg/base.xini"), "base", StandardCharsets.UTF_8);
        return root;
    }

    /**
     * Writes a jar carrying the same content as the exploded fixture.
     *
     * @param name the jar file name
     * @param directories whether explicit directory entries are included
     * @return the jar path
     * @throws IOException if writing fails
     */
    @NotNull
    private Path writeJar(@NotNull final String name, final boolean directories) throws IOException {
        final Path jar = this.temporary.resolve(name);
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            if (directories) {
                out.putNextEntry(new JarEntry("cfg/"));
                out.closeEntry();
                out.putNextEntry(new JarEntry("cfg/sub/"));
                out.closeEntry();
            }
            put(out, "cfg/a b#%.xini", "value\r\n".getBytes(StandardCharsets.UTF_8));
            put(out, "cfg/sub/other.xini", "other".getBytes(StandardCharsets.UTF_8));
        }
        return jar;
    }

    /**
     * Writes one complete jar entry.
     *
     * @param out the archive stream
     * @param name the entry name
     * @param bytes the entry bytes
     * @throws IOException if writing fails
     */
    private static void put(@NotNull final JarOutputStream out,
                            @NotNull final String name,
                            @NotNull final byte[] bytes) throws IOException {
        out.putNextEntry(new JarEntry(name));
        out.write(bytes);
        out.closeEntry();
    }

    /**
     * Creates a UTF-8 decoder with one finite limit.
     *
     * @param limit the byte limit
     * @return the decoder
     */
    @NotNull
    private static SourceLoader decoder(final long limit) {
        return XiniResolvers.decoder(StandardCharsets.UTF_8, limit);
    }

    /**
     * Provides one three-byte resource for an exact-limit test.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ExactLimitLoader extends ClassLoader {

        /**
         * Creates an isolated loader.
         */
        private ExactLimitLoader() {
            super(null);
        }

        /**
         * Opens the exact-limit resource.
         *
         * @param name the requested class-path name
         * @return three bytes for the configured resource, or {@code null}
         */
        @Nullable
        @Override
        public InputStream getResourceAsStream(@NotNull final String name) {
            return "cfg/exact.xini".equals(name) ? new ByteArrayInputStream(new byte[]{'a', 'b', 'c'}) : null;
        }
    }

    /**
     * Answers every regular class-path name with an empty resource.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class AnyResourceLoader extends ClassLoader {

        /**
         * Creates an isolated loader.
         */
        private AnyResourceLoader() {
            super(null);
        }

        /**
         * Opens every non-directory name.
         *
         * @param name the requested class-path name
         * @return an empty stream, or {@code null} for a directory-shaped name
         */
        @Nullable
        @Override
        public InputStream getResourceAsStream(@NotNull final String name) {
            return name.endsWith("/") ? null : new ByteArrayInputStream(new byte[0]);
        }
    }

    /**
     * Returns an unusable file URL and a directory-shaped stream response.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class UnusualFileUrlLoader extends ClassLoader {

        /**
         * Creates an isolated loader.
         */
        private UnusualFileUrlLoader() {
            super(null);
        }

        /**
         * Opens the directory name, its directory-shaped form and one regular file.
         *
         * @param name the requested class-path name
         * @return an empty stream for the three supported names
         */
        @Nullable
        @Override
        public InputStream getResourceAsStream(@NotNull final String name) {
            return "cfg/dir".equals(name) || "cfg/dir/".equals(name) || "cfg/file.xini".equals(name)
                    ? new ByteArrayInputStream(new byte[0]) : null;
        }

        /**
         * Locates the directory and the file with a URL that cannot become a path.
         *
         * @param name the requested class-path name
         * @return an unusual file URL for the two supported names, or {@code null}
         */
        @Nullable
        @Override
        public URL getResource(@NotNull final String name) {
            if (!"cfg/dir".equals(name) && !"cfg/file.xini".equals(name)) {
                return null;
            }
            try {
                return new URL("file:/cfg/a b");
            } catch (final IOException exception) {
                throw new AssertionError(exception);
            }
        }
    }

    /**
     * Serves one stored file like a directory on a file system that ignores case.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CaseFoldingLoader extends ClassLoader {

        /**
         * Number of location requests.
         */
        @NotNull
        private final AtomicInteger located = new AtomicInteger();

        /**
         * Real class-path root with {@code cfg/base.xini}.
         */
        @NotNull
        private final Path root;

        /**
         * Whether the served name is stored nowhere below the root.
         */
        private final boolean vanished;

        /**
         * Creates an isolated loader.
         *
         * @param root the real class-path root
         * @param vanished whether the served name is stored nowhere
         */
        private CaseFoldingLoader(@NotNull final Path root, final boolean vanished) {
            super(null);
            this.root = root;
            this.vanished = vanished;
        }

        /**
         * Opens the file in any case.
         *
         * @param name the requested class-path name
         * @return the content, or {@code null} for another name
         */
        @Nullable
        @Override
        public InputStream getResourceAsStream(@NotNull final String name) {
            return this.answers(name) ? new ByteArrayInputStream(new byte[]{'b'}) : null;
        }

        /**
         * Locates the file in any case and keeps the spelling of the request, as a directory on Windows does.
         *
         * @param name the requested class-path name
         * @return a file URL, or {@code null} for another name
         */
        @Nullable
        @Override
        public URL getResource(@NotNull final String name) {
            this.located.incrementAndGet();
            if (!this.answers(name)) {
                return null;
            }
            try {
                return this.root.resolve(name).toUri().toURL();
            } catch (final IOException exception) {
                throw new AssertionError(exception);
            }
        }

        /**
         * Reports whether a name is served.
         *
         * @param name the requested class-path name
         * @return {@code true} for the stored name in any case, or for the vanished name
         */
        private boolean answers(@NotNull final String name) {
            return (this.vanished ? "cfg/base.xinix" : "cfg/base.xini").equalsIgnoreCase(name);
        }
    }

    /**
     * Supplies a large resource while counting bytes actually requested.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingLoader extends ClassLoader {

        /**
         * Number of content bytes delivered.
         */
        @NotNull
        private final AtomicInteger delivered = new AtomicInteger();

        /**
         * Creates an isolated loader.
         */
        private CountingLoader() {
            super(null);
        }

        /**
         * Opens only the expected regular resource.
         *
         * @param name the requested class-path name
         * @return a counting stream, or {@code null} for a directory name
         */
        @Nullable
        @Override
        public InputStream getResourceAsStream(@NotNull final String name) {
            if (!"cfg/large.xini".equals(name)) {
                return null;
            }
            return new CountingInputStream(this.delivered);
        }
    }

    /**
     * Counts bytes delivered from a fixed large in-memory resource.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingInputStream extends ByteArrayInputStream {

        /**
         * Shared delivered-byte counter.
         */
        @NotNull
        private final AtomicInteger delivered;

        /**
         * Creates a ten-mebibyte zero-filled stream.
         *
         * @param delivered the counter to update
         */
        private CountingInputStream(@NotNull final AtomicInteger delivered) {
            super(new byte[10 * 1_048_576]);
            this.delivered = delivered;
        }

        /**
         * Counts one delivered byte.
         *
         * @return a byte or end of stream
         */
        @Override
        public synchronized int read() {
            final int value = super.read();
            if (value >= 0) {
                this.delivered.incrementAndGet();
            }
            return value;
        }

        /**
         * Counts a delivered byte range.
         *
         * @param bytes the destination
         * @param offset the destination offset
         * @param length the requested count
         * @return the delivered count
         */
        @Override
        public synchronized int read(@NotNull final byte[] bytes, final int offset, final int length) {
            final int count = super.read(bytes, offset, length);
            if (count > 0) {
                this.delivered.addAndGet(count);
            }
            return count;
        }
    }

    @Test
    @DisplayName("a named pipe in a class-path directory is refused unopened")
    void namedPipeInADirectory() throws IOException, InterruptedException {
        final Path directory = this.temporary.resolve("pipes");
        final Path pipe = Files.createDirectories(directory.resolve("cfg")).resolve("pipe.xini");
        assumeTrue(pipe.getFileSystem().supportedFileAttributeViews().contains("posix"), "named pipes need POSIX");
        final Process process = new ProcessBuilder("mkfifo", pipe.toString()).start();
        assertThat(process.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(process.exitValue()).isZero();

        try (URLClassLoader loader = new URLClassLoader(new URL[]{directory.toUri().toURL()}, null)) {
            final FileRead read = assertTimeoutPreemptively(Duration.ofSeconds(30), () -> {
                final ResourceResolver resolver = XiniResolvers.classpath(loader, "cfg", decoder(64));
                final ResourceId found = ((ResourceLookup.Found) resolver.resolve("pipe.xini", null)).resource();
                return XiniResolvers.read(XiniResolvers.snapshot(resolver), found);
            });

            assertThat(((FileRead.Failed) read).problem().detail()).isEqualTo("not a regular file");
        }
    }
}
