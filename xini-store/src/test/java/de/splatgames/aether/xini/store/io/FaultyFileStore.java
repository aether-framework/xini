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

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Decorates a file store with counted, queued faults for deterministic writer tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FaultyFileStore implements XiniFileStore {

    /**
     * Names the ten operations of the file-store seam.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Op {

        /**
         * Resolves the real path.
         */
        REAL_PATH,
        /**
         * Checks writability.
         */
        IS_WRITABLE,
        /**
         * Opens an input stream.
         */
        NEW_INPUT_STREAM,
        /**
         * Creates a temporary file.
         */
        CREATE_TEMP,
        /**
         * Writes complete content.
         */
        WRITE,
        /**
         * Copies permissions.
         */
        COPY_PERMISSIONS,
        /**
         * Atomically replaces a target.
         */
        REPLACE,
        /**
         * Forces a directory.
         */
        FORCE_DIRECTORY,
        /**
         * Deletes a file.
         */
        DELETE,
        /**
         * Waits before a retry.
         */
        SLEEP
    }

    /**
     * Decorated store.
     */
    @NotNull
    private final XiniFileStore delegate;

    /**
     * Queued failures by operation.
     */
    @NotNull
    private final Map<Op, Deque<Supplier<? extends Throwable>>> failures = new EnumMap<>(Op.class);

    /**
     * Call counts by operation.
     */
    @NotNull
    private final Map<Op, Integer> calls = new EnumMap<>(Op.class);

    /**
     * Operation sequence.
     */
    @NotNull
    private final List<Op> operations = new ArrayList<>();

    /**
     * Millisecond values passed to sleep.
     */
    @NotNull
    private final List<Long> sleeps = new ArrayList<>();

    /**
     * Optional action replacing the delegate's sleep.
     */
    @Nullable
    private Runnable sleepAction;

    /**
     * Optional action run after a successful permission copy.
     */
    @Nullable
    private Runnable copyPermissionsAction;

    /**
     * Whether the next sleep is interrupted.
     */
    private boolean interruptSleep;

    /**
     * Whether deletion records the calling thread's interruption state.
     */
    private boolean observeDeleteInterrupt;

    /**
     * Interruption state observed by a configured deletion.
     */
    private boolean deleteSawInterrupted;

    /**
     * Creates a fault-injecting decorator.
     *
     * @param delegate store receiving successful calls
     */
    public FaultyFileStore(@NotNull final XiniFileStore delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        for (final Op operation : Op.values()) {
            this.failures.put(operation, new ArrayDeque<>());
            this.calls.put(operation, 0);
        }
    }

    /**
     * Queues checked I/O failures for an operation.
     *
     * @param operation operation to fail
     * @param times number of calls to fail
     * @param failure fresh-failure supplier
     * @return this fixture
     */
    @NotNull
    public FaultyFileStore fail(@NotNull final Op operation, final int times,
                         @NotNull final Supplier<? extends IOException> failure) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(failure, "failure");
        for (int index = 0; index < times; index++) {
            this.failures.get(operation).addLast(failure);
        }
        return this;
    }

    /**
     * Queues successful calls before a later fault.
     *
     * @param operation operation allowed to pass
     * @param times number of successful calls to queue
     * @return this fixture
     */
    @NotNull
    public FaultyFileStore pass(@NotNull final Op operation, final int times) {
        Objects.requireNonNull(operation, "operation");
        for (int index = 0; index < times; index++) {
            this.failures.get(operation).addLast(() -> null);
        }
        return this;
    }

    /**
     * Queues one runtime failure for an operation.
     *
     * @param operation operation to fail
     * @param failure failure instance
     * @return this fixture
     */
    @NotNull
    public FaultyFileStore failWith(@NotNull final Op operation, @NotNull final RuntimeException failure) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(failure, "failure");
        this.failures.get(operation).addLast(() -> failure);
        return this;
    }

    /**
     * Makes the next sleep throw {@link InterruptedException}.
     *
     * @return this fixture
     */
    @NotNull
    public FaultyFileStore interruptSleep() {
        this.interruptSleep = true;
        return this;
    }

    /**
     * Replaces actual retry waiting with a deterministic action.
     *
     * @param action action run for each sleep call
     * @return this fixture
     */
    @NotNull
    public FaultyFileStore onSleep(@NotNull final Runnable action) {
        this.sleepAction = Objects.requireNonNull(action, "action");
        return this;
    }

    /**
     * Runs an action after the next successful permission copy.
     *
     * @param action action to run after the delegated copy completes
     * @return this fixture
     */
    @NotNull
    public FaultyFileStore afterCopyPermissions(@NotNull final Runnable action) {
        this.copyPermissionsAction = Objects.requireNonNull(action, "action");
        return this;
    }

    /**
     * Records whether a later deletion observes the calling thread as interrupted.
     *
     * @return this fixture
     */
    @NotNull
    public FaultyFileStore observeDeleteInterrupt() {
        this.observeDeleteInterrupt = true;
        return this;
    }

    /**
     * Reports the interruption state observed by a configured deletion.
     *
     * @return whether deletion observed an interrupted thread
     */
    public boolean deleteSawInterrupted() {
        return this.deleteSawInterrupted;
    }

    /**
     * Returns recorded sleep durations.
     *
     * @return immutable millisecond list
     */
    @NotNull
    public List<Long> sleeps() {
        return List.copyOf(this.sleeps);
    }

    /**
     * Returns the number of calls to one operation.
     *
     * @param operation operation to inspect
     * @return call count
     */
    public int calls(@NotNull final Op operation) {
        return this.calls.get(Objects.requireNonNull(operation, "operation"));
    }

    /**
     * Returns the recorded operation sequence.
     *
     * @return immutable call-order list
     */
    @NotNull
    public List<Op> operations() {
        return List.copyOf(this.operations);
    }

    /**
     * Records a call and throws its next queued failure.
     *
     * @param operation operation being called
     * @throws IOException when a checked fault was queued
     */
    private void before(@NotNull final Op operation) throws IOException {
        this.calls.put(operation, this.calls.get(operation) + 1);
        this.operations.add(operation);
        final Supplier<? extends Throwable> supplier = this.failures.get(operation).pollFirst();
        if (supplier != null) {
            final Throwable failure = supplier.get();
            if (failure == null) {
                return;
            }
            if (failure instanceof IOException ioFailure) {
                throw ioFailure;
            }
            if (failure instanceof RuntimeException runtimeFailure) {
                throw runtimeFailure;
            }
            if (failure instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("unsupported fixture failure", failure);
        }
    }

    /**
     * Records and delegates real-path resolution.
     *
     * @param file requested path
     * @return resolved path
     * @throws IOException if a queued fault or the delegate fails
     */
    @NotNull
    @Override
    public Path realPath(@NotNull final Path file) throws IOException {
        before(Op.REAL_PATH);
        return this.delegate.realPath(file);
    }

    /**
     * Records and delegates a writability check.
     *
     * @param file path to inspect
     * @return delegate verdict
     */
    @Override
    public boolean isWritable(@NotNull final Path file) {
        try {
            before(Op.IS_WRITABLE);
        } catch (final IOException failure) {
            throw new IllegalStateException(failure);
        }
        return this.delegate.isWritable(file);
    }

    /**
     * Records and delegates stream opening.
     *
     * @param file file to read
     * @return opened stream
     * @throws IOException if a queued fault or the delegate fails
     */
    @NotNull
    @Override
    public InputStream newInputStream(@NotNull final Path file) throws IOException {
        before(Op.NEW_INPUT_STREAM);
        return this.delegate.newInputStream(file);
    }

    /**
     * Records and delegates temporary-file creation.
     *
     * @param target target path
     * @return created temporary path
     * @throws IOException if a queued fault or the delegate fails
     */
    @NotNull
    @Override
    public Path createTemp(@NotNull final Path target) throws IOException {
        before(Op.CREATE_TEMP);
        return this.delegate.createTemp(target);
    }

    /**
     * Records and delegates complete writing.
     *
     * @param file file to rewrite
     * @param bytes complete content
     * @throws IOException if a queued fault or the delegate fails
     */
    @Override
    public void write(@NotNull final Path file, @NotNull final byte[] bytes) throws IOException {
        before(Op.WRITE);
        this.delegate.write(file, bytes);
    }

    /**
     * Records and delegates permission copying.
     *
     * @param target target permissions source
     * @param temp temporary destination
     * @throws IOException if a queued fault or the delegate fails
     */
    @Override
    public void copyPermissions(@NotNull final Path target, @NotNull final Path temp) throws IOException {
        before(Op.COPY_PERMISSIONS);
        this.delegate.copyPermissions(target, temp);
        if (this.copyPermissionsAction != null) {
            this.copyPermissionsAction.run();
        }
    }

    /**
     * Records and delegates atomic replacement.
     *
     * @param temp temporary source
     * @param target replacement target
     * @throws IOException if a queued fault or the delegate fails
     */
    @Override
    public void replace(@NotNull final Path temp, @NotNull final Path target) throws IOException {
        before(Op.REPLACE);
        this.delegate.replace(temp, target);
    }

    /**
     * Records and delegates directory forcing.
     *
     * @param directory directory to force
     * @throws IOException if a queued fault or the delegate fails
     */
    @Override
    public void forceDirectory(@NotNull final Path directory) throws IOException {
        before(Op.FORCE_DIRECTORY);
        this.delegate.forceDirectory(directory);
    }

    /**
     * Records and delegates deletion.
     *
     * @param file file to delete
     * @throws IOException if a queued fault or the delegate fails
     */
    @Override
    public void delete(@NotNull final Path file) throws IOException {
        before(Op.DELETE);
        if (this.observeDeleteInterrupt) {
            this.deleteSawInterrupted = Thread.currentThread().isInterrupted();
        }
        this.delegate.delete(file);
    }

    /**
     * Records and delegates waiting unless fixture interruption is armed.
     *
     * @param millis requested delay
     * @throws InterruptedException when fixture interruption is armed or the delegate is interrupted
     */
    @Override
    public void sleep(final long millis) throws InterruptedException {
        try {
            before(Op.SLEEP);
        } catch (final IOException failure) {
            throw new IllegalStateException(failure);
        }
        this.sleeps.add(millis);
        if (this.interruptSleep) {
            this.interruptSleep = false;
            throw new InterruptedException("fixture interruption");
        }
        if (this.sleepAction != null) {
            this.sleepAction.run();
            return;
        }
        this.delegate.sleep(millis);
    }
}
