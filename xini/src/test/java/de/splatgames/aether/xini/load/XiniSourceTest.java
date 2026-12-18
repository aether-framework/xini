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

package de.splatgames.aether.xini.load;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests source descriptor validation, copying and summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniSourceTest {

    /**
     * Isolated path fixtures.
     */
    @TempDir
    private Path tempDir;

    @Test
    void factoriesExposeNamesWithoutContent() {
        final Path path = this.tempDir.resolve("a.ini");
        final XiniSource file = XiniSource.file(path);
        final XiniSource text = XiniSource.text("a.ini", "marker = hidden\n");
        final XiniSource bytes = XiniSource.bytes("a.ini", new byte[]{1});
        final XiniSource memory = XiniSource.memory(XiniMemoryFiles.create(), "/a.ini");
        assertAll(
                () -> assertThat(file.name()).isEqualTo(path.toString()),
                () -> assertThat(text.name()).isEqualTo("a.ini"),
                () -> assertThat(bytes.name()).isEqualTo("a.ini"),
                () -> assertThat(memory.name()).isEqualTo("a.ini"),
                () -> assertThat(text.toString()).isEqualTo("XiniSource[text a.ini]").doesNotContain("hidden"));
    }

    @Test
    void bytesAreCopiedImmediately() {
        final byte[] bytes = "k = original\n".getBytes(StandardCharsets.UTF_8);
        final XiniSource source = XiniSource.bytes("a.xini", bytes);
        bytes[4] = 'x';
        assertThat(Xini.load(source).getString("k")).isEqualTo("original");
    }

    @Test
    void sourceSummaryBoundsAndEscapesItsName() {
        final XiniSource multiline = XiniSource.text("a\nb\u0085c d e.ini", "k = v\n");
        final XiniSource longName = XiniSource.text("n".repeat(10_000) + ".ini", "k = v\n");
        assertAll(
                () -> assertThat(multiline).hasToString("XiniSource[text a\\nb\\u0085c\\u2028d\\u2029e.ini]"),
                () -> assertThat(longName.toString()).hasSizeLessThanOrEqualTo(80)
                        .contains("...").endsWith(".ini]"));
    }

    @Test
    void leadingSlashIsNormalisedBeforeMemoryLookup() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("conf/app.xini", "k = v\n"));
        assertThat(Xini.load(XiniSource.memory(files, "/conf/app.xini")).getString("k")).isEqualTo("v");
    }

    @Test
    void malformedNamesAndTextAreRefused() {
        final String[] refused = {"", "a//b", "x/", "./a", "../a", "a\\b", "a\u0000b", "a\uD800.ini"};
        for (final String name : refused) {
            assertAll(
                    () -> assertThatThrownBy(() -> XiniSource.text(name, "x")).isInstanceOf(
                            IllegalArgumentException.class),
                    () -> assertThatThrownBy(() -> XiniSource.bytes(name, new byte[0])).isInstanceOf(
                            IllegalArgumentException.class),
                    () -> assertThatThrownBy(() -> XiniSource.memory(XiniMemoryFiles.create(), name)).isInstanceOf(
                            IllegalArgumentException.class));
        }
        assertThatThrownBy(() -> XiniSource.text("a.xini", "x\uD800y"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("index 1");
    }

    @Test
    void acceptsLiteralSafeNames() {
        final String[] accepted = {"a b.ini", "a%41.ini", "a#b", "a:b", "ä/ö.xini", "<text>"};
        for (final String name : accepted) {
            assertThat(XiniSource.bytes(name, new byte[0]).name()).isEqualTo(name);
        }
    }

    @Test
    void anchorResourceLoadsBelowItsPackage() {
        final XiniSource source = XiniSource.resource(Xini.class, "resource-root.xini");
        assertAll(
                () -> assertThat(source.name())
                        .isEqualTo("classpath:/de/splatgames/aether/xini/resource-root.xini"),
                () -> assertThat(source).hasToString(
                        "XiniSource[resource classpath:/de/splatgames/aether/xini/resource-root.xini]"),
                () -> assertThat(Xini.load(source).getString("origin")).isEqualTo("classpath"));
    }

    @Test
    void malformedResourceNamesAndAnchorsAreRefused() {
        final String[] refused = {"../x.xini", "/x.xini", "a\\b.xini", "", "dir/", "a//b.xini",
                "./x.xini", "a\u0000b.xini", "a\uD800.xini"};
        for (final String name : refused) {
            assertAll(
                    () -> assertThatThrownBy(() -> XiniSource.resource(XiniSourceTest.class, name))
                            .isInstanceOf(IllegalArgumentException.class),
                    () -> assertThatThrownBy(() -> XiniSource.resource(getClass().getClassLoader(), name))
                            .isInstanceOf(IllegalArgumentException.class));
        }
        assertAll(
                () -> assertThatThrownBy(() -> XiniSource.resource(int.class, "x.xini"))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniSource.resource(String[].class, "x.xini"))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    void explicitLoaderResourceCannotIncludeAboveItsContainingDirectory() {
        final TrackingLoader loader = new TrackingLoader(Map.of(
                "conf/app.xini", "#xini 1\n#include '../secret.xini'\n",
                "secret.xini", "secret = exposed\n"));
        final XiniLoadResult result = Xini.tryLoad(XiniSource.resource(loader, "conf/app.xini"));
        assertThat(result.codes()).contains("XINI1404");
        assertThat(loader.requests()).contains("conf/app.xini").doesNotContain("secret.xini");
    }

    @Test
    void missingResourceRootIsNotReplacedByAConfiguredClassPathMember() {
        final TrackingLoader absent = new TrackingLoader(Map.of());
        final TrackingLoader configured = new TrackingLoader(Map.of("conf/app.xini", "origin = configured\n"));
        final XiniLoadResult result = Xini.loader().resources(configured, "conf")
                .tryLoad(XiniSource.resource(absent, "conf/app.xini"));
        assertThat(result.codes()).contains("XINI1405");
    }

    @Test
    @DisplayName("reads a stream when the source is created and never closes it")
    void streamIsReadImmediatelyAndNeverClosed() {
        final CloseTrackingStream stream = new CloseTrackingStream("#xini 1\nvalue = snapshotted\n"
                .getBytes(StandardCharsets.UTF_8));
        final XiniSource source = XiniSource.stream("stream.xini", stream);
        assertThat(stream.available()).isZero();
        final XiniConfig first = Xini.load(source);
        final XiniConfig second = Xini.load(source);
        assertAll(
                () -> assertThat(stream.closed()).isFalse(),
                () -> assertThat(first.getString("value")).isEqualTo("snapshotted"),
                () -> assertThat(second.getString("value")).isEqualTo("snapshotted"),
                () -> assertThat(first.snapshot().files().getFirst().contentHash())
                        .isEqualTo(second.snapshot().files().getFirst().contentHash()));
    }

    @Test
    void streamReadFailureIsUncheckedAndDoesNotCloseTheStream() {
        final FailingInputStream stream = new FailingInputStream();
        assertThatThrownBy(() -> XiniSource.stream("stream.xini", stream))
                .isInstanceOf(UncheckedIOException.class).hasCauseInstanceOf(IOException.class);
        assertThat(stream.closed()).isFalse();
    }

    @Test
    @Tag("symlink")
    void symbolicLinkPublishesTheRealTarget() throws IOException {
        final Path target = Files.writeString(this.tempDir.resolve("target.ini"), "k = v\n", StandardCharsets.UTF_8);
        final Path link = this.tempDir.resolve("link.ini");
        try {
            Files.createSymbolicLink(link, target.getFileName());
        } catch (final IOException | UnsupportedOperationException | SecurityException exception) {
            Assumptions.assumeTrue(false, "symbolic links are unavailable: " + exception.getClass().getSimpleName());
        }
        assertThat(Xini.load(link).snapshot().files().getFirst().path()).isEqualTo(target.toRealPath());
    }

    @Test
    void fileOfAnotherFileSystemIsRefused() throws IOException {
        final Path archive = this.tempDir.resolve("fixture.zip");
        final URI uri = URI.create("jar:" + archive.toUri());
        try (FileSystem fileSystem = FileSystems.newFileSystem(uri, Map.of("create", "true"))) {
            assertThatThrownBy(() -> XiniSource.file(fileSystem.getPath("/app.ini")))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(Files.exists(archive)).isTrue();
    }

    /**
     * Fails every read and records whether the caller closes it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingInputStream extends InputStream {

        /**
         * Whether close was invoked.
         */
        private boolean closed;

        /**
         * Creates the failing stream.
         */
        private FailingInputStream() {
            this.closed = false;
        }

        /**
         * Fails a single-byte read.
         *
         * @return no value
         * @throws IOException always
         */
        @Override
        public int read() throws IOException {
            throw new IOException("fixture failure");
        }

        /**
         * Fails a bulk read.
         *
         * @param bytes destination buffer
         * @param offset destination offset
         * @param length requested byte count
         * @return no value
         * @throws IOException always
         */
        @Override
        public int read(@NotNull final byte @NotNull [] bytes, final int offset, final int length) throws IOException {
            throw new IOException("fixture failure");
        }

        /**
         * Records close.
         */
        @Override
        public void close() {
            this.closed = true;
        }

        /**
         * Reports whether close was invoked.
         *
         * @return recorded close flag
         */
        private boolean closed() {
            return this.closed;
        }
    }

    /**
     * Serves exact in-memory class-path resources and records every open request.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TrackingLoader extends ClassLoader {

        /**
         * Encoded resources by exact class-loader name.
         */
        @NotNull
        private final Map<String, byte[]> resources;

        /**
         * Names passed to {@link #getResourceAsStream(String)}.
         */
        @NotNull
        private final List<String> requests;

        /**
         * Creates one isolated in-memory loader.
         *
         * @param resources text resources by exact name
         */
        private TrackingLoader(@NotNull final Map<String, String> resources) {
            super(null);
            final Map<String, byte[]> encoded = new java.util.HashMap<>();
            for (final Map.Entry<String, String> entry : resources.entrySet()) {
                encoded.put(entry.getKey(), entry.getValue().getBytes(StandardCharsets.UTF_8));
            }
            this.resources = Map.copyOf(encoded);
            this.requests = new ArrayList<>();
        }

        /**
         * Opens one exact in-memory resource.
         *
         * @param name exact class-loader name
         * @return a new stream or null when absent
         */
        @Nullable
        @Override
        public InputStream getResourceAsStream(@NotNull final String name) {
            this.requests.add(name);
            final byte[] bytes = this.resources.get(name);
            return bytes == null ? null : new ByteArrayInputStream(bytes);
        }

        /**
         * Returns recorded open requests.
         *
         * @return immutable request copy
         */
        @NotNull
        private List<String> requests() {
            return List.copyOf(this.requests);
        }
    }

    /**
     * Records whether a byte-array stream was closed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CloseTrackingStream extends ByteArrayInputStream {

        /**
         * Whether close was invoked.
         */
        private boolean closed;

        /**
         * Creates a stream over the supplied bytes.
         *
         * @param bytes immutable test bytes
         */
        private CloseTrackingStream(@NotNull final byte[] bytes) {
            super(bytes);
        }

        /**
         * Records close without changing test readability.
         */
        @Override
        public void close() {
            this.closed = true;
        }

        /**
         * Reports whether close was invoked.
         *
         * @return recorded close flag
         */
        private boolean closed() {
            return this.closed;
        }
    }
}
