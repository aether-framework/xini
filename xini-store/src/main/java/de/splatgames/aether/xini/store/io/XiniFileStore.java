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

import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

/**
 * Abstracts the file operations required for change detection and atomic writes.
 *
 * <p>An implementation operates on raw bytes and has no knowledge of XINI syntax or values. Operations use exception
 * types, never message text, to distinguish conditions. Implementations are thread-safe, and operations on different
 * files do not block one another.
 *
 * <p>The disk implementation follows symbolic links before a write, creates owner-only sibling temporary files, forces
 * bytes before replacement and performs no non-atomic move. Hosts may implement the interface for controlled storage;
 * every implementation must preserve the contracts of all operations.
 *
 * <h2>Thread safety</h2>
 * Implementations are thread-safe. A compound operation such as {@link AtomicFileWriter#write(Path, byte[])} provides
 * no mutual exclusion; its caller serializes writes to one target when ordering matters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AtomicFileWriter
 * @see ChangeProbe
 */
public interface XiniFileStore {

    /**
     * Returns the shared disk implementation.
     *
     * <p>The returned implementation is stateless and thread-safe. Its string form is
     * {@code XiniFileStore.disk()}.
     *
     * @return the shared disk store
     */
    @NotNull
    @Contract(pure = true)
    static XiniFileStore disk() {
        return DiskFileStore.INSTANCE;
    }

    /**
     * Resolves the path that holds the bytes of a file.
     *
     * <p>Every symbolic link is followed so that replacing the returned path preserves links in the requested path.
     * For a missing file, the existing parent is resolved and the missing file name is appended. The result is
     * absolute.
     *
     * @param file requested file path
     * @return absolute path at which the bytes live or will be created
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws NoSuchFileException if the file and its parent do not exist
     * @throws FileSystemException if {@code file} is a symbolic link without a target
     * @throws IOException if the path cannot be resolved
     */
    @NotNull
    @Blocking
    Path realPath(@NotNull final Path file) throws IOException;

    /**
     * Reports whether a write to the path may be attempted.
     *
     * <p>An existing path is writable only when it is a writable regular file. A missing path is writable when its
     * parent is an existing writable directory. Directories, write-protected files and every I/O failure return
     * {@code false}; no I/O condition is thrown.
     *
     * @param file path to inspect
     * @return whether a write may be attempted
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @Blocking
    boolean isWritable(@NotNull final Path file);

    /**
     * Opens the raw bytes of a file for reading while following symbolic links.
     *
     * <p>The caller closes the returned stream. The disk implementation is not interrupted by the thread interrupt
     * flag while opening or reading the stream.
     *
     * @param file file to read
     * @return newly opened stream
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws NoSuchFileException if the file does not exist
     * @throws IOException if the stream cannot be opened
     */
    @NotNull
    @Blocking
    InputStream newInputStream(@NotNull final Path file) throws IOException;

    /**
     * Creates a new empty sibling temporary file for a target.
     *
     * <p>The generated name does not embed the target's name and is created exclusively. Where permissions are
     * available, the temporary file initially grants read and write access to its owner only. A failed call leaves no
     * file behind.
     *
     * @param target target whose directory receives the temporary file
     * @return path of the newly created file
     * @throws NullPointerException if {@code target} is {@code null}
     * @throws AccessDeniedException if the directory does not allow creation
     * @throws IOException if the file cannot be created
     */
    @NotNull
    @Blocking
    Path createTemp(@NotNull final Path target) throws IOException;

    /**
     * Replaces the complete content of an existing file and forces it to storage.
     *
     * <p>The operation writes from position zero, truncates to {@code bytes.length}, forces content and metadata, and
     * closes its channel. It never creates the file. The array is read during the call and is neither retained nor
     * changed. A failure may leave partial content.
     *
     * @param file existing file to rewrite
     * @param bytes complete new content
     * @throws NullPointerException if {@code file} or {@code bytes} is {@code null}
     * @throws NoSuchFileException if {@code file} does not exist
     * @throws IOException if writing or forcing fails
     */
    @Blocking
    void write(@NotNull final Path file, @NotNull final byte[] bytes) throws IOException;

    /**
     * Restricts a temporary file to the target's access permissions where supported.
     *
     * <p>A missing target leaves the owner-only temporary file owner-only after replacement. A file system without
     * permissions leaves the temporary file unchanged. The operation never leaves the temporary file accessible to more
     * principals than the target. The owner is not changed; if the target's group cannot be assigned, group and other
     * permissions are capped so that target-group principals do not gain access through the other class.
     *
     * @param target target whose permissions are copied
     * @param temp temporary file to restrict
     * @throws NullPointerException if {@code target} or {@code temp} is {@code null}
     * @throws IOException if permissions cannot be read or applied
     */
    @Blocking
    void copyPermissions(@NotNull final Path target, @NotNull final Path temp) throws IOException;

    /**
     * Atomically puts a temporary file in the place of a target.
     *
     * <p>At every instant the target names either the complete prior content or the complete new content. On success,
     * the temporary path no longer exists. On failure, the temporary file still exists and the target is unchanged.
     *
     * @param temp temporary file to put in place
     * @param target destination to replace or create
     * @throws NullPointerException if {@code temp} or {@code target} is {@code null}
     * @throws AtomicMoveNotSupportedException if this target cannot be replaced atomically from its directory
     * @throws AccessDeniedException if replacement is refused because access is denied
     * @throws FileSystemException if the file system refuses replacement for another classified reason
     * @throws IOException if replacement fails
     */
    @Blocking
    void replace(@NotNull final Path temp, @NotNull final Path target) throws IOException;

    /**
     * Forces directory-entry changes to storage where the platform supports it.
     *
     * <p>A platform without the required directory channel semantics performs no operation.
     *
     * @param directory directory whose entries changed
     * @throws NullPointerException if {@code directory} is {@code null}
     * @throws IOException if a supported force operation fails
     */
    @Blocking
    void forceDirectory(@NotNull final Path directory) throws IOException;

    /**
     * Deletes exactly the supplied file if it exists.
     *
     * @param file file to delete
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IOException if an existing file cannot be deleted
     */
    @Blocking
    void delete(@NotNull final Path file) throws IOException;

    /**
     * Waits before another replacement attempt.
     *
     * <p>This operation is the atomic writer's only source of time. Controlled stores may record the duration and
     * return immediately.
     *
     * @param millis number of milliseconds to wait
     * @throws IllegalArgumentException if {@code millis} is negative
     * @throws InterruptedException if the wait is interrupted
     */
    @Blocking
    void sleep(@Range(from = 0, to = Long.MAX_VALUE) final long millis) throws InterruptedException;
}
