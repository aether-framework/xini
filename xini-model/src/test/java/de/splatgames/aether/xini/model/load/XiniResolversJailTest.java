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
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourcePolicy;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.resource.SymlinkPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies path validation in front of the framework file-system jail.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniResolversJailTest {

    /**
     * Per-test file-system fixture root.
     */
    @NotNull
    @TempDir
    private Path tempDirectory;

    @Test
    @DisplayName("relative and absolute spellings inside a granted root find one identity")
    void insideRootFindsSameIdentity() throws IOException {
        Assumptions.assumeFalse(File.separatorChar == '\\', "POSIX absolute spelling is required for this assertion");
        final Fixture fixture = this.fixture(SymlinkPolicy.FOLLOW_WITHIN_ROOTS);
        final ResourceLookup.Found expected = (ResourceLookup.Found) fixture.snapshot()
                .resolve(fixture.database().toString(), null);
        final ResourceLookup relative = fixture.snapshot().resolve("conf/db.xini", fixture.base());
        final ResourceLookup absolute = fixture.snapshot().resolve(fixture.database().toString(), fixture.base());
        assertAll(
                () -> assertThat(relative).isEqualTo(expected),
                () -> assertThat(absolute).isEqualTo(expected),
                () -> assertThat(((ResourceLookup.Found) relative).resource()).isEqualTo(expected.resource()));
    }

    @Test
    @DisplayName("existing and missing paths outside a granted root have the same denial")
    void outsideRootDoesNotExposeExistence() throws IOException {
        Assumptions.assumeFalse(File.separatorChar == '\\', "POSIX absolute spelling is required for this assertion");
        final Fixture fixture = this.fixture(SymlinkPolicy.FOLLOW_WITHIN_ROOTS);
        final ResourceLookup.Denied denial = new ResourceLookup.Denied("outside the allowed roots");
        assertAll(
                () -> assertThat(fixture.snapshot().resolve("../outside/secret.xini", fixture.base()))
                        .isEqualTo(denial),
                () -> assertThat(fixture.snapshot().resolve("../outside/missing.xini", fixture.base()))
                        .isEqualTo(denial),
                () -> assertThat(fixture.snapshot().resolve(fixture.outside().resolve("secret.xini").toString(),
                        fixture.base())).isEqualTo(denial),
                () -> assertThat(fixture.snapshot().resolve(fixture.outside().resolve("missing.xini").toString(),
                        fixture.base())).isEqualTo(denial));
    }

    @Test
    @DisplayName("file URIs trailing separators and device names are stopped before the framework")
    void unsafeRawSpellingsAreStopped() throws IOException {
        final Fixture fixture = this.fixture(SymlinkPolicy.FOLLOW_WITHIN_ROOTS);
        final String fileUri = fixture.root().resolve("app.xini").toUri().toString();
        final ResourcePolicy policy = ResourcePolicy.builder().allowRoot(fixture.root()).build();
        Files.writeString(fixture.root().resolve("nul"), "device", StandardCharsets.UTF_8);
        assertAll(
                () -> assertThat(XiniResolvers.fileSystem(policy).resolve(fileUri, fixture.base()))
                        .isInstanceOf(ResourceLookup.Found.class),
                () -> assertThat(XiniResolvers.fileSystem(policy).resolve("conf/db.xini/", fixture.base()))
                        .isInstanceOf(ResourceLookup.Found.class),
                () -> assertThat(fixture.snapshot().resolve(fileUri, fixture.base())).isEqualTo(
                        new ResourceLookup.Invalid("\":\" is allowed only in a drive prefix such as 'C:\\'; "
                                + "include paths are file paths, not URLs")),
                () -> assertThat(fixture.snapshot().resolve("conf/db.xini/", fixture.base()))
                        .isEqualTo(new ResourceLookup.Invalid("empty path segment")),
                () -> assertThat(fixture.snapshot().resolve("nul", fixture.base()))
                        .isEqualTo(new ResourceLookup.Invalid("\"nul\" is a reserved device name on Windows")));
    }

    @Test
    @DisplayName("drive paths do not reach a POSIX file-system member")
    void drivePathsAreDeniedBeforePosixResolution() throws IOException {
        Assumptions.assumeFalse(File.separatorChar == '\\', "a POSIX file system permits the c: fixture directory");
        final Fixture fixture = this.fixture(SymlinkPolicy.FOLLOW_WITHIN_ROOTS);
        final Path driveDirectory = Files.createDirectories(fixture.root().resolve("c:/conf"));
        final Path target = Files.writeString(driveDirectory.resolve("base.xini"), "drive", StandardCharsets.UTF_8);
        final ResourcePolicy policy = ResourcePolicy.builder().allowRoot(fixture.root()).build();
        final ResourceLookup rootLookup = XiniResolvers.fileSystem(policy)
                .resolve("c:/conf/base.xini", fixture.base());
        assertAll(
                () -> assertThat(target).exists(),
                () -> assertThat(rootLookup).isInstanceOf(ResourceLookup.Found.class),
                () -> assertThat(fixture.snapshot().resolve("c:/conf/base.xini", fixture.base()))
                        .isEqualTo(new ResourceLookup.Denied("drive letters exist only on Windows file systems")));
    }

    @Test
    @Tag("symlink")
    @DisplayName("a symbolic link leaving the root is denied")
    void linkLeavingRootIsDenied() throws IOException {
        final Fixture fixture = this.fixture(SymlinkPolicy.FOLLOW_WITHIN_ROOTS);
        final Path link = fixture.root().resolve("outside-link.xini");
        try {
            Files.createSymbolicLink(link, fixture.outside().resolve("secret.xini"));
        } catch (final UnsupportedOperationException | IOException exception) {
            Assumptions.abort("the platform cannot create symbolic links: " + exception.getMessage());
        }
        assertThat(fixture.snapshot().resolve("outside-link.xini", fixture.base()))
                .isEqualTo(new ResourceLookup.Denied("symbolic link leaves the allowed roots"));
    }

    @Test
    @Tag("symlink")
    @DisplayName("links preserve inside identities and deny every outside target")
    void linksRespectTheGrantedRoots() throws IOException {
        final Fixture fixture = this.fixture(SymlinkPolicy.FOLLOW_WITHIN_ROOTS);
        this.createLinkOrAbort(fixture.root().resolve("inside-link.xini"), fixture.database());
        this.createLinkOrAbort(fixture.root().resolve("outside-link.xini"),
                fixture.outside().resolve("secret.xini"));
        this.createLinkOrAbort(fixture.root().resolve("outside-directory"), fixture.outside());
        this.createLinkOrAbort(fixture.root().resolve("dangling.xini"),
                fixture.outside().resolve("missing.xini"));
        final ResourceLookup.Found expected = (ResourceLookup.Found) fixture.snapshot()
                .resolve("conf/db.xini", fixture.base());
        final ResourceLookup.Denied denied = new ResourceLookup.Denied("symbolic link leaves the allowed roots");
        assertAll(
                () -> assertThat(fixture.snapshot().resolve("inside-link.xini", fixture.base())).isEqualTo(expected),
                () -> assertThat(((ResourceLookup.Found) fixture.snapshot()
                        .resolve("inside-link.xini", fixture.base())).resource()).isEqualTo(expected.resource()),
                () -> assertThat(fixture.snapshot().resolve("outside-link.xini", fixture.base())).isEqualTo(denied),
                () -> assertThat(fixture.snapshot().resolve("outside-directory/secret.xini", fixture.base()))
                        .isEqualTo(denied),
                () -> assertThat(fixture.snapshot().resolve("outside-directory/missing.xini", fixture.base()))
                        .isEqualTo(denied),
                () -> assertThat(fixture.snapshot().resolve("dangling.xini", fixture.base())).isEqualTo(denied));
    }

    @Test
    @Tag("symlink")
    @DisplayName("the strict link policy denies links and loops")
    void strictLinkPolicyDeniesOutsideLinksAndLoops() throws IOException {
        final Fixture fixture = this.fixture(SymlinkPolicy.NEVER_FOLLOW);
        this.createLinkOrAbort(fixture.root().resolve("inside-link.xini"), fixture.database());
        this.createLinkOrAbort(fixture.root().resolve("outside-link.xini"),
                fixture.outside().resolve("secret.xini"));
        this.createLinkOrAbort(fixture.root().resolve("outside-directory"), fixture.outside());
        this.createLinkOrAbort(fixture.root().resolve("dangling.xini"),
                fixture.outside().resolve("missing.xini"));
        this.createLinkOrAbort(fixture.root().resolve("loop.xini"), Path.of("loop.xini"));
        final ResourceLookup.Denied denied = new ResourceLookup.Denied("symbolic links are not followed");
        assertAll(
                () -> assertThat(fixture.snapshot().resolve("inside-link.xini", fixture.base())).isEqualTo(denied),
                () -> assertThat(fixture.snapshot().resolve("outside-link.xini", fixture.base())).isEqualTo(denied),
                () -> assertThat(fixture.snapshot().resolve("outside-directory/secret.xini", fixture.base()))
                        .isEqualTo(denied),
                () -> assertThat(fixture.snapshot().resolve("dangling.xini", fixture.base())).isEqualTo(denied),
                () -> assertThat(fixture.snapshot().resolve("loop.xini", fixture.base())).isEqualTo(denied));
    }

    @Test
    @Tag("symlink")
    @DisplayName("a link loop is not found when following links is permitted")
    void linkLoopIsNotFoundWhenLinksAreFollowed() throws IOException {
        final Fixture fixture = this.fixture(SymlinkPolicy.FOLLOW_WITHIN_ROOTS);
        this.createLinkOrAbort(fixture.root().resolve("loop.xini"), Path.of("loop.xini"));
        assertThat(fixture.snapshot().resolve("loop.xini", fixture.base()))
                .isInstanceOf(ResourceLookup.NotFound.class);
    }

    @Test
    @DisplayName("a second granted root is reachable from the first root")
    void secondGrantedRootIsReachable() throws IOException {
        Assumptions.assumeFalse(File.separatorChar == '\\', "POSIX absolute spelling is required for this assertion");
        final Path real = this.tempDirectory.toRealPath();
        final Path first = Files.createDirectories(real.resolve("first"));
        final Path second = Files.createDirectories(real.resolve("second"));
        final Path app = Files.writeString(first.resolve("app.xini"), "root", StandardCharsets.UTF_8);
        final Path shared = Files.writeString(second.resolve("shared.xini"), "shared", StandardCharsets.UTF_8);
        final ResourcePolicy policy = ResourcePolicy.builder().allowRoot(first).allowRoot(second).build();
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(XiniResolvers.fileSystem(policy));
        final ResourceId base = ((ResourceLookup.Found) snapshot.resolve(app.toString(), null)).resource();
        assertThat(snapshot.resolve(shared.toString(), base)).isInstanceOf(ResourceLookup.Found.class);
    }

    @Test
    @DisplayName("a memory includer can resolve an absolute file only inside a granted root")
    void memoryIncluderCanReachOnlyGrantedFiles() throws IOException {
        Assumptions.assumeFalse(File.separatorChar == '\\', "POSIX absolute spelling is required for this assertion");
        final Fixture fixture = this.fixture(SymlinkPolicy.FOLLOW_WITHIN_ROOTS);
        final ResourcePolicy policy = ResourcePolicy.builder().allowRoot(fixture.root()).build();
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(XiniResolvers.chain(List.of(
                XiniResolvers.fileSystem(policy),
                XiniResolvers.memory(Map.of("app.xini", new byte[0]), SourceLoader.strict()))));
        final ResourceId base = ((ResourceLookup.Found) snapshot.resolve("app.xini", null)).resource();
        assertAll(
                () -> assertThat(snapshot.resolve(fixture.database().toString(), base))
                        .isInstanceOf(ResourceLookup.Found.class),
                () -> assertThat(snapshot.resolve(fixture.outside().resolve("secret.xini").toString(), base))
                        .isEqualTo(new ResourceLookup.Denied("outside the allowed roots")));
    }

    @Test
    @Tag("symlink")
    @DisplayName("the strict policy refuses links before following them")
    void strictPolicyRefusesLinks() throws IOException {
        final Fixture fixture = this.fixture(SymlinkPolicy.NEVER_FOLLOW);
        final Path link = fixture.root().resolve("inside-link.xini");
        try {
            Files.createSymbolicLink(link, fixture.database());
        } catch (final UnsupportedOperationException | IOException exception) {
            Assumptions.abort("the platform cannot create symbolic links: " + exception.getMessage());
        }
        assertThat(fixture.snapshot().resolve("inside-link.xini", fixture.base()))
                .isEqualTo(new ResourceLookup.Denied("symbolic links are not followed"));
    }

    @Test
    @DisplayName("dot and parent normal forms may resolve to directories")
    void dotFormsMayResolveDirectories() throws IOException {
        final Fixture fixture = this.fixture(SymlinkPolicy.FOLLOW_WITHIN_ROOTS);
        final ResourceId databaseBase = ((ResourceLookup.Found) fixture.snapshot()
                .resolve("conf/db.xini", fixture.base())).resource();
        assertAll(
                () -> assertThat(fixture.snapshot().resolve(".", databaseBase))
                        .isInstanceOf(ResourceLookup.Found.class),
                () -> assertThat(fixture.snapshot().resolve("..", databaseBase))
                        .isInstanceOf(ResourceLookup.Found.class));
    }

    /**
     * Creates one symbolic link or aborts only the test requiring link support.
     *
     * @param link link location below the owned fixture
     * @param target target spelling for the link
     */
    private void createLinkOrAbort(@NotNull final Path link, @NotNull final Path target) {
        try {
            Files.createSymbolicLink(link, target);
        } catch (final UnsupportedOperationException | IOException exception) {
            Assumptions.abort("the platform cannot create symbolic links: " + exception.getMessage());
        }
    }

    /**
     * Creates real fixture roots and a resolver snapshot.
     *
     * @param symlinks link policy for the resolver
     * @return initialized fixture facts
     * @throws IOException if fixture files cannot be created
     */
    @NotNull
    private Fixture fixture(@NotNull final SymlinkPolicy symlinks) throws IOException {
        final Path real = this.tempDirectory.toRealPath();
        final Path root = Files.createDirectories(real.resolve("root"));
        final Path conf = Files.createDirectories(root.resolve("conf"));
        final Path outside = Files.createDirectories(real.resolve("outside"));
        Files.writeString(root.resolve("app.xini"), "root", StandardCharsets.UTF_8);
        final Path database = Files.writeString(conf.resolve("db.xini"), "database", StandardCharsets.UTF_8);
        Files.writeString(outside.resolve("secret.xini"), "secret", StandardCharsets.UTF_8);
        final ResourcePolicy policy = ResourcePolicy.builder().allowRoot(root).symlinks(symlinks).build();
        final ResourceSnapshot snapshot = XiniResolvers.snapshot(XiniResolvers.fileSystem(policy));
        final ResourceLookup lookup = snapshot.resolve(root.resolve("app.xini").toString(), null);
        final ResourceId base = ((ResourceLookup.Found) lookup).resource();
        return new Fixture(root, outside, database, snapshot, base);
    }

    /**
     * Groups initialized jail fixture facts.
     *
     * @param root granted root
     * @param outside ungranted sibling directory
     * @param database file below the granted root
     * @param snapshot resolver snapshot
     * @param base canonical root-file identity
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fixture(@NotNull Path root, @NotNull Path outside, @NotNull Path database,
                           @NotNull ResourceSnapshot snapshot, @NotNull ResourceId base) {
    }
}
