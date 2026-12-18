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
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.channels.ClosedByInterruptException;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Replaces one file with supplied raw bytes through a {@link XiniFileStore}.
 *
 * <p>The writer resolves symbolic links, checks writability, writes and forces an owner-only sibling temporary file,
 * copies permissions, and atomically replaces the resolved target. Replacement refusals are retried according to a
 * bounded fixed schedule. A non-atomic in-place rewrite occurs only when explicitly enabled and is reported as
 * {@link WriteOutcome.Status#WRITTEN_IN_PLACE}; there is no silent fallback. Atomic replacement gives the target a new
 * file identity, so another hard link to the prior file retains its prior content.
 *
 * <p>I/O conditions and interruption become {@link WriteOutcome} values. API misuse and a broken store still throw.
 * The supplied byte array is neither copied nor retained and must not be changed during the call.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=atomicWrite :
 * final Path file = directory.resolve("server.ini");
 * Files.writeString(file, "[server]\nport = 8080\n", StandardCharsets.UTF_8);
 * final WriteOutcome outcome = AtomicFileWriter.of(XiniFileStore.disk())
 *         .write(file, "[server]\nport = 9090\n".getBytes(StandardCharsets.UTF_8));
 * return outcome.status() == WriteOutcome.Status.WRITTEN;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Concurrency</h2>
 * Instances are immutable and thread-safe. No target lock is taken. Concurrent calls each use their own temporary file,
 * and the later replacement wins; callers serialize writes where ordering matters.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WriteOutcome
 * @see XiniFileStore
 */
public final class AtomicFileWriter {

    /**
     * Number of replacement retries used by {@link #of(XiniFileStore)}.
     */
    public static final int DEFAULT_RETRIES = 4;

    /**
     * Greatest accepted replacement-retry count.
     */
    public static final int MAX_RETRIES = 16;

    /**
     * File operations used by the writer.
     */
    @NotNull
    private final XiniFileStore store;

    /**
     * Number of retries after the first replacement attempt.
     */
    private final int retries;

    /**
     * Whether a proven non-atomic target may be rewritten in place.
     */
    private final boolean inPlaceFallback;

    /**
     * Cooperative cancellation hook.
     */
    @NotNull
    private final BooleanSupplier cancelled;

    /**
     * Creates one immutable policy value.
     *
     * @param store file operations
     * @param retries retries after the first attempt
     * @param inPlaceFallback whether non-atomic replacement may rewrite in place
     * @param cancelled cancellation hook
     */
    private AtomicFileWriter(@NotNull final XiniFileStore store,
                             @Range(from = 0, to = MAX_RETRIES) final int retries, final boolean inPlaceFallback,
                             @NotNull final BooleanSupplier cancelled) {
        this.store = store;
        this.retries = retries;
        this.inPlaceFallback = inPlaceFallback;
        this.cancelled = cancelled;
    }

    /**
     * Creates a writer with four retries, no in-place fallback and no cancellation.
     *
     * @param store file operations used by the writer
     * @return a new writer with default policy
     * @throws NullPointerException if {@code store} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static AtomicFileWriter of(@NotNull final XiniFileStore store) {
        return new AtomicFileWriter(Objects.requireNonNull(store, "store"), DEFAULT_RETRIES, false, () -> false);
    }

    /**
     * Returns a copy with a replacement-retry count.
     *
     * <p>The count excludes the first attempt. Zero makes one replacement call and sixteen makes at most seventeen.
     * Retry delays are 10, 50, 250 and then 1,000 milliseconds for every remaining retry.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=retryPolicy :
     * final AtomicFileWriter writer = AtomicFileWriter.of(XiniFileStore.disk())
     *         .withRetries(8)
     *         .withInPlaceFallback(true);
     * return List.of(writer.retries(), writer.inPlaceFallback());
     * }
     * <!-- @formatter:on -->
     *
     * @param retries number of retries after the first attempt, from zero through sixteen
     * @return a new writer with the requested retry count
     * @throws IllegalArgumentException if {@code retries} is outside zero through sixteen
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public AtomicFileWriter withRetries(@Range(from = 0, to = MAX_RETRIES) final int retries) {
        if (retries < 0 || retries > MAX_RETRIES) {
            throw new IllegalArgumentException("retries must be from 0 through " + MAX_RETRIES + ": " + retries);
        }
        return new AtomicFileWriter(this.store, retries, this.inPlaceFallback, this.cancelled);
    }

    /**
     * Returns a copy that permits or forbids an explicit in-place fallback.
     *
     * <p>The fallback applies only after {@link AtomicMoveNotSupportedException}; exhausted replacement refusals never
     * cause an in-place rewrite.
     *
     * @param allowed whether a non-atomic target may be rewritten in place
     * @return a new writer with the requested fallback policy
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public AtomicFileWriter withInPlaceFallback(final boolean allowed) {
        return new AtomicFileWriter(this.store, this.retries, allowed, this.cancelled);
    }

    /**
     * Returns a copy using a cooperative cancellation hook.
     *
     * <p>The hook is called before the first store operation, before every replacement attempt and before an in-place
     * rewrite. It is never called after an atomic replacement succeeds.
     *
     * @param cancelled hook returning {@code true} when work must stop
     * @return a new writer with the cancellation hook
     * @throws NullPointerException if {@code cancelled} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public AtomicFileWriter withCancellation(@NotNull final BooleanSupplier cancelled) {
        return new AtomicFileWriter(this.store, this.retries, this.inPlaceFallback,
                Objects.requireNonNull(cancelled, "cancelled"));
    }

    /**
     * Returns the file operations used by the writer.
     *
     * @return configured store
     */
    @NotNull
    @Contract(pure = true)
    public XiniFileStore store() {
        return this.store;
    }

    /**
     * Returns the number of retries after the first replacement attempt.
     *
     * @return a value from zero through sixteen
     */
    @Contract(pure = true)
    public @Range(from = 0, to = MAX_RETRIES) int retries() {
        return this.retries;
    }

    /**
     * Reports whether proven non-atomic targets may be rewritten in place.
     *
     * @return configured fallback policy
     */
    @Contract(pure = true)
    public boolean inPlaceFallback() {
        return this.inPlaceFallback;
    }

    /**
     * Returns the literal delay before a numbered retry.
     *
     * @param retry retry number, where one is the delay after the first failed attempt
     * @return 10, 50, 250 or 1,000 milliseconds according to the retry number
     * @throws IllegalArgumentException if {@code retry} is outside one through sixteen
     */
    @Contract(pure = true)
    public static @Range(from = 10, to = 1_000) long delayMillis(
            @Range(from = 1, to = MAX_RETRIES) final int retry) {
        if (retry < 1 || retry > MAX_RETRIES) {
            throw new IllegalArgumentException("retry must be from 1 through " + MAX_RETRIES + ": " + retry);
        }
        return switch (retry) {
            case 1 -> 10L;
            case 2 -> 50L;
            case 3 -> 250L;
            default -> 1_000L;
        };
    }

    /**
     * Writes and forces bytes, then atomically replaces the resolved target.
     *
     * <p>The method never throws for an I/O condition. Cancellation before work makes zero store calls. An interrupted
     * wait or interrupt-related I/O failure restores the thread interrupt flag and returns
     * {@link WriteOutcome.Failure#CANCELLED}. Cleanup deletes exactly the temporary path returned by the store. A
     * cleanup failure leaves the primary status unchanged and is exposed by {@link WriteOutcome#leftover()}. When the
     * store rejects the target as not writable, including a missing target in a non-writable directory, the outcome
     * reason is {@code the file is not writable}; the seam reports one writability verdict rather than its cause. A
     * denied temporary-file creation instead reports {@code the directory is not writable}. When the target did not
     * exist, the created file retains the temporary file's owner-only permissions where supported.
     *
     * @param target target to resolve and replace
     * @param bytes complete new raw content; not retained or changed
     * @return the complete write outcome
     * @throws NullPointerException if {@code target} or {@code bytes} is {@code null}
     * @throws IllegalStateException if the store returns the target as its own temporary file
     * @throws RuntimeException if the store or cancellation hook throws one; temporary content is deleted first unless
     *                          atomic replacement already succeeded
     * @throws Error if the store or cancellation hook throws one; temporary content is deleted first unless atomic
     *               replacement already succeeded
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    public WriteOutcome write(@NotNull final Path target, @NotNull final byte[] bytes) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(bytes, "bytes");
        if (this.cancelled.getAsBoolean()) {
            return WriteOutcome.failed(WriteOutcome.Failure.CANCELLED, target, 0, true, null, "cancelled", null);
        }

        final Path real;
        try {
            real = this.store.realPath(target);
        } catch (final IOException failure) {
            return failedFromIo(target, 0, true, null, failure);
        }
        if (!this.store.isWritable(real)) {
            return WriteOutcome.failed(WriteOutcome.Failure.NOT_WRITABLE, real, 0, true, null,
                    "the file is not writable", null);
        }

        final Path temp;
        try {
            temp = this.store.createTemp(real);
        } catch (final AccessDeniedException failure) {
            return WriteOutcome.failed(WriteOutcome.Failure.NOT_WRITABLE, real, 0, true, null,
                    "the directory is not writable", failure);
        } catch (final IOException failure) {
            return failedFromIo(real, 0, true, null, failure);
        }
        if (temp.equals(real)) {
            throw new IllegalStateException("the store returned the target as its temporary file");
        }

        try {
            this.store.write(temp, bytes);
            this.store.copyPermissions(real, temp);
        } catch (final IOException failure) {
            return failedFromIo(real, 0, true, cleanupAfterIoFailure(temp, failure), failure);
        } catch (final RuntimeException | Error failure) {
            cleanupAndSuppress(temp, failure);
            throw failure;
        }

        int attempts = 0;
        while (attempts <= this.retries) {
            try {
                if (this.cancelled.getAsBoolean()) {
                    return WriteOutcome.failed(WriteOutcome.Failure.CANCELLED, real, attempts, true, cleanup(temp),
                            "cancelled", null);
                }
                attempts++;
                this.store.replace(temp, real);
                break;
            } catch (final AtomicMoveNotSupportedException failure) {
                return writeInPlace(real, temp, bytes, attempts, failure);
            } catch (final AccessDeniedException failure) {
                if (attempts > this.retries) {
                    return WriteOutcome.failed(WriteOutcome.Failure.REPLACE_REFUSED, real, attempts, true,
                            cleanup(temp), IoReasons.of(failure), failure);
                }
                final WriteOutcome interrupted = waitBeforeRetry(real, temp, attempts);
                if (interrupted != null) {
                    return interrupted;
                }
            } catch (final FileSystemException failure) {
                if (failure.getClass() != FileSystemException.class) {
                    return failedFromIo(real, attempts, true, cleanupAfterIoFailure(temp, failure), failure);
                }
                if (attempts > this.retries) {
                    return WriteOutcome.failed(WriteOutcome.Failure.REPLACE_REFUSED, real, attempts, true,
                            cleanup(temp), IoReasons.of(failure), failure);
                }
                final WriteOutcome interrupted = waitBeforeRetry(real, temp, attempts);
                if (interrupted != null) {
                    return interrupted;
                }
            } catch (final IOException failure) {
                return failedFromIo(real, attempts, true, cleanupAfterIoFailure(temp, failure), failure);
            } catch (final RuntimeException | Error failure) {
                cleanupAndSuppress(temp, failure);
                throw failure;
            }
        }
        forceParent(real);
        return WriteOutcome.written(WriteOutcome.Status.WRITTEN, real, FileFingerprint.of(bytes), attempts, null);
    }

    /**
     * Waits according to the attempt that just failed and converts interruption to a result.
     *
     * @param real resolved target
     * @param temp temporary path to clean on interruption
     * @param attempts replacement-call count
     * @return cancellation outcome when interrupted; otherwise {@code null}
     */
    @Nullable
    private WriteOutcome waitBeforeRetry(@NotNull final Path real, @NotNull final Path temp, final int attempts) {
        try {
            this.store.sleep(delayMillis(attempts));
            return null;
        } catch (final InterruptedException failure) {
            Thread.currentThread().interrupt();
            return WriteOutcome.failed(WriteOutcome.Failure.CANCELLED, real, attempts, true, cleanup(temp),
                    "interrupted", null);
        } catch (final RuntimeException | Error failure) {
            cleanupAndSuppress(temp, failure);
            throw failure;
        }
    }

    /**
     * Handles an unsupported atomic move and the optional in-place rewrite.
     *
     * @param real resolved target
     * @param temp temporary path
     * @param bytes requested bytes
     * @param attempts replacement-call count
     * @param failure unsupported-move failure
     * @return failed, cancelled or in-place-written outcome
     */
    @NotNull
    private WriteOutcome writeInPlace(@NotNull final Path real, @NotNull final Path temp, @NotNull final byte[] bytes,
                                      final int attempts, @NotNull final AtomicMoveNotSupportedException failure) {
        final Path leftover = cleanup(temp);
        if (!this.inPlaceFallback) {
            return WriteOutcome.failed(WriteOutcome.Failure.ATOMIC_MOVE_UNSUPPORTED, real, attempts, true, leftover,
                    IoReasons.of(failure), failure);
        }
        try {
            if (this.cancelled.getAsBoolean()) {
                return WriteOutcome.failed(WriteOutcome.Failure.CANCELLED, real, attempts, true, leftover,
                        "cancelled", null);
            }
            this.store.write(real, bytes);
            return WriteOutcome.written(WriteOutcome.Status.WRITTEN_IN_PLACE, real, FileFingerprint.of(bytes),
                    attempts, leftover);
        } catch (final IOException writeFailure) {
            return failedFromIo(real, attempts, false, leftover, writeFailure);
        }
    }

    /**
     * Forces the target directory after successful replacement and ignores durability-only failures.
     *
     * @param real replaced target
     */
    private void forceParent(@NotNull final Path real) {
        final Path parent = real.getParent();
        if (parent != null) {
            try {
                this.store.forceDirectory(parent);
            } catch (final IOException ignored) {
                // The atomic replacement already succeeded; directory forcing is a best-effort durability step.
            }
        }
    }

    /**
     * Converts an I/O failure to its cancellation or general-I/O result.
     *
     * @param target affected target
     * @param attempts replacement-call count
     * @param targetUntouched whether the prior target content is known to remain
     * @param leftover undeleted temporary path, or {@code null}
     * @param failure I/O failure
     * @return failed outcome
     */
    @NotNull
    private static WriteOutcome failedFromIo(@NotNull final Path target, final int attempts,
                                             final boolean targetUntouched, @Nullable final Path leftover,
                                             @NotNull final IOException failure) {
        if (failure instanceof ClosedByInterruptException || failure instanceof InterruptedIOException) {
            Thread.currentThread().interrupt();
            return WriteOutcome.failed(WriteOutcome.Failure.CANCELLED, target, attempts, targetUntouched, leftover,
                    IoReasons.of(failure), failure);
        }
        return WriteOutcome.failed(WriteOutcome.Failure.IO_ERROR, target, attempts, targetUntouched, leftover,
                IoReasons.of(failure), failure);
    }

    /**
     * Restores interruption before deleting a temporary file after an I/O failure.
     *
     * <p>The disk delete itself is not interruptible, but a test store or a future implementation may inspect the flag.
     * Cleanup must therefore observe the cancellation state the outcome promises.
     *
     * @param temp temporary path created for the call
     * @param failure I/O failure being converted to an outcome
     * @return {@code temp} when deletion failed; otherwise {@code null}
     */
    @Nullable
    private Path cleanupAfterIoFailure(@NotNull final Path temp, @NotNull final IOException failure) {
        if (failure instanceof ClosedByInterruptException || failure instanceof InterruptedIOException) {
            Thread.currentThread().interrupt();
        }
        return cleanup(temp);
    }

    /**
     * Deletes exactly one temporary path and records an I/O cleanup failure as a leftover.
     *
     * @param temp temporary path created for the call
     * @return {@code temp} when deletion failed; otherwise {@code null}
     */
    @Nullable
    private Path cleanup(@NotNull final Path temp) {
        try {
            this.store.delete(temp);
            return null;
        } catch (final IOException ignored) {
            return temp;
        }
    }

    /**
     * Cleans a temporary path while preserving a broken-store exception as the primary failure.
     *
     * @param temp temporary path created for the call
     * @param primary runtime failure or error to rethrow
     */
    private void cleanupAndSuppress(@NotNull final Path temp, @NotNull final Throwable primary) {
        try {
            this.store.delete(temp);
        } catch (final IOException | RuntimeException | Error cleanupFailure) {
            if (!cleanupFailure.equals(primary)) {
                primary.addSuppressed(cleanupFailure);
            }
        }
    }
}
