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

import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import java.util.concurrent.TimeUnit;
import java.time.Duration;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded fingerprint-based file change detection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ChangeProbeTest {

    /**
     * Temporary real directory for file-system observations.
     */
    @TempDir
    private Path tempDir;

    @Test
    @DisplayName("equal bytes are unchanged and carry the expected fingerprint")
    void unchanged() {
        final MemoryFileStore store = new MemoryFileStore();
        final Path file = Path.of("/conf/app.ini");
        final byte[] bytes = "same".getBytes(StandardCharsets.UTF_8);
        final FileFingerprint expected = FileFingerprint.of(bytes);
        store.put(file, bytes);

        final ChangeProbe.Result result = ChangeProbe.of(store).check(file, expected);

        assertAll(
                () -> assertThat(result.state()).isEqualTo(ChangeProbe.State.UNCHANGED),
                () -> assertThat(result.isUnchanged()).isTrue(),
                () -> assertThat(result.file()).isEqualTo(file),
                () -> assertThat(result.expected()).isSameAs(expected),
                () -> assertThat(result.current()).isEqualTo(expected),
                () -> assertThat(result.reason()).isNull(),
                () -> assertThat(result).hasToString("ChangeProbe.Result[UNCHANGED]"));
    }

    @Test
    @DisplayName("same-sized other bytes and another size are changed")
    void changedContentAndSize() {
        final MemoryFileStore store = new MemoryFileStore();
        final Path file = Path.of("/conf/app.ini");
        final FileFingerprint expected = FileFingerprint.of("abc".getBytes(StandardCharsets.UTF_8));
        store.put(file, "abd".getBytes(StandardCharsets.UTF_8));
        final ChangeProbe.Result sameSize = ChangeProbe.of(store).check(file, expected);
        store.put(file, "abcd".getBytes(StandardCharsets.UTF_8));
        final ChangeProbe.Result otherSize = ChangeProbe.of(store).check(file, expected);

        assertAll(
                () -> assertThat(sameSize.state()).isEqualTo(ChangeProbe.State.CHANGED),
                () -> assertThat(sameSize.current().size()).isEqualTo(3),
                () -> assertThat(otherSize.state()).isEqualTo(ChangeProbe.State.CHANGED),
                () -> assertThat(otherSize.current().size()).isEqualTo(4));
    }

    @Test
    @DisplayName("a missing file and an opening failure are values")
    void missingAndUnreadable() {
        final MemoryFileStore memory = new MemoryFileStore();
        final Path file = Path.of("/conf/app.ini");
        final FileFingerprint expected = FileFingerprint.of(new byte[0]);
        final ChangeProbe.Result missing = ChangeProbe.of(memory).check(file, expected);
        final FaultyFileStore faulty = new FaultyFileStore(memory).fail(FaultyFileStore.Op.NEW_INPUT_STREAM, 1,
                () -> new IOException("/private/path"));
        final ChangeProbe.Result unreadable = ChangeProbe.of(faulty).check(file, expected);

        assertAll(
                () -> assertThat(missing.state()).isEqualTo(ChangeProbe.State.MISSING),
                () -> assertThat(missing.current()).isNull(),
                () -> assertThat(missing.reason()).isNull(),
                () -> assertThat(unreadable.state()).isEqualTo(ChangeProbe.State.UNREADABLE),
                () -> assertThat(unreadable.current()).isNull(),
                () -> assertThat(unreadable.reason()).isEqualTo("I/O error: IOException"),
                () -> assertThat(unreadable.reason()).doesNotContain("/private"));
    }

    @Test
    @DisplayName("interrupt-related stream failure aborts and restores the interrupt flag")
    void reportsInterruptionAsAborted() {
        final MemoryFileStore memory = new MemoryFileStore();
        final Path file = Path.of("/conf/app.ini");
        final FaultyFileStore store = new FaultyFileStore(memory).fail(FaultyFileStore.Op.NEW_INPUT_STREAM, 1,
                java.io.InterruptedIOException::new);
        try {
            final ChangeProbe.Result result = ChangeProbe.of(store).check(file, FileFingerprint.of(new byte[0]));

            assertAll(
                    () -> assertThat(result.state()).isEqualTo(ChangeProbe.State.ABORTED),
                    () -> assertThat(result.reason()).isNull(),
                    () -> assertThat(Thread.currentThread().isInterrupted()).isTrue());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("a mid-stream read failure is unreadable and closes the stream")
    void unreadableDuringReadClosesTheStream() {
        final MemoryFileStore store = new MemoryFileStore();
        final Path file = Path.of("/conf/app.ini");
        final TrackingInputStream input = new TrackingInputStream(new byte[20_000], 2);
        store.nextInputStream(input);

        final ChangeProbe.Result result = ChangeProbe.of(store).check(file, FileFingerprint.of(new byte[0]));

        assertAll(
                () -> assertThat(result.state()).isEqualTo(ChangeProbe.State.UNREADABLE),
                () -> assertThat(result.reason()).isEqualTo("I/O error: IOException"),
                () -> assertThat(input.readCalls()).isEqualTo(2),
                () -> assertThat(input.closed()).isTrue());
    }

    @Test
    @DisplayName("a file exactly at the bound is hashed and one over is changed without a fingerprint")
    void enforcesTheByteBound() {
        final MemoryFileStore store = new MemoryFileStore();
        final Path file = Path.of("/conf/app.ini");
        final byte[] exact = new byte[16];
        Arrays.fill(exact, (byte) 'x');
        final FileFingerprint expected = FileFingerprint.of(exact);
        store.put(file, exact);
        final ChangeProbe probe = ChangeProbe.of(store).withMaxBytes(16);
        final ChangeProbe.Result atBound = probe.check(file, expected);
        final TrackingInputStream counting = new TrackingInputStream(Arrays.copyOf(exact, 17), 0);
        store.nextInputStream(counting);
        final ChangeProbe.Result over = probe.check(file, expected);

        assertAll(
                () -> assertThat(atBound.state()).isEqualTo(ChangeProbe.State.UNCHANGED),
                () -> assertThat(atBound.current()).isEqualTo(expected),
                () -> assertThat(over.state()).isEqualTo(ChangeProbe.State.CHANGED),
                () -> assertThat(over.current()).isNull(),
                () -> assertThat(over.reason()).isEqualTo("the file is larger than 16 bytes"),
                () -> assertThat(counting.returned()).isEqualTo(17),
                () -> assertThat(counting.closed()).isTrue());
    }

    @Test
    @DisplayName("buffer-boundary sizes read no more than the configured bound plus one byte")
    void boundsReadsAcrossTheBufferBoundary() {
        final Path file = Path.of("/conf/app.ini");
        for (final int maxBytes : new int[]{8_191, 8_192, 8_193, 16_384}) {
            final byte[] expectedBytes = new byte[maxBytes];
            final TrackingInputStream exact = new TrackingInputStream(expectedBytes, 0);
            final MemoryFileStore exactStore = new MemoryFileStore();
            exactStore.nextInputStream(exact);
            final ChangeProbe.Result atBound = ChangeProbe.of(exactStore).withMaxBytes(maxBytes)
                    .check(file, FileFingerprint.of(expectedBytes));
            final TrackingInputStream over = new TrackingInputStream(new byte[maxBytes + 1], 0);
            final MemoryFileStore overStore = new MemoryFileStore();
            overStore.nextInputStream(over);
            final ChangeProbe.Result overBound = ChangeProbe.of(overStore).withMaxBytes(maxBytes)
                    .check(file, FileFingerprint.of(expectedBytes));

            assertAll(
                    () -> assertThat(atBound.state()).isEqualTo(ChangeProbe.State.UNCHANGED),
                    () -> assertThat(exact.returned()).isEqualTo(maxBytes),
                    () -> assertThat(overBound.state()).isEqualTo(ChangeProbe.State.CHANGED),
                    () -> assertThat(over.returned()).isEqualTo(maxBytes + 1));
        }
    }

    @Test
    @DisplayName("an expected fingerprint over the bound is rejected")
    void rejectsExpectedFingerprintOverTheBound() {
        final ChangeProbe probe = ChangeProbe.of(new MemoryFileStore()).withMaxBytes(2);
        final FileFingerprint expected = FileFingerprint.of(new byte[3]);

        assertThatThrownBy(() -> probe.check(Path.of("/conf/app.ini"), expected))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("expected size 3 exceeds maximum 2 bytes");
    }

    @Test
    @DisplayName("cancellation before opening and between reads aborts deterministically")
    void cancellationIsCheckedAtBoundedIntervals() {
        final MemoryFileStore store = new MemoryFileStore();
        final Path file = Path.of("/conf/app.ini");
        final byte[] bytes = new byte[20_000];
        store.put(file, bytes);
        final FileFingerprint expected = FileFingerprint.of(bytes);
        final FaultyFileStore unopened = new FaultyFileStore(store);
        final ChangeProbe.Result before = ChangeProbe.of(unopened).withCancellation(() -> true).check(file, expected);
        final AtomicInteger checks = new AtomicInteger();
        final ChangeProbe.Result between = ChangeProbe.of(store)
                .withCancellation(() -> checks.incrementAndGet() == 3).check(file, expected);

        assertAll(
                () -> assertThat(before.state()).isEqualTo(ChangeProbe.State.ABORTED),
                () -> assertThat(unopened.calls(FaultyFileStore.Op.NEW_INPUT_STREAM)).isZero(),
                () -> assertThat(between.state()).isEqualTo(ChangeProbe.State.ABORTED),
                () -> assertThat(checks).hasValue(3));
    }

    @Test
    @DisplayName("an equal atomic copy remains unchanged without identity or time shortcuts")
    void equalCopyIsUnchanged() throws IOException {
        final Path directory = this.tempDir.toRealPath();
        final Path file = directory.resolve("app.ini");
        final byte[] bytes = "same".getBytes(StandardCharsets.UTF_8);
        Files.write(file, bytes);
        final FileFingerprint expected = FileFingerprint.of(bytes);
        final Path copy = directory.resolve("copy.tmp");
        Files.write(copy, bytes);
        Files.move(copy, file, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);

        final ChangeProbe.Result result = ChangeProbe.of(XiniFileStore.disk()).check(file, expected);

        assertThat(result.state()).isEqualTo(ChangeProbe.State.UNCHANGED);
    }

    @Test
    @DisplayName("a directory at the file path is unreadable")
    void directoryIsUnreadable() throws IOException {
        final Path directory = this.tempDir.toRealPath();

        final ChangeProbe.Result result = ChangeProbe.of(XiniFileStore.disk()).check(directory,
                FileFingerprint.of(new byte[0]));

        assertThat(result.state()).isEqualTo(ChangeProbe.State.UNREADABLE);
    }

    @Test
    @DisplayName("a completed read whose close fails is unreadable")
    void reportsAnUnreadableResultWhenClosingFails() {
        final MemoryFileStore store = new MemoryFileStore();
        final Path file = Path.of("/conf/app.ini");
        final TrackingInputStream input = new TrackingInputStream(new byte[0], 0, true);
        store.nextInputStream(input);

        final ChangeProbe.Result result = ChangeProbe.of(store).check(file, FileFingerprint.of(new byte[0]));

        assertAll(
                () -> assertThat(result.state()).isEqualTo(ChangeProbe.State.UNREADABLE),
                () -> assertThat(result.reason()).isEqualTo("I/O error: IOException"));
    }

    @Test
    @DisplayName("a later byte-limit copy retains the cancellation hook")
    void retainsCancellationWhenTheByteLimitChanges() {
        final MemoryFileStore store = new MemoryFileStore();
        final Path file = Path.of("/conf/app.ini");
        store.put(file, new byte[0]);

        final ChangeProbe.Result result = ChangeProbe.of(store).withCancellation(() -> true).withMaxBytes(0)
                .check(file, FileFingerprint.of(new byte[0]));

        assertThat(result.state()).isEqualTo(ChangeProbe.State.ABORTED);
    }

    @Test
    @DisplayName("default and copied policy values are literal and null-safe")
    void validatesPolicy() {
        final MemoryFileStore store = new MemoryFileStore();
        final ChangeProbe probe = ChangeProbe.of(store);

        assertAll(
                () -> assertThat(ChangeProbe.DEFAULT_MAX_BYTES).isEqualTo(1_048_576L),
                () -> assertThat(probe.maxBytes()).isEqualTo(1_048_576L),
                () -> assertThat(probe.withMaxBytes(0).maxBytes()).isZero(),
                () -> assertThat(probe.maxBytes()).isEqualTo(1_048_576L),
                () -> assertThatThrownBy(() -> probe.withMaxBytes(-1))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatNullPointerException().isThrownBy(() -> ChangeProbe.of(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> probe.withCancellation(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> probe.check(null,
                        FileFingerprint.of(new byte[0]))),
                () -> assertThatNullPointerException().isThrownBy(() -> probe.check(Path.of("x"), null)));
    }

    /**
     * Counts delivered bytes, optionally fails on one read call and records closure.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TrackingInputStream extends InputStream {

        /**
         * Bytes available to the stream.
         */
        private final byte[] bytes;

        /**
         * One-based read call on which an I/O failure is thrown, or zero for none.
         */
        private final int failOnReadCall;

        /**
         * Whether closing after a complete read throws an I/O failure.
         */
        private final boolean failOnClose;

        /**
         * Current byte position.
         */
        private int position;

        /**
         * Number of read calls made.
         */
        private int readCalls;

        /**
         * Number of bytes returned to the caller.
         */
        private int returned;

        /**
         * Whether close was called.
         */
        private boolean closed;

        /**
         * Creates a tracking stream.
         *
         * @param bytes bytes exposed by the stream
         * @param failOnReadCall one-based failing read call, or zero
         */
        private TrackingInputStream(@NotNull final byte[] bytes, final int failOnReadCall) {
            this(bytes, failOnReadCall, false);
        }

        /**
         * Creates a tracking stream that may fail while closing after its content is consumed.
         *
         * @param bytes bytes exposed by the stream
         * @param failOnReadCall one-based failing read call, or zero
         * @param failOnClose whether closing throws an I/O failure
         */
        private TrackingInputStream(@NotNull final byte[] bytes, final int failOnReadCall,
                                    final boolean failOnClose) {
            this.bytes = Arrays.copyOf(bytes, bytes.length);
            this.failOnReadCall = failOnReadCall;
            this.failOnClose = failOnClose;
        }

        /**
         * Reads one byte through the counted bulk operation.
         *
         * @return unsigned byte or {@code -1} at end of stream
         * @throws IOException on the configured failing read call
         */
        @Override
        public int read() throws IOException {
            final byte[] single = new byte[1];
            final int count = this.read(single, 0, 1);
            return count < 0 ? -1 : Byte.toUnsignedInt(single[0]);
        }

        /**
         * Delivers at most the requested bytes and records the exact amount.
         *
         * @param buffer destination buffer
         * @param offset first destination offset
         * @param length maximum byte count
         * @return delivered count or {@code -1} at end of stream
         * @throws IOException on the configured failing read call
         */
        @Override
        public int read(@NotNull final byte[] buffer, final int offset, final int length) throws IOException {
            this.readCalls++;
            if (this.readCalls == this.failOnReadCall) {
                throw new IOException("controlled read failure");
            }
            if (this.position == this.bytes.length) {
                return -1;
            }
            final int count = Math.min(length, this.bytes.length - this.position);
            System.arraycopy(this.bytes, this.position, buffer, offset, count);
            this.position += count;
            this.returned += count;
            return count;
        }

        /**
         * Records stream closure and can simulate an I/O failure after a complete read.
         *
         * @throws IOException when the close-failure fixture is enabled
         */
        @Override
        public void close() throws IOException {
            this.closed = true;
            if (this.failOnClose) {
                throw new IOException("controlled close failure");
            }
        }

        /**
         * Returns the number of read calls made.
         *
         * @return read-call count
         */
        private int readCalls() {
            return this.readCalls;
        }

        /**
         * Returns the number of bytes delivered.
         *
         * @return delivered byte count
         */
        private int returned() {
            return this.returned;
        }

        /**
         * Reports whether the stream was closed.
         *
         * @return closure state
         */
        private boolean closed() {
            return this.closed;
        }
    }

    @Test
    @DisplayName("a named pipe is unreadable and never opened")
    void namedPipe() throws IOException, InterruptedException {
        final Path pipe = this.tempDir.resolve("app.ini");
        assumeTrue(pipe.getFileSystem().supportedFileAttributeViews().contains("posix"), "named pipes need POSIX");
        final Process process = new ProcessBuilder("mkfifo", pipe.toString()).start();
        assertThat(process.waitFor(10, TimeUnit.SECONDS)).isTrue();
        assertThat(process.exitValue()).isZero();

        final ChangeProbe.Result result = assertTimeoutPreemptively(Duration.ofSeconds(30),
                () -> ChangeProbe.of(XiniFileStore.disk()).check(pipe, FileFingerprint.of(new byte[0])));

        assertThat(result.state()).isEqualTo(ChangeProbe.State.UNREADABLE);
        assertThat(result.reason()).isEqualTo("not a regular file");
    }
}
