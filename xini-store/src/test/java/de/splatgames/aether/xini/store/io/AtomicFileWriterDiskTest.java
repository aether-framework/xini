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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies atomic-writer behavior against the current disk file system.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class AtomicFileWriterDiskTest {

    /**
     * Real-file-system test directory.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("disk writing replaces creates and writes an empty file")
    void replacesCreatesAndEmptiesFiles() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        final AtomicFileWriter writer = AtomicFileWriter.of(XiniFileStore.disk());
        final Path replaced = directory.resolve("replaced.ini");
        Files.writeString(replaced, "old", StandardCharsets.UTF_8);
        final WriteOutcome replacement = writer.write(replaced, "new".getBytes(StandardCharsets.UTF_8));
        final Path created = directory.resolve("created.ini");
        final WriteOutcome creation = writer.write(created, "created".getBytes(StandardCharsets.UTF_8));
        final WriteOutcome emptied = writer.write(replaced, new byte[0]);

        assertAll(
                () -> assertThat(replacement.status()).isEqualTo(WriteOutcome.Status.WRITTEN),
                () -> assertThat(creation.status()).isEqualTo(WriteOutcome.Status.WRITTEN),
                () -> assertThat(emptied.status()).isEqualTo(WriteOutcome.Status.WRITTEN),
                () -> assertThat(Files.readAllBytes(replaced)).isEmpty(),
                () -> assertThat(Files.readString(created, StandardCharsets.UTF_8)).isEqualTo("created"),
                () -> assertThat(fileNames(directory)).containsExactlyInAnyOrder("replaced.ini", "created.ini"),
                () -> assertThat(emptied.fingerprint()).isEqualTo(new FileFingerprint(0,
                        "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")));
    }

    @Test
    @Tag("posix")
    @DisplayName("a newly created target remains owner-only")
    void keepsNewFilesOwnerOnly() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        assumeTrue(Files.getFileAttributeView(directory, PosixFileAttributeView.class) != null,
                "the temporary file system has no POSIX permissions");
        final Path file = directory.resolve("new.ini");

        final WriteOutcome outcome = AtomicFileWriter.of(XiniFileStore.disk()).write(file, new byte[]{'n'});

        assertAll(
                () -> assertThat(outcome.status()).isEqualTo(WriteOutcome.Status.WRITTEN),
                () -> assertThat(Files.getPosixFilePermissions(file)).isEqualTo(EnumSet.of(
                        PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)));
    }

    @Test
    @Tag("file-name")
    @DisplayName("a maximum-length target name still gets a short sibling temporary file")
    void writesThroughALongName() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        final Path file = directory.resolve("x".repeat(255));
        try {
            Files.write(file, new byte[]{'a'});
        } catch (final IOException failure) {
            assumeTrue(false, "the temporary file system rejects a 255-byte component: "
                    + failure.getClass().getSimpleName());
        }

        final WriteOutcome outcome = AtomicFileWriter.of(XiniFileStore.disk()).write(file, new byte[]{'b'});

        assertAll(
                () -> assertThat(outcome.status()).isEqualTo(WriteOutcome.Status.WRITTEN),
                () -> assertThat(Files.readAllBytes(file)).containsExactly((byte) 'b'));
    }

    @Test
    @DisplayName("a concurrent reader sees only complete old or new content")
    void readerNeverSeesPartialContent() throws Exception {
        final Path directory = this.tempDir.toRealPath();
        final Path file = directory.resolve("large.ini");
        final byte[] first = new byte[70_000];
        final byte[] second = new byte[130_000];
        Arrays.fill(first, (byte) 'x');
        Arrays.fill(second, (byte) 'y');
        Files.write(file, first);
        // Windows replaces no file that is open and may refuse to open one that is being replaced; the pause leaves
        // the writer a gap, and a refused read is no partial content
        final boolean windows = "\\".equals(file.getFileSystem().getSeparator());
        final AtomicBoolean stop = new AtomicBoolean();
        final AtomicReference<Throwable> readerFailure = new AtomicReference<>();
        final AtomicInteger reads = new AtomicInteger();
        final AtomicBoolean sawFirst = new AtomicBoolean();
        final AtomicBoolean sawSecond = new AtomicBoolean();
        final CountDownLatch firstRead = new CountDownLatch(1);
        final CountDownLatch secondRead = new CountDownLatch(1);
        final Thread reader = Thread.ofPlatform().daemon(true).name("atomic-file-reader").start(() -> {
            try {
                for (int read = 0; read < 100_000 && !stop.get(); read++) {
                    final byte[] observed;
                    try {
                        observed = Files.readAllBytes(file);
                    } catch (final FileSystemException refused) {
                        if (!windows) {
                            throw refused;
                        }
                        Thread.sleep(5);
                        continue;
                    }
                    if (Arrays.equals(observed, first)) {
                        sawFirst.set(true);
                        firstRead.countDown();
                    } else if (Arrays.equals(observed, second)) {
                        sawSecond.set(true);
                        secondRead.countDown();
                    } else {
                        throw new AssertionError("reader observed partial content of " + observed.length + " bytes");
                    }
                    reads.incrementAndGet();
                    if (windows) {
                        Thread.sleep(5);
                    }
                }
            } catch (final Throwable failure) {
                readerFailure.set(failure);
            }
        });
        try {
            assertThat(reader.isDaemon()).as("reader cannot retain the test fork").isTrue();
            assertThat(firstRead.await(60, TimeUnit.SECONDS)).as("reader observes the original content").isTrue();
            final AtomicFileWriter writer = AtomicFileWriter.of(XiniFileStore.disk());
            final WriteOutcome replacement = writer.write(file, second);
            assertThat(replacement.status()).as("first write: %s", replacement).isEqualTo(WriteOutcome.Status.WRITTEN);
            assertThat(secondRead.await(60, TimeUnit.SECONDS)).as("reader observes replacement content").isTrue();
            for (int write = 1; write < 300; write++) {
                final WriteOutcome outcome = writer.write(file, (write & 1) == 0 ? second : first);
                assertThat(outcome.status()).as("write %s: %s", write, outcome)
                        .isEqualTo(WriteOutcome.Status.WRITTEN);
            }
        } finally {
            stop.set(true);
            reader.join(60_000);
        }

        assertAll(
                () -> assertThat(reader.isAlive()).as("reader ended within ten seconds").isFalse(),
                () -> assertThat(readerFailure.get()).isNull(),
                () -> assertThat(reads).hasPositiveValue(),
                () -> assertThat(sawFirst).isTrue(),
                () -> assertThat(sawSecond).isTrue());
    }

    @Test
    @Tag("symlink")
    @DisplayName("writing through a symbolic link preserves the link and replaces its target")
    void keepsASymbolicLink() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        final Path realDirectory = Files.createDirectory(directory.resolve("real"));
        final Path target = realDirectory.resolve("target.ini");
        final Path link = directory.resolve("link.ini");
        Files.writeString(target, "old", StandardCharsets.UTF_8);
        try {
            Files.createSymbolicLink(link, target);
        } catch (final UnsupportedOperationException | IOException failure) {
            assumeTrue(false, "symbolic links are unavailable: " + failure.getClass().getSimpleName());
        }

        final WriteOutcome outcome = AtomicFileWriter.of(XiniFileStore.disk()).write(link,
                "new".getBytes(StandardCharsets.UTF_8));

        assertAll(
                () -> assertThat(outcome.status()).isEqualTo(WriteOutcome.Status.WRITTEN),
                () -> assertThat(Files.isSymbolicLink(link)).isTrue(),
                () -> assertThat(Files.readString(target, StandardCharsets.UTF_8)).isEqualTo("new"),
                () -> assertThat(fileNames(realDirectory)).containsExactly("target.ini"));
    }

    @Test
    @Tag("symlink")
    @DisplayName("a dangling symbolic link fails without replacing the link")
    void failsOnADanglingLink() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        final Path link = directory.resolve("link.ini");
        try {
            Files.createSymbolicLink(link, directory.resolve("missing.ini"));
        } catch (final UnsupportedOperationException | IOException failure) {
            assumeTrue(false, "symbolic links are unavailable: " + failure.getClass().getSimpleName());
        }

        final WriteOutcome outcome = AtomicFileWriter.of(XiniFileStore.disk()).write(link, new byte[]{'x'});

        assertAll(
                () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.IO_ERROR),
                () -> assertThat(outcome.reason()).isEqualTo("symbolic link without a target"),
                () -> assertThat(Files.isSymbolicLink(link)).isTrue());
    }

    @Test
    @Tag("posix")
    @DisplayName("replacement carries target POSIX permissions across the move")
    void carriesPermissionsOver() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        assumeTrue(Files.getFileAttributeView(directory, PosixFileAttributeView.class) != null,
                "the temporary file system has no POSIX permissions");
        final AtomicFileWriter writer = AtomicFileWriter.of(XiniFileStore.disk());
        final Set<Set<PosixFilePermission>> cases = Set.of(
                EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                        PosixFilePermission.GROUP_READ, PosixFilePermission.GROUP_WRITE,
                        PosixFilePermission.OTHERS_READ, PosixFilePermission.OTHERS_WRITE),
                EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                        PosixFilePermission.GROUP_READ));
        int index = 0;
        for (final Set<PosixFilePermission> permissions : cases) {
            final Path file = directory.resolve("permissions-" + index++ + ".ini");
            Files.write(file, new byte[]{'a'});
            Files.setPosixFilePermissions(file, permissions);

            final WriteOutcome outcome = writer.write(file, new byte[]{'b'});

            assertAll(
                    () -> assertThat(outcome.status()).isEqualTo(WriteOutcome.Status.WRITTEN),
                    () -> assertThat(Files.getPosixFilePermissions(file)).isEqualTo(permissions));
        }
    }

    @Test
    @Tag("posix")
    @DisplayName("a write-protected file and a directory are refused without temporary files")
    void refusesNonWritableTargets() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        assumeTrue(Files.getFileAttributeView(directory, PosixFileAttributeView.class) != null,
                "the temporary file system has no POSIX permissions");
        final Path file = directory.resolve("protected.ini");
        Files.write(file, new byte[]{'a'});
        Files.setPosixFilePermissions(file, EnumSet.of(PosixFilePermission.OWNER_READ));

        final WriteOutcome protectedOutcome = AtomicFileWriter.of(XiniFileStore.disk()).write(file, new byte[]{'b'});
        final WriteOutcome directoryOutcome = AtomicFileWriter.of(XiniFileStore.disk()).write(directory,
                new byte[]{'b'});

        assertAll(
                () -> assertThat(protectedOutcome.failure()).isEqualTo(WriteOutcome.Failure.NOT_WRITABLE),
                () -> assertThat(Files.readAllBytes(file)).containsExactly((byte) 'a'),
                () -> assertThat(directoryOutcome.failure()).isEqualTo(WriteOutcome.Failure.NOT_WRITABLE),
                () -> assertThat(fileNames(directory)).containsExactly("protected.ini"));
    }

    @Test
    @Tag("posix")
    @DisplayName("a non-writable directory rejects a fallback-enabled existing-file write without a temporary file")
    void refusesANonWritableDirectoryWithoutAnInPlaceFallback() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        assumeTrue(Files.getFileAttributeView(directory, PosixFileAttributeView.class) != null,
                "the temporary file system has no POSIX permissions");
        final Path blocked = Files.createDirectory(directory.resolve("blocked"));
        final Path target = blocked.resolve("existing.ini");
        Files.write(target, new byte[]{'o'});
        Files.setPosixFilePermissions(blocked, EnumSet.of(PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_EXECUTE));
        try {
            final WriteOutcome outcome = AtomicFileWriter.of(XiniFileStore.disk()).withInPlaceFallback(true)
                    .write(target, new byte[]{'n'});

            assertAll(
                    () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.NOT_WRITABLE),
                    () -> assertThat(outcome.reason()).isEqualTo("the directory is not writable"),
                    () -> assertThat(outcome.attempts()).isZero(),
                    () -> assertThat(Files.readAllBytes(target)).containsExactly((byte) 'o'),
                    () -> assertThat(fileNames(blocked)).containsExactly("existing.ini"));
        } finally {
            Files.setPosixFilePermissions(blocked, EnumSet.allOf(PosixFilePermission.class));
        }
    }

    @Test
    @Tag("posix")
    @DisplayName("a replacement refusal after temporary creation has a path-free disk reason")
    void replacementRefusalReasonHoldsNoPath() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        assumeTrue(Files.getFileAttributeView(directory, PosixFileAttributeView.class) != null,
                "the temporary file system has no POSIX permissions");
        final Path blocked = Files.createDirectory(directory.resolve("replacement-blocked"));
        final Path target = blocked.resolve("existing.ini");
        Files.write(target, new byte[]{'o'});
        final FaultyFileStore store = new FaultyFileStore(XiniFileStore.disk()).afterCopyPermissions(() -> {
            try {
                Files.setPosixFilePermissions(blocked, EnumSet.of(PosixFilePermission.OWNER_READ,
                        PosixFilePermission.OWNER_EXECUTE));
            } catch (final IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }).onSleep(() -> {
        });
        try {
            final WriteOutcome outcome = AtomicFileWriter.of(store).write(target, new byte[]{'n'});

            assertAll(
                    () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.REPLACE_REFUSED),
                    () -> assertThat(outcome.reason()).doesNotContain(directory.toString()));
        } finally {
            Files.setPosixFilePermissions(blocked, EnumSet.allOf(PosixFilePermission.class));
        }
    }

    @Test
    @Tag("posix")
    @DisplayName("a missing target in a non-writable directory has the unified file reason")
    void reportsTheFileReasonForAMissingTargetInANonWritableDirectory() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        assumeTrue(Files.getFileAttributeView(directory, PosixFileAttributeView.class) != null,
                "the temporary file system has no POSIX permissions");
        final Path blocked = Files.createDirectory(directory.resolve("missing-target-blocked"));
        Files.setPosixFilePermissions(blocked, EnumSet.of(PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_EXECUTE));
        try {
            final WriteOutcome outcome = AtomicFileWriter.of(XiniFileStore.disk()).write(blocked.resolve("new.ini"),
                    new byte[]{'n'});

            assertAll(
                    () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.NOT_WRITABLE),
                    () -> assertThat(outcome.reason()).isEqualTo("the file is not writable"),
                    () -> assertThat(fileNames(blocked)).isEmpty());
        } finally {
            Files.setPosixFilePermissions(blocked, EnumSet.allOf(PosixFilePermission.class));
        }
    }

    @Test
    @DisplayName("an interrupt during channel writing becomes cancellation and keeps the flag")
    void reportsCancellationOnInterrupt() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        final Path file = directory.resolve("app.ini");
        Files.writeString(file, "old", StandardCharsets.UTF_8);
        try {
            Thread.currentThread().interrupt();

            final WriteOutcome outcome = AtomicFileWriter.of(XiniFileStore.disk()).write(file, new byte[]{'n'});

            assertAll(
                    () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.CANCELLED),
                    () -> assertThat(Thread.currentThread().isInterrupted()).isTrue(),
                    () -> assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("old"),
                    () -> assertThat(fileNames(directory)).containsExactly("app.ini"));
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @Tag("hardlink")
    @DisplayName("atomic replacement leaves another hard link on the old content")
    void keepsTheOldContentOfAHardLink() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        final Path file = directory.resolve("one.ini");
        final Path link = directory.resolve("two.ini");
        Files.writeString(file, "old", StandardCharsets.UTF_8);
        try {
            Files.createLink(link, file);
        } catch (final UnsupportedOperationException | IOException failure) {
            assumeTrue(false, "hard links are unavailable: " + failure.getClass().getSimpleName());
        }

        final WriteOutcome outcome = AtomicFileWriter.of(XiniFileStore.disk()).write(file,
                "new".getBytes(StandardCharsets.UTF_8));

        assertAll(
                () -> assertThat(outcome.status()).isEqualTo(WriteOutcome.Status.WRITTEN),
                () -> assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("new"),
                () -> assertThat(Files.readString(link, StandardCharsets.UTF_8)).isEqualTo("old"));
    }

    @Test
    @Tag("windows")
    @DisplayName("Windows replacement retries after an open handle is closed")
    void retriesWhileAHandleIsOpen() throws IOException {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"), "the scenario requires Windows sharing");
        final Path directory = this.tempDir.toRealPath();
        final Path file = directory.resolve("app.ini");
        Files.writeString(file, "old", StandardCharsets.UTF_8);
        try (RandomAccessFile handle = new RandomAccessFile(file.toFile(), "rw")) {
            final FaultyFileStore store = new FaultyFileStore(XiniFileStore.disk()).onSleep(() -> {
                try {
                    handle.close();
                } catch (final IOException failure) {
                    throw new UncheckedIOException(failure);
                }
            });

            final WriteOutcome outcome = AtomicFileWriter.of(store).write(file,
                    "new".getBytes(StandardCharsets.UTF_8));

            assertAll(
                    () -> assertThat(outcome.status()).isEqualTo(WriteOutcome.Status.WRITTEN),
                    () -> assertThat(outcome.attempts()).isEqualTo(2),
                    () -> assertThat(store.sleeps()).containsExactly(10L));
        }
    }

    /**
     * Lists one directory's file names while closing the directory stream.
     *
     * @param directory directory to inspect
     * @return names of direct children
     * @throws IOException if the directory cannot be listed
     */
    @NotNull
    private static List<String> fileNames(@NotNull final Path directory) throws IOException {
        try (Stream<Path> paths = Files.list(directory)) {
            return paths.map(path -> path.getFileName().toString()).toList();
        }
    }

    @Test
    @Tag("symlink")
    @DisplayName("symbolic-link failure reasons contain no temporary-directory path")
    void reasonsHoldNoPath() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        final Path dangling = directory.resolve("dangling.ini");
        final Path first = directory.resolve("first.ini");
        final Path second = directory.resolve("second.ini");
        try {
            Files.createSymbolicLink(dangling, directory.resolve("missing.ini"));
            Files.createSymbolicLink(first, second);
            Files.createSymbolicLink(second, first);
        } catch (final UnsupportedOperationException | IOException failure) {
            assumeTrue(false, "symbolic links are unavailable: " + failure.getClass().getSimpleName());
        }

        final WriteOutcome danglingOutcome = AtomicFileWriter.of(XiniFileStore.disk()).write(dangling, new byte[]{'x'});
        final WriteOutcome loopOutcome = AtomicFileWriter.of(XiniFileStore.disk()).write(first, new byte[]{'x'});

        assertAll(
                () -> assertThat(danglingOutcome.reason()).doesNotContain(directory.toString()),
                () -> assertThat(loopOutcome.reason()).doesNotContain(directory.toString()));
    }

    @Test
    @DisplayName("a non-directory parent reason contains no temporary-directory path")
    void fileParentReasonHoldsNoPath() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        final Path parent = directory.resolve("parent.ini");
        Files.write(parent, new byte[]{'x'});

        final WriteOutcome outcome = AtomicFileWriter.of(XiniFileStore.disk()).write(parent.resolve("child.ini"),
                new byte[]{'x'});

        assertThat(outcome.reason()).doesNotContain(directory.toString());
    }
}
