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

package de.splatgames.aether.xini.store.io;

import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.Set;
import java.util.StringTokenizer;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies the disk implementation's platform classification and file operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiskFileStoreTest {

    /**
     * Real-file-system test directory.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("temporary creation retries two collisions and uses the third fixed-length name")
    void retriesTemporaryNames() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        Files.createFile(directory.resolve(".xini-0000000000000001.tmp"));
        Files.createFile(directory.resolve(".xini-0000000000000002.tmp"));
        final AtomicLong names = new AtomicLong(1);
        final DiskFileStore store = new DiskFileStore(names::getAndIncrement);

        final Path temp = store.createTemp(directory.resolve("target.ini"));

        assertThat(temp.getFileName().toString()).isEqualTo(".xini-0000000000000003.tmp");
    }

    @Test
    @DisplayName("temporary creation gives up after exactly three collisions")
    void givesUpAfterThreeCollisions() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        for (int value = 1; value <= 3; value++) {
            Files.createFile(directory.resolve(String.format(".xini-%016x.tmp", value)));
        }
        final AtomicLong names = new AtomicLong(1);
        final DiskFileStore store = new DiskFileStore(names::getAndIncrement);

        assertThatThrownBy(() -> store.createTemp(directory.resolve("target.ini")))
                .isInstanceOf(FileAlreadyExistsException.class);
    }

    @Test
    @Tag("posix")
    @DisplayName("a POSIX temporary file starts owner-only")
    void temporaryFileIsOwnerOnly() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        assumeTrue(Files.getFileAttributeView(directory, PosixFileAttributeView.class) != null,
                "the temporary file system has no POSIX permissions");

        final Path temp = XiniFileStore.disk().createTemp(directory.resolve("target.ini"));

        assertThat(Files.getPosixFilePermissions(temp)).isEqualTo(EnumSet.of(PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE));
    }

    @Test
    @DisplayName("mount-point move failures translate only when the target owns another file store")
    void translatesAMoveOntoAMountPoint() {
        final FileSystemException failure = new FileSystemException("temp", "target", "busy");
        final IOException translated = DiskFileStore.moveFailure(failure, true);

        assertAll(
                () -> assertThat(translated).isInstanceOf(AtomicMoveNotSupportedException.class),
                () -> assertThat(translated.getSuppressed()).containsExactly(failure),
                () -> assertThat(DiskFileStore.moveFailure(failure, false)).isSameAs(failure));
    }

    @Test
    @DisplayName("only an exact file-system exception is eligible for mount-point translation")
    void translatesOnlyPlainMoveFailures() {
        assertAll(
                () -> assertThat(DiskFileStore.isPlainMoveFailure(new FileSystemException("temp", "target", "busy")))
                        .isTrue(),
                () -> assertThat(DiskFileStore.isPlainMoveFailure(new AccessDeniedException("target"))).isFalse());
    }

    @Test
    @DisplayName("group assignment failure removes group bits and caps other permissions")
    void restrictsPermissionsWhenTheGroupCannotBeSet() {
        final Set<PosixFilePermission> groupAndOther = EnumSet.of(PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE, PosixFilePermission.GROUP_READ, PosixFilePermission.GROUP_WRITE,
                PosixFilePermission.OTHERS_READ);
        final Set<PosixFilePermission> restrictiveGroup = EnumSet.of(PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE, PosixFilePermission.GROUP_READ, PosixFilePermission.OTHERS_READ);
        final Set<PosixFilePermission> executable = EnumSet.of(PosixFilePermission.OWNER_EXECUTE,
                PosixFilePermission.GROUP_EXECUTE, PosixFilePermission.OTHERS_EXECUTE);

        assertAll(
                () -> assertThat(DiskFileStore.permissionsFor(groupAndOther, false)).containsExactlyInAnyOrder(
                        PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                        PosixFilePermission.OTHERS_READ),
                () -> assertThat(DiskFileStore.permissionsFor(restrictiveGroup, false)).containsExactlyInAnyOrder(
                        PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                        PosixFilePermission.OTHERS_READ),
                () -> assertThat(DiskFileStore.permissionsFor(executable, true)).isEqualTo(executable));
    }

    @Test
    @Tag("posix")
    @DisplayName("forcing a POSIX directory completes")
    void forcesADirectory() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        assumeTrue(Files.getFileAttributeView(directory, PosixFileAttributeView.class) != null,
                "the temporary file system has no POSIX permissions");

        XiniFileStore.disk().forceDirectory(directory);
    }

    @Test
    @Tag("mount")
    @DisplayName("a separately mounted file reports that it owns another file store")
    void detectsASeparatelyMountedFile() throws IOException {
        final Path mounted = Path.of("/etc/hosts");
        final Path parent = mounted.getParent();
        assumeTrue(parent != null && Files.exists(mounted)
                        && !Files.getFileStore(mounted).equals(Files.getFileStore(parent)),
                "the host does not expose a separately mounted /etc/hosts file");

        assertAll(
                () -> assertThat(DiskFileStore.hasOwnFileStore(mounted)).isTrue(),
                () -> assertThat(DiskFileStore.hasOwnFileStore(this.tempDir.toRealPath())).isFalse());
    }

    @Test
    @Tag("posix")
    @DisplayName("replacement carries a supplementary target group and permissions")
    void carriesASupplementaryGroupAndPermissions() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        assumeTrue(Files.getFileAttributeView(directory, PosixFileAttributeView.class) != null,
                "the temporary file system has no POSIX permissions");
        final GroupPrincipal group = supplementaryGroup();
        assumeTrue(group != null, "the process has no discoverable supplementary group");
        final Path target = directory.resolve("group.ini");
        final Set<PosixFilePermission> permissions = EnumSet.of(PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE, PosixFilePermission.GROUP_READ, PosixFilePermission.GROUP_WRITE);
        Files.write(target, new byte[]{'o'});
        Files.getFileAttributeView(target, PosixFileAttributeView.class).setGroup(group);
        Files.setPosixFilePermissions(target, permissions);

        final WriteOutcome outcome = AtomicFileWriter.of(XiniFileStore.disk()).write(target, new byte[]{'n'});

        assertAll(
                () -> assertThat(outcome.status()).isEqualTo(WriteOutcome.Status.WRITTEN),
                () -> assertThat(Files.readAttributes(target, PosixFileAttributes.class).group())
                        .isEqualTo(group),
                () -> assertThat(Files.getPosixFilePermissions(target)).isEqualTo(permissions));
    }

    @Test
    @DisplayName("disk writing never creates and truncates shorter content")
    void writeNeverCreatesAndTruncates() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        final Path file = directory.resolve("app.ini");
        final XiniFileStore store = XiniFileStore.disk();
        assertThatThrownBy(() -> store.write(file, new byte[0])).isInstanceOf(NoSuchFileException.class);
        Files.writeString(file, "long content", StandardCharsets.UTF_8);

        store.write(file, "new".getBytes(StandardCharsets.UTF_8));

        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("new");
    }

    @Test
    @DisplayName("deleting a missing file is not an error")
    void deleteIgnoresAMissingFile() throws IOException {
        XiniFileStore.disk().delete(this.tempDir.toRealPath().resolve("missing.ini"));
    }

    @Test
    @Tag("symlink")
    @DisplayName("a missing file beneath a linked directory uses the real directory")
    void realPathOfAMissingFileUsesTheRealDirectory() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        final Path real = Files.createDirectory(directory.resolve("real"));
        final Path link = directory.resolve("link");
        try {
            Files.createSymbolicLink(link, real);
        } catch (final UnsupportedOperationException | IOException failure) {
            assumeTrue(false, "symbolic links are unavailable: " + failure.getClass().getSimpleName());
        }

        final Path resolved = XiniFileStore.disk().realPath(link.resolve("new.ini"));

        assertThat(resolved).isEqualTo(real.resolve("new.ini"));
    }

    @Test
    @DisplayName("the disk factory returns one instance and a stable string")
    void diskIsOneInstance() {
        assertAll(
                () -> assertThat(XiniFileStore.disk()).isSameAs(XiniFileStore.disk()),
                () -> assertThat(XiniFileStore.disk()).hasToString("XiniFileStore.disk()"));
    }

    /**
     * Finds a non-primary Linux group that the current process may assign to a temporary file.
     *
     * @return assignable supplementary group, or {@code null} outside Linux or without a named group entry
     * @throws IOException if the process status or group database cannot be read
     */
    @Nullable
    private static GroupPrincipal supplementaryGroup() throws IOException {
        final Path status = Path.of("/proc/self/status");
        final Path groups = Path.of("/etc/group");
        if (!Files.isReadable(status) || !Files.isReadable(groups)) {
            return null;
        }
        String primary = null;
        String supplementary = null;
        for (final String line : Files.readAllLines(status, StandardCharsets.UTF_8)) {
            final StringTokenizer tokens = new StringTokenizer(line);
            if (line.startsWith("Gid:") && tokens.countTokens() > 1) {
                tokens.nextToken();
                primary = tokens.nextToken();
            } else if (line.startsWith("Groups:")) {
                tokens.nextToken();
                while (tokens.hasMoreTokens()) {
                    final String group = tokens.nextToken();
                    if (!group.equals(primary)) {
                        supplementary = group;
                        break;
                    }
                }
            }
        }
        if (supplementary == null) {
            return null;
        }
        for (final String line : Files.readAllLines(groups, StandardCharsets.UTF_8)) {
            final int firstColon = line.indexOf(':');
            final int secondColon = line.indexOf(':', firstColon + 1);
            final int thirdColon = line.indexOf(':', secondColon + 1);
            if (firstColon >= 0 && secondColon >= 0 && thirdColon >= 0
                    && line.substring(secondColon + 1, thirdColon).equals(supplementary)) {
                return groups.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByGroupName(
                        line.substring(0, firstColon));
            }
        }
        return null;
    }
}
