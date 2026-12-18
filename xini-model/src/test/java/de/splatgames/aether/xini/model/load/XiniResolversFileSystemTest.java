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
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourcePolicy;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.resource.SymlinkPolicy;
import de.splatgames.aether.xini.model.source.FileRead;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies raw-byte file-system loading under framework sandbox policy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniResolversFileSystemTest {

    /**
     * Temporary fixture parent.
     */
    @TempDir
    @NotNull
    private Path temporary;

    @Test
    @DisplayName("file-system transport preserves every byte value")
    void readsBytesExactly() throws IOException, NoSuchAlgorithmException {
        final Path root = this.temporary.toRealPath();
        final byte[] bytes = new byte[263];
        for (int value = 0; value < 256; value++) {
            bytes[value] = (byte) value;
        }
        bytes[256] = '\r';
        bytes[257] = '\n';
        bytes[258] = (byte) 0xFF;
        bytes[259] = (byte) 0xFE;
        final Path file = Files.write(root.resolve("all.bin"), bytes);
        final ResourceResolver resolver = resolver(root, StandardCharsets.ISO_8859_1, 263,
                SymlinkPolicy.FOLLOW_WITHIN_ROOTS);
        final FileRead.Loaded read = loaded(resolver, file);
        final String expected = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));

        assertAll(
                () -> assertThat(read.image().size()).isEqualTo(263),
                () -> assertThat(read.image().contentHash().hex()).isEqualTo(expected),
                () -> assertThat(read.image().text().asString().getBytes(StandardCharsets.ISO_8859_1))
                        .containsExactly(bytes));
    }

    @Test
    @DisplayName("file-system transport preserves a leading byte-order mark")
    void preservesLeadingMark() throws IOException {
        final Path root = this.temporary.toRealPath();
        final byte[] bytes = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'v', 'a', 'l', 'u', 'e'};
        final FileRead.Loaded read = loaded(resolver(root, StandardCharsets.UTF_8, 16,
                SymlinkPolicy.FOLLOW_WITHIN_ROOTS), Files.write(root.resolve("marked.xini"), bytes));

        assertAll(
                () -> assertThat(read.image().bomLength()).isEqualTo(3),
                () -> assertThat(read.image().mark()).containsExactly((byte) 0xEF, (byte) 0xBB, (byte) 0xBF),
                () -> assertThat(read.image().size()).isEqualTo(8),
                () -> assertThat(read.image().isReproducible()).isTrue());
    }

    @Test
    @DisplayName("file-system malformed marked input retains the detected charset and byte offset")
    void reportsMalformedMarkedInput() throws IOException {
        final Path root = this.temporary.toRealPath();
        final FileRead.Failed failed = (FileRead.Failed) read(resolver(root, StandardCharsets.UTF_8, 16,
                SymlinkPolicy.FOLLOW_WITHIN_ROOTS), Files.write(root.resolve("malformed.xini"),
                new byte[]{(byte) 0xFF, (byte) 0xFE, 'a', 0, 'b'}));

        assertAll(
                () -> assertThat(failed.problem().kind()).isEqualTo(LoadProblem.Kind.MALFORMED_INPUT),
                () -> assertThat(failed.problem().byteOffset()).isEqualTo(4),
                () -> assertThat(failed.charset()).isEqualTo(StandardCharsets.UTF_16LE));
    }

    @Test
    @DisplayName("file-system size limits accept the boundary and reject one byte over")
    void limitAtAndOver() throws IOException {
        final Path root = this.temporary.toRealPath();
        final Path at = Files.write(root.resolve("at"), new byte[3]);
        final Path over = Files.write(root.resolve("over"), new byte[4]);
        final ResourceResolver resolver = resolver(root, StandardCharsets.UTF_8, 3,
                SymlinkPolicy.FOLLOW_WITHIN_ROOTS);

        final FileRead first = read(resolver, at);
        final FileRead.Failed second = (FileRead.Failed) read(resolver, over);
        assertAll(
                () -> assertThat(first).isInstanceOf(FileRead.Loaded.class),
                () -> assertThat(second.problem().kind()).isEqualTo(LoadProblem.Kind.TOO_LARGE),
                () -> assertThat(second.problem().byteOffset()).isEqualTo(3));
    }

    @Test
    @DisplayName("directories and files deleted after resolution are failed values and failures are memoized")
    void fileConditionsAreValues() throws IOException {
        final Path root = this.temporary.toRealPath();
        final Path directory = Files.createDirectory(root.resolve("directory"));
        final Path deleted = Files.writeString(root.resolve("deleted"), "a");
        final ResourceResolver resolver = resolver(root, StandardCharsets.UTF_8, 32,
                SymlinkPolicy.FOLLOW_WITHIN_ROOTS);
        final ResourceId directoryId = ((ResourceLookup.Found) resolver.resolve(directory.toString(), null)).resource();
        final ResourceId deletedId = ((ResourceLookup.Found) resolver.resolve(deleted.toString(), null)).resource();
        Files.delete(deleted);
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(resolver);
        final FileRead.Failed first = (FileRead.Failed) XiniResolvers.read(snapshot, deletedId);
        Files.writeString(deleted, "b");
        final FileRead second = XiniResolvers.read(snapshot, deletedId);

        assertAll(
                () -> assertThat(((FileRead.Failed) XiniResolvers.read(
                        XiniResolvers.snapshot(resolver), directoryId)).problem().kind())
                        .isEqualTo(LoadProblem.Kind.IO),
                () -> assertThat(first.problem().kind()).isEqualTo(LoadProblem.Kind.IO),
                () -> assertThat(first.problem().detail()).isEqualTo("no such file"),
                () -> assertThat(second).isSameAs(first));
    }

    @Test
    @DisplayName("outside roots are denied and relative requests need a file base")
    void sandboxOutcomes() throws IOException {
        final Path root = Files.createDirectory(this.temporary.toRealPath().resolve("root"));
        final Path outside = Files.writeString(this.temporary.resolve("outside"), "a");
        final ResourceResolver resolver = resolver(root, StandardCharsets.UTF_8, 32,
                SymlinkPolicy.FOLLOW_WITHIN_ROOTS);

        assertAll(
                () -> assertThat(resolver.resolve(outside.toAbsolutePath().toString(), null))
                        .isInstanceOf(ResourceLookup.Denied.class),
                () -> assertThat(resolver.resolve("relative.xini", null))
                        .isInstanceOf(ResourceLookup.Invalid.class));
    }

    @Test
    @DisplayName("file-system resolution honors every granted root")
    void resolvesSecondGrantedRoot() throws IOException {
        final Path first = Files.createDirectories(this.temporary.resolve("first")).toRealPath();
        final Path second = Files.createDirectories(this.temporary.resolve("second")).toRealPath();
        final Path file = Files.writeString(second.resolve("second.xini"), "second");
        final ResourceResolver resolver = XiniResolvers.fileSystem(ResourcePolicy.builder()
                .allowRoot(first)
                .allowRoot(second)
                .symlinks(SymlinkPolicy.FOLLOW_WITHIN_ROOTS)
                .loader(XiniResolvers.decoder(StandardCharsets.UTF_8, 32))
                .build());

        assertThat(read(resolver, file)).isInstanceOf(FileRead.Loaded.class);
    }

    @Test
    @DisplayName("legacy bytes retain their raw hash and non-reproducible verdict")
    void legacyCharsetFile() throws IOException {
        final Path root = this.temporary.toRealPath();
        final Path file = Files.write(root.resolve("legacy.ini"), HexFormat.of().parseHex("6b3d87900d0a"));
        final FileRead.Loaded read = loaded(resolver(root, Charset.forName("windows-31j"), 32,
                SymlinkPolicy.FOLLOW_WITHIN_ROOTS), file);

        assertAll(
                () -> assertThat(read.image().isReproducible()).isFalse(),
                () -> assertThat(read.image().contentHash().hex()).isEqualTo(
                        "71302b408723f0f6b211d4396596de2e41d72afce6d82d27267383d04ac69cfb"));
    }

    @Test
    @Tag("symlink")
    @DisplayName("symbolic links resolve to their target and NEVER_FOLLOW denies them; requires symbolic links")
    void symbolicLinksFollowPolicy() throws IOException {
        final Path root = this.temporary.toRealPath();
        final Path target = Files.writeString(root.resolve("target.xini"), "a");
        final Path link = root.resolve("link.xini");
        try {
            Files.createSymbolicLink(link, target.getFileName());
        } catch (final UnsupportedOperationException | IOException | SecurityException exception) {
            Assumptions.abort("symbolic links are unavailable: " + exception.getClass().getSimpleName());
        }
        final ResourceResolver following = resolver(root, StandardCharsets.UTF_8, 32,
                SymlinkPolicy.FOLLOW_WITHIN_ROOTS);
        final ResourceLookup.Found found = (ResourceLookup.Found) following.resolve(link.toString(), null);
        final FileRead.Loaded read = (FileRead.Loaded) XiniResolvers.read(
                XiniResolvers.snapshot(following), found.resource());
        final ResourceResolver refusing = resolver(root, StandardCharsets.UTF_8, 32, SymlinkPolicy.NEVER_FOLLOW);

        assertAll(
                () -> assertThat(found.resource().toPath()).isEqualTo(target.toRealPath()),
                () -> assertThat(read.image().resource()).isEqualTo(found.resource()),
                () -> assertThat(read.image().text().name()).isEqualTo("target.xini"),
                () -> assertThat(refusing.resolve(link.toString(), null)).isInstanceOf(ResourceLookup.Denied.class));
    }

    /**
     * Creates a file resolver with one real root.
     *
     * @param root the granted real root
     * @param charset the fallback charset
     * @param limit the byte limit
     * @param links the symbolic-link policy
     * @return the resolver
     */
    @NotNull
    private static ResourceResolver resolver(@NotNull final Path root,
                                             @NotNull final Charset charset,
                                             final long limit,
                                             @NotNull final SymlinkPolicy links) {
        final ResourcePolicy policy = ResourcePolicy.builder()
                .allowRoot(root)
                .symlinks(links)
                .loader(XiniResolvers.decoder(charset, limit))
                .build();
        return XiniResolvers.fileSystem(policy);
    }

    /**
     * Resolves and reads a path through a fresh snapshot.
     *
     * @param resolver the file resolver
     * @param path the path to read
     * @return the file-read result
     */
    @NotNull
    private static FileRead read(@NotNull final ResourceResolver resolver, @NotNull final Path path) {
        final ResourceId resource = ((ResourceLookup.Found) resolver.resolve(path.toString(), null)).resource();
        return XiniResolvers.read(XiniResolvers.snapshot(resolver), resource);
    }

    /**
     * Resolves and reads a loaded path through a fresh snapshot.
     *
     * @param resolver the file resolver
     * @param path the path to read
     * @return the loaded result
     */
    @NotNull
    private static FileRead.Loaded loaded(@NotNull final ResourceResolver resolver, @NotNull final Path path) {
        return (FileRead.Loaded) read(resolver, path);
    }
}
