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
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.xini.model.source.FileRead;
import de.splatgames.aether.xini.model.source.OriginKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies byte-backed in-memory resolvers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniResolversMemoryTest {

    @Test
    @DisplayName("memory files resolve at root and relative to their includer")
    void resolvesAndReadsFiles() {
        final byte[] bytes = "value = 1\n".getBytes(StandardCharsets.UTF_8);
        final ResourceResolver resolver = XiniResolvers.memory(Map.of("conf/app.xini", bytes,
                "conf/default.xini", new byte[0]), decoder(64));
        final ResourceLookup.Found root = (ResourceLookup.Found) resolver.resolve("conf/app.xini", null);
        final ResourceLookup.Found relative = (ResourceLookup.Found) resolver.resolve("default.xini", root.resource());
        final FileRead.Loaded read = loaded(resolver, root.resource());

        assertAll(
                () -> assertThat(root.resource().canonical()).isEqualTo("mem:/conf/app.xini"),
                () -> assertThat(relative.resource().canonical()).isEqualTo("mem:/conf/default.xini"),
                () -> assertThat(read.image().origin()).isEqualTo(OriginKind.MEMORY),
                () -> assertThat(read.image().contentHash().hex()).isEqualTo(
                        "585c93666fcb046b7b264d3fa73202aa2a38254ae82a4b3ba19e873c2d5a9886"));
    }

    @Test
    @DisplayName("map names are validated normalized and defensively copied")
    void validatesAndCopiesMap() {
        final byte[] bytes = {'a'};
        final ResourceResolver resolver = XiniResolvers.memory(Map.of("/a.xini", bytes), decoder(8));
        bytes[0] = 'b';
        final FileRead.Loaded read = loaded(resolver,
                ((ResourceLookup.Found) resolver.resolve("a.xini", null)).resource());

        assertAll(
                () -> assertThat(read.image().text().asString()).isEqualTo("a"),
                () -> assertThatThrownBy(() -> XiniResolvers.memory(
                        Map.of("/a.xini", new byte[0], "a.xini", new byte[0]), decoder(8)))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("duplicate in-memory file name: a.xini"));
        for (final String name : new String[]{"", "a//b", "a/", "a/./b", "a/../b", "a\\b", "a\0b"}) {
            assertThatThrownBy(() -> XiniResolvers.memory(Map.of(name, new byte[0]), decoder(8)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageStartingWith("invalid in-memory file name: ");
        }
    }

    @Test
    @DisplayName("invalid absolute and escaping requests have distinct outcomes")
    void requestOutcomes() {
        final ResourceResolver resolver = XiniResolvers.memory(Map.of("a.xini", new byte[0]), decoder(8));
        final ResourceId base = ResourceId.parse("mem:/a.xini");

        assertAll(
                () -> assertThat(resolver.resolve("", null)).isEqualTo(new ResourceLookup.Invalid("empty request")),
                () -> assertThat(resolver.resolve("a\0b", null)).isEqualTo(
                        new ResourceLookup.Invalid("request contains a NUL character")),
                () -> assertThat(resolver.resolve("a\\b", null)).isEqualTo(
                        new ResourceLookup.Invalid("request contains a backslash; use '/' as the separator")),
                () -> assertThat(resolver.resolve("a//b", null)).isEqualTo(
                        new ResourceLookup.Invalid("empty path segment")),
                () -> assertThat(resolver.resolve("/a.xini", null))
                        .isEqualTo(new ResourceLookup.NotFound(List.of())),
                () -> assertThat(resolver.resolve("..", base)).isEqualTo(
                        new ResourceLookup.Denied("path leaves the in-memory files")),
                () -> assertThat(resolver.resolve("..", null))
                        .isEqualTo(new ResourceLookup.NotFound(List.of())),
                () -> assertThat(resolver.resolve(".", null))
                        .isEqualTo(new ResourceLookup.NotFound(List.of())));
    }

    @Test
    @DisplayName("an owned base with non-content segments is denied before calling a live file function")
    void rejectsMalformedOwnedBase() {
        final AtomicReference<String> requested = new AtomicReference<>();
        final ResourceResolver resolver = XiniResolvers.memory(name -> {
            requested.set(name);
            return new byte[0];
        }, decoder(8));

        assertAll(
                () -> assertThat(resolver.resolve("b.xini", ResourceId.parse("mem:/a/../../x.xini")))
                        .isEqualTo(new ResourceLookup.Denied("base path leaves the in-memory files")),
                () -> assertThat(requested).hasValue(null));
    }

    @Test
    @DisplayName("the byte limit applies at the boundary before decoding and counts the mark")
    void enforcesLimit() {
        final ResourceResolver resolver = XiniResolvers.memory(Map.of(
                "at", new byte[]{'a', 'b', 'c'},
                "over", new byte[]{'a', 'b', 'c', 'd'},
                "marked", HexFormat.of().parseHex("efbbbf61")), decoder(3));

        final FileRead at = read(resolver, "at");
        final FileRead over = read(resolver, "over");
        final FileRead marked = read(resolver, "marked");
        assertAll(
                () -> assertThat(at).isInstanceOf(FileRead.Loaded.class),
                () -> assertThat(((FileRead.Failed) over).problem().kind()).isEqualTo(LoadProblem.Kind.TOO_LARGE),
                () -> assertThat(((FileRead.Failed) over).problem().byteOffset()).isEqualTo(3),
                () -> assertThat(((FileRead.Failed) marked).problem().kind()).isEqualTo(LoadProblem.Kind.TOO_LARGE));
    }

    @Test
    @DisplayName("malformed input reports mark-aware byte offsets and effective charsets")
    void malformedInputReportsOffsetAndCharset() {
        final ResourceResolver resolver = XiniResolvers.memory(Map.of(
                "utf8", HexFormat.of().parseHex("efbbbf61ff"),
                "utf16", HexFormat.of().parseHex("fffe610062")), decoder(16));
        final FileRead.Failed utf8 = (FileRead.Failed) read(resolver, "utf8");
        final FileRead.Failed utf16 = (FileRead.Failed) read(resolver, "utf16");

        assertAll(
                () -> assertThat(utf8.problem().kind()).isEqualTo(LoadProblem.Kind.MALFORMED_INPUT),
                () -> assertThat(utf8.problem().byteOffset()).isEqualTo(4),
                () -> assertThat(utf8.charset()).isEqualTo(StandardCharsets.UTF_8),
                () -> assertThat(utf16.problem().byteOffset()).isEqualTo(4),
                () -> assertThat(utf16.charset()).isEqualTo(StandardCharsets.UTF_16LE));
    }

    @Test
    @DisplayName("resolver factories reject null arguments and invalid decoder limits")
    void factoryContracts() {
        final ResourceResolver resolver = XiniResolvers.memory(Map.of("a", new byte[0]), decoder(8));
        final ResourceId resource = ResourceId.parse("mem:/a");
        final de.splatgames.aether.nodes.source.resource.ResourceSnapshot snapshot =
                XiniResolvers.snapshot(resolver);

        assertAll(
                () -> assertThatThrownBy(() -> XiniResolvers.decoder(null, 8))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> XiniResolvers.decoder(StandardCharsets.UTF_8, -1))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniResolvers.memory((Map<String, byte[]>) null, decoder(8)))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> XiniResolvers.fileSystem(null))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> XiniResolvers.chain(null))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> XiniResolvers.snapshot(null))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> XiniResolvers.read(null, resource))
                        .isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> XiniResolvers.read(snapshot, null))
                        .isInstanceOf(NullPointerException.class));
    }

    @Test
    @DisplayName("a live function may disappear between resolution and reading and changes across snapshots")
    void liveFunctionChanges() {
        final AtomicReference<byte[]> current = new AtomicReference<>(new byte[]{'a'});
        final ResourceResolver resolver = XiniResolvers.memory(name -> current.get(), decoder(8));
        final ResourceId resource = ((ResourceLookup.Found) resolver.resolve("a.xini", null)).resource();
        current.set(null);
        final FileRead first = XiniResolvers.read(XiniResolvers.snapshot(resolver), resource);
        current.set(new byte[]{'b'});
        final FileRead.Loaded second = (FileRead.Loaded) XiniResolvers.read(XiniResolvers.snapshot(resolver), resource);

        assertAll(
                () -> assertThat(((FileRead.Failed) first).problem().detail()).isEqualTo("no such file"),
                () -> assertThat(second.image().text().asString()).isEqualTo("b"));
    }

    /**
     * Creates the standard test decoder.
     *
     * @param limit the encoded-byte limit
     * @return the decoder
     */
    @NotNull
    private static SourceLoader decoder(final long limit) {
        return XiniResolvers.decoder(StandardCharsets.UTF_8, limit);
    }

    /**
     * Resolves and reads one root name through a fresh snapshot.
     *
     * @param resolver the memory resolver
     * @param name the root name
     * @return the file-read result
     */
    @NotNull
    private static FileRead read(@NotNull final ResourceResolver resolver, @NotNull final String name) {
        final ResourceId resource = ((ResourceLookup.Found) resolver.resolve(name, null)).resource();
        return XiniResolvers.read(XiniResolvers.snapshot(resolver), resource);
    }

    /**
     * Reads one known identity through a fresh snapshot.
     *
     * @param resolver the memory resolver
     * @param resource the identity
     * @return the loaded result
     */
    @NotNull
    private static FileRead.Loaded loaded(@NotNull final ResourceResolver resolver,
                                          @NotNull final ResourceId resource) {
        return (FileRead.Loaded) XiniResolvers.read(XiniResolvers.snapshot(resolver), resource);
    }
}
