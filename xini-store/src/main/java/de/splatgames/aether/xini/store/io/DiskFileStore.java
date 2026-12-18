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

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * Implements the file-store seam with {@code java.nio.file} operations.
 *
 * <p>The fixed-size temporary name avoids exceeding a file system's component limit when the target name already uses
 * that limit. Temporary files are created owner-only before content is written and acquire target permissions only
 * afterwards.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DiskFileStore implements XiniFileStore {

    /**
     * Cryptographically strong process-wide source for unpredictable temporary names.
     */
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Shared stateless disk store.
     */
    static final DiskFileStore INSTANCE = new DiskFileStore();

    /**
     * Maximum exclusive-name attempts for one temporary file.
     */
    private static final int TEMP_ATTEMPTS = 3;

    /**
     * Supplies the random suffix of each temporary name.
     */
    @NotNull
    private final LongSupplier names;

    /**
     * Creates the shared store with unpredictable temporary names.
     */
    private DiskFileStore() {
        this(RANDOM::nextLong);
    }

    /**
     * Creates a disk store with a controlled temporary-name source.
     *
     * @param names source of suffix bits, called once per attempt
     * @throws NullPointerException if {@code names} is {@code null}
     */
    DiskFileStore(@NotNull final LongSupplier names) {
        this.names = Objects.requireNonNull(names, "names");
    }

    /**
     * Resolves an existing path fully or resolves the parent of a missing path.
     *
     * @param file requested path
     * @return absolute resolved path
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws FileSystemException if {@code file} is a symbolic link without a target
     * @throws IOException if resolution fails
     */
    @NotNull
    @Override
    public Path realPath(@NotNull final Path file) throws IOException {
        Objects.requireNonNull(file, "file");
        try {
            return file.toRealPath();
        } catch (final NoSuchFileException missing) {
            if (Files.isSymbolicLink(file)) {
                throw new FileSystemException(file.toString(), null, "symbolic link without a target");
            }
            final Path absolute = file.toAbsolutePath();
            final Path parent = absolute.getParent();
            if (parent == null) {
                throw missing;
            }
            return parent.toRealPath().resolve(absolute.getFileName());
        }
    }

    /**
     * Checks the target kind and the applicable write permission without throwing for I/O conditions.
     *
     * @param file path to inspect
     * @return whether a write may be attempted
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @Override
    public boolean isWritable(@NotNull final Path file) {
        Objects.requireNonNull(file, "file");
        if (Files.exists(file)) {
            return Files.isRegularFile(file) && Files.isWritable(file);
        }
        final Path parent = file.toAbsolutePath().getParent();
        return parent != null && Files.isDirectory(parent) && Files.isWritable(parent);
    }

    /**
     * Opens an ordinary JDK input stream.
     *
     * @param file file to open
     * @return newly opened stream
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IOException if opening fails
     */
    @NotNull
    @Override
    public InputStream newInputStream(@NotNull final Path file) throws IOException {
        Objects.requireNonNull(file, "file");
        return Files.newInputStream(file);
    }

    /**
     * Creates an exclusively named sibling, trying at most three random names.
     *
     * @param target target whose directory receives the file
     * @return newly created sibling path
     * @throws NullPointerException if {@code target} is {@code null}
     * @throws NoSuchFileException if the absolute target has no parent
     * @throws IOException if no candidate can be created
     */
    @NotNull
    @Override
    public Path createTemp(@NotNull final Path target) throws IOException {
        Objects.requireNonNull(target, "target");
        final Path parent = target.toAbsolutePath().getParent();
        if (parent == null) {
            throw new NoSuchFileException(target.toString());
        }
        FileAlreadyExistsException collision = null;
        for (int attempt = 0; attempt < TEMP_ATTEMPTS; attempt++) {
            final String name = ".xini-" + String.format(Locale.ROOT, "%016x", this.names.getAsLong()) + ".tmp";
            final Path candidate = parent.resolve(name);
            try {
                if (Files.getFileAttributeView(parent, PosixFileAttributeView.class) != null) {
                    return Files.createFile(candidate, PosixFilePermissions.asFileAttribute(
                            EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)));
                }
                return restricted(target, Files.createFile(candidate));
            } catch (final FileAlreadyExistsException exists) {
                collision = exists;
            }
        }
        throw Objects.requireNonNull(collision, "collision");
    }

    /**
     * Rewrites and forces an existing file through one channel.
     *
     * @param file existing file
     * @param bytes complete replacement content
     * @throws NullPointerException if {@code file} or {@code bytes} is {@code null}
     * @throws IOException if writing or forcing fails
     */
    @Override
    public void write(@NotNull final Path file, @NotNull final byte[] bytes) throws IOException {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(bytes, "bytes");
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
            final ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
            channel.truncate(bytes.length);
            channel.force(true);
        }
    }

    /**
     * Applies target permission bits and protects against a group mismatch.
     *
     * @param target target whose permissions are copied
     * @param temp temporary file receiving the permissions
     * @throws NullPointerException if {@code target} or {@code temp} is {@code null}
     * @throws IOException if attributes cannot be read or changed
     */
    @Override
    public void copyPermissions(@NotNull final Path target, @NotNull final Path temp) throws IOException {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(temp, "temp");
        final PosixFileAttributeView tempView = Files.getFileAttributeView(temp, PosixFileAttributeView.class);
        if (!Files.exists(target)) {
            return;
        }
        if (tempView == null) {
            final AclFileAttributeView targetAcl = Files.getFileAttributeView(target, AclFileAttributeView.class);
            final AclFileAttributeView tempAcl = Files.getFileAttributeView(temp, AclFileAttributeView.class);
            if (targetAcl != null && tempAcl != null) {
                copyAcl(targetAcl, tempAcl);
            }
            return;
        }
        final PosixFileAttributes targetAttributes = Files.readAttributes(target, PosixFileAttributes.class);
        final PosixFileAttributes tempAttributes = Files.readAttributes(temp, PosixFileAttributes.class);
        boolean groupSet = targetAttributes.group().equals(tempAttributes.group());
        if (!groupSet) {
            try {
                tempView.setGroup(targetAttributes.group());
                groupSet = true;
            } catch (final IOException ignored) {
                groupSet = false;
            }
        }
        Files.setPosixFilePermissions(temp, permissionsFor(targetAttributes.permissions(), groupSet));
    }

    /**
     * Gives a new temporary file the access list of its target before any content is written.
     *
     * @param target target whose access list is copied
     * @param temp empty temporary file
     * @return {@code temp}
     * @throws IOException if the access list cannot be read or applied; the temporary file is deleted first
     */
    @NotNull
    private Path restricted(@NotNull final Path target, @NotNull final Path temp) throws IOException {
        try {
            this.copyPermissions(target, temp);
        } catch (final IOException failure) {
            try {
                Files.deleteIfExists(temp);
            } catch (final IOException cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
        return temp;
    }

    /**
     * Copies an access list, unless both files have the same one.
     *
     * <p>A file that inherits everything from its directory gives the temporary file the same list, which is then left
     * alone and keeps inheriting. An empty list is never copied: the platform reports it also for a file without any
     * restriction, and applied to the temporary file it would lock everyone out.
     *
     * @param target access list of the target
     * @param temp access list of the temporary file
     * @throws IOException if an access list cannot be read or applied
     */
    static void copyAcl(@NotNull final AclFileAttributeView target, @NotNull final AclFileAttributeView temp)
            throws IOException {
        final List<AclEntry> wanted = target.getAcl();
        if (!wanted.isEmpty() && !wanted.equals(temp.getAcl())) {
            temp.setAcl(wanted);
        }
    }

    /**
     * Copies permission bits and prevents a group mismatch from widening access through the other class.
     *
     * @param target target permission bits
     * @param groupSet whether the target group applies to the temporary file
     * @return independent permission set safe for the temporary file
     * @throws NullPointerException if {@code target} is {@code null}
     */
    @NotNull
    static Set<PosixFilePermission> permissionsFor(@NotNull final Set<PosixFilePermission> target,
                                                   final boolean groupSet) {
        Objects.requireNonNull(target, "target");
        final Set<PosixFilePermission> permissions = EnumSet.noneOf(PosixFilePermission.class);
        permissions.addAll(target);
        if (!groupSet) {
            permissions.remove(PosixFilePermission.GROUP_READ);
            permissions.remove(PosixFilePermission.GROUP_WRITE);
            permissions.remove(PosixFilePermission.GROUP_EXECUTE);
            removeOtherPermissionUnlessGroupAllows(permissions, target, PosixFilePermission.OTHERS_READ,
                    PosixFilePermission.GROUP_READ);
            removeOtherPermissionUnlessGroupAllows(permissions, target, PosixFilePermission.OTHERS_WRITE,
                    PosixFilePermission.GROUP_WRITE);
            removeOtherPermissionUnlessGroupAllows(permissions, target, PosixFilePermission.OTHERS_EXECUTE,
                    PosixFilePermission.GROUP_EXECUTE);
        }
        return permissions;
    }

    /**
     * Removes one other-class permission when the target's group class did not grant its corresponding access.
     *
     * <p>Without the target group, its members fall through to the other class. Capping that class by the prior group
     * class prevents them from gaining access merely because assigning the group failed.
     *
     * @param permissions permissions being restricted
     * @param target original target permissions
     * @param otherPermission other-class permission to remove when necessary
     * @param groupPermission corresponding target group permission
     */
    private static void removeOtherPermissionUnlessGroupAllows(@NotNull final Set<PosixFilePermission> permissions,
                                                                @NotNull final Set<PosixFilePermission> target,
                                                                @NotNull final PosixFilePermission otherPermission,
                                                                @NotNull final PosixFilePermission groupPermission) {
        if (!target.contains(groupPermission)) {
            permissions.remove(otherPermission);
        }
    }

    /**
     * Performs a single atomic replacement and translates a detected single-file mount.
     *
     * @param temp temporary file
     * @param target target to replace
     * @throws NullPointerException if {@code temp} or {@code target} is {@code null}
     * @throws IOException if replacement fails
     */
    @Override
    public void replace(@NotNull final Path temp, @NotNull final Path target) throws IOException {
        Objects.requireNonNull(temp, "temp");
        Objects.requireNonNull(target, "target");
        try {
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (final FileSystemException failure) {
            if (isPlainMoveFailure(failure)) {
                throw moveFailure(failure, hasOwnFileStore(target));
            }
            throw failure;
        }
    }

    /**
     * Reports whether a move failure has no more-specific file-system exception type.
     *
     * @param failure move failure to classify
     * @return whether {@code failure} is exactly {@link FileSystemException}
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    static boolean isPlainMoveFailure(@NotNull final FileSystemException failure) {
        return Objects.requireNonNull(failure, "failure").getClass() == FileSystemException.class;
    }

    /**
     * Classifies a plain move failure when the target is a mount point with its own file store.
     *
     * @param failure original plain file-system failure
     * @param ownFileStore whether the target occupies another file store than its directory
     * @return the original failure, or a non-atomic-move failure carrying it as suppressed
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    @NotNull
    static IOException moveFailure(@NotNull final FileSystemException failure, final boolean ownFileStore) {
        Objects.requireNonNull(failure, "failure");
        if (!ownFileStore) {
            return failure;
        }
        final AtomicMoveNotSupportedException translated = new AtomicMoveNotSupportedException(
                failure.getFile(), failure.getOtherFile(), failure.getReason());
        translated.addSuppressed(failure);
        return translated;
    }

    /**
     * Detects a target mounted separately from its containing directory.
     *
     * @param target target of a failed move
     * @return whether the target and parent report distinct file stores
     */
    static boolean hasOwnFileStore(@NotNull final Path target) {
        final Path parent = target.getParent();
        if (parent == null || !Files.exists(target)) {
            return false;
        }
        try {
            return !Files.getFileStore(target).equals(Files.getFileStore(parent));
        } catch (final IOException ignored) {
            return false;
        }
    }

    /**
     * Forces a POSIX directory and otherwise performs no operation.
     *
     * @param directory directory to force
     * @throws NullPointerException if {@code directory} is {@code null}
     * @throws IOException if forcing a supported directory fails
     */
    @Override
    public void forceDirectory(@NotNull final Path directory) throws IOException {
        Objects.requireNonNull(directory, "directory");
        if (Files.getFileAttributeView(directory, PosixFileAttributeView.class) == null) {
            return;
        }
        try (FileChannel channel = FileChannel.open(directory, StandardOpenOption.READ)) {
            channel.force(true);
        }
    }

    /**
     * Deletes one path if present.
     *
     * @param file path to delete
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IOException if deletion fails
     */
    @Override
    public void delete(@NotNull final Path file) throws IOException {
        Objects.requireNonNull(file, "file");
        Files.deleteIfExists(file);
    }

    /**
     * Delegates retry waiting to the thread scheduler.
     *
     * @param millis milliseconds to wait
     * @throws IllegalArgumentException if {@code millis} is negative
     * @throws InterruptedException if interrupted
     */
    @Override
    public void sleep(final long millis) throws InterruptedException {
        Thread.sleep(millis);
    }

    /**
     * Returns the public factory expression for the singleton.
     *
     * @return {@code XiniFileStore.disk()}
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniFileStore.disk()";
    }
}
