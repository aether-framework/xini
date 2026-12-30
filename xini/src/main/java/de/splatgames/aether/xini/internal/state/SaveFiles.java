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
package de.splatgames.aether.xini.internal.state;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.store.io.XiniFileStore;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lets one configuration save disk files and in-memory files through the same store operations.
 *
 * <p>A memory name may not be a legal path, so every bound in-memory file is reached through a made-up absolute path:
 * an index in a directory whose random name exists on no disk. Operations on these paths, and on the temporary files
 * beside them, stay in this object; every other path goes to the disk store.
 *
 * <p>A memory file is bound once, to the set it was loaded from. Deleting it there later is therefore seen as a
 * deleted file, and not answered by another set that holds the same name.
 *
 * <h2>Thread safety</h2>
 * Instances are thread-safe. The operations of one save are not atomic as a group; the configuration serializes them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SaveFiles implements XiniFileStore {

    /**
     * Made-up directory of storage that several configurations share.
     *
     * @since 0.2.0
     */
    @NotNull
    private static final String SHARED = "xini-memory";

    /**
     * Store of every path that is not made up here.
     */
    @NotNull
    private final XiniFileStore disk;

    /**
     * Made-up directory of all in-memory files.
     */
    @NotNull
    private final Path directory;

    /**
     * Made-up path by bound resource.
     */
    @NotNull
    private final Map<ResourceId, Path> paths;

    /**
     * Storage behind every made-up path.
     */
    @NotNull
    private final Map<Path, Slot> slots;

    /**
     * Content of temporary files that will replace an in-memory file.
     */
    @NotNull
    private final Map<Path, byte[]> temporaries;

    /**
     * Creates a store without in-memory files.
     *
     * @param disk store of disk files
     * @throws NullPointerException if {@code disk} is {@code null}
     */
    public SaveFiles(@NotNull final XiniFileStore disk) {
        this.disk = Objects.requireNonNull(disk, "disk");
        final Path root = Objects.requireNonNull(Path.of("").toAbsolutePath().getRoot(), "root of an absolute path");
        this.directory = root.resolve("xini-memory-" + UUID.randomUUID());
        this.paths = new ConcurrentHashMap<>();
        this.slots = new ConcurrentHashMap<>();
        this.temporaries = new ConcurrentHashMap<>();
    }

    /**
     * Binds one in-memory resource to its storage.
     *
     * <p>Binding a resource again replaces the storage and keeps the path.
     *
     * @param resource resource of a loaded in-memory file
     * @param slot storage of the file
     * @throws NullPointerException if an argument is {@code null}
     */
    public void bind(@NotNull final ResourceId resource, @NotNull final Slot slot) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(slot, "slot");
        synchronized (this.paths) {
            final Path known = this.paths.get(resource);
            final String storage = slot.storage();
            final Path path = known != null ? known : storage == null
                    ? this.directory.resolve(Integer.toString(this.paths.size()))
                    : this.directory.resolveSibling(SHARED).resolve(storage);
            this.slots.put(path, slot);
            this.paths.put(resource, path);
        }
    }

    /**
     * Returns the path under which a resource is saved.
     *
     * @param resource loaded resource
     * @return disk path, made-up path of a bound in-memory file, or null for a resource without storage
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @Nullable
    public Path path(@NotNull final ResourceId resource) {
        final Path bound = this.paths.get(Objects.requireNonNull(resource, "resource"));
        return bound == null ? resource.toPath() : bound;
    }

    /**
     * Returns the bound in-memory files that must not be written now.
     *
     * @return new list in no particular order
     */
    @NotNull
    public List<ResourceId> readOnly() {
        final List<ResourceId> result = new ArrayList<>();
        for (final Map.Entry<ResourceId, Path> entry : this.paths.entrySet()) {
            final Slot slot = this.slots.get(entry.getValue());
            if (slot != null && !slot.isWritable()) {
                result.add(entry.getKey());
            }
        }
        return result;
    }

    /**
     * Resolves links of a disk path; an in-memory file has none.
     *
     * @param file path to resolve
     * @return real path
     * @throws IOException if a disk path cannot be resolved
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    @Blocking
    @Override
    public Path realPath(@NotNull final Path file) throws IOException {
        return isMemory(file) ? file : this.disk.realPath(file);
    }

    /**
     * Reports whether a file may be written.
     *
     * @param file real path
     * @return writability of the disk file or of the in-memory name
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @Blocking
    @Override
    public boolean isWritable(@NotNull final Path file) {
        if (!isMemory(file)) {
            return this.disk.isWritable(file);
        }
        final Slot slot = this.slots.get(file);
        return slot != null && slot.isWritable();
    }

    /**
     * Opens the current content of a file.
     *
     * @param file path to read
     * @return open stream
     * @throws NoSuchFileException if an in-memory file is gone
     * @throws IOException if the file cannot be read
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    @Blocking
    @Override
    public InputStream newInputStream(@NotNull final Path file) throws IOException {
        if (!isMemory(file)) {
            return this.disk.newInputStream(file);
        }
        final byte[] temporary = this.temporaries.get(file);
        if (temporary != null) {
            return new ByteArrayInputStream(temporary);
        }
        final Slot slot = this.slots.get(file);
        final byte[] bytes = slot == null ? null : slot.read();
        if (bytes == null) {
            throw new NoSuchFileException("in-memory file");
        }
        return new ByteArrayInputStream(bytes);
    }

    /**
     * Creates an empty temporary file beside a target.
     *
     * @param target file to be replaced
     * @return path of the temporary file
     * @throws IOException if the disk file cannot be created
     * @throws NullPointerException if {@code target} is {@code null}
     */
    @NotNull
    @Blocking
    @Override
    public Path createTemp(@NotNull final Path target) throws IOException {
        if (!isMemory(target)) {
            return this.disk.createTemp(target);
        }
        final Path temporary = this.directory.resolve("temporary-" + UUID.randomUUID());
        this.temporaries.put(temporary, new byte[0]);
        return temporary;
    }

    /**
     * Writes the complete content of a file.
     *
     * @param file temporary file, or a target that is rewritten in place
     * @param bytes content to write
     * @throws IOException if writing fails
     * @throws NullPointerException if an argument is {@code null}
     */
    @Blocking
    @Override
    public void write(@NotNull final Path file, @NotNull final byte[] bytes) throws IOException {
        if (!isMemory(file)) {
            this.disk.write(file, bytes);
            return;
        }
        final byte[] copy = Objects.requireNonNull(bytes, "bytes").clone();
        if (this.temporaries.replace(file, copy) == null) {
            this.slot(file).write(copy);
        }
    }

    /**
     * Copies permissions between disk files; in-memory files have none.
     *
     * @param target file to be replaced
     * @param temp temporary file
     * @throws IOException if copying fails
     * @throws NullPointerException if an argument is {@code null}
     */
    @Blocking
    @Override
    public void copyPermissions(@NotNull final Path target, @NotNull final Path temp) throws IOException {
        Objects.requireNonNull(temp, "temp");
        if (!isMemory(target)) {
            this.disk.copyPermissions(target, temp);
        }
    }

    /**
     * Replaces a file with a temporary file in one step.
     *
     * @param temp complete temporary file
     * @param target file to replace
     * @throws NoSuchFileException if an in-memory temporary file is gone
     * @throws IOException if the file cannot be replaced
     * @throws NullPointerException if an argument is {@code null}
     */
    @Blocking
    @Override
    public void replace(@NotNull final Path temp, @NotNull final Path target) throws IOException {
        Objects.requireNonNull(temp, "temp");
        if (!isMemory(target)) {
            this.disk.replace(temp, target);
            return;
        }
        final byte[] bytes = this.temporaries.remove(temp);
        if (bytes == null) {
            throw new NoSuchFileException("in-memory temporary file");
        }
        this.slot(target).write(bytes);
    }

    /**
     * Makes a replaced disk file durable.
     *
     * @param parent directory to force
     * @throws IOException if forcing fails
     * @throws NullPointerException if {@code parent} is {@code null}
     */
    @Blocking
    @Override
    public void forceDirectory(@NotNull final Path parent) throws IOException {
        if (!this.directory.equals(Objects.requireNonNull(parent, "parent"))) {
            this.disk.forceDirectory(parent);
        }
    }

    /**
     * Deletes a temporary file.
     *
     * @param file file to delete
     * @throws IOException if deletion fails
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @Blocking
    @Override
    public void delete(@NotNull final Path file) throws IOException {
        if (isMemory(file)) {
            this.temporaries.remove(file);
        } else {
            this.disk.delete(file);
        }
    }

    /**
     * Waits before a replacement is tried again.
     *
     * @param millis waiting time in milliseconds
     * @throws InterruptedException if the thread is interrupted
     */
    @Blocking
    @Override
    public void sleep(final long millis) throws InterruptedException {
        this.disk.sleep(millis);
    }

    /**
     * Returns a summary without names and content.
     *
     * @return number of bound in-memory files
     */
    @NotNull
    @Override
    public String toString() {
        return "SaveFiles[" + this.paths.size() + " in memory]";
    }

    /**
     * Reports whether a path was made up here.
     *
     * @param file path to check
     * @return whether the path lies in the made-up directory
     * @throws NullPointerException if {@code file} is {@code null}
     */
    private boolean isMemory(@NotNull final Path file) {
        final Path parent = Objects.requireNonNull(file, "file").getParent();
        return this.directory.equals(parent) || this.directory.resolveSibling(SHARED).equals(parent);
    }

    /**
     * Returns the storage of a bound path.
     *
     * @param file made-up path
     * @return bound storage
     * @throws NoSuchFileException if the path is not bound
     */
    @NotNull
    private Slot slot(@NotNull final Path file) throws NoSuchFileException {
        final Slot slot = this.slots.get(file);
        if (slot == null) {
            throw new NoSuchFileException("in-memory file");
        }
        return slot;
    }

    /**
     * Stores one in-memory file of a configuration.
     *
     * <p>Implementations are thread-safe, and {@link #write(byte[])} replaces the content in one step.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Slot {

        /**
         * Names the storage, so that saves of every configuration over it wait for each other.
         *
         * @return the name, a legal file name, or {@code null} for storage that one configuration holds alone
         * @since 0.2.0
         */
        @Nullable
        default String storage() {
            return null;
        }

        /**
         * Returns the current content.
         *
         * @return stored bytes that the caller must not change, or null for a missing file
         */
        byte @Nullable [] read();

        /**
         * Reports whether a configuration may write the file.
         *
         * @return writability of the file name
         */
        boolean isWritable();

        /**
         * Replaces the content, or creates the file.
         *
         * @param bytes new content, owned by the storage afterwards
         * @throws NullPointerException if {@code bytes} is {@code null}
         */
        void write(@NotNull final byte[] bytes);
    }
}
