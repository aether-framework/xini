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
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies atomic-writer policy with deterministic in-memory file operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AtomicFileWriterTest {

    /**
     * Target shared by scenarios.
     */
    private static final Path TARGET = Path.of("/conf/app.ini").toAbsolutePath();

    /**
     * Prior bytes shared by scenarios.
     */
    private static final byte[] OLD = "old".getBytes(StandardCharsets.UTF_8);

    /**
     * Requested bytes shared by scenarios.
     */
    private static final byte[] NEW = "new".getBytes(StandardCharsets.UTF_8);

    @Test
    @DisplayName("a first-try replacement reports its literal fingerprint and effects")
    void writesAndReportsTheFingerprint() {
        final MemoryFileStore memory = withOldContent();
        final WriteOutcome outcome = AtomicFileWriter.of(memory).write(TARGET, NEW);

        assertAll(
                () -> assertThat(outcome.status()).isEqualTo(WriteOutcome.Status.WRITTEN),
                () -> assertThat(outcome.attempts()).isEqualTo(1),
                () -> assertThat(outcome.fingerprint()).isEqualTo(new FileFingerprint(3,
                        "11507a0e2f5e69d5dfa40a62a1bd7b6ee57e6bcd85c67c9b8431b36fff21c437")),
                () -> assertThat(memory.bytes(TARGET)).containsExactly(NEW),
                () -> assertThat(memory.paths()).containsExactly(TARGET),
                () -> assertThat(memory.forcedDirectories()).containsExactly(TARGET.getParent()),
                () -> assertThat(memory.sleeps()).isEmpty());
    }

    @Test
    @DisplayName("a missing target is created")
    void createsAMissingFile() {
        final MemoryFileStore memory = new MemoryFileStore();

        final WriteOutcome outcome = AtomicFileWriter.of(memory).write(TARGET, NEW);

        assertAll(
                () -> assertThat(outcome.status()).isEqualTo(WriteOutcome.Status.WRITTEN),
                () -> assertThat(memory.bytes(TARGET)).containsExactly(NEW));
    }

    @Test
    @DisplayName("a real-path failure is an I/O outcome before temporary creation")
    void failsWhenTheDirectoryIsMissing() {
        final MemoryFileStore memory = new MemoryFileStore();
        final FaultyFileStore store = new FaultyFileStore(memory).fail(FaultyFileStore.Op.REAL_PATH, 1,
                () -> new NoSuchFileException("/conf"));

        final WriteOutcome outcome = AtomicFileWriter.of(store).write(TARGET, NEW);

        assertAll(
                () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.IO_ERROR),
                () -> assertThat(outcome.reason()).isEqualTo("file not found"),
                () -> assertThat(store.calls(FaultyFileStore.Op.CREATE_TEMP)).isZero());
    }

    @Test
    @DisplayName("a write-protected target is refused before temporary creation")
    void refusesAWriteProtectedTarget() {
        final MemoryFileStore memory = withOldContent();
        memory.readOnly(TARGET);
        final FaultyFileStore store = new FaultyFileStore(memory);

        final WriteOutcome outcome = AtomicFileWriter.of(store).write(TARGET, NEW);

        assertAll(
                () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.NOT_WRITABLE),
                () -> assertThat(outcome.reason()).isEqualTo("the file is not writable"),
                () -> assertThat(store.calls(FaultyFileStore.Op.CREATE_TEMP)).isZero(),
                () -> assertThat(memory.bytes(TARGET)).containsExactly(OLD));
    }

    @Test
    @DisplayName("temporary creation access denial reports a non-writable directory")
    void reportsANonWritableDirectory() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = new FaultyFileStore(memory).fail(FaultyFileStore.Op.CREATE_TEMP, 1,
                () -> new AccessDeniedException("/conf"));

        final WriteOutcome outcome = AtomicFileWriter.of(store).write(TARGET, NEW);

        assertAll(
                () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.NOT_WRITABLE),
                () -> assertThat(outcome.reason()).isEqualTo("the directory is not writable"),
                () -> assertThat(outcome.attempts()).isZero());
    }

    @Test
    @DisplayName("temporary content and permission failures delete exactly the created path")
    void deletesTemporaryFilesAfterPreparationFailures() {
        for (final FaultyFileStore.Op operation : List.of(FaultyFileStore.Op.WRITE,
                FaultyFileStore.Op.COPY_PERMISSIONS)) {
            final MemoryFileStore memory = withOldContent();
            final FaultyFileStore store = new FaultyFileStore(memory).fail(operation, 1, IOException::new);

            final WriteOutcome outcome = AtomicFileWriter.of(store).write(TARGET, NEW);

            assertAll(
                    () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.IO_ERROR),
                    () -> assertThat(outcome.targetUntouched()).isTrue(),
                    () -> assertThat(memory.deleted()).isEqualTo(memory.created()),
                    () -> assertThat(memory.bytes(TARGET)).containsExactly(OLD));
        }
    }

    @Test
    @DisplayName("a JDK access-denied failure after temporary creation has a path-free reason")
    void reportsAPathFreeReasonForAccessDeniedPreparationFailure() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = new FaultyFileStore(memory).fail(FaultyFileStore.Op.COPY_PERMISSIONS, 1,
                () -> new AccessDeniedException("/private/.xini-temporary.tmp"));

        final WriteOutcome outcome = AtomicFileWriter.of(store).write(TARGET, NEW);

        assertAll(
                () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.IO_ERROR),
                () -> assertThat(outcome.reason()).isEqualTo("permission denied"),
                () -> assertThat(outcome.reason()).doesNotContain("/private"));
    }

    @Test
    @DisplayName("refused replacements use every literal default delay then succeed")
    void retriesARefusedMove() {
        for (int refused = 1; refused <= 4; refused++) {
            final int refusedCount = refused;
            final MemoryFileStore memory = withOldContent();
            final FaultyFileStore store = new FaultyFileStore(memory).fail(FaultyFileStore.Op.REPLACE, refusedCount,
                    () -> new AccessDeniedException(TARGET.toString()));

            final WriteOutcome outcome = AtomicFileWriter.of(store).write(TARGET, NEW);

            assertAll(
                    () -> assertThat(outcome.status()).isEqualTo(WriteOutcome.Status.WRITTEN),
                    () -> assertThat(outcome.attempts()).isEqualTo(refusedCount + 1),
                    () -> assertThat(memory.sleeps()).containsExactlyElementsOf(
                            List.of(10L, 50L, 250L, 1_000L).subList(0, refusedCount)));
        }
    }

    @Test
    @DisplayName("plain file-system replacement failures are retried")
    void retriesAPlainFileSystemFailure() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = new FaultyFileStore(memory).fail(FaultyFileStore.Op.REPLACE, 2,
                () -> new FileSystemException(TARGET.toString(), null, "busy"));

        final WriteOutcome outcome = AtomicFileWriter.of(store).write(TARGET, NEW);

        assertAll(
                () -> assertThat(outcome.status()).isEqualTo(WriteOutcome.Status.WRITTEN),
                () -> assertThat(outcome.attempts()).isEqualTo(3),
                () -> assertThat(memory.sleeps()).containsExactly(10L, 50L));
    }

    @Test
    @DisplayName("all default retries exhausted report replacement refused")
    void givesUpAfterAllRetries() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = new FaultyFileStore(memory).fail(FaultyFileStore.Op.REPLACE, 5,
                () -> new AccessDeniedException(TARGET.toString()));

        final WriteOutcome outcome = AtomicFileWriter.of(store).write(TARGET, NEW);

        assertAll(
                () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.REPLACE_REFUSED),
                () -> assertThat(outcome.attempts()).isEqualTo(5),
                () -> assertThat(memory.sleeps()).containsExactly(10L, 50L, 250L, 1_000L),
                () -> assertThat(memory.deleted()).isEqualTo(memory.created()),
                () -> assertThat(memory.bytes(TARGET)).containsExactly(OLD));
    }

    @Test
    @DisplayName("zero and sixteen retries stay within their exact bounds")
    void honoursRetryBounds() {
        final MemoryFileStore zeroMemory = withOldContent();
        final FaultyFileStore zeroStore = new FaultyFileStore(zeroMemory).fail(FaultyFileStore.Op.REPLACE, 1,
                () -> new AccessDeniedException("target"));
        final WriteOutcome zero = AtomicFileWriter.of(zeroStore).withRetries(0).write(TARGET, NEW);
        final MemoryFileStore sixteenMemory = withOldContent();
        final FaultyFileStore sixteenStore = new FaultyFileStore(sixteenMemory).fail(FaultyFileStore.Op.REPLACE, 17,
                () -> new AccessDeniedException("target"));
        final WriteOutcome sixteen = AtomicFileWriter.of(sixteenStore).withRetries(16).write(TARGET, NEW);

        assertAll(
                () -> assertThat(zero.attempts()).isEqualTo(1),
                () -> assertThat(zeroMemory.sleeps()).isEmpty(),
                () -> assertThat(sixteen.attempts()).isEqualTo(17),
                () -> assertThat(sixteenMemory.sleeps()).hasSize(16),
                () -> assertThat(sixteenMemory.sleeps().subList(3, 16)).containsOnly(1_000L));
    }

    @Test
    @DisplayName("specialized and ordinary I/O move failures are not retried")
    void doesNotRetryOtherFailures() {
        final List<IOException> failures = List.of(new NoSuchFileException("target"),
                new FileAlreadyExistsException("target"), new DirectoryNotEmptyException("target"), new IOException());
        for (final IOException failure : failures) {
            final MemoryFileStore memory = withOldContent();
            final FaultyFileStore store = new FaultyFileStore(memory).fail(FaultyFileStore.Op.REPLACE, 1,
                    () -> failure);

            final WriteOutcome outcome = AtomicFileWriter.of(store).write(TARGET, NEW);

            assertAll(
                    () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.IO_ERROR),
                    () -> assertThat(outcome.attempts()).isEqualTo(1),
                    () -> assertThat(memory.sleeps()).isEmpty());
        }
    }

    @Test
    @DisplayName("unsupported atomic replacement fails without fallback")
    void failsWhenTheMoveIsNotAtomic() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = unsupportedMove(memory);

        final WriteOutcome outcome = AtomicFileWriter.of(store).write(TARGET, NEW);

        assertAll(
                () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.ATOMIC_MOVE_UNSUPPORTED),
                () -> assertThat(outcome.attempts()).isEqualTo(1),
                () -> assertThat(memory.sleeps()).isEmpty(),
                () -> assertThat(memory.bytes(TARGET)).containsExactly(OLD));
    }

    @Test
    @DisplayName("allowed fallback deletes the temporary file before rewriting in place")
    void rewritesInPlaceWhenAllowed() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = unsupportedMove(memory);

        final WriteOutcome outcome = AtomicFileWriter.of(store).withInPlaceFallback(true).write(TARGET, NEW);

        final int deleteIndex = store.operations().lastIndexOf(FaultyFileStore.Op.DELETE);
        final int writeIndex = store.operations().lastIndexOf(FaultyFileStore.Op.WRITE);
        assertAll(
                () -> assertThat(outcome.status()).isEqualTo(WriteOutcome.Status.WRITTEN_IN_PLACE),
                () -> assertThat(outcome.attempts()).isEqualTo(1),
                () -> assertThat(deleteIndex).isLessThan(writeIndex),
                () -> assertThat(memory.bytes(TARGET)).containsExactly(NEW));
    }

    @Test
    @DisplayName("failed in-place rewriting reports that the target may be changed")
    void reportsAFailedInPlaceWrite() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = unsupportedMove(memory).pass(FaultyFileStore.Op.WRITE, 1)
                .fail(FaultyFileStore.Op.WRITE, 1, IOException::new);

        final WriteOutcome outcome = AtomicFileWriter.of(store).withInPlaceFallback(true).write(TARGET, NEW);

        assertAll(
                () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.IO_ERROR),
                () -> assertThat(outcome.targetUntouched()).isFalse());
    }

    @Test
    @DisplayName("plain file-system failures report replacement refusal after retries are exhausted")
    void givesUpAfterPlainFileSystemFailures() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = new FaultyFileStore(memory).fail(FaultyFileStore.Op.REPLACE, 5,
                () -> new FileSystemException(TARGET.toString(), null, "busy"));

        final WriteOutcome outcome = AtomicFileWriter.of(store).write(TARGET, NEW);

        assertAll(
                () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.REPLACE_REFUSED),
                () -> assertThat(outcome.attempts()).isEqualTo(5),
                () -> assertThat(memory.sleeps()).containsExactly(10L, 50L, 250L, 1_000L));
    }

    @Test
    @DisplayName("cancellation before an in-place fallback leaves the target untouched")
    void stopsWhenCancelledBeforeInPlaceRewrite() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = unsupportedMove(memory);
        final java.util.concurrent.atomic.AtomicInteger checks = new java.util.concurrent.atomic.AtomicInteger();

        final WriteOutcome outcome = AtomicFileWriter.of(store).withInPlaceFallback(true)
                .withCancellation(() -> checks.incrementAndGet() == 3).write(TARGET, NEW);

        assertAll(
                () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.CANCELLED),
                () -> assertThat(outcome.targetUntouched()).isTrue(),
                () -> assertThat(memory.bytes(TARGET)).containsExactly(OLD),
                () -> assertThat(checks).hasValue(3));
    }

    @Test
    @DisplayName("an interrupted in-place rewrite reports cancellation and may have changed the target")
    void reportsCancellationForAnInterruptedInPlaceRewrite() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = unsupportedMove(memory).pass(FaultyFileStore.Op.WRITE, 1)
                .fail(FaultyFileStore.Op.WRITE, 1, java.io.InterruptedIOException::new);
        try {
            final WriteOutcome outcome = AtomicFileWriter.of(store).withInPlaceFallback(true).write(TARGET, NEW);

            assertAll(
                    () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.CANCELLED),
                    () -> assertThat(outcome.targetUntouched()).isFalse(),
                    () -> assertThat(Thread.currentThread().isInterrupted()).isTrue());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("an interrupt-related temporary write reports cancellation and cleans up")
    void reportsCancellationForAnInterruptedTemporaryWrite() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = new FaultyFileStore(memory).fail(FaultyFileStore.Op.WRITE, 1,
                java.io.InterruptedIOException::new);
        try {
            final WriteOutcome outcome = AtomicFileWriter.of(store).write(TARGET, NEW);

            assertAll(
                    () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.CANCELLED),
                    () -> assertThat(outcome.targetUntouched()).isTrue(),
                    () -> assertThat(memory.deleted()).isEqualTo(memory.created()),
                    () -> assertThat(Thread.currentThread().isInterrupted()).isTrue());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("an interrupt-related temporary write restores interruption before cleanup")
    void restoresInterruptionBeforeCleaningATemporaryWrite() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = new FaultyFileStore(memory).fail(FaultyFileStore.Op.WRITE, 1,
                java.io.InterruptedIOException::new).observeDeleteInterrupt();
        try {
            final WriteOutcome outcome = AtomicFileWriter.of(store).write(TARGET, NEW);

            assertAll(
                    () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.CANCELLED),
                    () -> assertThat(store.deleteSawInterrupted()).isTrue());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("cancellation is not queried after successful atomic replacement")
    void doesNotCheckCancellationAfterSuccessfulReplacement() {
        final MemoryFileStore memory = withOldContent();
        final java.util.concurrent.atomic.AtomicInteger checks = new java.util.concurrent.atomic.AtomicInteger();

        final WriteOutcome outcome = AtomicFileWriter.of(memory)
                .withCancellation(() -> checks.incrementAndGet() > 2).write(TARGET, NEW);

        assertAll(
                () -> assertThat(outcome.status()).isEqualTo(WriteOutcome.Status.WRITTEN),
                () -> assertThat(checks).hasValue(2));
    }

    @Test
    @DisplayName("cancellation before start makes no store call")
    void stopsWhenCancelledBeforeStart() {
        final FaultyFileStore store = new FaultyFileStore(withOldContent());

        final WriteOutcome outcome = AtomicFileWriter.of(store).withCancellation(() -> true).write(TARGET, NEW);

        assertAll(
                () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.CANCELLED),
                () -> assertThat(outcome.attempts()).isZero(),
                () -> assertThat(store.operations()).isEmpty());
    }

    @Test
    @DisplayName("cancellation after one retry delay prevents a second replacement")
    void stopsWhenCancelledBetweenAttempts() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = new FaultyFileStore(memory).fail(FaultyFileStore.Op.REPLACE, 1,
                () -> new AccessDeniedException("target"));
        final AtomicBoolean cancelled = new AtomicBoolean();
        memory.onSleep(ignored -> cancelled.set(true));

        final WriteOutcome outcome = AtomicFileWriter.of(store).withCancellation(cancelled::get).write(TARGET, NEW);

        assertAll(
                () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.CANCELLED),
                () -> assertThat(outcome.attempts()).isEqualTo(1),
                () -> assertThat(store.calls(FaultyFileStore.Op.REPLACE)).isEqualTo(1));
    }

    @Test
    @DisplayName("interrupted retry waiting restores the interrupt flag and cleans up")
    void stopsWhenSleepIsInterrupted() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = new FaultyFileStore(memory).fail(FaultyFileStore.Op.REPLACE, 1,
                () -> new AccessDeniedException("target")).interruptSleep();
        try {
            final WriteOutcome outcome = AtomicFileWriter.of(store).write(TARGET, NEW);

            assertAll(
                    () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.CANCELLED),
                    () -> assertThat(Thread.currentThread().isInterrupted()).isTrue(),
                    () -> assertThat(memory.deleted()).isEqualTo(memory.created()));
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("a failed cleanup records exactly the leftover temporary path")
    void reportsALeftoverTemporaryFile() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = new FaultyFileStore(memory)
                .fail(FaultyFileStore.Op.WRITE, 1, IOException::new)
                .fail(FaultyFileStore.Op.DELETE, 1, IOException::new);

        final WriteOutcome outcome = AtomicFileWriter.of(store).write(TARGET, NEW);

        assertThat(outcome.leftover()).isEqualTo(memory.created().getFirst());
    }

    @Test
    @DisplayName("a broken store runtime failure is rethrown after cleanup")
    void cleansUpWhenTheStoreThrows() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = new FaultyFileStore(memory).failWith(FaultyFileStore.Op.REPLACE,
                new IllegalStateException("broken store"));

        assertThatThrownBy(() -> AtomicFileWriter.of(store).write(TARGET, NEW))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("broken store");
        assertThat(memory.deleted()).isEqualTo(memory.created());
    }

    @Test
    @DisplayName("a store may not return the target as its temporary file")
    void rejectsAStoreThatReturnsTheTarget() {
        final MemoryFileStore memory = withOldContent();
        memory.returnTargetAsTemp();

        assertThatThrownBy(() -> AtomicFileWriter.of(memory).write(TARGET, NEW))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("the store returned the target as its temporary file");
    }

    @Test
    @DisplayName("a runtime directory-force failure happens after replacement without deleting the moved temporary"
            + " path")
    void doesNotCleanUpAfterAReplacementWhenDirectoryForceFailsAtRuntime() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = new FaultyFileStore(memory).failWith(FaultyFileStore.Op.FORCE_DIRECTORY,
                new IllegalStateException("broken directory force"));

        assertThatThrownBy(() -> AtomicFileWriter.of(store).write(TARGET, NEW))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("broken directory force");
        assertAll(
                () -> assertThat(memory.bytes(TARGET)).containsExactly(NEW),
                () -> assertThat(store.calls(FaultyFileStore.Op.DELETE)).isZero());
    }

    @Test
    @DisplayName("directory force failure does not undo a successful replacement")
    void ignoresAFailingDirectoryForce() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = new FaultyFileStore(memory).fail(FaultyFileStore.Op.FORCE_DIRECTORY, 1,
                IOException::new);

        final WriteOutcome outcome = AtomicFileWriter.of(store).write(TARGET, NEW);

        assertThat(outcome.status()).isEqualTo(WriteOutcome.Status.WRITTEN);
    }

    @Test
    @DisplayName("the delay schedule is literal and rejects values outside its range")
    void delayScheduleIsLiteral() {
        final List<Long> delays = java.util.stream.IntStream.rangeClosed(1, 16)
                .mapToObj(AtomicFileWriter::delayMillis).toList();
        assertAll(
                () -> assertThat(delays).containsExactly(10L, 50L, 250L, 1_000L, 1_000L, 1_000L, 1_000L,
                        1_000L, 1_000L, 1_000L, 1_000L, 1_000L, 1_000L, 1_000L, 1_000L, 1_000L),
                () -> assertThatThrownBy(() -> AtomicFileWriter.delayMillis(0))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> AtomicFileWriter.delayMillis(17))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("later policy copies retain earlier fallback and cancellation settings")
    void retainsPolicyWhenCopiesAreReordered() {
        final MemoryFileStore memory = withOldContent();
        final AtomicBoolean cancelled = new AtomicBoolean(true);
        final AtomicFileWriter writer = AtomicFileWriter.of(memory).withCancellation(cancelled::get)
                .withRetries(2).withInPlaceFallback(true);

        final WriteOutcome outcome = writer.write(TARGET, NEW);

        assertAll(
                () -> assertThat(writer.inPlaceFallback()).isTrue(),
                () -> assertThat(outcome.failure()).isEqualTo(WriteOutcome.Failure.CANCELLED),
                () -> assertThat(memory.paths()).containsExactly(TARGET));
    }

    @Test
    @DisplayName("runtime failures while sleeping preserve cleanup failures as suppressed")
    void suppressesCleanupFailureAfterARuntimeSleepFailure() {
        final MemoryFileStore memory = withOldContent();
        final IllegalStateException primary = new IllegalStateException("broken sleep");
        final IllegalStateException cleanup = new IllegalStateException("broken cleanup");
        final FaultyFileStore store = new FaultyFileStore(memory)
                .fail(FaultyFileStore.Op.REPLACE, 1, () -> new AccessDeniedException("target"))
                .failWith(FaultyFileStore.Op.SLEEP, primary)
                .failWith(FaultyFileStore.Op.DELETE, cleanup);

        assertThatThrownBy(() -> AtomicFileWriter.of(store).write(TARGET, NEW))
                .isSameAs(primary)
                .satisfies(failure -> assertThat(failure.getSuppressed()).containsExactly(cleanup));
    }

    @Test
    @DisplayName("cleanup does not suppress a repeated primary runtime failure")
    void doesNotSuppressAnIdenticalCleanupFailure() {
        final MemoryFileStore memory = withOldContent();
        final IllegalStateException primary = new IllegalStateException("broken store");
        final FaultyFileStore store = new FaultyFileStore(memory).failWith(FaultyFileStore.Op.REPLACE, primary)
                .failWith(FaultyFileStore.Op.DELETE, primary);

        assertThatThrownBy(() -> AtomicFileWriter.of(store).write(TARGET, NEW))
                .isSameAs(primary)
                .satisfies(failure -> assertThat(failure.getSuppressed()).isEmpty());
    }

    @Test
    @DisplayName("an in-place write records a temporary file left after failed cleanup")
    void recordsALeftoverTemporaryFileForAnInPlaceWrite() {
        final MemoryFileStore memory = withOldContent();
        final FaultyFileStore store = unsupportedMove(memory).fail(FaultyFileStore.Op.DELETE, 1, IOException::new);

        final WriteOutcome outcome = AtomicFileWriter.of(store).withInPlaceFallback(true).write(TARGET, NEW);

        assertAll(
                () -> assertThat(outcome.status()).isEqualTo(WriteOutcome.Status.WRITTEN_IN_PLACE),
                () -> assertThat(outcome.leftover()).isEqualTo(memory.created().getFirst()),
                () -> assertThat(memory.paths()).containsExactly(TARGET, memory.created().getFirst()));
    }

    @Test
    @DisplayName("configuration copies are independent and invalid arguments are rejected")
    void validatesAndCopiesPolicy() {
        final MemoryFileStore store = withOldContent();
        final AtomicFileWriter original = AtomicFileWriter.of(store);
        final AtomicFileWriter changed = original.withRetries(8).withInPlaceFallback(true);

        assertAll(
                () -> assertThat(original.retries()).isEqualTo(4),
                () -> assertThat(original.inPlaceFallback()).isFalse(),
                () -> assertThat(changed.retries()).isEqualTo(8),
                () -> assertThat(changed.inPlaceFallback()).isTrue(),
                () -> assertThat(changed.store()).isSameAs(store),
                () -> assertThatThrownBy(() -> original.withRetries(-1))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> original.withRetries(17))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatNullPointerException().isThrownBy(() -> AtomicFileWriter.of(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> original.withCancellation(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> original.write(null, NEW)),
                () -> assertThatNullPointerException().isThrownBy(() -> original.write(TARGET, null)));
    }

    /**
     * Creates a memory store containing the shared prior target.
     *
     * @return populated store
     */
    @NotNull
    private static MemoryFileStore withOldContent() {
        final MemoryFileStore memory = new MemoryFileStore();
        memory.put(TARGET, OLD);
        return memory;
    }

    /**
     * Creates a decorator whose first replacement reports no atomic support.
     *
     * @param memory decorated memory store
     * @return fault decorator
     */
    @NotNull
    private static FaultyFileStore unsupportedMove(@NotNull final MemoryFileStore memory) {
        return new FaultyFileStore(memory).fail(FaultyFileStore.Op.REPLACE, 1,
                () -> new AtomicMoveNotSupportedException("temp", "target", "not atomic"));
    }
}
