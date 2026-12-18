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
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.LongConsumer;

/**
 * Provides a locked in-memory file-store fixture with recorded effects.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MemoryFileStore implements XiniFileStore {

    /**
     * Lock guarding every mutable fixture field.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Current byte content in deterministic path order.
     */
    @NotNull
    private final Map<Path, byte[]> files = new LinkedHashMap<>();

    /**
     * Paths treated as not writable.
     */
    @NotNull
    private final Set<Path> readOnly = new LinkedHashSet<>();

    /**
     * Temporary paths returned by the fixture.
     */
    @NotNull
    private final List<Path> created = new ArrayList<>();

    /**
     * Paths passed to delete.
     */
    @NotNull
    private final List<Path> deleted = new ArrayList<>();

    /**
     * Directories passed to force.
     */
    @NotNull
    private final List<Path> forcedDirectories = new ArrayList<>();

    /**
     * Retry delays requested by the writer.
     */
    @NotNull
    private final List<Long> sleeps = new ArrayList<>();

    /**
     * Counter used for deterministic temporary names.
     */
    private long nextTemp = 1;

    /**
     * Whether temporary creation deliberately violates the seam for an invariant test.
     */
    private boolean returnTargetAsTemp;

    /**
     * Optional callback run for each requested delay.
     */
    @NotNull
    private LongConsumer sleepAction = ignored -> {
    };

    /**
     * Optional stream returned by the next input-open call.
     */
    @Nullable
    private InputStream nextInputStream;

    /**
     * Creates an empty fixture.
     */
    public MemoryFileStore() {
    }

    /**
     * Normalizes a path to the fixture's key form.
     *
     * @param file path to normalize
     * @return absolute normalized path
     */
    @NotNull
    private static Path key(@NotNull final Path file) {
        return file.toAbsolutePath().normalize();
    }

    /**
     * Returns the fixture key without consulting a real file system.
     *
     * @param file requested path
     * @return absolute normalized path
     */
    @NotNull
    @Override
    public Path realPath(@NotNull final Path file) {
        return key(Objects.requireNonNull(file, "file"));
    }

    /**
     * Reports whether the normalized path is absent from the read-only set.
     *
     * @param file path to inspect
     * @return whether writes are allowed
     */
    @Override
    public boolean isWritable(@NotNull final Path file) {
        final Path normalized = key(Objects.requireNonNull(file, "file"));
        synchronized (this.lock) {
            return !this.readOnly.contains(normalized);
        }
    }

    /**
     * Opens a defensive copy of stored bytes.
     *
     * @param file file to read
     * @return stream over a copied array
     * @throws NoSuchFileException if the path has no entry
     */
    @NotNull
    @Override
    public InputStream newInputStream(@NotNull final Path file) throws IOException {
        Objects.requireNonNull(file, "file");
        synchronized (this.lock) {
            if (this.nextInputStream != null) {
                final InputStream result = this.nextInputStream;
                this.nextInputStream = null;
                return result;
            }
        }
        final byte[] content = this.bytes(file);
        if (content == null) {
            throw new NoSuchFileException(key(file).toString());
        }
        return new ByteArrayInputStream(content);
    }

    /**
     * Creates a deterministic empty sibling temporary entry.
     *
     * @param target target whose directory receives the entry
     * @return newly created temporary path
     */
    @NotNull
    @Override
    public Path createTemp(@NotNull final Path target) {
        final Path normalized = key(Objects.requireNonNull(target, "target"));
        synchronized (this.lock) {
            if (this.returnTargetAsTemp) {
                return normalized;
            }
            final Path temp = normalized.getParent().resolve(String.format(".xini-%016x.tmp", this.nextTemp++));
            this.files.put(temp, new byte[0]);
            this.created.add(temp);
            return temp;
        }
    }

    /**
     * Replaces an existing entry with a defensive copy.
     *
     * @param file existing entry
     * @param bytes complete content
     * @throws NoSuchFileException if the entry does not exist
     */
    @Override
    public void write(@NotNull final Path file, @NotNull final byte[] bytes) throws IOException {
        final Path normalized = key(Objects.requireNonNull(file, "file"));
        Objects.requireNonNull(bytes, "bytes");
        synchronized (this.lock) {
            if (!this.files.containsKey(normalized)) {
                throw new NoSuchFileException(normalized.toString());
            }
            this.files.put(normalized, Arrays.copyOf(bytes, bytes.length));
        }
    }

    /**
     * Performs no work because the fixture models no permissions.
     *
     * @param target target whose permissions would be copied
     * @param temp temporary entry
     */
    @Override
    public void copyPermissions(@NotNull final Path target, @NotNull final Path temp) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(temp, "temp");
    }

    /**
     * Moves a temporary entry to the target under the fixture lock.
     *
     * @param temp temporary entry
     * @param target destination entry
     * @throws NoSuchFileException if the temporary entry does not exist
     */
    @Override
    public void replace(@NotNull final Path temp, @NotNull final Path target) throws IOException {
        final Path normalizedTemp = key(Objects.requireNonNull(temp, "temp"));
        final Path normalizedTarget = key(Objects.requireNonNull(target, "target"));
        synchronized (this.lock) {
            final byte[] content = this.files.remove(normalizedTemp);
            if (content == null) {
                throw new NoSuchFileException(normalizedTemp.toString());
            }
            this.files.put(normalizedTarget, content);
        }
    }

    /**
     * Records one forced directory.
     *
     * @param directory directory to record
     */
    @Override
    public void forceDirectory(@NotNull final Path directory) {
        final Path normalized = key(Objects.requireNonNull(directory, "directory"));
        synchronized (this.lock) {
            this.forcedDirectories.add(normalized);
        }
    }

    /**
     * Removes one entry and records the exact path supplied.
     *
     * @param file entry to remove
     */
    @Override
    public void delete(@NotNull final Path file) {
        final Path normalized = key(Objects.requireNonNull(file, "file"));
        synchronized (this.lock) {
            this.files.remove(normalized);
            this.deleted.add(normalized);
        }
    }

    /**
     * Records a delay and runs the configured callback without waiting.
     *
     * @param millis delay to record
     */
    @Override
    public void sleep(final long millis) {
        final LongConsumer action;
        synchronized (this.lock) {
            this.sleeps.add(millis);
            action = this.sleepAction;
        }
        action.accept(millis);
    }

    /**
     * Creates or replaces an entry with copied bytes.
     *
     * @param file entry path
     * @param bytes content to copy
     */
    public void put(@NotNull final Path file, @NotNull final byte[] bytes) {
        final Path normalized = key(Objects.requireNonNull(file, "file"));
        Objects.requireNonNull(bytes, "bytes");
        synchronized (this.lock) {
            this.files.put(normalized, Arrays.copyOf(bytes, bytes.length));
        }
    }

    /**
     * Returns a defensive copy of one entry.
     *
     * @param file entry path
     * @return copied bytes, or {@code null} when missing
     */
    @Nullable
    public byte[] bytes(@NotNull final Path file) {
        final Path normalized = key(Objects.requireNonNull(file, "file"));
        synchronized (this.lock) {
            final byte[] content = this.files.get(normalized);
            return content == null ? null : Arrays.copyOf(content, content.length);
        }
    }

    /**
     * Marks a path as not writable.
     *
     * @param file path to mark
     */
    public void readOnly(@NotNull final Path file) {
        synchronized (this.lock) {
            this.readOnly.add(key(Objects.requireNonNull(file, "file")));
        }
    }

    /**
     * Returns current paths in insertion order.
     *
     * @return independent ordered path set
     */
    @NotNull
    public Set<Path> paths() {
        synchronized (this.lock) {
            return Collections.unmodifiableSet(new LinkedHashSet<>(this.files.keySet()));
        }
    }

    /**
     * Returns all temporary paths created so far.
     *
     * @return immutable creation list
     */
    @NotNull
    public List<Path> created() {
        synchronized (this.lock) {
            return List.copyOf(this.created);
        }
    }

    /**
     * Returns all paths passed to delete.
     *
     * @return immutable deletion list
     */
    @NotNull
    public List<Path> deleted() {
        synchronized (this.lock) {
            return List.copyOf(this.deleted);
        }
    }

    /**
     * Returns directories passed to force.
     *
     * @return immutable force list
     */
    @NotNull
    public List<Path> forcedDirectories() {
        synchronized (this.lock) {
            return List.copyOf(this.forcedDirectories);
        }
    }

    /**
     * Returns requested retry delays.
     *
     * @return immutable delay list
     */
    @NotNull
    public List<Long> sleeps() {
        synchronized (this.lock) {
            return List.copyOf(this.sleeps);
        }
    }

    /**
     * Configures the stream returned by the next input-open call.
     *
     * @param input stream to return once
     */
    public void nextInputStream(@NotNull final InputStream input) {
        synchronized (this.lock) {
            this.nextInputStream = Objects.requireNonNull(input, "input");
        }
    }

    /**
     * Makes temporary creation return the target itself for a writer invariant test.
     */
    public void returnTargetAsTemp() {
        synchronized (this.lock) {
            this.returnTargetAsTemp = true;
        }
    }

    /**
     * Configures an action run after each delay is recorded.
     *
     * @param action callback to run
     */
    public void onSleep(@NotNull final LongConsumer action) {
        synchronized (this.lock) {
            this.sleepAction = Objects.requireNonNull(action, "action");
        }
    }
}
