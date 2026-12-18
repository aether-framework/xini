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
package de.splatgames.aether.xini;

import de.splatgames.aether.xini.store.io.XiniFileStore;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Passes store operations to the disk, counts them and lets a test fail or delay single steps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public class DiskProbe implements XiniFileStore {

    /**
     * Number of calls of any operation.
     */
    @NotNull
    public final AtomicInteger calls = new AtomicInteger();

    /**
     * Number of attempted replacements.
     */
    @NotNull
    public final AtomicInteger replacements = new AtomicInteger();

    /**
     * Counts the call and resolves the path on disk.
     *
     * @param file path to resolve
     * @return real path
     * @throws IOException if resolving fails
     */
    @NotNull
    @Override
    public Path realPath(@NotNull final Path file) throws IOException {
        this.calls.incrementAndGet();
        return XiniFileStore.disk().realPath(file);
    }

    /**
     * Counts the call and asks the disk.
     *
     * @param file path to check
     * @return writability
     */
    @Override
    public boolean isWritable(@NotNull final Path file) {
        this.calls.incrementAndGet();
        return XiniFileStore.disk().isWritable(file);
    }

    /**
     * Counts the call and opens the file.
     *
     * @param file path to read
     * @return open stream
     * @throws IOException if opening fails
     */
    @NotNull
    @Override
    public InputStream newInputStream(@NotNull final Path file) throws IOException {
        this.calls.incrementAndGet();
        return XiniFileStore.disk().newInputStream(file);
    }

    /**
     * Counts the call and creates a temporary file.
     *
     * @param target file to be replaced
     * @return temporary file
     * @throws IOException if creation fails
     */
    @NotNull
    @Override
    public Path createTemp(@NotNull final Path target) throws IOException {
        this.calls.incrementAndGet();
        return XiniFileStore.disk().createTemp(target);
    }

    /**
     * Counts the call and writes the file.
     *
     * @param file path to write
     * @param bytes content
     * @throws IOException if writing fails
     */
    @Override
    public void write(@NotNull final Path file, @NotNull final byte[] bytes) throws IOException {
        this.calls.incrementAndGet();
        XiniFileStore.disk().write(file, bytes);
    }

    /**
     * Counts the call and copies permissions.
     *
     * @param target file to be replaced
     * @param temp temporary file
     * @throws IOException if copying fails
     */
    @Override
    public void copyPermissions(@NotNull final Path target, @NotNull final Path temp) throws IOException {
        this.calls.incrementAndGet();
        XiniFileStore.disk().copyPermissions(target, temp);
    }

    /**
     * Counts the replacement, runs the test's step and replaces the file.
     *
     * @param temp temporary file
     * @param target file to replace
     * @throws IOException if replacing fails
     */
    @Override
    public void replace(@NotNull final Path temp, @NotNull final Path target) throws IOException {
        this.calls.incrementAndGet();
        this.beforeReplace(this.replacements.incrementAndGet(), target);
        XiniFileStore.disk().replace(temp, target);
    }

    /**
     * Counts the call and forces the directory.
     *
     * @param directory directory to force
     * @throws IOException if forcing fails
     */
    @Override
    public void forceDirectory(@NotNull final Path directory) throws IOException {
        this.calls.incrementAndGet();
        XiniFileStore.disk().forceDirectory(directory);
    }

    /**
     * Counts the call and deletes the file.
     *
     * @param file file to delete
     * @throws IOException if deletion fails
     */
    @Override
    public void delete(@NotNull final Path file) throws IOException {
        this.calls.incrementAndGet();
        XiniFileStore.disk().delete(file);
    }

    /**
     * Counts the call and returns at once unless the thread is interrupted.
     *
     * @param millis ignored waiting time
     * @throws InterruptedException if the thread is interrupted
     */
    @Override
    public void sleep(final long millis) throws InterruptedException {
        this.calls.incrementAndGet();
        if (Thread.interrupted()) {
            throw new InterruptedException("interrupted while waiting");
        }
    }

    /**
     * Runs before one replacement; a test overrides it to fail or to wait.
     *
     * @param attempt one-based number of this replacement
     * @param target file to replace
     * @throws IOException the failure a test injects
     */
    public void beforeReplace(final int attempt, @NotNull final Path target) throws IOException {
        // The plain probe only counts.
    }
}
